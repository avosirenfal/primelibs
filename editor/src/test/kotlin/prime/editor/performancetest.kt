package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import prime.text.Rope
import prime.text.Selection
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The editor on texts too long to lay out: a million lines, and one line of thirty million characters, each with
 * its rows broken and not. What is counted is what must not grow with the text, the pieces laid out for each thing
 * done; what is timed is the thing done and the editor drawn after it, said for whoever reads the test's output,
 * and held to a bound a slow machine keeps.
 *
 * Ten rows are in sight (300 pixels of rows 30 high), some thirty characters each.
 */
@OptIn(ExperimentalTestApi::class)
class PerformanceTest {
	/** A million lines of about thirty characters. */
	private val lines: Rope by lazy {
		Rope.of(
			buildString(32_000_000) {
				for (line in 0 until 1_000_000)
					append("line ").append(line).append(" of a million lines\n")
				append("the last line")
			},
		)
	}

	/** One line of thirty million characters: words, with a mark between some of them, and no line's end at all. */
	private val line: Rope by lazy {
		Rope.of(
			buildString(30_000_100) {
				var word = 0

				while (length < 30_000_000) {
					append("word").append(word % 1000)
					append(if (word % 9 == 8) ", " else " ")
					word++
				}
			},
		)
	}

	/** The most that is laid out for something that brings a whole new sight: what is in sight, twice over. */
	private val sight = 24

	/** How long anything done once may take, and how long a thing done over and over may take each time. */
	private val once = 400.milliseconds
	private val each = 40.milliseconds

	private class Measured(
		val took: Duration,
		val most: Int,
	)

	/** [what] done [times] times and the editor drawn after each: how long each took, and the most laid out for one. */
	private fun Staged.measured(times: Int, what: Staged.(Int) -> Unit): Measured {
		var most = 0

		val took =
			measureTime {
				repeat(times) {
					val before = made()

					what(it)
					drawn()
					most = maxOf(most, made() - before)
				}
			}

		return Measured(took / times, most)
	}

	private fun Staged.held(
		name: String,
		bound: Duration,
		layouts: Int,
		times: Int,
		what: Staged.(Int) -> Unit,
	) {
		val measured = measured(times, what)

		println(
			"editor performance: $name: ${measured.took}, at most ${measured.most} laid out",
		)
		assertTrue(
			measured.most <= layouts,
			"$name: ${measured.most} pieces laid out, more than $layouts",
		)
		assertTrue(measured.took < bound, "$name: took ${measured.took}")
	}

	/** The thumb of a bar dragged from where it is to [share] of the way along its track: beside the text, or below it. */
	private fun Staged.dragged(share: Double, across: Boolean) {
		val bar = seeing { if (across) below else beside }
		val now = seeing { bar.scrollOffset / (bar.contentSize - bar.viewportSize) }
		// The track beside is the editor's height less 2 at either end; the one below begins after the gutter and
		// ends short of the bar beside. A thumb is 32 long, in a text as long as these.
		val start =
			(
				if (across)
					seeing { frame().gutter }
				else
					0f
			) + 2f

		val travel =
			(
				if (across)
					400f - 12f
				else
					300f - 2f
			) - start - 32f
		val from = start + 16f + (now * travel).toFloat()
		val to = start + 16f + (share * travel).toFloat()

		fun at(along: Float) =
			if (across)
				Offset(along, 294f)
			else
				Offset(394f, along)

		ui.onNodeWithTag(Stage.TAG).performMouseInput {
			moveTo(at(from))
			press()
			moveTo(at(to))
			release()
		}
		ui.waitForIdle()
	}

