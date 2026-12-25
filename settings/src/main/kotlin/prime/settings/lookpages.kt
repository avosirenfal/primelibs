package prime.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.collections.immutable.toPersistentList
import prime.appearance.Theme
import prime.ui.Card
import prime.ui.Changer
import prime.ui.FontFeatures
import prime.ui.Glyph
import prime.ui.LocalType
import prime.ui.Page
import prime.ui.ScrollSpeed
import prime.ui.Section
import prime.ui.Segmented
import prime.ui.Select
import prime.ui.SettingRow
import prime.ui.Slider
import prime.ui.Stepper
import prime.ui.Switch
import prime.ui.TextPart
import prime.ui.ToolButton
import prime.ui.Typography
import prime.ui.rememberPart
import prime.ui.systemFontFamilies
import prime.ui.systemMonospace
import prime.ui.tabular
import prime.window.ScrollDirection

/*
 * The pages that set how every window looks and is scrolled ([Look]). Each is made of the layouts every window of the
 * program is (layout.kt): a page of sections, each a card of rows, each row a setting and its control. An
 * application with more to set of how it looks adds its own sections under these.
 */

/** What each part's text is, as the Display page says it, where its application says nothing more particular. */
fun descriptionOf(part: TextPart): String =
	when (part) {
		TextPart.General -> "Toolbars, sidebars and dialogs"
		TextPart.Content -> "The main view"
		TextPart.Menus -> "Context menus and the window menu"
	}

/**
 * How things are drawn: each part's font, its features and its size, each part said to be what [describe] says
 * ([TextSection]); the theme, whether windows have a title bar, and how large they are drawn; and how letters are put
 * onto pixels ([RenderingSection]). What an application sets beside these is [more], its own sections under them.
 */
@Composable
fun DisplayPage(
	look: Look,
	change: Changer<Look>,
	title: String = "Display",
	describe: (TextPart) -> String = ::descriptionOf,
	more: @Composable ColumnScope.() -> Unit = {},
) {
	val typed = change.rememberPart(Look::typography) { copy(typography = it) }

	Page(title) {
		TextSection(look.typography, typed, describe)
		Section("Windows") {
			Card {
				ThemeRow(look.theme) { theme -> change { it.copy(theme = theme) } }
				TitlebarRow(look.titlebar) { shown -> change { it.copy(titlebar = shown) } }
				SettingRow("Zoom", description = "How large everything in a window is drawn.") {
					val shown = look.zoom

					Stepper(
						"${(shown * 100).roundToInt()} %",
						shown > Look.SCALES.first(),
						shown < Look.SCALES.last(),
						tag = "zoom",
						onType = { text ->
							numberIn(text)?.let { percent ->
								change { it.copy(scale = (percent / 100f).coerceIn(Look.SMALLEST, Look.LARGEST)) }
							}
						},
					) { by -> change { it.zoomed(by) } }
				}
			}
		}
		RenderingSection(look.typography.rendering) { rendering ->
			typed { it.copy(rendering = rendering) }
		}
		more()
	}
}

/**
 * The section that sets each part's font, its features and its size ([typography]), each part said to be what
 * [describe] says: on a page of an application's own, where it is not the whole of [DisplayPage] the application
 * wants.
 */
@Composable
fun TextSection(
	typography: Typography,
	change: Changer<Typography>,
	describe: (TextPart) -> String = ::descriptionOf,
) {
	val families =
		remember { (listOf<String?>(null) + systemFontFamilies()).toPersistentList() }

	// The part whose font's features are being set, while their dialog is open.
	var featuring by remember { mutableStateOf<TextPart?>(null) }

	/** The family [part]'s features are those of: as chosen, or what is drawn where nothing is. */
	fun drawn(part: TextPart) =
		typography.familyOf(part) ?: systemMonospace.takeIf { part == TextPart.Content }

	// One thing on its page, the dialog open or not: beside the section it would be given a gap of its own.
	Box {
		Section(
			"Text",
			description = "Font and size for each part of a window.",
		) {
			Card {
				TextPart.entries.forEach { part ->
					val points = typography.pointsOf(part)

					SettingRow(part.label, description = describe(part)) {
						Select(
							families,
							typography[part].family,
							{ it ?: "Default font" },
							// Narrower in a narrow window, so that the size beside it keeps its room.
							Modifier
								.weight(1f, fill = false)
								.widthIn(min = 120.dp, max = 220.dp)
								.testTag("font:${part.label}"),
						) { family -> change { it.with(part, it[part].copy(family = family)) } }
						Stepper(
							"${points.toString().removeSuffix(".0")} pt",
							points > Typography.SMALLEST,
							points < Typography.LARGEST,
							tag = "size:${part.name}",
							onType = { text -> numberIn(text)?.let { to -> change { it.sized(part, to) } } },
						) { by -> change { it.stepped(part, by) } }
						ToolButton(
							Glyph.Settings,
							"Font features",
							enabled = true,
							Modifier.testTag("features:${part.name}"),
							selected = typography[part].features != FontFeatures(),
						) { featuring = part }
					}
				}
			}
		}
		featuring?.let { part ->
			FontFeaturesModal(
				part.label,
				drawn(part),
				typography[part].features,
				{ features -> change { it.with(part, it[part].copy(features = features)) } },
			) { featuring = null }
		}
	}
}

