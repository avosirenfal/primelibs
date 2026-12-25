package prime.keys

import java.awt.event.KeyEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The bindings: a chord written as it is shown and read back as it was; where each action acts (a window's from
 * anywhere only for a chord no text field types); the user's preferences in place of the defaults; and every chord
 * doing one thing.
 */
class BindingsTest {
	private val editor = KeyboardPlace.Content(EDITOR)
	private val tree = KeyboardPlace.Content(TREE)
	private val field = KeyboardPlace.TextField
	private val elsewhere = KeyboardPlace.Elsewhere
	private val everywhere = listOf(editor, tree, field, elsewhere)

	/** What a chord does where nothing bound to it is heard. */
	private val none = emptyList<Bindable>()

	@Test
	fun aChordIsWrittenAsItIsShownAndReadBackAsItWas() {
		assertEquals(
			Chord(Trigger.Key(KeyEvent.VK_F), ctrl = true, shift = true),
			chord("Ctrl+Shift+F"),
		)
		assertEquals("Ctrl+Shift+F", chord("shift+ctrl+f").said(Keyboard.Pc))
		assertEquals("PageUp", chord("PageUp").said(Keyboard.Pc))
		assertEquals("Backspace", chord("Backspace").said(Keyboard.Pc))
		assertEquals("Mouse Back", chord("Mouse Back").said(Keyboard.Pc))
		assertEquals(KeyEvent.VK_ADD, (chord("Ctrl+Add").trigger as Trigger.Key).code)
		assertNull(Chord.parse("Ctrl+NoSuchKey"))
		assertNull(Chord.parse("Hyper+A"))
		// A key AWT has no name for is written by its code, and read back.
		assertEquals("Key60000", Chord(Trigger.Key(60000)).said(Keyboard.Pc))
		assertEquals(Chord(Trigger.Key(60000)), chord("Key60000"))

		// Every default reads back as itself.
		for (action in Act.entries)
			for (default in action.defaultsOn(Keyboard.Pc))
				assertEquals(default, chord(default.said(Keyboard.Pc)), "$action")
	}

	@Test
	fun aWindowsActionActsFromAnywhereOnlyForAChordNoTextFieldTypes() {
		val bindings = Act.DEFAULT

		for (place in everywhere) {
			assertEquals(
				listOf(Act.Refresh),
				bindings.before(chord("F5"), place),
				"$place",
			)
			assertEquals(listOf(Act.Save), bindings.before(chord("Ctrl+S"), place), "$place")
			assertEquals(listOf(Act.Back), bindings.before(chord("Mouse Back"), place), "$place")
			// Heard before whatever has the keyboard, and so not again after it.
			assertEquals(none, bindings.after(chord("F5"), place), "$place")
			// Shift+S types an S: it is nothing's chord.
			assertEquals(none, bindings.heard(chord("Shift+S"), place), "$place")
			// Backspace deletes a character in a text field: it is never taken before one sees it.
			assertEquals(none, bindings.before(chord("Backspace"), place), "$place")
		}

		// Backspace is the node above where no text is typed (the tree, a button), if what has the keyboard leaves it.
		assertEquals(listOf(Act.Parent), bindings.after(chord("Backspace"), tree))
		assertEquals(listOf(Act.Parent), bindings.after(chord("Backspace"), elsewhere))
		assertEquals(none, bindings.after(chord("Backspace"), field))
		assertEquals(none, bindings.after(chord("Backspace"), editor))
		// Escape is left to whatever has the keyboard first, wherever that is.
		for (place in everywhere) {
			assertEquals(none, bindings.before(chord("Escape"), place), "$place")
			assertEquals(listOf(Act.Stop), bindings.after(chord("Escape"), place), "$place")
		}
		// And so is Shift+1, but where text is typed it is a "!", whatever the field says of the key.
		assertEquals(listOf(Act.Bookmark), bindings.after(chord("Shift+1"), tree))
		assertEquals(listOf(Act.Bookmark), bindings.after(chord("Shift+1"), elsewhere))
		assertEquals(none, bindings.after(chord("Shift+1"), field))
		assertEquals(none, bindings.after(chord("Shift+1"), editor))
		// A mouse button is all it does at once: nothing has the keyboard first.
		assertEquals(listOf(Act.Forward), bindings.heard(chord("Mouse Forward"), field))
	}

