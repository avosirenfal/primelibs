package prime.colour

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/*
 * Colour as it is chosen: a colour as light, and the ways of saying one in three numbers (red, green and blue;
 * hue, saturation and value; OKLab; OKLCH). Nothing here draws; what chooses a colour on screen is given all it
 * shows by this, and has no arithmetic of its own for any one way of saying a colour.
 *
 * A colour that is kept is eight bits a channel of sRGB ([Rgb]). What is here is not bounded so: a [LinearColour]
 * may be brighter than white or outside what sRGB can show. That is where colours brighter than a screen's white
 * (HDR) fit when a program comes to keep them: the choosing would not change, only what a colour is kept as, and
 * [LinearColour.rgb], which is the one place a colour is brought within sRGB.
 */

/**
 * A colour as light: how much of sRGB's red, green and blue, in proportion to the light itself (not as sRGB writes
 * them), nought being none and one being a screen's white. They may be more than one, which is brighter than white,
 * and less than nought, which is a colour sRGB has no way to show.
 */
data class LinearColour(
	val red: Float,
	val green: Float,
	val blue: Float,
) {
	/** Whether sRGB can show it. */
	val shown: Boolean
		get() = listOf(red, green, blue).all { it in -GAMUT_SLACK..1f + GAMUT_SLACK }

	/**
	 * This, where sRGB can show it; otherwise the colour as light and of the same hue that it can, as strong as it
	 * can show.
	 */
	fun fitted(): LinearColour {
		if (shown)
			return this

		val (lightness, chroma, hue) = ColourModel.Oklch.of(this)
		val light = lightness.coerceIn(0f, 100f)

		fun at(strength: Float) = ColourModel.Oklch.colour(Numbers(light, strength, hue))

		// The strongest that shows, found by halving: a colour of no strength is a gray, which always shows.
		val strongest =
			(1..FITTING_STEPS)
				.fold(0f to chroma) { (low, high), _ ->
					val middle = (low + high) / 2

					if (at(middle).shown)
						middle to high
					else
						low to middle
				}.first

		return at(strongest)
	}

	/** This as it is kept: the nearest colour sRGB shows, eight bits a channel. */
	fun rgb(): Rgb =
		fitted().let { fit ->
			fun channel(light: Float) = (encoded(light.coerceIn(0f, 1f)) * 255f).roundToInt()

			Rgb(channel(fit.red), channel(fit.green), channel(fit.blue))
		}

	companion object {
		fun of(rgb: Rgb): LinearColour =
			LinearColour(
				decoded(rgb.red / 255f),
				decoded(rgb.green / 255f),
				decoded(rgb.blue / 255f),
			)

		/** How far outside nought to one a channel may be and still be shown: less than an eight-bit step. */
		private const val GAMUT_SLACK = 0.0005f
		private const val FITTING_STEPS = 16
	}
}

/** An amount of light as sRGB writes it. Above one, and below nought, it goes on as it does within. */
fun encoded(light: Float): Float =
	when {
		light < 0f -> -encoded(-light)
		light <= 0.0031308f -> light * 12.92f
		else -> 1.055f * light.pow(1f / 2.4f) - 0.055f
	}

/** What sRGB writes, as the amount of light it stands for. */
fun decoded(written: Float): Float =
	when {
		written < 0f -> -decoded(-written)
		written <= 0.04045f -> written / 12.92f
		else -> ((written + 0.055f) / 1.055f).pow(2.4f)
	}

/** Three numbers that say a colour in some [ColourModel], in the order of its channels. */
data class Numbers(
	val first: Float,
	val second: Float,
	val third: Float,
) {
	operator fun get(channel: Int): Float =
		when (channel) {
			0 -> first
			1 -> second
			else -> third
		}

	/** These with the number of [channel] made [value]. */
	fun with(channel: Int, value: Float): Numbers =
		when (channel) {
			0 -> copy(first = value)
			1 -> copy(second = value)
			else -> copy(third = value)
		}
}

