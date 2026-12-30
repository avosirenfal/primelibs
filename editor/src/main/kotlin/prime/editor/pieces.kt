package prime.editor

import prime.text.Rope
import prime.text.characterAt

/*
 * What a text is laid out in: pieces of its lines. A line of an ordinary length is one piece. A line longer than
 * that (a minified script is one line of megabytes) is cut into pieces of about STRIDE code units, so that no more
 * of it is ever laid out than is in sight.
 *
 * Where a long line is cut is found for each cut by itself, from the text around where it should fall: the kth is
 * at k strides into the line, moved back to the nearest space or mark within a window, and never inside a
 * character. So the piece a place is in, and where the thousandth piece begins, are found without reading the line,
 * and typing into a line moves none of its cuts but those whose window the typing is in.
 */

/** About how many code units a piece of a long line holds. */
internal const val STRIDE = 2000

/** How far back from where a cut should fall a better place for it is looked for; less than a stride. */
private const val WINDOW = 200

/** How much is read after where a cut should fall, to know that it is not inside a character. */
private const val AFTER = 32

/** A piece of a line: which line, the first being 0, and which piece of it. */
internal data class Piece(
	val line: Int,
	val index: Int,
) : Comparable<Piece> {
	override fun compareTo(other: Piece): Int =
		if (line != other.line)
			line.compareTo(other.line)
		else
			index.compareTo(other.index)

	companion object {
		val First = Piece(0, 0)
	}
}

/** A line of a text: where it begins, how long it is without its line feed, and so how many pieces it is. */
internal data class Line(
	val index: Int,
	val from: Long,
	val length: Long,
) {
	val until: Long get() = from + length

	/** How many pieces it is laid out in: one, unless it is half as long again as a stride or longer. */
	val pieces: Int get() = Math.toIntExact((length + STRIDE / 2) / STRIDE).coerceAtLeast(1)
}

internal fun Rope.lineAt(index: Int): Line =
	lineStart(index).let { Line(index, it, lineEnd(index) - it) }

/**
 * Where piece [index] of [line] begins: the line's start for the first, its end for one past the last. Any other
 * is found near [index] strides into the line: after the last space in the window before that, or after the last
 * mark where there is no space, or right there where there is neither; and before the character it would
 * otherwise be inside of.
 */
internal fun Rope.cut(line: Line, index: Int): Long {
	if (index <= 0)
		return line.from
	if (index >= line.pieces)
		return line.until

	val wanted = line.from + index.toLong() * STRIDE
	val from = wanted - WINDOW
	val around = slice(from, minOf(wanted + AFTER, line.until))

	// Whether a cut before [at] of what was read is between two characters.
	fun between(at: Int): Boolean = around.characterAt(at) == at

	for (marks in listOf(false, true))
		for (at in WINDOW downTo 1) {
			val before = around[at - 1]
			val breaks =
				if (marks)
					before.isMark
				else
					before.isWhitespace()

			if (breaks && between(at))
				return from + at
		}

	return from + around.characterAt(WINDOW)
}

/** Whether a long line may be cut after this: what separates the words of a program, where it has no spaces. */
private val Char.isMark: Boolean
	get() = this in ",;{}()[]<>=+-*/&|!?:."

/** From where to where piece [index] of [line] is. */
internal fun Rope.span(line: Line, index: Int): LongRange =
	cut(line, index) until cut(line, index + 1)

/**
 * Which piece of [line] the place [offset] of the text is in: the one that begins there, where it is between two.
 */
internal fun Rope.pieceIn(line: Line, offset: Long): Int {
	val pieces = line.pieces

	if (pieces == 1)
		return 0

	// A cut is never after the stride it is the cut of, and less than a window before it.
	val index = ((offset - line.from) / STRIDE).coerceIn(0, pieces - 1L).toInt()

	return if (index + 1 < pieces && offset >= cut(line, index + 1))
		index + 1
	else
		index
}

/** The piece after [piece] in the text, where there is one. */
internal fun Rope.after(piece: Piece, line: Line = lineAt(piece.line)): Piece? =
	when {
		piece.index + 1 < line.pieces -> Piece(piece.line, piece.index + 1)
		piece.line + 1 < lines -> Piece(piece.line + 1, 0)
		else -> null
	}

/** The piece before [piece] in the text, where there is one. */
internal fun Rope.before(piece: Piece): Piece? =
	when {
		piece.index > 0 -> Piece(piece.line, piece.index - 1)
		piece.line > 0 -> Piece(piece.line - 1, lineAt(piece.line - 1).pieces - 1)
		else -> null
	}
