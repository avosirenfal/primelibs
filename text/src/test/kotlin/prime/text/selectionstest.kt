package prime.text

import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Several ranges selected at once, and what is done to all of them together. */
class SelectionsTest {
	private fun ranges(selections: Selections): List<Pair<Int, Int>> =
		selections.ranges.map { it.anchor.toInt() to it.head.toInt() }

	@Test
	fun rangesAreKeptInTheTextsOrder_AndThePrimaryIsTheOneItWas() {
		val made =
			Selections.of(
				listOf(Selection(9), Selection(2, 4), Selection(6)),
				primary = 0,
			)

		assertEquals(listOf(2 to 4, 6 to 6, 9 to 9), ranges(made))
		assertEquals(Selection(9), made.primary)
		assertEquals(3, made.size)
		// The last given, where nothing says which.
		assertEquals(Selection(6), Selections.of(listOf(Selection(9), Selection(6))).primary)
		assertTrue(Selections.of(Selection(3)).isSingle)
	}

	@Test
	fun rangesThatOverlapAreOne_AndSoIsACaretThatTouchesARange_ButTwoSelectionsThatOnlyMeetStayTwo() {
		// Two that share characters.
		assertEquals(
			listOf(1 to 8),
			ranges(Selections.of(listOf(Selection(1, 5), Selection(3, 8)))),
		)
		// Two carets at one place, and a caret at either end of a selection.
		assertEquals(listOf(4 to 4), ranges(Selections.of(listOf(Selection(4), Selection(4)))))
		assertEquals(
			listOf(2 to 6),
			ranges(Selections.of(listOf(Selection(2), Selection(2, 6)))),
		)
		assertEquals(
			listOf(2 to 6),
			ranges(Selections.of(listOf(Selection(2, 6), Selection(6)))),
		)
		// A word and the word straight after it.
		assertEquals(
			listOf(0 to 2, 2 to 4),
			ranges(Selections.of(listOf(Selection(0, 2), Selection(2, 4)))),
		)
		// One that holds others holds them all.
		assertEquals(
			listOf(0 to 9),
			ranges(Selections.of(listOf(Selection(2, 3), Selection(0, 9), Selection(5)))),
		)
	}

	@Test
	fun rangesMadeOneAreSelectedThePrimarysWay_AndThePrimaryIsWhatItBecamePartOf() {
		// The primary was selected backwards: so is what it became part of.
		val back = Selections.of(listOf(Selection(1, 5), Selection(8, 3)), primary = 1)

		assertEquals(listOf(8 to 1), ranges(back))
		assertEquals(Selection(8, 1), back.primary)

		// The primary selects nothing: the way of the one that does.
		assertEquals(
			listOf(6 to 2),
			ranges(Selections.of(listOf(Selection(6, 2), Selection(2)), primary = 1)),
		)

		// Neither is the primary: the way of the first.
		val other =
			Selections.of(
				listOf(Selection(5, 1), Selection(3, 8), Selection(20)),
				primary = 2,
			)

		assertEquals(listOf(8 to 1, 20 to 20), ranges(other))
		assertEquals(Selection(20), other.primary)
	}

	@Test
	fun aRangeIsAddedTakenAwayAndPutInThePrimarysPlace() {
		val two = Selections.of(Selection(1)).with(Selection(5, 7))

		assertEquals(listOf(1 to 1, 5 to 7), ranges(two))
		assertEquals(Selection(5, 7), two.primary)
		// Taking the primary away leaves the one before it the primary; taking another leaves it as it was.
		assertEquals(Selections.of(Selection(1)), two.without(1))
		assertEquals(Selections.of(Selection(5, 7)), two.without(0))
		// The only one there is cannot be taken away.
		two.alone.let { assertSame(it, it.without(0)) }
		assertEquals(Selections.of(Selection(5, 7)), two.alone)
		assertEquals(listOf(1 to 1, 5 to 9), ranges(two.primary(Selection(5, 9))))
		// Each made something else, and those that came together made one.
		assertEquals(listOf(0 to 0), ranges(two.each { Selection(0) }))
		assertEquals(listOf(1 to 1, 3 to 3), ranges(two.within(3)))
		assertSame(two, two.within(7))
	}

	@Test
	fun whatIsTypedAtEveryRangeIsAChangeToEach_AndTheCaretsAreAfterWhatWasPutIn() {
		val text = Rope.of("one two three")

		val chosen =
			Selections.of(
				listOf(Selection(0, 3), Selection(4), Selection(13)),
				primary = 1,
			)

		val changes = chosen.replacing("X-")

		assertEquals(
			listOf(Change(0, 3, "X-"), Change(4, 4, "X-"), Change(13, 13, "X-")),
			changes,
		)
		assertEquals("X- X-two threeX-", text.changed(changes).toString())

		val after = chosen.after(changes)

		assertEquals(listOf(2 to 2, 5 to 5, 16 to 16), ranges(after))
		assertEquals(Selection(5), after.primary)
		// Each its own.
		assertEquals(
			"a bbtwo threeccc",
			text.changed(chosen.replacing(listOf("a", "bb", "ccc"))).toString(),
		)
		assertThrows(IllegalArgumentException::class.java) { chosen.replacing(listOf("a")) }
	}

