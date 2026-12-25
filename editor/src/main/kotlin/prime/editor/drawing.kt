package prime.editor

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.Paragraph
import androidx.compose.ui.unit.dp
import prime.decoration.Edit
import prime.decoration.Underline
import prime.text.Selection
import prime.ui.Palette
import prime.ui.Radius
import prime.ui.Space
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * The editor painted, from back to front: the band behind the caret's line; what is painted behind stretches of the
 * text; what is selected; the text; the lines under stretches of it; the hints set into it; the caret; and, over all
 * that, the gutter, which the text scrolls under sideways. Everything but the text is painted from where the text's
 * layout says its characters are, so none of it is laid out.
 */

/** The colours the editor is painted in that are not the text's: from the palette, and its own for the gutter's marks. */
internal class Tones(
	palette: Palette,
) {
	val surface = palette.surface
	val caret = palette.accent
	val selection = palette.accent.copy(alpha = if (palette.isDark) 0.45f else 0.28f)
	val band = palette.text.copy(alpha = if (palette.isDark) 0.045f else 0.035f)
	val chip =
		if (palette.isDark)
			palette.raised
		else
			palette.pane
	val chipEdge = palette.border.copy(alpha = 0.6f)
	val divider = palette.divider
	val added =
		if (palette.isDark)
			Color(0xFF4C9A5B)
		else
			Color(0xFF3FA75A)
	val modified =
		if (palette.isDark)
			Color(0xFF4A7FD0)
		else
			Color(0xFF5B8DEF)
	val removed =
		if (palette.isDark)
			Color(0xFFC75450)
		else
			Color(0xFFD64F4F)
}

private val CARET = Space.xxs

/** How far from where it is the caret may be drawn to be clear of the characters beside it, in heights of the text. */
private const val NEAR = 0.25f
private val UNDER = 1.dp
private val WAVE = 3.dp
private val MARKER = 4.dp

/** The editor seen by [view], with the caret where it is [lit] and what is [chosen] in [tones]. */
internal fun DrawScope.editor(
	view: View,
	tones: Tones,
	chosen: Selection,
	caret: Caret?,
) {
	val frame = view.frame()
	val setting = view.setting
	val line = setting.line

	clipRect(left = frame.gutter) {
		// The band behind the line the caret is in, the whole of what is seen wide.
		if (view.band && chosen.isEmpty)
			view.text.lineOf(chosen.head).let { head ->
				frame.rows.filter { it.line == head }.forEach {
					drawRect(tones.band, Offset(0f, it.top), Size(size.width, it.bottom - it.top))
				}
			}

		for (shown in frame.shown) {
			val block = shown.block
			val left = (frame.origin + shown.left).roundToInt().toFloat()

			translate(left, shown.top) {
				for (back in block.backs)
					for (box in back.boxes)
						filled(back.look.background, box)
				if (!chosen.isEmpty && chosen.from <= block.until && chosen.until > block.from)
					for (box in block.boxes(maxOf(chosen.from, block.from), chosen.until))
						filled(tones.selection, box)
				drawIntoCanvas(block.laid::paint)
				for (under in block.unders)
					under.look.underline?.let { line ->
						val color = line.color.takeOrElse { under.look.color }.takeOrElse { setting.ink }

						for (box in under.boxes)
							underline(line, color, box, left, setting.baseline)
					}
				for (chip in block.laid.chips)
					block.laid.gap(chip)?.let { chip(chip, it, setting, tones) }
			}
		}

		caret?.let(view::box)?.let { at ->
			val wide =
				CARET
					.toPx()
					.roundToInt()
					.coerceAtLeast(1)
					.toFloat()
			val tall = minOf(line, ceil(setting.size * 1.3f))
			// Never off the far edge of what rows are broken at, where it follows spaces that hang over it.
			val x =
				if (view.wrap)
					at.left.coerceAtMost(size.width - view.insets.bar - wide)
				else
					at.left

			// About where it is, and between the characters beside it: after what the one before it is drawn on,
			// which may be past where the next begins, and before what the one after it is; halfway, where
			// there is no room for both. Never far from where it is, whatever was made of the characters.
			val clear = view.clear(caret)
			val from = clear.from ?: Float.NEGATIVE_INFINITY
			val until = (clear.until ?: Float.POSITIVE_INFINITY) - wide
			val centred = x - wide / 2
			val reach = setting.size * NEAR
			val placed =
				if (from <= until)
					centred.coerceIn(from, until)
				else
					(from + until) / 2

			drawRect(
				tones.caret,
				Offset(
					floor(placed.coerceIn(centred - reach, centred + reach)).coerceAtLeast(frame.gutter),
					at.top + floor((line - tall) / 2),
				),
				Size(wide, tall),
			)
		}
	}
	gutter(view, frame, tones, chosen)
}

/** [box] filled with [color], its sides on whole pixels: two boxes that meet share an edge, and neither shows through. */
private fun DrawScope.filled(color: Color, box: Rect) {
	val left = box.left.roundToInt().toFloat()
	val right = box.right.roundToInt().toFloat()

	if (right > left)
		drawRect(color, Offset(left, box.top), Size(right - left, box.height))
}

/**
 * A line under [box] of text whose baseline is [baseline] below the box's top, in [color]: straight, or as
 * [underline] says. [origin] is how far across the canvas the box's own start is, so that a wave or a row of dots
 * goes on unbroken from one stretch into the next.
 */
