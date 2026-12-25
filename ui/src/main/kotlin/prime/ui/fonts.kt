package prime.ui

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.platform.SystemFont
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontSlant
import org.jetbrains.skia.FontWidth
import org.jetbrains.skia.Typeface

/*
 * The system's fonts, found by the names of their families.
 *
 * Compose asks the system for a family's font of a weight and a slant (`SystemFont`), and the system answers with
 * the one file it likes best. Where that file is one Skia cannot read, the answer is nothing, and Compose draws in
 * the default font without a word: so it is on a Linux desktop that has a family both as TrueType and as WOFF2 (as
 * nixpkgs' `jetbrains-mono` installs it), where fontconfig likes the WOFF2 best and Skia's FreeType reads none.
 * So a family is asked for here first, and where the answer is nothing, the nearest of the family's fonts that can
 * be read is loaded from its own tables instead.
 */

/** The weights the program draws in. */
private val WEIGHTS =
	listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

private val FAMILIES = ConcurrentHashMap<String, FontFamily>()

/**
 * [name]'s family as the system has it, in the weights the program draws in, upright and italic; the default's,
 * where null. What the family has no font of is left for Compose to make of what there is.
 */
@OptIn(ExperimentalTextApi::class)
internal fun familyOf(name: String?): FontFamily? =
	name?.let { family ->
		FAMILIES.computeIfAbsent(family) {
			val fonts =
				WEIGHTS.flatMap { weight ->
					listOf(FontStyle.Normal, FontStyle.Italic).mapNotNull { font(family, weight, it) }
				}

			// A family none of whose fonts is found is asked of Compose as it was, which draws the default.
			FontFamily(fonts.ifEmpty { WEIGHTS.map { SystemFont(family, it) } })
		}
	}

private fun styleOf(weight: FontWeight, style: FontStyle) =
	org.jetbrains.skia.FontStyle(
		org.jetbrains.skia.FontWeight(weight.weight),
		FontWidth.NORMAL,
		if (style == FontStyle.Italic)
			FontSlant.ITALIC
		else
			FontSlant.UPRIGHT,
	)

/** [family]'s font of [weight] and [style], where it has just that one (the regular upright, whatever it has). */
@OptIn(ExperimentalTextApi::class)
private fun font(family: String, weight: FontWeight, style: FontStyle): Font? {
	val asked = styleOf(weight, style)

	fun Typeface.isThat() =
		(fontStyle.weight.value == weight.weight && isItalic == (style == FontStyle.Italic)) ||
			(weight == FontWeight.Normal && style == FontStyle.Normal)

	return FontMgr.default.matchFamilyStyle(family, asked)?.use { found ->
		SystemFont(family, weight, style).takeIf { found.isThat() }
	}
		?: face(family, asked)
			?.takeIf { it.isThat() && it.tableTags.isNotEmpty() }
			?.let { face ->
				// Read when the font is first drawn in, and kept by Compose from then on.
				Font(
					"$family ${weight.weight} $style, from its tables",
					{ sfnt(face.tables().orEmpty()) },
					weight,
					style,
					FontVariation.Settings(
						*face.variations
							.orEmpty()
							.map { FontVariation.Setting(it.tag, it.value) }
							.toTypedArray(),
					),
				)
			}
}

/**
 * The font of [family] nearest [asked] that can be read, whichever the system likes best: of the same slant before
 * the same weight. Null where the system has no such family, or nothing of it that can be read.
 */
internal fun face(family: String, asked: org.jetbrains.skia.FontStyle): Typeface? =
	FontMgr.default.matchFamily(family).use { set ->
		(0 until set.count())
			.minByOrNull { index ->
				val style = set.getStyle(index)

				(if (style.slant == asked.slant) 0 else 10_000) +
					abs(style.weight.value - asked.weight.value) * 10 +
					abs(style.width.value - asked.width.value)
			}?.let(set::getTypeface)
			?.takeIf { it.glyphsCount > 0 }
	}

/** The regular face of [family], or of the default family where null, as the program draws it. */
internal fun regular(family: String?): Typeface? =
	org.jetbrains.skia.FontStyle.NORMAL.let { style ->
		family?.let { FontMgr.default.matchFamilyStyle(it, style) ?: face(it, style) }
			?: FontMgr.default.legacyMakeTypeface("", style)
	}

/** This font's tables, each by its name; null where it has none, as a font that is no SFNT has. */
internal fun Typeface.tables(): Map<String, ByteArray>? =
	tableTags
		.associateWith { getTableData(it)?.use(Data::bytes) ?: return null }
		.takeIf { it.isNotEmpty() }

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

/**
 * The family the system itself draws monospace text in, by name: what a Linux desktop's font settings call
 * `monospace`. Null where the system answers that name with nothing, or with a font that is not fixed in pitch (as
 * it does where the name means nothing to it).
 */
val systemMonospace: String? by lazy {
	org.jetbrains.skia.FontMgr.default
		.matchFamilyStyle("monospace", org.jetbrains.skia.FontStyle.NORMAL)
		?.use { found -> found.familyName.takeIf { found.isFixedPitch && it.isNotBlank() } }
}

/**
 * The family monospace text is drawn in: the system's own choice, where it has one. Compose's `FontFamily.Monospace`
 * is a short list of fonts by name (Noto Sans Mono, DejaVu Sans Mono, Consolas), and on a system with none of them
 * it draws in the default font, which is not monospace at all.
 */
internal val Monospace: FontFamily by lazy {
	familyOf(systemMonospace)
		?: FontFamily.Monospace
}

/** The families of fonts the system has, by name, in order. */
fun systemFontFamilies(): List<String> =
	org.jetbrains.skia.FontMgr.default
		.let { fonts ->
			(0 until fonts.familiesCount).map(fonts::getFamilyName)
		}.filter { it.isNotBlank() }
		.distinct()
		.sortedBy { it.lowercase() }

/**
 * These as Compose is told them: nothing, where everything is as the platform does it, so that a style says
 * nothing of it.
 */
@OptIn(ExperimentalTextApi::class)
internal fun Rendering.platform(): PlatformTextStyle? =
	takeUnless { it == Rendering() }?.let {
		val usual = FontRasterizationSettings.PlatformDefault

		PlatformTextStyle(
			null,
			PlatformParagraphStyle(
				FontRasterizationSettings(
					smoothing =
						when (smoothing) {
							Smoothing.Default -> usual.smoothing
							Smoothing.None -> FontSmoothing.None
							Smoothing.Greyscale -> FontSmoothing.AntiAlias
							Smoothing.Subpixel -> FontSmoothing.SubpixelAntiAlias
						},
					hinting =
						when (hinting) {
							Hinting.Default -> usual.hinting
							Hinting.None -> FontHinting.None
							Hinting.Slight -> FontHinting.Slight
							Hinting.Normal -> FontHinting.Normal
							Hinting.Full -> FontHinting.Full
						},
					subpixelPositioning =
						when (positioning) {
							Positioning.Default -> usual.subpixelPositioning
							Positioning.Fractional -> true
							Positioning.Whole -> false
						},
					autoHintingForced = autoHinting,
				),
			),
		)
	}
