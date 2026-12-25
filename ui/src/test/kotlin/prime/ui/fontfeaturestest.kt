package prime.ui

import java.nio.ByteBuffer
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentSet
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** A font's features turned on and off by naming them anew in its own tables (fontfeatures.kt). */
class FontFeaturesTest {
	private fun tags(vararg names: String) =
		names.map { FeatureTag.of(it)!! }.toPersistentSet()

	/** A table of substitutions with [features] in its list, and something before and after the list. */
	private fun table(vararg features: String): ByteArray =
		ByteBuffer
			.allocate(14 + 2 + features.size * 6 + 3)
			.apply {
				putShort(1).putShort(0)
				// The scripts are before the list of features, and the lookups after it.
				putShort(10).putShort(14).putShort((16 + features.size * 6).toShort())
				putInt(0x5C5C5C5C)
				putShort(features.size.toShort())
				features.forEachIndexed { index, name ->
					put(name.toByteArray(Charsets.ISO_8859_1)).putShort((100 + index).toShort())
				}
				put(byteArrayOf(7, 8, 9))
			}.array()

	private fun ByteArray.features(): List<String> =
		(0 until (ByteBuffer.wrap(this).getShort(14).toInt())).map {
			String(this, 16 + it * 6, 4, Charsets.ISO_8859_1)
		}

	@Test
	fun whatIsWrittenIsReadAsTagsOnAndOff_TheLaterOfTwoHavingItsWay() {
		assertEquals(
			FontFeatures(tags("zero", "ss01"), tags("kern", "calt")),
			FontFeatures.of("zero, +ss01  -kern calt -calt"),
		)
		// What is no tag is left out, and nothing asked is nothing.
		assertEquals(FontFeatures(tags("zero")), FontFeatures.of("zero bogus! cv04=2 -x"))
		assertEquals(true, FontFeatures.of("  ").none)
		assertNull(FeatureTag.of("liga "))
	}

	@Test
	fun aFeatureTurnedOffIsNamedAsNothingAsksFor_AndOneTurnedOnAsWhatIsAlwaysAsked() {
		val font = table("aalt", "calt", "liga", "ss01", "zero", "zero")

		// Off: every feature of that name, and nothing else.
		assertEquals(
			listOf("aalt", "zzzz", "zzzz", "ss01", "zero", "zero"),
			font.renamed(FontFeatures(off = FeatureTag.Ligatures))!!.features(),
		)
		// On: each named as a usual name the font does not use, every feature of one name alike.
		assertEquals(
			listOf("aalt", "calt", "liga", "rclt", "rlig", "rlig"),
			font.renamed(FontFeatures(on = tags("zero", "ss01")))!!.features(),
		)
		// A usual name turned off is free for one turned on; what is on already, or not the font's, is left.
		assertEquals(
			listOf("aalt", "zzzz", "liga", "ss01", "rlig", "rlig"),
			font
				.renamed(FontFeatures(on = tags("zero", "liga", "cv99"), off = tags("calt")))!!
				.features(),
		)
	}

	@Test
	fun nothingButTheNamesIsChanged_AndWhatIsNoSuchTableIsNotRead() {
		val font = table("calt", "zero")
		val renamed = font.renamed(FontFeatures(on = tags("zero"), off = tags("calt")))!!

		assertEquals(font.size, renamed.size)
		assertEquals(
			listOf(16, 17, 18, 19, 22, 23, 24, 25),
			font.indices.filter { font[it] != renamed[it] },
		)
		assertArrayEquals(font, font.renamed(FontFeatures()))
		assertNull(ByteArray(4).renamed(FontFeatures()))
		// A list said to be longer than the table is.
		assertNull(font.copyOf(20).renamed(FontFeatures()))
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

	@Test
	fun aFamilyTheSystemDoesNotHaveIsNoFamily() {
		assertNull(
			featuredFamily("No Such Family As This", FontFeatures(off = persistentSetOf())),
		)
	}
}
