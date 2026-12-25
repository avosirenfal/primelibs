package prime.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import prime.ui.Act
import prime.ui.ButtonRow
import prime.ui.Card
import prime.ui.FeatureTag
import prime.ui.FontFeatures
import prime.ui.Hinting
import prime.ui.ListHeading
import prime.ui.LocalPalette
import prime.ui.LocalType
import prime.ui.Modal
import prime.ui.Offered
import prime.ui.Positioning
import prime.ui.Rendering
import prime.ui.ScrollArea
import prime.ui.Section
import prime.ui.Segmented
import prime.ui.Select
import prime.ui.SettingRow
import prime.ui.Smoothing
import prime.ui.Space
import prime.ui.Switch
import prime.ui.featuresOf

/*
 * What a font is asked for, set: its features, each by a switch in a dialog of its own, and how its letters are put
 * onto pixels. A feature is known to its font by four letters (`calt`, `ss02`), which say nothing to whoever has not
 * learned them; so each is said in words here, and a stylistic set or a character variant by the name its font
 * gives it, where the font gives one.
 */

/** A feature, or a few that go together, turned on and off as one: what it is called, and what it does. */
private data class Toggle(
	val label: String,
	val description: String,
	val tags: List<FeatureTag>,
) {
	constructor(label: String, description: String, vararg tags: String) :
		this(label, description, tags.mapNotNull(FeatureTag::of))
}

/** Features of which one at most is on: what they choose between, and each choice by its name. */
private data class Choice(
	val label: String,
	val description: String,
	val options: PersistentList<Pair<String, FeatureTag?>>,
) {
	constructor(label: String, description: String, vararg options: Pair<String, String?>) :
		this(
			label,
			description,
			options.map { (name, tag) -> name to tag?.let(FeatureTag::of) }.toPersistentList(),
		)

	val tags: List<FeatureTag> get() = options.mapNotNull { it.second }
}

private val JOINING =
	listOf(
		Toggle(
			"Contextual alternates",
			"Shapes that depend on what is beside them. Most fonts made for code join -> and != " +
				"with this.",
			"calt",
		),
		Toggle(
			"Ligatures",
			"Letters drawn as one where they would collide, as fi and fl.",
			"liga",
			"clig",
		),
		Toggle("Discretionary ligatures", "Further joined shapes, for ornament.", "dlig"),
	)

private val DIGITS =
	listOf(
		Toggle(
			"Slashed zero",
			"A zero with a stroke through it, told apart from the letter O.",
			"zero",
		),
		Toggle("Fractions", "1/2 drawn as a fraction.", "frac"),
	)

private val FIGURES =
	listOf(
		Choice(
			"Figure height",
			"Lining figures stand as tall as capitals; old-style ones rise and fall as small letters do.",
			"Default" to null,
			"Lining" to "lnum",
			"Old-style" to "onum",
		),
		Choice(
			"Figure width",
			"Tabular figures are each as wide as the next, and line up in columns.",
			"Default" to null,
			"Proportional" to "pnum",
			"Tabular" to "tnum",
		),
	)

private val LETTERS =
	listOf(
		Toggle("Kerning", "Pairs of letters moved closer or apart to sit evenly.", "kern"),
		Toggle("Small capitals", "Small letters drawn as capitals of their height.", "smcp"),
		Toggle(
			"Case-sensitive forms",
			"Punctuation raised to sit with capitals, where a line is all capitals.",
			"case",
		),
	)

/**
 * The features of the font [family] (the default's, where null), each switched on or off: those every font may
 * have, dimmed where this one has them not, and then its own stylistic sets and character variants, by the names
 * it gives them. Each switch takes effect as it is switched ([onChange]); [onDone] puts the dialog away.
 */
