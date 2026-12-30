package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Paragraph
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import prime.decoration.Look
import prime.text.characterAfter
import prime.text.characterBefore

/*
 * A piece of the text laid out: its characters shaped, set in rows and broken by the text engine (Compose's
 * paragraph, which is Skia's), so that every script, every font fallen back to and every direction of writing is the
 * engine's to get right. What is added here is what the engine has no notion of: tabs that reach their stops,
 * hints set between characters, and rows that are all one height.
 *
 * A tab and a hint are both a gap the engine leaves in a row (a placeholder). A tab's is as wide as takes it to
 * its stop, which depends on where the tab comes to be, so a piece with tabs is laid out, each tab's place read,
 * and laid out again with the widths that follow, until none changes. A hint's gap is as wide as the hint, which is
 * drawn into it; it hangs on a character put into what the engine is given (U+FFFC) that the text does not have,
 * so a place in the text and a place in what is laid out are told apart here, and nowhere else.
 *
 * Only what moves the text is laid out: its colours, weights and slants. What is painted behind it and under it is
 * painted from where the engine says the text is (drawing.kt), and changing that lays nothing out again.
 */

/** A text style's size, where it says none, and how much taller than that a row is, where it does not say. */
private val SIZE = 13.sp
private const val ROW = 1.4f

/** How much smaller than the text a hint's words are, and a line's number. */
private const val HINT = 0.86f
private const val NUMBER = 0.9f

/** How many times a piece with tabs is laid out at most. */
private const val PASSES = 6

/** The room inside a hint, beside its words, and outside it. */
private val HINT_INSET = 4.dp
private val HINT_MARGIN = 2.dp

private fun slant(italic: Boolean): FontStyle =
	if (italic)
		FontStyle.Italic
	else
		FontStyle.Normal

/** How many rows a row's height is measured over. */
private const val MEASURED = 256

/** The character a hint hangs on in what the engine is given. */
private const val HUNG = '\uFFFC'

/** How much of a pixel is drawn on, at the least, for it to be one a character is seen in. */
private const val INKED = 0.25f

/** How many characters' pixels are kept known at the most. */
private const val INKS = 2048

/** A character as it is drawn: in which weight, slanted or not, and how many quarters of a pixel past a whole one. */
private data class Drawn(
	val text: String,
	val weight: FontWeight?,
	val italic: Boolean,
	val quarter: Int,
)

/**
 * Where a caret may be drawn without being drawn over what is beside it: no further back than [from], where what
 * is before it ends, and its far edge no further on than [until], where what is after it begins. Either is none
 * where nothing is drawn on that side, or nothing is known of it.
 */
internal class Clear(
	val from: Float?,
	val until: Float?,
) {
	fun moved(by: Float): Clear = Clear(from?.plus(by), until?.plus(by))

	companion object {
		val Open = Clear(null, null)
	}
}

/**
 * Everything a piece's layout depends on that is not the piece: the text's style, made ready for the engine, with
 * rows of one height in whole pixels; how far a tab reaches; and what is measured of the font once (a space, a row).
 * It is one object for as long as none of that changes, and layouts made with one are no use to another.
 */
