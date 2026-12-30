package prime.editor

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.text.Paragraph
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.util.TreeSet
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import prime.decoration.Decorations
import prime.decoration.LineMark
import prime.decoration.Look
import prime.decoration.Note
import prime.decoration.Underline
import prime.text.Change
import prime.text.Rope
import prime.text.characterAfter
import prime.ui.Dims
import prime.ui.Space

/*
 * What of the text is in sight, and how far it is scrolled.
 *
 * Nothing here knows how tall the text is. How tall a piece is, is known only once it has been laid out, and a text
 * of a million lines is never laid out: so how far the text is scrolled is not a distance from its top but a place
 * in it, the piece at the top of what is seen and how far into that piece the top is ([anchor], [into]). The wheel
 * moves that through the pieces around it, which are laid out as it comes to them; a place far away is gone to by
 * making it the anchor, with nothing between laid out.
 *
 * The bar beside the text is therefore drawn from a guess: a place is taken to be as many rows down as there are
 * lines before it and as its characters before it would fill at so many a row. The guess never goes back as the
 * place goes forward, and it is right at both ends, which is all a bar needs; dragging the bar turns the guess
 * round, finding the place whose rows it asks for.
 *
 * Where rows are not broken, a row is a line and all of that is exact. What is guessed at then is how wide a line
 * of many pieces is: its pieces are set side by side from one of them whose place is taken from the line's length
 * ([Chain]), each as wide as it turns out, and only those in sight are laid out.
 */

/** A stretch of a piece, from [from] to [until] of the text, and how it looks: all that is said of it, as one look. */
internal class Run(
	val from: Long,
	val until: Long,
	val look: Look,
)

/**
 * What [looks], each said of a stretch, come to over what is from [from] to [until]: stretches that share nothing,
 * in the order of the text, each with the one look that the looks said of it make, a later one over an earlier
 * ([Look.over]). What nothing is said of is in none of them.
 */
internal fun resolved(
	from: Long,
	until: Long,
	looks: List<Triple<Long, Long, Look>>,
): List<Run> {
	if (looks.isEmpty())
		return emptyList()

	require(until - from <= Int.MAX_VALUE) { "$from..$until is more than a piece of a text" }

	// Where each look begins and ends, in the order of the text: those said of a place are the ones begun and not
	// ended. A place is kept as how far into the stretch it is, which is what orders them.
	val edges = ArrayList<Long>(looks.size * 2)

	looks.forEachIndexed { index, (start, end, _) ->
		val begun = maxOf(start, from)
		val ended = minOf(end, until)

		if (ended > begun) {
			edges += begun - from shl 32 or (index.toLong() shl 1) or 1L
			edges += ended - from shl 32 or (index.toLong() shl 1)
		}
	}
	edges.sort()

	val said = TreeSet<Int>()
	val runs = ArrayList<Run>()
	var at = 0

	while (at < edges.size) {
		val place = from + (edges[at] shr 32)

		while (at < edges.size && from + (edges[at] shr 32) == place) {
			val index = (edges[at] and 0xFFFFFFFFL).toInt() shr 1

			if (edges[at] and 1L == 1L)
				said += index
			else
				said -= index
			at++
		}
		if (at < edges.size && said.isNotEmpty()) {
			val look = said.fold(Look.None) { under, index -> looks[index].third.over(under) }
			val last = runs.lastOrNull()

			// What goes on looking the same is one stretch.
			if (last != null && last.until == place && last.look == look)
				runs[runs.size - 1] = Run(last.from, from + (edges[at] shr 32), look)
			else if (look != Look.None)
				runs += Run(place, from + (edges[at] shr 32), look)
		}
	}

	return runs
}

/** What a look paints behind text, where it paints anything; and the line it draws under text, in which colour. */
private val Look.ground: Color? get() = background.takeIf { it.isSpecified }

private val Look.line: Pair<Underline, Color>? get() = underline?.to(color)

/** A piece as it is drawn: its text laid out, and what is painted onto it, each at places of the whole text. */
internal class Block(
	val piece: Piece,
	val from: Long,
	val until: Long,
	/** Whether it is the last piece of its line, and whether that line ends with a line feed. */
	val ends: Boolean,
	val fed: Boolean,
	val laid: Laid,
	/** How each stretch of it looks that looks any way of its own. */
	val runs: List<Run>,
	val notes: List<Note>,
) {
	/** A place of the piece, as the text counts it. */
	fun told(caret: Within): Caret =
		Caret(
			from + caret.offset,
			// The end of a piece that the line goes on after is where the next piece begins, on another row.
			caret.leaning || (from + caret.offset == until && !ends && until > from),
		)

	/**
	 * How far into the piece [place] of the text is: just before it or just past it, from outside it, which is what
	 * a stretch that begins before the piece or goes on after it is to the piece. A piece is a string, so this is
	 * counted as a string counts.
	 */
	fun into(place: Long): Int = (place - from).coerceIn(-1, until - from + 1).toInt()

	/** A place of the text that is in the piece, as the piece counts it. */
	fun within(caret: Caret): Within = Within(into(caret.offset), caret.leaning)

	/** What is painted behind the text and under it, where in the piece's own layout: made when first drawn. */
	val backs: List<Painted> by lazy(LazyThreadSafetyMode.NONE) {
		painted(Look::ground) { boxes(it.from, it.until) }
	}

	val unders: List<Painted> by lazy(LazyThreadSafetyMode.NONE) {
		painted(Look::line) { laid.boxes(into(it.from), into(it.until)) }
	}

	/**
	 * The runs that have something to paint ([part] of their look, where it is any), those side by side that paint
	 * the same made one, each with the boxes it is painted in.
	 */
	private fun painted(part: (Look) -> Any?, boxes: (Run) -> List<Rect>): List<Painted> {
		val found = ArrayList<Run>()

		for (run in runs) {
			val painted = part(run.look) ?: continue
			val last = found.lastOrNull()

			if (last != null && last.until == run.from && part(last.look) == painted)
				found[found.size - 1] = Run(last.from, run.until, last.look)
			else
				found += run
		}

		return found.map { Painted(it.look, boxes(it)) }
	}

	/**
	 * The boxes of what is from [start] to [end] of the text, in the piece's own layout, and one more, a space
	 * wide, for the line's end where the stretch goes on past it.
	 */
	fun boxes(start: Long, end: Long): List<Rect> =
		laid.boxes(into(start), into(end)).let {
			if (fed && end > until && start <= until)
				it + feed()
			else
				it
		}

	private fun feed(): Rect {
		val line = laid.height / laid.rows
		val at = laid.ended
		val wide = line * FEED

		return if (laid.reversed)
			Rect(at - wide, laid.height - line, at, laid.height)
		else
			Rect(at, laid.height - line, at + wide, laid.height)
	}

	private companion object {
		/** How wide the box that stands for a line's end is, in heights of a row. */
		const val FEED = 0.36f
	}
}

