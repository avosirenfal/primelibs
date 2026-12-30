package prime.editor

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.nativeKeyLocation
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.Container
import java.awt.event.InputEvent
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.measureTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.text.Change
import prime.text.Rope
import prime.text.Selection
import prime.ui.Palette
import prime.ui.PrimeTheme
import java.awt.event.KeyEvent as Awt

/**
 * The editor with a caller around it that does what the program will: keeps the text, makes each change it is told
 * of to its own text, and gives the editor that. It is composed headless, and typed at as the program's window
 * types (a key, and then what the key typed, told of apart), and as Compose's own tests do (a key that says its
 * character itself).
 */
@OptIn(ExperimentalTestApi::class)
class EditorTest {
	/** The caller's text and which document it is, and what the caller makes of a text it has changed. */
	private var rope by mutableStateOf(Rope.EMPTY)
	private var session by mutableStateOf("one")
	private var enabled by mutableStateOf(true)
	private var options by mutableStateOf(EditorOptions(wrap = false))
	private var made: ((String) -> String)? = null

	/** The caller's text as a string: given as one, it is a text made anew, as one read from a file is. */
	private var text: String
		get() = rope.toString()
		set(value) {
			rope = Rope.of(value)
		}

	/** What the caller does about what it is told, after its own text is changed: a paste, say. */
	private var answered: (EditorEvent) -> Unit = {}

	/** The keys the caller takes for itself, and every key it was asked about. */
	private var takes: (KeyEvent) -> Boolean = { false }
	private val asked = mutableListOf<KeyEvent>()

	private val events = mutableListOf<EditorEvent>()
	private val controller = EditorController()
	private val clock = TestTimeSource()

	/** What was seen from outside the editor: wheels it left alone, and presses of the other button. */
	private var wheels = 0
	private var menus = 0

	/** What the caller was told since this was last asked. */
	private fun told(): List<EditorEvent> = events.toList().also { events.clear() }

	private fun replaced(): List<EditorEvent.Replaced> =
		told().filterIsInstance<EditorEvent.Replaced>()

