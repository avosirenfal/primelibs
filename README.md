# primelibs

The parts that prism, llm-frontend, fabricator, xira and kotlin-engine-test each carried a copy of, kept once.
Every folder here is a library of its own: it has its own build script, says what it stands on, and is asked
for by its own name (`dev.primelibs:<library>`). They share a repository, a version catalog and a set of build
conventions, and nothing else.

[docs/migration.md](docs/migration.md) says, program by program, what each replaces with these and what changes
for it on the way.

## The libraries

Listed from what stands on nothing to what stands on most. "Stands on" names only other libraries here.

### The JVM and the machine

| Library | What it is | Stands on |
| --- | --- | --- |
| `ffi` | Native libraries bound through the FFM API: a library found and opened once, its functions as Kotlin interfaces. | |
| `concurrent` | State that is only reached with its lock held (`Guarded`), a condition to wait on (`Monitor`), a value published to readers (`Published`), work done once (`Once`), a latch that waits for work in flight to drain (`DrainLatch`), a queue of work done in order (`Strand`), and a pool of workers by lane (`Workers`). | |
| `memory` | Allocation kept off hot paths: workspaces lent to a block and taken back (`Scratch`), many short rows kept back to back in one array (`IntRows`), an int buffer that grows (`IntBuilder`), and fields packed into the bits of a word (`BitLayout`). | |
| `values` | What makes a type safe to hand a composable: `@Value` and `@Handle`, serializers for kotlinx's persistent collections, and (as a test fixture) `Stability`, which reads compiled classes and fails where a composable is given something compared by identity. | |
| `coroutines` | Coroutines, and what work shares through them: one pool of threads sized to leave the frame thread a core, with work done in the order of its rank (`Pool`, `Rank`); work stopped from outside that still answers with what it did (`Stop`, `whole`); blocking calls that a cancellation ends (`interruptibly`, `endedBy`); the one place an exception becomes a value (`attempted`); and work that may never come back from the system kept from taking the rest with it (`Lanes`). For programs that use coroutines; `concurrent` is for those that do not. | |
| `stored` | A value kept in a file: read whole, changed through one store, written beside itself and renamed into place (`Stored`, `Snapshot`), with a JSON format ready made (`JsonFormat`) and files looked up by name inside one folder and never outside it (`Within`). | `concurrent`, `values` |
| `platform` | Which operating system this is, and a program's own folders on it: config, cache, state and runtime, by XDG on Linux and by Apple's rules on macOS (`OwnFolders.of(Program("name"))`); and a folder watched for what is made, changed and taken away in it (`FolderWatch`). | |
| `parsing` | Parser combinators with ordered choice, which say where a text went wrong and what was expected there. | |
| `colour` | Colour as it is chosen: a colour as it is kept and written (`Rgb`, eight bits a channel of sRGB, `#rrggbb`), a colour as light (`LinearColour`), and the ways of saying one in three numbers (`ColourModel`: RGB, HSV, OKLab, OKLCH), each with the pictures a chooser shows of it. Draws nothing. | |
| `cli` | Command lines declared as values: commands, options and arguments, parsed and explained. | |

### The platforms

| Library | What it is | Stands on |
| --- | --- | --- |
| `linux` | Linux system calls through FFM: file descriptors, epoll, inotify, mounts, errno by name. | `ffi`, `platform` |
| `macos` | Objective-C and Core Foundation through FFM, methods as values; FSEvents, mounts, bundles, the Dock, global hot keys, floating panels, drags, Full Disk Access. | `ffi`, `platform` |
| `dbus` | A D-Bus client: the wire format, a connection, calls (one the user may be asked to authorise said to be), signals and exported objects, and the standard interfaces a service with many objects is read through (`ObjectManager`, `Properties`). | `concurrent`, `coroutines` |
| `ebpf` | eBPF programs written in a Kotlin DSL: typed maps and kernel structures, emitted as C and checked against the running kernel's BTF. | |
| `ebpf-loader` | Loads what `ebpf` emits and reads its ring buffers. | `ebpf`, `linux` |

### Windows

