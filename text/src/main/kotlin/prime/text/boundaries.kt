package prime.text

import java.text.BreakIterator

/*
 * Where the characters and the words of a text begin and end. A character here is what a reader takes for one, and a
 * caret steps over whole: a letter with its accents, a flag, a family of emoji joined into one picture (a grapheme
 * cluster), however many code units it takes. Each is found by reading a little of the text around the place asked
 * about, so it costs the same in a line of a million characters as in a short one.
 */

/** How far either side of a place is read to find a character's edge: longer than any character anyone writes. */
private const val AROUND = 128

/** [offset] moved back off the second half of a character of two code units, where it was on one. */
private fun CharSequence.whole(offset: Int): Int =
	if (offset in 1 until length && this[offset].isLowSurrogate() &&
		this[offset - 1].isHighSurrogate()
	)
		offset - 1
	else
		offset

/** The edges of the characters in what of this is around [offset], and where that begins. */
private fun CharSequence.edges(offset: Int): Pair<BreakIterator, Int> {
	val from = whole(maxOf(offset - AROUND, 0))
	val until = whole(minOf(offset + AROUND, length))

	return BreakIterator.getCharacterInstance().also {
		it.setText(subSequence(from, until).toString())
	} to from
}

/** Where the character at or after [offset] ends: the text's end, from there. */
fun CharSequence.characterAfter(offset: Int): Int {
	if (offset >= length)
		return length

	val (edges, from) = edges(offset)

	return edges.following(offset - from).let {
		if (it ==
			BreakIterator.DONE
		)
			length
		else
			from + it
	}
}

/** Where the character before [offset] begins: the text's start, from there. */
fun CharSequence.characterBefore(offset: Int): Int {
	if (offset <= 0)
		return 0

	val (edges, from) = edges(offset)

	return edges.preceding(minOf(offset, length) - from).let {
		if (it ==
			BreakIterator.DONE
		)
			0
		else
			from + it
	}
}

/** [offset], or where the character it is inside of begins. */
fun CharSequence.characterAt(offset: Int): Int =
	if (offset <= 0 || offset >= length)
		offset.coerceIn(0, length)
	else
		characterAfter(characterBefore(offset)).let {
			if (it ==
				offset
			)
				offset
			else
				characterBefore(offset)
		}

/** What a character is to a word. */
private enum class Kind { Word, Space, Feed, Mark }

private fun CharSequence.kind(offset: Int): Kind {
	val point = Character.codePointAt(this, whole(offset))

	return when {
		point == '\n'.code -> Kind.Feed
		Character.isWhitespace(point) -> Kind.Space
		Character.isLetterOrDigit(point) || point == '_'.code -> Kind.Word
		// What is written onto a letter is of its word: accents, and what joins or follows an emoji.
		Character.getType(point).toByte() in JOINED -> Kind.Word
		Character.isSupplementaryCodePoint(point) -> Kind.Word
		else -> Kind.Mark
	}
}

private val JOINED =
	setOf(
		Character.NON_SPACING_MARK,
		Character.COMBINING_SPACING_MARK,
		Character.ENCLOSING_MARK,
		Character.FORMAT,
	)

/**
 * Where a caret at [offset] goes by a word forward: past the spaces it is at, then to the end of the word or the run
 * of marks there. A line's end is a stop of its own.
 */
fun CharSequence.wordAfter(offset: Int): Int {
	var at = offset.coerceIn(0, length)

	if (at < length && kind(at) == Kind.Feed)
		return at + 1
	while (at < length && kind(at) == Kind.Space)
		at = characterAfter(at)
	if (at < length && kind(at) != Kind.Feed) {
		val kind = kind(at)

		while (at < length && kind(at) == kind)
			at = characterAfter(at)
	}

	return at
}

/** Where a caret at [offset] goes by a word back: the mirror of [wordAfter]. */
fun CharSequence.wordBefore(offset: Int): Int {
	var at = offset.coerceIn(0, length)

	if (at > 0 && kind(at - 1) == Kind.Feed)
		return at - 1
	while (at > 0 && kind(at - 1) == Kind.Space)
		at = characterBefore(at)
	if (at > 0 && kind(at - 1) != Kind.Feed) {
		val kind = kind(at - 1)

		while (at > 0 && kind(at - 1) == kind)
			at = characterBefore(at)
	}

	return at
}

/** The word, the run of spaces or the run of marks at [offset], as a double click selects it: from where to where. */
fun CharSequence.wordAt(offset: Int): Pair<Int, Int> {
	if (isEmpty())
		return 0 to 0

	val at = characterAt(offset.coerceIn(0, length - 1))
	val kind = kind(at)

	if (kind == Kind.Feed)
		return at to at

	var from = at
	var until = at

	while (from > 0 && kind(from - 1) == kind)
		from = characterBefore(from)
	while (until < length && kind(until) == kind)
		until = characterAfter(until)

	return from to until
}

/*
 * The same of a rope, whose places are a `Long`: each is found in the line the place is in, with the line feeds either
 * side of it, read where it is. A word is within a line, and a character within a little of the text around it.
 */

/** How far either side of a place in a line is read for a word's edge: a line longer is a word cut there. */
private const val FAR = 1L shl 30

/** What of this is read for the edges at [offset], which is within it, and where that begins. */
private fun Rope.around(offset: Long): Pair<CharSequence, Long> {
	val line = lineOf(offset)
	val from = maxOf(lineStart(line) - 1, offset - FAR, 0)
	val until = minOf(lineEnd(line) + 1, offset + FAR, length)

	return chars(from, until) to from
}

/** [offset] as [of] finds it in the text around it. What [of] is given and gives is within that, as an `Int` counts. */
private inline fun Rope.near(offset: Long, of: CharSequence.(Int) -> Int): Long =
	around(offset).let { (near, from) -> from + near.of((offset - from).toInt()) }

/** Where the character at or after [offset] ends: the text's end, from there. */
fun Rope.characterAfter(offset: Long): Long =
	if (offset >= length)
		length
	else
		near(offset.coerceAtLeast(0)) { characterAfter(it) }

/** Where the character before [offset] begins: the text's start, from there. */
fun Rope.characterBefore(offset: Long): Long =
	if (offset <= 0)
		0
	else
		near(minOf(offset, length)) { characterBefore(it) }

/** [offset], or where the character it is inside of begins. */
fun Rope.characterAt(offset: Long): Long =
	if (offset <= 0 || offset >= length)
		offset.coerceIn(0, length)
	else
		near(offset) { characterAt(it) }

/** Where a caret at [offset] goes by a word forward ([CharSequence.wordAfter]). */
fun Rope.wordAfter(offset: Long): Long =
	near(offset.coerceIn(0, length)) { wordAfter(it) }

/** Where a caret at [offset] goes by a word back ([CharSequence.wordBefore]). */
fun Rope.wordBefore(offset: Long): Long =
	near(offset.coerceIn(0, length)) { wordBefore(it) }

/** The word, the run of spaces or the run of marks at [offset], as a double click selects it: from where to where. */
fun Rope.wordAt(offset: Long): Pair<Long, Long> {
	if (isEmpty())
		return 0L to 0L

	val at = offset.coerceIn(0, length - 1)
	val (near, from) = around(at)

	return near.wordAt((at - from).toInt()).let { (begun, ended) ->
		from + begun to
			from + ended
	}
}
