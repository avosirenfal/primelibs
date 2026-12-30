package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.decoration.Look
import prime.decoration.Styled
import prime.decoration.decorations
import prime.text.Rope
import prime.text.Selection

/**
 * A text longer than an `Int` counts is seen, pressed, selected and typed into as any other: at its end, which is
 * past 2^32, and either side of 2^31.
 */
@OptIn(ExperimentalTestApi::class)
class LongTest {
	/** Lines of [WIDE] with their line feeds, each begun with its number, joined to themselves until past 2^32. */
	private val text: Rope =
		generateSequence(
			Rope.of(
				(0 until (1 shl 15)).joinToString(
					"",
				) { "%06d abcdefghijklmnopqrstuvwx\n".format(it) },
			),
		) { it + it }.first { it.length > 1L shl 32 }

	@Test
	fun itsEndIsSeenAndTypedAt() {
		for (wrap in listOf(false, true))
			staged(Stage(text, EditorOptions(wrap = wrap))) {
				val end = text.length

				assertTrue(end > 1L shl 32)
				// It opens with its caret at its end, which is scrolled to.
				assertEquals(Selection(end), editing.selection)
				assertTrue(top(end) in 0f..300f - Stage.LINE, "wrap $wrap: the end is at ${top(end)}")
				assertEquals(
					text.lines - 1,
					shown()
						.last()
						.block.piece.line,
				)

				doing { type("typed") }
				assertEquals(end + 5, stage.rope.length)
				assertEquals("\ntyped", stage.rope.slice(end - 1, end + 5))
				assertEquals(Selection(end + 5), editing.selection)
				assertTrue(x(end + 5) - x(end) in 59f..61f)

				// Up a row, and along it by a word: places in the line before.
				doing { rows(-1, extended = false) }
				assertEquals(end - WIDE + 5, editing.selection.head)
				doing { step(forward = false, word = true, extended = true) }
				assertEquals(Selection(end - WIDE + 5, end - WIDE), editing.selection)
				doing { type("X") }
				assertEquals("X7 abc", stage.rope.slice(end - WIDE, end - WIDE + 6))
				assertEquals(end + 1, stage.rope.length)
			}
	}

	@Test
	fun eitherSideOfWhereAnIntEndsIsScrolledToPressedSelectedAndTypedInto() {
		val edge = 1L shl 31
		val painted = Color(0xFF00C000)

		for (wrap in listOf(false, true))
			staged(
				Stage(
					text,
					EditorOptions(wrap = wrap),
					decorations(styled = listOf(Styled(edge - 3, edge + 4, Look(background = painted)))),
				),
			) {
				stage.controller.reveal(edge)
				ui.waitForIdle()

				val row = top(edge)

				assertTrue(row in 300f / 3 - Stage.LINE..300f / 3 + Stage.LINE, "wrap $wrap: $row")
				// What is drawn onto it is drawn: seven characters' ground, over the row above and this one.
				assertTrue(drawn().count(painted) > 6 * 12 * 20, "wrap $wrap")

				// Pressed where its fourth character is: the caret is there.
				press(Offset(x(edge + 3) + 1f, row + Stage.LINE / 2))
				assertEquals(Selection(edge + 3), editing.selection)

				// Selected across the edge, and typed over.
				doing { select(Selection(edge - 10, edge + 10)) }
				assertEquals(
					text.slice(edge - 10, edge + 10),
					stage.rope.slice(editing.selection.from, editing.selection.until),
				)
				doing { type("over") }
				assertEquals(text.length - 16, stage.rope.length)
				assertEquals("over", stage.rope.slice(edge - 10, edge - 6))
				assertEquals(text.slice(edge + 10, edge + 30), stage.rope.slice(edge - 6, edge + 14))
				assertEquals(Selection(edge - 6), editing.selection)
				assertTrue(top(edge - 6) in 0f..300f - Stage.LINE)

				// Its row's end is a place past the edge, where the row is the line; and so is a row down from it.
				doing { edge(end = true, extended = false) }
				if (!wrap)
					assertEquals(edge + 15, editing.selection.head)
				assertTrue(editing.selection.head in edge - 5..edge + 15)
				doing { rows(1, extended = false) }
				assertTrue(editing.selection.head in edge + 1..edge + 15 + WIDE)
			}
	}

	private companion object {
		const val WIDE = 32
	}
}
