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

`tools/migrate.py PROGRAM --root <package> --carried <modules> --apply` writes a program's imports of the
copies it carried as the libraries that declare those names now, and lists what is left for a person: a name
no library declares, one that two do, and a carried package named in full outside an import.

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

prism is where most of this came from. It is moved in steps (prism's `claude/youthful-bardeen-6u8o57`), and the
last of them is still to do.

**Done: what is the same thing under another name.**

| Module | Became |
| --- | --- |
| `ffi`, `parsing`, `cli`, `platform`, `linux`, `macos`, `dbus`, `ebpf`, `ebpf-loader`, `window`, `ktlint-rules`, `build-logic`, the version catalog, `compose-stability.conf` | Deleted whole; the library of the same name. |
| `shared` | `guarded.kt` is `concurrent`, `stored.kt` and `whole.kt` are `stored`, `immutables.kt` and `values.kt` are `values`, `scrolling.kt` is `window`. `frecency.kt` stays, with prism's name as a `Program` beside it (`PROGRAM`), which `OwnFolders.of` is given wherever prism asks for its folders. |

- The catalog is the libraries', with the one library only prism uses (zstd) added in its `settings.gradle.kts`.
- A module's group and version were its convention's; they are in prism's `gradle.properties`, since the package's
  wrapper orders the jars by their names (`app-0.1.0.jar`).
- `prism.clang` and `PRISM_CLANG` are `prime.clang` and `PRIME_CLANG`; `PRISM_DRAWING`, `PRISM_WINDOW_LOG` and
  `PRISM_STALL_LOG` are `PRIME_*` (code, tools, docs, the flake and the package).
- Its stability test is the one line over itself and the libraries, and passes.
- `nix/package.nix` and `nix/package-darwin.nix` are given `primelibs` and say
  `postUnpack = primelibs.lib.checkout { into = "$NIX_BUILD_TOP/primelibs"; };`; `runtimeLibs` is libbpf and
  `primelibs.lib.runtimeLibs pkgs`. `nix/deps.json` was written again on Linux. `nix/deps-darwin.json` has to be
  written again on a Mac (the `dmg` job of prism's CI does it and keeps the file with the run).
- The tasks of what was a module of prism's are the included build's: `./gradlew :primelibs:window:demo`,
  `:primelibs:macos:test`.

**Done: the components.** `browser`'s `cells`, `changer`, `combo`, `edits`, `elements`, `glyphs`, `layout`, `menu`,
`menuview`, `reorder`, `results`, `scrolling`, `select`, `actionmenu`, `ansi`, `x11` and `x11title`, and
`preferences`' `typography`, `quarters`, `moved` and `scrolling`, are deleted: they are `ui`. What stays prism's:

| prism's | Why it is not the library's |
| --- | --- |
| `browser/theme.kt` | The colours a file manager alone has (`Palette.kinds`, `mark(category)`, `clipCut`, `clipCopy`), a listing's sizes (`ListingDims`, `rowHeightOf`, `rowIconOf`) and what the user set of how files are shown (`LocalDateFormat`, `LocalRows`, `LocalClipMarks`, `LocalSidebarScale`). `BrowserTheme` was the library's theme to the letter, and is `PrimeTheme`. |
| `browser/kindicon.kt` | `KindIcon`, `drawKind`: the library's glyph, and on a file's page what kind of file it is. |
| `browser/render.kt` | A browser's state drawn headless, over the library's `renderedPng`. |
| `browser`'s test fixture | `composedDuring` over the library's, counting prism's composables and the libraries'. |

- A preference file that says `typography.listing` is read as `typography.content`, and written again saying so
  (`PreferenceFormat`).
- Going the other way, the library took what prism had that it lacked or had older: lines of a terminal's colours as
  values (`InkedLine`'s runs are a `PersistentList`), a palette's colour for each of them (`Palette.ansi`), the
  `ProgressBar`, and the list of results that composes a row again only where it changed (`ResultList<T>`).
- Every screenshot prism's tests draw (384) was drawn before and after and compared. What differs is the library's
  later look, which llm-frontend arrived at: what is said of a labelled control is under its label and over the
  control (`LabeledField`), a setting's control is laid out by the row (`SettingRow`), and a segmented choice is as
  wide chosen as not.

**Done: the keys.** `browser/keyboard.kt` and `mousebuttons.kt` are deleted, and of `browser/bindings.kt` the
chords, the keys' names, `KeyGroup`, `Bindable` and `Bindings`: they are `keys`. What stays prism's:

| prism's | What it is now |
| --- | --- |
| `Action`, `Custom`, `Searching`, `OpenPlace`, `LauncherAction` | Each a `Bindable` of the library's, with a `Scope` of the library's. The five places an action acted (an enum) are `Acts`: the window, what is left over, the listing (`LISTING = Scope.Content("file list")`), the listing's cursor (the same scope, with `moves`), and the search's window (`SEARCH = Scope.Modal("search window")`). The launcher's, whose keyboard is always in its field, are in `Scope.Modal("launcher", types = true)`. |
| `Bindings.window`, `searching`, `listing`, `listings`, `search`, `movement`, `leftover`, `opened`, `opening` | Extensions in `browser/bindings.kt`, each one line over `before`, `after` or `heard` given where that part of the window is. The view asks what it asked. |
| `Bindings.DEFAULT`, `Bindings.of(preferences, role, actions)` | `DEFAULT_BINDINGS`, `browserBindings(preferences, role, actions)`: a companion's extension has to be imported by its bare name (`of`), which says nothing where it is read. |
| `LocalBindings` | prism's own still, since a browser composed with none given hears prism's defaults, and the library's is of no actions until given some. |
| `Keymap`, `Windows`, `Bound`, `Clash` | Unchanged: which of prism's windows hear which keys (an explorer's, every picker's, a program's, a kind of picker's), and the keys of pins and drives. It asks the library's `Bindings.same` whether two actions' chords are one, which is public for it. |

- The library's `Bindings.of` drops a default that the user wrote for another action heard in the same place; prism's
  kept both and heard the first. prism's tests pass either way.
- A move bound by hand with Shift (`"Shift+Up"` in the file) is heard as written; prism's own lookup matched a move
  by its bare key alone, and heard nothing for it.

**Done: the appearance.** `portal/appearance.kt` (the settings portal, the colour scheme) and `preferences/theme.kt`
(`Theme`) are deleted: they are `appearance`. `app/theme.kt` keeps `--theme`'s words, `themeOf` (a theme named on the
command line over the preferences'), and the palette of a `Tone`. The tests of the rule and of following it moved
here with it (`appearance`'s `ThemeTest`); prism keeps the one that draws a picker in the palette followed.

**Done: the preferences' file.** `preferences/store.kt` keeps prism's names (`PreferenceStore`,
`MemoryPreferences`, `PreferenceFormat`, `PreferenceFile`) and loses what they did: the format is `stored`'s
`JsonFormat` that shows every key, given how what older versions wrote reads now (`typography.listing`), and the file
is opened by the format (`JsonFormat.open`), which writes it whole where it leaves anything out. Both came to
`stored` from here: a format had nowhere to say what an older version wrote, and making the file whole was
`settings`' alone.

**Done: the preferences window, as far as it is every program's.** A window of settings is the library's frame
around pages; which pages those are, and what each holds, is the application's. prism's is composed so:

| prism's | Is now |
| --- | --- |
| `explorer/settingsframe.kt` | Deleted: `settings`' `SettingsFrame`. It reads the mouse's buttons itself, so the windows no longer hand it a flow of them, and puts the keyboard back in the window by `keyboardHome`. prism passes `onEscape = null`: Escape there stops what the window is doing and never leaves it. |
| `Slot`, `Took`, `Finding`, `Hearing`, `Rebinding` in `explorer/settings.kt` | Deleted: `keys`' `Rebinding`. Which chords the launcher's actions take is their scope's to say (`Scope.Modal(types = true)`), and a place of the sidebar a key was taken from is said among what lost it, as a `Bindable` (`NamedPlace`), by `Rebinding.taking`. |
| The Display page's text, theme and title bar; the Input page | `settings`' `TextSection`, `ThemeRow`, `TitlebarRow` and `ScrollingSection`, on pages of prism's own beside its own sections (the file list, the clipboard, each kind of window's zoom, dates). Not `DisplayPage(look)`: prism has no zoom of a whole window, and holds these settings each by itself. |
| `Settings`' fourteen fields that each mirrored a preference, and a line of `over` for each | `Settings(base, edited)`, as the library's is: `edited` is the preferences as the window has them, a page of them alone is `(Preferences, Changer<Preferences>)`, and one function says how one `Preferences` is written over another (`explorer/written.kt`, which `LauncherSettings` writes by too). `writtentest.kt` holds it to every field the serializer has. |

**Staying prism's own, and why.**

| prism's file | The library has | Why prism keeps its own |
| --- | --- | --- |
| `browser/bind.kt`, `explorer/bindingspage.kt` | `settings`: `BindLayer(action, bindings)`, `BindingsPage` | prism's bind a key to an action, a pin or a drive, across three sets of keys (an explorer's, a picker's, the sidebar's places'), and say which windows hear it and what it overrides there (`Keymap`, `Clash`). The library's bind the actions of one set, which is what the other programs have; making its page hold prism's would complicate it for each of them. Both are made of the same parts: `keys`' `Rebinding`, and the library's rows and chord chips. |
| The Layout, Programs, Context menus, Indexing, Thumbnails, Aliases and actions' pages | Nothing | They set what only a file manager has. |
| `Settings`' forms (`TerminalForm`, `AliasEdits`, `ExcludingEdits`, `ThumbnailEdits`, `Acting`) | `Settings<P>` holds preferences alone | What is typed into them is not yet a preference (a command line half written, an alias with something wrong in it), so each is held beside `edited` and written into the preferences when the window says what it would write. |

**To do: how its window hears keys.**

| prism's file | The library has | Why it is not moved yet |
| --- | --- | --- |
| `browser/view.kt`, `host.kt` | `keys`: `HearingKeys(bindings, modal, focus, onAction)`, `heardAs`, `typedIn` | prism's view reads its keys part by part and puts the keyboard where it belongs itself (the listing, the name to save under). `HearingKeys` would replace that with one place that is told where the keyboard is. |

`tools/migrate.py --split` and `--unresolved` are for this: an import of a name prism still declares is left
alone, and what a file used of its own package that left is imported from the library that has it.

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
- A field that code is typed into is set in `type.written`, not `type.mono`: `written` keeps the room over and
  under the letters that a line's height gives (without it a field of one line cuts off the underscore), and `mono`
  is as compact as it is in prism, for what is only read: a row of a table, a command shown.
- `macos/dispatch.kt` here is in the library's `fsevents.kt` and `launcher.kt`.
- `workspace/resume.kt` and `inference/catalog.kt` each write out a `Format` around a `Json` by hand
  (`object : Format<Resume>`, `object : Format<Catalog>`): both are `JsonFormat(serializer, none)`.

## fabricator

Done (fabricator's `claude/youthful-bardeen-6u8o57`).

| Module | Became |
| --- | --- |
| `ffi`, `parsing`, `platform`, `macos`, `dbus`, `concurrent`, `window`, `appearance`, `keys`, `settings`, `ui`, `shared`, `ktlint-rules`, `build-logic`, the version catalog | Deleted whole. |
| `preview` | Stays, on `gpu`: see below. |

What fabricator's own `ui` had gained since it was copied (a tip for a segment, four glyphs, a modal that can be
moved and left undimmed, a ticked menu item) is in `ui` here.

fabricator's voxel preview is its own and is not in these libraries. What was general in it is `gpu`, and the
preview is a smaller thing built on that:

- `preview.kt` opened a hidden SDL window, made an OpenGL 3.3 context on a thread of its own, and put SDL's
  attributes and the current context back. That is `Gpu.open("preview") { Painter() }`, and `Preview` is a few
  lines over it: `render(look)` is `gpu.render(look, look.width, look.height)`, kept with the look as a `Shot`,
  which is what answers "which texel is under this pixel".
- `Painter` is a `GpuDrawing<Look>`: its shaders and meshes made in its constructor, `draw(look, into)` its
  painting, `close()` what it deletes. It draws through pictures of its own (depth, normals, occlusion, shadows)
  and binds what it was given (`into.bind()`) for its last pass. The target it kept to be read from, and the
  reading back and flipping of pixels, are `gpu`'s.
- The app keeps asking `Preview` for shots and drawing them itself (`stage.kt`), since a shot is more than its
  picture. A program that only shows what it draws uses `rememberGpu` and `GpuView` and has none of that.
- The preview's test never ran its GPU half: it read the system property `preview.display`, which nothing
  set. `prime.lwjgl` sets `<module>.display` when Gradle is given `-P<module>.display`, and it runs now.
- The window's file dialogs are `chooseFolder`, `chooseFile` and `chooseSaveFile` answering a `Choice<Path>`;
  the one function the editor is given for all three (`Choosable`) is fabricator's own.
- `Stability(listOf("fabricator.", "prime.")).check()` finds 19 of fabricator's own composables given something
  that is not a value (lists that are not persistent, `ImageBitmap`, `Preview`, `Renderer`) and none of the
  libraries'. The test is not in fabricator yet: those are changes to its own views.

Since then the chooser of a colour, which was fabricator's alone, is here for any program to choose one with:

| File | Became |
| --- | --- |
| `texture/colour.kt`, and `Rgb` of `texture/model.kt` | `colour` (`prime.colour`): `Rgb`, `LinearColour`, `Numbers`, `Channel`, `ColourModel`, `encoded`, `decoded`, and a range's `at` and `share`. |
| `app/colourfield.kt`'s `ColourChooser` | `ui`'s `ColourChooser` (colourchooser.kt). `PaletteRow` and the window round both (`ColourDialog`, `PaletteDraft`) are fabricator's own and stay. |
| `app/numberfield.kt`, `bitmapOf` of `app/pictures.kt`, `Rgb.color()` of `app/parts.kt` | `ui`'s `NumberField` (numberfield.kt), and `bitmapOf` and `Rgb.color()` (colours.kt). |

- `Channel` is made of its least and its most (`Channel("Hue", "H", 0f, 360f)`), and `range` is worked out from
  them; a model's channels are a `PersistentList`, as is `ColourModel.all`. So a model is a value the Compose
  compiler proves, and the chooser's parts are given one. Nothing of fabricator's makes a `Channel`.
- `Rgb.read` took a sign for one of the six digits (`-3a6ea`); it takes six digits only. `Rgb`'s serial name is
  `prime.colour.Rgb`, and it is written `#rrggbb` as before, so a texture file reads as it did.
- `written(value, places)` is `NumberField`'s own here and is not public. fabricator's sliders (`parts.kt`) write
  their numbers with it, so it stays in fabricator.
- `ColourChooser` takes a `modifier`, and an `opacity` with `opacityBefore` and `onOpacity` for a colour that can
  be seen through. fabricator's colours have none and say none: the chooser is as it was. `Color.rgb()` is the
  other way from `Rgb.color()`, and `DrawScope.checkered()` the squares under what can be seen through.
- fabricator's `ColourTest` is `colour`'s, and what `ColourDialogTest` asked of the chooser itself is `ui`'s
  `ColourChooserTest`; what it asks of the window and the palette stays.
- Not done in fabricator yet: its copies are still there. Deleting them is `implementation("dev.primelibs:colour")`
  in `texture` and the imports (`fabricator.texture.Rgb` and the rest to `prime.colour`, `ColourChooser` and
  `NumberField` to `prime.ui`).

## xira

Done (xira's `claude/youthful-bardeen-6u8o57`). xira's copies were the oldest, so it changed most.

| Module | Became |
| --- | --- |
| `ffi`, `cli`, `macos`, `dbus`, `concurrent`, `memory`, `window`, `shared`, `ui`, `ktlint-rules`, `build-logic`, the version catalog | Deleted whole. |

Particular to xira:

- Its carried modules kept the packages they were copied under (`prism.window`, `prism.cli`, `concurrent`,
  `memory`), so its imports were moved from four roots.
- The components' list parameters are `PersistentList`s: what the workbench hands them is made one where it is
  handed over (`Screen.entries.toPersistentList()`, `persistentListOf(Act(…))`).
- `UiTheme` is `PrimeTheme`; `Typography`'s `listing` is `content`.
- The palette's file-type colours stayed with prism. The workbench had borrowed three of them for meanings of
  its own (a living language, a worn name, a foreign one) and has them as its own now
  (`workbench/view/hues.kt`), with the room its tables' columns keep.
- The steps a window is zoomed through are `settings`' `Look.SCALES`.
- The workbench's root took the keyboard back by hand when nothing had it; that is `Modifier.keyboardHome()`.
- `rememberSystemDark` is a few lines in the app over `appearance`'s `desktopColorScheme()`, which also answers
  on macOS.
- The window shown when the workbench's own fails was `ui`'s `DialogWindow`; it is `settings`'
  `SettingsWindow`, which is the same window.
- `synchronized(writing)` around the session's file is a `Guarded`.
- `linguistics/history/digest.kt` lists the packages whose classes a world is made of: `memory.` there is
  `prime.memory.`.
- xira has no stability check today; taking the one-line test will report what its own composables are given.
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
