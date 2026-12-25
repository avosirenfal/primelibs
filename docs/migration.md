# Moving a program onto these libraries

Nothing in prism, llm-frontend, fabricator, xira or kotlin-engine-test has been changed yet: each still carries
its own copy of what is here. This says what each one deletes, what it depends on instead, and what is different
about the library's version, so the change in each program is mostly a rename.

Read "For every program" first; the sections after it only add what is particular to one.

## For every program

### The build

The libraries are an input of the program's flake, built from source by the program's own Gradle. README.md,
"Using them from a program", has the three pieces in full: the input, the copy the flake makes of it
(`primelibs.lib.shellHook` for a shell, `primelibs.lib.checkout` for a package), and the `settings.gradle.kts`
that includes the build `$PRIMELIBS` names. A module then says `implementation("dev.primelibs:ui")`.

This was tried with a small program outside this repository, each way a program is built:

- in its development shell, where it compiled against `concurrent`, `ui`, `keys`, `stored` and `platform` and
  ran `Stability` from `values`' test fixtures over itself and the libraries;
- as a package in Nix's sandbox, offline, from a lock of what Gradle fetches (`gradle.fetchDeps`) that was
  written for the program and the libraries together;
- from a `nix run` script, where the hook passes the shell check such scripts are held to.

What each program changes in its flake:

| Program | Change |
| --- | --- |
| all five | The input, with `inputs.nixpkgs.follows = "nixpkgs"`; `shellHook = primelibs.lib.shellHook` in the development shell; `.primelibs/` in `.gitignore`. |
| llm-frontend, fabricator, xira | Their own `runtimeLibs` and `libraryPath` are copies of one list: `primelibs.lib.libraryPath pkgs` in their place. Their `nix run` scripts run Gradle in the checkout, so the script's text begins with `${primelibs.lib.shellHook}`. |
| prism | `nix/package.nix` and `nix/package-darwin.nix` are given `primelibs` (from `flake.nix`'s `callPackage`, and the overlay's), and say `postUnpack = primelibs.lib.checkout { into = "$NIX_BUILD_TOP/primelibs"; };`. `package.nix`'s `runtimeLibs` is `primelibs.lib.runtimeLibs pkgs`. `nix/deps.json` and `nix/deps-darwin.json` are written again (`nix build .#prism.mitmCache.updateScript`, as `package.nix` says), on Linux and on a Mac. `PRISM_CLANG` there is `PRIME_CLANG`. |
| kotlin-engine-test | Its nixpkgs pin is older than the other four's; with `follows` the libraries take it. Nothing of the libraries it uses (`concurrent`, `stored`) loads anything by name. |

Two more things follow from one build including another, and each program decides them once:

- **Its own `build-logic`.** Each program has conventions named after itself (`prism.kotlin-jvm`,
  `frontend.compose`, `fabricator.lwjgl`, `xira.ktlint`, `voxel.kotlin-jvm`) that are copies of these. A program
  can use `prime.*` directly and delete its own, keeping only what is its alone (kotlin-engine-test's
  `voxel.framegraph` and `voxel.vector`). The programs' own `ktlint-rules` modules and `compose-stability.conf`
  go with them: `prime.ktlint` brings the rules, `prime.compose-stability` the configuration.
- **Versions.** The libraries are built with JDK 25, Kotlin 2.4.20, Compose 1.13.0-beta02 and LWJGL 3.4.3. A
  program that takes the catalog from `$PRIMELIBS` has the same; one that keeps its own catalog must keep it in
  step, or Gradle resolves two versions of Compose to the newer and the older code is not tested against it.

### Names

Every library's package is `prime.<library>`. What a program imports changes by its root package (`prism`,
`frontend`, `fabricator`, `xira`):

| The program's | Is now |
| --- | --- |
| `<root>.shared` `Guarded`, `Monitor`, `Published`, `Once`; `<root>.concurrent.*` | `prime.concurrent` |
| `<root>.shared` `Value`, `Handle`, the persistent collections' serializers | `prime.values` |
| `<root>.shared` `Stored`, `OnDisk`, `Format`, `Loaded`, `Snapshot` | `prime.stored` |
| `<root>.shared` scroll direction and scroll settings | `prime.ui` |
| `<root>.window`, `.macos`, `.dbus`, `.ffi`, `.platform`, `.parsing`, `.cli`, `.linux`, `.ebpf`, `.memory` | `prime.<the same>` |
| `<root>.ui`, `.keys`, `.settings`, `.appearance`, `.text`, `.decoration`, `.syntax`, `.editor`, `.treeview` | `prime.<the same>` |

`frecency.kt` in each `shared` is not here: only prism uses it, and it stays prism's. llm-frontend and
fabricator carry it and a test of it unused, and can delete both.

