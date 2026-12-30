package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import kotlinx.collections.immutable.persistentListOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.text.Change
import prime.text.Rope
import prime.text.Selection
import prime.text.Selections
import prime.text.changed
import prime.text.selected

/**
 * More than one caret, where the editor's caller asks for them; how a caret is drawn; and what a caller that takes
 * the keys for itself asks of the editor in their place: what is selected, what it made of the text, which lines
 * are in sight and where the text is scrolled to.
 */
@OptIn(ExperimentalTestApi::class)
class CaretsTest {
	private val many = EditorOptions(wrap = false, multiple = true)

	private val three = "one two\none two\none two"

	/** Carets at [at], the last of them the primary. */
	private fun carets(vararg at: Int): Selections = Selections.of(at.map { Selection(it) })

	private fun Staged.chosen(): List<Pair<Int, Int>> =
		ui.runOnIdle { editing.selections.ranges.map { it.anchor.toInt() to it.head.toInt() } }

	private fun Staged.text(): String = ui.runOnIdle { stage.rope.toString() }

	/** What the caller was told since this was last asked. */
	private fun Staged.told(): List<EditorEvent> {
		ui.waitForIdle()

		return stage.events.toList().also { stage.events.clear() }
	}

	/** [keys] pressed in the editor, one after another, with [held] down. */
	private fun Staged.pressed(keys: List<Key>, held: Key? = null) {
		ui.onNodeWithTag(Stage.TAG).performKeyInput {
			for (key in keys)
				if (held == null)
					pressKey(key)
				else
					withKeyDown(held) { pressKey(key) }
		}
		ui.waitForIdle()
	}

	private fun Staged.pressed(key: Key, held: Key? = null) = pressed(listOf(key), held)

	/** The pointer pressed at the place before column [column] of [line], with Alt held where [alt]. */
	private fun Staged.pointed(line: Int, column: Int, alt: Boolean = false) {
		val node = ui.onNodeWithTag(Stage.TAG)

		if (alt)
			node.performKeyInput { keyDown(Key.AltLeft) }
		node.performMouseInput {
			advanceEventTime(1_000)
			click(Offset(12f + 12f * column + 1f, 8f + Stage.LINE * line + 15f))
		}
		if (alt)
			node.performKeyInput { keyUp(Key.AltLeft) }
		ui.waitForIdle()
	}

	@Test
	fun thereIsOneCaretUnlessTheCallerAsksForMore() =
		staged(Stage(three)) {
			stage.controller.select(carets(0, 8, 16))
			ui.waitForIdle()
			assertEquals(listOf(16 to 16), chosen())
			assertEquals(carets(16), stage.controller.selections)

			// A press with Alt held is a press; nothing adds a caret.
			pointed(0, 2, alt = true)
			assertEquals(listOf(2 to 2), chosen())
			stage.controller.addCaret(below = true)
			stage.controller.selectNext()
			ui.waitForIdle()
			assertEquals(listOf(2 to 2), chosen())

			// And what is typed is told as it always was.
			told()
			pressed(Key.X)
			assertEquals(listOf(EditorEvent.Replaced(2, 2, "x", false, Selection(3))), told())
		}