	@Test
	fun aPartOfAPartOfTheContentHearsWhatIsBoundInBoth() {
		val bindings = Act.DEFAULT
		// An outline of the editor's text: no text is typed in it, and it is the editor's still.
		val outline = Scope.Content("outline", within = EDITOR)
		val place = KeyboardPlace.Content(outline)

		assertTrue(place.isIn(outline) && place.isIn(EDITOR))
		assertFalse(place.isIn(TREE) || editor.isIn(outline))
		assertEquals(listOf(Act.Run), bindings.before(chord("Ctrl+Enter"), place))
		// What is bound in one may not be bound in the other too, as it may in a part that is no part of it.
		assertTrue(outline.meets(EDITOR) && EDITOR.meets(outline))
		assertFalse(outline.meets(TREE) || TREE.meets(EDITOR))
		// And it takes a plain key, which the part it is of can not.
		assertTrue(outline.takes(chord("Delete")) && !EDITOR.takes(chord("Delete")))
	}

	@Test
	fun theContentsActionsAreHeardWhileTheContentHasTheKeyboard() {
		val bindings = Act.DEFAULT

		// The editor types: what is bound in it is heard before it sees the key, for a chord no text field types.
		assertEquals(listOf(Act.Run), bindings.before(chord("Ctrl+Enter"), editor))
		assertEquals(none, bindings.after(chord("Ctrl+Enter"), editor))
		for (place in listOf(tree, field, elsewhere))
			assertEquals(none, bindings.heard(chord("Ctrl+Enter"), place), "$place")

		// The tree types nothing: its plain keys are its own, where what has the keyboard in it leaves them.
		assertEquals(listOf(Act.Expand), bindings.after(chord("Space"), tree))
		assertEquals(listOf(Act.Remove), bindings.after(chord("Delete"), tree))
		assertEquals(listOf(Act.Rename), bindings.before(chord("F2"), tree))
		assertEquals(listOf(Act.Copy), bindings.before(chord("Ctrl+C"), tree))
		// A text field copies its text, the editor too; and a field inside the tree (a name typed over) is a field.
		for (place in listOf(editor, field, elsewhere)) {
			assertEquals(none, bindings.heard(chord("Ctrl+C"), place), "$place")
			assertEquals(none, bindings.heard(chord("Space"), place), "$place")
			assertEquals(none, bindings.heard(chord("F2"), place), "$place")
		}

		// The cursor moves by its key, Shift and Ctrl saying how it chooses.
		assertEquals(listOf(Act.MoveDown), bindings.after(chord("Down"), tree))
		assertEquals(listOf(Act.MoveDown), bindings.after(chord("Shift+Down"), tree))
		assertEquals(listOf(Act.First), bindings.after(chord("Ctrl+Home"), tree))
		assertEquals(none, bindings.before(chord("Ctrl+Home"), tree))
		assertEquals(none, bindings.heard(chord("Shift+Down"), editor))

		// A node's own Shift chord before the move it would otherwise be.
		val moving = bindings.with(Act.Remove, listOf(chord("Shift+Down")))

		assertEquals(listOf(Act.Remove, Act.MoveDown), moving.after(chord("Shift+Down"), tree))

		// Content that types can be given only what no text field types; content that does not, anything.
		assertTrue(EDITOR.takes(chord("Ctrl+Enter")))
		assertTrue(EDITOR.takes(chord("F6")))
		assertTrue(EDITOR.takes(chord("Mouse Middle")))
		for (typed in listOf("Enter", "Tab", "K", "Shift+K", "Backspace", "Down"))
			assertFalse(EDITOR.takes(chord(typed)), typed)
		for (any in listOf("Enter", "K", "Ctrl+K", "Down"))
			assertTrue(TREE.takes(chord(any)) && Scope.Window.takes(chord(any)), any)
	}

