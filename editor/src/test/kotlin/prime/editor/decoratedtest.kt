package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.decoration.Decorations
import prime.decoration.Edit
import prime.decoration.Inlay
import prime.decoration.LineMark
import prime.decoration.Look
import prime.decoration.Note
import prime.decoration.Styled
import prime.decoration.Underline
import prime.decoration.decorations
import prime.decoration.lineMarks
import prime.text.Rope
import prime.text.Selection

/**
 * What is drawn onto the text: how looks said of the same place come to one, what a note and a hint say when the
 * pointer rests on them, the gutter and what is in it, what was made for an older text carried to the one shown, and
 * which changes of all that lay text out again.
 */
@OptIn(ExperimentalTestApi::class)
class DecoratedTest {
	private val red = Color(0xFFFF0000)
	private val green = Color(0xFF00FF00)
	private val blue = Color(0xFFD6E6FF)

	private fun near(expected: Float, actual: Float, what: String = "") =
		assertTrue(abs(expected - actual) <= 0.75f, "$what: $actual is not $expected")

	@Test
	fun looksSaidOfTheSamePlaceComeToOne_ALaterOverAnEarlier() {
		val heavy = Look(weight = FontWeight.Bold)

		val runs =
			resolved(
				10,
				30,
				listOf(
					Triple(0, 15, Look(color = red)),
					Triple(12, 20, Look(background = blue)),
					Triple(14, 40, heavy),
					Triple(18, 19, Look(color = green, weight = FontWeight.Normal)),
					Triple(25, 25, Look(color = green)),
					Triple(50, 60, Look(color = green)),
				),
			)

		assertEquals(
			listOf(
				Triple(10, 12, Look(color = red)),
				Triple(12, 14, Look(color = red, background = blue)),
				Triple(14, 15, Look(color = red, background = blue, weight = FontWeight.Bold)),
				Triple(15, 18, Look(background = blue, weight = FontWeight.Bold)),
				Triple(18, 19, Look(color = green, background = blue, weight = FontWeight.Normal)),
				Triple(19, 20, Look(background = blue, weight = FontWeight.Bold)),
				Triple(20, 30, heavy),
			),
			runs.map { Triple(it.from.toInt(), it.until.toInt(), it.look) },
		)
		assertEquals(emptyList<Run>(), resolved(0, 10, emptyList()))
	}

	@Test
	fun aNotesLookIsDrawnOverTheLooksOfWhatItIsAbout() {
		val text = "val x = cuont + other"
		val wrong = text.indexOf("cuont")
		val wavy = Look(underline = Underline(Underline.Shape.Wavy, red))

		staged(
			Stage(
				text,
				onto =
					decorations(
						// A straight green line under more than the note is about; the note's wavy red one is over it.
						styled =
							listOf(
								Styled(4, text.length.toLong(), Look(underline = Underline(color = green))),
							),
						notes =
							listOf(
								Note(wrong.toLong(), (wrong + 5).toLong(), "Unresolved reference: cuont", wavy),
							),
					),
			),
		) {
			val unders = shown().single().block.unders
			val origin = x(0)

			assertEquals(
				listOf(Underline(color = green), wavy.underline, Underline(color = green)),
				unders.map { it.look.underline },
			)
			near(x(wrong) - origin, unders[1].boxes.single().left)
			near(x(wrong + 5) - origin, unders[1].boxes.single().right)

			// And so it is drawn: red under the word and nowhere else, green beside it and not under it.
			val pixels = drawn()
			val word = x(wrong).toInt() + 1 until x(wrong + 5).toInt() - 1

			assertTrue(
				pixels.tinted(red, word) > 20,
				"red under the word: ${pixels.tinted(red, word)}",
			)
			assertEquals(0, pixels.tinted(red, 0 until word.first - 2))
			assertEquals(0, pixels.tinted(red, word.last + 3 until pixels.width))
			assertEquals(0, pixels.tinted(green, word))
			assertTrue(pixels.tinted(green, 0 until word.first) > 20)
			assertTrue(pixels.tinted(green, word.last + 2 until pixels.width) > 20)
		}
	}

