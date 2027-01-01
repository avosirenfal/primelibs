package prime.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.platform.FrameRecomposer
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.text.Rope
import prime.text.Selection
import prime.ui.PrimeTheme

/**
 * The bar beside the text, which is drawn from a guess at how long the text is: that the guess is no business of
 * whoever drags it, in whichever text is shown, and however much of that text has been seen.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollbarTest {
	/** Texts of which the guess at rows is right, and too many, and too few, and not at all even. */
	private val texts: Map<String, Rope> =
		mapOf(
			"short lines" to (0 until 200).joinToString("\n") { "line $it" },
			"one row too many" to (0 until 10).joinToString("\n") { "line $it" },
			"a few rows too many" to (0 until 14).joinToString("\n") { "line $it" },
			"many short lines" to (0 until 20_000).joinToString("\n") { "line $it" },
			"prose" to (0 until 60).joinToString("\n\n") { "word$it ".repeat(100 + it % 60) },
			"code" to
				(0 until 400)
					.joinToString("\n") { "\t".repeat(it % 4) + "word ".repeat(it * 7 % 23) },
			"empty lines, then prose" to "\n".repeat(60) + "and words ".repeat(900),
			"one long line" to "a line with no end to it ".repeat(4_000),
			"wide characters" to (0 until 80).joinToString("\n") { "漢字仮名交じり文".repeat(1 + it % 9) },
		).mapValues { Rope.of(it.value) }

	/** Texts shown one at a time in the one editor, each with a controller of its own, as a program shows its files. */
	private class Files(
		val texts: List<Rope>,
		val options: EditorOptions,
	) {
		var at by mutableIntStateOf(0)
		lateinit var controller: EditorController

		val view: View get() = requireNotNull(controller.shown).view

		@Composable
		fun Shown() {
			PrimeTheme {
				Box(Modifier.size(400.dp, 300.dp)) {
					val shown = at
					val own = remember(shown) { EditorController().also { it.select(Selection(0)) } }

					controller = own
					Editor(
						texts[shown],
						onEvent = {},
						Modifier.fillMaxSize().testTag(Stage.TAG),
						own,
						session = "$shown",
						options = options,
						style = Stage.Mono,
					)
				}
			}
		}
	}

	/** Where the thumb is drawn: what is not the ground's colour in the middle of the bar, where no text comes. */
	private fun PixelMap.thumb(): IntRange {
		val ground = this[BAR.toInt(), 0]
		val rows =
			(0 until height).filter {
				val drawn = this[BAR.toInt(), it]

				abs(drawn.red - ground.red) + abs(drawn.green - ground.green) +
					abs(drawn.blue - ground.blue) > 0.15f
			}

		return rows.first()..rows.last()
	}

	private fun ComposeUiTest.thumb(): IntRange {
		waitForIdle()

		return onNodeWithTag(Stage.TAG).captureToImage().toPixelMap().thumb()
	}

	@Test
	fun theThumbStaysUnderThePointerThatDragsIt_InEachTextShownInTurn() {
		// Each twice: as it is first shown, and come back to from another.
		val names =
			listOf("short lines", "prose", "a few rows too many", "code", "many short lines")
		val turns = names.indices + names.indices.reversed().drop(1)

		for (wrap in listOf(false, true)) {
			// Where rows are not broken, text that is wider than the room is drawn under the bar.
			val files =
				Files(
					names.map {
						if (wrap)
							texts.getValue(it)
						else
							Rope.of("line\n".repeat(20 * (1 + it.length)))
					},
					EditorOptions(wrap = wrap, lineNumbers = true, markRoom = true),
				)

			runComposeUiTest {
				setContent { files.Shown() }
				for (turn in turns) {
					files.at = turn

					val what = "wrap $wrap, ${names[turn]}"
					val taken = thumb()
					val from = (taken.first + taken.last) / 2f
					val travel = 298f - (taken.last - taken.first)
					val editor = onNodeWithTag(Stage.TAG)

					editor.performMouseInput {
						moveTo(Offset(BAR, from))
						press()
					}

					// Down in small steps, as a hand moves, and some of the way back.
					val down = (1..30).map { from + travel * 0.9f * it / 30 }

					for (y in down + down.takeLast(12).reversed()) {
						editor.performMouseInput { moveTo(Offset(BAR, y)) }

						val now = thumb()

						assertEquals(
							y - from,
							(now.first - taken.first).toFloat(),
							1.01f,
							"$what: $now at $y",
						)
					}

					val held = thumb()

					editor.performMouseInput { release() }
					// And let go, it is where it was held: what it says of the text is where it put the text.
					assertEquals(held.first.toFloat(), thumb().first.toFloat(), 1.01f, what)

					val scrolled = runOnIdle { files.view.beside.scrollOffset } > 0.0

					assertTrue(scrolled, what)
				}
			}
		}
	}

	@Test
	fun theBarSaysTheTextIsWhereItPutIt_WhereverThatIs_AndTheTextGoesOnAsTheBarDoes() {
		for (wrap in listOf(false, true))
			for ((name, text) in texts)
				staged(Stage(text, EditorOptions(wrap = wrap))) {
					val bar = view.beside
					val what = "wrap $wrap, $name"
					var from = -1L
					var into = 0f

					if (!seeing { tall })
						return@staged
					for (step in 0..200) {
						val share = step / 200.0

						ui.runOnIdle {
							val most = bar.contentSize - bar.viewportSize

							runBlocking { bar.scrollTo(share * most) }
							assertEquals(share, bar.scrollOffset / most, 1e-4, what)
						}

						// The first piece in sight is never before the one that was, nor less far scrolled into.
						val (at, top) = seeing { frame().shown.first().let { it.block.from to it.top } }

						assertTrue(
							at > from || (at == from && -top >= into - 0.01f),
							"$what: back from $from, $into to $at, ${-top} at $share",
						)
						from = at
						into = -top
					}
					// All the way is all the way: the last row stands at the foot, and at the top the first as it began.
					assertEquals(300f - 20f, seeing { frame().shown.last().bottom }, 0.01f, what)
					ui.runOnIdle { runBlocking { bar.scrollTo(0.0) } }
					assertEquals(8f, seeing { frame().shown.first().top }, 0.01f)
				}
	}

	@Test
	fun whatTheBarSaysOfATextIsTheSameHoweverMuchOfItHasBeenSeen() {
		for (wrap in listOf(false, true))
			for ((name, text) in texts) {
				/** What the bar says of the text from a third of the way down it, [seen] through first or not. */
				fun said(seen: Boolean): List<Double> {
					var said = emptyList<Double>()

					staged(Stage(text, EditorOptions(wrap = wrap))) {
						val bar = view.beside

						if (seen)
							doing { repeat(300) { view.scroll(if (it < 150) -280f else 280f) } }
						ui.runOnIdle {
							runBlocking { bar.scrollTo((bar.contentSize - bar.viewportSize) / 3) }
							said = listOf(bar.contentSize, bar.viewportSize, bar.scrollOffset)
						}

						val top = seeing { frame().rows.first() }

						said += listOf(top.line.toDouble(), top.top.toDouble())
					}

					return said
				}

				assertEquals(said(seen = false), said(seen = true), "wrap $wrap, $name")
			}
	}

	@Test
	fun theWheelsLastGlideIsOverOnceTheBarIsDragged() =
		staged(Stage(texts.getValue("short lines"), EditorOptions(wrap = true))) {
			doing { select(Selection(0)) }
			ui.mainClock.autoAdvance = false

			val editor = ui.onNodeWithTag(Stage.TAG)

			editor.performMouseInput {
				moveTo(Offset(100f, 100f))
				scroll(5f)
			}
			ui.mainClock.advanceTimeByFrame()
			ui.mainClock.advanceTimeByFrame()
			assertTrue(view.beside.scrollOffset > 0.0, "the wheel has begun to turn the text")
			// As the bar does it: the glide has to be let end, on this same thread.
			ui.runOnIdle {
				CoroutineScope(Dispatchers.Unconfined).launch { view.beside.scrollTo(2_000.0) }
			}
			ui.mainClock.advanceTimeBy(1_000)
			assertEquals(2_000.0, view.beside.scrollOffset, 0.1)
			ui.mainClock.autoAdvance = true
		}

	/** The editor in a scene of its own, which says what pointer it asks for: each place the pointer went, and what it was there. */
	@OptIn(InternalComposeUiApi::class)
	@Test
	fun thePointerIsAnArrowOverTheBarAndForAsLongAsTheBarHasIt_AndTheTextsOverTheText() {
		var icon by mutableStateOf<PointerIcon?>(null)
		val stage = Stage(texts.getValue("prose"), EditorOptions(wrap = true))
		val picture = ImageBitmap(400, 300)
		val frames = FrameRecomposer(Dispatchers.Unconfined) {}

		val scene =
			CanvasLayersComposeScene(
				frameRecomposer = frames,
				size = IntSize(400, 300),
				platformContext =
					object : PlatformContext.Empty() {
						override fun setPointerIcon(pointerIcon: PointerIcon) {
							icon = pointerIcon
						}
					},
			)

		var time = 0L

		fun at(
			x: Float,
			y: Float,
			type: PointerEventType = PointerEventType.Move,
		): PointerIcon? {
			scene.sendPointerEvent(
				type,
				Offset(x, y),
				button = PointerButton.Primary.takeIf { type != PointerEventType.Move },
			)
			repeat(3) {
				time += 16_000_000L
				Snapshot.sendApplyNotifications()
				frames.performFrame(time)
				scene.measureAndLayout()
				scene.draw(Canvas(picture))
			}

			return icon
		}

		scene.setContent { stage.Shown() }
		at(100f, 100f)
		at(101f, 100f)

		val thumb = picture.toPixelMap().thumb()
		val on = (thumb.first + thumb.last) / 2f

		assertEquals(PointerIcon.Text, at(387f, 150f))
		// The whole of the bar, its track and its thumb and the room around them, to the very edge.
		for ((x, y) in listOf(388.5f to 0.5f, 388.5f to 150f, 399.5f to 299f, BAR to on))
			assertEquals(PointerIcon.Default, at(x, y), "at $x, $y")
		// Held, it is the bar's wherever it goes; let go, the text's again.
		at(BAR, on, PointerEventType.Press)
		assertEquals(PointerIcon.Default, at(BAR, 150f))
		assertEquals(PointerIcon.Default, at(200f, 150f))
		assertEquals(PointerIcon.Text, at(200f, 150f, PointerEventType.Release))
		scene.close()
		frames.close()
	}

	private companion object {
		/** The middle of the bar, across an editor 400 wide. */
		const val BAR = 394f
	}
}