@Composable
fun FontFeaturesModal(
	part: String,
	family: String?,
	features: FontFeatures,
	onChange: (FontFeatures) -> Unit,
	onDone: () -> Unit,
) {
	val offered = remember(family) { featuresOf(family) }
	val has = remember(offered) { offered.map(Offered::tag).toSet() }

	@Composable
	fun Row(toggle: Toggle, tag: String = toggle.tags.first().name) {
		val there = toggle.tags.any(has::contains)

		SettingRow(toggle.label, description = toggle.description, enabled = there) {
			Switch(
				toggle.tags.any { features[it] != 0 },
				Modifier.testTag("feature:$tag"),
				enabled = there,
			) { on -> onChange(features.with(toggle.tags, on)) }
		}
	}

	@Composable
	fun Row(choice: Choice) {
		val there = choice.tags.any(has::contains)

		SettingRow(choice.label, description = choice.description, enabled = there) {
			Segmented(
				choice.options,
				choice.options.firstOrNull { (_, tag) -> tag != null && features[tag] != 0 }
					?: choice.options.first(),
				{ it.first },
				tag = "feature:${choice.tags.first().name}",
				enabled = there,
			) { (_, chosen) ->
				onChange(
					choice.tags.fold(features) { made, tag ->
						made.with(
							tag,
							if (tag ==
								chosen
							) 1 else 0,
						)
					},
				)
			}
		}
	}

	/** The font's own features whose tags begin with [prefix], each by its name, or by its number where it has none. */
	@Composable
	fun Own(heading: String, prefix: String, called: String) {
		val own =
			offered.filter {
				it.tag.name.startsWith(prefix) &&
					it.tag.name
						.drop(2)
						.all(Char::isDigit)
			}

		if (own.isNotEmpty()) {
			ListHeading(heading)
			Card {
				own.forEach {
					Row(
						Toggle(
							it.name ?: "$called ${it.tag.name.drop(2).trimStart('0')}",
							it.tag.name,
							listOf(it.tag),
						),
					)
				}
			}
		}
	}

	Modal(
		"Font features: $part",
		onDismiss = onDone,
		tag = "features",
		buttons = {
			ButtonRow(
				Act("Done", "features-done", onClick = onDone),
				aside =
					persistentListOf(
						Act("Reset", "features-reset", features != FontFeatures()) {
							onChange(FontFeatures())
						},
					),
			)
		},
	) {
		Text(
			family ?: "The default font",
			style = LocalType.current.muted.copy(color = LocalPalette.current.textMuted),
		)
		ScrollArea(
			Modifier.weight(1f, fill = false).heightIn(max = 460.dp),
			tag = "features-list",
		) {
			Column(
				Modifier.padding(end = Space.s),
				verticalArrangement = Arrangement.spacedBy(Space.xs),
			) {
				ListHeading("Joined shapes")
				Card { JOINING.forEach { Row(it) } }
				ListHeading("Digits")
				Card {
					DIGITS.forEach { Row(it) }
					FIGURES.forEach { Row(it) }
				}
				ListHeading("Letters")
				Card { LETTERS.forEach { Row(it) } }
				Own("Stylistic sets", "ss", "Set")
				Own("Character variants", "cv", "Variant")
			}
		}
	}
}

/** How wide a choice of how letters are drawn is. */
private val CHOICE = 180.dp

/** How letters are put onto pixels in every window, set: each as the platform does it until another is chosen. */
@Composable
fun RenderingSection(rendering: Rendering, onChange: (Rendering) -> Unit) {
	Section(
		"Text rendering",
		description = "How letters are drawn onto the pixels of the screen, in every window.",
	) {
		Card {
			SettingRow(
				"Smoothing",
				description =
					"How the edges of letters are softened. Subpixel uses the red, green and blue " +
						"of each pixel, and is sharper on most flat screens.",
			) {
				Select(
					Smoothing.entries.toPersistentList(),
					rendering.smoothing,
					Smoothing::label,
					Modifier.width(CHOICE).testTag("smoothing"),
				) { onChange(rendering.copy(smoothing = it)) }
			}
			SettingRow(
				"Hinting",
				description =
					"How far letters are fitted to the pixel grid. More is sharper at small sizes, " +
						"and less true to the font's shapes.",
			) {
				Select(
					Hinting.entries.toPersistentList(),
					rendering.hinting,
					Hinting::label,
					Modifier.width(CHOICE).testTag("hinting"),
				) { onChange(rendering.copy(hinting = it)) }
			}
			SettingRow(
				"Letter positions",
				description =
					"Whether a letter may sit between pixels, where its line puts it, or is moved " +
						"onto the nearest whole one.",
			) {
				Select(
					Positioning.entries.toPersistentList(),
					rendering.positioning,
					Positioning::label,
					Modifier.width(CHOICE).testTag("positioning"),
				) { onChange(rendering.copy(positioning = it)) }
			}
			SettingRow(
				"Automatic hinting",
				description = "Fit letters to the grid by the renderer's own rules, not the font's.",
			) {
				Switch(rendering.autoHinting, Modifier.testTag("auto-hinting")) {
					onChange(rendering.copy(autoHinting = it))
				}
			}
		}
	}
}