| Library | What it is | Stands on |
| --- | --- | --- |
| `window` | Compose in SDL3 windows through LWJGL: GPU-drawn (OpenGL, with a CPU fallback), native on Wayland (fractional scale, layer-shell overlays, the Wayland clipboard and drags), X11 and macOS; file, folder and save dialogs (the XDG portal on Linux, the system's own elsewhere); "draw over other applications" windows (`WindowRole.Overlay`). | `concurrent`, `coroutines`, `ffi`, `macos`, `values` |
| `appearance` | Whether the desktop is light or dark, followed as the user changes it: the XDG portal on Linux, AppKit on macOS. | `dbus`, `macos`, `platform`, `coroutines` |
| `gpu` | Whatever a program draws with OpenGL, shown in a Compose window: a context of the program's own on its own thread (`Gpu`), a drawing that is plain LWJGL calls into what it is given (`GpuDrawing<Look>`, `GpuTarget`), and `GpuView`, which shows the drawing's picture of a look and draws it again when the look or the size changes. | `values`, `coroutines` |

### What is drawn in a window

| Library | What it is | Stands on |
| --- | --- | --- |
| `ui` | The component library: theme, palette and type; buttons, fields, switches, sliders, selects and combo boxes; lists, tables and reorderable rows; menus and context menus; dialogs and modals; scroll areas; split panes, navigation frames, result lists, hover cards, ANSI-coloured text; a colour chooser (`ColourChooser`: a square, a strip, the numbers of whichever model, and an opacity where the colour has one); the palette's colours by name (`PaletteColour`), read and written as text, for a program whose user makes its themes; and `Changer`, the one way a part of a window changes what it shows. | `window`, `values`, `colour`, `platform`, `ffi`, `coroutines` |
| `keys` | Chords and what they are bound to, rebinding, and how a window hears its keys (`HearingKeys`), from the moment it opens. | `platform`, `values` |
| `settings` | A preferences window: pages, a bindings page that rebinds keys, look and scroll settings, and the preferences file every window shares. | `ui`, `keys`, `appearance`, `stored`, `platform` |
| `text` | A text of any length as a value (a rope), its changes, what is selected in it (one range, or several: `Selections`), and where its words and characters begin. | `values`, `coroutines` |
| `decoration` | What is drawn onto a text: colours, notes, hints, marks beside lines. | `text` |
| `syntax` | Highlighting off the drawing thread; a Kotlin lexer. | `text`, `decoration`, `coroutines` |
| `editor` | A text editor component: wrapped, decorated, any length; with one caret or several, and a controller a program edits, selects and scrolls it by. | `ui`, `text`, `decoration`, `platform` |
| `viewport` | Where something on a canvas is looked at from, as a value (`Viewport`), and `ViewportArea`: an area panned by a drag and zoomed by the wheel, which anything can be drawn in. | `ui`, `keys` |
| `treeview` | A forest drawn on a canvas, laid out across or down, picked, selected and walked by keyboard. | `ui`, `keys`, `viewport` |

`checks` and `ktlint-rules` are not libraries: the first holds what is checked of all of them together, the second
is the lint's house rules.

## Four things these exist to make hard to get wrong

**A letter typed composes one field.** A composable is skipped when what it is given equals what it was given
last. That fails silently in two ways: a parameter the compiler cannot prove is a value is compared by identity,
and a callback that captures the state it was composed with is a new function after every change. Both are
closed here.

- Types handed to composables are values: immutable, with persistent collections. `Stability` (a test fixture of
  `values`) reads the compiled classes and fails the build where one is not. `checks` runs it over every library;
  a program runs it over itself and these in one line.
- A part of a window changes what it shows through a `Changer`, which is the same object for as long as its
  value is, and makes each change to the value as it is when the change is made. A control is handed
  `change.set`:

  ```kotlin
  @Composable
  fun Person(person: Person, change: Changer<Person>) {
      Field(person.name, change.rememberPart(Person::name) { copy(name = it) }.set)
      Switch(person.active, onChange = change.rememberPart(Person::active) { copy(active = it) }.set)
  }
  ```

  `ui`'s `RecompositionTest` holds a form of forty fields to exactly one field composed per letter, and shows
  the same form wired with capturing lambdas composing all forty. `composedDuring` (a test fixture of `ui`) is
  the counter, for a program's own tests.

**Keys work before anything is clicked.** Compose gives a key to whatever has the keyboard, and to nothing when
nothing has it: a window just opened, or one whose focused button went away, heard no shortcuts until something
was clicked. Each program had its own fix. `HearingKeys` now has the keyboard itself whenever nothing within it
has (`Modifier.keyboardHome()`, for a window that reads its keys without `HearingKeys`), and `keys`' `HomeTest`
presses a shortcut on a window nothing was ever focused in.

**A key finds what the key before it left.** A window's content is composed once a frame, and two keys can come
within one: the second was then given to content that had not yet been composed with what the first changed. A
text's owner that makes more of what is typed (a new line indented) gives the text back as the content is
composed, so a letter straight after Enter was typed into the text as it was before the indent, and came out in
front of it. The loop now composes between a turn's events before it gives the content a key (`application.kt`),
and `WindowTest` sends three keys at once to a window that counts what each finds.

**Shared state is reached only with its lock.** `Guarded(state).guarded { … }` is the only way to the state it
holds; there is no lock to forget. These are meant in place of `synchronized`, `@Synchronized` and hand-held
locks.

## A letter on the screen before its frame

A frame is the whole window composed, laid out, drawn and shown: some milliseconds, however little changed. So
that a letter typed does not wait for one, whatever handles an event and knows it changed only a small place says
so (`LocalNativeWindow.current?.ahead(area)`), and as soon as the event is handled the window draws that place
alone, over the frame on the screen, and shows it. It is the window's real content that is drawn there (not a
guess at it), so whatever lies over the place is drawn as it is; what only changes when the content is composed
again arrives with the frame, which follows whole as it always did.

