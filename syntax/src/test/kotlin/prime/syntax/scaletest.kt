package prime.syntax

import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.text.Rope

/**
 * Texts longer than anyone writes: what it costs to read one, to keep what was read, to read on after a change, and
 * to answer for the lines in sight. What is measured is printed, to be read in the test's report; what is asserted is
 * only that none of what a user waits for is slow, by a wide margin.
 */
class ScaleTest {
	private val theme = SyntaxTheme.Dark

	/** How much is kept, once what is no longer held is let go of. */
	private fun kept(): Long {
		repeat(4) { System.gc() }

		return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
	}

	private fun told(what: String, value: Any) = println("syntax scale: $what: $value")

	@Test
	fun aMillionLinesAreReadOnceAndThenOnlyWhereTheyChange() {
		val lines = 1_000_000
		val text = Rope.of(sample(lines))

		// What reads is compiled before it is timed, as it is in a program that has shown a file before.
		Highlighted(Rope.of(sample(100_000)), Kotlin, theme).further()

		val before = kept()
		val (read, reading) = measureTimedValue { Highlighted(text, Kotlin, theme).further() }
		val bytes = kept() - before

		told("a million lines (${text.length / 1_000_000} MB) read from the start", reading)
		told("kept of them, in bytes a line", bytes.toDouble() / lines)
		assertTrue(read.done)
		assertEquals(lines + 1, read.read)
		assertTrue(bytes < 8L * lines) { "$bytes bytes kept" }

		// Typed into the middle, a character at a time.
		val line = (500_000 until 501_000).first { text.line(it).startsWith("\t\tval wide") }
		var typed = text
		var after: Highlighted<*> = read
		val each =
			List(20) { nth ->
				typed = typed.replaced(typed.lineEnd(line), typed.lineEnd(line), "x")
				measureTime { after = after.continued(typed).further() }.also {
					assertTrue(after.done) { "after $nth typed" }
				}
			}

		told(
			"a character typed in the middle, read on (the first, the slowest of twenty)",
			each.first() to each.max(),
		)
		told(
			"of which finding where the two texts differ",
			List(20) {
				measureTime { text.differing(typed) }
			}.min(),
		)
		told(
			"and carrying over what was read",
			List(20) {
				measureTime { read.continued(typed) }
			}.min(),
		)
		assertTrue(each.max() < 250.milliseconds) { "$each" }

		// What was read on is what is read from the start, wherever it is looked at.
		val scratch = Highlighted(typed, Kotlin, theme).further()
		val random = Random(3)

		for (first in listOf(0, line - 30, lines - 60) +
			List(40) { random.nextInt(0, lines - 60) }) {
			val from = typed.lineStart(first)
			val until = typed.lineStart(first + 60)

			assertEquals(scratch.styled(from, until), after.styled(from, until)) {
				"from line $first"
			}
		}

		// Sixty lines in sight, in the middle and at the end: asked about first, and again.
		for (first in listOf(line, lines - 60)) {
			val from = typed.lineStart(first)
			val until = typed.lineStart(first + 60)
			val (styled, asked) = measureTimedValue { after.styled(from, until) }
			val again = measureTime { after.styled(from, until) }

			told("sixty lines from line $first asked about (first, then again)", asked to again)
			assertTrue(styled.size > 200)
			assertTrue(maxOf(asked, again) < 250.milliseconds) { "$asked, $again" }
		}

		// A comment opened in the middle and never closed: every line after it is another colour.
		val opened = typed.replaced(typed.lineStart(line), typed.lineStart(line), "/* ")
		val carried = after.continued(opened)
		val sliced = measureTime { carried.further(512) }
		val (commented, reread) = measureTimedValue { carried.further() }

		told("a comment opened in the middle: the first 512 lines read on", sliced)
		told("a comment opened in the middle: read to the end (${lines - line} lines)", reread)
		assertTrue(commented.done)
		assertTrue(sliced < 250.milliseconds) { "$sliced" }
		assertEquals(
			listOf(theme[Kind.Comment]),
			commented
				.styled(
					opened.lineStart(lines - 5),
					opened.length,
				).map { it.look }
				.distinct(),
		)
	}

	@Test
	fun aLineOfThirtyMegabytesIsReadWholeAndLeftTheColourItIs() {
		val piece = "listOf(\"abc\", 123, x.y) + "
		val long =
			buildString {
				while (length < 30 shl 20)
					append(piece)
			}
		val text = Rope.of("val before = 1\nval long = ${long}0\nval after = \"s\" /* open")
		val before = kept()
		val (read, reading) = measureTimedValue { Highlighted(text, Kotlin, theme).further() }
		val bytes = kept() - before

		told("a line of ${long.length / (1 shl 20)} MB read", reading)
		told("kept of it, in bytes", bytes)
		assertTrue(read.done)
		assertTrue(bytes < (1 shl 20)) { "$bytes bytes kept" }

		// Nothing is drawn onto the long line, and asking takes no time; the lines around it are coloured.
		val within = text.lineStart(1) + long.length / 2
		val (styled, asked) = measureTimedValue { read.styled(within, within + 5_000) }

		told("5000 code units in the middle of it asked about", asked)
		assertTrue(styled.isEmpty())
		assertTrue(asked < 250.milliseconds) { "$asked" }
		assertEquals(theme[Kind.Keyword], read.styled(0, 14).first().look)
		assertEquals(
			listOf(Kind.Keyword, Kind.String, Kind.Comment).map { theme[it] },
			read.styled(text.lineStart(2), text.length).map { it.look },
		)

		// Typed into, it is read whole again; typed after, it is not read at all.
		val closed = text + " */"
		val inside =
			measureTime {
				assertTrue(read.continued(text.replaced(within, within, " ")).further().done)
			}
		val after = measureTime { assertTrue(read.continued(closed).further().done) }

		told("a character typed into it, read on", inside)
		told("a character typed after it, read on", after)
		assertTrue(after < 250.milliseconds) { "$after" }
	}
}
