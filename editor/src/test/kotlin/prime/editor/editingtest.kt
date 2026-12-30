package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.decoration.Decorations
import prime.decoration.Inlay
import prime.decoration.Look
import prime.decoration.Styled
import prime.decoration.decorations
import prime.text.Change
import prime.text.Rope
import prime.text.Selection
import prime.text.changed
import prime.text.characterAt

/**
 * The editor done to at random, by a user and by its caller at once, against a string that is only ever changed as
 * the editor says: whatever is done, the editor shows its caller's text, its caret is beside whole characters, and
 * what it has laid out is the text it shows.
 */
class EditingTest {
	private val typed =
		listOf(
			"a",
			"b",
			" ",
			"word",
			"\n",
			"\t",
			"😀",
			"é",
			"你好",
			"👨‍👩‍👧‍👦",
			"שלום",
			", ",
			"(",
			"x".repeat(40),
		)

	private fun Staged.sound(model: String, what: String) {
		ui.waitForIdle()

		val chosen = editing.selection

		assertEquals(model, stage.rope.toString(), what)
		assertEquals(model, editing.rope.toString(), what)
		assertEquals(chosen, stage.controller.selection, what)
		for (end in listOf(chosen.anchor, chosen.head)) {
			assertTrue(end in 0..model.length, "$what: $chosen in ${model.length}")
			assertEquals(
				end.toInt(),
				model.characterAt(end.toInt()),
				"$what: $end is inside a character",
			)
		}

		// What is drawn is the text shown: every piece in sight is its own stretch of it, one after another.
		val shown = shown()

		for ((index, one) in shown.withIndex()) {
			val block = one.block

			assertEquals(
				model.substring(block.from.toInt(), block.until.toInt()),
				block.laid.matter.text,
				what,
			)
			if (index > 0 && shown[index - 1].block.piece.line == block.piece.line)
				assertEquals(shown[index - 1].block.until, block.from, what)
		}
	}

	private fun played(seed: Int, start: String, wrap: Boolean, steps: Int) {
		val random = Random(seed)
		val stage = Stage(start, EditorOptions(wrap = wrap, lineNumbers = seed % 2 == 0))
		var model = start
		var told = 0

		staged(stage) {
			/** A place of the text beside whole characters, as a caller's is. */
			fun place() = model.characterAt(random.nextInt(model.length + 1))

			/** What the editor said it did, done to the string. */
			fun heard() {
				ui.waitForIdle()
				stage.events.drop(told).filterIsInstance<EditorEvent.Replaced>().forEach {
					model = model.changed(Change(it.from, it.until, it.text))
					assertEquals(Selection(it.from + it.text.length), it.selection)
				}
				told = stage.events.size
			}

			repeat(steps) { step ->
				val what = "seed $seed, step $step"
				val extended = random.nextInt(4) == 0
				var revealed = true

				when (random.nextInt(20)) {
					0, 1, 2, 3, 4 -> doing { type(typed.random(random)) }
					5 -> doing { remove(forward = random.nextBoolean(), word = random.nextInt(4) == 0) }
					6, 7 -> doing { step(random.nextBoolean(), word = random.nextInt(3) == 0, extended) }
					8, 9 -> doing { rows(if (random.nextBoolean()) 1 else -1, extended) }
					10 ->
						doing {
							rows(
								if (random.nextBoolean())
									view.page
								else
									-view.page,
								extended,
								page = true,
							)
						}
					11 -> doing { edge(random.nextBoolean(), extended, whole = random.nextInt(5) == 0) }
					// Any two places, even inside characters: the editor selects beside whole ones.
					12 ->
						doing {
							select(
								Selection(
									random.nextInt(model.length + 1),
									random.nextInt(model.length + 1),
								),
							)
						}
					13 ->
						press(
							Offset(
								random.nextInt(stage.size.width - 14).toFloat(),
								random.nextInt(stage.size.height - 14).toFloat(),
							),
						)
					// The caller's own change, with and without saying where the caret goes.
					14, 15 -> {
						val from = place()
						val until = minOf(model.length, model.characterAt(from + random.nextInt(30)))
						val put =
							if (random.nextBoolean())
								typed.random(random)
							else
								""

						model = model.changed(Change(from, until, put))
						stage.rope = stage.rope.replaced(from, until, put)
						if (random.nextBoolean())
							stage.controller.select(Selection(from + put.length))
						else
							revealed = false
					}
					16 -> stage.controller.select(Selection(place(), place()))
					17 -> {
						doing { view.scroll((random.nextInt(600) - 300).toFloat()) }
						revealed = false
					}
					18 -> {
						stage.options = stage.options.copy(wrap = !stage.options.wrap)
						revealed = false
					}
					else -> {
						// Something drawn onto it, of the text as it is now, or nothing; and the room another size.
						stage.onto =
							if (random.nextBoolean())
								decorations(
									of = stage.rope,
									styled =
										listOf(
											Styled(place().toLong(), (place() + 5).toLong(), Look(italic = true)),
										),
									inlays = listOf(Inlay(place().toLong(), "hint")),
								)
							else
								Decorations.None
						stage.size = IntSize(250 + random.nextInt(300), 200 + random.nextInt(200))
						revealed = false
					}
				}
				heard()
				sound(model, what)
				// What moved the caret brought it into sight.
				if (revealed)
					assertNotNull(
						seeing {
							box(editing.caret)
						},
						"$what: the caret at ${editing.caret} is not in sight",
					)
			}

			// The same text given again is nothing new: nothing is told, and nothing moves.
			val chosen = editing.selection

			told = stage.events.size
			stage.rope = Rope.of(model)
			ui.waitForIdle()
			assertEquals(told, stage.events.size)
			assertEquals(chosen, editing.selection)
			sound(model, "seed $seed, given again")
		}
	}

	@Test
	fun whateverIsDoneTheEditorShowsItsCallersText_WithItsCaretBesideWholeCharacters() {
		val start =
			(1..30).joinToString("\n") { line ->
				when (line % 5) {
					0 -> ""
					1 -> "\tline $line, with a 😀 and שלום in it"
					2 -> "word ".repeat(30)
					else -> "line $line"
				}
			}

		played(1, start, wrap = true, steps = 400)
		played(2, start, wrap = false, steps = 400)
		played(3, "", wrap = true, steps = 300)
	}

	@Test
	fun aLineLongEnoughToBeManyPiecesIsEditedAsAShortOneIs() {
		// Six thousand characters and no line's end: three pieces, broken into rows or side by side.
		val start = (1..1000).joinToString(" ") { "w$it" }

		played(4, start, wrap = true, steps = 250)
		played(5, start, wrap = false, steps = 250)
	}
}