	/** The editor around [start], with the keyboard, and [test] done to it. */
	private fun edited(start: String = "", test: ComposeUiTest.() -> Unit) =
		runComposeUiTest {
			text = start
			setContent {
				PrimeTheme {
					CompositionLocalProvider(LocalEditorTime provides clock) {
						Box(
							Modifier.size(400.dp, 300.dp).pointerInput(Unit) {
								awaitPointerEventScope {
									while (true) {
										val event = awaitPointerEvent(PointerEventPass.Main)
										val free = event.changes.none { it.isConsumed }

										if (event.type == PointerEventType.Scroll && free)
											wheels++
										if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed &&
											free
										)
											menus++
									}
								}
							},
						) {
							Editor(
								rope,
								onEvent = { event ->
									events += event
									if (event is EditorEvent.Replaced) {
										val changed = rope.changed(Change(event.from, event.until, event.text))

										rope = made?.let { Rope.of(it(changed.toString())) } ?: changed
									}
									answered(event)
								},
								Modifier.fillMaxSize().testTag("editor"),
								controller,
								session,
								options = options,
								// Lines of 30 pixels, of characters about 12 wide: where a pointer is, is known.
								style =
									TextStyle(
										fontFamily = FontFamily.Monospace,
										fontSize = 20.sp,
										lineHeight = 30.sp,
									),
								enabled = enabled,
								onKey = {
									asked += it
									takes(it)
								},
							)
						}
					}
				}
			}
			controller.focus()
			waitForIdle()
			events.clear()
			asked.clear()
			test()
			waitForIdle()
			// Whatever was done, the editor holds the caller's text.
			assertEquals(text, shown())
		}

	private fun ComposeUiTest.editor(): SemanticsNodeInteraction = onNodeWithTag("editor")

	/** The text the editor itself holds. */
	private fun ComposeUiTest.shown(): String {
		waitForIdle()

		return editor().fetchSemanticsNode().config[EditorText]().toString()
	}

	private fun mask(ctrl: Boolean, shift: Boolean, alt: Boolean): Int =
		(if (ctrl) InputEvent.CTRL_DOWN_MASK else 0) or
			(if (shift) InputEvent.SHIFT_DOWN_MASK else 0) or
			(if (alt) InputEvent.ALT_DOWN_MASK else 0)

	/** [key] pressed or let go, as the window tells of it: with no character. */
	@OptIn(InternalComposeUiApi::class)
	private fun ComposeUiTest.key(
		key: Key,
		down: Boolean,
		ctrl: Boolean = false,
		shift: Boolean = false,
		alt: Boolean = false,
	) {
		editor().performKeyPress(
			KeyEvent(
				key,
				if (down)
					KeyEventType.KeyDown
				else
					KeyEventType.KeyUp,
				Awt.CHAR_UNDEFINED.code,
				isCtrlPressed = ctrl,
				isAltPressed = alt,
				isShiftPressed = shift,
				nativeEvent =
					Awt(
						Container(),
						if (down) Awt.KEY_PRESSED else Awt.KEY_RELEASED,
						0,
						mask(ctrl, shift, alt),
						key.nativeKeyCode,
						Awt.CHAR_UNDEFINED,
						key.nativeKeyLocation,
					),
			),
		)
	}

	/** One code unit typed, as the window tells of it: after the key, with Ctrl never said. */
	@OptIn(InternalComposeUiApi::class)
	private fun ComposeUiTest.typed(
		unit: Char,
		ctrl: Boolean = false,
		shift: Boolean = false,
		alt: Boolean = false,
	) {
		editor().performKeyPress(
			KeyEvent(
				Key.Unknown,
				KeyEventType.Unknown,
				unit.code,
				isCtrlPressed = ctrl,
				isAltPressed = alt,
				isShiftPressed = shift,
				nativeEvent =
					Awt(Container(), Awt.KEY_TYPED, 0, mask(ctrl, shift, alt), Awt.VK_UNDEFINED, unit),
			),
		)
	}

	/** [key] struck, typing [types] if anything: all the window tells of it, in its order. */
	private fun ComposeUiTest.struck(
		key: Key,
		types: String = "",
		ctrl: Boolean = false,
		shift: Boolean = false,
		alt: Boolean = false,
	) {
		key(key, down = true, ctrl, shift, alt)
		// The window never says Ctrl was held of what was typed.
		types.forEach { typed(it, ctrl = false, shift, alt) }
		key(key, down = false, ctrl, shift, alt)
		waitForIdle()
	}

	/** [text] typed with no keys told of: what a dead key, a compose key or a picker of characters types. */
	private fun ComposeUiTest.entered(text: String) {
		text.forEach { typed(it) }
		waitForIdle()
	}

	@Test
	fun whatIsTypedIsToldAsOneChangeACharacter_AndTheCallersTextIsWhatTheEditorHolds() =
		edited {
			struck(Key.H, "h")
			entered("é")
			struck(Key.L, "l")
			struck(Key.L, "l")
			struck(Key.O, "o")
			struck(Key.Spacebar, " ")
			// A character of two code units comes as two tellings, and is typed as one character.
			entered("😀")

			assertEquals("héllo 😀", text)
			assertEquals("héllo 😀", shown())
			assertEquals(
				listOf(
					EditorEvent.Replaced(0, 0, "h", false, Selection(1)),
					EditorEvent.Replaced(1, 1, "é", true, Selection(2)),
					EditorEvent.Replaced(2, 2, "l", true, Selection(3)),
					EditorEvent.Replaced(3, 3, "l", true, Selection(4)),
					EditorEvent.Replaced(4, 4, "o", true, Selection(5)),
					EditorEvent.Replaced(5, 5, " ", true, Selection(6)),
					EditorEvent.Replaced(6, 6, "😀", true, Selection(8)),
				),
				told(),
			)
			assertEquals(Selection(8), controller.selection)
		}

	@Test
	fun halfACharacterIsNeverTyped() =
		edited {
			// A second half with no first, and a first half that nothing follows but a letter.
			typed('\uDE00')
			typed('\uD83D')
			typed('a')
			// And what only says what to do: nothing of a text.
			typed('\u0008')
			typed('\u001B')
			typed('\u007F')
			typed('\r')
			waitForIdle()

			assertEquals("a", text)
			assertEquals(listOf(EditorEvent.Replaced(0, 0, "a", false, Selection(1))), told())
		}

	@Test
	fun aShortcutsKeyTypesNothing_HoweverItsCharacterIsToldOf() =
		edited("text") {
			// Ctrl+S is nothing of the editor's; its character comes all the same, with Ctrl not said.
			struck(Key.S, "s", ctrl = true)
			// Or with Ctrl said, as another window would tell of it.
			typed('s', ctrl = true)
			typed('\u0013', ctrl = true)
			// Alt and a letter is a menu's.
			struck(Key.F, "f", alt = true)
			waitForIdle()

			assertEquals("text", text)
			assertEquals(emptyList<EditorEvent>(), told())

			// Ctrl and Alt together are what makes a layout's third level on Windows: that types.
			struck(Key.Q, "@", ctrl = true, alt = true)
			assertEquals("text@", text)
		}

	@Test
	fun rubbingOutAndBreakingLinesChangeTheStretchesTheySay() =
		edited("hello\nwor😀ld") {
			controller.select(Selection(5))
			waitForIdle()
			struck(Key.Backspace)
			assertEquals(listOf(EditorEvent.Replaced(4, 5, "", false, Selection(4))), told())
			// The line's end is taken out as a character is.
			struck(Key.Delete)
			assertEquals(listOf(EditorEvent.Replaced(4, 5, "", false, Selection(4))), told())
			assertEquals("hellwor😀ld", text)

			struck(Key.Enter)
			assertEquals(listOf(EditorEvent.Replaced(4, 4, "\n", false, Selection(5))), told())
			struck(Key.Backspace)
			assertEquals(listOf(EditorEvent.Replaced(4, 5, "", false, Selection(4))), told())

			// A character of two code units is rubbed out whole, from either side.
			controller.select(Selection(9))
			waitForIdle()
			struck(Key.Backspace)
			assertEquals(listOf(EditorEvent.Replaced(7, 9, "", false, Selection(7))), told())
			assertEquals("hellworld", text)
			controller.select(Selection(4))
			text = "hell😀world"
			waitForIdle()
			struck(Key.Delete)
			assertEquals(listOf(EditorEvent.Replaced(4, 6, "", false, Selection(4))), told())

			// What is selected is replaced by what is typed, and rubbed out as one.
			controller.select(Selection(0, 4))
			waitForIdle()
			struck(Key.J, "J", shift = true)
			assertEquals(listOf(EditorEvent.Replaced(0, 4, "J", false, Selection(1))), told())
			controller.select(Selection(6, 1))
			waitForIdle()
			struck(Key.Backspace)
			assertEquals(listOf(EditorEvent.Replaced(1, 6, "", false, Selection(1))), told())
			assertEquals("J", text)

			// Nothing to rub out: nothing told.
			struck(Key.Delete)
			controller.select(Selection(0))
			waitForIdle()
			struck(Key.Backspace)
			assertEquals(emptyList<EditorEvent>(), told())

			struck(Key.Tab)
			assertEquals(listOf(EditorEvent.Replaced(0, 0, "\t", false, Selection(1))), told())
		}

	@Test
	fun aWordIsRubbedOutWithCtrl() =
		edited("one two three") {
			struck(Key.Backspace, ctrl = true)
			assertEquals("one two ", text)
			controller.select(Selection(0))
			waitForIdle()
			told()
			struck(Key.Delete, ctrl = true)

			val change = replaced().single()

			assertEquals(0, change.from)
			assertFalse(change.joined)
			assertTrue(text == "two " || text == " two ", text)
		}

	@Test
	fun typingGoesOnFromTypingUntilTheCaretMovesOrThereIsAPause() =
		edited {
			fun joined(): List<Boolean> = replaced().map { it.joined }

			struck(Key.A, "a")
			clock += 200.milliseconds
			struck(Key.B, "b")
			clock += 600.milliseconds
			struck(Key.C, "c")
			assertEquals(listOf(false, true, true), joined())

			// A pause.
			clock += 800.milliseconds
			struck(Key.D, "d")
			struck(Key.E, "e")
			assertEquals(listOf(false, true), joined())

			// The caret moved, though back to where it was.
			struck(Key.DirectionLeft)
			struck(Key.DirectionRight)
			struck(Key.F, "f")
			struck(Key.G, "g")
			assertEquals(listOf(false, true), joined())

			// Rubbing out goes on from rubbing out, and not from typing; nor typing from rubbing out.
			struck(Key.Backspace)
			struck(Key.Backspace)
			struck(Key.Backspace)
			struck(Key.H, "h")
			struck(Key.I, "i")
			assertEquals(listOf(false, true, true, false, true), joined())
			clock += 1.seconds
			struck(Key.Backspace)
			assertEquals(listOf(false), joined())

			// A line broken stands alone, and so does what is typed after it.
			struck(Key.J, "j")
			struck(Key.Enter)
			struck(Key.K, "k")
			struck(Key.L, "l")
			assertEquals(listOf(false, false, false, true), joined())

			// What replaces a selection stands alone, and what is typed after goes on from it.
			controller.select(Selection(0, 2))
			waitForIdle()
			struck(Key.M, "m")
			struck(Key.N, "n")
			assertEquals(listOf(false, true), joined())

			// A caret put elsewhere by the caller ends it, and so does a text changed by the caller.
			controller.select(Selection(2))
			waitForIdle()
			struck(Key.O, "o")
			struck(Key.P, "p")
			text += "!"
			waitForIdle()
			struck(Key.Q, "q")
			assertEquals(listOf(false, true, false), joined())
			// Deleting forward goes on from nothing.
			struck(Key.Delete)
			struck(Key.Delete)
			assertEquals(listOf(false, false), joined())
		}

	@Test
	fun theCallersOwnChangeIsShown_AndNothingIsToldOfTheTextForIt() =
		edited("hello") {
			text = "Xhello"

			assertEquals("Xhello", shown())
			// The caret was at the end, and is: which is told, as the editor moved it.
			assertEquals(listOf<EditorEvent>(EditorEvent.Selected(Selection(6))), told())
			assertEquals(Selection(6), controller.selection)

			text = "Xhel"
			assertEquals("Xhel", shown())
			assertEquals(listOf<EditorEvent>(EditorEvent.Selected(Selection(4))), told())

			// What is typed next goes where the caret came to.
			struck(Key.A, "a")
			assertEquals("Xhela", text)
			assertEquals(listOf(EditorEvent.Replaced(4, 4, "a", false, Selection(5))), told())

			// A change before the caret leaves it between the same characters, and one after it does nothing to it.
			controller.select(Selection(2))
			waitForIdle()
			text = "__Xhela"
			assertEquals("__Xhela", shown())
			assertEquals(Selection(4), controller.selection)
			text = "__Xhela!!"
			waitForIdle()
			assertEquals(Selection(4), controller.selection)
			struck(Key.B, "b")
			assertEquals("__Xhbela!!", text)
		}

	@Test
	fun aCallerThatMakesWhatIsTypedSomethingElseIsShownWhatItMade_AndToldNothingMore() =
		edited {
			made = { it.uppercase() }
			struck(Key.A, "a")
			struck(Key.B, "b")
			struck(Key.C, "c")

			assertEquals("ABC", text)
			assertEquals("ABC", shown())
			// Each key told once, as typed: what the caller made of it is the caller's, and typing goes on.
			assertEquals(
				listOf<EditorEvent>(
					EditorEvent.Replaced(0, 0, "a", false, Selection(1)),
					EditorEvent.Replaced(1, 1, "b", true, Selection(2)),
					EditorEvent.Replaced(2, 2, "c", true, Selection(3)),
				),
				told(),
			)
			assertEquals(Selection(3), controller.selection)

			// Made shorter: the caret is where what was made ends.
			made = { it.replace("--", "—") }
			struck(Key.Minus, "-")
			struck(Key.Minus, "-")
			assertEquals("ABC—", text)
			assertEquals("ABC—", shown())
			struck(Key.D, "d")
			assertEquals("ABC—d", text)
			told()

			// Refused altogether: the editor shows what the caller has.
			made = { "ABC—d" }
			struck(Key.E, "e")
			struck(Key.Backspace)
			assertEquals("ABC—d", shown())
			assertEquals(2, replaced().size)
		}

	@Test
	fun anotherSessionIsAnotherDocument() =
		edited("first") {
			struck(Key.A, "a")
			told()
			session = "two"
			text = "a second\ndocument"

			assertEquals("a second\ndocument", shown())
			// The caret is at its end, which is told; nothing is told of its text.
			assertEquals(listOf<EditorEvent>(EditorEvent.Selected(Selection(17))), told())
			assertEquals(Selection(17), controller.selection)
			// What is typed next does not go on from what was typed in the other.
			struck(Key.B, "b")
			assertEquals(listOf(EditorEvent.Replaced(17, 17, "b", false, Selection(18))), told())

			// Another document, and the caret where the caller says.
			session = "three"
			text = "third"
			controller.select(Selection(1, 3))
			assertEquals("third", shown())
			assertEquals(Selection(1, 3), controller.selection)
			assertEquals(emptyList<EditorEvent>(), told())
			struck(Key.C, "c")
			assertEquals("tcrd", text)
		}

	@Test
	fun aSessionThatChangesAsTheAnswerToAChangeIsTheSameTextCarriedOn() =
		edited("hello") {
			// The caller copies what is edited before it is changed, as it does what must not be changed itself.
			answered = {
				if (it is EditorEvent.Replaced)
					session = "a copy"
			}
			controller.select(Selection(2))
			waitForIdle()
			struck(Key.A, "a")
			assertEquals("heallo", shown())
			assertEquals(Selection(3), controller.selection)
			answered = {}
			struck(Key.B, "b")
			assertEquals(
				listOf(
					EditorEvent.Replaced(2, 2, "a", false, Selection(3)),
					EditorEvent.Replaced(3, 3, "b", true, Selection(4)),
				),
				told(),
			)
		}

	@Test
	fun theCaretIsPutWhereTheCallerSays_AndWhatIsTypedGoesThere() =
		edited("hello world") {
			controller.select(Selection(5))
			// What was asked for is what is selected at once, for whoever reads it.
			assertEquals(Selection(5), controller.selection)
			waitForIdle()
			// And nothing is told of a caret the caller put there itself.
			assertEquals(emptyList<EditorEvent>(), told())
			struck(Key.Comma, ",")
			assertEquals("hello, world", text)

			// Past the text is its end.
			controller.select(Selection(99))
			waitForIdle()
			assertEquals(Selection(12), controller.selection)
			struck(Key.One, "!", shift = true)
			assertEquals("hello, world!", text)
		}

	@Test
	fun copyingCuttingPastingAndUndoingAreOnlyAskedFor() =
		edited("hello world") {
			controller.select(Selection(0, 5))
			waitForIdle()

			val chosen = Selection(0, 5)

			struck(Key.C, "c", ctrl = true)
			struck(Key.X, "x", ctrl = true)
			struck(Key.V, "v", ctrl = true)
			struck(Key.Z, "z", ctrl = true)
			struck(Key.Z, "Z", ctrl = true, shift = true)
			struck(Key.Y, "y", ctrl = true)
			struck(Key.Insert, ctrl = true)
			struck(Key.Delete, shift = true)
			struck(Key.Insert, shift = true)

			assertEquals(
				listOf(
					EditorEvent.Copy(chosen),
					EditorEvent.Cut(chosen),
					EditorEvent.Paste(chosen),
					EditorEvent.Undo,
					EditorEvent.Redo,
					EditorEvent.Redo,
					EditorEvent.Copy(chosen),
					EditorEvent.Cut(chosen),
					EditorEvent.Paste(chosen),
				),
				told(),
			)
			// Nothing was done: not to the text, and not to what is selected.
			assertEquals("hello world", text)
			assertEquals("hello world", shown())
			assertEquals(chosen, controller.selection)

			// The same from keys that say their characters themselves, as Compose's tests press them.
			editor().performKeyInput {
				withKeyDown(Key.CtrlLeft) {
					pressKey(Key.C)
					pressKey(Key.X)
					pressKey(Key.V)
					pressKey(Key.Z)
					withKeyDown(Key.ShiftLeft) { pressKey(Key.Z) }
				}
			}
			waitForIdle()
			assertEquals(
				listOf(
					EditorEvent.Copy(chosen),
					EditorEvent.Cut(chosen),
					EditorEvent.Paste(chosen),
					EditorEvent.Undo,
					EditorEvent.Redo,
				),
				told(),
			)
			assertEquals("hello world", text)
		}

	@Test
	fun aCallerPastesAndUndoesByGivingAnotherTextAndSayingWhereTheCaretGoes() =
		edited("hello world") {
			answered = { event ->
				if (event is EditorEvent.Paste) {
					rope =
						rope.replaced(event.selection.from, event.selection.until, "PASTED\ntext")
					controller.select(Selection(event.selection.from + 11))
				}
				if (event is EditorEvent.Undo) {
					text = "hello world"
					controller.select(Selection(6, 11))
				}
			}
			controller.select(Selection(6, 11))
			waitForIdle()
			struck(Key.V, "v", ctrl = true)

			assertEquals("hello PASTED\ntext", shown())
			assertEquals(Selection(17), controller.selection)
			assertEquals(listOf<EditorEvent>(EditorEvent.Paste(Selection(6, 11))), told())
			// What is typed after a paste does not go on from anything.
			struck(Key.A, "a")
			assertEquals(listOf(EditorEvent.Replaced(17, 17, "a", false, Selection(18))), told())

			struck(Key.Z, "z", ctrl = true)
			assertEquals("hello world", shown())
			assertEquals(Selection(6, 11), controller.selection)
			assertEquals(listOf<EditorEvent>(EditorEvent.Undo), told())
		}

	@Test
	fun aKeyTheCallerTakesDoesNothingInTheEditor_NorTypes() =
		edited("text") {
			takes = { it.key == Key.A || it.key == Key.Enter || it.key == Key.C }
			struck(Key.A, "a")
			struck(Key.Enter)
			struck(Key.C, "c", ctrl = true)
			assertEquals("text", text)
			assertEquals(emptyList<EditorEvent>(), told())
			// It was asked about every one of them: the keys down and up, and what they typed.
			assertEquals(
				listOf(
					KeyEventType.KeyDown,
					KeyEventType.Unknown,
					KeyEventType.KeyUp,
					KeyEventType.KeyDown,
					KeyEventType.KeyUp,
					KeyEventType.KeyDown,
					KeyEventType.Unknown,
					KeyEventType.KeyUp,
				),
				asked.map { it.type },
			)

			// A key it does not take is the editor's.
			struck(Key.B, "b")
			assertEquals("textb", text)
			// And the same of keys that say their own characters.
			editor().performKeyInput {
				pressKey(Key.A)
				pressKey(Key.D)
			}
			assertEquals("textbd", shown())
		}

	@Test
	fun keysThatSayTheirOwnCharactersTypeThem() =
		edited {
			editor().performKeyInput {
				pressKey(Key.A)
				withKeyDown(Key.ShiftLeft) { pressKey(Key.B) }
				pressKey(Key.Enter)
				pressKey(Key.C)
				pressKey(Key.C)
				pressKey(Key.Backspace)
			}

			assertEquals("aB\nc", shown())
			assertEquals("aB\nc", text)
			assertEquals(
				listOf(
					EditorEvent.Replaced(0, 0, "a", false, Selection(1)),
					EditorEvent.Replaced(1, 1, "B", true, Selection(2)),
					EditorEvent.Replaced(2, 2, "\n", false, Selection(3)),
					EditorEvent.Replaced(3, 3, "c", false, Selection(4)),
					EditorEvent.Replaced(4, 4, "c", true, Selection(5)),
					EditorEvent.Replaced(4, 5, "", false, Selection(4)),
				),
				told(),
			)
		}

	@Test
	fun theCaretIsMovedByTheKeys_AndWhereItCameToIsToldOnceAFrame() =
		edited("one two\nthree four\nfive") {
			fun at(): Selection {
				waitForIdle()

				return controller.selection
			}

			controller.select(Selection(0))
			waitForIdle()
			struck(Key.DirectionRight)
			assertEquals(Selection(1), at())
			assertEquals(listOf<EditorEvent>(EditorEvent.Selected(Selection(1))), told())
			struck(Key.DirectionRight, ctrl = true)
			assertEquals(Selection(3), at())
			struck(Key.MoveEnd)
			assertEquals(Selection(7), at())
			struck(Key.DirectionDown)
			assertEquals(Selection(15), at())
			struck(Key.MoveHome)
			assertEquals(Selection(8), at())
			struck(Key.DirectionLeft)
			assertEquals(Selection(7), at())
			struck(Key.MoveEnd, ctrl = true)
			assertEquals(Selection(23), at())
			struck(Key.MoveHome, ctrl = true, shift = true)
			assertEquals(Selection(23, 0), at())
			struck(Key.Escape)
			assertEquals(Selection(0), at())
			struck(Key.A, "a", ctrl = true)
			assertEquals(Selection(0, 23), at())
			struck(Key.DirectionRight, shift = true)
			assertEquals(Selection(0, 23), at())
			struck(Key.DirectionLeft, shift = true)
			assertEquals(Selection(0, 22), at())
			told()

			// Three moves before a frame is drawn are told as where they came to; the controller always knows.
			struck(Key.MoveEnd, ctrl = true)
			assertEquals(Selection(23), at())
			told()
			mainClock.autoAdvance = false
			key(Key.DirectionLeft, down = true)
			key(Key.DirectionLeft, down = true)
			assertEquals(Selection(21), controller.selection)
			key(Key.DirectionLeft, down = true)
			assertEquals(Selection(20), controller.selection)
			mainClock.autoAdvance = true
			waitForIdle()
			assertEquals(listOf<EditorEvent>(EditorEvent.Selected(Selection(20))), told())
			assertEquals("one two\nthree four\nfive", text)
		}

	@Test
	fun thePointerPutsTheCaretSelectsAndTakesTheKeyboard() =
		edited("alpha beta gamma\nsecond line here\nthird") {
			// Lines are 30 tall under 8 of room, and characters some 12 wide after 12 of room.
			editor().performMouseInput { click(Offset(390f, 53f)) }
			waitForIdle()
			assertEquals(Selection(33), controller.selection)
			assertEquals(listOf<EditorEvent>(EditorEvent.Selected(Selection(33))), told())

			editor().performMouseInput { doubleClick(Offset(105f, 23f)) }
			waitForIdle()
			assertEquals(Selection(6, 10), controller.selection)

			editor().performMouseInput {
				moveTo(Offset(2f, 23f))
				press()
				moveTo(Offset(200f, 40f))
				moveTo(Offset(390f, 53f))
				release()
			}
			waitForIdle()
			assertEquals(Selection(0, 33), controller.selection)

			// Below the last line is the last line.
			editor().performMouseInput { click(Offset(390f, 280f)) }
			waitForIdle()
			assertEquals(Selection(39), controller.selection)

			// The other button puts the caret there, and is left for a menu to be opened on.
			editor().performMouseInput { click(Offset(2f, 23f), MouseButton.Secondary) }
			waitForIdle()
			assertEquals(Selection(0), controller.selection)
			assertEquals(1, menus)
			// Not where it is in what is selected.
			controller.select(Selection(0, 10))
			waitForIdle()
			editor().performMouseInput { click(Offset(40f, 23f), MouseButton.Secondary) }
			waitForIdle()
			assertEquals(Selection(0, 10), controller.selection)
			assertEquals(2, menus)
		}

	@Test
	fun pressesWithShiftAndThreeTogetherSelectToThereAndTheLine() =
		edited("alpha beta gamma\nsecond line here\nthird") {
			controller.select(Selection(2))
			waitForIdle()
			editor().performKeyInput { keyDown(Key.ShiftLeft) }
			editor().performMouseInput { click(Offset(300f, 53f)) }
			editor().performKeyInput { keyUp(Key.ShiftLeft) }
			waitForIdle()
			assertEquals(Selection(2, 33), controller.selection)

			editor().performMouseInput {
				click(Offset(105f, 53f))
				advanceEventTime(100)
				click(Offset(105f, 53f))
				advanceEventTime(100)
				click(Offset(105f, 53f))
			}
			waitForIdle()
			assertEquals(17, controller.selection.from)
			assertTrue(controller.selection.until in 33..34, "${controller.selection}")

			// A page down and a page up: nine lines of thirty in three hundred, less one.
			controller.select(Selection(0))
			waitForIdle()
			struck(Key.PageDown)
			waitForIdle()
			assertEquals(Selection(34), controller.selection)
			struck(Key.PageUp, shift = true)
			waitForIdle()
			assertEquals(Selection(34, 0), controller.selection)
		}

	@Test
	fun theWheelWithShiftScrollsALineThatIsWiderThanItsRoomAcross() =
		edited("a line " + "that goes on ".repeat(20) + "\nshort") {
			fun clicked(): Long {
				editor().performMouseInput { click(Offset(200f, 23f)) }
				waitForIdle()

				return controller.selection.head
			}

			controller.select(Selection(0))
			waitForIdle()

			val before = clicked()

			editor().performKeyInput { keyDown(Key.ShiftLeft) }
			editor().performMouseInput { scroll(4f) }
			editor().performKeyInput { keyUp(Key.ShiftLeft) }
			mainClock.advanceTimeBy(1_000)
			waitForIdle()

			// Four notches of three lines of thirty pixels, in characters of twelve or so.
			val after = clicked()

			assertTrue(after - before in 25..35, "$before to $after")
			assertEquals(0, wheels)
			// The caret typed at past the edge is scrolled to.
			struck(Key.MoveEnd)
			struck(Key.X, "x")
			assertTrue(clicked() > 200)
		}

	@Test
	fun theEditorTakesTheKeyboardWhenPressedOrAsked_AndNotByItself() =
		runComposeUiTest {
			text = "text"
			setContent {
				PrimeTheme {
					Box(Modifier.size(400.dp, 300.dp)) {
						Editor(rope, { events += it }, Modifier.fillMaxSize().testTag("editor"), controller)
					}
				}
			}
			waitForIdle()
			editor().assertIsNotFocused()
			editor().performMouseInput { click(Offset(50f, 20f)) }
			waitForIdle()
			editor().assertIsFocused()
		}

	@Test
	fun theWheelScrollsTheText_AndIsLeftAloneWithCtrl() =
		edited((1..200).joinToString("\n") { "line $it" }) {
			fun clicked(): Long {
				editor().performMouseInput { click(Offset(300f, 100f)) }
				waitForIdle()

				return controller.selection.head
			}

			// The caret is at the end, which is what is in sight.
			val low = clicked()

			editor().performMouseInput { scroll(-20f) }
			mainClock.advanceTimeBy(1_000)
			waitForIdle()

			val high = clicked()

			assertTrue(high < low - 100, "$high is above $low")
			assertEquals(0, wheels)

			editor().performMouseInput { scroll(20f) }
			mainClock.advanceTimeBy(1_000)
			waitForIdle()
			assertEquals(low, clicked())

			// With Ctrl, the wheel is whoever zooms's.
			editor().performKeyInput { keyDown(Key.CtrlLeft) }
			editor().performMouseInput { scroll(-20f) }
			editor().performKeyInput { keyUp(Key.CtrlLeft) }
			mainClock.advanceTimeBy(1_000)
			waitForIdle()
			assertEquals(1, wheels)
			assertEquals(low, clicked())

			// A place asked for is scrolled to, the caret left where it is.
			controller.reveal(0)
			waitForIdle()
			assertEquals(low, controller.selection.head)
			assertTrue(clicked() < 100)
		}

	@Test
	fun theCaretIsDrawnOnlyWhileTheEditorHasTheKeyboard() =
		runComposeUiTest {
			val accent = Palette.Light.accent.toArgb()

			fun carets(): Int {
				waitForIdle()

				val drawn = editor().captureToImage().toPixelMap()

				return (0 until drawn.width).sumOf { x ->
					(0 until drawn.height).count { y -> drawn[x, y].toArgb() == accent }
				}
			}

			text = "text"
			setContent {
				PrimeTheme {
					Column {
						Box(Modifier.size(400.dp, 200.dp)) {
							Editor(
								rope,
								{ events += it },
								Modifier.fillMaxSize().testTag("editor"),
								controller,
							)
						}
						Box(Modifier.size(40.dp).testTag("other").focusable())
					}
				}
			}
			assertEquals(0, carets())
			controller.focus()
			assertTrue(carets() > 10, "a caret of ${carets()} pixels")
			onNodeWithTag("other").requestFocus()
			assertEquals(0, carets())
		}

	@Test
	fun theCaretBlinksWhileNothingIsDone_AndIsLitWhileSomethingIs() =
		staged(Stage("text")) {
			fun lit(): Boolean = drawn().count(Palette.Light.accent) > 10

			// Lit, then not, then lit again, half a second and a little each.
			assertTrue(lit())
			ui.mainClock.advanceTimeBy(540)
			assertFalse(lit())
			ui.mainClock.advanceTimeBy(540)
			assertTrue(lit())
			ui.mainClock.advanceTimeBy(540)
			assertFalse(lit())

			// Typed at, it is lit at once, and stays lit as long as typing goes on.
			doing { type("a") }
			assertTrue(lit())
			repeat(5) {
				ui.mainClock.advanceTimeBy(300)
				doing { type("b") }
				assertTrue(lit())
			}
			// And so it is when it is moved.
			ui.mainClock.advanceTimeBy(540)
			assertFalse(lit())
			doing { step(forward = false, word = false, extended = false) }
			assertTrue(lit())
			ui.mainClock.advanceTimeBy(300)
			assertTrue(lit())
		}

	@Test
	fun aTextOfAMillionCharactersIsShownAndTypedIntoWithinAFrame() =
		edited(
			buildString {
				var line = 0

				while (length < 1_000_000)
					append(
						"line ",
					).append(line++).append(" of a text long enough to be a book, typed into\n")
			},
		) {
			val length = rope.length

			controller.select(Selection(length / 2))
			waitForIdle()
			// Warmed up, as an editor in use is.
			repeat(40) { struck(Key.A, "a") }

			val typed = 100
			val took = measureTime { repeat(typed) { struck(Key.B, "b") } }

			println(
				"editor: a key typed into ${rope.length} characters, shown and answered: ${took / typed}",
			)
			assertEquals(length + 140, rope.length)
			assertEquals(Selection(length / 2 + 140), controller.selection)
			assertTrue(took / typed < 16.milliseconds, "a key took ${took / typed}")

			val moved = measureTime { repeat(typed) { struck(Key.DirectionUp) } }

			println(
				"editor: the caret moved a line in ${rope.length} characters: ${moved / typed}",
			)
		}

	@Test
	fun anEditorThatIsNotEnabledShowsItsTextAndTakesNothing() =
		runComposeUiTest {
			text = "text"
			setContent {
				PrimeTheme {
					Box(Modifier.size(400.dp, 300.dp)) {
						Editor(
							rope,
							{ events += it },
							Modifier.fillMaxSize().testTag("editor"),
							controller,
							enabled = false,
						)
					}
				}
			}
			controller.focus()
			waitForIdle()
			editor().performMouseInput { click(Offset(20f, 20f)) }
			waitForIdle()
			// Nothing has the keyboard: a key is nobody's.
			typed('a')
			waitForIdle()
			assertEquals("text", shown())
			assertEquals(Selection(4), controller.selection)
			assertTrue(events.none { it is EditorEvent.Replaced })
		}
}