/** The row that says whether windows have a title bar ([titlebar]), wherever it is offered. */
@Composable
fun TitlebarRow(titlebar: Boolean, onChange: (Boolean) -> Unit) {
	SettingRow(
		"Titlebar",
		description = "A bar along the top of each window, to move it by and close it from.",
	) {
		Switch(titlebar, Modifier.testTag("titlebar"), onChange = onChange)
	}
}

/**
 * The row that chooses the [theme] every window is drawn in, wherever it is offered: one of those this platform has
 * ([Theme.offeredOn]), so following the desktop is offered only where the program can ask it.
 */
@Composable
fun ThemeRow(theme: Theme, onChoose: (Theme) -> Unit) {
	val offered = remember { Theme.offeredOn().toPersistentList() }

	SettingRow(
		"Theme",
		description =
			if (Theme.Auto in offered)
				"Colours of every window. Auto follows the desktop's light or dark setting."
			else
				"Colours of every window.",
	) {
		Segmented(offered, theme.on(), Theme::label, tag = "theme", onChoose = onChoose)
	}
}

/**
 * How the wheel, and a touchpad, scroll every window ([ScrollingSection]). What an application sets beside that is
 * [more], its own sections under it.
 */
@Composable
fun InputPage(
	look: Look,
	change: Changer<Look>,
	title: String = "Input",
	more: @Composable ColumnScope.() -> Unit = {},
) {
	Page(title) {
		ScrollingSection(
			look.scrolling,
			look.scrollSpeed,
			onScrolling = { way -> change { it.copy(scrolling = way) } },
			onSpeed = { speed -> change { it.copy(scrollSpeed = speed) } },
		)
		more()
	}
}

/**
 * The section that sets how the wheel, and a touchpad, scroll every window: which way ([scrolling]), as the system
 * is set or the other way; and how far ([speed]), as so many times the usual three rows a notch, slid along from a
 * quarter to three times. On a page of an application's own, where it is not the whole of [InputPage] it wants.
 */
@Composable
fun ScrollingSection(
	scrolling: ScrollDirection,
	speed: ScrollSpeed,
	onScrolling: (ScrollDirection) -> Unit,
	onSpeed: (ScrollSpeed) -> Unit,
) {
	Section(
		"Scrolling",
		description =
			"How the mouse wheel and the touchpad scroll lists and pages in every window.",
	) {
		Card {
			SettingRow(
				"Reverse scroll direction",
				description = "Scroll the opposite way to the system's setting.",
			) {
				Switch(
					scrolling == ScrollDirection.Reversed,
					Modifier.testTag("scroll-reversed"),
				) {
					onScrolling(
						if (it)
							ScrollDirection.Reversed
						else
							ScrollDirection.AsTheSystem,
					)
				}
			}
			SettingRow(
				"Scroll sensitivity",
				description =
					"How far a notch of the wheel, or a swipe, scrolls. 100 % is three rows a notch.",
			) {
				Text(
					percentOf(speed),
					style = LocalType.current.body.tabular(),
					modifier = Modifier.testTag("scroll-speed-shown"),
				)
				Slider(
					ScrollSpeed.ALL.toPersistentList(),
					speed,
					tag = "scroll-speed",
					onChoose = onSpeed,
				)
			}
		}
	}
}

/**
 * The number typed in [text], whatever is typed around it (`22 pt`, `150%`, `12,5`), to a tenth; null where there
 * is none.
 */
fun numberIn(text: String): Float? =
	Regex("""\d+(?:[.,]\d+)?""")
		.find(text)
		?.value
		?.replace(',', '.')
		?.toFloatOrNull()
		?.let { (it * 10).roundToInt() / 10f }

/** A speed as the Input page says it: as a percentage of the usual, "150 %". */
private fun percentOf(speed: ScrollSpeed): String =
	"${(speed.times * 100).roundToInt()} %"
