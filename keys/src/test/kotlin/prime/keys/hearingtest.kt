package prime.keys

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.awt.Container
import java.awt.event.InputEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * A window as it hears its keys: composed headless around an editor (the content, which types), a tree (content
 * too, which does not), a text field that is neither, and a button, then pressed and typed at through Compose's own
 * test input, and what it was told each press does checked.
 */
@OptIn(ExperimentalTestApi::class)
class HearingTest {
	/** What the window was told was done, in order; and what it says of each, whether it did anything. */
	private val heard = mutableListOf<Bindable>()
	private val chords = mutableListOf<Chord>()
	private var does: (Bindable) -> Boolean = { true }

	/**
	 * What is in the editor and in the field, and the characters the tree was told were typed. The two are Compose's
	 * two text fields, the one that keeps its own text and the one given its text, which read their keys apart.
	 */
	private val edited = TextFieldState()
	private var fielded by mutableStateOf(TextFieldValue())
	private val letters = mutableListOf<Char>()
	private val editor: String get() = edited.text.toString()
	private val field: String get() = fielded.text

	/** What the window binds, the window open over it, and whether its field is shown. */
	private var bindings by mutableStateOf(Act.DEFAULT)
	private var modal by mutableStateOf<Scope.Modal?>(null)
	private var shown by mutableStateOf(true)
	private var treed by mutableStateOf(true)
	private val used = mutableListOf<Boolean>()

	// A value-based field, as the application's are, beside the one that keeps its own text.
	@Suppress("DEPRECATION")
	@Composable
	private fun Window() {
		HearingKeys(
			bindings,
			Modifier.fillMaxSize().usedBy { used += it },
			modal,
			onAction = { action, chord ->
				heard += action
				chords += chord
				does(action)
			},
		) {
			Column {
				BasicTextField(
					edited,
					Modifier.heardAs(EDITOR).testTag("editor").size(200.dp, 60.dp),
				)
				// A tree that goes to a node by the letters typed, as a listing does: told of each after its press.
				Box(
					(if (treed) Modifier.heardAs(TREE) else Modifier)
						.testTag("tree")
						.size(200.dp, 60.dp)
						.onKeyEvent {
							if (it.type == KeyEventType.Unknown)
								letters += it.utf16CodePoint.toChar()

							false
						}.focusable(),
				)
				if (shown)
					BasicTextField(
						fielded,
						{ fielded = it },
						Modifier.typedIn().testTag("field").size(200.dp, 30.dp),
					)
				Box(Modifier.testTag("button").size(200.dp, 30.dp).focusable())
			}
		}
	}

	/** [test] run on the window. */
	private fun windowed(test: ComposeUiTest.() -> Unit) =
		runComposeUiTest {
			setContent { Window() }
			test()
		}

	/** What has the keyboard. */
	private fun ComposeUiTest.focused(): SemanticsNodeInteraction = onNode(isFocused())

	/** The keyboard put in what is tagged [tag]. */
	private fun ComposeUiTest.keyboardIn(tag: String) {
		onNodeWithTag(tag).requestFocus()
		waitForIdle()
	}

	private fun ComposeUiTest.press(key: Key) = focused().performKeyInput { pressKey(key) }