`editor` does this by itself: after a key it compares what it last painted with what it would paint now, and
where the rows are the same rows and a few of them differ, asks for those. A line broken, a row that wraps onto
another, a scroll, are left to the frame.

It is on by default, on every way a window is drawn (OpenGL, the CPU, Wayland's shared memory).
`-Dprime.window.ahead=off` or `PRIME_AHEAD=off` turns it off; `check` leaves it on and says on stderr whenever
the frame that follows draws the place otherwise than it was drawn ahead.

## An editor with several carets, and one a program drives

`Editor` is given a text and tells what the user did to it (`EditorEvent`); the text, its history and the clipboard
are its caller's. Everything here is asked for: an editor given nothing more has one caret, a bar, and keys of its
own, as it always had.

**Several carets** (`EditorOptions(multiple = true)`). What is selected is `prime.text.Selections`: ranges in the
text's order, each with an anchor and a head, one of them the primary. Ranges that overlap are one, and so is a
caret with the range it touches; two selections that only meet stay two. Typing, Backspace, Delete, Enter, Tab,
the arrows and Home and End with Shift and Ctrl held do at every range what they do at one, and what they change is
told as one thing done (`EditorEvent.Edited`: changes to the text as it was, which `Rope.changed` makes). Copy, cut
and paste are asked of every range (`Rope.selected` is what they select, a line each; `Selections.pasting` gives a
line of the clipboard to each range where there are as many of one as of the other). Escape leaves the primary
alone. A press with Alt held puts a caret there, or takes away the one that is there. The editor binds no other key
to carets: `EditorController.addCaret(below)` and `selectNext()` are for its caller to bind as it binds its keys
(with `keys`, so the user can bind them otherwise). Undoing is the caller's: it keeps the `Selections` with each
text it keeps and gives them back with `select`.

**The caret's shape** is the caller's to say (`EditorOptions.caret`): a bar, a block over the character it is at
(which is drawn on it and still read), or a line under it.

**A caller that takes the keys.** `onKey` is given every key before the editor, and a key it takes is not typed:
a caller that takes them all is the only thing that edits. It is told what the pointer selects
(`EditorEvent.Selected`), and through the controller it

- makes a list of changes and selects ranges after them, as one thing (`edit(changes, selections)`, said before the
  text that has them is given), or selects ranges alone (`select`);
- asks which lines are in sight (`visible`) and scrolls (`scroll`): a line to the top, the middle or the bottom
  (`Scroll.Line`), or by rows, half pages and pages (`Scroll.By`);
- highlights other ranges as anything is highlighted, with `Decorations`.

What is one step of the history is for whoever keeps the history to say; the editor only says where a change goes
on from the one before it (`joined`).

## Fonts

Monospace text is drawn in the system's own monospace family where it names one (`systemMonospace`: what a Linux
desktop's font settings call `monospace`). Compose's `FontFamily.Monospace` is a list of three fonts by name, and
on a system with none of them draws in the default font, which is not monospace.

A family chosen by name is looked for before it is asked of Compose (`fonts.kt`). Compose asks the system for the
one font it likes best, and where that is a file Skia cannot read, draws in the default font and says nothing: so
it is where a family is installed both as TrueType and as WOFF2, and fontconfig likes the WOFF2 best. Then the
nearest of the family's fonts that can be read is loaded from its own tables instead.

Each part of a window has its font's features with its family and size (`FontChoice.features`): ligatures, a
slashed zero, a stylistic set. `FontFeatures` is what is asked, read from any of the ways it is written
(`zero -kern cv04=2`) and said through `TextStyle.fontFeatureSettings` in the one spelling Compose hears on the
desktop (`zero 1, kern 0, cv04 2`); the others it reads as nothing, silently. The Display page sets them by
switches (`FontFeaturesModal`), those a font has not dimmed, and its own stylistic sets and character variants
by the names it gives them (`featuresOf`).

How letters are put onto pixels is the typography's too (`Rendering`: smoothing, hinting, whether a letter may
sit between pixels), each as the platform does it until another is chosen. Compose offers no more than these:
stem darkening and whether glyphs are drawn in colour are not its to set.

