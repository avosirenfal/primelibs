package prime.text

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/*
 * More than one stretch of a text selected at once, and what is done to all of them together: the carets an editor
 * types at in several places, and the ranges a way of editing by keys works on. A [Selections] is always in order
 * and never has two ranges that share a place, so whoever is given one need not look; whatever is done to its
 * ranges that brings two of them together makes one of the two.
 */

/**
 * What is selected in a text where several stretches may be: one range or more ([ranges]), each with where it began
 * and where its caret is (a caret alone is a range of nothing), in the order they are in the text, and no two of
 * them sharing a place. One of them is the [primary]: the one a single caret would be, which is scrolled to and
 * which is left when the others are let go.
 *
 * Made by [of], which puts ranges in order and makes one of any two that overlap, or that touch where either is a
 * caret alone: two selections that only meet stay two, as a word and the word straight after it do.
 */
@Immutable
class Selections private constructor(
	val ranges: PersistentList<Selection>,
	/** Which of [ranges] is the [primary]. */
	val main: Int,
) {
	/** The range a single caret would be. */
	val primary: Selection get() = ranges[main]

	/** How many ranges there are: one at least. */
	val size: Int get() = ranges.size

	/** Whether there is one range and no more: what an editor with one caret has. */
	val isSingle: Boolean get() = ranges.size == 1

	/** The primary range and no other. */
	val alone: Selections
		get() =
			if (isSingle)
				this
			else
				of(primary)

	/** These with each range made what [to] makes of it, the primary still the one it was made from. */
	fun each(to: (Selection) -> Selection): Selections = of(ranges.map(to), main)

	/** These with [range] among them, and the primary: one of them, where it overlaps any. */
	fun with(range: Selection): Selections = of(ranges + range, ranges.size)

	/**
	 * These without the range at [index], the primary the one it was, or the one before it where it is the one
	 * taken away. These themselves, where there is only one.
	 */
	fun without(index: Int): Selections =
		if (isSingle)
			this
		else
			Selections(
				ranges.removingAt(index),
				when {
					index < main -> main - 1
					index == main -> (main - 1).coerceAtLeast(0)
					else -> main
				},
			)

	/** These with [range] in the primary's place. */
	fun primary(range: Selection): Selections = of(ranges.replacingAt(main, range), main)

	/** These within a text [length] long: no end of any range further than the text's. */
	fun within(length: Long): Selections =
		if (ranges.all { it.anchor in 0..length && it.head in 0..length })
			this
		else
			each { it.within(length) }

	/** These after [change] was made to the text they are in. */
	fun moved(change: Change): Selections = each { it.moved(change) }

	/** These after [changes] were all made to the text they are in ([changed]). */
	fun moved(changes: List<Change>): Selections =
		each { Selection(changes.moved(it.anchor), changes.moved(it.head)) }

	/** The changes that put [text] in place of every range. */
	fun replacing(text: String): List<Change> =
		ranges.map { Change(it.from, it.until, text) }

	/** The changes that put each of [texts] in place of the range it is for: as many texts as there are ranges. */
	fun replacing(texts: List<String>): List<Change> {
		require(texts.size == ranges.size) { "${texts.size} texts for ${ranges.size} ranges" }

		return ranges.mapIndexed { index, range ->
			Change(
				range.from,
				range.until,
				texts[index],
			)
		}
	}

	/**
	 * The changes that paste [text] over these: where there are several ranges and [text] has as many lines as
	 * there are ranges (a line feed at its end ending the last of them), a line over each, as what was copied from
	 * several ranges is put back; otherwise all of it over every one.
	 */
	fun pasting(text: String): List<Change> {
		val lines = text.removeSuffix("\n").split('\n')

		return if (!isSingle && lines.size == ranges.size)
			replacing(lines)
		else
			replacing(text)
	}

	/**
	 * The carets there are after [changes], one made to each range and in their order, were made to the text
	 * ([changed]): each after what its change put in.
	 */
	fun after(changes: List<Change>): Selections {
		require(changes.size == ranges.size) {
			"${changes.size} changes for ${ranges.size} ranges"
		}

		var grown = 0L

		return of(
			changes.map { change ->
				Selection(change.from + grown + change.text.length).also { grown += change.grown }
			},
			main,
		)
	}

	override fun equals(other: Any?): Boolean =
		this === other || (other is Selections && main == other.main && ranges == other.ranges)

	override fun hashCode(): Int = ranges.hashCode() * 31 + main

	override fun toString(): String =
		ranges.withIndex().joinToString(
			prefix = "Selections(",
			postfix = ")",
		) { (index, range) ->
			"${range.anchor}..${range.head}" +
				if (index == main && !isSingle)
					"*"
				else
					""
		}

	companion object {
		/** [selection] and no other. */
		fun of(selection: Selection): Selections = Selections(persistentListOf(selection), 0)

		/**
		 * [ranges], of which there is one at least, in the order they are in the text, any two that overlap made
		 * one, and so any two that touch where either is a caret alone. The primary is the one that was at
		 * [primary] (the last, where nothing says), or what it became part of. Two made one are selected the way
		 * the primary was, where it is one of them and selects anything; otherwise the way the first that selects
		 * anything was.
		 */
		fun of(ranges: List<Selection>, primary: Int = ranges.lastIndex): Selections {
			require(primary in ranges.indices) { "no range $primary of ${ranges.size}" }
			if (ranges.size == 1)
				return of(ranges[0])

			val ordered =
				ranges.indices.sortedWith(
					compareBy({
						ranges[it].from
					}, { ranges[it].until }),
				)

			val kept = ArrayList<Selection>(ranges.size)
			var main = 0
			// Which way the last kept is selected, where anything it was made of selects anything; and whether
			// that is the primary's way, which no other changes.
			var forward: Boolean? = null
			var settled = false

			for (index in ordered) {
				val range = ranges[index]
				val last = kept.lastOrNull()
				val mine = index == primary
				val way = (range.anchor <= range.head).takeIf { !range.isEmpty }

				val meets =
					last != null &&
						(
							range.from < last.until ||
								(range.from == last.until && (range.isEmpty || last.isEmpty))
						)

				if (last == null || !meets) {
					kept += range
					forward = way
					settled = mine && way != null
				} else {
					if (way != null && ((mine && !settled) || forward == null)) {
						forward = way
						settled = settled || mine
					}

					val from = minOf(last.from, range.from)
					val until = maxOf(last.until, range.until)

					kept[kept.lastIndex] =
						if (forward != false)
							Selection(from, until)
						else
							Selection(until, from)
				}
				if (mine)
					main = kept.lastIndex
			}

			return Selections(kept.toPersistentList(), main)
		}
	}
}