	@Test
	fun aWindowOpenOverTheRestHearsItsOwnKeysAndNothingElseDoes() {
		val bindings = Act.DEFAULT

		// Closed, its keys are whatever they are behind it: Escape cancels, and the right arrow is nothing's.
		assertEquals(listOf(Act.Stop), bindings.heard(chord("Escape"), field))
		assertEquals(none, bindings.heard(chord("Right"), field))

		// Open, they are its own, heard before its field sees them, and nothing bound behind it is heard.
		for (place in everywhere) {
			assertEquals(listOf(Act.Close), bindings.before(chord("Escape"), place, PALETTE))
			assertEquals(listOf(Act.ShowActions), bindings.before(chord("Right"), place, PALETTE))
			assertEquals(listOf(Act.Choose), bindings.heard(chord("Enter"), place, PALETTE))
			assertEquals(none, bindings.after(chord("Escape"), place, PALETTE))
			assertEquals(none, bindings.heard(chord("F5"), place, PALETTE))
			assertEquals(none, bindings.heard(chord("Ctrl+S"), place, PALETTE))
			assertEquals(none, bindings.heard(chord("Mouse Back"), place, PALETTE))
		}

		// Its keyboard is always in its field: it can be given nothing that types a character, and hears none.
		for (typed in listOf("K", "Shift+K", "5", "Space", "Comma"))
			assertFalse(PALETTE.takes(chord(typed)), typed)
		for (taken in listOf("Ctrl+K", "Alt+5", "F4", "Enter", "Down", "Tab", "Mouse Middle"))
			assertTrue(PALETTE.takes(chord(taken)), taken)

		val typed = bindings.with(Act.ShowActions, listOf(chord("K")))

		assertEquals(none, typed.heard(chord("K"), elsewhere, PALETTE))

		// One whose keyboard is not hears a key that types, but not while a field in it has the keyboard.
		val menu = Scope.Modal("menu")
		val item = Custom("item", menu, "K")
		val items = Bindings.of(listOf(item), Keyboard.Pc)

		assertTrue(menu.takes(chord("K")))
		assertEquals(listOf(item), items.before(chord("K"), elsewhere, menu))
		assertEquals(none, items.before(chord("K"), field, menu))
		assertEquals(none, items.heard(chord("K"), elsewhere))

		// A chord can be one thing here and another in the window behind: neither takes it from the other.
		assertTrue(bindings.clashes(Act.Close, chord("Escape")).isEmpty())
		assertTrue(bindings.clashes(Act.ShowActions, chord("F5")).isEmpty())
		assertEquals(listOf(Act.Close), bindings.clashes(Act.ShowActions, chord("Escape")))
		assertEquals(
			listOf(chord("F5"), chord("Ctrl+R")),
			bindings.bound(Act.ShowActions, 0, chord("F5")).of(Act.Refresh),
		)
		// So can it in one part of the content and in another, which never have the keyboard together; but what is
		// the window's is heard in both.
		assertTrue(bindings.clashes(Act.Run, chord("F2")).isEmpty())
		assertEquals(listOf(Act.Rename), bindings.clashes(Act.Refresh, chord("F2")))
		assertEquals(listOf(Act.Refresh), bindings.clashes(Act.Run, chord("F5")))
		assertEquals(listOf(Act.Stop), bindings.clashes(Act.Rename, chord("Escape")))
	}