/** Something painted in [look], in these [boxes]. */
internal class Painted(
	val look: Look,
	val boxes: List<Rect>,
)

/** A piece in sight: where its top is down what is seen, and where its left is from where text begins. */
internal class Shown(
	val block: Block,
	val top: Float,
	val left: Float,
) {
	val bottom: Float get() = top + block.laid.height
}

/** A line in sight: where its rows in sight begin and end, and whether its first row is among them. */
internal class Row(
	val line: Int,
	val top: Float,
	var bottom: Float,
	val first: Boolean,
)

/** All that is in sight, as it is drawn: the pieces, in the order of the text, and the lines they are of. */
internal class Frame(
	val shown: List<Shown>,
	val rows: List<Row>,
	/** Whether that is the whole text, top to bottom: there is nothing to scroll to. */
	val whole: Boolean,
	/** How wide the gutter is, and where across what is seen text begins. */
	val gutter: Float,
	val origin: Float,
) {
	/** The piece in sight that [caret] is drawn in. */
	fun holding(caret: Caret): Shown? {
		val at = shown.indexOfFirst { caret.offset in it.block.from..it.block.until }
		val next = shown.getOrNull(at + 1)

		return when {
			at < 0 -> null
			// Between two pieces of a line: the end of the one, or the start of the other.
			!caret.leaning && next != null && next.block.from == caret.offset -> next
			else -> shown[at]
		}
	}
}

/**
 * A line's number laid out, how wide it is and how far down its baseline: asked of what laid it out once, and not
 * each time the gutter is painted.
 */
internal class Numbered(
	val words: Paragraph,
) {
	val wide: Float = words.maxIntrinsicWidth
	val baseline: Float = words.firstBaseline
}

/** Where a long line's pieces are set from, where rows are not broken: piece [index] is [x] from the line's start. */
private class Chain(
	val index: Int,
	val x: Double,
)

/** What the pointer rests on that has something to say: [text], said of what is from [from] to [until]. */
internal data class Said(
	val text: String,
	val from: Long,
	val until: Long,
)

/** The room kept around the text, in pixels. */
internal class Insets(
	density: Density,
	/** Whether the text is shown whole, with no bar ever under it to keep room for. */
	snug: Boolean = false,
) {
	/** Above the first line, under the last (where a bar may be), before the text, and after it (where a bar is). */
	val top = with(density) { Space.s.roundToPx().toFloat() }
	val under =
		with(density) {
			(
				if (snug)
					Space.s
				else
					Space.s + Dims.scrollbarRoom
			).roundToPx().toFloat()
		}
	val start = with(density) { Space.m.roundToPx().toFloat() }
	val end = with(density) { (Dims.scrollbarRoom + Space.xxs).roundToPx().toFloat() }
	val bar = with(density) { Dims.scrollbarRoom.roundToPx().toFloat() }

	/** In the gutter: before a line's number, between it and the mark beside the line, and how wide that mark is. */
	val before = with(density) { Space.m.roundToPx().toFloat() }
	val between = with(density) { Space.s.roundToPx().toFloat() }
	val mark = with(density) { MARK.roundToPx().toFloat() }
	val beside = with(density) { Space.s.roundToPx().toFloat() }

	private companion object {
		val MARK = 3.dp
	}
}

