package prime.ui

import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.jetbrains.skia.Data
import prime.coroutines.attempted
import prime.coroutines.or
import prime.values.Value

/*
 * A font's features asked for: ligatures, a slashed zero, a stylistic set.
 *
 * A font says which of its substitutions belong to which feature (`calt`, `zero`, `ss01`), and whoever shapes text
 * says which features it wants and how. Compose's text is told through `TextStyle.fontFeatureSettings`, which on
 * the desktop reads one spelling only: tags apart by commas, each alone or with a number after a space
 * (`calt 0, zero, cv04 2`). The spelling of CSS (`"calt" 0`) and of HarfBuzz (`-calt`, `calt=0`) is read as nothing,
 * with no word said. [FontFeatures] is what is asked, whatever way it was written, and [FontFeatures.settings]
 * the one spelling that is heard.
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
		val Ligatures: List<FeatureTag> = listOf("liga", "clig", "calt").map(::FeatureTag)

		/** The features a shaper applies unasked, of those anyone turns off. */
		val Usual: Set<FeatureTag> =
			setOf(
				"liga",
				"clig",
				"calt",
				"kern",
			).map(::FeatureTag).toSet()
	}
}

/**
 * What a text's font is asked for each of its features [by] tag: nothing (0) to have it off, one to have it on, and
 * a higher number where the feature has several forms to choose from. A feature not named is as the shaper has it
 * of itself.
 */
@Value
@Serializable(with = FontFeaturesSerializer::class)
data class FontFeatures(
	val by: PersistentMap<FeatureTag, Int> = persistentMapOf(),
) {
	/** These, with each of [tags] off unless it is asked for here. */
	fun unless(tags: List<FeatureTag>): FontFeatures =
		FontFeatures(
			tags
				.filterNot(by::containsKey)
				.associateWith {
					0
				}.toPersistentMap()
				.puttingAll(by),
		)

	/**
	 * What [tag] is asked to be: as said here, and as the shaper has it of itself where nothing is said (on, for
	 * the few it applies unasked; off, for the rest).
	 */
	operator fun get(tag: FeatureTag): Int = by[tag] ?: if (tag in FeatureTag.Usual) 1 else 0

	/** These, with [tag] asked to be [value]: said only where that is not what the shaper does of itself. */
	fun with(tag: FeatureTag, value: Int): FontFeatures =
		FontFeatures(
			if (value == FontFeatures()[tag])
				by.removing(tag)
			else
				by.putting(tag, value),
		)

	/** These, with each of [tags] on or off as [on] says. */
	fun with(tags: List<FeatureTag>, on: Boolean): FontFeatures =
		tags.fold(this) { made, tag -> made.with(tag, if (on) 1 else 0) }

	/** These as `TextStyle.fontFeatureSettings` hears them; null where nothing is asked. */
	val settings: String?
		get() =
			by.entries
				.joinToString(", ") { (tag, value) -> "${tag.name} $value" }
				.ifEmpty { null }

	companion object {
		/**
		 * What [written] asks for, in any of the ways such things are written: tags apart by spaces or commas, each
		 * turned on (`zero`, `+zero`), off (`-kern`) or given a number (`cv04=2`, `cv04 2`), the later of two that
		 * disagree having its way. A word that is neither a tag nor a tag's number is left out.
		 */
		fun of(written: String): FontFeatures =
			WORD
				.findAll(written)
				.mapNotNull { word ->
					val (sign, name, value) = word.destructured

					FeatureTag.of(name)?.let { it to (value.toIntOrNull() ?: if (sign == "-") 0 else 1) }
				}.toMap()
				.toPersistentMap()
				.let(::FontFeatures)

		/** A tag with what may be before it and after: a sign, and a number after `=` or a space. */
		private val WORD =
			Regex(
				"""(?<![\w+=-])([-+]?)"?(\w+)"?(?:\s*=\s*|\s+(?=\d+(?![\w=])))?(\d{1,3})?(?![\w=])""",
			)
	}
}

/** Features as a file keeps them: in the words they are written in, `zero 1, calt 0`. */
internal object FontFeaturesSerializer : KSerializer<FontFeatures> {
	override val descriptor: SerialDescriptor = String.serializer().descriptor

	override fun serialize(encoder: Encoder, value: FontFeatures) =
		encoder.encodeString(value.settings.orEmpty())

	override fun deserialize(decoder: Decoder): FontFeatures =
		FontFeatures.of(decoder.decodeString())
}

/** A feature a font has, and what the font itself calls it, where it says (as it may of a stylistic set). */
@Value
data class Offered(
	val tag: FeatureTag,
	val name: String? = null,
)

private val OFFERED = ConcurrentHashMap<String, PersistentList<Offered>>()

/**
 * The features the regular font of [family] has (of the default family, where null), in the order of their tags,
 * each once: what a text set in it can be asked for.
 */
fun featuresOf(family: String?): PersistentList<Offered> =
	OFFERED.computeIfAbsent(family.orEmpty()) {
		regular(family)
			?.use { face -> offered { face.getTableData(it)?.use(Data::bytes) } }
			.orEmpty()
			.toPersistentList()
	}

/** The tables features are listed in: of substitutions, and of positions. */
private val LISTED = listOf("GSUB", "GPOS")

/** The features of a font whose table called a name is what [table] gives for it. */
internal fun offered(table: (String) -> ByteArray?): List<Offered> {
	val names by lazy { table("name")?.let(::names).orEmpty() }

	return LISTED
		.flatMap { listed ->
			table(listed)
				?.let(ByteBuffer::wrap)
				?.let { read ->
					attempted {
						val list = read.u16(6)

						(0 until read.u16(list)).mapNotNull { index ->
							val record = list + 2 + index * 6
							val tag = String(read.array(), record, 4, Charsets.ISO_8859_1)
							val feature = list + read.u16(record + 4)
							val parameters = read.u16(feature)

							FeatureTag.of(tag)?.let {
								// A stylistic set and a character variant say, second in their parameters, which of
								// the font's names is theirs.
								Offered(
									it,
									parameters
										.takeIf { it != 0 && (tag.startsWith("ss") || tag.startsWith("cv")) }
										?.let { names[read.u16(feature + it + 2)] },
								)
							}
						}
					}.or { null }
				}.orEmpty()
		}.groupBy(Offered::tag)
		.map { (tag, same) -> Offered(tag, same.firstNotNullOfOrNull(Offered::name)) }
		.sortedBy { it.tag.name }
}

private fun ByteBuffer.u16(at: Int): Int = getShort(at).toInt() and 0xFFFF

/** The names a font's `name` table has, by their numbers: in English as Windows has them, before any other. */
private fun names(table: ByteArray): Map<Int, String> =
	attempted {
		val read = ByteBuffer.wrap(table)
		val storage = read.u16(4)

		(0 until read.u16(2))
			.mapNotNull { index ->
				val record = 6 + index * 12
				val platform = read.u16(record)
				val language = read.u16(record + 4)
				val charset =
					when (platform) {
						0, 3 -> Charsets.UTF_16BE
						1 -> Charsets.ISO_8859_1
						else -> null
					}

				charset?.let {
					Triple(
						read.u16(record + 6),
						// Windows' English first, then anything of Windows or Unicode, then the Macintosh's.
						if (platform == 3 && language == 0x409)
							0
						else if (platform != 1) 1 else 2,
						String(table, storage + read.u16(record + 10), read.u16(record + 8), it),
					)
				}
			}.sortedBy { it.second }
			.groupBy({ it.first }, { it.third })
			.mapValues { it.value.first() }
	}.or { emptyMap() }
