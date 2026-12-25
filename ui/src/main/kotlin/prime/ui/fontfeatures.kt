package prime.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import java.nio.ByteBuffer
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentSet
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontSlant
import org.jetbrains.skia.FontWidth
import org.jetbrains.skia.Typeface
import prime.values.Value

/*
 * A font's features turned on and off: ligatures, a slashed zero, a stylistic set.
 *
 * A font says which of its substitutions belong to which feature (`calt`, `zero`, `ss01`), and whoever shapes text
 * says which features it wants. Compose's text on the desktop says nothing: `TextStyle.fontFeatureSettings` is read
 * by nothing there, and the shaper applies its usual set (`liga`, `calt`, `clig`, `kern` and a few more) whatever is
 * asked. So the asking is done in the font instead: its tables are read, the names of its features are written over
 * (one the shaper would apply named as one it never asks for; one it would not, as one it always does), and the font
 * is loaded from that. Nothing of its shapes changes, and it is laid out as it was.
 *
 * What this cannot do: set a feature to anything but on or off (`cv04=2`); turn on more features than the shaper has
 * usual names the font leaves unused (about ten); or change a font whose weights are one file's variations, which is
 * drawn as it is.
 */

/** A feature of a font, by the four letters the font names it with: `calt`, `zero`, `ss01`. */
@Value
@JvmInline
value class FeatureTag private constructor(
	val name: String,
) {
	companion object {
		/** [name] as a tag, where it is one: four letters or digits. */
		fun of(name: String): FeatureTag? = name.takeIf(TAG::matches)?.let(::FeatureTag)

		private val TAG = Regex("[A-Za-z0-9]{4}")

		/** The features by which signs written next to each other are drawn as one. */
		val Ligatures: PersistentSet<FeatureTag> =
			listOf("liga", "clig", "calt").map(::FeatureTag).toPersistentSet()
	}
}

/** The features a text's font is to have [on] and [off], whatever the shaper would do of itself. */
@Value
data class FontFeatures(
	val on: PersistentSet<FeatureTag> = persistentSetOf(),
	val off: PersistentSet<FeatureTag> = persistentSetOf(),
) {
	val none: Boolean get() = on.isEmpty() && off.isEmpty()

	companion object {
		/**
		 * What [written] asks for, as such things are written: tags apart, each turned on (`zero`, `+zero`) or off
		 * (`-kern`), the later of two that disagree having its way. A word that is no tag is left out.
		 */
		fun of(written: String): FontFeatures =
			written
				.split(Regex("[\\s,]+"))
				.mapNotNull { word ->
					FeatureTag.of(word.trimStart('+', '-'))?.let { it to !word.startsWith('-') }
				}.toMap()
				.let { asked ->
					FontFeatures(
						asked.filterValues { it }.keys.toPersistentSet(),
						asked.filterValues { !it }.keys.toPersistentSet(),
					)
				}
	}
}

/**
 * The system's family called [name] with [features] turned on and off, in the weights the program draws in, upright
 * and italic. Null where the system has no such family, or none of its fonts can be changed.
 */
fun featuredFamily(name: String, features: FontFeatures): FontFamily? =
	listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
		.flatMap { weight -> listOf(FontStyle.Normal, FontStyle.Italic).map { weight to it } }
		.mapNotNull { (weight, style) ->
			val italic = style == FontStyle.Italic

			FontMgr.default
				.matchFamilyStyle(
					name,
					org.jetbrains.skia.FontStyle(
						org.jetbrains.skia.FontWeight(weight.weight),
						FontWidth.NORMAL,
						if (italic)
							FontSlant.ITALIC
						else
							FontSlant.UPRIGHT,
					),
				)?.use { found ->
					// The nearest the system has is not always what was asked for (another weight, or another
					// family altogether): only what is, is given as that, and Compose makes the rest of what there
					// is, as it does of any family.
					found
						.takeIf {
							it.familyName.equals(name, ignoreCase = true) &&
								it.fontStyle.weight.value == weight.weight && it.isItalic == italic &&
								it.variationAxes.isNullOrEmpty()
						}?.featured(features)
						?.let {
							Font("$name ${weight.weight} $italic $features", it, weight, style)
						}
				}
		}.takeIf { it.isNotEmpty() }
		?.let(::FontFamily)

