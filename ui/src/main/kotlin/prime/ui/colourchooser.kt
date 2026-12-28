package prime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import prime.colour.Channel
import prime.colour.ColourModel
import prime.colour.LinearColour
import prime.colour.Numbers
import prime.colour.Rgb
import prime.colour.at
import prime.colour.share

/*
 * Choosing a colour, as a paint program has it: a square to press or drag in, a strip beside it, and the colour's
 * numbers to type. Which numbers they are is the model's ([ColourModel]: red, green and blue; hue, saturation and
 * value; OKLCH; OKLab): the strip is one of the model's three and the square the other two. Nothing here knows any
 * one model: the square's picture, the strip's and what a place in either means are all asked of the model.
 *
 * A colour that can be seen through has one number more, which is no model's: how much of it there is, chosen
 * under the model's numbers, along a track of the colour from none of it to all of it.
 */

/** How a colour was last chosen: in which model, and with which of each model's channels on the strip. */
private data class ColourChoosing(
	val model: ColourModel = ColourModel.Hsv,
	val strips: PersistentMap<ColourModel, Int> = persistentMapOf(),
) {
	val strip: Int get() = strips[model] ?: model.strip

	fun on(strip: Int): ColourChoosing = copy(strips = strips.putting(model, strip))
}

/** Kept for as long as the program runs, so that a chooser opens as the last one was left. */
private var choosing by mutableStateOf(ColourChoosing())

private object Sizes {
	val square = 272.dp
	val strip = 28.dp
	val swatch = 44.dp

	/** How many pixels a side the square's picture is worked out at; it is drawn larger, smoothed. */
	const val FIELD = 128
	const val STRIP = 256
}

/** A press of the primary button on this, and every place it is dragged to, until it is let go. */
@Composable
private fun Modifier.dragged(
	onAt: (at: Offset, size: IntSize) -> Unit,
	onLetGo: () -> Unit,
): Modifier {
	// As they are when the pointer moves: what a place means changes with the model, and this is set up once.
	val at by rememberUpdatedState(onAt)
	val letGo by rememberUpdatedState(onLetGo)

	return pointerInput(Unit) {
		awaitPointerEventScope {
			var held = false

			while (true) {
				val event = awaitPointerEvent()
				val change = event.changes.first()

				when {
					event.type == PointerEventType.Press && event.buttons.isPrimaryPressed -> held = true
					event.type == PointerEventType.Release && held -> {
						held = false
						letGo()
					}
				}
				if (held && event.type != PointerEventType.Release) {
					at(change.position, size)
					change.consume()
				}
			}
		}
	}
}

/**
 * The chooser of one colour: [colour] is the colour as it is, [before] what it was when the choosing began, and
 * [onColour] is told every colour chosen, with which run of choosing it is one of (a drag, a number being typed),
 * and [onSettle] when a drag is let go or a field is left. [onEnter] is what Enter does where the colour is
 * written, and [onKey] is given every key before a field takes it.
 *
 * A colour that can be seen through says how much of it there is, [opacity], from none at nought to all of it at
 * one: it is then chosen too, under the model's numbers, [onOpacity] being told each one chosen and its run as
 * [onColour] is, and the colour as it is and as it was ([opacityBefore]) are shown as much there as they are, over
 * squares. A colour with no opacity to choose (null) shows nothing of one. Pressing the colour as it was goes back
 * to it, and to how much of it there was.
 */
