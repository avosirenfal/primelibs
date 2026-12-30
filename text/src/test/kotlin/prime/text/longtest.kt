package prime.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * A megabyte of lines, each [WIDE] long with its line feed and begun with its own number, joined to itself until it
 * is past 2^32 code units: a rope shares what it is made of, so this is a few megabytes of memory, and every place
 * in it is known from its number.
 */
internal object Long8 {
	const val WIDE = 32
	private const val LINES = 1 shl 15

	val text: Rope =
		Rope.of((0 until LINES).joinToString("") { line(it) + "\n" }).let { base ->
			generateSequence(base) { it + it }.first { it.length >= 1L shl 32 } +
				generateSequence(base) { it + it }.first { it.length >= 1L shl 24 }
		}

	/** The line every [LINES]th line is, without its line feed. */
	fun line(number: Int): String = "%06d abcdefghijklmnopqrstuvwx".format(number % LINES)

	/** What is at [from] to [until] of the text, worked out and not read. */
	fun slice(from: Long, until: Long): String =
		(from until until).joinToString("") { at ->
			(line((at / WIDE % LINES).toInt()) + "\n")[(at % WIDE).toInt()].toString()
		}
}

/** A text longer than an `Int` counts: every place in it is where it should be, past 2^31 and past 2^32. */
class LongTest {
	private val text = Long8.text

	/** Places either side of where an `Int` ends, where an unsigned one does, and at the text's own ends. */
	private val places =
		listOf(0L, 1L shl 31, 1L shl 32, text.length - 40)
			.flatMap { at -> listOf(at - 33, at - 1, at, at + 1, at + 31, at + 32, at + 1000) }
			.filter { it in 0..text.length } + text.length

	@Test
	fun itIsAsLongAsItIs_AndHasTheLinesItHas() {
		assertEquals((1L shl 32) + (1L shl 24), text.length)
		assertEquals((1 shl 27) + (1 shl 19) + 1, text.lines)
		assertNull(text.whole())
		assertThrows(Overlong::class.java) { text.toString() }
	}

	@Test
	fun aPlaceIsInItsLine_AndALineIsWhereItBegins() {
		for (at in places) {
			val line = (at / Long8.WIDE).toInt()

			assertEquals(line, text.lineOf(at), "$at")
			assertEquals(line.toLong() * Long8.WIDE, text.lineStart(line), "$at")
			assertEquals(Place(line, (at % Long8.WIDE).toInt()), text.placeOf(at), "$at")
			assertEquals(at, text.offsetOf(text.placeOf(at)), "$at")
			if (at < text.length) {
				assertEquals(Long8.line(line), text.line(line), "$at")
				assertEquals(Long8.WIDE - 1, text.lineLength(line))
				assertEquals(Long8.slice(at, at + 1)[0], text[at], "$at")
			}
		}
		assertEquals(text.length, text.lineStart(text.lines - 1))
		assertEquals(text.length, text.lineEnd(text.lines - 1))
		assertEquals(text.length, text.offsetOf(Place(text.lines + 5, 0)))
	}

	@Test
	fun whatIsBetweenTwoPlacesIsRead_AsAStringAndWhereItIs() {
		for (at in places.filter { it >= 50 && it + 50 <= text.length }) {
			val expected = Long8.slice(at - 50, at + 50)

			assertEquals(expected, text.slice(at - 50, at + 50), "$at")

			val window = text.chars(at - 50, at + 50)

			assertEquals(100, window.length)
			assertEquals(expected, window.toString(), "$at")
			assertEquals(expected, String(CharArray(100) { window[it] }), "$at")
			assertEquals(expected.substring(10, 60), window.subSequence(10, 60).toString())
			assertEquals(
				Regex("""\d{6} a""").findAll(expected).map { it.range }.toList(),
				Regex("""\d{6} a""").findAll(window).map { it.range }.toList(),
			)
		}
	}

