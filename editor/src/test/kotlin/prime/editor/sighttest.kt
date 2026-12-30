package prime.editor

import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.decoration.Decorations
import prime.decoration.Edit
import prime.decoration.LineMark
import prime.decoration.Look
import prime.decoration.Styled
import prime.decoration.decorations
import prime.text.Rope
import prime.text.Selection

/**
 * What an event changed of what the editor paints (sight.kt): a few rows, where that is all it changed, which are
 * then drawn ahead of the frame; and nothing, where it changed more than rows can put right.
 */
class SightTest {
	private val lines = (1..6).joinToString("\n") { "line $it of the text" }

	private fun Staged.sight(): Sight =
		ui.runOnIdle { Sight.of(view, editing.selections, editing.carets, CaretShape.Bar) }

	/** The rows [doing] changed, of what was painted before it: at most eight of them. */
	private fun Staged.changed(doing: Editing.() -> Unit): ClosedFloatingPointRange<Float>? {
		val was = sight()

		doing(doing)

		return was.differing(sight(), 8 * Stage.LINE)
	}

	/** The row the place [offset] is in, top to bottom. */
	private fun Staged.row(offset: Long): ClosedFloatingPointRange<Float> =
		top(offset).let { it..it + Stage.LINE }

	@Test
	fun aLetterTypedOrRubbedOutChangesItsRowAlone() =
		staged(Stage(lines)) {
			val third = stage.rope.lineStart(2)

			doing { select(Selection(third + 4)) }
			assertEquals(row(third), changed { type("x") })
			assertEquals(row(third), changed { remove(forward = false, word = false) })
			assertEquals(row(third), changed { remove(forward = true, word = true) })
		}

	@Test
	fun theCaretMovedChangesTheRowsItLeftAndCameTo() =
		staged(Stage(lines)) {
			val second = stage.rope.lineStart(1)
			val fifth = stage.rope.lineStart(4)

			doing { select(Selection(second + 2)) }
			// Along its row; down a row; and three rows down, with the rows between as they were but drawn too.
			assertEquals(
				row(second),
				changed {
					step(forward = true, word = false, extended = false)
				},
			)
			assertEquals(
				row(second).start..row(second).endInclusive + Stage.LINE,
				changed { rows(1, extended = false) },
			)
			doing { select(Selection(second + 2)) }
			assertEquals(
				row(second).start..row(fifth).endInclusive,
				changed { select(Selection(fifth + 2)) },
			)
		}

	@Test
	fun whatIsSelectedChangesTheRowsItIsIn() =
		staged(Stage(lines)) {
			val second = stage.rope.lineStart(1)
			val third = stage.rope.lineStart(2)

			doing { select(Selection(second + 2)) }
			assertEquals(
				row(second).start..row(third).endInclusive,
				changed { select(Selection(second + 2, third + 3)) },
			)
			// Typed over: both rows again, the lines joined being the same rows no longer.
			assertNull(changed { type("x") })
		}

	@Test
	fun nothingChangedIsNothingToDraw_AndMoreThanAFewRowsIsLeftToTheFrame() =
		staged(Stage(lines)) {
			val second = stage.rope.lineStart(1)

			doing { select(Selection(second)) }
			assertNull(changed { select(Selection(second)) })

			// A line broken moves every row under it; one joined to the line before does too.
			assertNull(changed { type("\n") })
			assertNull(changed { remove(forward = false, word = false) })

			// From the first row to the last is more than is drawn ahead, where that is two rows at most.
			val was = sight()

			doing { select(Selection(stage.rope.length)) }
			assertNull(was.differing(sight(), 2 * Stage.LINE))
		}

	@Test
	fun aRowThatWrapsOntoAnotherIsLeftToTheFrame_AndOneThatDoesNotIsItsRowsAlone() =
		staged(
			Stage("word ".repeat(11) + "wor\nand a second line", EditorOptions(wrap = true)),
		) {
			val end = stage.rope.lineStart(1) - 1

			// Two rows of a line of fifty-eight characters, thirty to a row: the second has room for two more.
			assertEquals(2f * Stage.LINE, row(end).endInclusive - row(0).start)
			doing { select(Selection(end)) }
			assertEquals(row(0).start..row(end).endInclusive, changed { type("d") })
			// And then for none: the line is three rows, and the line under it is elsewhere.
			assertNull(changed { type(" wordy") })
		}

	@Test
	fun roomKeptForMarksIsThereBeforeAnyLineHasOne_AndTheTextDoesNotMoveForTheFirst() {
		val marked = decorations(Rope.of(lines), marks = listOf(LineMark(1, 2, Edit.Modified)))

		for (numbers in listOf(true, false)) {
			fun origin(room: Boolean, onto: Decorations): Float {
				var found = 0f

				staged(Stage(lines, EditorOptions(lineNumbers = numbers, markRoom = room), onto)) {
					found = origin()
				}

				return found
			}

			val kept = origin(true, Decorations.None)

			// As far in as where a line has a mark, with room kept or without; and further in than with neither.
			assertEquals(kept, origin(true, marked))
			assertEquals(kept, origin(false, marked))
			assertTrue(origin(false, Decorations.None) < kept, "numbers $numbers")
		}
	}

	@Test
	fun whatIsPaintedBehindALaterLineIsTheSameAfterTextBeforeItChanged() {
		val third = lines.indexOf("line 3")

		val onto =
			decorations(
				Rope.of(lines),
				listOf(Styled(third.toLong(), (third + 6).toLong(), Look(background = Color.Yellow))),
			)

		staged(Stage(lines, onto = onto)) {
			doing { select(Selection(2)) }
			assertEquals(row(0), changed { type("x") })
		}
	}
}
