package prime.colour

import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** A colour as it is written, colours as light, and the ways of saying one in three numbers. */
class ColourTest {
	private val samples =
		listOf(
			"#000000",
			"#ffffff",
			"#ff0000",
			"#00ff00",
			"#0000ff",
			"#808080",
			"#3a6ea5",
			"#c8a04b",
			"#010203",
		).map(Rgb::of)

	private fun assertNear(
		expected: Float,
		actual: Float,
		within: Float,
		what: String = "",
	) = assertTrue(abs(expected - actual) <= within, "$what: $actual is not $expected")

	@Test
	fun `a colour is written as it is read`() {
		val colour = Rgb(0x3a, 0x6e, 0xa5)

		assertEquals("#3a6ea5", colour.hex)
		assertEquals(0x3a6ea5, colour.packed)
		assertEquals(listOf(0x3a, 0x6e, 0xa5), listOf(colour.red, colour.green, colour.blue))
		assertEquals(colour, Rgb.read(" 3A6EA5 "))
		assertEquals(colour, Rgb.read("#3a6ea5"))
		// A channel past what eight bits hold is the most or the least they do.
		assertEquals(Rgb.of("#ff0080"), Rgb(300, -4, 128))
		for (other in listOf("", "#3a6e", "3a6ea5ff", "#gggggg", "-3a6ea"))
			assertNull(Rgb.read(other), other)
		assertEquals("\"#3a6ea5\"", Json.encodeToString(Rgb.serializer(), colour))
		assertEquals(colour, Json.decodeFromString(Rgb.serializer(), "\"3a6ea5\""))
		assertThrows<SerializationException> {
			Json.decodeFromString(Rgb.serializer(), "\"blue\"")
		}
	}

	@Test
	fun `every model says every colour and says it back`() {
		for (model in ColourModel.all)
			for (colour in samples) {
				val numbers = model.of(LinearColour.of(colour))

				assertEquals(colour, model.colour(numbers).rgb(), "${model.label} of ${colour.hex}")
				assertEquals(
					numbers,
					model.fitted(numbers),
					"${model.label} of ${colour.hex} is shown",
				)
				model.channels.forEachIndexed { index, channel ->
					assertTrue(
						numbers[index] in channel.range.start - 1e-3f..channel.range.endInclusive + 1e-3f,
						"${channel.name} of ${colour.hex} in ${model.label}: ${numbers[index]}",
					)
				}
			}
	}

	@Test
	fun `known colours have their known numbers`() {
		val white = ColourModel.Oklab.of(LinearColour.of(Rgb.of("#ffffff")))

		assertNear(100f, white.first, 0.01f, "white's lightness")
		assertNear(0f, white.second, 1e-3f, "white's a")
		assertNear(0f, white.third, 1e-3f, "white's b")

		val red = ColourModel.Oklch.of(LinearColour.of(Rgb.of("#ff0000")))

		assertNear(62.8f, red.first, 0.05f, "red's lightness")
		assertNear(0.2577f, red.second, 0.0005f, "red's chroma")
		assertNear(29.23f, red.third, 0.05f, "red's hue")

		fun rounded(numbers: Numbers) =
			listOf(numbers.first, numbers.second, numbers.third).map(Math::round)

		assertEquals(
			listOf(210, 50, 100),
			rounded(ColourModel.Hsv.of(LinearColour.of(Rgb.of("#80bfff")))),
		)
		assertEquals(
			listOf(58, 110, 165),
			rounded(ColourModel.Rgb.of(LinearColour.of(Rgb.of("#3a6ea5")))),
		)
		// A gray has no hue, whichever way it is asked.
		assertEquals(0f, ColourModel.Oklch.of(LinearColour.of(Rgb.of("#808080"))).third)
		assertEquals(0f, ColourModel.Hsv.of(LinearColour.of(Rgb.of("#808080"))).first)
		// Half as sRGB writes it is about a fifth of the light.
		assertNear(0.2140f, decoded(0.5f), 1e-3f)
		assertNear(0.5f, encoded(decoded(0.5f)), 1e-5f)
	}

	@Test
	fun `a colour sRGB cannot show is fitted to the nearest of its hue that it can`() {
		val vivid = Numbers(70f, 0.39f, 150f)
		val colour = ColourModel.Oklch.colour(vivid)

		assertFalse(colour.shown)
		assertTrue(colour.fitted().shown)

		val fitted = ColourModel.Oklch.fitted(vivid)

		assertNear(70f, fitted.first, 0.2f, "its lightness is kept")
		assertEquals(150f, fitted.third, "its hue is kept")
		assertTrue(fitted.second in 0.1f..0.3f, "it is as strong as shows: ${fitted.second}")
		assertEquals(ColourModel.Oklch.colour(fitted).rgb(), colour.rgb())
		// Brighter than white is light there is, and is not shown: white is what is kept of it.
		assertEquals(Rgb.of("#ffffff"), LinearColour(4f, 4f, 4f).rgb())
		assertFalse(LinearColour(4f, 4f, 4f).shown)
	}

	@Test
	fun `a gray keeps the hue it was chosen with`() {
		// No saturation: the hue says nothing of the colour, and is still what was asked.
		assertEquals(Numbers(200f, 0f, 50f), ColourModel.Hsv.fitted(Numbers(200f, 0f, 50f)))
		// An angle turns round; the others stop at their ends.
		assertEquals(Numbers(10f, 100f, 0f), ColourModel.Hsv.within(Numbers(370f, 140f, -3f)))
	}

	@Test
	fun `the square and the strip are of the channels the model says`() {
		val size = 33
		val field = ColourModel.Hsv.field(strip = 0, value = 0f, size = size)

		// Saturation across, value up: white at the top left, red at the top right, black along the bottom.
		assertEquals(0xffffffff.toInt(), field[0])
		assertEquals(0xffff0000.toInt(), field[size - 1])
		assertEquals(0xff000000.toInt(), field[size * (size - 1)])
		assertEquals(0xff000000.toInt(), field[size * size - 1])

		// OKLCH with its hue on the strip: stronger to the right, lighter up.
		assertEquals(1 to 0, ColourModel.Oklch.square(2))
		assertEquals(1 to 2, ColourModel.Rgb.square(0))

		// The hue's strip is every hue, whatever is being chosen; another channel's is of that colour.
		val gray = Numbers(0f, 0f, 50f)
		val hues = ColourModel.Hsv.strip(0, gray, 7)

		assertEquals(0xffff0000.toInt(), hues.first())
		assertEquals(0xffff0000.toInt(), hues.last())
		assertEquals(0xff00ffff.toInt(), hues[3])

		val values = ColourModel.Hsv.strip(2, gray, 5)

		assertEquals(0xffffffff.toInt(), values.first())
		assertEquals(0xff000000.toInt(), values.last())
	}
}
