package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import prime.text.Rope
import prime.text.Selection
import kotlin.math.abs
import kotlin.time.measureTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * How the text is scrolled: by its bar, which is drawn from a guess at how tall the text is; to a place its caller
 * asks to see; and not at all when its caller's text grows where it is not looked at.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollTest {
	/** Lines of every length: most short, some long enough to be many rows where rows are broken. */
	private fun lines(count: Int): String =
		buildString {
			for (line in 0 until count) {
				append("line ").append(line)
				if (line % 7 == 3)
					repeat(1 + line % 40) { append(" and more of it") }
				append('\n')
			}
			append("the end")
		}

	/** Which line is at the top of what is seen, and which at its foot. */
	private fun Staged.first(): Int = seeing { frame().rows.first().line }

	private fun Staged.last(): Int = seeing { frame().rows.last().line }

	/** How far down its track the bar's thumb is, from 0 to 1. */
	private fun Staged.share(): Double =
		seeing { beside.scrollOffset / (beside.contentSize - beside.viewportSize) }

	/** The thumb of the bar beside the text dragged so that it is [share] of the way down its track. */
	private fun Staged.dragged(share: Double) {
		// The track is the editor's height less 2 at either end, and the thumb of a long text is 32 tall.
		val travel = 300f - 4f - 32f
		val from = 2f + 16f + (share() * travel).toFloat()
		val to = 2f + 16f + (share * travel).toFloat()

		ui.onNodeWithTag(Stage.TAG).performMouseInput {
			moveTo(Offset(394f, from))
			press()
			moveTo(Offset(394f, (from + to) / 2))
			moveTo(Offset(394f, to))
			release()
		}
		ui.waitForIdle()
	}

	@Test
	fun theBarIsDraggedThroughATextOfManyLines_ToAboutWhereItSays() {
		val count = 200_000
		val rope = Rope.of(lines(count))

		for (wrap in listOf(false, true))
			staged(Stage(rope, EditorOptions(wrap = wrap, lineNumbers = true))) {
				doing { select(Selection(0)) }
				assertEquals(0, first())
				assertEquals(0.0, share())
				assertTrue(seeing { tall })

				val made = made()

				// To seven tenths: about that far through the text, and the thumb is where it was dragged to.
				dragged(0.7)
				assertTrue(
					abs(first() - 0.7 * count) < 0.04 * count,
					"wrap $wrap: line ${first()} is at the top",
				)
				assertTrue(abs(share() - 0.7) < 0.02, "wrap $wrap: the thumb is ${share()} down")
				// Nothing between here and where it was is laid out: what is in sight, at each place the thumb was.
				assertTrue(made() - made < 80, "wrap $wrap: ${made() - made} pieces laid out")

				// Back a little: before where it was.
				val seven = first()

				dragged(0.5)
				assertTrue(first() < seven && abs(first() - 0.5 * count) < 0.04 * count)

				// To the foot, and past it: the last line, at the foot of what is seen. And to the top again.
				dragged(1.0)
				assertEquals(count, last())
				assertEquals(1.0, share())
				assertTrue(top(rope.length) + Stage.LINE <= 300f)
				assertTrue(top(rope.length) + 2 * Stage.LINE > 300f - 20f)
				dragged(0.0)
				assertEquals(0, first())
				assertEquals(8f, top(0))
			}
	}

	@Test
	fun theThumbStaysUnderThePointerThroughADragOfManySmallMoves() {
		// Prose: paragraphs of many rows with empty lines between them, of which the guess at rows is furthest out.
		// A long text, and one only a little taller than its room, which the guess may take to fit it.
		for (paragraphs in listOf(400, 3, 2))
			staged(Stage(Rope.of(prose(paragraphs)), EditorOptions(wrap = true))) {
				doing { select(Selection(0)) }
				assertTrue(seeing { tall }, "$paragraphs paragraphs are taller than the room")

				val thumb =
					seeing {
						(296.0 * beside.viewportSize / beside.contentSize).coerceAtLeast(32.0)
					}.toFloat()
				val travel = 296f - thumb
				val from = 2f + thumb / 2

				ui.onNodeWithTag(Stage.TAG).performMouseInput {
					moveTo(Offset(394f, from))
					press()
					// Half way down the track, a little at a time, as a hand moves.
					for (step in 1..60)
						moveTo(Offset(394f, from + travel * 0.5f * step / 60))
					release()
				}
				ui.waitForIdle()
				assertTrue(abs(share() - 0.5) < 0.05, "$paragraphs: the thumb is ${share()} down")
				assertTrue(last() < 2 * paragraphs - 1, "$paragraphs: the end is not in sight")
			}
	}

	private fun prose(paragraphs: Int): String =
		buildString {
			repeat(paragraphs) { paragraph ->
				repeat(140 + paragraph % 60) { append("word").append(it % 9).append(' ') }
				append("\n\n")
			}
		}

	@Test
	fun theBarGoesDownAsTheTextIsScrolledDown_AndNeverBack() {
		val rope = Rope.of(lines(3_000))

		for (wrap in listOf(false, true))
			staged(Stage(rope, EditorOptions(wrap = wrap))) {
				doing { select(Selection(0)) }

				var was = share()

				repeat(300) {
					doing { view.scroll(70f) }
					assertTrue(share() >= was, "wrap $wrap: the thumb went from $was back to ${share()}")
					was = share()
				}
				assertTrue(was > 0.01)
				repeat(300) {
					doing { view.scroll(-70f) }
					assertTrue(share() <= was, "wrap $wrap: the thumb went from $was on to ${share()}")
					was = share()
				}
				assertEquals(0.0, was)
				assertEquals(0, first())
			}
	}

	@Test
	fun aPlaceAskedForIsScrolledToAThirdOfTheWayDown_AndLeftWhereItIsWhenInSight() {
		val rope = Rope.of(lines(50_000))

		for (wrap in listOf(false, true))
			staged(Stage(rope, EditorOptions(wrap = wrap))) {
				val caret = editing.selection

				// A line far from what is seen: put a third of the way down, the lines before it above it.
				stage.controller.revealLine(20_000)
				ui.waitForIdle()

				val at = top(rope.lineStart(20_000))

				assertTrue(
					at in 300f / 3 - Stage.LINE..300f / 3 + Stage.LINE,
					"wrap $wrap: line 20000 is at $at",
				)
				assertTrue(first() < 20_000 && last() > 20_000)
				// The caret is where it was.
				assertEquals(caret, editing.selection)

				// A place in sight is left where it is, by either asking.
				val first = first()

				stage.controller.reveal(rope.lineStart(20_002))
				ui.waitForIdle()
				stage.controller.revealLine(20_001)
				ui.waitForIdle()
				assertEquals(first, first())
				assertEquals(at, top(rope.lineStart(20_000)))

				// A place of the text, before what is seen: the same.
				val place = rope.lineStart(700) + 3

				stage.controller.reveal(place)
				ui.waitForIdle()
				assertTrue(
					top(place) in 300f / 3 - Stage.LINE..300f / 3 + Stage.LINE,
					"wrap $wrap: ${top(place)}",
				)

				// The caret put at a place as it is asked for (a line gone to) is a third of the way down with it,
				// whichever is asked first, and not at the nearest edge of what is seen.
				for ((line, selectFirst) in listOf(40_000 to true, 10_000 to false)) {
					val gone = rope.lineStart(line)

					if (selectFirst)
						stage.controller.select(Selection(gone))
					stage.controller.revealLine(line)
					if (!selectFirst)
						stage.controller.select(Selection(gone))
					ui.waitForIdle()
					assertEquals(Selection(gone), editing.selection)
					assertTrue(
						top(gone) in 300f / 3 - Stage.LINE..300f / 3 + Stage.LINE,
						"wrap $wrap: line $line is at ${top(gone)}",
					)
				}

				// The first line asked for is at the top, with the room above it, and not a third down.
				stage.controller.revealLine(0)
				ui.waitForIdle()
				assertEquals(8f, top(0))
				// And the last, at the foot: there is nothing to put below it.
				stage.controller.revealLine(Int.MAX_VALUE)
				ui.waitForIdle()
				assertEquals(50_000, last())
				assertTrue(top(rope.length) + Stage.LINE <= 300f)
			}
	}

	@Test
	fun textPutAtTheEndOfATextScrolledElsewhereMovesNothing_AndCostsNothing() {
		val start = Rope.of(lines(100_000).removeSuffix("the end"))

		for (wrap in listOf(false, true))
			staged(Stage(start, EditorOptions(wrap = wrap, lineNumbers = true))) {
				// Read from the top third, the caret left there, as a file still being read is looked at.
				stage.controller.select(Selection(start.lineStart(30_000)))
				stage.controller.revealLine(30_010)
				ui.waitForIdle()

				val caret = editing.selection
				val top = first()
				val into = top(start.lineStart(top + 1))
				val made = made()
				var length = start.length

				// The text grows at its end, a hundred times, by a few lines each.
				val took =
					measureTime {
						repeat(100) { time ->
							stage.rope = stage.rope + "a line read later, the ${time}th time\nand another\n"
							ui.waitForIdle()
						}
					}

				length = stage.rope.length
				assertEquals(top, first())
				assertEquals(into, top(start.lineStart(top + 1)))
				assertEquals(caret, editing.selection)
				assertEquals(caret, stage.controller.selection)
				// Nothing is laid out for it: what is in sight is what was.
				assertEquals(made, made())
				assertEquals(
					emptyList<EditorEvent>(),
					stage.events.filterIsInstance<EditorEvent.Replaced>(),
				)
				println(
					"editor: text put at the end of ${length / 1_000_000} million characters: ${took / 100} each",
				)
				assertTrue(took / 100 < kotlin.time.Duration.parse("20ms"), "it took ${took / 100}")

				// The text made longer and a place in what is new asked for at once: that is scrolled to, comfortably.
				stage.rope = stage.rope + "more\n".repeat(500)

				val place = stage.rope.lineStart(stage.rope.lines - 200)

				stage.controller.reveal(place)
				ui.waitForIdle()
				assertTrue(
					top(place) in 300f / 3 - Stage.LINE..300f / 3 + Stage.LINE,
					"wrap $wrap: ${top(place)}",
				)
				assertEquals(caret, editing.selection)
			}
	}

	@Test
	fun thePointerHeldPastAnEdgeWhileSelectingScrollsTheTextUnderIt() {
		val rope = Rope.of(lines(2_000))

		for (wrap in listOf(false, true))
			staged(Stage(rope, EditorOptions(wrap = wrap))) {
				doing { select(Selection(0)) }

				val editor = ui.onNodeWithTag(Stage.TAG)

				// Pressed in the second line and dragged to below the editor's foot, and held there a while. (While
				// it is held there the editor is never at rest: the frames are counted out by hand.)
				ui.mainClock.autoAdvance = false
				editor.performMouseInput {
					moveTo(Offset(60f, 53f))
					press()
					moveTo(Offset(80f, 200f))
					moveTo(Offset(80f, 340f))
				}
				ui.mainClock.advanceTimeBy(1_500)

				val reached = editing.selection
				val top = first()

				// What is selected begins where it was pressed and has gone on past what was in sight, which scrolled.
				assertEquals(rope.lineStart(1) + 4, reached.anchor)
				assertTrue(top > 5, "wrap $wrap: scrolled to line $top")
				assertTrue(
					rope.lineOf(reached.head) >= last() - 1,
					"wrap $wrap: selected to ${rope.lineOf(reached.head)}",
				)

				// Brought back inside, it scrolls no further; let go, what is selected stays.
				editor.performMouseInput { moveTo(Offset(80f, 150f)) }
				ui.mainClock.advanceTimeBy(100)
				ui.mainClock.autoAdvance = true
				ui.waitForIdle()

				val settled = first()

				ui.mainClock.advanceTimeBy(500)
				ui.waitForIdle()
				assertEquals(settled, first())
				editor.performMouseInput { release() }
				ui.mainClock.advanceTimeBy(500)
				ui.waitForIdle()
				assertEquals(settled, first())
				assertEquals(reached.anchor, editing.selection.anchor)
				assertTrue(rope.lineOf(editing.selection.head) in settled..last())
			}
	}

	@Test
	fun aCaretAtTheTextsEndStaysThereAsTheTextGrows_AndWhatIsSeenStaysWhereItWas() =
		staged(Stage(Rope.of(lines(5_000)))) {
			// The caret is at the end of a text just opened. Scrolled back to read, the text goes on growing.
			assertEquals(Selection(stage.rope.length), editing.selection)
			stage.controller.revealLine(100)
			ui.waitForIdle()

			val top = first()

			repeat(20) {
				stage.rope = stage.rope + "\nmore"
				ui.waitForIdle()
			}
			assertEquals(top, first())
			assertEquals(Selection(stage.rope.length), editing.selection)
		}
}