@Composable
fun ColourChooser(
	colour: Rgb,
	before: Rgb,
	onColour: (Rgb, run: Any?) -> Unit,
	onSettle: () -> Unit,
	onEnter: () -> Unit,
	onKey: (KeyEvent) -> Boolean,
	modifier: Modifier = Modifier,
	opacity: Float? = null,
	opacityBefore: Float? = opacity,
	onOpacity: (Float, run: Any?) -> Unit = { _, _ -> },
) {
	val type = LocalType.current
	val model = choosing.model
	val strip = choosing.strip
	// The numbers last chosen, for as long as they are still this colour: they say more than the colour does (a
	// gray's hue, a place the colour was fitted from), and a colour changed from elsewhere is said afresh.
	var chosen by remember { mutableStateOf<Pair<ColourModel, Numbers>?>(null) }

	val numbers =
		chosen
			?.takeIf { (of, numbers) -> of == model && of.colour(numbers).rgb() == colour }
			?.second
			?: model.of(LinearColour.of(colour))

	// As it is now, whenever it is called: the square and the strip keep the first of these they were given.
	val set by rememberUpdatedState { to: Numbers, run: Any ->
		val fitted = model.fitted(to)

		chosen = model to fitted
		onColour(model.colour(fitted).rgb(), run)
	}
	val current by rememberUpdatedState(numbers)
	val settle by rememberUpdatedState(onSettle)

	Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
		Square(model, strip, numbers, { set(it, "square") }, { settle() }) { current }
		Strip(model, strip, numbers, { set(it, "strip") }, { settle() }) { current }
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.m)) {
			Row(
				horizontalArrangement = Arrangement.spacedBy(Space.m),
				verticalAlignment = Alignment.CenterVertically,
			) {
				Swatches(colour, before, opacity, opacityBefore) {
					onColour(before, null)
					if (opacity != null && opacityBefore != null)
						onOpacity(opacityBefore, null)
				}
				Column(verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
					Text("New", style = type.muted)
					Text("Current", style = type.muted)
				}
			}
			Segmented(
				ColourModel.all,
				model,
				{ it.label },
				Modifier.fillMaxWidth(),
				tag = "model",
				tip = { it.told() },
			) { to ->
				// Said in the new model from the numbers, not from the colour: nothing is lost to eight bits.
				chosen = to to to.fitted(to.of(model.colour(numbers)))
				choosing = choosing.copy(model = to)
			}
			model.channels.forEachIndexed { index, channel ->
				ChannelRow(
					model,
					index,
					numbers,
					onStrip = index == strip,
					onChoose = { choosing = choosing.on(index) },
					onSettle = onSettle,
					onKey = onKey,
				) { set(current.with(index, it), "channel" to index) }
			}
			opacity?.let {
				Opacity(
					colour,
					it,
					{ to -> onOpacity(to, "opacity") },
					onSettle,
					onKey,
				)
			}
			Hex(colour, { onColour(it, "hex") }, onSettle, onEnter, onKey)
		}
	}
}

