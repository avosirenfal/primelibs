package prime.syntax

import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.decoration.Decorations
import prime.decoration.Look
import prime.decoration.Note
import prime.decoration.Styled
import prime.text.Rope

/** A text read, asked about, and read on from where it changed: always as one read from its start is. */
class HighlightedTest {
	private val theme = SyntaxTheme.Light

	private fun whole(text: Rope): Highlighted<*> =
		Highlighted(text, Kotlin, theme).further()

	/** Everything drawn onto the first [until] code units of what [this] decorates. */
	private fun Decorations.all(until: Long): Pair<List<Styled>, List<Note>> =
		styled(0, until) to notes(0, until)

	@Test
	fun whatOverlapsAStretchIsAnsweredInOrderWithPlacesInTheText() {
		val text = Rope.of("val a = 1\nfun f() = \"s\"\n// c\nval s = \"open")
		val read = whole(text)
		val keyword = theme[Kind.Keyword]
		val string = theme[Kind.String]

		assertSame(text, read.of)
		assertTrue(read.done)
		assertEquals(listOf(Styled(10, 13, keyword)), read.styled(10, 13))
		// A token is answered whole, whatever of it overlaps: half of `fun`, and nothing that only touches.
		assertEquals(listOf(Styled(10, 13, keyword)), read.styled(11, 12))
		assertEquals(emptyList<Styled>(), read.styled(9, 10))
		assertEquals(
			listOf(
				Styled(8, 9, theme[Kind.Number]),
				Styled(10, 13, keyword),
				Styled(14, 15, theme[Kind.Function]),
				Styled(15, 16, theme[Kind.Punctuation]),
				Styled(16, 17, theme[Kind.Punctuation]),
				Styled(20, 23, string),
				Styled(24, 28, theme[Kind.Comment]),
				Styled(29, 32, keyword),
			),
			read.styled(8, 30),
		)
		// A name and an operator look as any text does: nothing is said of them.
		assertTrue(read.styled(0, text.length).none { it.look == Look.None })
		assertEquals(read.styled(0, text.length), read.styled(-5, text.length + 5))
		assertEquals(
			read.styled(0, text.length).sortedBy { it.from },
			read.styled(0, text.length),
		)

		// What is wrong is a note on it, drawn as what is invalid is.
		val note = Note(37, 42, "This string is not closed", theme[Kind.Invalid])

		assertEquals(listOf(note), read.notes(0, text.length))
		assertEquals(listOf(note), read.notes(40, 40))
		assertEquals(emptyList<Note>(), read.notes(0, 37))
		assertEquals(Styled(37, 42, string), read.styled(37, 42).single())
	}

	@Test
	fun aLineIsDecoratedOnceTheStateItBeginsInIsKnown() {
		val text = Rope.of(sample(200))
		val unread = Highlighted(text, Kotlin, theme)
		val some = unread.further(50)
		val all = some.further()

		assertEquals(0, unread.read)
		assertEquals(50, some.read)
		assertTrue(!some.done && all.done)
		assertEquals(text.lines, all.read)
		assertSame(all, all.further())

		// The lines read, and the one after them, which begins in what the last of them ended in.
		val known = text.lineEnd(50)

		assertEquals(all.all(known), some.all(text.length))
		assertEquals(all.all(text.lineEnd(0)), unread.all(text.length))
		assertTrue(some.styled(text.lineStart(51), text.length).isEmpty())
	}

	/** [rounds] changes made to [written] one after another, each read on from the one before and from the start. */
	private fun changed(written: String, rounds: Int, random: Random) {
		var text = Rope.of(written)
		var reading: Highlighted<*> = whole(text)

		repeat(rounds) { round ->
			val (from, until, put) = typed(text.length, random)

			// Read a little of the way, or none of it, so that changes are made to texts not read to their ends.
			text = text.replaced(from, until, put)
			reading = reading.continued(text).further(random.nextInt(0, 40))

			val scratch = whole(text)

			assertSame(text, reading.of)
			assertEquals(
				scratch.all(text.lineStart(reading.read)),
				reading.all(text.lineStart(reading.read)),
			) { "round $round, as far as it is read" }
			assertEquals(scratch.all(text.length), reading.further().all(text.length)) {
				"round $round, read to its end"
			}
			if (round % 3 == 0)
				reading = reading.further()
		}
	}

	@Test
	fun aTextReadOnFromAChangeIsAsOneReadFromItsStart() {
		changed(sample(300), rounds = 1_500, Random(7))
	}

