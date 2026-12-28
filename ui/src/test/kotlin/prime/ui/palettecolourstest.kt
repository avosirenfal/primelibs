package prime.ui

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

class PaletteColoursTest {
	private val odd = Color(0xFF123456)

	@Test
	fun everyColourOfThePaletteIsNamedOnce() {
		// A colour is a number as it is compiled; whether the palette is dark is the one field that is not.
		val colours = Palette::class.java.declaredFields.count { it.type == Long::class.java }

		assertEquals(colours, PaletteColour.entries.size)
		assertEquals(
			colours,
			PaletteColour.entries
				.map { Palette.Light.with(it, odd) }
				.distinct()
				.size,
		)
	}

	@Test
	fun eachWritesTheColourItReadsAndNoOther() {
		PaletteColour.entries.forEach { which ->
			val made = Palette.Dark.with(which, odd)

			assertEquals(odd, made[which], which.name)
			PaletteColour.entries.filter { it != which }.forEach {
				assertEquals(Palette.Dark[it], made[it], "${which.name} changed ${it.name}")
			}
		}
	}

	@Test
	fun aPaletteReadsAsItWasWrittenAndKeepsWhatIsLeftOutOrMiswritten() {
		val made =
			Palette.Dark.with(PaletteColour.Accent, odd).with(
				PaletteColour.Hover,
				odd.copy(
					alpha =
						0x80 / 255f,
				),
			)

		assertEquals(made, Palette.Dark.reading(made.written()))
		assertEquals("#123456", made.written().getValue("Accent"))
		assertEquals("#12345680", made.written().getValue("Hover"))
		assertEquals(
			Palette.Light.with(PaletteColour.Text, odd),
			Palette.Light.reading(
				mapOf(
					"Text" to "123456",
					"Accent" to "blue",
					"Nothing" to "#000000",
				),
			),
		)
	}
}