/** The square: two of the model's channels, one across and one up, with a ring where the colour is. */
@Composable
private fun Square(
	model: ColourModel,
	strip: Int,
	numbers: Numbers,
	onNumbers: (Numbers) -> Unit,
	onSettle: () -> Unit,
	now: () -> Numbers,
) {
	val palette = LocalPalette.current
	val (across, up) = model.square(strip)
	val pinned = numbers[strip]

	val picture =
		remember(model, strip, pinned) {
			bitmapOf(Sizes.FIELD, Sizes.FIELD, model.field(strip, pinned, Sizes.FIELD))
		}

	// The channels as they are when the pointer moves: which they are changes with the model and the strip.
	val place by rememberUpdatedState { at: Offset, size: IntSize ->
		now()
			.with(across, model.channels[across].range.at((at.x / size.width).coerceIn(0f, 1f)))
			.with(up, model.channels[up].range.at(1f - (at.y / size.height).coerceIn(0f, 1f)))
	}

	Canvas(
		Modifier
			.size(Sizes.square)
			.clip(RoundedCornerShape(Radius.small))
			.border(1.dp, palette.border, RoundedCornerShape(Radius.small))
			.dragged({ at, size -> onNumbers(place(at, size)) }, onSettle)
			.testTag("colour-field"),
	) {
		drawImage(
			picture,
			dstSize = IntSize(size.width.toInt(), size.height.toInt()),
			filterQuality = FilterQuality.Low,
		)

		val at =
			Offset(
				model.channels[across].range.share(numbers[across]) * size.width,
				(1f - model.channels[up].range.share(numbers[up])) * size.height,
			)

		// A ring that shows on any colour: dark outside, light inside.
		drawCircle(Color.Black, 7.dp.toPx(), at, style = Stroke(1.dp.toPx()))
		drawCircle(Color.White, 6.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
	}
}

/** The strip: one of the model's channels, its most at the top, with a mark where the colour is. */
@Composable
private fun Strip(
	model: ColourModel,
	strip: Int,
	numbers: Numbers,
	onNumbers: (Numbers) -> Unit,
	onSettle: () -> Unit,
	now: () -> Numbers,
) {
	val palette = LocalPalette.current
	val channel = model.channels[strip]
	// What the strip shows depends on the colour, where it is not a strip of every hue; and then not on the
	// strip's own channel, which is what it runs along.
	val shown = model.onStrip(strip, channel.range.start, numbers)

	val picture =
		remember(model, strip, shown) {
			bitmapOf(1, Sizes.STRIP, model.strip(strip, numbers, Sizes.STRIP))
		}

	val place by rememberUpdatedState { at: Offset, size: IntSize ->
		now().with(strip, channel.range.at(1f - (at.y / size.height).coerceIn(0f, 1f)))
	}

	Canvas(
		Modifier
			.width(Sizes.strip)
			.height(Sizes.square)
			.clip(RoundedCornerShape(Radius.small))
			.border(1.dp, palette.border, RoundedCornerShape(Radius.small))
			.dragged({ at, size -> onNumbers(place(at, size)) }, onSettle)
			.testTag("colour-strip"),
	) {
		drawImage(
			picture,
			dstOffset = IntOffset.Zero,
			dstSize = IntSize(size.width.toInt(), size.height.toInt()),
			filterQuality = FilterQuality.Low,
		)

		val high = 6.dp.toPx()

		val y =
			((1f - channel.range.share(numbers[strip])) * size.height).coerceIn(
				high / 2,
				size.height - high / 2,
			)

		val corner = CornerRadius(2.dp.toPx())

		drawRoundRect(
			Color.Black,
			Offset(0.5.dp.toPx(), y - high / 2 - 1.dp.toPx()),
			Size(size.width - 1.dp.toPx(), high + 2.dp.toPx()),
			corner,
			style = Stroke(1.dp.toPx()),
		)
		drawRoundRect(
			Color.White,
			Offset(1.5.dp.toPx(), y - high / 2),
			Size(size.width - 3.dp.toPx(), high),
			corner,
			style = Stroke(1.5.dp.toPx()),
		)
	}
}

/**
 * The colour as it is over the colour as it was, each as much there as its opacity says, where it has one;
 * pressing the one it was goes back to it.
 */
@Composable
private fun Swatches(
	colour: Rgb,
	before: Rgb,
	opacity: Float?,
	opacityBefore: Float?,
	onBack: () -> Unit,
) {
	val palette = LocalPalette.current
	val shape = RoundedCornerShape(Radius.medium)
	val half = Modifier.fillMaxWidth().height(Sizes.swatch / 2)

	Column(
		Modifier.width(Sizes.swatch * 2).clip(shape).border(1.dp, palette.border, shape),
	) {
		Box(half.shown(colour, opacity).testTag("colour-new"))
		Tip("Go back to this color") {
			Box(
				half
					.shown(before, opacityBefore)
					.clickable(onClick = onBack)
					.testTag("colour-current"),
			)
		}
	}
}

/** [colour] behind this: all of it where it has no [opacity], and otherwise as much as that says, over squares. */
private fun Modifier.shown(colour: Rgb, opacity: Float?): Modifier =
	if (opacity == null)
		background(colour.color())
	else
		drawBehind {
			checkered()
			drawRect(colour.color(opacity))
		}

/**
 * One of the model's numbers: whether it is the strip's, its name, the number to type, and under them a track of
 * what the colour would be at every value of it, dragged along to set it.
 */
@Composable
private fun ChannelRow(
	model: ColourModel,
	index: Int,
	numbers: Numbers,
	onStrip: Boolean,
	onChoose: () -> Unit,
	onSettle: () -> Unit,
	onKey: (KeyEvent) -> Boolean,
	onValue: (Float) -> Unit,
) {
	val type = LocalType.current
	val channel = model.channels[index]
	// The track shows the colour with this one number changed: so it changes with the others, and not with this.
	val shown = model.onStrip(index, channel.range.start, numbers)

	val track =
		remember(model, index, shown) {
			bitmapOf(Sizes.STRIP, 1, model.strip(index, numbers, Sizes.STRIP).reversedArray())
		}

	Numbered(
		channel,
		numbers[index],
		"channel-$index",
		"slider-$index",
		onValue,
		onSettle,
		onKey,
		{
			// The name is the button's: pressing either puts the channel on the strip.
			Tip(
				"Put ${channel.name.lowercase()} on the strip beside the square",
				Modifier.weight(1f),
			) {
				Row(
					Modifier
						.clip(RoundedCornerShape(Radius.small))
						.clickable(onClick = onChoose)
						.testTag("strip-$index"),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.s),
				) {
					Radio(onStrip, RADIO)
					Text(channel.name, style = type.body, maxLines = 1)
				}
			}
		},
	) { size ->
		drawImage(
			track,
			dstSize = IntSize(size.width.toInt(), size.height.toInt()),
			filterQuality = FilterQuality.Low,
		)
	}
}

