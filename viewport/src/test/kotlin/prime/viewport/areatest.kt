package prime.viewport

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.ui.PrimeTheme

/**
 * The area as a user meets it: composed headless around a red square of the world, then dragged and scrolled through
 * Compose's own test input, with what it asked its owner for and what it drew checked.
 */
@OptIn(ExperimentalTestApi::class)
class AreaTest {
	/** What the area is given and what it said: the owner's side of it. */
	private class Shown(
		val pixels: Float,
	) {
		var viewport by mutableStateOf(Viewport())
		var bounds by mutableStateOf<Rect?>(null)
		var pans by mutableStateOf(PanChords.MIDDLE)
		var size = Size.Zero
		val asked = mutableListOf<Viewport>()
		var sight = Rect.Zero
	}

	/** An area 400 by 300 pixels on a display of [pixels] to the dp, and [test] done to it. */
	private fun area(pixels: Float = 1f, test: ComposeUiTest.(Shown) -> Unit) =
		runComposeUiTest {
			val shown = Shown(pixels)

			setContent {
				CompositionLocalProvider(LocalDensity provides Density(pixels)) {
					PrimeTheme {
						ViewportArea(
							shown.viewport,
							onViewport = {
								shown.asked += it
								shown.viewport = it
							},
							Modifier.size(400.dp / pixels, 300.dp / pixels).testTag("area"),
							bounds = shown.bounds,
							pans = shown.pans,
							onSize = { shown.size = it },
						) { _, sight ->
							shown.sight = sight
							drawRect(Color.Red, SQUARE.topLeft, SQUARE.size)
						}
					}
				}
			}
			waitForIdle()
			test(shown)
		}

	/** [button] pressed at [from], moved [by] and let go, all in pixels. */
	private fun ComposeUiTest.drag(from: Offset, by: Offset, button: MouseButton) {
		onNodeWithTag("area").performMouseInput {
			moveTo(from)
			press(button)
			moveBy(by)
			release(button)
		}
		waitForIdle()
	}

	/** The wheel turned [notches] toward the user at [at], with [held] down. */
	private fun ComposeUiTest.wheel(notches: Float, at: Offset, held: Key? = null) {
		held?.let { onNodeWithTag("area").performKeyInput { keyDown(it) } }
		onNodeWithTag("area").performMouseInput {
			moveTo(at)
			scroll(notches)
		}
		held?.let { onNodeWithTag("area").performKeyInput { keyUp(it) } }
		waitForIdle()
	}

	/** Whether the pixel at [at] of the area is the square's red. */
	private fun ComposeUiTest.red(at: Offset): Boolean =
		onNodeWithTag("area").captureToImage().toPixelMap()[at.x.toInt(), at.y.toInt()] ==
			Color.Red

	@Test
	fun whatIsDrawnIsWhereTheViewportPutsIt() =
		area { shown ->
			assertEquals(Size(400f, 300f), shown.size)
			// The world's origin is at the middle of the area, and the square ten units either side of it.
			assertTrue(red(Offset(200f, 150f)))
			assertTrue(red(Offset(191f, 141f)))
			assertTrue(!red(Offset(189f, 150f)))
			assertEquals(Rect(-200f, -150f, 200f, 150f), shown.sight)

			shown.viewport = Viewport(Offset(100f, 0f), 2f)
			waitForIdle()

			// Twice as large, and a hundred units to the left of the middle.
			assertTrue(red(Offset(1f, 150f)))
			assertTrue(red(Offset(19f, 131f)))
			assertTrue(!red(Offset(21f, 150f)))
			assertEquals(Rect(0f, -75f, 200f, 75f), shown.sight)
		}

	@Test
	fun aDragWithTheMiddleButtonMovesWhatIsShownWithThePointer() =
		area { shown ->
			drag(Offset(200f, 150f), Offset(30f, -20f), MouseButton.Tertiary)

			assertEquals(Viewport(Offset(-30f, 20f)), shown.viewport)
			assertTrue(red(Offset(230f, 130f)))
		}

	@Test
	fun aDragOnADenserDisplayMovesAsManyDpAsThePointerDid() =
		area(pixels = 2f) { shown ->
			assertEquals(Size(200f, 150f), shown.size)

			drag(Offset(200f, 150f), Offset(-60f, -24f), MouseButton.Tertiary)

			assertEquals(Viewport(Offset(30f, 12f)), shown.viewport)
		}

	@Test
	fun thePrimaryButtonPansOnlyWhereItsOwnerSaysSo() =
		area { shown ->
			drag(Offset(200f, 150f), Offset(30f, 0f), MouseButton.Primary)
			assertEquals(emptyList<Viewport>(), shown.asked)

			shown.pans = PanChords.PRIMARY_OR_MIDDLE
			waitForIdle()
			drag(Offset(200f, 150f), Offset(30f, 0f), MouseButton.Primary)

			assertEquals(Viewport(Offset(-30f, 0f)), shown.viewport)
		}

	@Test
	fun theWheelPansDown_AndAcrossWithShift() =
		area { shown ->
			wheel(1f, Offset(200f, 150f))

			val down = shown.viewport.centre.y

			assertTrue(down > 0f)
			assertEquals(0f, shown.viewport.centre.x)

			wheel(1f, Offset(200f, 150f), held = Key.ShiftLeft)

			assertEquals(down, shown.viewport.centre.x, 0.001f)
			assertEquals(down, shown.viewport.centre.y, 0.001f)
		}

	@Test
	fun theWheelWithCtrlZoomsAboutThePointer() =
		area { shown ->
			val at = Offset(300f, 100f)
			val under = shown.viewport.worldAt(at, shown.size)

			wheel(-1f, at, held = Key.CtrlLeft)

			assertEquals(ZOOM_A_NOTCH, shown.viewport.zoom, 0.001f)
			assertEquals(under.x, shown.viewport.worldAt(at, shown.size).x, 0.01f)
			assertEquals(under.y, shown.viewport.worldAt(at, shown.size).y, 0.01f)
		}

	@Test
	fun whatIsShownCanNotBeDraggedWhollyOutOfSightWhereItsSizeIsSaid() =
		area { shown ->
			shown.bounds = SQUARE
			waitForIdle()

			drag(Offset(200f, 150f), Offset(190f, 0f), MouseButton.Tertiary)
			drag(Offset(200f, 150f), Offset(190f, 0f), MouseButton.Tertiary)

			// Some of the square is in the area still, by its right edge.
			assertNotEquals(Viewport(Offset(-380f, 0f)), shown.viewport)
			assertTrue(shown.sight.overlaps(SQUARE))
		}

	@Test
	fun withNoSizeSaidItGoesWhereverItIsDragged() =
		area { shown ->
			drag(Offset(200f, 150f), Offset(190f, 0f), MouseButton.Tertiary)
			drag(Offset(200f, 150f), Offset(190f, 0f), MouseButton.Tertiary)

			assertEquals(Viewport(Offset(-380f, 0f)), shown.viewport)
		}

	private companion object {
		/** A square of the world twenty units a side, about its origin. */
		val SQUARE = Rect(-10f, -10f, 10f, 10f)
	}
}