internal class Setting(
	given: TextStyle,
	/** The colour of text that says none, and of what is said more quietly: a hint's words, a line's number. */
	val ink: Color,
	val muted: Color,
	val faint: Color,
	tabs: Int,
	mono: FontFamily?,
	val density: Density,
	private val resolver: FontFamily.Resolver,
	private val locales: LocaleList,
) {
	/** How tall the text's characters are, and how tall every row is, in pixels. */
	val size: Float =
		with(density) { (if (given.fontSize.isSp) given.fontSize else SIZE).toPx() }

	/** How tall a row is asked to be: the style's line, in whole pixels. */
	private val asked: Float =
		with(density) {
			when {
				given.lineHeight.isSp -> given.lineHeight.toPx()
				given.lineHeight.isEm -> given.lineHeight.value * size
				else -> size * ROW
			}
		}.roundToInt().coerceAtLeast(1).toFloat()

	/**
	 * How tall every row is, in pixels: as tall as the engine makes one in this font. That is what was asked for,
	 * except in a font that says there is room between its lines, which the engine adds to each row whatever height
	 * is asked: everything drawn by rows (what is selected, what is painted behind text, the caret) goes by this, so
	 * it is where the text is.
	 */
	val line: Float

	/** The text's style: rows as tall as asked, and so of [line], whatever fonts their characters fall back to. */
	val style: TextStyle =
		styled(given.copy(color = if (given.color.isSpecified) given.color else ink), 1f)

	/** A hint's words, and a line's number. */
	val hint: TextStyle = styled(style.copy(color = muted), HINT)
	val number: TextStyle = styled(style.copy(color = faint, fontFamily = mono), NUMBER)

	/** How wide a space is, and so how far apart tab stops are. */
	val space: Float
	val tab: Float

	/** How far below a row's top its text stands, and how wide a digit of a line's number is. */
	val baseline: Float
	val digit: Float

	/** About how wide a character is: what a row not yet laid out is taken to hold. */
	val advance: Float

	/** The room between a hint's words and the edge of what they are drawn on, and between that and the text. */
	val inset: Float = with(density) { HINT_INSET.toPx() }
	val margin: Float = with(density) { HINT_MARGIN.toPx() }

	init {
		val sample = "The quick brown fox jumps over the lazy dog, 0123456789 times."
		val measured = paragraph(sample, style, null)
		// Over many rows, since the engine says where each begins to the nearest pixel, and a row's height need
		// not be a whole number of them.
		// And of the words a text is mostly made of: a font without them borrows another's, and its rows are that one's.
		val rows = paragraph("Quick brown fox, jumped\n".repeat(MEASURED) + "x", style, null)

		line =
			((rows.getLineTop(MEASURED) - rows.getLineTop(0)) / MEASURED)
				.takeIf { rows.lineCount == MEASURED + 1 && it >= 1f }
				?: asked

		space =
			measured.getHorizontalPosition(4, true) - measured.getHorizontalPosition(3, true)
		tab = (tabs.coerceAtLeast(1) * space).coerceAtLeast(1f)
		baseline = measured.firstBaseline
		advance = (measured.maxIntrinsicWidth / sample.length).coerceAtLeast(1f)
		digit = paragraph("0000000000", number, null).maxIntrinsicWidth / 10f
	}

	private val inks = HashMap<Drawn, IntRange?>()

	/**
	 * The pixels across that [text] is drawn on, in [weight] and [italic] or not, where it begins [past] of a pixel
	 * after a whole one: counted from that whole pixel, and none where it draws nothing (a space). A character
	 * is drawn past where it is said to end, and short of it: the arm of an r reaches all the way, and a full stop
	 * set after one is drawn under it. So this is found by drawing the character and looking, once for each.
	 */
	fun inked(text: String, weight: FontWeight?, italic: Boolean, past: Float): IntRange? {
		val drawn = Drawn(text, weight, italic, (past * 4).toInt().coerceIn(0, 3))

		if (drawn !in inks && inks.size >= INKS)
			inks.clear()

		return inks.getOrPut(drawn) {
			val laid =
				paragraph(
					text,
					style,
					null,
					listOf(
						AnnotatedString.Range(
							SpanStyle(fontWeight = weight, fontStyle = slant(italic)),
							0,
							text.length,
						),
					),
				)

			// Room on either side for what is drawn outside its own width.
			val room = ceil(size).toInt()
			val wide = ceil(laid.maxIntrinsicWidth).toInt() + 2 * room
			val tall = ceil(line).toInt().coerceAtLeast(1)
			val picture = ImageBitmap(wide, tall)

			Canvas(picture).let {
				it.translate(room + drawn.quarter / 4f, 0f)
				laid.paint(it, Color.Black)
			}

			val pixels = picture.toPixelMap()
			val columns =
				(0 until wide).filter { x -> (0 until tall).any { pixels[x, it].alpha >= INKED } }

			columns.firstOrNull()?.let { it - room..columns.last() - room }
		}
	}

	private fun styled(style: TextStyle, scale: Float): TextStyle =
		style.copy(
			fontSize = sp(size * scale),
			lineHeight = sp(asked),
			lineHeightStyle =
				LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
		)

	/** So many pixels as the engine is told a length: in the units a style is written in. */
	fun sp(pixels: Float): TextUnit = (pixels / (density.density * density.fontScale)).sp

	/** [text] laid out in [style], broken into rows no wider than [width], or in one row where there is none. */
	fun paragraph(
		text: String,
		style: TextStyle,
		width: Int?,
		spans: List<AnnotatedString.Range<SpanStyle>> = emptyList(),
		gaps: List<AnnotatedString.Range<Placeholder>> = emptyList(),
	): Paragraph =
		Paragraph(
			text,
			style,
			if (width == null)
				Constraints()
			else
				Constraints(maxWidth = width.coerceAtLeast(1)),
			density,
			resolver,
			locales,
			spans,
			gaps,
		)
}