/**
 * How much of [colour] there is, [opacity] from none at nought to all of it at one, typed in hundredths: under it
 * a track of the colour from none of it to all of it, over squares, dragged along to set it.
 */
@Composable
private fun Opacity(
	colour: Rgb,
	opacity: Float,
	onOpacity: (Float) -> Unit,
	onSettle: () -> Unit,
	onKey: (KeyEvent) -> Boolean,
) {
	Numbered(
		OPACITY,
		opacity * 100f,
		"opacity",
		"opacity-slider",
		{ onOpacity(it / 100f) },
		onSettle,
		onKey,
		{
			Box(Modifier.width(RADIO))
			Text(OPACITY.name, Modifier.weight(1f), style = LocalType.current.body, maxLines = 1)
		},
	) { size ->
		checkered(size)
		drawRect(
			Brush.horizontalGradient(listOf(colour.color(0f), colour.color()), endX = size.width),
			size = size,
		)
	}
}

/**
 * A number that is typed and dragged: [name], then [value] to type (tagged [field]) and what follows it, and under
 * them a track (tagged [slider]) that [track] draws, of the size it is given, with a point under it at the value,
 * dragged along to set it. What [channel] says of the number is how it is written and what it is chosen between.
 */
@Composable
private fun Numbered(
	channel: Channel,
	value: Float,
	field: String,
	slider: String,
	onValue: (Float) -> Unit,
	onSettle: () -> Unit,
	onKey: (KeyEvent) -> Boolean,
	name: @Composable RowScope.() -> Unit,
	track: DrawScope.(Size) -> Unit,
) {
	val type = LocalType.current
	val palette = LocalPalette.current
	// As they are when the pointer moves: the track is set up once.
	val set by rememberUpdatedState(onValue)
	val settle by rememberUpdatedState(onSettle)

	Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.s),
		) {
			name()
			// What is being typed is of this number, and not of another model's in its place.
			key(channel) {
				NumberField(
					value,
					channel.places,
					channel::within,
					Modifier.width(NUMBER).testTag(field),
					height = BOX,
					style = type.muted.tabular().copy(color = palette.text),
					onKey = onKey,
					onLeave = onSettle,
					onValue = onValue,
				)
			}
			Text(channel.unit, Modifier.width(LETTER), style = type.muted)
		}
		Canvas(
			Modifier
				.fillMaxWidth()
				.height(TRACK + THUMB)
				.dragged(
					{ at, size -> set(channel.range.at((at.x / size.width).coerceIn(0f, 1f))) },
					{ settle() },
				).testTag(slider),
		) {
			val high = TRACK.toPx()
			val corner = CornerRadius(high / 2)

			clipPath(
				Path().apply {
					addRoundRect(RoundRect(Rect(Offset.Zero, Size(size.width, high)), corner))
				},
			) {
				track(Size(size.width, high))
			}
			drawRoundRect(
				palette.border,
				size = Size(size.width, high),
				cornerRadius = corner,
				style = Stroke(1.dp.toPx()),
			)

			// What is dragged: a point under the track at the value, light with a dark edge to show on anything.
			val at = channel.range.share(value) * size.width
			val half = THUMB.toPx() * 0.7f

			val thumb =
				Path().apply {
					moveTo(at, high - 2.dp.toPx())
					lineTo(at + half, size.height)
					lineTo(at - half, size.height)
					close()
				}

			drawPath(thumb, Color.White)
			drawPath(thumb, Color.Black, style = Stroke(1.dp.toPx()))
		}
	}
}