	@Test
	fun whatIsTypedIsTypedAtEveryCaret_AndToldAsOneThingDone() =
		staged(Stage(three, many)) {
			stage.controller.select(carets(0, 8, 16))
			ui.waitForIdle()
			told()

			pressed(listOf(Key.A, Key.B))
			assertEquals("abone two\nabone two\nabone two", text())
			assertEquals(listOf(2 to 2, 12 to 12, 22 to 22), chosen())
			assertEquals(
				listOf(
					EditorEvent.Edited(
						persistentListOf(Change(0, 0, "a"), Change(8, 8, "a"), Change(16, 16, "a")),
						false,
						carets(1, 10, 19),
					),
					// A letter after a letter goes on from it, at every caret.
					EditorEvent.Edited(
						persistentListOf(Change(1, 1, "b"), Change(10, 10, "b"), Change(19, 19, "b")),
						true,
						carets(2, 12, 22),
					),
				),
				told(),
			)

			// A line broken at each, a tab, and the characters before and after each rubbed out.
			pressed(Key.Enter)
			assertEquals("ab\none two\nab\none two\nab\none two", text())
			pressed(Key.Tab)
			assertEquals("ab\n\tone two\nab\n\tone two\nab\n\tone two", text())
			pressed(listOf(Key.Backspace, Key.Backspace, Key.Backspace))
			assertEquals("aone two\naone two\naone two", text())
			pressed(Key.Delete)
			assertEquals("ane two\nane two\nane two", text())
			assertEquals(listOf(1 to 1, 9 to 9, 17 to 17), chosen())
			assertEquals(text(), ui.runOnIdle { editing.rope.toString() })
		}

	@Test
	fun whatIsSelectedAtEachCaretIsTypedOver_AndRubbedOut() =
		staged(Stage(three, many)) {
			stage.controller.select(
				Selections.of(
					listOf(Selection(0, 3), Selection(11, 8), Selection(16, 19)),
					primary = 1,
				),
			)
			ui.waitForIdle()

			pressed(Key.X)
			assertEquals("x two\nx two\nx two", text())
			assertEquals(listOf(1 to 1, 7 to 7, 13 to 13), chosen())
			assertEquals(Selection(7), stage.controller.selection)

			pressed(listOf(Key.DirectionRight, Key.DirectionRight), held = Key.ShiftLeft)
			assertEquals(listOf(1 to 3, 7 to 9, 13 to 15), chosen())
			pressed(Key.Backspace)
			assertEquals("xwo\nxwo\nxwo", text())

			// A caret with nothing before it rubs nothing out: what the other does is still told as several carets'.
			stage.controller.select(Selections.of(listOf(Selection(0), Selection(5))))
			ui.waitForIdle()
			told()
			pressed(Key.Backspace)
			assertEquals("xwo\nwo\nxwo", text())
			assertEquals(
				listOf<EditorEvent>(
					EditorEvent.Edited(
						persistentListOf(Change(4, 5, "")),
						joined = false,
						Selections.of(listOf(Selection(0), Selection(4))),
					),
				),
				told(),
			)
		}

	@Test
	fun theKeysThatMoveACaretMoveEveryOne_AndCaretsThatComeTogetherAreOne() =
		staged(Stage(three, many)) {
			stage.controller.select(carets(1, 9, 17))
			ui.waitForIdle()

			pressed(Key.DirectionRight)
			assertEquals(listOf(2 to 2, 10 to 10, 18 to 18), chosen())
			pressed(Key.DirectionLeft, held = Key.ShiftLeft)
			assertEquals(listOf(2 to 1, 10 to 9, 18 to 17), chosen())
			// A word on, with Ctrl; the row's end and its start.
			pressed(Key.DirectionRight, held = Key.CtrlLeft)
			assertEquals(listOf(3 to 3, 11 to 11, 19 to 19), chosen())
			pressed(Key.MoveEnd)
			assertEquals(listOf(7 to 7, 15 to 15, 23 to 23), chosen())
			pressed(Key.MoveHome, held = Key.ShiftLeft)
			assertEquals(listOf(7 to 0, 15 to 8, 23 to 16), chosen())

			// A row down: the last has none to go to, and goes to the text's end.
			pressed(Key.DirectionLeft)
			assertEquals(listOf(0 to 0, 8 to 8, 16 to 16), chosen())
			pressed(Key.DirectionDown)
			assertEquals(listOf(8 to 8, 16 to 16, 23 to 23), chosen())
			// A row up, each as far across as it was when it began to go up and down: the last is with the others again.
			pressed(Key.DirectionUp)
			assertEquals(listOf(0 to 0, 8 to 8), chosen())
			pressed(Key.DirectionDown)
			assertEquals(listOf(8 to 8, 16 to 16), chosen())
			// All of them at the text's start are one caret, and it is told as one.
			told()
			pressed(Key.MoveHome, held = Key.CtrlLeft)
			assertEquals(listOf(0 to 0), chosen())
			assertEquals(listOf<EditorEvent>(EditorEvent.Selected(Selection(0))), told())
		}