/**
 * One of the three numbers of a [ColourModel]: what it is called, in full and in a letter; the [least] and the
 * [most] it is chosen between; how many places after the point it is written to; and what follows it where it is
 * written. A channel that [turns] is an angle: its most is its least again.
 */
data class Channel(
	val name: String,
	val letter: String,
	val least: Float,
	val most: Float,
	val places: Int = 0,
	val unit: String = "",
	val turns: Boolean = false,
) {
	/** What it is chosen between. */
	val range: ClosedFloatingPointRange<Float> get() = least..most

	/** [value] as it is written. */
	fun written(value: Float): String = "%.${places}f".format(value + 0f)

	/** [value] brought within what the channel is chosen between: turned round, where it turns. */
	fun within(value: Float): Float =
		if (turns)
			least + (value - least).mod(most - least)
		else
			value.coerceIn(least, most)
}

/**
 * A way of saying a colour in three numbers. Each says what its numbers are ([channels]), turns a colour into them
 * and back, and says how it is best chosen in: which number is the strip beside the square ([strip]).
 */
sealed class ColourModel(
	val label: String,
	val channels: PersistentList<Channel>,
	/** The channel chosen along the strip, until another is asked for. */
	val strip: Int,
) {
	abstract fun of(colour: LinearColour): Numbers

	abstract fun colour(numbers: Numbers): LinearColour

	/**
	 * The two channels the square is of where the strip is of [strip]: the one across it, and the one up it.
	 */
	open fun square(strip: Int): Pair<Int, Int> =
		channels.indices.filter { it != strip }.let { (across, up) -> across to up }

	/**
	 * What the strip shows at [value] of the channel [strip], where the colour being chosen is [numbers]: that
	 * colour with the one number changed. A model whose strip would then show nothing of the channel (a hue, of a
	 * colour that is gray) says otherwise.
	 */
	open fun onStrip(strip: Int, value: Float, numbers: Numbers): Numbers =
		numbers.with(strip, value)

	/** [numbers], each brought within what its channel is chosen between. */
	fun within(numbers: Numbers): Numbers =
		channels.foldIndexed(numbers) { index, kept, channel ->
			kept.with(index, channel.within(kept[index]))
		}

	/**
	 * The numbers nearest [numbers] that say a colour sRGB can show: themselves, where they do. A hue is kept as
	 * it is given where what is shown has none of its own, so that a gray does not forget the hue it was chosen
	 * with.
	 */
	fun fitted(numbers: Numbers): Numbers {
		val asked = within(numbers)
		val colour = colour(asked)

		return if (colour.shown)
			asked
		else
			of(colour.fitted()).let { fit ->
				channels.foldIndexed(fit) { index, kept, channel ->
					if (channel.turns)
						kept.with(index, asked[index])
					else
						kept
				}
			}
	}

	/**
	 * The square, as a picture [size] pixels a side, rows of 0xAARRGGBB from the top: the channel across it from
	 * its least at the left, the channel up it from its least at the bottom, and the channel [strip] at [value].
	 * Where sRGB cannot show a colour, the nearest it can is shown, hatched.
	 */
	fun field(strip: Int, value: Float, size: Int): IntArray {
		val (across, up) = square(strip)
		val pinned = Numbers(0f, 0f, 0f).with(strip, value)

		return IntArray(size * size) { at ->
			val x = at % size
			val y = at / size

			val colour =
				colour(
					pinned
						.with(across, channels[across].range.at(x / (size - 1f)))
						.with(up, channels[up].range.at(1f - y / (size - 1f))),
				)

			if (colour.shown)
				colour.rgb().opaque
			else
				colour.rgb().let {
					if ((x + y) % HATCH < HATCH / 2)
						it.opaque
					else
						it.dimmed
				}
		}
	}

	/**
	 * The strip, as a picture one pixel wide and [size] high from the top: the channel [strip] from its most at
	 * the top to its least at the bottom, the colour being chosen being [numbers].
	 */
	fun strip(strip: Int, numbers: Numbers, size: Int): IntArray =
		IntArray(size) { y ->
			colour(onStrip(strip, channels[strip].range.at(1f - y / (size - 1f)), numbers))
				.rgb()
				.opaque
		}

	/** Red, green and blue as sRGB writes them, each nought to 255. */
	data object Rgb : ColourModel(
		"RGB",
		listOf("Red" to "R", "Green" to "G", "Blue" to "B")
			.map { (name, letter) -> Channel(name, letter, 0f, 255f) }
			.toPersistentList(),
		strip = 0,
	) {
		override fun of(colour: LinearColour): Numbers =
			Numbers(
				encoded(colour.red) * 255f,
				encoded(colour.green) * 255f,
				encoded(colour.blue) * 255f,
			)

		override fun colour(numbers: Numbers): LinearColour =
			LinearColour(
				decoded(numbers.first / 255f),
				decoded(numbers.second / 255f),
				decoded(numbers.third / 255f),
			)
	}

	/** Hue in degrees, and saturation and value in hundredths, of the colour as sRGB writes it. */
	data object Hsv : ColourModel(
		"HSV",
		persistentListOf(
			Channel("Hue", "H", 0f, 360f, unit = "°", turns = true),
			Channel("Saturation", "S", 0f, 100f, unit = "%"),
			Channel("Value", "V", 0f, 100f, unit = "%"),
		),
		strip = 0,
	) {
		override fun of(colour: LinearColour): Numbers {
			val red = encoded(colour.red)
			val green = encoded(colour.green)
			val blue = encoded(colour.blue)
			val most = maxOf(red, green, blue)
			val span = most - minOf(red, green, blue)

			val hue =
				when {
					span <= 0f -> 0f
					most == red -> 60f * ((green - blue) / span).mod(6f)
					most == green -> 60f * ((blue - red) / span + 2f)
					else -> 60f * ((red - green) / span + 4f)
				}

			return Numbers(
				hue,
				if (most <= 0f)
					0f
				else
					span / most * 100f,
				most * 100f,
			)
		}

		override fun colour(numbers: Numbers): LinearColour {
			val sector = (numbers.first / 60f).mod(6f)
			val value = numbers.third / 100f
			val chroma = value * numbers.second / 100f
			val middle = chroma * (1f - abs(sector.mod(2f) - 1f))
			val lift = value - chroma

			val (red, green, blue) =
				when (sector.toInt()) {
					0 -> Triple(chroma, middle, 0f)
					1 -> Triple(middle, chroma, 0f)
					2 -> Triple(0f, chroma, middle)
					3 -> Triple(0f, middle, chroma)
					4 -> Triple(middle, 0f, chroma)
					else -> Triple(chroma, 0f, middle)
				}

			return LinearColour(decoded(red + lift), decoded(green + lift), decoded(blue + lift))
		}

		// Every hue at its strongest and brightest, whatever is being chosen: a gray's strip would be gray.
		override fun onStrip(strip: Int, value: Float, numbers: Numbers): Numbers =
			if (strip == 0)
				Numbers(value, 100f, 100f)
			else
				super.onStrip(strip, value, numbers)
	}

	/**
	 * OKLab: lightness in hundredths, and how far from gray toward red (from green) and toward yellow (from blue).
	 * Equal steps in it look equal, which they do not in the numbers sRGB writes.
	 */
	data object Oklab : ColourModel(
		"OKLab",
		persistentListOf(
			Channel("Lightness", "L", 0f, 100f, 1, "%"),
			Channel("Green to red", "a", -MOST_CHROMA, MOST_CHROMA, 3),
			Channel("Blue to yellow", "b", -MOST_CHROMA, MOST_CHROMA, 3),
		),
		strip = 0,
	) {
		override fun of(colour: LinearColour): Numbers {
			val (red, green, blue) = colour
			val long = cbrt(0.4122214708f * red + 0.5363325363f * green + 0.0514459929f * blue)
			val medium = cbrt(0.2119034982f * red + 0.6806995451f * green + 0.1073969566f * blue)
			val short = cbrt(0.0883024619f * red + 0.2817188376f * green + 0.6299787005f * blue)

			return Numbers(
				(0.2104542553f * long + 0.7936177850f * medium - 0.0040720468f * short) * 100f,
				1.9779984951f * long - 2.4285922050f * medium + 0.4505937099f * short,
				0.0259040371f * long + 0.7827717662f * medium - 0.8086757660f * short,
			)
		}

		override fun colour(numbers: Numbers): LinearColour {
			val (hundredths, a, b) = numbers
			val lightness = hundredths / 100f
			val long = (lightness + 0.3963377774f * a + 0.2158037573f * b).pow(3)
			val medium = (lightness - 0.1055613458f * a - 0.0638541728f * b).pow(3)
			val short = (lightness - 0.0894841775f * a - 1.2914855480f * b).pow(3)

			return LinearColour(
				4.0767416621f * long - 3.3077115913f * medium + 0.2309699292f * short,
				-1.2684380046f * long + 2.6097574011f * medium - 0.3413193965f * short,
				-0.0041960863f * long - 0.7034186147f * medium + 1.7076147010f * short,
			)
		}
	}

	/** OKLab said round its middle: lightness in hundredths, how far from gray, and which way in degrees. */
	data object Oklch : ColourModel(
		"OKLCH",
		persistentListOf(
			Channel("Lightness", "L", 0f, 100f, 1, "%"),
			Channel("Chroma", "C", 0f, MOST_CHROMA, 3),
			Channel("Hue", "h", 0f, 360f, 1, "°", turns = true),
		),
		strip = 2,
	) {
		override fun of(colour: LinearColour): Numbers =
			Oklab.of(colour).let { (lightness, a, b) ->
				val chroma = hypot(a, b)

				Numbers(
					lightness,
					chroma,
					// A gray has no hue: nought, and not whatever the last figures of its a and b happen to make.
					if (chroma < GRAY)
						0f
					else
						Math.toDegrees(atan2(b, a).toDouble()).toFloat().mod(360f),
				)
			}

		override fun colour(numbers: Numbers): LinearColour {
			val turn = Math.toRadians(numbers.third.toDouble())

			return Oklab.colour(
				Numbers(
					numbers.first,
					numbers.second * cos(turn).toFloat(),
					numbers.second * sin(turn).toFloat(),
				),
			)
		}

		// With the hue along the strip, the square is as it is drawn everywhere: stronger to the right, lighter up.
		override fun square(strip: Int): Pair<Int, Int> =
			if (strip == 2)
				1 to 0
			else
				super.square(strip)

		// Every hue at a lightness and a strength all of them have: a gray's strip would be gray.
		override fun onStrip(strip: Int, value: Float, numbers: Numbers): Numbers =
			if (strip == 2)
				Numbers(STRIP_LIGHTNESS, STRIP_CHROMA, value)
			else
				super.onStrip(strip, value, numbers)

		private const val GRAY = 1e-4f
		private const val STRIP_LIGHTNESS = 75f
		private const val STRIP_CHROMA = 0.125f
	}

	companion object {
		/**
		 * Every way there is, in the order they are offered. Made when first asked for: each of them is made after
		 * this is.
		 */
		val all: PersistentList<ColourModel> by lazy {
			persistentListOf(
				Hsv,
				Rgb,
				Oklch,
				Oklab,
			)
		}

		/** As far from gray as is chosen: a little past the strongest colour sRGB shows. */
		private const val MOST_CHROMA = 0.4f

		/** How many pixels a hatching's dark and light together are across. */
		private const val HATCH = 6
	}
}

/** The value [share] of the way along this, nought being its start and one its end. */
fun ClosedFloatingPointRange<Float>.at(share: Float): Float =
	start + (endInclusive - start) * share

/** How far along this [value] is, nought at its start and one at its end. */
fun ClosedFloatingPointRange<Float>.share(value: Float): Float =
	((value - start) / (endInclusive - start)).coerceIn(0f, 1f)

private val Rgb.opaque: Int get() = packed or (0xff shl 24)

/** This a little toward gray: one stripe of a hatching. */
private val Rgb.dimmed: Int
	get() = Rgb((red + 128) / 2, (green + 128) / 2, (blue + 128) / 2).opaque
