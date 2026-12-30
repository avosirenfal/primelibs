package prime.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BoundariesTest {
	private val family = "👨‍👩‍👧"
	private val flag = "🇯🇵"
	private val accented = "é"

	@Test
	fun aCharacterIsWhatAReaderTakesForOne() {
		val text = "a$family$flag${accented}z"

		val edges =
			listOf(
				0,
				1,
				1 + family.length,
				1 + family.length + flag.length,
				text.length - 1,
				text.length,
			)

		assertEquals(edges.drop(1), edges.dropLast(1).map(text::characterAfter))
		assertEquals(edges.dropLast(1), edges.drop(1).map(text::characterBefore))
		// From inside one, to its edges.
		assertEquals(1 + family.length, text.characterAfter(3))
		assertEquals(1, text.characterBefore(3))
		assertEquals(1, text.characterAt(4))
		assertEquals(1, text.characterAt(1))
		assertEquals(text.length, text.characterAfter(text.length))
		assertEquals(0, text.characterBefore(0))
	}

	@Test
	fun aCharactersEdgeCostsTheSameInALongLine() {
		val text = Rope.of("ab$family".repeat(200_000))
		val at = (2 + family.length) * 100_000L

		assertEquals(at + 1, text.characterAfter(at))
		assertEquals(at + 2 + family.length, text.characterAfter(at + 2))
		assertEquals(at - family.length, text.characterBefore(at))
	}

	@Test
	fun aWordIsLettersOrMarksOrSpaces() {
		val text = "let x_1 = foo.bar(naïve);\n  next"

		assertEquals(3, text.wordAfter(0))
		assertEquals(7, text.wordAfter(3))
		assertEquals(9, text.wordAfter(7))
		assertEquals(13, text.wordAfter(9))
		assertEquals(14, text.wordAfter(13))
		assertEquals(4, text.wordBefore(7))
		assertEquals(0, text.wordBefore(3))
		assertEquals(text.indexOf('\n') + 1, text.wordAfter(text.indexOf('\n')))
		assertEquals(text.indexOf('\n'), text.wordBefore(text.indexOf('\n') + 1))
		assertEquals(4 to 7, text.wordAt(5))
		assertEquals(18 to 23, text.wordAt(20))
		assertEquals(23 to 25, text.wordAt(23))
		assertEquals(0 to 0, "".wordAt(0))
	}
}
