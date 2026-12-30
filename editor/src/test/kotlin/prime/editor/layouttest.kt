package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.floor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.decoration.Inlay
import prime.decoration.decorations
import prime.text.Rope
import prime.text.Selection

/**
 * Where the text is put: rows broken at the editor's width, tabs at their stops, characters of every script whole,
 * and hints set between characters. Each is measured where the editor says its caret would be drawn, which is where
 * it draws its text.
 */
class LayoutTest {
	private fun near(expected: Float, actual: Float, what: String = "") =
		assertTrue(abs(expected - actual) <= 0.75f, "$what: $actual is not $expected")

	/** How many rows the text is in: all of it in sight. */
	private fun Staged.rows(): Int =
		((top(stage.rope.length) - top(0)) / Stage.LINE).toInt() + 1

	@Test
	fun aLineWiderThanTheEditorGoesOnInRowsBelow_OrIsOneRowScrolledAcross() =
		staged(Stage("word ".repeat(24).trim(), EditorOptions(wrap = true))) {
			val length = stage.rope.length
			val origin = x(0)

			// Some thirty characters fit a row: four rows of six words, each begun where rows begin, none past the edge.
			assertEquals(4, rows())
			for (offset in 0..length) {
				val at = box(offset)

				assertTrue(at.left >= origin && at.left <= 400f, "$offset is at ${at.left}")
				if (offset % 30 == 0L && offset < length)
					near(origin, at.left, "row start $offset")
			}
			assertFalse(seeing { wide })

			// Not wrapped, it is one row, wider than the editor, with a bar to scroll it by.
			stage.options = EditorOptions(wrap = false)
			ui.waitForIdle()
			assertEquals(top(0), top(30))
			assertTrue(seeing { wide })
			doing { edge(end = true, extended = false) }
			assertEquals(top(0), top(length))
			assertTrue(x(length) <= 400f, "the caret is scrolled to: ${x(length)}")

			// And wrapped again, in the rows it was in.
			stage.options = EditorOptions(wrap = true)
			ui.waitForIdle()
			assertEquals(4, rows())
			assertFalse(seeing { wide })
		}

	@Test
	fun rowsAreBrokenAgainWhenTheEditorIsMadeNarrowerOrWider() =
		staged(Stage("word ".repeat(24).trim(), EditorOptions(wrap = true))) {
			assertEquals(4, rows())

			stage.size = IntSize(250, 300)
			ui.waitForIdle()
			// Three words a row now, and nothing past the edge.
			assertEquals(8, rows())
			assertTrue((0..stage.rope.length).all { x(it) <= 250f })

			stage.size = IntSize(800, 300)
			ui.waitForIdle()
			assertEquals(2, rows())

			stage.size = IntSize(400, 300)
			ui.waitForIdle()
			assertEquals(4, rows())
		}

	@Test
	fun aRowBrokenInsideAWordEndsWhereTheNextBegins_AndTheCaretIsAtEitherEnd() =
		staged(Stage("x".repeat(70), EditorOptions(wrap = true))) {
			// No space to break at: rows of as many characters as fit, three of them.
			assertEquals(3, rows())

			val broken = (1..69).first { top(it) > top(0) }
			val before = box(broken, leaning = true)
			val after = box(broken)

			// The one place is drawn at the end of the row above, or at the start of the row below.
			assertEquals(top(0), before.top)
			assertTrue(before.left > x(broken - 1))
			near(x(0), after.left)

			// End goes to the row's end and stays in the row; from there, a step on is the next row's second place.
			doing { select(Selection(3)) }
			doing { edge(end = true, extended = false) }
			assertEquals(Caret(broken.toLong(), leaning = true), editing.caret)
			doing { edge(end = false, extended = false) }
			assertEquals(Caret(0), editing.caret)
			doing { edge(end = true, extended = false) }
			doing { step(forward = true, word = false, extended = false) }
			assertEquals(broken + 1L, editing.selection.head)
		}