	@Test
	fun escapeLeavesThePrimaryAlone_AndThenWhatItSelectsUnselected() =
		staged(Stage(three, many)) {
			stage.controller.select(
				Selections.of(
					listOf(Selection(0, 3), Selection(8, 11), Selection(16, 19)),
					primary = 1,
				),
			)
			ui.waitForIdle()

			pressed(Key.Escape)
			assertEquals(listOf(8 to 11), chosen())
			pressed(Key.Escape)
			assertEquals(listOf(11 to 11), chosen())
		}

	@Test
	fun aPressWithAltPutsACaretBesideTheOthers_AndTakesAwayTheOneThatIsThere() =
		staged(Stage(three, many)) {
			pointed(0, 1)
			assertEquals(listOf(1 to 1), chosen())
			pointed(1, 2, alt = true)
			pointed(2, 3, alt = true)
			assertEquals(listOf(1 to 1, 10 to 10, 19 to 19), chosen())
			// The one put last is the primary.
			assertEquals(Selection(19), stage.controller.selection)
			assertEquals(carets(1, 10, 19), (told().last() as EditorEvent.Selected).selections)

			pointed(1, 2, alt = true)
			assertEquals(listOf(1 to 1, 19 to 19), chosen())
			// A press without it is one caret again.
			pointed(0, 4)
			assertEquals(listOf(4 to 4), chosen())
		}

	@Test
	fun aCaretIsAddedOnTheRowBelowEveryCaretAndOnTheRowAbove() =
		staged(Stage("one two\nab\none two\nlast", many)) {
			stage.controller.select(Selection(5))
			ui.waitForIdle()

			ui.runOnIdle { stage.controller.addCaret(below = true) }
			// As far across as the row has room for.
			assertEquals(listOf(5 to 5, 10 to 10), chosen())
			assertEquals(Selection(10), stage.controller.selection)
			ui.runOnIdle { stage.controller.addCaret(below = true) }
			assertEquals(listOf(5 to 5, 10 to 10, 13 to 13), chosen())

			stage.controller.select(Selection(22))
			ui.waitForIdle()
			ui.runOnIdle { stage.controller.addCaret(below = false) }
			assertEquals(listOf(14 to 14, 22 to 22), chosen())
			assertEquals(Selection(14), stage.controller.selection)
			// From the last row there is none below: the carets stay as they are.
			ui.runOnIdle { stage.controller.addCaret(below = true) }
			assertEquals(listOf(14 to 14, 22 to 22), chosen())
		}

	@Test
	fun whatIsSelectedIsSelectedWhereItNextIs_OneMoreEachTime() =
		staged(Stage("two one two\none two", many)) {
			stage.controller.select(Selection(5))
			ui.waitForIdle()

			// The word at the caret first.
			ui.runOnIdle { stage.controller.selectNext() }
			assertEquals(listOf(4 to 7), chosen())
			ui.runOnIdle { stage.controller.selectNext() }
			assertEquals(listOf(4 to 7, 12 to 15), chosen())
			assertEquals(Selection(12, 15), stage.controller.selection)
			// No more of them: nothing more is selected.
			ui.runOnIdle { stage.controller.selectNext() }
			assertEquals(listOf(4 to 7, 12 to 15), chosen())

			// From the last in the text, the first is next.
			stage.controller.select(Selection(16, 19))
			ui.waitForIdle()
			ui.runOnIdle { stage.controller.selectNext() }
			assertEquals(listOf(0 to 3, 16 to 19), chosen())
			ui.runOnIdle { stage.controller.selectNext() }
			assertEquals(listOf(0 to 3, 8 to 11, 16 to 19), chosen())

			pressed(Key.X)
			assertEquals("x one x\none x", text())
		}