### What is different in the library's version

These are the places where a rename is not enough.

- **`Guarded`.** The copies in fabricator's, xira's and kotlin-engine-test's `concurrent` modules read
  `state.use { it.x }`; it is `state.guarded { x }`, with the state as the receiver, as the copies in the
  `shared` modules already have it. There is no `use` here.
- **Who writes a stored file** is `Writers.Ours` (the program alone) or `Writers.Anyone`; prism's `shared` calls
  the first `Writers.Prisms`.
- **A program's own folders** take the program: `OwnFolders.of(Program("prism"))`. Nothing in a library knows a
  program's name any more, so `PreferenceFile.open(format, file)` and `defaultFile(folders)` are given theirs
  and have no default.
- **`PreferenceFormat`** is a `JsonFormat` (`stored`), as any JSON file's format can be: a serializer, and the
  value a file that is not there stands for.
- **File dialogs** answer `Choice<Path>` (`Chose(chosen)`, `Cancelled`, `Unavailable(why)`) for a folder, a file
  and a save alike. The programs' `FolderChoice` with its `.folder` is `Choice<Path>` with `.chosen`.
- **The theme** is `PrimeTheme` in place of `BrowserTheme`, `FrontendTheme`, `FabricatorTheme` and `UiTheme`.
- **Environment variables and properties** that named a program name the libraries: `PRISM_DRAWING`,
  `FRONTEND_DRAWING` and `FABRICATOR_DRAWING` are `PRIME_DRAWING`, and likewise `PRIME_WINDOW_LOG`,
  `PRIME_STALL_LOG` and `PRIME_CLANG` (the Gradle property is `prime.clang`). Scripts, Nix modules and
  documentation that set the old names need the new ones. The other `PRISM_*` variables are prism's own and
  are untouched.
- **Messages** a library shows say "this program" where prism's said its name or what it does (the macOS Full
  Disk Access explanations). A program that wants its own words passes them.

### Keys before anything is clicked

`HearingKeys` now takes the keyboard for itself whenever nothing inside it has it: as the window opens, and
again whenever what was focused goes away. It is one more Tab stop, at the window's root. What each program did
about this by hand comes out:

- prism: `explorer/settingsframe.kt` asks its root for focus as it opens and again after a page changes
  (`root.requestFocus()`, lines 108 and 120). `SettingsFrame` here does that with `keyboardHome(root)`; the
  program's copy goes with the rest of `settings`.
- xira: `workbench/view/workbench.kt` counts focus lost (`unheld`, line 356) and asks for it back in a
  `LaunchedEffect`. `Modifier.keyboardHome()` is that, for a window that reads its keys without `HearingKeys`.
- llm-frontend and fabricator use `HearingKeys` and need nothing but the new version.

Fields that ask for focus as they appear (`LaunchedEffect(Unit) { field.requestFocus() }`) are not this, and
stay: `keyboardHome` only acts when nothing has the keyboard. `keys`' `HomeTest` covers both.

### One field composed per letter

- Where a control is wired `onChange = { state = state.copy(name = it) }`, hand it a `Changer`'s `set`
  instead: `Field(person.name, change.rememberPart(Person::name) { copy(name = it) }.set)`. `set` is new, so
  the programs' existing `Changer`s have `changing { … }` only.
- Each program's stability test becomes one line over itself and the libraries:
  `Stability(listOf("prism.", "prime.")).check()`, from `testFixtures("dev.primelibs:values")`. Only prism has
  such a test today (`app/src/test/.../stabilitytest.kt`); the others gain one.
- `composedDuring(of = listOf("prism.")) { … }` from `testFixtures("dev.primelibs:ui")` counts what a gesture
  composed, by name, for a program's own "typing composes one row" tests.
- Parameters that were `List`, `Set` or a plain `fun interface` are persistent collections and `@Handle`s here,
  because the stability check found them: `TreeView.selected` is a `PersistentSet`, `ActionMenuPanel.lines`,
  `ChoiceList.groups` and `NavigationFrame.pages` are `PersistentList`s. Callers pass `persistentListOf(…)` or
  `.toPersistentList()`.

### Locks

`Guarded`, `Monitor`, `Published` and `Once` are meant in place of locks held by hand. What is still written
by hand in the programs, to be moved onto them:

| Where | What |
| --- | --- |
| fabricator `texture/memo.kt` | `synchronized(kept)`, twice |
| xira `workbench/session.kt` | `synchronized(writing)`, twice |
| kotlin-engine-test `vulkan/pipeline/cache.kt` | `synchronized(lock)`, three times |
| kotlin-engine-test `flora-designer/state.kt` | `synchronized(this)` |
| kotlin-engine-test `core/tree/arena.kt` | `@Synchronized` on seven members of `NodeArena` |
| kotlin-engine-test `flora/solids.kt`, `lumps.kt`, `wood.kt` | `Collections.synchronizedMap(WeakHashMap)` caches |

