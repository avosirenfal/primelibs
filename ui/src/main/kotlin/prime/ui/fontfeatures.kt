package prime.ui

import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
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
	}
}

/**
 * What a text's font is asked for each of its features [by] tag: nothing (0) to have it off, one to have it on, and
 * a higher number where the feature has several forms to choose from. A feature not named is as the shaper has it
 * of itself.
 */
@Value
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