	@Test
	fun theUsersBindingsTakeTheDefaultsPlaceAndOnlyTheDifferencesAreKept() {
		val written =
			mapOf(
				Act.Save.name to listOf("Ctrl+Space"),
				Act.Back.name to listOf("Mouse Back"),
				Act.Refresh.name to emptyList(),
				"NoLongerAnAction" to listOf("Ctrl+Q"),
				Act.Open.name to listOf("Ctrl+O", "not a chord"),
			)

		val bindings = Bindings.of(Act.entries, written, Keyboard.Pc)

		assertEquals(listOf(Act.Save), bindings.before(chord("Ctrl+Space"), field))
		assertEquals(none, bindings.before(chord("Ctrl+S"), field))
		assertEquals(none, bindings.before(chord("Alt+Left"), field))
		assertEquals(none, bindings.before(chord("F5"), field))
		assertEquals(listOf(Act.Forward), bindings.before(chord("Alt+Right"), field))
		// What is written that reads as no chord is left out; what is left is the action's defaults, and not kept.
		assertEquals(listOf(chord("Ctrl+O")), bindings.of(Act.Open))
		assertEquals(
			mapOf(
				"Save" to listOf("Ctrl+Space"),
				"Back" to listOf("Mouse Back"),
				"Refresh" to emptyList<String>(),
			),
			bindings.differences(),
		)
		assertEquals(emptyMap<String, List<String>>(), Act.DEFAULT.differences())
		// What is kept reads back as what it was kept from.
		assertEquals(bindings, Bindings.of(Act.entries, bindings.differences(), Keyboard.Pc))
		assertEquals(bindings.actions, Act.entries)
	}

	@Test
	fun aChordTheUserGaveOneActionIsNotAlsoTheDefaultOfAnother() {
		// F5 written for saving, and nothing written for reading again, which comes with it: the user's is what it
		// does, and reading again keeps what else it comes with.
		val bindings =
			Bindings.of(Act.entries, mapOf(Act.Save.name to listOf("Ctrl+S", "F5")), Keyboard.Pc)

		assertEquals(listOf(Act.Save), bindings.before(chord("F5"), field))
		assertEquals(listOf(chord("Ctrl+R")), bindings.of(Act.Refresh))
		assertTrue(bindings.clashes(Act.Save, chord("F5")).isEmpty())
		// Which the preferences then say, written again.
		assertEquals(listOf("Ctrl+R"), bindings.differences()["Refresh"])

		// What is heard only in the palette keeps its default: Escape written for another of the window's is not it.
		val escaped =
			Bindings.of(Act.entries, mapOf(Act.Refresh.name to listOf("Escape")), Keyboard.Pc)

		assertEquals(emptyList<Chord>(), escaped.of(Act.Stop))
		assertEquals(listOf(chord("Escape")), escaped.of(Act.Close))

		// A move's key written for another action, with Shift held, is taken from the move: it claims it with Shift.
		val shifted =
			Bindings.of(Act.entries, mapOf(Act.Rename.name to listOf("Shift+Down")), Keyboard.Pc)

		assertEquals(emptyList<Chord>(), shifted.of(Act.MoveDown))

		// What the user wrote for two actions is both's, as written: the first listed is tried first.
		val twice =
			Bindings.of(
				Act.entries,
				mapOf(Act.Save.name to listOf("F6"), Act.Open.name to listOf("F6")),
				Keyboard.Pc,
			)

		assertEquals(listOf(Act.Open, Act.Save), twice.before(chord("F6"), elsewhere))
		assertEquals(Act.Open, twice.action(chord("F6")))
	}

	@Test
	fun aChordWrittenTwiceForAnActionIsOneOfItsChords() {
		// A preferences file written by hand: the same chord twice, once in another case.
		val bindings =
			Bindings.of(
				Act.entries,
				mapOf(Act.Refresh.name to listOf("F5", "Ctrl+R", "F5", "ctrl+r")),
				Keyboard.Pc,
			)

		assertEquals(listOf(chord("F5"), chord("Ctrl+R")), bindings.of(Act.Refresh))
	}

