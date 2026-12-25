{
  description = "primelibs: the libraries prism, llm-frontend, fabricator, xira and kotlin-engine-test are built on";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  # What the flake gives:
  #
  #   lib.source                   what Gradle builds the libraries from, in the store
  #   lib.checkout { into }        shell words: a copy of that at `into` which Gradle can build in, named by $PRIMELIBS
  #   lib.shellHook                the same for a development shell: `.primelibs` in the program's checkout
  #   lib.runtimeLibs pkgs         what the libraries load at run time and find by name
  #   lib.libraryPath pkgs         those as a loader's path, NixOS's graphics drivers first
  #   devShells.<system>.default   what building and testing the libraries themselves needs: `nix develop`
  #   formatter.<system>           `nix fmt`
  #
  # A program takes the libraries as an input of its flake, so that its lock pins the revision it is built with, and
  # Gradle builds them from source beside it (README.md, "Using them from a program"). Nothing here is built by Nix:
  # the libraries are compiled as part of the program that includes them, by its Gradle, with its lock of what
  # Gradle fetches.
  #
  # The pin (flake.lock) is prism's, whose windows these were. A program has this follow its own nixpkgs.
  outputs =
    { self, nixpkgs }:
    let
      inherit (nixpkgs) lib;

      systems = [
        "x86_64-linux"
        "aarch64-linux"
        "aarch64-darwin"
        "x86_64-darwin"
      ];

      eachSystem = perSystem: lib.genAttrs systems (system: perSystem nixpkgs.legacyPackages.${system});

      # What Gradle builds from, and nothing else: a change to the docs, or to the flake, builds no program again.
      # And nothing a build left behind, where the input is a checkout that was built in (`path:../primelibs`).
      source = lib.fileset.toSource {
        root = ./.;
        fileset =
          lib.fileset.difference
            (lib.fileset.fromSource (
              lib.sources.cleanSourceWith {
                src = ./.;
                filter = path: _type: !(builtins.elem (baseNameOf path) leftBehind);
              }
            ))
            (
              lib.fileset.unions [
                ./docs
                ./tools
                ./README.md
                ./flake.nix
                ./flake.lock
              ]
            );
      };

      # What Gradle, Kotlin, git and the tools that work on a checkout write into it, by name, wherever it is.
      leftBehind = [
        ".git"
        ".gradle"
        ".kotlin"
        ".direnv"
        ".idea"
        "build"
        "out"
        "result"
      ];

      # Gradle writes beside what it builds (each module's build/, the build's own .gradle/), and the store is not
      # written to: so the libraries are built in a copy. The copy is made again only when the pin is another: what
      # it was made from is written in it.
      checkout =
        { into }:
        assert lib.assertMsg (into != "") "primelibs.lib.checkout: `into` names where the copy goes";
        ''
          PRIMELIBS="${into}"
          if [ "$(cat "$PRIMELIBS/.pinned" 2>/dev/null)" != "${source}" ]; then
            rm -rf "$PRIMELIBS"
            mkdir -p "$(dirname "$PRIMELIBS")"
            cp -R "${source}" "$PRIMELIBS"
            chmod -R u+w "$PRIMELIBS"
            echo "${source}" > "$PRIMELIBS/.pinned"
          fi
          export PRIMELIBS
        '';

      # In a development shell the copy is `.primelibs` at the top of the program's checkout (which its .gitignore
      # names). A shell entered with $PRIMELIBS already set keeps it: that is how a program is built against a
      # checkout of the libraries that is being worked on, in place of the pin.
      shellHook = ''
        if [ -z "''${PRIMELIBS:-}" ]; then
          ${checkout { into = "$(git rev-parse --show-toplevel 2>/dev/null || pwd)/.primelibs"; }}
        fi
      '';

      # What the JVM loads at run time and finds by name. For SDL's windows (window): Wayland and its keyboard, X11,
      # OpenGL and EGL through glvnd (which gpu's own context is found by too), libdecor for title bars where the
      # compositor draws none, fontconfig for Skia's fonts, and D-Bus, through which SDL asks the desktop's portal
      # for its file dialogs. For loading eBPF programs (ebpf-loader): libbpf.
      # The first are prebuilt libraries inside jars (LWJGL's SDL, Skia), with no run path of their own to find
      # these by, so whatever starts the JVM puts these on the loader's path. A Mac's are the system's own, and need
      # none of this.
      runtimeLibs =
        pkgs:
        lib.optionals pkgs.stdenv.hostPlatform.isLinux (
          with pkgs;
          [
            libGL
            wayland
            libxkbcommon
            libdecor
            fontconfig
            dbus
            libx11
            libxext
            libxrender
            libxtst
            libxi
            libxrandr
            libxcursor
            libbpf
          ]
        );

      # NixOS's graphics drivers (/run/opengl-driver/lib) first: glvnd finds NVIDIA's EGL and GL there by name, and
      # without them only Mesa's is found, which cannot drive an NVIDIA card.
      libraryPath =
        pkgs:
        lib.optionalString pkgs.stdenv.hostPlatform.isLinux "${pkgs.addDriverRunpath.driverLink}/lib:${lib.makeLibraryPath (runtimeLibs pkgs)}";
    in
    {
      lib = {
        inherit
          source
          checkout
          shellHook
          runtimeLibs
          libraryPath
          ;
      };

      devShells = eachSystem (pkgs: {
        default = pkgs.mkShell (
          {
            packages =
              with pkgs;
              [
                jdk25
                gradle_9
              ]
              ++ lib.optionals stdenv.hostPlatform.isLinux [
                # What SDL shows its file dialogs with where the desktop has no portal for them.
                zenity
                # A display for the tests that open windows and an OpenGL context:
                # `xvfb-run -a ./gradlew build -Pwindow.display -Pgpu.display`.
                xvfb-run
                # The BPF target, which the eBPF tests compile what they emit with.
                llvmPackages.llvm
              ];

            JAVA_HOME = pkgs.jdk25.home;
          }
          // lib.optionalAttrs pkgs.stdenv.hostPlatform.isLinux {
            LD_LIBRARY_PATH = libraryPath pkgs;
            # The wrapped clang adds hardening flags (stack protector, zeroed call-used registers) the BPF target
            # refuses, so the build is pointed at the unwrapped one.
            PRIME_CLANG = "${pkgs.llvmPackages.clang-unwrapped}/bin/clang";
          }
        );
      });

      formatter = eachSystem (pkgs: pkgs.nixfmt);
    };
}