	@Test
	fun copyingCuttingAndPastingAreAskedOfEveryRange_AndUndoingGivesTheRangesBack() =
		staged(Stage(three, many)) {
			val chosen =
				Selections.of(
					listOf(Selection(0, 3), Selection(8, 11), Selection(16, 19)),
					primary = 0,
				)

			stage.controller.select(chosen)
			ui.waitForIdle()
			told()

			pressed(Key.C, held = Key.CtrlLeft)
			pressed(Key.X, held = Key.CtrlLeft)
			pressed(Key.V, held = Key.CtrlLeft)
			assertEquals(
				listOf(EditorEvent.Copy(chosen), EditorEvent.Cut(chosen), EditorEvent.Paste(chosen)),
				told(),
			)
			// Nothing was done: the caller does it. What it copies, and pastes a line to each.
			assertEquals(three, text())

			val before = stage.rope
			val copied = before.selected(chosen)
			val pasting = chosen.pasting("1\n2\n3")

			assertEquals("one\none\none", copied)
			ui.runOnIdle {
				stage.rope = before.changed(pasting)
				stage.controller.edit(pasting, chosen.after(pasting))
			}
			ui.waitForIdle()
			assertEquals("1 two\n2 two\n3 two", ui.runOnIdle { editing.rope.toString() })
			assertEquals(listOf(1 to 1, 7 to 7, 13 to 13), chosen())
			// The caller's own doing is told of to nobody.
			assertEquals(emptyList<EditorEvent>(), told())

			// Undone, by the caller: the text it was, and the ranges that were.
			ui.runOnIdle {
				stage.rope = before
				stage.controller.select(chosen)
			}
			ui.waitForIdle()
			assertEquals(three, ui.runOnIdle { editing.rope.toString() })
			assertEquals(listOf(0 to 3, 8 to 11, 16 to 19), chosen())
			assertEquals(Selection(0, 3), stage.controller.selection)
			assertEquals(emptyList<EditorEvent>(), told())
		}

	@Test
	fun whatTheCallerSaysItMadeOfTheTextIsMade_AndATextThatIsNotThatIsTakenAsAnyOther() =
		staged(Stage(three)) {
			val changes = listOf(Change(0, 3, "1"), Change(8, 11, "22"), Change(16, 19, ""))

			stage.controller.select(Selection(20))
			ui.waitForIdle()
			told()
			ui.runOnIdle {
				stage.rope = stage.rope.changed(changes)
				stage.controller.edit(changes, Selections.of(Selection(4)))
			}
			ui.waitForIdle()
			assertEquals("1 two\n22 two\n two", ui.runOnIdle { editing.rope.toString() })
			assertEquals(listOf(4 to 4), chosen())
			assertEquals(emptyList<EditorEvent>(), told())

			// Changes that do not make the text given: the text given is what is shown.
			ui.runOnIdle {
				stage.rope = Rope.of("another")
				stage.controller.edit(listOf(Change(0, 1, "x")), Selections.of(Selection(2)))
			}
			ui.waitForIdle()
			assertEquals("another", ui.runOnIdle { editing.rope.toString() })
			assertEquals(listOf(2 to 2), chosen())
		}

	@Test
	fun aCallerThatTakesEveryKeyIsToldWhatThePointerSelects_AndOfNothingElse() {
		val stage = Stage(three)
		var taken = 0

		stage.onKey = {
			taken++
			true
		}
		staged(stage) {
			stage.controller.select(Selection(3))
			ui.waitForIdle()
			told()

			pressed(listOf(Key.X, Key.DirectionRight, Key.Backspace, Key.Enter))
			assertTrue(taken >= 4, "$taken keys were asked about")
			assertEquals(three, text())
			assertEquals(listOf(3 to 3), chosen())
			assertEquals(emptyList<EditorEvent>(), told())

			pointed(1, 2)
			assertEquals(listOf<EditorEvent>(EditorEvent.Selected(Selection(10))), told())
		}
	}