	/** What a drag in the tree does: done while its chord is held. */
	private object Drag : Bindable {
		override val key = "Drag"
		override val label = "Drag"
		override val group = Groups.Tree
		override val scope = TREE
		override val defaults = listOf(Chord(Trigger.Mouse(MouseButton.Left)))
		override val held = true
	}

	@Test
	fun whatIsDoneWhileAChordIsHeldIsNotDoneByPressingIt_AndIsFoundWhateverIsHeldWithIt() {
		val left = Chord(Trigger.Mouse(MouseButton.Left))
		val bindings = Bindings.of(Act.entries + Drag, emptyMap(), Keyboard.Pc)
		val tree = KeyboardPlace.Content(TREE)

		assertEquals("Mouse Left", left.said(Keyboard.Pc))
		assertEquals(left, Chord.parse("Mouse Left", Keyboard.Pc))
		assertEquals(emptyList<Bindable>(), bindings.heard(left, tree))
		assertEquals(listOf<Bindable>(Drag), bindings.holding(left))
		// Shift with it is the same drag, Shift saying how; until Shift with it is bound to something of its own.
		assertEquals(listOf<Bindable>(Drag), bindings.holding(left.copy(shift = true)))

		// A key does it as a button does, and is then no longer what it was.
		val space = bindings.bound(Drag, 0, chord("Space"))

		assertEquals(listOf<Bindable>(Drag), space.holding(chord("Space")))
		assertEquals(emptyList<Bindable>(), space.heard(chord("Space"), tree))
		assertEquals(emptyList<Chord>(), space.of(Act.Expand))
		assertEquals(emptyList<Bindable>(), space.holding(left))
	}

	@Test
	fun aChordDoesOneThing() {
		val bindings = Act.DEFAULT

		assertEquals(listOf(Act.Refresh), bindings.clashes(Act.Save, chord("F5")))
		assertTrue(bindings.clashes(Act.Refresh, chord("F5")).isEmpty())
		// A move claims its key with Shift and Ctrl too.
		assertEquals(
			listOf(Act.MoveDown),
			bindings.clashes(Act.Rename, chord("Shift+Down")),
		)
		assertFalse(bindings.clashes(Act.Rename, chord("Ctrl+Shift+Q")).isNotEmpty())
		// No two defaults clash.
		for (action in Act.entries)
			for (default in action.defaultsOn(Keyboard.Pc))
				assertEquals(
					emptyList<Act>(),
					bindings.clashes(action, default),
					"$action $default",
				)
		// And each can be given what it comes with.
		for (action in Act.entries)
			for (default in action.defaultsOn(Keyboard.Pc))
				assertTrue(action.scope.takes(default), "$action $default")
	}

	@Test
	fun aChordBoundIsTakenFromWhateverHadItAndPutBackByItsDefaults() {
		val bindings = Act.DEFAULT

		// Saving given F5, which reading again had: in the place of its first chord.
		val given = bindings.bound(Act.Save, 0, chord("F5"))

		assertEquals(listOf(chord("F5")), given.of(Act.Save))
		assertEquals(listOf(chord("Ctrl+R")), given.of(Act.Refresh))
		assertEquals(listOf(Act.Save), given.before(chord("F5"), elsewhere))

		// Past its last, one more; and the same chord again is the one it has.
		val added = given.bound(Act.Save, 7, chord("Mouse Middle"))

		assertEquals(listOf(chord("F5"), chord("Mouse Middle")), added.of(Act.Save))
		assertEquals(added, added.bound(Act.Save, 1, chord("Mouse Middle")))
		assertEquals(listOf(chord("Mouse Middle")), added.unbound(Act.Save, 0).of(Act.Save))

		// A move is bound to its key alone, and takes the key, whatever is held with it, from what had it.
		val moved = bindings.bound(Act.MoveDown, 0, chord("Shift+Delete"))

		assertEquals(listOf(chord("Delete")), moved.of(Act.MoveDown))
		assertEquals(emptyList<Chord>(), moved.of(Act.Remove))
		assertEquals(emptyList<Chord>(), moved.of(Act.Erase))

		// An action's defaults back are its own alone; every one's are the bindings as they come.
		assertEquals(Act.Save.defaultsOn(Keyboard.Pc), added.reset(Act.Save).of(Act.Save))
		assertEquals(listOf(chord("Ctrl+R")), added.reset(Act.Save).of(Act.Refresh))
		assertTrue(added.changed(Act.Refresh) && !bindings.changed(Act.Refresh))
		assertEquals(bindings, added.defaults())
		// The actions stay in the order they are listed, whatever is done to them.
		assertEquals(Act.entries, added.reset(Act.Save).unbound(Act.Back, 0).actions)
		assertEquals(
			mapOf("Save" to listOf("F5", "Mouse Middle"), "Refresh" to listOf("Ctrl+R")),
			added.differences(),
		)
	}