	@Test
	fun theCaretGoesUpAndDownThroughRows_KeepingHowFarAcrossItWas() {
		val long = "aaaa bbbb cccc dddd eeee ffff gggg hhhh iiii jjjj kkkk llll"
		val text = "$long\nxy\n$long"

		staged(Stage(text, EditorOptions(wrap = true))) {
			doing { select(Selection(12)) }

			val across = x(12)
			val first = top(12)

			fun caret() = box(editing.caret.offset, editing.caret.leaning)

			// Down a row of the same line: straight below.
			doing { rows(1, extended = false) }
			assertEquals(first + Stage.LINE, caret().top)
			near(across, caret().left)
			assertTrue(editing.selection.head < long.length)

			// Down into a line too short to be that far across: its end. And on into a long one: as far across again.
			doing { rows(1, extended = false) }
			assertEquals(Selection(long.length + 3), editing.selection)
			doing { rows(1, extended = false) }
			assertEquals(first + 3 * Stage.LINE, caret().top)
			near(across, caret().left)
			doing { rows(1, extended = false) }
			assertEquals(first + 4 * Stage.LINE, caret().top)
			near(across, caret().left)

			// And back up the same way, to where it began.
			repeat(4) { doing { rows(-1, extended = false) } }
			assertEquals(Selection(12), editing.selection)

			// From the first row, up is the text's start; from the last, down is its end.
			doing { rows(-1, extended = false) }
			assertEquals(Selection(0), editing.selection)
			doing { select(Selection(text.length - 3)) }
			doing { rows(1, extended = false) }
			assertEquals(Selection(text.length), editing.selection)
		}
	}

	/** Each line of [lines] with the tab stops its tabs should reach, in widths of a tab from where rows begin. */
	private fun Staged.stopped(tab: Float, lines: List<String>) {
		val origin = x(0)
		var from = 0

		for (line in lines) {
			var at = line.indexOf('\t')

			while (at >= 0) {
				val before = x(from + at) - origin
				val after = x(from + at + 1) - origin
				// The next stop past where the tab begins: a tab is never no wider than nothing.
				val stop = (floor(before / tab + 0.01f) + 1) * tab

				near(stop, after, "the tab at $at of \"$line\"")
				at = line.indexOf('\t', at + 1)
			}
			from += line.length + 1
		}
	}

	private val tabbed =
		listOf(
			"        .",
			"\tx",
			"ab\tx",
			"abcd\tx",
			"abc\t\tx",
			"\t\t\tx",
			"你好\tx\t你\tx",
			"😀\tx",
		)

	@Test
	fun aTabReachesTheNextStop_FromTheLinesStartInItsMiddleAndAfterWideCharacters() {
		for (wrap in listOf(true, false))
			staged(Stage(tabbed.joinToString("\n"), EditorOptions(wrap = wrap, tabWidth = 4))) {
				val space = (x(8) - x(0)) / 8

				near(12f, space)
				stopped(4 * space, tabbed)
				// A tab at a line's start is exactly a stop wide, and after four characters another whole one.
				near(x(0) + 4 * space, x(tabbed[0].length + 2), "the leading tab")
				near(
					x(0) + 8 * space,
					x(tabbed.take(3).sumOf { it.length + 1 } + 5),
					"the tab after four characters",
				)
			}
	}

	@Test
	fun tabsReachTheirStopsInAFontWhoseCharactersAreEachTheirOwnWidth() {
		val lines =
			listOf("        .", "\tW", "iii\tW", "WWW\tx", "mmmmmmmm\tx\tiiiii\tx", "il\t\tx")

		for (wrap in listOf(true, false))
			staged(
				Stage(
					lines.joinToString("\n"),
					EditorOptions(wrap = wrap, tabWidth = 8),
					style = Stage.Sans,
					size = IntSize(600, 300),
				),
			) {
				val space = (x(8) - x(0)) / 8

				// Not a font of one width: an i is narrower than a W.
				val narrow =
					x(lines[0].length + 1 + lines[1].length + 2) -
						x(lines[0].length + 1 + lines[1].length + 1)
				val wide = x(lines[0].length + 3) - x(lines[0].length + 2)

				assertTrue(wide > narrow * 1.5f, "W $wide, i $narrow")
				stopped(8 * space, lines)
			}
	}

