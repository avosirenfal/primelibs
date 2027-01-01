package prime.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The bar beside what scrolls, pressed and dragged as a hand would, and looked at as it is drawn: a bar of 300 by 12
 * pixels, its track two pixels in from either end.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollbarTest {
	/** Something [contentSize] long seen through [viewportSize], scrolled to wherever it is asked to be. */
	private class Plain(
		override val contentSize: Double,
		override val viewportSize: Double = 300.0,
	) : ScrollbarAdapter {
		private var at by mutableDoubleStateOf(0.0)

		/** Each place it was asked to scroll to. */
		val asked = ArrayList<Double>()

		override val scrollOffset: Double get() = at

		override suspend fun scrollTo(scrollOffset: Double) {
			asked += scrollOffset
			at = scrollOffset.coerceIn(0.0, contentSize - viewportSize)
		}
	}

	/**
	 * Something whose length is guessed at, and guessed otherwise each time it is scrolled, as a list's is of which
	 * only what is in sight has been laid out; and which is never quite where it was asked to be.
	 */
	private class Guessed : ScrollbarAdapter {
		private var at by mutableDoubleStateOf(0.0)
		private var guess by mutableDoubleStateOf(3_000.0)

		override val contentSize: Double get() = guess
		override val viewportSize: Double get() = 300.0
		override val scrollOffset: Double get() = at

		override suspend fun scrollTo(scrollOffset: Double) {
			guess =
				if (guess < 4_000.0)
					guess * 1.1
				else
					2_000.0
			at = (scrollOffset * 0.9 + 40).coerceIn(0.0, guess - 300.0)
		}
	}

	private val track = 296f
	private val middle = 6f

	private fun barred(adapter: () -> ScrollbarAdapter, test: ComposeUiTest.() -> Unit) =
		runComposeUiTest {
			setContent {
				PrimeTheme {
					CompositionLocalProvider(LocalMotion provides false) {
						Box(Modifier.size(200.dp, 300.dp).testTag("room")) {
							ScrollbarBeside(adapter(), Modifier.fillMaxSize(), "bar")
						}
					}
				}
			}
			waitForIdle()
			test()
		}

	/** Where the thumb is drawn, from its first row of pixels to its last: none, where none is. */
	private fun ComposeUiTest.thumb(): IntRange? {
		waitForIdle()

		val drawn = onNodeWithTag("bar").captureToImage().toPixelMap()
		val rows =
			(0 until drawn.height).filter {
				drawn[middle.toInt(), it].away(drawn[0, it]) >
					0.2f
			}

		return if (rows.isEmpty())
			null
		else
			rows.first()..rows.last()
	}

	/** What the middle of the thumb is drawn in. */
	private fun ComposeUiTest.shade(thumb: IntRange): Color {
		waitForIdle()

		return onNodeWithTag("bar")
			.captureToImage()
			.toPixelMap()[middle.toInt(), (thumb.first + thumb.last) / 2]
	}

	private fun Color.away(other: Color): Float =
		abs(red - other.red) + abs(green - other.green) + abs(blue - other.blue)

	private fun ComposeUiTest.at(y: Float, x: Float = middle) =
		onNodeWithTag("bar").performMouseInput { moveTo(Offset(x, y)) }

	private fun ComposeUiTest.press() = onNodeWithTag("bar").performMouseInput { press() }

	private fun ComposeUiTest.release() =
		onNodeWithTag("bar").performMouseInput { release() }

	@Test
	fun theThumbStaysUnderThePointerThatHoldsIt_HoweverWrongWhatItScrollsIsAboutItself() {
		val guessed = Guessed()

		barred({ guessed }) {
			val taken = requireNotNull(thumb())
			val grip = (20f - taken.first) / (taken.last - taken.first)

			at(20f)
			press()
			for (y in (20..200 step 3) + (200 downTo 60 step 7) + (60..250 step 11)) {
				at(y.toFloat())

				val now = requireNotNull(thumb())

				// The same place on the thumb, whatever length the thumb is now drawn.
				assertEquals(
					y.toFloat(),
					now.first + grip * (now.last - now.first),
					1.5f,
					"$now at $y",
				)
			}
			release()
		}
	}

	@Test
	fun aPointerThatGoesPastAnEndFindsTheThumbWhereItLeftItWhenItComesBack() {
		val plain = Plain(3_000.0)

		barred({ plain }) {
			val taken = requireNotNull(thumb())

			at(taken.first + 10f)
			press()
			at(150f)

			val before = requireNotNull(thumb())

			assertEquals(140f, before.first.toFloat(), 1.5f)
			// Far past the foot, where what is scrolled is at its end exactly; and far past the top, at its start.
			at(900f)
			assertEquals(2_700.0, plain.scrollOffset)
			assertEquals(297, requireNotNull(thumb()).last)
			at(-500f)
			assertEquals(0.0, plain.scrollOffset)
			assertEquals(taken, thumb())
			// Nothing of the way past is owed on the way back; nor does it matter how far beside the bar it is.
			at(150f, x = -80f)
			assertEquals(before, thumb())
			release()
			assertEquals(before, thumb())
		}
	}

	@Test
	fun theThumbIsLitWhereAPressTakesHoldOfIt_AndNowhereElse() {
		val plain = Plain(3_000.0)

		barred({ plain }) {
			// Somewhere down its track, and as far as it goes either way, where the room past it is the thumb's too.
			for (offset in listOf(0.0, 1_200.0, 2_700.0)) {
				var thumb = 0..0

				fun rested() {
					at(150f, x = -80f)
					runOnIdle { plain.asked.clear() }
					runBlocking { plain.scrollTo(offset) }
					thumb = requireNotNull(thumb())
					plain.asked.clear()
				}

				rested()

				val resting = shade(thumb)
				val held = ArrayList<Int>()

				for (y in (0..<300).filter {
					abs(
						it - thumb.first,
					) < 5 || abs(it - thumb.last) < 5
				}) {
					for (x in listOf(0.5f, middle, 11.5f)) {
						at(y + 0.5f, x)

						val lit = shade(thumb) != resting

						press()
						waitForIdle()

						// The track pages at once where it is pressed; a thumb taken hold of scrolls nothing until moved.
						val paged = plain.asked.isNotEmpty()

						release()
						waitForIdle()
						assertEquals(!paged, lit, "at $x, $y, of $thumb")
						if (!paged)
							held += y
						rested()
					}
				}
				assertTrue(held.isNotEmpty())
				if (offset == 0.0)
					assertTrue(0 in held, "a thumb at the top is held from the bar's first pixel")
				if (offset == 2_700.0)
					assertTrue(299 in held, "and one at the foot from its last")
			}
		}
	}

	@Test
	fun aPressBesideTheThumbGoesAPageAtATimeTowardsThePointer_UntilTheThumbIsThere() {
		val plain = Plain(3_000.0)

		barred({ plain }) {
			mainClock.autoAdvance = false
			at(200f)
			press()
			mainClock.advanceTimeBy(50)
			assertEquals(listOf(300.0), plain.asked)
			mainClock.advanceTimeBy(3_000)
			release()
			mainClock.advanceTimeBy(1_000)
			mainClock.autoAdvance = true

			val thumb = requireNotNull(thumb())

			assertTrue(200 in thumb, "the thumb is at $thumb")
			// A page each, and none once the thumb was there.
			assertEquals(List(plain.asked.size) { (it + 1) * 300.0 }, plain.asked)
			assertEquals(plain.scrollOffset, plain.asked.last())
		}
	}

	@Test
	fun aBarGivenSomethingElseToScrollLetsGoOfWhatItHeld() {
		val first = Plain(3_000.0)
		val second = Plain(900.0)
		var shown by mutableStateOf<ScrollbarAdapter>(first)

		barred({ shown }) {
			at(20f)
			press()
			at(100f)

			val left = first.scrollOffset

			assertTrue(left > 0.0)
			shown = second
			waitForIdle()
			// Still pressed, and moved on: neither is scrolled by it, and the second's thumb is where the second says.
			at(180f)
			waitForIdle()
			assertEquals(left, first.scrollOffset)
			assertEquals(emptyList<Double>(), second.asked)
			assertEquals(2, requireNotNull(thumb()).first)
			release()

			// And it is dragged by its own length, from where it is taken hold of.
			at(50f)
			press()
			at(100f)
			assertEquals(52f, requireNotNull(thumb()).first.toFloat(), 1f)
			assertEquals(50.0 / (track - track / 3) * 600, second.scrollOffset, 1.0)
			assertEquals(left, first.scrollOffset)
			release()
		}
	}

	@Test
	fun thereIsNoThumbWhereThereIsNothingToScroll_AndAPressThereIsNotTheBars() {
		val plain = Plain(300.0)

		barred({ plain }) {
			assertNull(thumb())
			at(100f)
			press()
			release()
			waitForIdle()
			assertEquals(emptyList<Double>(), plain.asked)
		}
	}
}