/**
 * Where a place [offset] of a text is after these changes were all made to it ([changed]): moved by each as
 * [Change.moved] moves it. They are changes to the text as it was before any of them, in its order, no two sharing
 * a character.
 */
fun List<Change>.moved(offset: Long): Long {
	var grown = 0L

	for (change in this)
		when {
			offset < change.from -> break
			offset >= change.until -> grown += change.grown
			else -> return change.moved(offset) + grown
		}

	return offset + grown
}

/**
 * This text with [changes] all made to it at once: each is a change to this text as it is, and not as the ones
 * before it leave it, which is how what is typed at several carets, or done by one command to several places, is
 * said. They are in the text's order, and no two share a character.
 */
fun Rope.changed(changes: List<Change>): Rope {
	for (index in 1 until changes.size)
		require(changes[index - 1].until <= changes[index].from) {
			"changes made at once are in order and apart: ${changes[index - 1]} and ${changes[index]}"
		}

	// The last first: a change moves nothing that is before it.
	return changes.foldRight(this) { change, text -> text.changed(change) }
}

/**
 * What each range of [selections] selects in this text, a line each: what copying several ranges copies. Null
 * where that is more than a string holds.
 */
fun Rope.selected(selections: Selections): String? =
	selections.ranges
		.takeIf { ranges -> ranges.sumOf { it.until - it.from + 1 } - 1 <= Int.MAX_VALUE }
		?.joinToString("\n") { slice(it.from, it.until) }

/**
 * Where [sought] next begins in this text at or after [from]; less than nothing where it does not. Read a stretch
 * at a time, so a long text is not made a string to be looked through.
 */
fun Rope.find(sought: String, from: Long = 0): Long {
	if (sought.isEmpty())
		return from.coerceIn(0, length)

	var at = from.coerceAtLeast(0)

	while (at + sought.length <= length) {
		// Each stretch goes on into the next by what a find that began at its end would need.
		val until = minOf(length, at + SOUGHT_IN + sought.length - 1)
		val found = slice(at, until).indexOf(sought)

		if (found >= 0)
			return at + found
		at = until - sought.length + 1
	}

	return -1
}

/** How much of a text is looked through at a time for something sought in it, in code units. */
private const val SOUGHT_IN = 64 * 1024
