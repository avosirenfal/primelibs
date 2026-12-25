package prime.keys

/*
 * An application's actions, as the tests bind them: a window with an editor as its content, a tree beside it, and a
 * palette of commands that opens over both. Nothing in the module knows them; they are what an application would say.
 */

/** The groups the actions are in, in the order they are listed. */
internal object Groups {
	val Places = KeyGroup("Navigation")
	val Completion = KeyGroup("Completion")
	val History = KeyGroup("History")
	val View = KeyGroup("View")
	val Project = KeyGroup("Project")
	val Tree = KeyGroup("Tree", "Hold Shift to extend the selection.")
	val Palette = KeyGroup("Command palette")
}

/** The editor: the content, which types. */
internal val EDITOR = Scope.Content("editor", types = true)

/** The tree beside it: content too, which types nothing. */
internal val TREE = Scope.Content("tree")

/** The palette of commands, open over the window: its keyboard is always in its field. */
internal val PALETTE = Scope.Modal("command palette", types = true)

/** Everything the application does from the keyboard or a mouse button, with the chords that do it by default. */
internal enum class Act(
	override val label: String,
	override val scope: Scope,
	override val group: KeyGroup,
	private vararg val written: String,
) : Bindable {
	Back("Back", Scope.Window, Groups.Places, "Alt+Left", "Mouse Back"),
	Forward("Forward", Scope.Window, Groups.Places, "Alt+Right", "Mouse Forward"),

	// Bound to a key a text field types with, beside one it does not.
	Parent("Parent node", Scope.Window, Groups.Places, "Alt+Up", "Backspace"),
	Run("Run completion", EDITOR, Groups.Completion, "Primary+Enter"),
	Stop("Cancel completion", Scope.Leftover, Groups.Completion, "Escape"),
	Undo("Undo", Scope.Leftover, Groups.History, "Primary+Z"),
	Redo("Redo", Scope.Leftover, Groups.History, "Primary+Shift+Z", "Primary+Y"),
	Refresh("Refresh", Scope.Window, Groups.View, "F5", "Primary+R"),
	ZoomIn(
		"Zoom in",
		Scope.Window,
		Groups.View,
		"Primary+Equals",
		"Primary+Plus",
		"Primary+Add",
	),
	ZoomOut("Zoom out", Scope.Window, Groups.View, "Primary+Minus", "Primary+Subtract"),
	ZoomReset("Reset zoom", Scope.Window, Groups.View, "Primary+0", "Primary+NumPad0"),
	ToggleTree("Toggle tree", Scope.Window, Groups.View),

	// Unless a field types the key, which Shift and a digit are.
	Bookmark("Go to bookmark", Scope.Leftover, Groups.Places, "Shift+1"),
	Open("Open project", Scope.Window, Groups.Project, "Primary+O"),
	Save("Save project", Scope.Window, Groups.Project, "Primary+S"),
	Preferences("Preferences", Scope.Window, Groups.Project, "Primary+P"),
	MoveUp("Move up", TREE, Groups.Tree, "Up"),
	MoveDown("Move down", TREE, Groups.Tree, "Down"),
	First("Go to first", TREE, Groups.Tree, "Home"),
	Expand("Expand or collapse", TREE, Groups.Tree, "Space"),
	Rename("Rename node", TREE, Groups.Tree, "F2"),
	Copy("Copy node", TREE, Groups.Tree, "Primary+C"),
	Remove("Delete node", TREE, Groups.Tree, "Delete"),
	Erase("Delete node and its children", TREE, Groups.Tree, "Shift+Delete"),

	// The palette's own, heard while it is open and nowhere else: the same keys are other things behind it.
	ShowActions("Show actions", PALETTE, Groups.Palette, "Right"),
	Choose("Run command", PALETTE, Groups.Palette, "Enter"),
	Close("Close palette", PALETTE, Groups.Palette, "Escape"),
	;

	override val key: String get() = name

	override val moves: Boolean get() = this in MOVES

	/** The chords that do it by default on [keyboard]: a Mac's own where it has them ([MAC]), and these otherwise. */
	override fun defaultsOn(keyboard: Keyboard): List<Chord> {
		val chosen = MAC[this].takeIf { keyboard == Keyboard.Mac } ?: written.toList()

		return defaultChords(name, chosen, keyboard)
	}

	override val defaults: List<Chord> by lazy { defaultsOn(Keyboard.current) }

	companion object {
		/** Where a Mac's chords are not the others' with Command for Ctrl. */
		private val MAC: Map<Act, List<String>> by lazy {
			mapOf(
				Back to listOf("Primary+OpenBracket", "Mouse Back"),
				Forward to listOf("Primary+CloseBracket", "Mouse Forward"),
				Parent to listOf("Primary+Up"),
				Redo to listOf("Primary+Shift+Z"),
				Preferences to listOf("Primary+Comma"),
			)
		}

		/** What moves the tree's cursor. */
		private val MOVES: Set<Act> by lazy { setOf(MoveUp, MoveDown, First) }

		/** The actions as they come, pressed on a PC's keyboard, whatever platform the tests run on. */
		val DEFAULT: Bindings by lazy { Bindings.of(entries, Keyboard.Pc) }
	}
}

/** [text] as a chord, in a PC's names. */
internal fun chord(text: String): Chord =
	Chord.parse(text, Keyboard.Pc) ?: error("“$text” is not a chord")