`NodeArena` is a hot path, so measure before changing it: `Guarded` is a `ReentrantLock`, which costs about
what a monitor does uncontended, but that is a claim to check there and not to assume.

## prism

prism is where most of this came from, so most of it is deletion.

| Module | Becomes |
| --- | --- |
| `ffi`, `parsing`, `cli`, `platform`, `linux`, `macos`, `dbus`, `ebpf`, `ebpf-loader`, `window` | Deleted whole; depend on the library of the same name. |
| `shared` | Deleted but for `frecency.kt`; see the table of names above. |
| `preferences` | `store.kt` is `settings`; `theme.kt`, `typography.kt`, `quarters.kt`, `moved.kt`, `scrolling.kt` are `ui`. The rest (what prism's preferences are) stays. |
| `browser` | The components are `ui` (`cells`, `changer`, `combo`, `edits`, `elements`, `glyphs`, `layout`, `menu`, `menuview`, `render`, `reorder`, `results`, `scrolling`, `select`, `theme`, `actionmenu`, `ansi`, the X11 title bar); `bindings.kt`, `keyboard.kt` and `mousebuttons.kt` are `keys`; `bind.kt` is `settings`. The file browser itself stays. |
| `explorer` | `settings.kt`, `settingsframe.kt`, `settingsview.kt` and `bindingspage.kt` are `settings`; `failed.kt` is `ui`. prism's own pages stay, as pages given to `SettingsFrame`. |
| `app` | `host.kt`, `pick.kt` and `theme.kt` are `ui`; `portal.kt` (reading the desktop's light or dark) is `appearance`. |
| `launcher` | `bindings.kt` is `keys`. The window it is shown in (`explorer/windows.kt`, a `WindowRole.Overlay`) is `window`'s. |
| `desktop`, `portal` | Stay. `portal` is prism answering as the desktop's file chooser, which is prism's alone. |

Particular to prism:

- Its own formats (`browser/recents.kt`, `browser/savetypes.kt`) are not JSON and stay as they are, on
  `prime.stored.Format`. `launcher/launches.kt` wraps one format in another by hand, which is
  `uses.mapped(::Launches) { it.kept }`.
- `prism.clang` and `PRISM_CLANG` are `prime.clang` and `PRIME_CLANG` (prism's `README.md`, `flake.nix`,
  `nix/package.nix` and the watcher's build script name them).
- `browser/host.kt` has prism's own `HearingKeys(session, preferences)`, which knows prism's session. The
  library's is the general one under it: `HearingKeys(bindings, onAction = { action, chord -> … })`. prism's
  becomes a few lines that call it, or goes.

## llm-frontend

| Module | Becomes |
| --- | --- |
| `ffi`, `platform`, `macos`, `dbus`, `window`, `appearance`, `keys`, `settings`, `ui` | Deleted whole. |
| `text`, `decoration`, `syntax`, `editor` | Deleted whole: these were lifted from here unchanged but for the package. |
| `treeview` | Deleted whole, with two changes below. |
| `shared` | Deleted whole (`frecency.kt` is unused here). |

Particular to llm-frontend:

- `frontend.treeview.Viewport` is `prime.viewport.Viewport`: where something is looked at from is a library of
  its own now, with `ViewportArea`, the pan and zoom area on its own. A canvas that only needs panning and
  zooming uses that and not the tree.
- `TreeView.selected` is a `PersistentSet<K>` and `onSelect` is given one.
- `macos/dispatch.kt` here is in the library's `fsevents.kt` and `launcher.kt`.
- `workspace/resume.kt` and `inference/catalog.kt` each write out a `Format` around a `Json` by hand
  (`object : Format<Resume>`, `object : Format<Catalog>`): both are `JsonFormat(serializer, none)`.

## fabricator

| Module | Becomes |
| --- | --- |
| `ffi`, `parsing`, `platform`, `macos`, `dbus`, `concurrent`, `window`, `appearance`, `keys`, `settings`, `ui` | Deleted whole. |
| `shared` | Deleted whole (`frecency.kt` is unused here). |
| `preview` | Stays, on `gpu`: see below. |

fabricator's voxel preview is its own and is not in these libraries. What was general in it is `gpu`, and the
preview is a smaller thing built on that:

- `preview.kt` opens a hidden SDL window, makes an OpenGL 3.3 context on a thread of its own, and puts SDL's
  attributes and the current context back. That is `Gpu.open { … }`. `Preview` becomes a
  `GpuDrawing<Look>`: its shaders and meshes made in its constructor, `draw(look, width, height)` its painting,
  `close()` what it deletes.
- `gl.kt`'s render target (`GlTarget`, `GlDepths`) and `painter.kt`'s `read` (pixels read back, flipped, as
  ARGB) are done by `gpu`: a drawing draws into what is already bound, with a depth and a stencil, and is not
  told about reading back. Pass `samples = 4` to `Gpu.open` for smoothed edges.
- `app/main.kt`'s `remember { Preview.open() }` with its `DisposableEffect` is `rememberGpu { Preview(…) }`.
- `app/stage.kt`'s `LaunchedEffect` that renders, converts and keeps a picture, and its `Canvas`, are
  `GpuView(gpu, look, modifier) { why -> … }`; `app/pictures.kt`'s `bitmapOf` is `Frame.image()`. The view
  draws again when the look or its size is another value, so `Look` has to be a value (a data class of camera,
  scene and skin), and a look asked for while one is drawing replaces any waiting.
- The preview's test never ran its GPU half: it reads the system property `preview.display`, which nothing
  set. `prime.lwjgl` sets `<module>.display` when Gradle is given `-P<module>.display`.

## xira

xira's copies are the oldest, so it changes most.

| Module | Becomes |
| --- | --- |
| `ffi`, `cli`, `macos`, `dbus`, `concurrent`, `memory`, `window` | Deleted whole. |
| `shared` | Deleted whole: `guarded.kt` is `concurrent`, `scrolling.kt` is `ui`. |
| `ui` | Deleted but for `zoom.kt`'s `Zoomed` and what is the workbench's own. |

Particular to xira:

- The parts only xira had are in `ui` now: `ActionMenuPanel` and `ActionMenuLayer`, `ChoiceList`,
  `NavigationFrame` with `ApplyFoot`, `SplitPane`, `ResultList`, `Hovering`, `FailedView`, `KeyHint`, and
  ANSI-coloured text. Their list parameters are `PersistentList`s.
- `ui/chords.kt` is `keys`' `Chord`; `KeyHint(label, chord)` and `capsOf(chord)` are in `settings`, which
  knows both. `ui`'s `KeyHint(label, caps)` takes the caps as text.
- `ui/appearance.kt` (the desktop's light or dark from the portal, `rememberSystemDark`) is `appearance`,
  which also answers on macOS.
- `zoom.kt`: `Zooming` is in `settings`, `zoomedByWheel` and `TextStyle.times` in `ui`. `Zoomed` and the
  window steps are not here, and stay until a second program wants them.
- xira has no stability check and no `prime.values` convention today; taking `prime.compose-stability` and the
  one-line test will report what its own composables are given.
- The language tree stays xira's.

## kotlin-engine-test

The engine draws with Vulkan and has no Compose window, so it takes the least.

| What | Becomes |
| --- | --- |
| `concurrent` (package `concurrent`) | Deleted whole; `prime.concurrent`. `use { it.x }` is `guarded { x }`. |
| `app/game/bookmarks.kt` `writeAtomically` (also called from `console.kt`) | `Snapshot.write(path, text)` in `stored`: written beside the file, forced to disk, renamed into place. |
| `app/console/configfiles.kt` `ConfigFiles` | `Within(folder)` in `stored`: a name is found to be a `Place` inside the folder, or `Missing`, or `Refused` (it leads outside), and only a `Place` can be read or written. |
| The hand-held locks in the table above | `Guarded` and `Published`. |

What was looked at and left: the engine's `MemorySegment` code (`core/tree/arena.kt`, `records.kt`,
`children.kt`, `refs.kt`) is the voxel tree's own layout, not a general allocator, so `memory` holds only what
xira had (`Scratch`, `IntRows`, `IntBuilder`, `BitLayout`), none of which is off-heap. If an off-heap arena or
typed segment layout is wanted as a library, `NodeArena` is the place it would be drawn out of, and that is a
piece of design to do on purpose rather than a copy.

## What was not lifted, and why

- **fabricator's voxel preview**: fabricator's; `gpu` is the general part.
- **prism's `portal`**: prism acting as the desktop's file chooser. Asking the portal for a file is in `window`.
- **prism's `desktop`**: desktop entries, MIME types, icons, trash, thumbnails. General, but used by prism
  alone so far; a candidate for a later library of its own.
- **`frecency.kt`**: prism's ranking.
- **xira's language tree and `Zoomed`**: specific to it.
- **The engine's console, cvars and binds**: an engine's own, though the cvar types are a candidate.
- **Persistent data structures of our own**: none of the programs has any; all use
  `kotlinx.collections.immutable` (0.5.2), for which `values` has serializers. Nothing was written here.