/** The colour as it is written, `#rrggbb`: what is typed is the colour as soon as it is one. */
@Composable
private fun Hex(
	colour: Rgb,
	onColour: (Rgb) -> Unit,
	onSettle: () -> Unit,
	onEnter: () -> Unit,
	onKey: (KeyEvent) -> Boolean,
) {
	val type = LocalType.current
	var typing by remember { mutableStateOf<String?>(null) }

	Row(
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s),
	) {
		Box(Modifier.width(RADIO))
		Text("Hex", Modifier.weight(1f), style = type.body)
		Field(
			typing ?: colour.hex.removePrefix("#"),
			{ typed ->
				typing = typed
				Rgb.read(typed)?.let(onColour)
			},
			Modifier.width(NUMBER + Space.xl).testTag("hex"),
			height = BOX,
			onLeave = {
				typing = null
				onSettle()
			},
			onKey = { event ->
				onKey(event) ||
					(event.type == KeyEventType.KeyDown && event.key == Key.Enter).also { entered ->
						if (entered)
							onEnter()
					}
			},
			style = type.mono,
		)
		Box(Modifier.width(LETTER))
	}
}

/** What a model is and what it is good for, said under the pointer. */
private fun ColourModel.told(): String =
	when (this) {
		ColourModel.Hsv ->
			"Hue, saturation and value: pick a hue, then how strong and how bright it is. " +
				"Two colors with the same value can still look unequally bright, as yellow and blue do."
		ColourModel.Rgb ->
			"Red, green and blue from 0 to 255, as the color is written. " +
				"Use it to copy a color exactly from somewhere else."
		ColourModel.Oklch ->
			"Lightness, chroma (how strong) and hue, measured the way the eye sees them. " +
				"Colors with the same lightness look equally light whatever their hue, " +
				"so an even ramp from dark to light is easy to make."
		ColourModel.Oklab ->
			"The same measure as OKLCH, with hue and chroma written as two directions: " +
				"green to red, and blue to yellow. " +
				"Use it to make a color warmer or cooler without changing how light it looks."
	}

/** How much of a colour there is, as it is typed: in hundredths, as a channel's number is. */
private val OPACITY = Channel("Opacity", "A", 0f, 100f, unit = "%")

/** How wide a number is given, and how high its track and what is dragged along it are. */
private val NUMBER = 68.dp
private val BOX = 24.dp
private val TRACK = 12.dp
private val THUMB = 8.dp

/** How wide the ring before a channel's name is, and so what a row with none leaves before its own. */
private val RADIO = 16.dp

/** How wide what follows a number is given: the rows' fields then line up. */
private val LETTER = 14.dp