	@Test
	fun whatANoteSaysIsShownWhileThePointerRestsOnWhatItIsAbout() {
		val text = "val x = cuont\nsecond line"
		val wrong = text.indexOf("cuont")
		val rope = Rope.of(text)

		val onto =
			decorations(
				of = rope,
				notes =
					listOf(
						Note(wrong.toLong(), (wrong + 5).toLong(), "Unresolved reference: cuont"),
					),
				inlays = listOf(Inlay(5, ": Int", tip = "The type worked out.")),
			)

		for (wrap in listOf(true, false))
			staged(Stage(rope, EditorOptions(wrap = wrap), onto)) {
				val editor = ui.onNodeWithTag(Stage.TAG)
				val tip = { ui.onNodeWithTag(TIP_TAG) }

				fun rest(at: Offset) {
					editor.performMouseInput { moveTo(at) }
					ui.mainClock.advanceTimeBy(1_000)
					ui.waitForIdle()
				}

				// Nothing is said until the pointer has rested; and nothing of text that no note is about.
				editor.performMouseInput { moveTo(Offset(x(wrong + 2), top(0) + 15f)) }
				ui.waitForIdle()
				tip().assertDoesNotExist()
				ui.mainClock.advanceTimeBy(1_000)
				ui.waitForIdle()
				tip().assertTextEquals("Unresolved reference: cuont")

				rest(Offset(x(2), top(0) + 15f))
				tip().assertDoesNotExist()
				rest(Offset(x(wrong + 2), top(0) + 45f))
				tip().assertDoesNotExist()

				// A hint says what it has to say, too.
				val block = shown().first().block
				val gap = requireNotNull(block.laid.gap(block.laid.chips.single()))

				rest(Offset(origin() + gap.center.x, top(0) + 15f))
				tip().assertTextEquals("The type worked out.")

				// Shown again over the word, it is gone as soon as anything is typed.
				rest(Offset(x(wrong + 4), top(0) + 15f))
				tip().assertTextEquals("Unresolved reference: cuont")
				doing { type("z") }
				tip().assertDoesNotExist()
			}
	}

	/** How much ink there is in [columns] by [rows]: how far from [ground] its pixels are, all told. */
	private fun PixelMap.ink(ground: Color, columns: IntRange, rows: IntRange): Float {
		var ink = 0f

		for (y in rows)
			for (x in columns)
				ink += abs(this[x, y].luminance() - ground.luminance())

		return ink
	}

	@Test
	fun theGutterIsAsWideAsWhatIsInIt_AndThereIsNoneForNothing() {
		val few = (1..99).joinToString("\n") { "line $it" }
		val many = (1..12_345).joinToString("\n") { "line $it" }

		staged(Stage(few, EditorOptions(wrap = false))) {
			doing { select(Selection(0)) }
			// Neither numbers nor marks: no gutter, and the text a little in from the edge.
			assertEquals(0f, seeing { frame().gutter })
			assertEquals(12f, x(0))

			// Marks alone: room for them, and no more.
			stage.onto = decorations(marks = listOf(LineMark(1, 3, Edit.Added)))
			ui.waitForIdle()

			val marked = seeing { frame().gutter }

			assertTrue(marked in 6f..16f, "a gutter of $marked for marks")
			assertEquals(marked + 8f, x(0))

			// Numbers: room for two digits; and for five, three digits more.
			stage.onto = Decorations.None
			stage.options = EditorOptions(wrap = false, lineNumbers = true)
			ui.waitForIdle()

			val two = seeing { frame().gutter }
			val digit = seeing { setting.digit }

			assertTrue(two > 2 * digit + 12f, "a gutter of $two for two digits of $digit")
			assertEquals(two + 8f, x(0))

			stage.rope = Rope.of(many)
			stage.controller.select(Selection(0))
			ui.waitForIdle()
			assertTrue(abs(seeing { frame().gutter } - two - 3 * digit) <= 1f)

			// Numbers and marks: the marks' room besides.
			stage.onto = decorations(marks = listOf(LineMark(1, 3, Edit.Added)))
			ui.waitForIdle()
			assertTrue(seeing { frame().gutter } > two + 3 * digit + 2f)
		}
	}

