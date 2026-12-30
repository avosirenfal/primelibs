package prime.text

import androidx.compose.runtime.Immutable
import java.util.regex.MatchResult
import java.util.regex.Pattern

/*
 * A text looked through for a pattern. A pattern reads a `CharSequence`, whose places an `Int` counts, and a text
 * is longer than that: so the text is read where it is ([Rope.chars]), never copied, and a stretch at a time where
 * it is too long to be read at once.
 */

/**
 * How much of a text longer than is read at once is looked through at a time, and how much before a place is read
 * with it, for what a pattern says of what comes before.
 */
private const val LOOKED = 1L shl 30
private const val BEHIND = 4096

/**
 * How far back from a place the last thing before it is first looked for ([foundLast]), and how far past where a
 * place must begin it is looked to end.
 */
private const val BACK = 1L shl 16
private const val AHEAD = 1L shl 20

/** A place a pattern found something: from [from] to [until] of the text. */
@Immutable
class Found internal constructor(
	private val base: Long,
	private val result: MatchResult,
) {
	val from: Long get() = base + result.start()
	val until: Long get() = base + result.end()

	/** Whether it found nothing at all there, as `a*` does everywhere. */
	val isEmpty: Boolean get() = result.start() == result.end()

	/** How many groups the pattern has. */
	val groups: Int get() = result.groupCount()

	/** What was found: no more than a string holds, as nothing found is. */
	val text: String get() = result.group()

	/** What the group numbered [index] found, the whole being 0: null, where it took no part. */
	fun group(index: Int): String? = result.group(index)

	/** Where the group numbered [index] found what it did: null, where it took no part. */
	fun span(index: Int): LongRange? =
		result.start(index).takeIf { it >= 0 }?.let { base + it until base + result.end(index) }

	/** As a pattern's own answer, whose places are counted from [base] of the text: for what reads one. */
	fun result(): MatchResult = result

	override fun toString(): String = "Found($from, $until)"
}

/**
 * Everywhere [pattern] finds something in this that begins at or after [from] and ends by [until], in order, each
 * found as it is asked for.
 *
 * A text a `CharSequence` can count is looked through whole. A longer one is looked through a stretch at a time,
 * each read with what is before it and with as much after it as can be counted (a gigabyte and more): a stretch's
 * places are those that begin in it, and a pattern sees what is around a place as it would in the whole, past
 * [until] too. The one thing lost is a place that goes on for more than that after the stretch it begins in,
 * which ends there.
 */
fun Rope.found(pattern: Pattern, from: Long = 0, until: Long = length): Sequence<Found> =
	sequence {
		val limit = until.coerceIn(0, length)
		// Where the next place may begin.
		var at = from.coerceIn(0, limit)

		while (true) {
			val base = maxOf(at - BEHIND, 0)
			val read = minOf(length, base + Int.MAX_VALUE)
			val whole = limit <= read
			val edge = at + LOOKED
			val matcher =
				pattern
					.matcher(chars(base, read))
					.useTransparentBounds(true)
					.useAnchoringBounds(false)
					// Within what is read, which is no longer than an `Int` counts.
					.region((at - base).toInt(), (minOf(limit, read) - base).toInt())

			while (matcher.find()) {
				val begun = base + matcher.start()

				if (!whole && begun >= edge)
					break
				yield(Found(base, matcher.toMatchResult()))
				at = maxOf(base + matcher.end(), begun + 1)
			}
			if (whole)
				break
			at = maxOf(at, edge)
		}
	}

/**
 * The last place [pattern] finds something that begins before [until] and at or after [from], and is not nothing:
 * null, where there is none. Where [within], it ends by [until] too, as what [found] finds up to there does.
 * Looked for back from [until] a stretch at a time, each longer than the last, so that it costs what the way back
 * to it is long, and not what the text before it is.
 */
fun Rope.foundLast(
	pattern: Pattern,
	until: Long = length,
	from: Long = 0,
	within: Boolean = false,
): Found? {
	val start = from.coerceIn(0, length)
	var edge = until.coerceIn(start, length)
	val most = if (within) edge else length
	var back = BACK

	while (true) {
		val begun = maxOf(start, edge - back)
		// No further on than a place that begins before the edge is likely to end; one that ends there may go on,
		// and is looked for again by itself.
		val reach = minOf(most, edge + AHEAD)

		val last =
			found(pattern, begun, reach)
				.takeWhile { it.from < edge }
				.lastOrNull { !it.isEmpty }
				?.let { found ->
					if (found.until == reach && reach < most)
						found(pattern, found.from, most).firstOrNull() ?: found
					else
						found
				}

		if (last != null || begun == start)
			return last
		edge = begun
		back *= 4
	}
}