	/** [key] pressed with Ctrl held, on whatever has the keyboard. */
	private fun ComposeUiTest.ctrl(key: Key) =
		focused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(key) } }

	/** [key] pressed with Shift held. */
	private fun ComposeUiTest.shift(key: Key) =
		focused().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(key) } }

	/**
	 * [key] pressed as a real keyboard sends it: down, then the [character] it types, then up. Compose's test keyboard
	 * sends only the first and last, so the character is sent as the window would have it, from an AWT event, through
	 * a maker of key events Compose keeps for itself (which may change with Compose's version, as this test would).
	 */
	private fun ComposeUiTest.typing(
		key: Key,
		character: Char,
		ctrl: Boolean = false,
		shift: Boolean = false,
	) {
		val held = listOfNotNull(Key.CtrlLeft.takeIf { ctrl }, Key.ShiftLeft.takeIf { shift })

		focused().performKeyInput { (held + key).forEach { keyDown(it) } }
		typed(key, character, ctrl, shift)
		focused().performKeyInput { (held + key).reversed().forEach { keyUp(it) } }
		waitForIdle()
	}

	/** The [character] typed alone, as the window tells of one: after the press of [key], or with no press at all. */
	@OptIn(InternalComposeUiApi::class)
	private fun ComposeUiTest.typed(
		key: Key,
		character: Char,
		ctrl: Boolean = false,
		shift: Boolean = false,
	) {
		val mask =
			(if (ctrl) InputEvent.CTRL_DOWN_MASK else 0) or
				(if (shift) InputEvent.SHIFT_DOWN_MASK else 0)

		focused().performKeyPress(
			KeyEvent(
				key,
				KeyEventType.Unknown,
				character.code,
				isCtrlPressed = ctrl,
				isShiftPressed = shift,
				nativeEvent =
					java.awt.event.KeyEvent(
						Container(),
						java.awt.event.KeyEvent.KEY_TYPED,
						0,
						mask,
						java.awt.event.KeyEvent.VK_UNDEFINED,
						character,
					),
			),
		)
		waitForIdle()
	}

	/** What the window was told was done since this was last asked. */
	private fun told(): List<Bindable> = heard.toList().also { heard.clear() }

	@Test
	fun aChordWithCtrlIsHeardInAFieldAndTypesNothingIntoIt() =
		windowed {
			keyboardIn("field")

			// A letter typed is the field's: what a key types does reach it.
			typing(Key.N, 'n')
			assertEquals("n", field)
			assertEquals(emptyList<Bindable>(), told())

			// Ctrl+= types its "=" as well, and that goes nowhere; Ctrl+0 its "0".
			typing(Key.Equals, '=', ctrl = true)
			assertEquals(listOf(Act.ZoomIn), told())
			typing(Key.Zero, '0', ctrl = true)
			assertEquals(listOf(Act.ZoomReset), told())
			// Nor does the character of a chord with Ctrl that is bound to nothing.
			typing(Key.Nine, '9', ctrl = true)
			assertEquals(emptyList<Bindable>(), told())
			assertEquals("n", field)
			// A character that comes with no press of its own (composed, or pasted by the system) is typed, whatever
			// the key pressed and let go before it was taken for.
			press(Key.F5)
			assertEquals(listOf(Act.Refresh), told())
			typed(Key.Unknown, 'é')
			assertEquals("né", field)

			// The same in the editor, which is the content, and types.
			keyboardIn("editor")
			typing(Key.N, 'n')
			typing(Key.Equals, '=', ctrl = true)
			assertEquals(listOf(Act.ZoomIn), told())
			assertEquals("n", editor)

			// A function key from anywhere.
			for (tag in listOf("editor", "tree", "field", "button")) {
				keyboardIn(tag)
				press(Key.F5)
				assertEquals(listOf(Act.Refresh), told(), tag)
			}
		}

	@Test
	fun aWindowsPlainKeyIsHeardOnlyWhereNoTextIsTyped() =
		windowed {
			// Backspace is the node above; in a field, and in the editor, it deletes a character.
			keyboardIn("field")
			typing(Key.N, 'n')
			typing(Key.O, 'o')
			press(Key.Backspace)
			assertEquals("n", field)
			keyboardIn("editor")
			typing(Key.N, 'n')
			typing(Key.O, 'o')
			press(Key.Backspace)
			assertEquals("n", editor)
			assertEquals(emptyList<Bindable>(), told())

			keyboardIn("button")
			press(Key.Backspace)
			assertEquals(listOf(Act.Parent), told())
			keyboardIn("tree")
			press(Key.Backspace)
			assertEquals(listOf(Act.Parent), told())

			// A letter bound to the window: typed in a field, and done where nothing is typed, when its character
			// is the chord's and goes nowhere (the tree would go to a node by it).
			bindings = bindings.bound(Act.ToggleTree, 0, chord("J"))
			waitForIdle()
			typing(Key.J, 'j')
			assertEquals(listOf(Act.ToggleTree), told())
			assertEquals(emptyList<Char>(), letters)
			typing(Key.K, 'k')
			assertEquals(listOf('k'), letters)
			keyboardIn("field")
			typing(Key.J, 'j')
			assertEquals("nj", field)
			assertEquals(emptyList<Bindable>(), told())
		}

	@Test
	fun theContentsKeysAreHeardWhileItHasTheKeyboardBeforeItSeesThem() =
		windowed {
			// The editor's: Ctrl+Enter runs, and types no line into it.
			keyboardIn("editor")
			typing(Key.N, 'n')
			ctrl(Key.Enter)
			assertEquals(listOf(Act.Run), told())
			assertEquals("n", editor)
			// Enter alone is the editor's own.
			press(Key.Enter)
			assertEquals(emptyList<Bindable>(), told())
			assertEquals("n\n", editor)
			// Nowhere else: not in a field, nor in the tree, which is another part of the content.
			for (tag in listOf("field", "tree", "button")) {
				keyboardIn(tag)
				ctrl(Key.Enter)
				assertEquals(emptyList<Bindable>(), told(), tag)
			}

			// The tree's, plain keys among them: Space, whose character is then not a letter typed in it.
			keyboardIn("tree")
			typing(Key.Spacebar, ' ')
			assertEquals(listOf(Act.Expand), told())
			assertEquals(emptyList<Char>(), letters)
			press(Key.F2)
			ctrl(Key.C)
			press(Key.Delete)
			shift(Key.Delete)
			assertEquals(listOf(Act.Rename, Act.Copy, Act.Remove, Act.Erase), told())
			// Its cursor moves by its key, whatever is held with it, and the window is told what was.
			chords.clear()
			press(Key.DirectionDown)
			shift(Key.DirectionDown)
			ctrl(Key.MoveHome)
			assertEquals(listOf(Act.MoveDown, Act.MoveDown, Act.First), told())
			assertEquals(listOf(chord("Down"), chord("Shift+Down"), chord("Ctrl+Home")), chords)
			// None of them from the editor or a field, where the same keys are the text's.
			for (tag in listOf("editor", "field", "button")) {
				keyboardIn(tag)
				press(Key.Spacebar)
				press(Key.F2)
				ctrl(Key.C)
				press(Key.DirectionDown)
				assertEquals(emptyList<Bindable>(), told(), tag)
			}
		}

	@Test
	fun whatIsLeftOverIsHeardOnlyWhereWhateverHasTheKeyboardDoesNotUseTheKey() =
		windowed {
			// A field undoes its own typing: the window's undo is not heard from it, and is from a button.
			keyboardIn("field")
			typing(Key.N, 'n')
			ctrl(Key.Z)
			assertEquals(emptyList<Bindable>(), told())
			keyboardIn("button")
			ctrl(Key.Z)
			assertEquals(listOf(Act.Undo), told())

			// Escape, which a field does nothing with, is heard from it; and from the editor.
			for (tag in listOf("field", "editor", "tree", "button")) {
				keyboardIn(tag)
				press(Key.Escape)
				assertEquals(listOf(Act.Stop), told(), tag)
			}

			// Shift+1 goes to a bookmark, unless a field types it: there it is a "!".
			keyboardIn("field")
			fielded = TextFieldValue()
			waitForIdle()
			typing(Key.One, '!', shift = true)
			assertEquals("!", field)
			assertEquals(emptyList<Bindable>(), told())
			keyboardIn("tree")
			typing(Key.One, '!', shift = true)
			assertEquals(listOf(Act.Bookmark), told())
			assertEquals(emptyList<Char>(), letters)
		}

	@Test
	fun whileAWindowIsOpenOverTheRestOnlyItsOwnKeysAreHeard() =
		windowed {
			modal = PALETTE
			waitForIdle()
			keyboardIn("field")

			press(Key.DirectionRight)
			press(Key.Enter)
			press(Key.Escape)
			assertEquals(listOf(Act.ShowActions, Act.Choose, Act.Close), told())
			// Nothing bound behind it: not a window's chord, nor what is left over.
			press(Key.F5)
			ctrl(Key.S)
			ctrl(Key.Z)
			assertEquals(emptyList<Bindable>(), told())
			// And what is typed is its field's.
			typing(Key.N, 'n')
			assertEquals("n", field)

			// What it has nothing to do with just now is left to its field: the right arrow, to move the caret.
			does = { it != Act.ShowActions }
			press(Key.DirectionRight)
			assertEquals(listOf(Act.ShowActions), told())

			// Closed, the keys are what they are behind it again.
			does = { true }
			modal = null
			waitForIdle()
			press(Key.DirectionRight)
			press(Key.Escape)
			press(Key.F5)
			assertEquals(listOf(Act.Stop, Act.Refresh), told())
		}

	@Test
	fun whatAChordDoesIsTriedInTurnUntilOneHasSomethingToDo() =
		windowed {
			// F2 renames a node, and reads again, as a file written by hand might say.
			bindings = bindings.with(Act.Refresh, listOf(chord("F2")))
			waitForIdle()
			keyboardIn("tree")

			press(Key.F2)
			assertEquals(listOf(Act.Rename), told())
			// With no node to rename, it reads again.
			does = { it != Act.Rename }
			press(Key.F2)
			assertEquals(listOf(Act.Rename, Act.Refresh), told())
			// And where nothing bound to a key has anything to do, the key is whatever's has the keyboard: a
			// character typed after it is typed.
			does = { false }
			bindings = bindings.bound(Act.ToggleTree, 0, chord("J"))
			waitForIdle()
			typing(Key.J, 'j')
			assertEquals(listOf(Act.ToggleTree), told())
			assertEquals(listOf('j'), letters)
		}

	@Test
	fun theMousesButtonsAreBoundAsTheKeysAre() =
		windowed {
			bindings = bindings.bound(Act.Back, 0, chord("Mouse Middle"))
			waitForIdle()
			keyboardIn("field")

			onNodeWithTag("tree").performMouseInput {
				press(MouseButton.Tertiary)
				release(MouseButton.Tertiary)
			}
			waitForIdle()
			assertEquals(listOf(Act.Back), told())
			assertEquals(listOf(chord("Mouse Middle")), chords)
			// The two buttons every click is are no chord.
			onNodeWithTag("button").performMouseInput { click() }
			waitForIdle()
			assertEquals(emptyList<Bindable>(), told())

			// While a window is open over the rest, a button bound behind it does nothing.
			modal = PALETTE
			waitForIdle()
			onNodeWithTag("tree").performMouseInput {
				press(MouseButton.Tertiary)
				release(MouseButton.Tertiary)
			}
			waitForIdle()
			assertEquals(emptyList<Bindable>(), told())
		}

	@Test
	fun whatIsGoneWhileItHadTheKeyboardHasItNoLonger() =
		windowed {
			keyboardIn("field")
			press(Key.Backspace)
			assertEquals(emptyList<Bindable>(), told())

			shown = false
			waitForIdle()
			keyboardIn("button")
			press(Key.Backspace)
			assertEquals(listOf(Act.Parent), told())

			// Nor is what stops being the content while it has the keyboard heard as the content after.
			keyboardIn("tree")
			press(Key.Spacebar)
			assertEquals(listOf(Act.Expand), told())
			treed = false
			waitForIdle()
			press(Key.Spacebar)
			assertEquals(emptyList<Bindable>(), told())
		}

	@Test
	fun whichWasUsedLastIsToldAsAKeyOrAButtonGoesDown() =
		windowed {
			keyboardIn("button")
			press(Key.F5)
			assertEquals(listOf(true), used.toList())
			onNodeWithTag("tree").performMouseInput { click() }
			waitForIdle()
			assertEquals(listOf(true, false), used.toList())
			press(Key.Escape)
			assertTrue(used.last())
		}
}