	@Test
	fun eachLinesNumberIsBesideItsFirstRow_AndTheCaretsLinesIsStronger() {
		val long = "wwww ".repeat(12).trim()
		val text = "one\n$long\nthree\nfour"

		staged(Stage(text, EditorOptions(wrap = true, lineNumbers = true))) {
			doing { select(Selection(0)) }

			val gutter = seeing { frame().gutter }.toInt()
			val surface = palette.surface
			// Short of the hairline at the gutter's edge.
			val columns = 0 until gutter - 2
			val third = text.indexOf("three")

			fun band(offset: Int) = top(offset).toInt() until top(offset).toInt() + 30

			val pixels = drawn()

			// The second line is in three rows: its number is beside the first, and nothing beside the others.
			assertEquals(top(4) + 3 * Stage.LINE, top(third))
			for (line in listOf(0, 4, third, text.indexOf("four")))
				assertTrue(
					pixels.ink(surface, columns, band(line)) > 3f,
					"a number beside the line at $line",
				)
			assertEquals(0f, pixels.ink(surface, columns, band(4).last + 1..band(4).last + 60))
			// Nothing of a number is in the text, and no text in the gutter: the numbers are right against its edge.
			assertEquals(0f, pixels.ink(surface, 0 until 8, 0 until 300))
			assertEquals(surface.toArgb(), pixels[gutter + 3, top(0).toInt() + 15].toArgb())

			// The caret's line's number is stronger than it is when the caret is elsewhere.
			val strong = pixels.ink(surface, columns, band(0))

			doing { select(Selection(third)) }

			val after = drawn()

			assertTrue(after.ink(surface, columns, band(0)) < strong * 0.85f)
			assertTrue(
				after.ink(surface, columns, band(third)) >
					pixels.ink(surface, columns, band(third)) * 1.15f,
			)

			// Turned off, they are gone, and the text is where text begins.
			stage.options = EditorOptions(wrap = true)
			ui.waitForIdle()
			assertEquals(12f, x(0))
			assertEquals(0f, drawn().ink(surface, 0 until 10, 0 until 300))
		}
	}

	@Test
	fun theMarksBesideLinesAreDrawnInTheGutter_AndItDoesNotScrollAcross() {
		val before = Rope.of((1..12).joinToString("\n") { "line $it" })

		// The second line changed, the fifth and sixth taken out, and two put in after the ninth.
		val after =
			Rope.of(
				(1..12)
					.filter { it != 5 && it != 6 }
					.joinToString("\n") {
						when (it) {
							2 -> "line two, now a good deal longer than the editor is wide, and going on"
							9 -> "line 9\nnew\nnew too"
							else -> "line $it"
						}
					},
			)

		val marks = lineMarks(before, after)

		assertEquals(
			listOf(
				LineMark(1, 2, Edit.Modified),
				LineMark(4, 4, Edit.Removed),
				LineMark(7, 9, Edit.Added),
			),
			marks,
		)
		staged(
			Stage(
				after,
				EditorOptions(wrap = false, lineNumbers = true),
				decorations(marks = marks),
			),
		) {
			doing { select(Selection(0)) }

			val tones = Tones(palette)
			val gutter = seeing { frame().gutter }.toInt()
			val pixels = drawn()

			fun rows(line: Int) = 8 + line * 30 until 8 + (line + 1) * 30

			// A bar the height of the lines it marks, and a marker at the seam where lines were taken out.
			assertTrue(pixels.count(tones.modified, 0 until gutter, rows(1)) >= 30 * 2)
			assertEquals(0, pixels.count(tones.modified, 0 until gutter, rows(2)))
			assertTrue(pixels.count(tones.added, 0 until gutter, rows(7)) >= 30 * 2)
			assertTrue(pixels.count(tones.added, 0 until gutter, rows(8)) >= 30 * 2)
			assertEquals(0, pixels.count(tones.added, 0 until gutter, rows(6)))
			assertTrue(
				pixels.count(tones.removed, 0 until gutter, 8 + 4 * 30 - 6..8 + 4 * 30 + 6) >= 6,
			)
			assertEquals(0, pixels.count(tones.removed, 0 until gutter, rows(1)))
			// None of it in the text.
			for (tone in listOf(tones.added, tones.modified, tones.removed))
				assertEquals(0, pixels.count(tone, gutter until pixels.width))

			// Scrolled across, the text goes under the gutter, which stays as it was.
			val was = x(0)

			doing { view.slide(300f) }
			near(was - 300f, x(0))

			val slid = drawn()

			for (y in 0 until slid.height)
				for (x in 0 until gutter)
					assertEquals(pixels[x, y], slid[x, y], "the gutter at $x, $y")
		}
	}