/** A stretch of a piece that is shaped its own way: in a colour, heavier, slanted, struck through. */
internal data class Shape(
	val from: Int,
	val until: Int,
	val color: Color,
	val weight: FontWeight?,
	val italic: Boolean,
	val struck: Boolean,
) {
	/** Whether it is any way of its own at all. */
	val shapes: Boolean get() = color.isSpecified || weight != null || italic || struck
}

/**
 * All that says how a piece comes out laid out: its text, what of it is shaped its own way, the hints in it (each
 * at a place counted from the piece's start), and how wide its rows may be (none, where rows are not broken). Two
 * pieces of which all this is the same are laid out the same, wherever in the text they are.
 */
internal data class Matter(
	val text: String,
	val shapes: List<Shape>,
	val hints: List<Hint>,
	val width: Int?,
)

/** A hint in a piece: an [Inlay], at a place counted from the piece's start. */
internal data class Hint(
	val at: Int,
	val text: String,
	val look: Look,
	val tip: String?,
)

/** A hint as it is drawn: its words laid out, and which gap of the piece's layout is its. */
internal class Chip(
	val hint: Hint,
	val words: Paragraph,
	val gap: Int,
	val shown: Int,
)

/** A place in the text, and whether it leans back: at a place a row was broken at, the end of the row before. */
internal data class Caret(
	val offset: Long,
	val leaning: Boolean = false,
)

/**
 * A place in a piece, counted from the piece's start, and whether it leans back: what a [Caret] is to the piece it
 * is in ([Block.within], [Block.told]). A piece is a string, so a place in one is counted as a string counts.
 */
internal data class Within(
	val offset: Int,
	val leaning: Boolean = false,
)

/**
 * A piece laid out. Every place asked of it and told by it is counted from the piece's start in the text; where
 * that is in what the engine laid out, which has a character more for each hint, is known in here only.
 */