/** How an editor's text is seen: [editing]'s, in the room and with the options the composable says it has. */
internal class View(
	private val editing: Editing,
) {
	/** Counted up whenever what is seen may be another: what draws it reads this, and is drawn again. */
	var seen by mutableIntStateOf(0)
		private set

	lateinit var layouts: Layouts
		private set
	lateinit var insets: Insets
		private set

	val setting: Setting get() = layouts.setting
	private val line: Float get() = setting.line
	val text: Rope get() = editing.rope
	private val rope: Rope get() = editing.rope

	/** Whether rows are broken at the width of what is seen; and what else the composable says of how it is shown. */
	var wrap = true
		private set
	var numbers = false
		private set
	var band = false
		private set

	/** Whether the text is shown whole, as tall as it is: said before the room is first said, and not changed. */
	var snug = false

	/** Whether there are marks beside any lines, and so room for them in the gutter. */
	var marked = false
		private set

	/** How large what the text is seen in is. */
	var width = 0f
		private set
	var height = 0f
		private set

	/** The piece at the top of what is seen (the line, where rows are not broken), and how far into it the top is. */
	private var anchor = Piece.First
	private var into = 0f

	/** How far the text is scrolled sideways, where rows are not broken, and the widest row seen since the text changed. */
	private var across = 0.0
	private var widest = 0.0
	private val runs = HashMap<Int, Chain>()

	/** The pieces and the lines made ready since the text, what is drawn onto it, or the room last changed. */
	private val blocks = HashMap<Piece, Block>()
	private val lines = HashMap<Int, Line>()
	private val numbered = HashMap<Int, Numbered>()
	private var made: Frame? = null
	private var madeAt = -1

	/** What a tip is shown of, while the pointer rests on it. */
	var tip: Pair<Said, Offset>? by mutableStateOf(null)

	/** What is seen is another. */
	fun changed() {
		seen++
	}

	/** How wide the gutter is: a line's number, where numbers are shown, and the marks beside lines, where there are any. */
	private val gutter: Float
		get() =
			when {
				numbers ->
					ceil(
						insets.before + maxOf(rope.lines.toString().length, 2) * setting.digit +
							insets.between + (if (marked) insets.mark else 0f) + insets.between / 2,
					)
				marked -> insets.mark + insets.between
				else -> 0f
			}

	/** The marks beside the lines from [line] to [until]. */
	fun marks(line: Int, until: Int): List<LineMark> = editing.decorations.marks(line, until)

	/** Where across what is seen the text begins, and how wide its rows may be. */
	private val origin: Float
		get() =
			gutter.let {
				if (it > 0f)
					it + insets.beside
				else
					insets.start
			}

	private val room: Float get() = (width - origin).coerceAtLeast(1f)

	private val breadth: Int?
		get() =
			if (wrap)
				floor(room - insets.end).toInt().coerceAtLeast((4 * setting.space).toInt())
			else
				null

	private var breadthMade: Int? = null

	/**
	 * The room the composable has for the text, and how it is to be shown. What was laid out for another room
	 * is not used again; the text at the top stays at the top.
	 */
	fun room(
		setting: Setting,
		options: EditorOptions,
		marked: Boolean,
		width: Float,
		height: Float,
	) {
		val first = !::layouts.isInitialized
		val restyled = first || layouts.setting !== setting
		val rewrapped = wrap != options.wrap
		val resized = this.width != width || this.height != height
		val regutted = numbers != options.lineNumbers || this.marked != marked

		if (!restyled && !rewrapped && !resized && !regutted && band == options.currentLine)
			return

		// How far into the piece at the top the top is, as a share of the piece: kept, whatever the piece's
		// height comes to be.
		val share =
			if (first || height <= 0f || into <= 0f)
				0f
			else
				into / tall(anchor)

		if (restyled) {
			layouts = Layouts(setting)
			insets = Insets(setting.density, snug)
			numbered.clear()
			runs.clear()
			widest = 0.0
		}
		if (rewrapped) {
			anchor = Piece(anchor.line, 0)
			across = 0.0
			widest = 0.0
			runs.clear()
		}
		wrap = options.wrap
		numbers = options.lineNumbers
		band = options.currentLine
		this.marked = marked
		this.width = width
		this.height = height
		blocks.clear()
		if (first)
			into = -insets.top
		else if (into > 0f && !rewrapped)
			into = share * tall(anchor)
		else if (rewrapped)
			into = if (anchor == Piece.First) -insets.top else 0f
		changed()
	}

	/** What is drawn onto the text is other than it was. */
	fun redecorated() {
		blocks.clear()
		changed()
	}

	/** The text is another document: seen from its top, until its caret is scrolled to. */
	fun opened() {
		anchor = Piece.First
		into = -insets.top
		across = 0.0
		widest = 0.0
		runs.clear()
		forgotten()
	}

	/** The text is another, of which nothing is known from the one before: what was seen from stays, as near as may be. */
	fun replaced() {
		anchor = Piece(anchor.line.coerceAtMost(rope.lines - 1), 0)
		widest = 0.0
		runs.clear()
		forgotten()
	}

	private fun forgotten() {
		blocks.clear()
		lines.clear()
		changed()
	}

	/**
	 * The text was [before] and [change] has been made to it: what is at the top of what is seen stays there,
	 * wherever in the text it now is.
	 */
	fun changed(before: Rope, change: Change) {
		val held = before.lineAt(anchor.line.coerceAtMost(before.lines - 1))
		val top =
			change.moved(before.cut(held, anchor.index.coerceAtMost(held.pieces - 1)))
		val first = before.lineOf(change.from)
		val grown = rope.lines - before.lines

		// The long lines after the change are other lines by number.
		if (runs.isNotEmpty() && grown != 0) {
			val moved = runs.entries.filter { it.key > first }.map { it.key to it.value }

			moved.forEach { runs.remove(it.first) }
			moved.forEach { (line, run) ->
				if (line + grown > first)
					runs[line + grown] = run
			}
		}
		// How wide the widest row is, is found again from the rows in sight: the widest may be the one that changed.
		widest = 0.0
		forgotten()
		anchor =
			rope.lineOf(top).let { line ->
				Piece(
					line,
					if (wrap)
						rope.pieceIn(line(line), top)
					else
						0,
				)
			}
	}

	private fun line(index: Int): Line = lines.getOrPut(index) { rope.lineAt(index) }

	/**
	 * What of [runs] shapes the text of the piece from [from] to [until], at places counted from the piece's start:
	 * the same for any two pieces whose text comes out the same, whatever else is said of them.
	 */
	private fun shapes(runs: List<Run>, from: Long, until: Long): List<Shape> {
		val shapes = ArrayList<Shape>()

		for (run in runs) {
			val look = run.look

			// The runs are of the piece ([resolved]), and so within it.
			val shape =
				Shape(
					(run.from - from).toInt(),
					(minOf(run.until, until) - from).toInt(),
					look.color,
					look.weight,
					look.italic == true,
					look.struck == true,
				)

			val last = shapes.lastOrNull()

			if (shape.until <= shape.from || !shape.shapes)
				continue
			if (last != null && last.until == shape.from &&
				last.copy(until = shape.until) == shape.copy(from = last.from)
			)
				shapes[shapes.size - 1] = last.copy(until = shape.until)
			else
				shapes += shape
		}

		return shapes
	}

	/** The piece [piece], made ready to draw. */
	private fun block(piece: Piece): Block {
		if (breadthMade != breadth) {
			breadthMade = breadth
			blocks.clear()
		}

		return blocks.getOrPut(piece) {
			val line = line(piece.line)
			val from = rope.cut(line, piece.index)
			val until = rope.cut(line, piece.index + 1)
			val ends = piece.index == line.pieces - 1
			val onto = editing.decorations
			val plain = onto === Decorations.None
			val notes =
				if (plain)
					emptyList()
				else
					onto.notes(from, until)

			// A hint between two pieces of a line is the later one's.
			val hints =
				if (plain)
					emptyList()
				else
					onto
						.inlays(from, until)
						.filter { it.at >= from && (it.at < until || (ends && it.at == until)) }
						.sortedBy { it.at }
						.map { Hint((it.at - from).toInt(), it.text, it.look, it.tip) }

			// A note's look is over the looks of what it is about, as a look said after them would be.
			val runs =
				if (plain)
					emptyList()
				else
					resolved(
						from,
						// What is said of a line's end is said of the piece that ends with it.
						if (ends)
							until + 1
						else
							until,
						onto.styled(from, until + 1).map { Triple(it.from, it.until, it.look) } +
							notes.map { Triple(it.from, it.until, it.look) },
					)

			Block(
				piece,
				from,
				until,
				ends,
				fed = ends && until < rope.length,
				layouts.of(
					Matter(rope.slice(from, until), shapes(runs, from, until), hints, breadth),
				),
				runs,
				notes,
			)
		}
	}

	/** What is scrolled down through: pieces, or lines where rows are not broken, each so tall. */
	private fun tall(piece: Piece): Float =
		if (wrap)
			block(piece).laid.height
		else
			line

	/**
	 * How tall the whole text is in the width it has, with the room kept above and under it: every piece of it made
	 * ready, which is for a text short enough to be seen whole.
	 */
	fun whole(): Float =
		insets.top + insets.under +
			generateSequence(
				Piece.First,
			) { below(it) }.fold(0f) { sum, piece -> sum + tall(piece) }

	private fun below(piece: Piece): Piece? =
		when {
			wrap -> rope.after(piece, line(piece.line))
			piece.line + 1 < rope.lines -> Piece(piece.line + 1, 0)
			else -> null
		}

	private fun above(piece: Piece): Piece? =
		when {
			wrap -> rope.before(piece)
			piece.line > 0 -> Piece(piece.line - 1, 0)
			else -> null
		}

	private val last: Piece
		get() =
			Piece(
				rope.lines - 1,
				if (wrap)
					line(rope.lines - 1).pieces - 1
				else
					0,
			)

	/**
	 * The anchor made the piece the top of what is seen is in, where [into] says it is in one before or after;
	 * and the top no higher than the room above the first line. How much higher it was asked to be.
	 */
	private fun settle(): Float {
		var cut = 0f

		if (anchor.line >= rope.lines)
			anchor = last
		while (into < 0f) {
			val before = above(anchor) ?: break

			anchor = before
			into += tall(before)
		}
		if (into < -insets.top && above(anchor) == null) {
			cut = -insets.top - into
			into = -insets.top
		}
		while (true) {
			val tall = tall(anchor)

			if (into < tall)
				break

			val after = below(anchor) ?: break

			into -= tall
			anchor = after
		}

		return cut
	}

	/** How far the last building of what is seen pulled it back from past the text's end. */
	private var pulled = 0f

	/** What is in sight now. */
	fun frame(): Frame {
		val at = seen

		made?.takeIf { madeAt == at }?.let { return it }

		return built().also {
			made = it
			madeAt = at
		}
	}

	private fun built(): Frame {
		pulled = 0f

		while (true) {
			settle()

			val shown = ArrayList<Shown>()
			val rows = ArrayList<Row>()
			var piece = anchor
			var y = -into
			var ended: Boolean

			while (true) {
				y = placed(piece, y, shown, rows)

				val next = below(piece)

				ended = next == null
				if (next == null || y >= height)
					break
				piece = next
			}

			val begun = anchor == Piece.First && into <= -insets.top
			val short = height - insets.under - y

			// Scrolled past the end: back to where the last row stands at the foot.
			if (ended && short > 0.5f && !begun) {
				into -= short
				pulled += short
				continue
			}
			if (!wrap) {
				// Scrolled further across than the widest row now in sight reaches: back to where that ends.
				val most = (extent - room).coerceAtLeast(0.0)

				if (across > most) {
					across = most
					continue
				}
				runs.keys.retainAll(rows.mapTo(HashSet()) { it.line })
			}

			return Frame(shown, rows, begun && ended && short >= 0f, gutter, origin)
		}
	}

	/** [piece] put at [y] down what is seen, with the rest of its row where rows are not broken: where it ends. */
	private fun placed(
		piece: Piece,
		y: Float,
		shown: MutableList<Shown>,
		rows: MutableList<Row>,
	): Float {
		if (wrap) {
			val block = block(piece)
			val bottom = y + block.laid.height

			shown += Shown(block, y, 0f)
			if (rows.lastOrNull()?.line == piece.line)
				rows.last().bottom = bottom
			else
				rows += Row(piece.line, y, bottom, piece.index == 0)

			return bottom
		}

		val line = line(piece.line)

		if (line.pieces == 1) {
			val block = block(piece)

			widest = maxOf(widest, block.laid.width.toDouble())
			shown += Shown(block, y, (-across).toFloat())
		} else {
			run(line, across - origin, across + room).forEach { (block, x) ->
				shown += Shown(block, y, (x - across).toFloat())
			}
		}
		rows += Row(piece.line, y, y + this.line, true)

		return y + this.line
	}

	/**
	 * The pieces of [line], a long one, that are between [from] and [until] across its row, and where each begins:
	 * set side by side from the piece the line was last seen from, or, where that is far from here, from the piece
	 * that the line's length says is here.
	 */
	private fun run(line: Line, from: Double, until: Double): List<Pair<Block, Double>> {
		val advance = layouts.advance
		val far = FAR * STRIDE * advance
		val kept = runs[line.index]?.takeIf { it.index < line.pieces && abs(from - it.x) < far }
		var index: Int
		var x: Double

		if (kept != null) {
			index = kept.index
			x = kept.x
		} else {
			index =
				rope.pieceIn(line, line.from + (from / advance).toLong().coerceIn(0, line.length))
			x = (rope.cut(line, index) - line.from).toDouble() * advance
		}
		while (index > 0 && x > from) {
			index--
			x -= block(Piece(line.index, index)).laid.width
		}
		// The line begins where lines begin, however wide its pieces turned out.
		if (index == 0)
			x = 0.0

		val found = ArrayList<Pair<Block, Double>>()

		while (index < line.pieces && x <= until) {
			val block = block(Piece(line.index, index))
			val wide = block.laid.width

			if (x + wide >= from) {
				if (found.isEmpty())
					runs[line.index] = Chain(index, x)
				found += block to x
			}
			x += wide
			index++
		}
		// As wide as it is, where its end is in sight; as its length says, where it is not.
		widest =
			maxOf(
				widest,
				if (index == line.pieces)
					x
				else
					x + (line.until - rope.cut(line, index)) * advance,
			)

		return found
	}

	/** How far from its line's start piece [index] of [line], a long one, begins, where rows are not broken. */
	private fun left(line: Line, index: Int): Double {
		val kept =
			runs[line.index]?.takeIf {
				it.index < line.pieces &&
					abs(index - it.index) <= FAR
			}
		var at = kept?.index ?: index
		var x = kept?.x ?: ((rope.cut(line, index) - line.from).toDouble() * layouts.advance)

		while (at < index) {
			x += block(Piece(line.index, at)).laid.width
			at++
		}
		while (at > index) {
			at--
			x -= block(Piece(line.index, at)).laid.width
		}
		if (index == 0)
			x = 0.0
		// Whoever asks is about to look there: the line is seen from here next.
		if (kept == null)
			runs[line.index] = Chain(index, x)

		return x
	}

	/** Where a caret is: the piece it is in, which row of it, and how far across from where text begins. */
	private class Spot(
		val block: Block,
		val row: Int,
		val x: Double,
	)

	private fun spot(caret: Caret): Spot {
		val offset = caret.offset.coerceIn(0, rope.length)
		val line = line(rope.lineOf(offset))
		var index = rope.pieceIn(line, offset)

		if (caret.leaning && index > 0 && offset == rope.cut(line, index))
			index--

		val block = block(Piece(line.index, index))
		val within = block.within(Caret(offset, caret.leaning))
		val left =
			if (wrap || line.pieces == 1)
				0.0
			else
				left(line, index)

		return Spot(block, block.laid.row(within), left + block.laid.across(within))
	}

	/** How far across from where text begins [caret] is. */
	fun across(caret: Caret): Double = spot(caret).x

	/** The place [x] across the row of [line], where rows are not broken. */
	private fun at(line: Line, x: Double): Caret {
		if (line.pieces == 1)
			return block(Piece(line.index, 0)).let { it.told(it.laid.at(x.toFloat(), 0)) }

		val (block, left) =
			run(line, x, x).firstOrNull()
				?: Piece(line.index, line.pieces - 1).let { block(it) to left(line, it.index) }

		return block.told(block.laid.at((x - left).toFloat(), 0))
	}

	/**
	 * Where [caret] comes to [by] rows down (up, where less than none), keeping [x] across: the last row or the
	 * first, where there are not so many. Null where there is no row that way at all.
	 */
	fun stepped(caret: Caret, by: Int, x: Double): Caret? {
		val spot = spot(caret)
		val from = spot.block.piece

		if (!wrap) {
			val to = (from.line + by).coerceIn(0, rope.lines - 1)

			return if (to == from.line)
				null
			else
				at(line(to), x)
		}

		var block = spot.block
		var row = spot.row
		var left = abs(by)

		while (left > 0)
			if (by > 0) {
				val more = block.laid.rows - 1 - row

				if (left <= more) {
					row += left
					break
				}

				val next = below(block.piece)

				if (next == null) {
					row = block.laid.rows - 1
					break
				}
				left -= more + 1
				block = block(next)
				row = 0
			} else {
				if (left <= row) {
					row -= left
					break
				}

				val next = above(block.piece)

				if (next == null) {
					row = 0
					break
				}
				left -= row + 1
				block = block(next)
				row = block.laid.rows - 1
			}

		return if (block === spot.block && row == spot.row)
			null
		else
			block.told(block.laid.at(x.toFloat(), row))
	}

	/** The start of the row [caret] is in, or its end. */
	fun edge(caret: Caret, end: Boolean): Caret {
		val spot = spot(caret)
		val block = spot.block

		if (!wrap)
			return line(block.piece.line).let { Caret(if (end) it.until else it.from) }

		return block.told(
			if (end)
				block.laid.end(spot.row)
			else
				block.laid.start(spot.row),
		)
	}

	/** How many rows a page is: those that fit, less one. */
	val page: Int get() = ((height / line).toInt() - 1).coerceAtLeast(1)

	/** The place in the text drawn nearest [pointer], which is counted from the corner of what the text is seen in. */
	fun at(pointer: Offset): Caret {
		val frame = frame()
		val x = pointer.x - frame.origin

		if (!wrap)
			return (frame.rows.lastOrNull { it.top <= pointer.y } ?: frame.rows.firstOrNull())
				?.let { at(line(it.line), x + across) }
				?: Caret(0)

		val within =
			frame.shown.lastOrNull { it.top <= pointer.y }
				?: frame.shown.firstOrNull()
				?: return Caret(0)

		return within.block.told(
			within.block.laid.at(x, floor((pointer.y - within.top) / line).toInt()),
		)
	}

	/** What the pointer at [pointer] rests on that has something to say. */
	fun said(pointer: Offset): Said? {
		val frame = frame()
		val x = pointer.x - frame.origin

		if (pointer.x < frame.gutter)
			return null

		for (shown in frame.shown) {
			val laid = shown.block.laid
			val from = shown.block.from
			val within = Offset(x - shown.left, pointer.y - shown.top)

			if (within.y < 0f || within.y >= laid.height || within.x < 0f)
				continue
			for (chip in laid.chips)
				if (laid.gap(chip)?.contains(within) == true)
					return chip.hint.tip?.let { Said(it, from + chip.hint.at, from + chip.hint.at) }

			val at = from + (laid.under(within.x, floor(within.y / line).toInt()) ?: continue)
			val notes =
				shown.block.notes.filter {
					at >= it.from && at < it.until &&
						it.text.isNotEmpty()
				}

			return if (notes.isEmpty())
				null
			else
				Said(
					notes.map { it.text }.distinct().joinToString("\n"),
					notes.maxOf { it.from },
					notes.minOf { it.until },
				)
		}

		return null
	}

	/** The place of the character drawn under [pointer]: none, where it is on none (past a row's end, beside the text). */
	fun over(pointer: Offset): Long? {
		val frame = frame()
		val x = pointer.x - frame.origin

		if (pointer.x < frame.gutter || barred(pointer))
			return null

		return frame.shown.firstNotNullOfOrNull { shown ->
			val within = Offset(x - shown.left, pointer.y - shown.top)

			if (within.y < 0f || within.y >= shown.block.laid.height || within.x < 0f)
				null
			else
				shown.block.laid
					.under(within.x, floor(within.y / line).toInt())
					?.let { shown.block.from + it }
		}
	}

	/** Whether [pointer] is on a bar. */
	fun barred(pointer: Offset): Boolean =
		(tall && pointer.x >= width - insets.bar) || (wide && pointer.y >= height - insets.bar)

	/**
	 * Scrolled so that [caret] is in sight: by as little as does it, or, [settled], so that it is a third of the
	 * way down what is seen, where it was not in sight.
	 */
	fun reveal(caret: Caret, settled: Boolean = false) {
		if (height <= 0f)
			return

		val spot = spot(caret)
		val piece =
			if (wrap)
				spot.block.piece
			else
				Piece(spot.block.piece.line, 0)
		val above = spot.row * line
		val below = above + line
		// Where the piece is down what is seen, where it is not above it or far below.
		var top = Float.NaN

		settle()
		if (piece >= anchor) {
			var y = -into
			var at: Piece? = anchor

			while (at != null && at != piece && y < height) {
				y += tall(at)
				at = below(at)
			}
			if (at == piece)
				top = y
		}

		val sighted = !top.isNaN() && top + above >= 0f && top + below + insets.under <= height

		if (!sighted) {
			val before = (top.isNaN() && piece < anchor) || (!top.isNaN() && top + above < 0f)

			anchor = piece
			into =
				when {
					settled -> above - height / 3
					before -> above
					else -> below + insets.under - height
				}
			if (into <= 0f && above(anchor) == null && !settled)
				into = -insets.top
			settle()
		}
		if (!wrap) {
			val beside = 2 * setting.space

			widest = maxOf(widest, spot.x)
			if (spot.x - beside < across)
				across = (spot.x - beside).coerceAtLeast(0.0)
			else if (spot.x + beside + insets.end > across + room)
				across = spot.x + beside + insets.end - room
		}
		changed()
	}

	/** Scrolled [by] pixels down (up, where less than none): how far it went, which is less at either end. */
	fun scroll(by: Float): Float {
		if (by == 0f || height <= 0f)
			return 0f
		// Further than is worth walking: gone to, by where the bar would be.
		if (abs(by) > LEAP * height) {
			leap(rows(top()) + by / line)

			return by
		}
		into += by

		val cut = settle()

		changed()
		frame()

		return by + cut - pulled
	}

	/** Scrolled [count] of [of] down the text (up it, where less than none). */
	fun paged(count: Int, of: Extent) {
		val rows = (height / line).toInt()

		scroll(
			count * line *
				when (of) {
					Extent.Row -> 1
					Extent.HalfPage -> (rows / 2).coerceAtLeast(1)
					Extent.Page -> page
				},
		)
	}

	/**
	 * Scrolled so that [line] of the text, the first being 0, is at the top, the middle or the foot of what is
	 * seen, as near as the text's ends allow.
	 */
	fun bring(line: Int, to: Edge) {
		if (height <= 0f)
			return

		val at = line.coerceIn(0, rope.lines - 1)
		val pieces =
			if (wrap)
				line(at).pieces
			else
				1
		val tall = (0 until pieces).sumOf { tall(Piece(at, it)).toDouble() }.toFloat()

		anchor = Piece(at, 0)
		into =
			when (to) {
				Edge.Top -> 0f
				Edge.Centre -> floor((tall - height) / 2)
				Edge.Bottom -> tall + insets.under - height
			}
		settle()
		// The first line at the top has the room over it that it has when nothing is scrolled.
		if (anchor == Piece.First && into <= 0f)
			into = -insets.top
		changed()
	}

	/**
	 * The lines of the text in sight, the first being 0: those seen whole, or the one seen in part where none is
	 * seen whole. None, where nothing is seen.
	 */
	fun inSight(): IntRange? {
		val rows = frame().rows

		if (rows.isEmpty())
			return null

		val whole = rows.filter { it.first && it.top >= -0.5f && it.bottom <= height + 0.5f }

		return if (whole.isEmpty())
			rows.first().line..rows.first().line
		else
			whole.first().line..whole.last().line
	}

	/** Scrolled [by] pixels sideways: how far it went. */
	fun slide(by: Float): Float {
		if (wrap || by == 0f)
			return 0f

		val was = across

		across = (across + by).coerceIn(0.0, (extent - room).coerceAtLeast(0.0))
		changed()

		return (across - was).toFloat()
	}

	/** How wide what scrolls sideways is: the widest row seen since the text changed, and the room beside it. */
	private val extent: Double get() = widest + insets.end + 2 * setting.space

	/** Whether there is more of the text than is in sight, down it and across it: whether there is a bar. */
	val tall: Boolean get() = height > 0f && !frame().whole
	val wide: Boolean get() = !wrap && width > 0f && frame().let { extent > room }

	/** About how many characters a row holds, where rows are broken. */
	private val held: Double
		get() = (breadth ?: 0).toDouble().div(layouts.advance).coerceAtLeast(1.0)

	/** About how many rows down a place [offset] into the text, in line [line], is: see the head of this file. */
	private fun rows(offset: Double, line: Int): Double =
		if (wrap)
			line + offset / held
		else
			line.toDouble()

	private fun rows(place: Pair<Int, Double>): Double = rows(place.second, place.first)

	private val all: Double get() = rows(rope.length.toDouble(), rope.lines - 1) + 1

	/** The place at the top of what is seen: its line, and where in the text it is, or how far down its row. */
	private fun top(): Pair<Int, Double> {
		settle()

		if (!wrap)
			return anchor.line to 0.0

		val block = block(anchor)
		val share = (into / block.laid.height).coerceIn(0f, 1f)

		return anchor.line to block.from + share.toDouble() * (block.until - block.from)
	}

	/** How far down the text what is seen is, from 0 at its top to 1 at its end. */
	private fun share(): Double {
		val frame = frame()
		val foot = frame.shown.lastOrNull() ?: return 0.0
		val block = foot.block
		val sighted = ((height - insets.under - foot.top) / block.laid.height).coerceIn(0f, 1f)
		val before =
			(
				rows(top()) +
					if (wrap)
						0f
					else
						(into / line).coerceIn(0f, 1f)
			).coerceAtLeast(0.0)

		val after =
			all - 1 -
				if (wrap)
					rows(block.from + sighted.toDouble() * (block.until - block.from), block.piece.line)
				else
					block.piece.line.toDouble()

		return when {
			into <= -insets.top && anchor == Piece.First -> 0.0
			before + after <= 0.0 -> 1.0
			else -> (before / (before + after.coerceAtLeast(0.0))).coerceIn(0.0, 1.0)
		}
	}

	/** The text and the room [sighted] was last counted for, and what it came to. */
	private var counted: Triple<Rope, Float, Float>? = null
	private var sight = 0.0

	/**
	 * About how many rows what is seen holds, as rows are guessed at ([rows]): counted from what is in sight, once
	 * for each text and room. A guessed row is not a real one (a row broken between words holds less than it could,
	 * and a short line is a whole row), so a text a little taller than its room may be guessed to fit it: held
	 * against the room's real rows, there would then be nowhere for the bar to scroll to but the end.
	 */
	private fun sighted(): Double {
		val now = Triple(rope, width, height)

		if (counted != now) {
			val shown = frame().shown
			val head = shown.firstOrNull()
			val foot = shown.lastOrNull()
			val real =
				if (head == null || foot == null)
					0f
				else
					(foot.top + foot.block.laid.height - head.top) / line

			val guessed =
				if (head == null || foot == null)
					0.0
				else
					rows(foot.block.until.toDouble(), foot.block.piece.line) -
						rows(head.block.from.toDouble(), head.block.piece.line) + 1

			sight =
				(height / line) *
				if (real > 0f && guessed > 0.0)
					(guessed / real).coerceIn(1 / SKEW, SKEW)
				else
					1.0
			counted = now
		}

		return sight
	}

	/** Scrolled to where about [rows] rows are above what is seen. */
	private fun leap(rows: Double) {
		val most = (all - sighted()).coerceAtLeast(0.0)

		when {
			rows <= 0.0 -> {
				anchor = Piece.First
				into = -insets.top
			}
			rows >= most -> {
				anchor = last
				into = tall(anchor) + insets.under - height
			}
			else -> {
				// The last line that begins no further down than that.
				var low = 0
				var high = rope.lines - 1

				while (low < high) {
					val middle = (low + high + 1) ushr 1

					if (rows(rope.lineStart(middle).toDouble(), middle) <= rows)
						low = middle
					else
						high = middle - 1
				}

				val line = line(low)

				if (wrap) {
					val offset =
						((rows - low) * held).toLong().coerceIn(line.from, line.until)
					val index = rope.pieceIn(line, offset)
					val block = block(Piece(low, index))
					val share =
						(offset - block.from).toFloat() / (block.until - block.from).coerceAtLeast(1)

					anchor = block.piece
					into = floor(share * block.laid.rows) * this.line
				} else {
					anchor = Piece(low, 0)
					into = floor((rows - low).coerceIn(0.0, 1.0) * this.line).toFloat()
				}
			}
		}
		settle()
		changed()
	}

	/** The wheel's, and the bars': each scrolls one way, and says how far it went. */
	val down = ScrollableState(::scroll)
	val sideways = ScrollableState(::slide)

	val beside: ScrollbarAdapter =
		object : ScrollbarAdapter {
			override val contentSize: Double
				get() =
					if (tall)
						maxOf(all * line + insets.top + insets.under, height + line.toDouble())
					else
						height.toDouble()

			override val viewportSize: Double get() = height.toDouble()

			// Where the bar last put the text is where the bar is told it is, until something else moves it: the bar
			// adds each movement of a drag to where it is told it is, and a guess that came back a little further
			// on each time would run away with the thumb.
			override val scrollOffset: Double
				get() {
					frame()

					return dragged?.takeIf { it.holds() }?.offset
						?: (share() * (contentSize - viewportSize))
				}

			override suspend fun scrollTo(scrollOffset: Double) {
				val most = contentSize - viewportSize

				if (most > 0.0) {
					val share = (scrollOffset / most).coerceIn(0.0, 1.0)

					// A thumb dragged to an end of its track is at the end, however nearly the bar says so.
					leap(
						when {
							share < NEARLY -> 0.0
							share > 1 - NEARLY -> all
							else -> share * (all - sighted()).coerceAtLeast(0.0)
						},
					)
					frame()
					dragged =
						Dragged(
							when {
								share < NEARLY -> 0.0
								share > 1 - NEARLY -> most
								else -> share * most
							},
							most,
							anchor,
							into,
						)
				}
			}
		}

	/** Where the bar beside the text last put it: [offset] of [most], which left the top of what is seen where it says. */
	private inner class Dragged(
		val offset: Double,
		val most: Double,
		val anchor: Piece,
		val into: Float,
	) {
		/** Whether the text is still where the bar put it, and as long and seen in as much room as it was. */
		fun holds(): Boolean =
			anchor == this@View.anchor && into == this@View.into &&
				most == beside.contentSize - beside.viewportSize
	}

	private var dragged: Dragged? = null

	val below: ScrollbarAdapter =
		object : ScrollbarAdapter {
			override val contentSize: Double get() = frame().let { maxOf(extent, room.toDouble()) }
			override val viewportSize: Double get() = room.toDouble()
			override val scrollOffset: Double get() = frame().let { across }

			override suspend fun scrollTo(scrollOffset: Double) {
				slide((scrollOffset - across).toFloat())
			}
		}

	/** A line's number laid out, to be drawn in the gutter: [strong], for the line the caret is in. */
	fun number(line: Int, strong: Boolean): Numbered {
		if (numbered.size > NUMBERS)
			numbered.clear()

		return numbered.getOrPut(
			if (strong)
				-line - 1
			else
				line,
		) {
			Numbered(
				setting.paragraph(
					(line + 1).toString(),
					if (strong)
						setting.number.copy(color = setting.muted)
					else
						setting.number,
					null,
				),
			)
		}
	}

	/** Where [caret] is drawn, in what the text is seen in: its row's box at the caret, none where it is not in sight. */
	fun box(caret: Caret): Rect? {
		val frame = frame()
		val shown = frame.holding(caret) ?: return null
		val block = shown.block
		val within = block.within(caret)
		val x = frame.origin + shown.left + block.laid.across(within)
		val y = shown.top + block.laid.row(within) * line

		return Rect(x, y, x, y + line)
	}

	/**
	 * Where the character after [caret] is drawn, in what the text is seen in: from its place to the next one's
	 * on its row, the height of the row; as wide as a space, where there is none on the row (a line's end, the
	 * text's). None where it is not in sight.
	 */
	fun cell(caret: Caret): Rect? {
		val at = box(caret) ?: return null
		val offset = caret.offset

		val next =
			offset
				.takeIf { it < rope.length && rope[it] != '\n' }
				?.let { box(Caret(rope.characterAfter(it), leaning = true)) }
				?.takeIf { it.top == at.top && it.left > at.left }

		return Rect(at.left, at.top, next?.left ?: (at.left + setting.advance), at.bottom)
	}

	/** Where [caret], in sight, may be drawn without touching the characters beside it, in what the text is seen in. */
	fun clear(caret: Caret): Clear {
		val frame = frame()
		val shown = frame.holding(caret) ?: return Clear.Open
		val block = shown.block

		return block.laid
			.clear(block.within(caret))
			.moved(frame.origin + shown.left)
	}

	private companion object {
		/** How many pieces away a long line's pieces are still set from where it was last seen. */
		const val FAR = 8

		/** How many heights of what is seen the wheel may scroll at once by walking there. */
		const val LEAP = 4

		/** How near an end of its track, as a share of it, a thumb is at the end: less than it can be dragged by. */
		const val NEARLY = 1e-4

		/** How many times as many, or as few, guessed rows as real ones are taken to be in sight, at most. */
		const val SKEW = 4.0

		/** How many lines' numbers are kept laid out. */
		const val NUMBERS = 400
	}
}