	@Test
	fun whatWasMadeForAnOlderTextIsCarriedToTheTextShown() {
		val rope = Rope.of("The quick brown fox")
		// The word "quick" painted behind, as whatever colours the text saw it before anything was typed.
		val onto =
			decorations(of = rope, styled = listOf(Styled(4, 9, Look(background = blue))))

		staged(Stage(rope, EditorOptions(wrap = true), onto)) {
			fun behind() =
				shown()
					.single()
					.block.backs
					.single()
					.boxes
					.single()

			val origin = x(0)

			near(x(4) - origin, behind().left)
			near(x(9) - origin, behind().right)

			// Typed before it: it moves along. Typed inside it: it grows. And rubbed out of: it shrinks.
			doing { select(Selection(0)) }
			"So ".forEach { doing { type(it.toString()) } }
			assertEquals("So The quick brown fox", stage.rope.toString())
			near(x(7) - origin, behind().left)
			near(x(12) - origin, behind().right)

			doing { select(Selection(9)) }
			doing { type("i") }
			doing { type("i") }
			near(x(7) - origin, behind().left)
			near(x(14) - origin, behind().right)
			doing { remove(forward = false, word = false) }
			near(x(13) - origin, behind().right)

			// Typed after it: it stays. The word rubbed out whole: nothing is painted.
			doing { select(Selection(stage.rope.length)) }
			doing { type("!") }
			near(x(7) - origin, behind().left)
			near(x(13) - origin, behind().right)
			doing { select(Selection(7, 13)) }
			doing { remove(forward = false, word = false) }
			assertEquals(emptyList<Painted>(), shown().single().block.backs)

			// Whoever colours the text catches up: what it says of the text shown is drawn as it says.
			stage.onto =
				decorations(of = stage.rope, styled = listOf(Styled(1, 3, Look(background = blue))))
			ui.waitForIdle()
			near(x(1) - origin, behind().left)
			near(x(3) - origin, behind().right)

			// And what the caller itself does to the text carries it as what is typed does.
			stage.rope = stage.rope.replaced(0, 0, ">> ")
			ui.waitForIdle()
			near(x(4) - origin, behind().left)
			near(x(6) - origin, behind().right)
		}
	}

	/** [lines] lines of a program, and its colours as whatever reads it would say them. */
	private fun program(lines: Int) =
		(1..lines).joinToString("\n") { "val number$it = $it // the number $it" }

	private fun coloured(
		text: String,
		keyword: Color = Color(0xFF0033B3),
		behind: Color = Color.Unspecified,
		slanted: (Int) -> Boolean = { true },
		under: Underline? = null,
	): List<Styled> {
		var from = 0

		return text.lines().flatMapIndexed { index, line ->
			val comment = line.indexOf("//")

			listOf(
				Styled(
					from.toLong(),
					(from + 3).toLong(),
					Look(color = keyword, background = behind, underline = under),
				),
				Styled(
					(from + comment).toLong(),
					(from + line.length).toLong(),
					Look(color = Color(0xFF8C8C8C), italic = true.takeIf { slanted(index) }),
				),
			).also { from += line.length + 1 }
		}
	}

	@Test
	fun onlyWhatMovesTheTextLaysItOutAgain() {
		val text = program(40)
		val rope = Rope.of(text)

		staged(Stage(rope, EditorOptions(wrap = false), size = IntSize(500, 300))) {
			doing { select(Selection(0)) }

			// What is in sight is laid out, and no more of forty lines than that: ten rows, and what the foot cuts.
			val plain = made()
			val sight = shown().size

			assertTrue(sight in 10..11, "$sight pieces in sight")
			assertTrue(plain <= 2 * sight, "$plain pieces laid out")

			// Colours, and a comment slanted, come a moment after the text: the lines in sight are laid out with them.
			stage.onto = decorations(of = rope, styled = coloured(text))
			ui.waitForIdle()

			val first = made() - plain

			assertEquals(sight, first, "laid out again for their colours")

			// The same said again, as whatever colours the text says it many times a second while it reads on:
			// nothing is laid out.
			repeat(5) {
				stage.onto = decorations(of = rope, styled = coloured(text))
				ui.waitForIdle()
			}
			assertEquals(plain + first, made())

			// What is painted behind the text and under it is not the text's shape: nothing is laid out for it.
			stage.onto =
				decorations(
					of = rope,
					styled = coloured(text, behind = blue, under = Underline(Underline.Shape.Wavy, red)),
					notes =
						listOf(
							Note(4, 11, "A note.", Look(underline = Underline(Underline.Shape.Dotted))),
						),
				)
			ui.waitForIdle()
			assertEquals(plain + first, made())
			assertTrue(drawn().count(blue) > 10 * 20 * 20)

			// One line's comment no longer slanted: that line is laid out again, and no other.
			stage.onto = decorations(of = rope, styled = coloured(text, slanted = { it != 3 }))
			ui.waitForIdle()
			assertEquals(plain + first + 1, made())

			// Back as it was: what was laid out for that is still kept.
			stage.onto = decorations(of = rope, styled = coloured(text))
			ui.waitForIdle()
			assertEquals(plain + first + 1, made())

			// A colour of the text itself is part of how it is laid out (see the report): the lines in sight again.
			stage.onto = decorations(of = rope, styled = coloured(text, keyword = green))
			ui.waitForIdle()
			assertEquals(plain + 2 * first + 1, made())
		}
	}
}