	@Test
	fun whatWasCopiedFromSeveralRangesIsPastedALineToEach_AndAnythingElseWholeToEveryOne() {
		val text = Rope.of("a b c")
		val chosen = Selections.of(listOf(Selection(0, 1), Selection(2, 3), Selection(4, 5)))
		val copied = text.selected(chosen)

		assertEquals("a\nb\nc", copied)

		// As many lines as ranges: one each, whether or not the last is ended.
		assertEquals("1 2 3", text.changed(chosen.pasting("1\n2\n3")).toString())
		assertEquals("1 2 3", text.changed(chosen.pasting("1\n2\n3\n")).toString())
		// Any other number: all of it, at each.
		assertEquals("1\n2 1\n2 1\n2", text.changed(chosen.pasting("1\n2")).toString())
		// One range takes all of it, however many lines.
		assertEquals(
			"1\n2\n3 b c",
			text.changed(Selections.of(Selection(0, 1)).pasting("1\n2\n3")).toString(),
		)
	}

	@Test
	fun changesMadeAtOnceAreEachAChangeToTheTextAsItWas_AndPlacesAreMovedByAllOfThem() {
		val random = Random(7)

		repeat(2_000) {
			val text = random.text(random.nextInt(60))
			// Stretches in order and apart, some of them nothing, some touching.
			val cuts = List(random.nextInt(8)) { random.place(text) }.sorted()
			val changes =
				cuts.chunked(2).filter { it.size == 2 }.map { (from, until) ->
					Change(from, until, random.text(random.nextInt(4)))
				}

			// The last first, one at a time, is the plainest way of making them all.
			val plain = changes.foldRight(text) { change, made -> made.changed(change) }

			assertEquals(plain, Rope.of(text).changed(changes).toString())
			for (offset in 0L..text.length)
				assertEquals(
					changes.foldRight(offset) { change, at -> change.moved(at) },
					changes.moved(offset),
					"$offset of ${text.length} through $changes",
				)

			val chosen =
				Selections.of(
					List(1 + random.nextInt(3)) { Selection(random.place(text)) },
				)

			assertEquals(
				Selections.of(
					chosen.ranges.map { Selection(changes.moved(it.anchor), changes.moved(it.head)) },
					chosen.main,
				),
				chosen.moved(changes),
			)
		}
		// Out of order, or sharing a character, they are not changes made at once.
		assertThrows(IllegalArgumentException::class.java) {
			Rope.of("abcdef").changed(listOf(Change(3, 4, ""), Change(0, 1, "")))
		}
		assertThrows(IllegalArgumentException::class.java) {
			Rope.of("abcdef").changed(listOf(Change(0, 3, ""), Change(2, 4, "")))
		}
	}

	@Test
	fun rangesAreCarriedOverAChange_AndThoseItBringsTogetherAreOne() {
		val chosen =
			Selections.of(
				listOf(Selection(2), Selection(6, 8), Selection(12)),
				primary = 1,
			)

		assertEquals(
			listOf(2 to 2, 9 to 11, 15 to 15),
			ranges(chosen.moved(Change(4, 4, "abc"))),
		)
		// What was between two of them taken out.
		assertEquals(listOf(2 to 4, 8 to 8), ranges(chosen.moved(Change(2, 6, ""))))
		assertEquals(Selection(2, 4), chosen.moved(Change(2, 6, "")).primary)
	}

	@Test
	fun whatIsSoughtIsFoundWhereItNextIs_HoweverLongTheText() {
		val text = Rope.of("one two one")

		assertEquals(0, text.find("one"))
		assertEquals(8, text.find("one", 1))
		assertEquals(-1, text.find("one", 9))
		assertEquals(-1, text.find("four"))
		assertEquals(11, text.find("", 40))

		// Across the stretches a long text is looked through by.
		val long = Rope.of("ab".repeat(100_000) + "needle" + "ab".repeat(100_000) + "needle")

		assertEquals(200_000, long.find("needle"))
		assertEquals(400_006, long.find("needle", 200_001))
		for (at in listOf(65_530, 65_535, 65_536, 131_070)) {
			val placed = Rope.of("x".repeat(at) + "needle" + "x".repeat(10))

			assertEquals(at.toLong(), placed.find("needle"))
		}
	}
}