	/** Everything a user does, done to [text] with rows broken or not, counted and timed. */
	private fun exercised(name: String, text: Rope, wrap: Boolean) {
		val stage = Stage(text, EditorOptions(wrap = wrap, lineNumbers = true))
		val label = "$name, rows ${if (wrap) "broken" else "not broken"}"

		val opened =
			measureTime {
				staged(stage) {
					// Opened with the caret at its end, which is what is laid out: what is in sight, and nothing before it.
					drawn()
					assertTrue(made() <= sight, "$label: ${made()} pieces laid out to open it")
					println("editor performance: $label: opened with ${made()} pieces laid out")

					val middle = text.length / 2

					held("$label: jump to the middle", once, sight, 1) {
						stage.controller.select(Selection(middle))
					}
					assertTrue(seeing { box(Caret(editing.selection.head)) } != null)

					// Typing: one piece is another text, and is laid out; where it was cut may move, and its neighbour with it.
					measured(30) { doing { type("x") } }
					held("$label: a character typed", each, 3, 100) { doing { type("y") } }
					held("$label: a character rubbed out", each, 3, 50) {
						doing { remove(forward = false, word = false) }
					}
					held("$label: a line broken", each, 4, 5) { doing { type("\n") } }
					held("$label: the caret a character on", each, 2, 50) {
						doing { step(forward = true, word = false, extended = false) }
					}
					held(
						"$label: the caret a row down",
						each,
						3,
						50,
					) { doing { rows(1, extended = false) } }
					held("$label: the caret a page down", each, sight, 20) {
						doing { rows(view.page, extended = false, page = true) }
					}
					assertEquals(text.length + 85, stage.rope.length)

					// The wheel, three rows a notch: what comes into sight is laid out, and that is all.
					held("$label: scrolled three rows", each, 4, 100) {
						doing {
							view.scroll(3 * Stage.LINE)
						}
					}
					held("$label: scrolled three rows back", each, 4, 100) {
						doing {
							view.scroll(-3 * Stage.LINE)
						}
					}

					// Ctrl+End and Ctrl+Home: gone to, with nothing between laid out.
					held("$label: jump to the end", once, sight, 3) {
						doing { edge(end = it % 2 == 0, extended = false, whole = true) }
						assertEquals(
							Selection(
								if (it % 2 ==
									0
								) stage.rope.length else 0,
							),
							editing.selection,
						)
					}
					assertTrue(seeing { box(Caret(stage.rope.length)) } != null, "the end is in sight")

					// The bar: dragged to seven tenths of the way, and that is about where the text is then seen from.
					val across = !seeing { tall }

					held("$label: the thumb dragged to 70%", once, sight, 1) { dragged(0.7, across) }

					// (Across, it is a line that is seen from there: the first, which is half the text since it was broken.)
					val first = shown().first().block
					val seen =
						if (across)
							first.from.toDouble() / stage.rope.lineLength(first.piece.line)
						else
							first.from.toDouble() / stage.rope.length

					// About: the thumb is that far down its track, and the top of what is seen is that far through
					// what there is to scroll, which is less than the text by what is in sight.
					assertTrue(
						abs(seen - 0.7) < 0.1,
						"$label: dragged to 0.7, the text is seen from $seen",
					)
					held(
						"$label: the thumb dragged back to 20%",
						once,
						sight,
						1,
					) { dragged(0.2, across) }

					// The caller's text growing at its end, as a file still being read does: nothing is laid out for it
					// (but the line put there itself, the once, where the text is so few lines that its end is in sight).
					held("$label: text put at the end", each, if (seeing { tall }) 0 else 1, 50) {
						stage.rope = stage.rope + "more of it, read later\n"
						ui.waitForIdle()
					}
				}
			}

		println("editor performance: $label: all of it took $opened")
	}

	@Test
	fun aMillionLinesAreTypedIntoAndScrolledThroughAsTenAre() {
		assertEquals(1_000_001, lines.lines)
		exercised("a million lines", lines, wrap = false)
		exercised("a million lines", lines, wrap = true)
	}

	@Test
	fun oneLineOfThirtyMillionCharactersIsTypedIntoAndScrolledThroughAsAShortOneIs() {
		assertEquals(1, line.lines)
		assertTrue(line.length >= 30_000_000)
		exercised("one line of thirty million characters", line, wrap = true)
		exercised("one line of thirty million characters", line, wrap = false)
	}

	@Test
	fun whatIsDoneToAShortTextTakesAsLongAsItDoesToALongOne() {
		// The same things done to a hundred lines: what the numbers above are to be read against.
		exercised(
			"a hundred lines",
			Rope.of((1..100).joinToString("\n") { "line $it of a hundred lines" }),
			wrap = true,
		)
	}
}