	@Test
	fun aMacsChordsAreMadeWithCommandAndSaidInItsNames() {
		fun mac(text: String) =
			Chord.parse(text, Keyboard.Mac) ?: error("“$text” is not a chord")

		assertEquals(Chord(Trigger.Key(KeyEvent.VK_C), meta = true), mac("Primary+C"))
		assertEquals(
			Chord(Trigger.Key(KeyEvent.VK_C), ctrl = true),
			Chord.parse("Primary+C", Keyboard.Pc),
		)
		assertEquals(
			"Ctrl+Option+Shift+Cmd+F",
			mac("Command+Shift+Option+Control+F").said(Keyboard.Mac),
		)
		assertEquals("Alt+Meta+Left", mac("Option+Cmd+Left").said(Keyboard.Pc))
		// A file written on one platform reads on the other.
		assertEquals(mac("Alt+Meta+Left"), Chord.parse("Option+Cmd+Left", Keyboard.Pc))

		val defaults = Bindings.of(Act.entries, Keyboard.Mac)

		assertEquals(Keyboard.Mac, defaults.keyboard)
		assertEquals(listOf(mac("Cmd+C")), defaults.of(Act.Copy))
		assertEquals(
			listOf(mac("Cmd+OpenBracket"), mac("Mouse Back")),
			defaults.of(Act.Back),
		)
		assertEquals(listOf(mac("Cmd+Comma")), defaults.of(Act.Preferences))
		// Cmd+H is the system's: it hides the application.
		assertNull(defaults.action(mac("Cmd+H")))
		// Option moves the cursor without choosing, and Cmd with an arrow is the node above.
		assertEquals(listOf(Act.MoveDown), defaults.after(mac("Option+Down"), tree))
		assertEquals(listOf(Act.Parent), defaults.before(mac("Cmd+Up"), tree))
		for (action in Act.entries)
			for (default in defaults.of(action)) {
				assertEquals(default, mac(default.said(Keyboard.Mac)), "$action")
				assertEquals(
					emptyList<Act>(),
					defaults.clashes(action, default),
					"$action $default",
				)
			}
		assertEquals(emptyMap<String, List<String>>(), defaults.differences())

		// What differs is written in the Mac's names, and read back on it.
		val bound = defaults.bound(Act.Save, 0, mac("Cmd+Option+S"))

		assertEquals(mapOf("Save" to listOf("Option+Cmd+S")), bound.differences())
		assertEquals(bound, Bindings.of(Act.entries, bound.differences(), Keyboard.Mac))
	}
}

/** An action of no application's: one made for a test, bound in [scope] to what is [written]. */
internal data class Custom(
	override val key: String,
	override val scope: Scope,
	val written: String,
) : Bindable {
	override val label: String get() = key
	override val group: KeyGroup get() = Groups.Palette
	override val defaults: List<Chord> get() = listOf(chord(written))
}
