package prime.text

import kotlin.random.Random
import kotlin.system.measureNanoTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RopeTest {
	/** Everything a rope says of itself, against what the string it should be says. */
	private fun agrees(rope: Rope, text: String) {
		assertEquals(text.length.toLong(), rope.length)
		assertEquals(text, rope.toString())
		assertEquals(text.count { it == '\n' } + 1, rope.lines)
	}

	@Test
	fun aRopeChangedAtRandomIsTheStringChangedTheSameWay() {
		val random = Random(7)

		repeat(20) {
			var text = random.text(random.nextInt(0, 6_000))
			var rope = Rope.of(text)

			repeat(300) {
				val from = random.nextInt(0, text.length + 1)

				val until =
					minOf(
						text.length,
						from +
							random.nextInt(0, 40).let {
								if (it > 30)
									it * 60
								else
									it
							},
					)

				val put =
					random.text(
						random.nextInt(0, 30).let {
							if (it > 27)
								it * 150
							else
								it
						},
					)

				text = text.replaceRange(from, until, put)
				rope = rope.replaced(from, until, put)
			}
			agrees(rope, text)

			val starts = listOf(0) + text.indices.filter { text[it] == '\n' }.map { it + 1 }

			for (line in starts.indices) {
				assertEquals(starts[line].toLong(), rope.lineStart(line))
				assertEquals(line, rope.lineOf(starts[line]))
				assertEquals(text.substring(starts[line]).substringBefore('\n'), rope.line(line))
			}
			repeat(50) {
				val from = random.nextInt(0, text.length + 1)
				val until = random.nextInt(from, text.length + 1)

				assertEquals(text.substring(from, until), rope.slice(from, until))
				assertEquals(placeOf(text, from), rope.placeOf(from))
				assertEquals(from.toLong(), rope.offsetOf(rope.placeOf(from)))
				if (from < text.length)
					assertEquals(text[from], rope[from])
			}
			assertEquals(Rope.of(text), rope)
			assertEquals(Rope.of(text).hashCode(), rope.hashCode())
		}
	}

	@Test
	fun theEndsOfATextAreLinesToo() {
		agrees(Rope.EMPTY, "")
		assertEquals(0, Rope.EMPTY.lineStart(0))
		assertEquals(0, Rope.EMPTY.lineEnd(0))

		val rope = Rope.of("a\n\nb\n")

		assertEquals(4, rope.lines)
		assertEquals(listOf("a", "", "b", ""), (0 until rope.lines).map(rope::line))
		assertEquals(5, rope.lineStart(3))
		assertEquals(5, rope.lineStart(99))
		assertEquals(3, rope.lineOf(5))
		assertEquals(3, rope.lineOf(99))
		assertSame(rope, rope.replaced(2, 2, ""))
		assertSame(Rope.EMPTY, Rope.of(""))
	}

	@Test
	fun whatDiffersBetweenTwoRopesIsTheChangeFromOneToTheOther() {
		val random = Random(11)

		repeat(200) {
			val before = Rope.of(random.text(random.nextInt(0, 5_000)))
			val from = random.nextLong(0, before.length + 1)
			val until = random.nextLong(from, minOf(before.length, from + 50) + 1)
			val after = before.replaced(from, until, random.text(random.nextInt(0, 40)))
			val change = before.differing(after)

			if (change == null) {
				assertEquals(before, after)
			} else {
				assertEquals(after, before.changed(change))
				assertNotEquals(before, after)
			}
		}
		assertNull(Rope.of("same").differing(Rope.of("same")))
		// Never half a character of two code units at an edge: two that share a half differ as wholes.
		assertEquals(
			Change(1, 3, "\uD83D\uDE01"),
			Rope.of("a\uD83D\uDE00b").differing(Rope.of("a\uD83D\uDE01b")),
		)
		assertEquals(
			Change(1, 3, "\uD83C\uDE00"),
			Rope.of("a\uD83D\uDE00b").differing(Rope.of("a\uD83C\uDE00b")),
		)
	}

	@Test
	fun aLongTextIsChangedAndReadInNoTimeToSpeakOf() {
		// One line of thirty megabytes, and a text of a million lines: typed into, a keystroke takes the same.
		val line = Rope.of("abcdefghij".repeat(3_000_000))
		val lines = Rope.of("some words on a line\n".repeat(1_000_000))

		for (rope in listOf(line, lines)) {
			var typed = rope
			val middle = rope.length / 2
			val taken =
				measureNanoTime {
					repeat(2_000) { typed = typed.replaced(middle + it, middle + it, "x") }
				}

			assertEquals(rope.length + 2_000, typed.length)
			assertEquals("x".repeat(2_000), typed.slice(middle, middle + 2_000))
			assertTrue(taken / 2_000 < 200_000, "${taken / 2_000} ns a keystroke")
			assertEquals(Change(middle, middle, "x".repeat(2_000)), rope.differing(typed))

			// And what a keystroke changed is found without reading what it did not.
			val next = typed.replaced(middle, middle + 1, "y")

			fun compared() =
				measureNanoTime {
					repeat(5_000) {
						assertEquals(Change(middle, middle + 1, "y"), typed.differing(next))
						assertTrue(typed != next)
					}
				} / 5_000

			// Once to have it compiled, and once to see what it takes.
			compared()
			compared().let { assertTrue(it < 100_000, "$it ns a comparison") }
		}
		assertEquals(1_000_001, lines.lines)
		assertEquals(21 * 777_777, lines.lineStart(777_777))
		assertEquals(777_777, lines.lineOf(21 * 777_777 + 5))
		assertEquals("some words on a line", lines.line(999_999))

		val found =
			measureNanoTime {
				repeat(100_000) { lines.lineStart(it * 9) }
			}

		assertTrue(found / 100_000 < 20_000, "${found / 100_000} ns a line")
	}
}
