package prime.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.Paragraph
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import kotlinx.collections.immutable.toPersistentMap
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A font's features, as they are written and as Compose's text hears them (fontfeatures.kt). */
@OptIn(ExperimentalTestApi::class)
class FontFeaturesTest {
	private fun features(vararg asked: Pair<String, Int>) =
		FontFeatures(
			asked
				.associate { (name, value) ->
					FeatureTag.of(name)!! to value
				}.toPersistentMap(),
		)

	@Test
	fun whatIsWrittenIsReadInAnyOfItsSpellings_TheLaterOfTwoHavingItsWay() {
		assertEquals(
			features("zero" to 1, "ss01" to 1, "kern" to 0, "calt" to 0),
			FontFeatures.of("zero, +ss01  -kern calt -calt"),
		)
		assertEquals(
			features("cv04" to 2, "cv05" to 3, "liga" to 0, "zero" to 1),
			FontFeatures.of("cv04=2, cv05 3, \"liga\" 0 zero"),
		)
		// What is no tag is left out, and nothing asked is nothing.
		assertEquals(features("zero" to 1), FontFeatures.of("zero bogus! -x toolong 12"))
		assertNull(FontFeatures.of("  ").settings)
		assertNull(FeatureTag.of("liga "))
	}

	@Test
	fun featuresAreSaidInTheOneSpellingThatIsHeard_AndSomeAreOffUnlessAskedFor() {
		assertEquals("zero 1, kern 0, cv04 2", FontFeatures.of("zero -kern cv04=2").settings)
		assertEquals(
			features("liga" to 0, "clig" to 0, "calt" to 1, "zero" to 1),
			FontFeatures.of("zero calt").unless(FeatureTag.Ligatures),
		)
	}

	/**
	 * That the spelling is heard: a kerned pair is set closer than its letters apart in the system's default font,
	 * and no closer with kerning turned off. Nothing is found out where that font kerns nothing.
	 */
	@Test
	@Suppress("DEPRECATION")
	fun whatIsSaidIsHeardByTheTextThatIsDrawn() =
		runComposeUiTest {
			fun width(settings: String?): Float =
				Paragraph(
					"AVAVAVAVAVAV To To To",
					TextStyle(
						color = Color.Black,
						fontFamily = FontFamily.Default,
						fontSize = 40.sp,
						fontFeatureSettings = settings,
					),
					constraints = Constraints(),
					density = Density(1f),
					fontFamilyResolver = createFontFamilyResolver(),
				).also { it.paint(Surface.makeRasterN32Premul(8, 8).canvas.asComposeCanvas()) }
					.maxIntrinsicWidth

			val usual = width(null)
			val off = width(FontFeatures.of("-kern").settings)

			assertTrue(off >= usual)
			assertEquals(usual, width(FontFeatures.of("kern").settings))
			// The spellings that are not heard, for whoever would write one by hand.
			assertEquals(usual, width("-kern"))
			assertEquals(usual, width("\"kern\" 0"))
			assertFalse(off < usual)
		}
}
