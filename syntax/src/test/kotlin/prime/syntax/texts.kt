package prime.syntax

import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/*
 * What the tests read: something like Kotlin, of any length, with what goes over lines (comments, strings of several
 * lines) among it as often as a file has them; and a lexer that counts the lines it is given.
 */

/** A file's worth of lines, the ones that open something each followed in time by the one that closes it. */
internal val LINES =
	listOf(
		"package prime.sample",
		"",
		"import kotlin.math.max",
		"",
		"/**",
		" * A point, as [Sample] keeps it: `x` across and `y` down.",
		" */",
		"@Suppress(\"unused\")",
		"data class Point(val x: Int, val y: Int = 0x1F) : Comparable<Point> {",
		"\toverride fun compareTo(other: Point): Int = max(x, y).compareTo(other.x)",
		"",
		"\tval name: String get() = \"(\$x, \${y + 1})\\n\"",
		"",
		"\tfun scaled(by: Double = 2.5e-3): Point {",
		"\t\t// Rounded down, as a place on a screen is.",
		"\t\tval wide = (x * by).toInt()",
		"\t\tval query =",
		"\t\t\t\"\"\"",
		"\t\t\tselect * from points",
		"\t\t\twhere x = \$wide and y < \${y * 2}",
		"\t\t\t\"\"\".trimIndent()",
		"",
		"\t\treturn if (wide > 1_000 || query.isEmpty()) this else Point(wide, y)",
		"\t}",
		"",
		"\t/* Kept for whoever",
		"\t   draws it /* and nobody else */",
		"\t   at all. */",
		"\tcompanion object {",
		"\t\tconst val ORIGIN = 'o'",
		"\t\tval none: Point? = null",
		"\t}",
		"}",
		"",
		"fun <T : Any> List<T>.second(): T = this[1]",
		"",
		"fun main() {",
		"\tloop@ for (i in 0 until 10) {",
		"\t\tif (i % 2 == 0) continue@loop",
		"\t\tprintln(\"i is \$i\")",
		"\t}",
		"}",
		"",
	)

/** [lines] lines of [LINES], over and over. */
internal fun sample(lines: Int): String =
	buildString { repeat(lines) { append(LINES[it % LINES.size]).append('\n') } }

/** What is typed into a text, or pasted: what opens and closes things, and what does neither. */
private val TYPED =
	listOf(
		"/*",
		"*/",
		"\"\"\"",
		"\"",
		"\n",
		"x",
		" ",
		"\${",
		"}",
		"{",
		"'",
		"//",
		"\\",
		"1",
	) +
		listOf("\n\n", "a\n/* b\nc */\n", "val s = \"\"\"\n", "#")

/** A change someone might make to a text [length] long, anywhere in it: something typed, or something taken out. */
internal fun typed(length: Long, random: Random): Triple<Long, Long, String> {
	val at = random.nextLong(0, length + 1)

	return if (random.nextInt(4) == 0)
		Triple(at, minOf(length, at + random.nextInt(1, 30)), "")
	else
		Triple(at, at, TYPED.random(random))
}

/** [lexer], counting the lines it reads to their ends: the lines a reading reads, and not those it is asked about. */
internal class Counting<S : Any>(
	private val lexer: Lexer<S>,
) : Lexer<S> by lexer {
	val read = AtomicInteger()

	override fun end(text: CharSequence, state: S): S {
		read.incrementAndGet()

		return lexer.end(text, state)
	}
}