	@Test
	fun everyCaretAndEveryRangeIsDrawn() =
		staged(Stage(three, many)) {
			val accent = palette.accent

			/** How much of row [line] is the caret's colour, and how much is washed as what is selected is. */
			fun bars(line: Int): Int =
				drawn().count(accent, rows = 8 + 30 * line until 38 + 30 * line)

			/** How much of the first three characters of row [line] is the bare ground: the rows are of one text. */
			fun bare(line: Int): Int =
				drawn().count(palette.surface, 14 until 46, 8 + 30 * line until 38 + 30 * line)

			stage.controller.select(Selection(0))
			ui.waitForIdle()
			assertTrue(bars(0) > 20, "${bars(0)}")
			assertEquals(0, bars(1))
			assertEquals(0, bars(2))

			stage.controller.select(carets(0, 9, 18))
			ui.waitForIdle()
			for (line in 0..2)
				assertTrue(bars(line) > 20, "line $line: ${bars(line)}")

			stage.controller.select(Selections.of(listOf(Selection(0, 3), Selection(8, 11))))
			ui.waitForIdle()
			// Three characters washed over on each of two rows, and none on the third.
			assertEquals(0, bare(0))
			assertEquals(0, bare(1))
			assertTrue(bare(2) > 500, "${bare(2)}")
		}

	@Test
	fun aCaretIsABarABlockOnItsCharacterOrALineUnderIt_AndTheCharacterIsReadOnABlock() =
		staged(Stage("mmm\n", EditorOptions(wrap = false, multiple = true))) {
			val surface = palette.surface.toArgb()
			// The second character's own cell, a pixel in from each side: twelve wide, on the first row.
			val columns = 25 until 35
			val rows = 8 until 38

			/** How many pixels of the cell are not the ground's colour, and how many are just the text's. */
			fun inked(): Int =
				drawn().let { it.count(palette.surface, columns, rows) }.let {
					300 -
						it
				}

			fun written(): Int = drawn().count(palette.text, columns, rows)

			stage.controller.select(carets(1, 4))
			ui.waitForIdle()

			// A bar is beside the character and not on it: the cell holds the letter and no more.
			val letter = inked()
			val text = written()

			assertTrue(letter in 20..150, "$letter")
			assertTrue(text > 4, "$text")

			stage.options = stage.options.copy(caret = CaretShape.Block)
			ui.waitForIdle()
			// The whole cell is coloured, and the letter is on it as it was written.
			assertEquals(300, inked())
			assertEquals(text, written())
			assertTrue(drawn()[30, 10].toArgb() != surface)
			// A caret at the end of the text, on no character, is a block a space wide.
			assertEquals(
				0,
				drawn().count(palette.surface, 13 until 23, 38 until 68),
			)
			assertTrue(drawn().count(palette.surface, 25 until 35, 38 until 68) == 300)

			stage.options = stage.options.copy(caret = CaretShape.Underline)
			ui.waitForIdle()

			val under = drawn()

			// A line under the letter, the cell's width, in the caret's colour, and nothing over the letter.
			assertEquals(text, written())
			assertTrue(under.count(palette.accent, columns, rows) in 10..40)
			assertTrue(under.count(palette.accent, columns, 8 until 20) == 0)
			assertTrue(under.count(palette.accent, 13 until 23, 38 until 68) in 10..40)

			// Of a range selected forwards the line is under the last character selected, not after it.
			stage.controller.select(Selections.of(Selection(0, 2)))
			ui.waitForIdle()
			assertTrue(drawn().count(palette.accent, columns, 20 until 38) in 10..40)
			assertEquals(0, drawn().count(palette.accent, 37 until 47, 20 until 38))
		}