## Using them from a program

A program takes this repository as an input of its flake, and its Gradle builds the libraries from source
beside its own modules. Nothing is published: the program's `flake.lock` says which revision it is built with.

In the program's `flake.nix`:

```nix
inputs.primelibs = {
  url = "github:avosirenfal/primelibs";
  inputs.nixpkgs.follows = "nixpkgs";
};
```

While this repository is private, `github:` fetches it only with an access token in Nix's settings;
`git+ssh://git@github.com/avosirenfal/primelibs` fetches it with the SSH key git already uses. A program that
others build from its flake (prism) needs the libraries to be public.

Gradle writes beside what it builds, and the store is not written to, so the libraries are built in a copy of
the pinned source. The flake makes the copy and names it in `$PRIMELIBS`:

```nix
# A development shell, and `nix run` from a checkout: the copy is .primelibs at the top of the checkout
# (add it to .gitignore), made again when the pin is another.
devShells.default = pkgs.mkShell {
  inherit (primelibs.lib) shellHook;
  LD_LIBRARY_PATH = primelibs.lib.libraryPath pkgs;   # what the windows load by name, in one place
  # …
};

# A package built in the sandbox: the copy is beside the program's own source.
postUnpack = primelibs.lib.checkout { into = "$NIX_BUILD_TOP/primelibs"; };
```

The program's `settings.gradle.kts` includes the build `$PRIMELIBS` names, or a checkout beside its own where
there is no Nix:

```kotlin
pluginManagement {
    // The conventions these are built with (prime.kotlin-jvm, prime.compose, prime.lwjgl, prime.ktlint). This
    // block is read before the rest of the script and sees nothing of it, so where the libraries are is said twice.
    includeBuild(providers.environmentVariable("PRIMELIBS").getOrElse("../primelibs") + "/build-logic")
}

val primelibs = providers.environmentVariable("PRIMELIBS").getOrElse("../primelibs")

dependencyResolutionManagement {
    // The same versions of Kotlin's libraries, Compose and LWJGL as the libraries are built with.
    versionCatalogs { create("libs") { from(files("$primelibs/gradle/libs.versions.toml")) } }
}

includeBuild(primelibs)
```

and a module asks for a library by name:

```kotlin
plugins { id("prime.compose") }

dependencies {
    implementation("dev.primelibs:ui")
    implementation("dev.primelibs:keys")
    testImplementation(testFixtures("dev.primelibs:values"))   // Stability
    testImplementation(testFixtures("dev.primelibs:ui"))       // composedDuring
}
```

To build a program against a checkout of the libraries that is being worked on, in place of the pin, enter its
shell with `PRIMELIBS` already set (`PRIMELIBS=~/src/primelibs nix develop`): the shell leaves it alone. To move
the pin, `nix flake update primelibs`.

A package that locks what Gradle fetches (nixpkgs' `gradle.fetchDeps`, as prism's does) locks what the
libraries fetch with it, since they are one build: write the lock again after moving the pin.

## Building and testing

```bash
./gradlew build
```

builds everything and runs every test that needs no display (`nix develop` first, where there is Nix: the
shell has the JDK, the libraries the windows load, a clang for the eBPF tests and `xvfb-run`). The tests that open real windows or an OpenGL
context are run with a display, which `xvfb-run` provides where there is none:

```bash
xvfb-run -a ./gradlew build -Pwindow.display -Pgpu.display
```

`./gradlew ktlintFormat` formats; `./gradlew :checks:test` is the stability check over all the libraries. The
eBPF tests compile the emitted C where a `clang` with the BPF target is installed (`-Pprime.clang=PATH` names
one), and are skipped where it is not.

`tools/lift.py` is what copied a module out of a program and renamed it; it is kept for the modules that are
still to come.

`tools/migrate.py` goes the other way: it writes a program's imports of the copies it carried as the
libraries that declare those names now (docs/migration.md, "The build").
