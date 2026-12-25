package prime.window

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** How what was drawn ahead of a frame is compared with the frame (ahead.kt). */
class AheadTest {
	private fun pixels(vararg values: Int): ByteArray =
		ByteArray(values.size * 4) { (values[it / 4] shr (8 * (it % 4))).toByte() }

	@Test
	fun pixelsAreCountedOnceHoweverManyOfTheirBytesDiffer() {
		val was = pixels(0x11223344, 0x55667788, 0x01020304)

		assertEquals(0, differing(was, was.copyOf()))
		// One byte of the second other, and all four of the third.
		assertEquals(2, differing(was, pixels(0x11223344, 0x55FF7788, 0x7F7F7F7F)))
	}

	@Test
	fun picturesOfOtherSizesDifferInEveryPixelOfTheLarger() {
		assertEquals(3, differing(pixels(1, 2, 3), pixels(1, 2)))
		assertEquals(3, differing(pixels(1, 2), pixels(1, 2, 3)))
	}
}