	@Test
	fun theLinesInSightAreSaid_AndTheTextIsScrolledWhereTheCallerSays() =
		staged(
			Stage(
				(0 until 100).joinToString("\n") {
					"line $it"
				},
				EditorOptions(wrap = false),
			),
		) {
			val editor = stage.controller

			fun seen(): IntRange? = ui.runOnIdle { editor.visible }

			stage.controller.select(Selection(0))
			ui.waitForIdle()
			// Three hundred pixels of rows of thirty, under eight of room: nine whole lines.
			assertEquals(0..8, seen())

			// A line at the top, the middle and the foot of what is seen; said at once, without waiting to be drawn.
			ui.runOnIdle {
				assertTrue(editor.scroll(Scroll.Line(40, Edge.Top)))
				assertEquals(40, editor.visible?.first)
			}
			assertEquals(40..49, seen())
			assertEquals(0f, top(ui.runOnIdle { stage.rope.lineStart(40) }))
			ui.runOnIdle { editor.scroll(Scroll.Line(40, Edge.Centre)) }
			assertEquals(135f, top(ui.runOnIdle { stage.rope.lineStart(40) }))
			assertEquals(36..44, seen())
			ui.runOnIdle { editor.scroll(Scroll.Line(40, Edge.Bottom)) }
			assertEquals(40, seen()?.last)
			assertTrue(top(ui.runOnIdle { stage.rope.lineStart(40) }) in 250f..270f)

			// By rows, by half of what is seen and by all of it but a row, either way.
			ui.runOnIdle { editor.scroll(Scroll.Line(40, Edge.Top)) }
			ui.runOnIdle { editor.scroll(Scroll.By(3, Extent.Row)) }
			assertEquals(43, seen()?.first)
			ui.runOnIdle { editor.scroll(Scroll.By(-1, Extent.Row)) }
			assertEquals(42, seen()?.first)
			ui.runOnIdle { editor.scroll(Scroll.By(1, Extent.HalfPage)) }
			assertEquals(47, seen()?.first)
			ui.runOnIdle { editor.scroll(Scroll.By(-1, Extent.HalfPage)) }
			assertEquals(42, seen()?.first)
			ui.runOnIdle { editor.scroll(Scroll.By(2, Extent.Page)) }
			assertEquals(60, seen()?.first)
			ui.runOnIdle { editor.scroll(Scroll.By(-1, Extent.Page)) }
			assertEquals(51, seen()?.first)

			// The caret is where it was, in sight or not; and no further than the text's ends.
			assertEquals(listOf(0 to 0), chosen())
			ui.runOnIdle { editor.scroll(Scroll.Line(0, Edge.Centre)) }
			assertEquals(0..8, seen())
			ui.runOnIdle { editor.scroll(Scroll.Line(99, Edge.Top)) }
			assertEquals(99, seen()?.last)
			ui.runOnIdle { editor.scroll(Scroll.By(-1_000, Extent.Page)) }
			assertEquals(0, seen()?.first)

			// No editor shown: nothing to say and nothing to scroll.
			val none = EditorController()

			assertNull(none.visible)
			assertFalse(none.scroll(Scroll.By(1, Extent.Row)))
		}

	@Test
	fun aLineIsBroughtIntoSightAmongRowsThatAreBroken() =
		staged(Stage((0 until 60).joinToString("\n") { "word ".repeat(20).trim() })) {
			val editor = stage.controller

			ui.runOnIdle { editor.scroll(Scroll.Line(30, Edge.Top)) }
			assertEquals(0f, top(ui.runOnIdle { stage.rope.lineStart(30) }))
			assertEquals(30, ui.runOnIdle { editor.visible }?.first)
			ui.runOnIdle { editor.scroll(Scroll.Line(30, Edge.Bottom)) }
			assertEquals(30, ui.runOnIdle { editor.visible }?.last)
		}
}
