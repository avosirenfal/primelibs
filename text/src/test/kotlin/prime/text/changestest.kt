package prime.text

import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A text of [length] or so made of what texts are hard for: few letters, line ends, and characters of two code units. */
internal fun Random.text(length: Int): String {
	val made = StringBuilder()

	while (made.length < length)
		when (nextInt(12)) {
			0 -> made.append('\n')
			1 -> made.append(if (nextBoolean()) "😀" else "𝒳")
			2 -> made.append('é')
			else -> made.append("ab "[nextInt(3)])
		}

	return made.toString()
}

/** A place in [text] that is not between the halves of a character of two code units. */
internal fun Random.place(text: String): Int {
	val at = nextInt(text.length + 1)

	return if (at > 0 && at < text.length && text[at - 1].isHighSurrogate())
		at - 1
	else
		at
}

/** Whether [text] has half a character of two code units at either end. */
private fun halved(text: String): Boolean =
	text.isNotEmpty() && (text.first().isLowSurrogate() || text.last().isHighSurrogate())

/** The functions of strings the editor's callers are given, each against the plainest way of doing the same. */
class ChangesTest {
	@Test
	fun aChangeMadeToATextIsTheTextWithThatStretchReplaced() {
		val random = Random(1)

		repeat(2_000) {
			val text = random.text(random.nextInt(40))
			val from = random.nextInt(text.length + 1)
			val until = random.nextInt(from, text.length + 1)
			val put = random.text(random.nextInt(6))
			val change = Change(from, until, put)
			val after = text.changed(change)

			assertEquals(text.substring(0, from) + put + text.substring(until), after)
			assertEquals((after.length - text.length).toLong(), change.grown)
			assertTrue(after.isChanged(text, change))
			if (after != text)
				assertFalse(text.isChanged(text, change), "$text is not itself changed by $change")
		}
		assertSame("abc", "abc".changed(Change(1, 1, "")))
	}

	@Test
	fun theDifferenceOfTwoTextsMakesTheFirstTheSecond_AndIsTheLeastThatDoes() {
		val random = Random(2)

		repeat(5_000) {
			val before = random.text(random.nextInt(30))

			// A text near the first, as an edit leaves it, or another altogether.
			val after =
				if (random.nextInt(4) == 0) {
					random.text(random.nextInt(30))
				} else {
					val from = random.place(before)
					val until = random.place(before).coerceAtLeast(from)

					before.changed(Change(from, until, random.text(random.nextInt(4))))
				}

			val change = diff(before, after)

			if (before == after) {
				assertNull(change)

				return@repeat
			}
			requireNotNull(change)
			assertEquals(after, before.changed(change), "$before to $after by $change")

			val taken = before.substring(change.from.toInt(), change.until.toInt())

			// Neither what is taken out nor what is put in is cut through a character of two code units.
			assertFalse(halved(taken) || halved(change.text), "$before to $after by $change")
			// It is the least: what it takes out and what it puts in share no beginning and no end, but for the
			// half of a character it would not cut through.
			if (taken.isNotEmpty() && change.text.isNotEmpty()) {
				assertTrue(
					taken.first() != change.text.first() || taken.first().isHighSurrogate(),
					"$before to $after by $change",
				)
				assertTrue(
					taken.last() != change.text.last() || taken.last().isLowSurrogate(),
					"$before to $after by $change",
				)
			}
		}
		assertNull(diff("same", "same"))
		assertEquals(Change(1, 3, "😀"), diff("a𝒳b", "a😀b"))
		assertEquals(Change(2, 2, "b"), diff("ab", "abb"))
	}

	@Test
	fun aPlaceIsMovedByAChangeAsACaretThereWouldBe() {
		val change = Change(4, 8, "xy")

		assertEquals(2, change.moved(2))
		assertEquals(4, change.moved(4))
		assertEquals(6, change.moved(5))
		assertEquals(6, change.moved(8))
		assertEquals(10, change.moved(12))
		// Typed at the caret: the caret comes after it.
		assertEquals(4, Change(3, 3, "a").moved(3))
		assertEquals(2, Change(2, 3, "").moved(3))
	}

	@Test
	fun aPlaceAsLinesCountItAndAsCodeUnitsDoAreEachTheOther() {
		val random = Random(3)

		repeat(1_000) {
			val text = random.text(random.nextInt(60))
			val lines = text.split('\n')

			for (offset in 0..text.length) {
				val place = placeOf(text, offset)
				val before = text.substring(0, offset)

				assertEquals(before.count { it == '\n' }, place.line)
				assertEquals(offset - (before.lastIndexOf('\n') + 1), place.column)
				assertEquals(offset, offsetOf(text, place))
				assertTrue(place.column <= lines[place.line].length)
			}
			// What is outside the text is its nearest end, and past a line's end, that end.
			assertEquals(placeOf(text, text.length), placeOf(text, text.length + 5))
			assertEquals(Place(0, 0), placeOf(text, -3))
			assertEquals(text.length, offsetOf(text, Place(lines.size + 2, 0)))
			assertEquals(lines[0].length, offsetOf(text, Place(0, lines[0].length + 9)))
		}
	}

	@Test
	fun aTextIsKeptWithLineFeedsAloneAndNoHalfCharacters() {
		assertEquals("a\nb\nc\n", normalized("a\r\nb\rc\n"))
		assertEquals("a😀b", normalized("a😀b"))
		assertEquals("ab", normalized("a\uD83Db"))
		assertEquals("ab", normalized("a\uDE00b"))
		assertEquals("", normalized("\uD83D"))

		val clean = "nothing to do\nhere 😀"

		assertSame(clean, normalized(clean))

		val random = Random(4)

		repeat(500) {
			val made = normalized(random.text(30).replace("a", "\r").replace("é", "\uD83D"))

			assertFalse('\r' in made)
			made.forEachIndexed { index, char ->
				if (char.isHighSurrogate())
					assertTrue(index + 1 < made.length && made[index + 1].isLowSurrogate())
				if (char.isLowSurrogate())
					assertTrue(index > 0 && made[index - 1].isHighSurrogate())
			}
		}
	}

	@Test
	fun aSelectionSaysWhereItBeginsAndEndsWhicheverWayItWasMade() {
		val back = Selection(7, 3)

		assertEquals(3, back.from)
		assertEquals(7, back.until)
		assertFalse(back.isEmpty)
		assertTrue(Selection(4).isEmpty)
		assertEquals(Selection(5, 3), back.within(5))
		assertSame(back, back.within(9))
	}
}