/** The names the shaper asks every font for, of itself: a feature called one of these is applied. */
private val USUAL =
	listOf(
		"rlig",
		"rclt",
		"ccmp",
		"locl",
		"calt",
		"liga",
		"clig",
		"kern",
		"dist",
		"curs",
		"mark",
		"mkmk",
		"abvm",
		"blwm",
	)

/** A name no shaper asks for and no font uses: a feature called this is never applied. */
private const val NEVER = "zzzz"

/** Where a font's substitutions are, and how long a name in the list of their features is with its place. */
private const val SUBSTITUTIONS = "GSUB"
private const val RECORD = 6
private const val TAG = 4

/**
 * This font's bytes with [features] turned on and off: its tables put together again as a file, the features of its
 * substitutions named anew. Null where it has no substitutions to name, or cannot be read.
 */
internal fun Typeface.featured(features: FontFeatures): ByteArray? {
	val tables =
		tableTags
			.sorted()
			.associateWith { getTableData(it)?.use(Data::bytes) ?: return null }

	return tables[SUBSTITUTIONS]
		?.renamed(features)
		?.let { sfnt(tables + (SUBSTITUTIONS to it)) }
}

/** A table of substitutions with its features named so that [features] are on and off; null where it is not one. */
internal fun ByteArray.renamed(features: FontFeatures): ByteArray? {
	val read = ByteBuffer.wrap(this)

	if (size < 10)
		return null

	val list = read.getShort(6).toInt() and 0xFFFF

	if (list + 2 > size)
		return null

	val count = read.getShort(list).toInt() and 0xFFFF
	val first = list + 2

	if (first + count * RECORD > size)
		return null

	fun name(index: Int) = String(this, first + index * RECORD, TAG, Charsets.ISO_8859_1)

	val names = (0 until count).map(::name)
	// Turned off, a usual name is free for a feature turned on: as many are turned on as there are such names.
	val free =
		USUAL.filter { usual ->
			usual !in names ||
				features.off.any { it.name == usual }
		}

	val given =
		features.on
			.map { it.name }
			.filter { it in names && it !in USUAL }
			.zip(free)
			.toMap()

	return copyOf().also { written ->
		names.forEachIndexed { index, name ->
			val now =
				when {
					features.off.any { it.name == name } -> NEVER
					else -> given[name]
				}

			now?.toByteArray(Charsets.ISO_8859_1)?.copyInto(written, first + index * RECORD)
		}
	}
}

/** [tables], each by its name, as a font file: the directory of them, and each after it, begun on a fourth byte. */
internal fun sfnt(tables: Map<String, ByteArray>): ByteArray {
	val names = tables.keys.sorted()
	val directory = 12 + names.size * 16

	val places =
		names.runningFold(
			directory,
		) { at, name -> at + (tables.getValue(name).size + 3) / 4 * 4 }

	val file = ByteBuffer.allocate(places.last())
	val power = Integer.highestOneBit(names.size)

	// Outlines of the one kind or the other, as whoever reads the file is told at its start.
	file.putInt(
		if ("CFF " in tables || "CFF2" in tables)
			0x4F54544F
		else
			0x00010000,
	)
	file.putShort(names.size.toShort())
	file.putShort((power * 16).toShort())
	file.putShort(Integer.numberOfTrailingZeros(power).toShort())
	file.putShort(((names.size - power) * 16).toShort())
	names.forEachIndexed { index, name ->
		val table = tables.getValue(name)

		file.put(name.toByteArray(Charsets.ISO_8859_1))
		file.putInt(checksum(table))
		file.putInt(places[index])
		file.putInt(table.size)
	}
	names.forEachIndexed { index, name -> file.put(places[index], tables.getValue(name)) }

	return file.array()
}

/** A table's sum, as a font file's directory has it: of its bytes four at a time, the last filled out with nothing. */
private fun checksum(table: ByteArray): Int =
	(table.indices step 4).sumOf { at ->
		(0 until 4).fold(0) { word, byte ->
			(word shl 8) or
				(table.getOrElse(at + byte) { 0 }.toInt() and 0xFF)
		}
	}
