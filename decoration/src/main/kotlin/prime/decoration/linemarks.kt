package prime.decoration

import prime.text.Rope

/*
 * What was done to a text, said of its lines, as version control's gutter says it: these lines are new, these were
 * changed, lines were taken out here. It is worked out from two texts alone, the one as it was (as it was opened, or
 * as it was last committed) and the one as it is, so undoing a change by hand takes its mark away again.
 *
 * Two texts one of which was made from the other share nearly everything, and the rope finds the stretch where they
 * differ without reading what they share ([Rope.differing]). Only the lines of that stretch are compared one with
 * another, so a keystroke in a text of a million lines costs what it costs in a text of ten.
 */

/** The most lines of one text times lines of the other that are compared one with another. */
private const val CELLS = 4_000_000

/** The most code units of either text that are read to compare its lines. */
private const val READ = 4 * 1024 * 1024

/** Lines put where others were: [removed] lines of the text as it was, [added] of the text as it is from [at]. */
private data class Hunk(
	val at: Int,
	val removed: Int,
	val added: Int,
) {
	/** As many lines as were both taken out and put in are changed; more put in are new; more taken out, gone. */
	fun marks(): List<LineMark> {
		val changed = minOf(removed, added)

		return listOfNotNull(
			LineMark(at, at + changed, Edit.Modified).takeIf { changed > 0 },
			LineMark(at + changed, at + added, Edit.Added).takeIf { added > changed },
			LineMark(at + added, at + added, Edit.Removed).takeIf { removed > changed },
		)
	}
}

/**
 * The hunks between the lines [was] and the lines [now], the first of [now] being line [at]: the fewest lines taken
 * out and put in that make the one of the other.
 */
private fun hunks(was: List<String>, now: List<String>, at: Int): List<Hunk> {
	val rows = was.size
	val columns = now.size
	// How many lines the ends of the two, from each pair of places on, have in common and in order.
	val common = IntArray((rows + 1) * (columns + 1))

	fun cell(row: Int, column: Int) = row * (columns + 1) + column

	for (row in rows - 1 downTo 0)
		for (column in columns - 1 downTo 0)
			common[cell(row, column)] =
				if (was[row] == now[column])
					common[cell(row + 1, column + 1)] + 1
				else
					maxOf(common[cell(row + 1, column)], common[cell(row, column + 1)])

	return buildList {
		var row = 0
		var column = 0
		var removed = 0
		var added = 0

		fun closed() {
			if (removed > 0 || added > 0)
				add(Hunk(at + column - added, removed, added))
			removed = 0
			added = 0
		}

		while (row < rows || column < columns)
			when {
				row < rows && column < columns && was[row] == now[column] -> {
					closed()
					row++
					column++
				}
				column == columns ||
					(row < rows && common[cell(row + 1, column)] >= common[cell(row, column + 1)]) -> {
					removed++
					row++
				}
				else -> {
					added++
					column++
				}
			}
		closed()
	}
}

/**
 * The marks of what was done to [before] to make [after] of it, a line at a time: the lines of [after] that are new
 * or changed, and where lines of [before] are gone. Nothing where they are the same text.
 *
 * Where the two differ over more than can be compared line by line (a few thousand lines, or a line of megabytes),
 * the whole of where they differ is marked as changed.
 */
fun lineMarks(before: Rope, after: Rope): List<LineMark> {
	val change = before.differing(after) ?: return emptyList()
	val first = before.lineOf(change.from)
	val wasLast = before.lineOf(change.until)
	val nowLast = after.lineOf(change.from + change.text.length)
	val removed = wasLast - first + 1
	val added = nowLast - first + 1

	val read =
		maxOf(
			before.lineEnd(wasLast) - before.lineStart(first),
			after.lineEnd(nowLast) - after.lineStart(first),
		)

	return if (read > READ || removed.toLong() * added > CELLS)
		Hunk(first, removed, added).marks()
	else
		hunks(
			(first..wasLast).map(before::line),
			(first..nowLast).map(after::line),
			first,
		).flatMap(Hunk::marks)
}
