package prime.text

import androidx.compose.runtime.Immutable

/*
 * What changes a text, and where things are in one, as plain functions of strings: nothing here knows of any editor.
 * Every place is counted in UTF-16 code units from the text's start, as a Kotlin String counts its characters, and a
 * line ends with a line feed alone.
 */

/** A change to a text: what was from [from] to [until] is [text] instead. */
@Immutable
data class Change(
	val from: Int,
	val until: Int,
	val text: String,
) {
	init {
		require(from in 0..until) { "$from..$until is no stretch of a text" }
	}

	/** How much longer the text is after the change: less than nothing, where it is shorter. */
	val grown: Int get() = text.length - (until - from)

	/** Whether the change changes nothing. */
	val isNothing: Boolean get() = from == until && text.isEmpty()

	/**
	 * Where a place [offset] of the text before is in the text after: where it was if it is before what changed,
	 * as far from the end as it was if it is after, and at the end of what was put in if it was within what was
	 * taken out, or at its end. So a caret at the end of what is replaced comes after what replaced it, as it does
	 * for what it typed itself.
	 */
	fun moved(offset: Int): Int =
		when {
			offset < from -> offset
			offset >= until -> offset + grown
			offset == from -> from
			else -> from + text.length
		}
}

/** This text with [change] made to it. */
fun String.changed(change: Change): String {
	require(change.until <= length) {
		"${change.from}..${change.until} is not within a text of $length"
	}

	return when {
		change.isNothing -> this
		change.from == 0 && change.until == length -> change.text
		else ->
			StringBuilder(length + change.grown)
				.append(this, 0, change.from)
				.append(change.text)
				.append(this, change.until, length)
				.toString()
	}
}

/**
 * The least change that makes [before] into [after]: what is between the longest beginning and the longest end the
 * two share. Null where they are the same text. Neither edge of it is inside a character of two code units (a
 * surrogate pair), so neither what it takes out nor what it puts in has half of one at an edge.
 */
fun diff(before: String, after: String): Change? {
	if (before === after)
		return null

	val least = minOf(before.length, after.length)
	var start = 0

	while (start < least && before[start] == after[start])
		start++

	if (start == least && before.length == after.length)
		return null

	// A shared first half of a pair whose second halves differ: the whole pair changed.
	if (start > 0 && before[start - 1].isHighSurrogate())
		start--

	var end = 0

	while (
		end < least - start &&
		before[before.length - 1 - end] == after[after.length - 1 - end]
		)
		end++

	// A shared second half of a pair whose first halves differ.
	if (end > 0 && before[before.length - end].isLowSurrogate())
		end--

	return Change(start, before.length - end, after.substring(start, after.length - end))
}

/** Whether this text is what [before] is after [change], found without making that text. */
fun String.isChanged(before: String, change: Change): Boolean {
	val put = change.text

	return length == before.length + change.grown &&
		regionMatches(0, before, 0, change.from) &&
		regionMatches(change.from, put, 0, put.length) &&
		regionMatches(
			change.from + put.length,
			before,
			change.until,
			before.length - change.until,
		)
}

/** A place in a text as lines count it: the line, the first being 0, and how many code units into it. */
@Immutable
data class Place(
	val line: Int,
	val column: Int,
)

/** Where [offset] of [text] is as lines count it. An offset outside the text is its nearest end. */
fun placeOf(text: CharSequence, offset: Int): Place {
	val at = offset.coerceIn(0, text.length)
	var line = 0
	var begun = 0

	for (index in 0 until at)
		if (text[index] == '\n') {
			line++
			begun = index + 1
		}

	return Place(line, at - begun)
}

/**
 * How many code units into [text] [place] is. A line past the last is the text's end, and a column past its
 * line's end is that line's end.
 */
fun offsetOf(text: CharSequence, place: Place): Int {
	var begun = 0

	repeat(place.line.coerceAtLeast(0)) {
		val broken = text.indexOf('\n', begun)

		if (broken < 0)
			return text.length

		begun = broken + 1
	}

	val ended = text.indexOf('\n', begun).let { if (it < 0) text.length else it }

	return (begun + place.column.coerceAtLeast(0)).coerceAtMost(ended)
}

/**
 * [text] as an editor's text is kept: its lines ended by a line feed alone (a carriage return and a line feed are one
 * line's end, a carriage return alone another's), and no half of a character of two code units left without its
 * other half. The same text, where it is so already.
 */
fun normalized(text: String): String {
	var clean = true
	var index = 0

	while (clean && index < text.length) {
		val char = text[index]

		when {
			char == '\r' -> clean = false
			char.isHighSurrogate() ->
				if (index + 1 < text.length && text[index + 1].isLowSurrogate())
					index++
				else
					clean = false
			char.isLowSurrogate() -> clean = false
		}
		index++
	}

	if (clean)
		return text

	val kept = StringBuilder(text.length)

	index = 0
	while (index < text.length) {
		val char = text[index]

		when {
			char == '\r' -> {
				kept.append('\n')
				if (index + 1 < text.length && text[index + 1] == '\n')
					index++
			}
			char.isHighSurrogate() ->
				if (index + 1 < text.length && text[index + 1].isLowSurrogate()) {
					kept.append(char).append(text[index + 1])
					index++
				}
			char.isLowSurrogate() -> Unit
			else -> kept.append(char)
		}
		index++
	}

	return kept.toString()
}

/** Where the cursor is ([head]), and where what is selected began ([anchor]): the same place when nothing is. */
@Immutable
data class Selection(
	val anchor: Int,
	val head: Int = anchor,
) {
	/** Where what is selected begins and ends in the text, whichever way it was selected. */
	val from: Int get() = minOf(anchor, head)
	val until: Int get() = maxOf(anchor, head)

	/** Whether nothing is selected: there is only a caret. */
	val isEmpty: Boolean get() = anchor == head

	/** This within a text [length] long: each end no further than the text's. */
	fun within(length: Int): Selection =
		if (anchor in 0..length && head in 0..length)
			this
		else
			Selection(anchor.coerceIn(0, length), head.coerceIn(0, length))

	/** This after [change] was made to the text it is in. */
	fun moved(change: Change): Selection =
		Selection(change.moved(anchor), change.moved(head))
}