internal class Laid(
	val matter: Matter,
	private val setting: Setting,
	private val paragraph: Paragraph,
	private val shown: String,
	val chips: List<Chip>,
) {
	private val line = setting.line
	private val hints = IntArray(matter.hints.size) { matter.hints[it].at }

	/** Whether all of it is written left to right: then where a stretch is, is found from its two ends. */
	private val plain = !shown.isBidi

	val rows: Int get() = paragraph.lineCount
	val height: Float get() = rows * line

	/** How wide it is in one row, the spaces at its end among it. */
	val width: Float get() = paragraph.maxIntrinsicWidth

	/** Where each row's last character begins in what was laid out, and where the row ends across. */
	private val lasts = IntArray(rows) { -1 }
	private val fars = FloatArray(rows)

	/** Where the place [offset] is in what was laid out: after the hints at it. */
	private fun shown(offset: Int): Int = offset + hints.count { it <= offset }

	/** Where a stretch that ends at [offset] ends in what was laid out: before the hints there. */
	private fun shownEnd(offset: Int): Int = offset + hints.count { it < offset }

	/** The place of the text that [shown] of what was laid out is: a hint's place, from either side of it. */
	private fun told(shown: Int): Int {
		var before = 0

		while (before < hints.size && hints[before] + before < shown)
			before++

		return shown - before
	}

	private fun across(shown: Int): Float = paragraph.getHorizontalPosition(shown, true)

	private fun edges(row: Int) {
		if (lasts[row] >= 0)
			return

		val end = paragraph.getLineEnd(row)
		val last =
			if (end > paragraph.getLineStart(row))
				shown.characterBefore(end)
			else
				end

		lasts[row] = last
		fars[row] =
			when {
				row == rows - 1 -> across(shown.length)
				last < end -> paragraph.getBoundingBox(last).right
				else -> 0f
			}
	}

	/** How far across row [row] ends, the spaces it was broken after among it. */
	private fun far(row: Int): Float {
		edges(row)

		return fars[row]
	}

	/** Whether row [row] was broken with no space to break at, so that its end and the next row's start are one place. */
	private fun tight(row: Int): Boolean =
		row < rows - 1 && paragraph.getLineEnd(row, true) == paragraph.getLineEnd(row)

	/** Which row [caret] is in. */
	fun row(caret: Within): Int {
		val at = shown(caret.offset)
		val row = paragraph.getLineForOffset(at)

		return if (caret.leaning && row > 0 && paragraph.getLineStart(row) == at)
			row - 1
		else
			row
	}

	/** How far across its row [caret] is drawn. */
	fun across(caret: Within): Float {
		val at = shown(caret.offset)
		val row = paragraph.getLineForOffset(at)

		return if (caret.leaning && row > 0 && paragraph.getLineStart(row) == at)
			far(row - 1)
		else
			across(at)
	}

	/**
	 * Where across its row [caret] may be drawn without touching the characters beside it: after what the one
	 * before it is drawn on, and before what the one after it is. Known only where the text is written one way.
	 */
	fun clear(caret: Within): Clear {
		if (!plain)
			return Clear.Open

		val at = shown(caret.offset)
		val row = row(caret)
		val leans = paragraph.getLineForOffset(at) != row
		val before = shown.characterBefore(at)

		/** The pixels the character from [from] to [until] is drawn on, where it is one that draws its own. */
		fun ink(from: Int, until: Int): IntRange? {
			val text = shown.substring(from, until)

			if (text.any { it == HUNG || it.isWhitespace() })
				return null

			val place = told(from)
			val shapes = matter.shapes.filter { place >= it.from && place < it.until }
			val left = across(from)
			val whole = floor(left).toInt()

			return setting
				.inked(
					text,
					shapes.firstNotNullOfOrNull { it.weight },
					shapes.any { it.italic },
					left - whole,
				)?.let { it.first + whole..it.last + whole }
		}

		return Clear(
			from =
				if (before < at && before >= paragraph.getLineStart(row))
					ink(before, at)?.let { it.last + 1f }
				else
					null,
			until =
				if (!leans && at < paragraph.getLineEnd(row, true))
					ink(at, shown.characterAfter(at))?.first?.toFloat()
				else
					null,
		)
	}

	/** The place nearest [x] across row [row]. */
	fun at(x: Float, row: Int): Within {
		val within = row.coerceIn(0, rows - 1)
		val at = paragraph.getOffsetForPosition(Offset(x, (within + 0.5f) * line))

		// Past the middle of the last character of a row broken inside a word: after it, which is where the next
		// row begins, and the caret stays on this one.
		if (plain && tight(within)) {
			edges(within)

			val last = lasts[within]

			if (at >= last && x > (across(last) + fars[within]) / 2)
				return Within(told(paragraph.getLineEnd(within)), leaning = true)
		}

		return Within(told(at))
	}

	/** Where row [row] begins, and where it ends: before the spaces it was broken after. */
	fun start(row: Int): Within =
		Within(told(paragraph.getLineStart(row.coerceIn(0, rows - 1))))

	fun end(row: Int): Within =
		row.coerceIn(0, rows - 1).let {
			Within(told(paragraph.getLineEnd(it, true)), leaning = tight(it))
		}

	/** Whether the piece is written right to left, so that its end is at its left. */
	val reversed: Boolean
		get() = paragraph.getParagraphDirection(0) == ResolvedTextDirection.Rtl

	/** Where the piece's text ends: how far across its last row. */
	val ended: Float get() = across(shown.length)

	/**
	 * The boxes that what is from [from] to [until] is drawn in, a row high each: one a row where the text is
	 * written one way, and one for each run of it where it is not.
	 */
	fun boxes(from: Int, until: Int): List<Rect> {
		val begun = shown(from.coerceAtLeast(0))
		val ended = shownEnd(until.coerceAtMost(matter.text.length))

		if (ended <= begun)
			return emptyList()

		return if (plain)
			between(begun, ended)
		else
			around(begun, ended)
	}

	private fun between(begun: Int, ended: Int): List<Rect> {
		val first = paragraph.getLineForOffset(begun)
		var last = paragraph.getLineForOffset(ended)
		// What ends where a row begins ends at the end of the row before.
		val whole = last > first && paragraph.getLineStart(last) == ended

		if (whole)
			last--

		return (first..last).mapNotNull { row ->
			val left = if (row == first) across(begun) else 0f
			val right =
				if (row == last && !whole)
					across(ended)
				else
					far(row)

			if (right > left)
				Rect(left, row * line, right, (row + 1) * line)
			else
				null
		}
	}

	/** The boxes of each character from [begun] to [ended], those that touch in a row made one. */
	private fun around(begun: Int, ended: Int): List<Rect> {
		val found = ArrayList<Rect>()
		val characters = BreakIterator.getCharacterInstance().also { it.setText(shown) }
		var at = begun
		var left = 0f
		var right = 0f
		var row = -1

		fun flush() {
			if (row >= 0 && right > left)
				found += Rect(left, row * line, right, (row + 1) * line)
		}

		while (at < ended) {
			val box = paragraph.getBoundingBox(at)
			val within = floor((box.top + box.bottom) / 2 / line).toInt().coerceIn(0, rows - 1)

			if (within == row && box.left <= right + TOUCH && box.right >= left - TOUCH) {
				left = minOf(left, box.left)
				right = maxOf(right, box.right)
			} else {
				flush()
				row = within
				left = box.left
				right = box.right
			}
			at = characters.following(at).takeIf { it != BreakIterator.DONE } ?: ended
		}
		flush()

		return found
	}

	/** Which character of the text is drawn at [x] across row [row]: none, beside the row's text. */
	fun under(x: Float, row: Int): Int? {
		if (row !in 0 until rows || matter.text.isEmpty())
			return null

		val near = paragraph.getOffsetForPosition(Offset(x, (row + 0.5f) * line))

		for (at in listOf(shown.characterBefore(near), near)) {
			if (at !in shown.indices || shown[at] == HUNG)
				continue

			val box = paragraph.getBoundingBox(at)

			if (x >= box.left && x < box.right && paragraph.getLineForOffset(at) == row)
				return told(at)
		}

		return null
	}

	/** Where [chip]'s gap is: its row, and from where to where across it. */
	fun gap(chip: Chip): Rect? =
		paragraph.placeholderRects.getOrNull(chip.gap)?.let {
			val row = paragraph.getLineForOffset(chip.shown)

			Rect(it.left, row * line, it.right, (row + 1) * line)
		}

	/** The text painted, its first row's top at the canvas's own. */
	fun paint(canvas: androidx.compose.ui.graphics.Canvas) = paragraph.paint(canvas)

	private companion object {
		/** How near two boxes are that are one. */
		const val TOUCH = 0.5f
	}
}