	@Test
	fun itIsChangedWhereverItIs_AndWhatChangedIsFound() {
		for (at in places) {
			val changed = text.replaced(at, at, "hello\nthere")

			assertEquals(text.length + 11, changed.length)
			assertEquals(text.lines + 1, changed.lines)
			assertEquals("hello\nthere", changed.slice(at, at + 11))
			assertEquals(Change(at, at, "hello\nthere"), text.differing(changed))
			assertEquals(text.lineOf(at) + 1, changed.lineOf(at + 6))
			assertEquals(at + 6, changed.lineStart(text.lineOf(at) + 1))
			if (at >= 40)
				assertEquals(Long8.slice(at - 40, at), changed.slice(at - 40, at))
			if (at + 40 <= text.length)
				assertEquals(Long8.slice(at, at + 40), changed.slice(at + 11, at + 51))

			// And back again is the text it was, which is found without reading it.
			val back = changed.changed(Change(at, at + 11, ""))

			assertEquals(text, back)
			assertNull(text.differing(back))
			assertEquals(Change(at, at + 11, ""), changed.differing(back))
		}

		// A stretch longer than an `Int` counts taken out at once.
		val from = 1000L
		val until = (1L shl 32) + 5000
		val cut = text.replaced(from, until, "")

		assertEquals(text.length - (until - from), cut.length)
		assertEquals(
			Long8.slice(990, 1000) + Long8.slice(until, until + 10),
			cut.slice(990, 1010),
		)
		assertEquals(-(until - from), Change(from, until, "").grown)
		assertEquals(cut, text.changed(requireNotNull(text.differing(cut))))

		// Put back, it is more than a change holds: where they differ is said all the same.
		val back = requireNotNull(cut.differs(text))

		assertEquals(until - from, back.grown)
		assertEquals(back.from, back.until)
		assertEquals(
			text,
			cut.replaced(
				back.from,
				back.until,
				text.replaced(back.from + back.put, text.length, "").replaced(0, back.from, ""),
			),
		)
	}

	@Test
	fun whatIsSoughtIsFoundAcrossWhereAnIntEnds() {
		for (edge in listOf(1L shl 31, 1L shl 32)) {
			val placed = text.replaced(edge - 3, edge - 3, "NEEDLE")

			assertEquals(edge - 3, placed.find("NEEDLE", edge - 200_000))
			assertEquals(edge - 3, placed.find("NEEDLE", edge - 3))
			assertEquals(-1L, placed.find("NEEDLE", placed.length - 200_000))
			assertEquals(edge + 100, placed.find("", edge + 100))
		}
	}

	@Test
	fun aCharacterIsLookedForAlongItEitherWay() {
		val edge = 1L shl 32

		val marked =
			text.replaced(edge + 5, edge + 6, "#").replaced(
				edge - 200_000,
				edge - 199_999,
				"#",
			)

		assertEquals(edge + 5, marked.firstFrom(edge - 199_999) { it == '#' })
		assertEquals(edge - 200_000, marked.firstFrom(edge - 300_000) { it == '#' })
		assertNull(marked.firstFrom(edge - 199_999, edge + 5) { it == '#' })
		assertEquals(edge - 200_000, marked.lastBefore(edge + 5) { it == '#' })
		assertEquals(edge + 5, marked.lastBefore(edge + 100_000) { it == '#' })
		assertNull(marked.lastBefore(edge + 5, edge - 199_999) { it == '#' })
		assertEquals(
			marked.slice(edge - 10, edge + 10),
			marked.part(edge - 10, edge + 10).toString(),
		)
		assertEquals(edge + 10, marked.part(5, edge + 15).length)
		assertEquals(marked, marked.part(0, edge) + marked.part(edge, marked.length))
		assertEquals('#', marked.getOrNull(edge + 5))
		assertNull(marked.getOrNull(marked.length))
		assertNull(marked.getOrNull(-1))
	}

