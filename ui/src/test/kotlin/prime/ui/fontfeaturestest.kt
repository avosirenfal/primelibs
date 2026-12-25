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
import java.nio.ByteBuffer
import kotlinx.collections.immutable.toPersistentMap
import org.jetbrains.skia.Surface
import org.junit.jupiter.api.Assertions.assertArrayEquals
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

	@Test
	fun aFeatureIsAsTheShaperHasItUntilItIsAsked_AndSaidOnlyWhereItIsAskedToBeOtherwise() {
		val calt = FeatureTag.of("calt")!!
		val zero = FeatureTag.of("zero")!!
		val none = FontFeatures()

		// On of itself, the one; off, the other.
		assertEquals(1, none[calt])
		assertEquals(0, none[zero])
		assertEquals("calt 0, zero 1", none.with(calt, 0).with(zero, 1).settings)
		// Asked to be as it is of itself, a feature is not said at all.
		assertEquals(none, none.with(calt, 0).with(calt, 1))
		assertEquals(none, none.with(zero, 1).with(zero, 0))
		assertEquals(
			features("liga" to 0, "clig" to 0),
			none.with(FeatureTag.Ligatures.take(2), false),
		)
		assertEquals(features("cv04" to 2), none.with(FeatureTag.of("cv04")!!, 2))
	}

	/** A table of features called [features], each with the number of its name where it has one. */
	private fun listed(vararg features: Pair<String, Int?>): ByteArray =
		ByteBuffer
			.allocate(10 + 2 + features.size * 6 + features.size * 8)
			.apply {
				putShort(1)
					.putShort(0)
					.putShort(0)
					.putShort(10)
					.putShort(0)
				putShort(features.size.toShort())
				features.forEachIndexed { index, (name, _) ->
					put(name.toByteArray(Charsets.ISO_8859_1))
					putShort((2 + features.size * 6 + index * 8).toShort())
				}
				// Each feature: where its parameters are (after it, or nowhere), no lookups, and the parameters.
				features.forEach { (_, named) ->
					putShort(
						if (named ==
							null
						) 0 else 4,
					).putShort(0).putShort(0).putShort((named ?: 0).toShort())
				}
			}.array()

	/** A table of names: each number's, as Windows has it in English. */
	private fun named(vararg names: Pair<Int, String>): ByteArray {
		val strings = names.map { it.second.toByteArray(Charsets.UTF_16BE) }

		return ByteBuffer
			.allocate(6 + names.size * 12 + strings.sumOf { it.size })
			.apply {
				putShort(0).putShort(names.size.toShort()).putShort((6 + names.size * 12).toShort())
				names.forEachIndexed { index, (number, _) ->
					putShort(3).putShort(1).putShort(0x409).putShort(number.toShort())
					putShort(strings[index].size.toShort())
					putShort(strings.take(index).sumOf { it.size }.toShort())
				}
				strings.forEach { put(it) }
			}.array()
	}

	@Test
	fun aFontsFeaturesAreReadFromItsTables_EachOnceAndASetByTheNameTheFontGivesIt() {
		val tables =
			mapOf(
				"GSUB" to
					listed(
						"zero" to null,
						"ss02" to 260,
						"calt" to null,
						"calt" to null,
						"cv01" to null,
					),
				"GPOS" to listed("kern" to null),
				"name" to named(1 to "A Font", 260 to "Closed construction"),
			)

		assertEquals(
			listOf(
				Offered(FeatureTag.of("calt")!!),
				Offered(FeatureTag.of("cv01")!!),
				Offered(FeatureTag.of("kern")!!),
				Offered(FeatureTag.of("ss02")!!, "Closed construction"),
				Offered(FeatureTag.of("zero")!!),
			),
			offered(tables::get),
		)
		// A font with no such tables has none, and one whose table is cut short is not read past its end.
		assertEquals(emptyList<Offered>(), offered { null })
		assertEquals(
			emptyList<Offered>(),
			offered { name -> tables[name]?.copyOf(14).takeIf { name == "GSUB" } },
		)
	}

	@Test
	fun theSystemsDefaultFontSaysWhatItHas_AndIsTheSameFontPutTogetherFromItsTables() {
		// Whatever it has: asked twice, the same, and nothing thrown.
		assertEquals(featuresOf(null), featuresOf(null))

		regular(null)?.use { face ->
			face.tables()?.let { tables ->
				val again =
					org.jetbrains.skia.FontMgr.default
						.makeFromData(
							org.jetbrains.skia.Data
								.makeFromBytes(sfnt(tables)),
						)

				assertEquals(face.glyphsCount, again?.glyphsCount)
				assertEquals(face.familyName, again?.familyName)
			}
		}
	}

	@Test
	fun tablesArePutTogetherAsAFontFile_EachWhereItsDirectorySaysAndBegunOnAFourthByte() {
		val tables =
			mapOf(
				"head" to ByteArray(5) { (it + 1).toByte() },
				"GSUB" to ByteArray(8) { 0x11 },
				"glyf" to ByteArray(3) { 0x22 },
			)

		val file = sfnt(tables)
		val read = ByteBuffer.wrap(file)

		assertEquals(0x00010000, read.getInt(0))
		assertEquals(3, read.getShort(4).toInt())
		// Two is the largest power of two in three: sixteen times it, its logarithm, and what is left over.
		assertEquals(listOf(32, 1, 16), listOf(6, 8, 10).map { read.getShort(it).toInt() })

		val found =
			(0 until 3).associate { index ->
				val at = 12 + index * 16
				val place = read.getInt(at + 8)
				val length = read.getInt(at + 12)

				assertEquals(0, place % 4)
				String(file, at, 4, Charsets.ISO_8859_1) to
					(file.copyOfRange(place, place + length) to read.getInt(at + 4))
			}

		assertEquals(listOf("GSUB", "glyf", "head"), found.keys.toList())
		tables.forEach { (name, bytes) -> assertArrayEquals(bytes, found.getValue(name).first) }
		// A sum is of four bytes at a time, the last filled out: 01020304 and 05000000.
		assertEquals(0x01020304 + 0x05000000, found.getValue("head").second)
		assertEquals(0x4F54544F, ByteBuffer.wrap(sfnt(mapOf("CFF " to ByteArray(1)))).getInt(0))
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