private fun DrawScope.underline(
	underline: Underline,
	color: Color,
	box: Rect,
	origin: Float,
	baseline: Float,
) {
	val stroke = UNDER.toPx().coerceAtLeast(1f)
	val y = floor(box.top + baseline + 2 * stroke) + stroke / 2

	when (underline.shape) {
		Underline.Shape.Straight ->
			drawLine(color, Offset(box.left, y), Offset(box.right, y), stroke)
		Underline.Shape.Dashed ->
			drawLine(
				color,
				Offset(box.left, y),
				Offset(box.right, y),
				stroke,
				pathEffect =
					PathEffect.dashPathEffect(floatArrayOf(4 * stroke, 3 * stroke), origin + box.left),
			)
		Underline.Shape.Dotted ->
			drawLine(
				color,
				Offset(box.left, y),
				Offset(box.right, y),
				1.5f * stroke,
				StrokeCap.Round,
				PathEffect.dashPathEffect(floatArrayOf(0f, 3 * stroke), origin + box.left),
			)
		Underline.Shape.Wavy -> {
			// Half waves of one length, alternately under and over the line, each an arc: begun where the
			// canvas's own half waves fall, so that two stretches side by side are one wave.
			val half = WAVE.toPx()
			val rise = half * 0.55f
			val from = floor((origin + box.left) / half).toInt()
			val until = ceil((origin + box.right) / half).toInt()
			val wave = Path()

			wave.moveTo(from * half - origin, y + rise / 2)
			for (step in from until until) {
				val up = step % 2 == 0

				wave.quadraticTo(
					(step + 0.5f) * half - origin,
					y + rise / 2 +
						if (up)
							-2 * rise
						else
							2 * rise,
					(step + 1) * half - origin,
					y + rise / 2,
				)
			}
			clipRect(box.left, box.top, box.right, box.bottom + rise * 2) {
				drawPath(wave, color, style = Stroke(stroke, cap = StrokeCap.Round))
			}
		}
	}
}

/** [chip]'s words on a rounded ground, in the middle of its [gap]. */
private fun DrawScope.chip(chip: Chip, gap: Rect, setting: Setting, tones: Tones) {
	val tall = minOf(gap.height, ceil(setting.size * 1.25f))
	val top = gap.top + floor((gap.height - tall) / 2)
	val left = floor(gap.left + setting.margin)
	val wide = ceil(gap.width - 2 * setting.margin)
	val round = CornerRadius(Radius.small.toPx())
	val ground = chip.inlay.look.background

	drawRoundRect(
		if (ground.isSpecified) ground else tones.chip,
		Offset(left, top),
		Size(wide, tall),
		round,
	)
	if (!ground.isSpecified)
		drawRoundRect(
			tones.chipEdge,
			Offset(left + 0.5f, top + 0.5f),
			Size(wide - 1f, tall - 1f),
			round,
			Stroke(1f),
		)
	painted(
		chip.words,
		left + setting.inset,
		// On the baseline of the text around it.
		gap.top + setting.baseline - chip.words.firstBaseline,
	)
}

private fun DrawScope.painted(paragraph: Paragraph, x: Float, y: Float) =
	translate(x, y) { drawIntoCanvas { paragraph.paint(it) } }

/**
 * The gutter: each line's number beside its first row, the caret's line's a little stronger; a bar beside the rows
 * of lines added or changed, and a marker between rows where lines were taken out; on the editor's own ground, so
 * that text scrolled sideways goes under it.
 */
private fun DrawScope.gutter(view: View, frame: Frame, tones: Tones, chosen: Selection) {
	if (frame.gutter <= 0f || frame.rows.isEmpty())
		return

	val setting = view.setting
	val insets = view.insets
	val rope = view.text
	val numbers = view.numbers
	val bar = frame.gutter - insets.between / 2 - insets.mark

	drawRect(tones.surface, Offset.Zero, Size(frame.gutter, size.height))
	if (numbers) {
		val head = rope.lineOf(chosen.head)
		val right =
			frame.gutter - insets.between - (if (view.marked) insets.mark else 0f) -
				insets.between / 2

		for (row in frame.rows)
			if (row.first) {
				val number = view.number(row.line, strong = row.line == head)

				painted(
					number,
					right - number.maxIntrinsicWidth,
					row.top + setting.baseline - number.firstBaseline,
				)
			}
		drawRect(tones.divider, Offset(frame.gutter - 1f, 0f), Size(1f, size.height))
	}
	if (!view.marked)
		return

	val first = frame.rows.first().line
	val last = frame.rows.last().line

	for (mark in view.marks(first, last + 1)) {
		val colour =
			when (mark.edit) {
				Edit.Added -> tones.added
				Edit.Modified -> tones.modified
				Edit.Removed -> tones.removed
			}

		if (mark.edit == Edit.Removed) {
			// Between the line before where lines were taken out and the line after: a marker pointing at the seam.
			val seam =
				frame.rows.firstOrNull { it.line == mark.line && it.first }?.top
					?: frame.rows.lastOrNull { it.line == mark.line - 1 }?.bottom
					?: continue
			val reach = MARKER.toPx()

			drawPath(
				Path().apply {
					moveTo(bar, seam - reach)
					lineTo(bar + reach, seam)
					lineTo(bar, seam + reach)
					close()
				},
				colour,
			)
		} else {
			val rows = frame.rows.filter { it.line >= mark.line && it.line < mark.until }

			if (rows.isNotEmpty())
				drawRect(
					colour,
					Offset(bar, rows.first().top),
					Size(insets.mark, rows.last().bottom - rows.first().top),
				)
		}
	}
}
