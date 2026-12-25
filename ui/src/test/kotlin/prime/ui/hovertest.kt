package prime.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Where a card opens over what the pointer rests on: beside the pointer, never over it, and within the window. */
class HoverTest {
	private val window = IntSize(1400, 900)

	private fun at(pointer: IntOffset, card: IntSize): IntRect =
		IntRect(cardPosition(pointer, card, window, below = 18, above = 6, edge = 4), card)

	@Test
	fun `a card opens under the pointer, its left edge at the pointer's`() {
		assertEquals(
			IntRect(IntOffset(300, 418), IntSize(400, 200)),
			at(IntOffset(300, 400), IntSize(400, 200)),
		)
	}

	@Test
	fun `with no room under the pointer it opens over it, clear of it`() {
		val card = at(IntOffset(300, 838), IntSize(750, 300))

		assertEquals(838 - 6, card.bottom)
		assertEquals(300, card.left)
	}

	@Test
	fun `with no room on the right it is moved back along the edge, not flipped across the window`() {
		val card = at(IntOffset(1300, 400), IntSize(800, 200))

		assertEquals(1400 - 4, card.right)
		// Still by the pointer: its far side reaches past it.
		assertTrue(card.left < 1300 && card.right > 1300)
	}

	@Test
	fun `a card too tall for either side opens beside the pointer`() {
		val card = at(IntOffset(300, 450), IntSize(400, 880))

		assertEquals(318, card.left)
		assertTrue(card.top >= 4 && card.bottom <= 900 - 4)
	}

	@Test
	fun `wherever the pointer is, a card that has room by it is within the window and not over the pointer`() {
		// A card larger than half the window each way may have nowhere by a pointer in its middle.
		for (x in 0..1400 step 70)
			for (y in 0..900 step 45)
				for (size in listOf(IntSize(200, 80), IntSize(750, 300), IntSize(460, 440))) {
					val pointer = IntOffset(x, y)
					val card = at(pointer, size)

					assertTrue(card.left >= 4 && card.top >= 4, "$pointer $size: $card")
					assertTrue(card.right <= 1396 && card.bottom <= 896, "$pointer $size: $card")
					assertFalse(card.contains(pointer), "$pointer $size: $card")
				}
	}
}