	@Test
	fun aTabInALowerRowOfALineIsMeasuredFromThatRowsStart() {
		val text = "wwww ".repeat(6) + "ab\tZ wwww"

		staged(Stage(text, EditorOptions(wrap = true, tabWidth = 4))) {
			val tab = text.indexOf('\t')

			// The tab is in the second row, after two characters there: it reaches that row's first stop.
			assertEquals(top(0) + Stage.LINE, top(tab))
			near(x(0) + 2 * 12f, x(tab))
			near(x(0) + 4 * 12f, x(tab + 1))
		}
	}

	private val family = "👨‍👩‍👧‍👦"
	private val flags = "🇫🇷🇩🇪"

	/** Lines of characters that are more than one code unit each, and where each line's characters begin. */
	private val written =
		listOf(
			"a😀b" to listOf(0, 1, 3, 4),
			"x${family}y" to listOf(0, 1, 12, 13),
			flags to listOf(0, 4, 8),
			"e\u0301a👍🏽" to listOf(0, 2, 3, 7),
			"你好吗" to listOf(0, 1, 2, 3),
		)

	@Test
	fun theCaretStepsOverWholeCharacters_HoweverManyCodeUnitsTheyAre() {
		for (wrap in listOf(true, false))
			staged(Stage(written.joinToString("\n") { it.first }, EditorOptions(wrap = wrap))) {
				val places = ArrayList<Int>()
				var from = 0

				for ((line, starts) in written) {
					places += starts.map { from + it }
					from += line.length + 1
				}

				// Forward from the start, and back from the end: every character's start, and nothing between.
				doing { select(Selection(0)) }

				val forward =
					generateSequence(0L) {
						doing { step(forward = true, word = false, extended = false) }
						editing.selection.head.takeIf { head -> head != it }
					}.toList()

				assertEquals(places.map(Int::toLong), forward)

				val back =
					generateSequence(stage.rope.length) {
						doing { step(forward = false, word = false, extended = false) }
						editing.selection.head.takeIf { head -> head != it }
					}.toList()

				assertEquals(places.reversed().map(Int::toLong), back)

				// Rubbing out takes a whole character: the family is gone at once, and the x before it stays.
				doing { select(Selection(written[0].first.length + 1 + 12)) }
				doing { remove(forward = false, word = false) }
				assertEquals("xy", stage.rope.line(1))
			}
	}

	@Test
	fun aPressPutsTheCaretBesideTheCharacterPressed_NeverInsideIt() {
		for (wrap in listOf(true, false))
			staged(Stage(written.joinToString("\n") { it.first }, EditorOptions(wrap = wrap))) {
				var from = 0

				for ((line, starts) in written) {
					for ((start, end) in starts.zipWithNext()) {
						val left = x(from + start)
						val right = x(from + end)
						val y = top(from) + Stage.LINE / 2

						assertTrue(right - left >= 8f, "\"$line\" at $start is ${right - left} wide")
						// Its left half is its start, and its right half its end.
						press(Offset(left + (right - left) * 0.25f, y))
						assertEquals(
							Selection(from + start),
							editing.selection,
							"the left of $start in \"$line\"",
						)
						press(Offset(left + (right - left) * 0.75f, y))
						assertEquals(
							Selection(from + end),
							editing.selection,
							"the right of $start in \"$line\"",
						)
					}
					from += line.length + 1
				}

				// Wide characters are wider than narrow ones, and each of a script as wide as the next.
				val third = written.take(4).sumOf { it.first.length + 1 }

				near(x(third + 1) - x(third), x(third + 2) - x(third + 1), "two of the same script")
				assertTrue(x(third + 1) - x(third) > 12f + 4f)
			}
	}

