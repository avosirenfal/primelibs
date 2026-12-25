package prime.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * What scrolls, scrolled as a hand would: a list of sixty rows composed headless, the wheel turned over it through
 * Compose's own test input, and where its rows are then.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollingTest {
	/** How large the list's text is, in points, and the steps of zoom the wheel asked for with Ctrl held. */
	private class Drawn {
		var points by mutableStateOf(TextPart.Content.points)
		var zooms = emptyList<Int>()
	}

	/**
	 * Sixty rows, each as tall as a row of its text is, in a list scrolled as every list is, at [speed]: what [test]
	 * turns the wheel over.
	 */
	private fun scrolling(
		speed: ScrollSpeed = ScrollSpeed.USUAL,
		test: ComposeUiTest.(Drawn) -> Unit,
	) = runComposeUiTest {
		val drawn = Drawn()

		setContent {
			PrimeTheme {
				val palette = LocalPalette.current
				val type = remember(palette, drawn.points) { Type.of(palette, drawn.points) }

				CompositionLocalProvider(
					// Nothing moves for its own sake, so that the view comes to rest and can be looked at.
					LocalMotion provides false,
					LocalScrollSpeed provides speed,
					LocalType provides type,
				) {
					Box(
						Modifier
							.size(400.dp, 300.dp)
							.focusable()
							.zoomedByWheel {
								drawn.zooms += it
								drawn.points += it
							}.testTag("window"),
					) {
						LazyScrollArea(Modifier.fillMaxSize(), tag = "rows") {
							items(60) { n ->
								Box(
									Modifier
										.fillMaxWidth()
										.height(LocalType.current.row)
										.testTag("row %02d".format(n + 1)),
								) {
									Text("row %02d".format(n + 1), style = LocalType.current.body)
								}
							}
						}
					}
				}
			}
		}
		waitForIdle()
		test(drawn)
	}

	private fun ComposeUiTest.top(name: String): Float =
		onNodeWithTag(name).fetchSemanticsNode().boundsInRoot.top

	/** The wheel turned [notches] toward the user, down the list, over the list. */
	private fun ComposeUiTest.wheel(notches: Int) {
		onNodeWithTag("rows").performMouseInput {
			moveTo(center)
			scroll(notches.toFloat())
		}
		waitForIdle()
	}

	/** The wheel turned [notches] away from the user with Ctrl held, over the list. */
	private fun ComposeUiTest.zoomByWheel(notches: Int) {
		onNodeWithTag("window").requestFocus()
		onNodeWithTag("window").performKeyInput { keyDown(Key.CtrlLeft) }
		onNodeWithTag("rows").performMouseInput {
			moveTo(center)
			scroll(-notches.toFloat())
		}
		onNodeWithTag("window").performKeyInput { keyUp(Key.CtrlLeft) }
		waitForIdle()
	}

	@Test
	fun aNotchOfTheWheelMovesTheListThreeRows_HoweverLargeItIsDrawn() =
		scrolling { drawn ->
			val first = top("row 01")

			// At its usual size, a notch down: the fourth row is where the first was.
			wheel(1)
			assertEquals(first, top("row 04"), 1.5f)

			// Drawn larger, a notch still moves three of its rows, and not a third as many.
			zoomByWheel(4)
			assertEquals(TextPart.Content.points + 4, drawn.points)
			assertEquals(first, top("row 04"), 1.5f)
			wheel(1)
			assertEquals(first, top("row 07"), 1.5f)
		}

	@Test
	fun ctrlAndTheWheelAreStepsOfZoom_AndScrollNothing() =
		scrolling { drawn ->
			val first = top("row 01")

			// Away from the user, larger, a step a notch; toward, smaller. The list stays where it is.
			zoomByWheel(1)
			assertEquals(listOf(1), drawn.zooms)
			zoomByWheel(-2)
			assertEquals(listOf(1, -2), drawn.zooms)
			assertEquals(first, top("row 01"), 0.5f)
		}

	@Test
	fun aNotchMovesTheListAsManyTimesFurtherAsTheUserSpeedsItUp() =
		scrolling(speed = ScrollSpeed.nearest(2f)) {
			val first = top("row 01")

			// Twice as fast: a notch down moves six rows, and the seventh is where the first was.
			wheel(1)
			assertEquals(first, top("row 07"), 1.5f)
		}

	@Test
	fun aTouchpadsScrollsMoveTheListAsTheyCome_AndANotchGlidesFromItsFirstFrameOn() =
		scrolling {
			val first = top("row 05")
			// A row's height, from eight of them, each top whole pixels.
			val row = (top("row 09") - top("row 01")) / 8

			fun turned(notches: Float) =
				onNodeWithTag("rows").performMouseInput {
					moveTo(center)
					scroll(notches)
				}

			mainClock.autoAdvance = false

			// A touchpad's scroll, half a notch: moved at once, a frame later, by all of it, a row and a half.
			turned(0.5f)
			mainClock.advanceTimeByFrame()
			assertEquals(first - row * 1.5f, top("row 05"), 1.5f)

			// A notch moves from its first frame; another turned while it glides adds to where it is going, and it
			// goes on rather than stopping to start again.
			val before = top("row 05")

			turned(1f)
			mainClock.advanceTimeByFrame()

			val once = top("row 05")

			assertTrue(once < before, "moved on the first frame")
			turned(1f)
			mainClock.advanceTimeByFrame()
			assertTrue(top("row 05") < once, "still moving")

			// Done, it is where the three scrolls take it, seven and a half rows down: the twelfth row, seven below the
			// fifth, is half a row above where the fifth was.
			mainClock.autoAdvance = true
			waitForIdle()
			assertEquals(first - row * 0.5f, top("row 12"), 1.5f)
		}
}