	@Test
	fun soIsATextWhoseLinesNearlyAllEndInsideOfSomething() {
		// Every line opens or closes something, so no two neighbours end alike: as many runs as lines.
		val opening = listOf("/* a", "b */ val s = \"\"\"", "c\"\"\" /* d /*", "*/ e */")

		changed(
			List(600) {
				opening[it % opening.size]
			}.joinToString("\n"),
			rounds = 800,
			Random(5),
		)
	}

	@Test
	fun aChangeIsReadInAsManyLinesAsItChanged() {
		val lexer = Counting(Kotlin)
		val text = Rope.of(sample(2_000))
		val read = Highlighted(text, lexer, theme).further()
		// A line of plain code in the middle, with a string of several lines and a comment in the ten after it.
		val line = (1_000 until 2_000).first { text.line(it).startsWith("\t\tval wide") }
		val middle = text.lineStart(line) + 3

		/** How many lines are read to read [changed] on from [read]. */
		fun cost(changed: Rope): Int {
			val before = lexer.read.get()
			val after = read.continued(changed).further()

			assertTrue(after.done)
			assertEquals(whole(changed).all(changed.length), after.all(changed.length))

			return lexer.read.get() - before
		}

		assertEquals(text.lines, lexer.read.get())
		assertEquals(1, cost(text.replaced(middle, middle, "x")))
		assertEquals(1, cost(text.replaced(middle, middle + 2, "")))
		assertEquals(2, cost(text.replaced(middle, middle, "\n")))
		assertEquals(4, cost(text.replaced(middle, middle, "a\nb\n\nc")))
		// Ten lines taken out, to the one that opens a comment: what is left of the two ends as that one did.
		assertEquals(1, cost(text.replaced(middle, text.lineStart(line + 10), "")))
		assertEquals(2, cost(text.replaced(0, 0, "@file:Suppress(\"x\")\n")))
		assertEquals(1, cost(text + "val last = 1"))
		// The same text is not read at all, whether or not it was made from this one.
		assertEquals(0, cost(text.replaced(0, 0, "x").replaced(0, 1, "")))
		assertEquals(0, cost(Rope.of(text.toString())))
	}

	@Test
	fun aCommentOpenedIsReadToItsEndAndNoFurther() {
		val lexer = Counting(Kotlin)
		val lines =
			List(3_000) {
				if (it == 1_200)
					"*/ val closed = 2"
				else
					"val x$it = $it"
			}
		val text = Rope.of(lines.joinToString("\n"))
		val read = Highlighted(text, lexer, theme).further()
		val opened = text.replaced(text.lineStart(1_000), text.lineStart(1_000), "/*")
		val before = lexer.read.get()
		val carried = read.continued(opened)
		val after = carried.further()
		val comment = theme[Kind.Comment]

		// From the line the comment opens on to the line it closes on, both among them.
		assertEquals(201, lexer.read.get() - before)
		assertEquals(whole(opened).all(opened.length), after.all(opened.length))
		assertEquals(
			listOf(Styled(opened.lineStart(1_100), opened.lineEnd(1_100), comment)),
			after.styled(opened.lineStart(1_100), opened.lineEnd(1_100)),
		)

		// Until they are read again, the lines after the change are drawn as they were, where they are now.
		assertEquals(1_000, carried.read)
		assertEquals(
			read.styled(text.lineStart(1_100), text.lineEnd(1_100)).map {
				it.copy(from = it.from + 2, until = it.until + 2)
			},
			carried.styled(opened.lineStart(1_100), opened.lineEnd(1_100)),
		)
		assertEquals(
			after.styled(opened.lineStart(2_000), opened.length),
			carried.styled(opened.lineStart(2_000), opened.length),
		)

		// Closed again where it was opened, it is read as far as it went before: the lines past that never changed.
		val closed =
			opened.replaced(
				opened.lineStart(1_000) + 2,
				opened.lineStart(1_000) + 2,
				"*/",
			)

		lexer.read.set(0)
		assertTrue(after.continued(closed).further().done)
		assertEquals(201, lexer.read.get())
	}

	@Test
	fun aLineTooLongToReadWhereItIsDrawnIsLeftAsItIs() {
		val long = "val long = listOf(" + "1, ".repeat(LONGEST) + "2) /* open"
		val text = Rope.of("val a = 1\n$long\nstill */ val b = 2")
		val read = whole(text)

		assertTrue(read.done)
		assertTrue(read.styled(text.lineStart(1), text.lineEnd(1)).isEmpty())
		assertEquals(Styled(0, 3, theme[Kind.Keyword]), read.styled(0, text.length).first())
		// It was read all the same: the line after it begins inside the comment it opened.
		assertEquals(
			listOf(theme[Kind.Comment], theme[Kind.Keyword]),
			read.styled(text.lineStart(2), text.length).map { it.look }.take(2),
		)
	}
}
