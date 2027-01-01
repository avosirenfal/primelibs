package prime.editor

import prime.text.Rope

/**
 * How many rows down [rope] its places are taken to be, no more of it being laid out for that than already is: a row
 * for each line begun before the place, and another for each [held] characters before it, which is how many a row
 * holds (any number of them, where rows are not broken: a line is then a row, and this is exact).
 *
 * It is made from the text and from how wide its rows are and from nothing else, and not from what of the text has
 * been laid out or looked at: so a place is as deep whenever it is asked about, and by whatever way the text came to be
 * seen from there. A place further on is always deeper.
 */
internal class Depths(
	private val rope: Rope,
	private val held: Double,
) {
	/** How deep the whole text is. */
	val all: Double get() = rope.lines + rope.length / held

	/** How deep [offset] is, a place in [line] or its end. */
	fun of(line: Int, offset: Long): Double = line + offset / held

	/** The line that is [depth] deep: the last that begins no deeper. */
	fun line(depth: Double): Int {
		tailrec fun between(low: Int, high: Int): Int {
			if (low >= high)
				return low

			val middle = (low + high + 1) ushr 1

			return if (of(middle, rope.lineStart(middle)) <= depth)
				between(middle, high)
			else
				between(low, middle - 1)
		}

		return between(0, rope.lines - 1)
	}

	/** The place in [line] that is [depth] deep, or the nearest in it. */
	fun offset(line: Line, depth: Double): Long =
		if (held.isInfinite())
			line.from
		else
			((depth - line.index) * held).toLong().coerceIn(line.from, line.until)
}
