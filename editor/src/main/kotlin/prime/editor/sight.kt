package prime.editor

import androidx.compose.ui.graphics.isSpecified
import prime.decoration.Look
import prime.text.Selection

/*
 * What an event changed of what an editor draws, for that to be drawn ahead of the frame (prime.window's ahead.kt).
 *
 * The editor is painted from what is in sight (the pieces of the text laid out, where each is, the gutter beside
 * them), from what is selected, and from the caret. A letter typed, a character rubbed out or the caret moved along
 * its row leaves all of that as it was but for the rows of a piece or two; a line broken, a row that wraps onto
 * another, anything scrolled, leaves little of it as it was. Which of the two an event was is found by comparing
 * what was painted last with what would be painted now, piece by piece: where they are laid out alike, and differ
 * only in what a few rows hold, those rows are drawn ahead; anything else is a frame's to draw.
 */

/** A stretch of a piece, counted from the piece's start, that has something painted behind it or under it. */
private data class Stretch(
	val from: Int,
	val until: Int,
	val look: Look,
)

/**
 * All that is painted of one piece in sight, and where: two that are equal are painted the same, pixel for pixel.
 * A piece laid out is the same one for the same text shaped the same way ([Layouts]), and so is compared as itself;
 * every place is counted from the piece's start, so that a piece is equal to itself after text before it changed.
 */
private data class Strip(
	val top: Float,
	val bottom: Float,
	val left: Float,
	val laid: Laid,
	val painted: List<Stretch>,
	/** What of it is selected: past its end, where what is selected goes on after it. */
	val chosen: IntRange?,
	/** The caret, where it is lit and in this piece. */
	val caret: Caret?,
	/** Whether the band behind the caret's line is behind it. */
	val banded: Boolean,
	/** The number beside it, where it is its line's first piece and lines are numbered, and whether it is the caret's. */
	val number: Pair<Int, Boolean>?,
) {
	fun placedAs(other: Strip): Boolean =
		top == other.top && bottom == other.bottom && left == other.left
}

private val Look.paints: Boolean get() = background.isSpecified || underline != null

/** An editor as it is painted at one moment: all that its painting ([editor]) is made from. */
internal class Sight private constructor(
	private val gutter: Float,
	private val origin: Float,
	private val whole: Boolean,
	private val strips: List<Strip>,
) {
	/**
	 * Where, down what is seen, [now] is painted otherwise than this: from the top of the first piece that differs
	 * to the foot of the last. None where nothing differs; and none where more does than a few rows could put right:
	 * the two are not laid out alike (another piece is in sight, or one is elsewhere, or as tall as it was not), or
	 * what differs is over [most] tall.
	 */
	fun differing(now: Sight, most: Float): ClosedFloatingPointRange<Float>? {
		if (gutter != now.gutter || origin != now.origin || whole != now.whole ||
			strips.size != now.strips.size
		)
			return null

		val both = strips.zip(now.strips)

		if (both.any { (was, new) -> !was.placedAs(new) })
			return null

		val other = both.filter { (was, new) -> was != new }.map { it.first }

		if (other.isEmpty())
			return null

		val top = other.minOf { it.top }
		val bottom = other.maxOf { it.bottom }

		return (top..bottom).takeIf { bottom - top <= most }
	}

	companion object {
		/** What [view] shows now, painted with [chosen] selected and the caret at [caret], where it is lit. */
		fun of(view: View, chosen: Selection, caret: Caret?): Sight {
			val frame = view.frame()
			val head = view.text.lineOf(chosen.head)
			val holding = caret?.let(frame::holding)

			return Sight(
				frame.gutter,
				frame.origin,
				frame.whole,
				frame.shown.map { shown ->
					val block = shown.block
					val line = block.piece.line

					Strip(
						shown.top,
						shown.bottom,
						shown.left,
						block.laid,
						block.runs
							.filter { it.look.paints }
							.map { Stretch(it.from - block.from, it.until - block.from, it.look) },
						chosen
							.takeIf { !it.isEmpty && it.from <= block.until && it.until > block.from }
							?.let {
								maxOf(
									it.from,
									block.from,
								) - block.from..minOf(it.until, block.until + 1) - block.from
							},
						caret
							?.takeIf { shown === holding }
							?.let { Caret(it.offset - block.from, it.leaning) },
						view.band && chosen.isEmpty && line == head,
						(line to (line == head)).takeIf { view.numbers && block.piece.index == 0 },
					)
				},
			)
		}
	}
}