	@Test
	fun aPatternIsLookedForEitherSideOfWhereAnIntEnds_ForwardsAndBack() {
		val edges = listOf(1L shl 30, 1L shl 31, 1L shl 32)
		val places = edges.map { it - 3 } + (text.length - 6)
		val marked = places.fold(text) { made, at -> made.replaced(at, at + 6, "NEEDLE") }
		val pattern = Regex("(?<=[a-z0-9 ])(NEED)(LE)(?=\\w|\\z)").toPattern()

		for (place in places) {
			val found = marked.found(pattern, place - 100_000).first()

			assertEquals(place, found.from)
			assertEquals(place + 6, found.until)
			assertEquals("NEEDLE", found.text)
			assertEquals(listOf("NEED", "LE"), (1..found.groups).map(found::group))
			assertEquals(place + 4 until place + 6, found.span(2))
			assertEquals(place, marked.foundLast(pattern, place + 300_000)?.from)
			assertEquals(place, marked.foundLast(pattern, place + 1)?.from)
		}
		assertNull(marked.foundLast(pattern, places[0], places[0] - 3_000_000))
		assertNull(marked.foundLast(pattern, places[2], places[2] - 3_000_000))
		assertNull(marked.foundLast(pattern, places[2], places[2] + 1))
		assertNull(
			marked.foundLast(pattern, places[2] + 5, places[2] - 1_000_000, within = true),
		)
		assertEquals(places[2], marked.foundLast(pattern, places[2] + 6, within = true)?.from)
		// From its start to its end, a stretch after another: each where it is, and nothing else.
		assertEquals(places, marked.found(Regex("NEEDLE").toPattern()).map { it.from }.toList())
		// What ends after where it is told to look to is not found, though what is after it is seen.
		assertEquals(
			emptyList<Long>(),
			marked
				.found(
					pattern,
					places[1] - 10,
					places[1] + 5,
				).map {
					it.from
				}.toList(),
		)
		assertEquals(
			listOf(
				places[1],
			),
			marked
				.found(pattern, places[1] - 10, places[1] + 6)
				.map {
					it.from
				}.toList(),
		)
	}

	@Test
	fun selectionsAndWhatMovesThemArePlacesThere() {
		val at = (1L shl 32) + 64

		val selections =
			Selections.of(
				listOf(Selection(at, at + 6), Selection(at + 32, at + 38)),
			)

		assertEquals(
			"${Long8.line(2)}".take(6) + "\n" + Long8.line(3).take(6),
			text.selected(selections),
		)

		assertNull(text.selected(Selections.of(Selection(5L, at))))

		val changes = selections.replacing("x")

		assertEquals(listOf(Change(at, at + 6, "x"), Change(at + 32, at + 38, "x")), changes)

		val changed = text.changed(changes)

		assertEquals(text.length - 10, changed.length)
		assertEquals("x abc", changed.slice(at, at + 5))
		assertEquals(
			Selections.of(listOf(Selection(at + 1), Selection(at + 28))),
			selections.after(changes),
		)
		assertEquals(at + 27, changes.moved(at + 32))
		assertEquals(text.length - 10, changes.moved(text.length))
		assertEquals(
			Selection(at, text.length),
			Selection(at, text.length + 9).within(text.length),
		)
		assertEquals(Selection(5L, at - 4), Selection(5L, at).moved(Change(10, 14, "")))
	}

	@Test
	fun wordsAndCharactersAreFoundThere() {
		val at = (1L shl 32) + 7 * Long8.WIDE

		// "000007 abcdefghijklmnopqrstuvwx": the number, a space, a word, the line's end.
		assertEquals(at to at + 6, text.wordAt(at + 2))
		assertEquals(at + 7 to at + 31, text.wordAt(at + 20))
		assertEquals(at + 6, text.wordAfter(at))
		assertEquals(at + 31, text.wordAfter(at + 6))
		assertEquals(at + 32, text.wordAfter(at + 31))
		assertEquals(at + 7, text.wordBefore(at + 31))
		assertEquals(at - 1, text.wordBefore(at))
		assertEquals(at + 1, text.characterAfter(at))
		assertEquals(at - 1, text.characterBefore(at))
		assertEquals(at + 3, text.characterAt(at + 3))
		assertEquals(text.length, text.characterAfter(text.length + 5))
		assertTrue(
			text.wordAt(text.length).let { (from, until) ->
				from <= until &&
					until <= text.length
			},
		)

		// A character of two code units is one, wherever it is.
		val pair = text.replaced(at, at, "\uD83D\uDE00")

		assertEquals(at + 2, pair.characterAfter(at))
		assertEquals(at, pair.characterBefore(at + 2))
		assertEquals(at, pair.characterAt(at + 1))
	}
}