	@Test
	fun whatIsSelectedOfCharactersOfManyCodeUnitsIsAsWideAsTheyAreDrawn() =
		staged(Stage(written.joinToString("\n") { it.first }, EditorOptions(wrap = true))) {
			val blocks = shown().map { it.block }
			var from = 0

			for ((line, starts) in written) {
				val block = blocks.first { it.from == from.toLong() }

				for ((start, end) in starts.zipWithNext()) {
					val boxes = block.boxes((from + start).toLong(), (from + end).toLong())

					assertEquals(1, boxes.size, "\"$line\" at $start")
					near(x(from + start) - x(from), boxes[0].left)
					near(x(from + end) - x(from), boxes[0].right)
					assertEquals(Stage.LINE, boxes[0].height)
				}

				// The whole line, and its end, which is a little wide.
				val whole = block.boxes(from.toLong(), (from + line.length + 1).toLong())

				assertEquals(if (block.fed) 2 else 1, whole.size)
				from += line.length + 1
			}
		}

	@Test
	fun textWrittenRightToLeftIsPressedSteppedAndSelectedByWholeCharacters() {
		val hebrew = "שלום עולם"
		val text = "abc $hebrew def\n$hebrew\nمرحبا بالعالم 123"

		for (wrap in listOf(true, false))
			staged(Stage(text, EditorOptions(wrap = wrap), size = IntSize(500, 300))) {
				// A step is always one character on in the text, whichever way that is across the row.
				doing { select(Selection(0)) }
				repeat(text.length) { index ->
					assertEquals(index.toLong(), editing.selection.head)
					doing { step(forward = true, word = false, extended = false) }
				}
				assertEquals(text.length.toLong(), editing.selection.head)

				// A press anywhere along a row is a place in that row's line.
				val lines = text.lines()
				var from = 0

				lines.forEachIndexed { index, line ->
					val y = top(from) + Stage.LINE / 2
					val found = HashSet<Long>()

					for (across in 0 until 480 step 3) {
						press(Offset(across.toFloat(), y))
						found += editing.selection.head
					}
					assertTrue(found.all { it in from..from + line.length }, "line $index: $found")
					// Nearly every place of it can be pressed (those where the direction turns are two places drawn as one).
					assertTrue(
						found.size >= line.length - 3,
						"line $index: ${found.size} of ${line.length + 1}",
					)
					from += line.length + 1
				}

				// What is selected of the Hebrew in the first line is as wide as its two halves, which are side by side.
				val block = shown().first().block
				val start = text.indexOf(hebrew)
				val whole = block.boxes(start.toLong(), (start + hebrew.length).toLong())
				val halves =
					block.boxes(start.toLong(), (start + 4).toLong()) +
						block.boxes((start + 4).toLong(), (start + hebrew.length).toLong())

				fun wide(boxes: List<androidx.compose.ui.geometry.Rect>) =
					boxes
						.sumOf {
							it.width.toDouble()
						}.toFloat()

				assertTrue(wide(whole) > 6 * 8f, "the Hebrew is ${wide(whole)} wide")
				near(wide(whole), wide(halves))
				// And it is drawn between the Latin before it and the Latin after it, a space from each.
				assertTrue(
					whole.all { it.left >= x(3) - x(0) && it.right <= x(text.indexOf("def")) - x(0) },
					"$whole",
				)
				// Written right to left: its first character is at its right.
				assertTrue(
					block.boxes(start.toLong(), (start + 1).toLong())[0].left >
						block.boxes((start + 3).toLong(), (start + 4).toLong())[0].left,
				)
			}
	}

