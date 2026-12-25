package prime.decoration

import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.text.Rope

class LineMarksTest {
	private fun marks(before: String, after: String) =
		lineMarks(Rope.of(before), Rope.of(after))

	@Test
	fun theSameTextHasNoMarks() {
		assertEquals(emptyList<LineMark>(), marks("a\nb\nc", "a\nb\nc"))
	}

	@Test
	fun aLineTypedInIsChanged() {
		assertEquals(listOf(LineMark(1, 2, Edit.Modified)), marks("a\nb\nc", "a\nbee\nc"))
	}

	@Test
	fun linesPutInAreNew() {
		assertEquals(listOf(LineMark(1, 3, Edit.Added)), marks("a\nd", "a\nb\nc\nd"))
		assertEquals(listOf(LineMark(0, 1, Edit.Added)), marks("a\nd", "new\na\nd"))
		assertEquals(listOf(LineMark(2, 3, Edit.Added)), marks("a\nd", "a\nd\nend"))
	}

	@Test
	fun linesTakenOutAreMarkedWhereTheyWere() {
		assertEquals(listOf(LineMark(1, 1, Edit.Removed)), marks("a\nb\nc\nd", "a\nd"))
		assertEquals(listOf(LineMark(0, 0, Edit.Removed)), marks("a\nb", "b"))
		assertEquals(listOf(LineMark(1, 1, Edit.Removed)), marks("a\nb", "a"))
	}

	@Test
	fun aLineChangedAndMorePutInIsBoth() {
		assertEquals(
			listOf(LineMark(1, 2, Edit.Modified), LineMark(2, 3, Edit.Added)),
			marks("a\nb\nz", "a\nbee\nc\nz"),
		)
	}

	@Test
	fun changesFarApartAreMarkedApart() {
		val before = (0 until 100).joinToString("\n") { "line $it" }
		val after =
			before
				.replace("line 10\n", "line ten\n")
				.replace("line 50\n", "")
				.replace("line 90\n", "line 90\nline 90 and a half\n")

		assertEquals(
			listOf(
				LineMark(10, 11, Edit.Modified),
				LineMark(50, 50, Edit.Removed),
				LineMark(90, 91, Edit.Added),
			),
			marks(before, after),
		)
	}

	@Test
	fun undoingAChangeByHandTakesItsMarkAway() {
		val before = Rope.of("a\nb\nc")
		val typed = before.replaced(2, 2, "x")

		assertEquals(listOf(LineMark(1, 2, Edit.Modified)), lineMarks(before, typed))
		assertEquals(emptyList<LineMark>(), lineMarks(before, typed.replaced(2, 3, "")))
	}

	@Test
	fun theMarksAccountForEveryLine() {
		val random = Random(7)

		repeat(300) {
			val before = List(random.nextInt(0, 12)) { "l${random.nextInt(6)}" }
			val after = List(random.nextInt(0, 12)) { "l${random.nextInt(6)}" }
			val marks = marks(before.joinToString("\n"), after.joinToString("\n"))

			// In order, apart, and within the text as it is.
			marks.zipWithNext { one, next -> assertTrue(one.until <= next.line, "$marks") }
			marks.forEach {
				assertTrue(
					it.line >= 0 && it.until <= maxOf(after.size, 1),
					"$marks",
				)
			}

			// A line that is marked as neither new nor changed is a line of the text as it was.
			val marked =
				marks
					.filter { it.edit != Edit.Removed }
					.flatMap { it.line until it.until }
					.toSet()
			val kept = after.indices.filter { it !in marked }.map(after::get)
			var along = 0

			kept.forEach { line ->
				along = before.subList(along, before.size).indexOf(line) + along + 1
				assertTrue(along > 0, "$before -> $after: $marks")
			}
		}
	}

	@Test
	fun aKeystrokeInAMillionLinesIsCompared() {
		val before = Rope.of((0 until 1_000_000).joinToString("\n") { "line $it" })
		val at = before.lineStart(700_000)
		val after = before.replaced(at, at, "typed ")
		val started = System.nanoTime()
		val marks = (0 until 100).map { lineMarks(before, after) }.last()
		val each = (System.nanoTime() - started) / 100

		assertEquals(listOf(LineMark(700_000, 700_001, Edit.Modified)), marks)
		assertTrue(each < 2_000_000, "took $each ns")
	}

	@Test
	fun whatIsTooMuchToCompareIsAllChanged() {
		val before = Rope.of("a\n" + "x".repeat(5_000_000) + "\nz")
		val after = before.replaced(4, 5, "y")

		assertEquals(listOf(LineMark(1, 2, Edit.Modified)), lineMarks(before, after))
	}
}