/** Whether any of this is written right to left, or says which way to write. */
private val String.isBidi: Boolean
	get() =
		any {
			it >= '\u0590' &&
				(
					it <= '\u08FF' || it in '\uFB1D'..'\uFDFF' || it in '\uFE70'..'\uFEFF' ||
						it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' ||
						// The first halves of the characters of the planes written right to left.
						it in '\uD802'..'\uD803' || it in '\uD83A'..'\uD83B'
				)
		}

/**
 * The pieces laid out with [setting], kept: those used last, up to about [HELD] code units of them. A piece asked for
 * again while it is kept (scrolled back to, or typed beside) is not laid out again.
 */
internal class Layouts(
	val setting: Setting,
) {
	private val kept = LinkedHashMap<Matter, Laid>(64, 0.75f, true)
	private var held = 0

	/** How many times the engine has laid a piece out: what a test counts. */
	var made = 0
		private set

	/** How many characters have been laid out in one row, and how wide they came to: what a character is taken for. */
	private var counted = SAMPLE
	private var measured = SAMPLE * setting.advance.toDouble()

	/** About how wide a character is, going by what has been laid out so far. */
	val advance: Float get() = (measured / counted).toFloat()

	fun of(matter: Matter): Laid =
		kept[matter] ?: laid(matter).also {
			kept[matter] = it
			held += matter.text.length + WEIGHT
			counted += matter.text.length
			measured += it.width

			val oldest = kept.entries.iterator()

			while (held > HELD && kept.size > LEAST) {
				held -= oldest
					.next()
					.key.text.length + WEIGHT
				oldest.remove()
			}
		}

	private fun laid(matter: Matter): Laid {
		val text = matter.text
		val hints = matter.hints

		// What the engine is given: the text, with a character for each hint to hang on.
		val shown =
			if (hints.isEmpty())
				text
			else
				StringBuilder(text.length + hints.size)
					.also {
						var from = 0

						for (hint in hints) {
							it.append(text, from, hint.at).append(HUNG)
							from = hint.at
						}
						it.append(text, from, text.length)
					}.toString()

		// Where a place of the text is in that, for what begins there and for what ends there.
		fun begins(at: Int): Int = at + hints.count { it.at <= at }

		fun ends(at: Int): Int = at + hints.count { it.at < at }

		val spans =
			matter.shapes.map {
				AnnotatedString.Range(
					SpanStyle(
						color = it.color,
						fontWeight = it.weight,
						fontStyle = if (it.italic) FontStyle.Italic else null,
						textDecoration =
							if (it.struck)
								TextDecoration.LineThrough
							else
								null,
					),
					begins(it.from),
					maxOf(ends(it.until), begins(it.from)),
				)
			}

		val words =
			hints.map {
				setting.paragraph(
					it.text,
					setting.hint.merge(
						SpanStyle(
							color = it.look.color,
							fontWeight = it.look.weight,
							fontStyle = it.look.italic?.let(::slant),
						),
					),
					null,
				)
			}

		// The gaps, in the order they come: each a tab's, or a hint's, which is as wide as its words and the room
		// around them.
		val hung = hints.indices.map { hints[it].at + it }
		val tabs = shown.indices.filter { shown[it] == '\t' }
		val places = (tabs + hung).sorted()

		val widths =
			FloatArray(places.size) {
				val hint = hung.indexOf(places[it])

				if (hint < 0)
					setting.tab
				else
					ceil(words[hint].maxIntrinsicWidth) + 2 * (setting.inset + setting.margin)
			}

		fun lay(width: Int?): Paragraph {
			made++

			return setting.paragraph(
				shown,
				setting.style,
				width,
				spans,
				places.indices.map {
					AnnotatedString.Range(
						Placeholder(
							setting.sp(widths[it]),
							setting.sp(1f),
							PlaceholderVerticalAlign.TextCenter,
						),
						places[it],
						places[it] + 1,
					)
				},
			)
		}

		var paragraph = lay(matter.width)

		// Each tab made as wide as reaches its stop from where it came to be, a row's tabs from its left; and laid
		// out again, since a tab's width moves all that comes after it, until none is another width.
		if (tabs.isNotEmpty())
			for (pass in 1 until PASSES) {
				val gaps = paragraph.placeholderRects
				var stable = true
				var row = -1
				var moved = 0f

				for (gap in places.indices) {
					val at = places[gap]

					if (paragraph.getLineForOffset(at) != row) {
						row = paragraph.getLineForOffset(at)
						moved = 0f
					}
					if (shown[at] != '\t')
						continue

					val from = (gaps.getOrNull(gap)?.left ?: continue) + moved
					val stop = (floor(from / setting.tab + STOPPED) + 1) * setting.tab
					val width = stop - from

					if (abs(width - widths[gap]) > STOPPED) {
						moved += width - widths[gap]
						widths[gap] = width
						stable = false
					}
				}
				if (stable)
					break
				paragraph = lay(matter.width)
			}

		// A piece written right to left in one row of no width has no place to be: in a row as wide as it is.
		if (matter.width == null &&
			paragraph.getParagraphDirection(0) == ResolvedTextDirection.Rtl
		)
			paragraph = lay(ceil(paragraph.maxIntrinsicWidth).toInt() + 1)

		return Laid(
			matter,
			setting,
			paragraph,
			shown,
			hints.indices.map { Chip(hints[it], words[it], places.indexOf(hung[it]), hung[it]) },
		)
	}

	private companion object {
		/** About how many code units of pieces are kept laid out, what a piece counts for besides, and the fewest kept. */
		const val HELD = 600_000
		const val WEIGHT = 64
		const val LEAST = 96

		/** How many characters the font's own measure counts for, in what a character is taken to be wide. */
		const val SAMPLE = 256

		/** How near a stop a tab is that is at it, in widths of a tab and in pixels. */
		const val STOPPED = 0.01f
	}
}