	@Test
	fun aHintIsSetBetweenCharacters_AndTheCaretNeverEntersIt() {
		val text = "val x = 1\nfoo(bar)"
		val rope = Rope.of(text)
		val call = text.indexOf("bar")

		val onto =
			decorations(
				of = rope,
				inlays =
					listOf(
						Inlay(5, ": Int"),
						Inlay(call.toLong(), "name:", tip = "The parameter."),
					),
			)

		for (wrap in listOf(true, false))
			staged(Stage(rope, EditorOptions(wrap = wrap), onto)) {
				val chips =
					shown().flatMap { shown ->
						shown.block.laid.chips
							.map { shown to it }
					}

				assertEquals(listOf(": Int", "name:"), chips.map { it.second.hint.text })

				val (within, chip) = chips[0]
				val gap = requireNotNull(within.block.laid.gap(chip))
				val origin = x(0)

				// The hint is where the fifth character ended, wider than its words are long, and the text goes on after it.
				near(origin + 5 * 12f, origin + gap.left)
				assertTrue(gap.width > 5 * 8f, "the hint is ${gap.width} wide")
				near(origin + gap.right, x(5), "the caret at the hint's place is after the hint")
				near(x(5) + 12f, x(6))
				near(x(4) + 12f + gap.width, x(5))

				// Stepping passes it in one step, as it passes any place between two characters.
				doing { select(Selection(4)) }
				doing { step(forward = true, word = false, extended = false) }
				assertEquals(Selection(5), editing.selection)
				doing { step(forward = true, word = false, extended = false) }
				assertEquals(Selection(6), editing.selection)
				doing { step(forward = false, word = false, extended = false) }
				doing { step(forward = false, word = false, extended = false) }
				assertEquals(Selection(4), editing.selection)

				// A press anywhere on it is the one place it is at.
				for (share in listOf(0.1f, 0.5f, 0.9f)) {
					press(Offset(origin + gap.left + gap.width * share, top(0) + 15f))
					assertEquals(Selection(5), editing.selection, "pressed $share across the hint")
				}

				// What is typed at its place goes after it, where the caret is drawn; the hint stays where it was.
				doing { type("y") }
				assertEquals("val xy = 1", stage.rope.line(0))
				assertEquals(Selection(6), editing.selection)

				val after = shown().first().block
				val moved = requireNotNull(after.laid.gap(after.laid.chips.single()))

				near(gap.left, moved.left)
				near(origin + moved.right + 12f, x(6))

				// And what is rubbed out before it takes the character before it, the hint moving back with the text.
				doing { select(Selection(5)) }
				doing { remove(forward = false, word = false) }
				assertEquals("val y = 1", stage.rope.line(0))
				shown().first().block.let {
					near(gap.left - 12f, requireNotNull(it.laid.gap(it.laid.chips.single())).left)
				}
				// The hint in the other line went on being where it was in its own line.
				assertEquals(
					listOf(": Int", "name:"),
					shown()
						.flatMap {
							it.block.laid.chips
						}.map { it.hint.text },
				)
			}
	}

	@Test
	fun hintsAreWrappedWithTheTextTheyAreIn() {
		val words = (1..12).map { "word$it" }
		val text = words.joinToString(" ")
		val rope = Rope.of(text)
		var at = 0
		val inlays =
			words.map { word ->
				Inlay(at.toLong(), "hint:").also { at += word.length + 1 }
			}

		staged(Stage(rope, EditorOptions(wrap = true))) {
			val plain = ((top(text.length) - top(0)) / Stage.LINE).toInt() + 1

			stage.onto = decorations(of = rope, inlays = inlays)
			ui.waitForIdle()

			val block = shown().single().block
			val gaps = block.laid.chips.map { requireNotNull(block.laid.gap(it)) }
			val hinted = ((top(text.length) - top(0)) / Stage.LINE).toInt() + 1

			// Every hint is drawn, each wholly within a row, and the text takes more rows for them.
			assertEquals(12, gaps.size)
			assertTrue(gaps.all { it.left >= 0f && it.right <= 400f - origin() }, "$gaps")
			assertTrue(gaps.map { it.top }.distinct().size >= 3)
			assertTrue(hinted > plain, "$hinted rows with hints, $plain without")
			// Each is before its word: the caret at the word's start is after the hint.
			// (Or begins the row below, where the row was broken between the two.)
			inlays.forEachIndexed { index, inlay ->
				val at = box(inlay.at)
				val gap = gaps[index]

				if (at.top == gap.top + top(text.length) - (hinted - 1) * Stage.LINE) {
					near(gap.right + origin(), at.left, "hint $index")
				} else {
					assertEquals(
						gap.top + top(text.length) - (hinted - 2) * Stage.LINE,
						at.top,
						"hint $index",
					)
					near(origin(), at.left, "hint $index")
				}
			}
		}
	}
}
