package prime.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.collections.immutable.toPersistentList
import prime.appearance.Theme
import prime.ui.Card
import prime.ui.Changer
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
import prime.ui.Typography
import prime.ui.systemFontFamilies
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
 * How things are drawn: each part's font and size, each part said to be what [describe] says; the theme, whether
 * windows have a title bar, and how large they are drawn. What an application sets beside these is [more], its own
 * sections under them.
 */
@Composable
fun DisplayPage(
	look: Look,
	change: Changer<Look>,
	title: String = "Display",
	describe: (TextPart) -> String = ::descriptionOf,
	more: @Composable ColumnScope.() -> Unit = {},
) {
	val typography = look.typography
	val families =
		remember { (listOf<String?>(null) + systemFontFamilies()).toPersistentList() }

	fun typed(made: (Typography) -> Typography) =
		change { it.copy(typography = made(it.typography)) }

	Page(title) {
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
						) { family -> typed { it.with(part, it[part].copy(family = family)) } }
						Stepper(
							"${points.toString().removeSuffix(".0")} pt",
							points > Typography.SMALLEST,
							points < Typography.LARGEST,
							tag = "size:${part.name}",
						) { by -> typed { it.stepped(part, by) } }
					}
				}
			}
		}
		Section("Windows") {
			Card {
				ThemeRow(look.theme) { theme -> change { it.copy(theme = theme) } }
				SettingRow(
					"Titlebar",
					description = "A bar along the top of each window, to move it by and close it from.",
				) {
					Switch(look.titlebar, Modifier.testTag("titlebar")) {
						change { current -> current.copy(titlebar = it) }
					}
				}
				SettingRow("Zoom", description = "How large everything in a window is drawn.") {
					// The step nearest how large it is drawn, whatever the file says.
					val shown = look.zoomed(0).scale

					Stepper(
						"${(shown * 100).roundToInt()} %",
						shown > Look.SCALES.first(),
						shown < Look.SCALES.last(),
						tag = "zoom",
					) { by -> change { it.zoomed(by) } }
				}
			}
		}
		more()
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
 * How the wheel, and a touchpad, scroll every window: which way, as the system is set or the other way; and how far,
 * as so many times the usual three rows a notch, slid along from a quarter to three times.
 */
@Composable
fun InputPage(
	look: Look,
	change: Changer<Look>,
	title: String = "Input",
	more: @Composable ColumnScope.() -> Unit = {},
) {
	Page(title) {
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
						look.scrolling == ScrollDirection.Reversed,
						Modifier.testTag("scroll-reversed"),
					) {
						change { current ->
							current.copy(
								scrolling =
									if (it)
										ScrollDirection.Reversed
									else
										ScrollDirection.AsTheSystem,
							)
						}
					}
				}
				SettingRow(
					"Scroll sensitivity",
					description =
						"How far a notch of the wheel, or a swipe, scrolls. 100 % is three rows a notch.",
				) {
					Text(
						percentOf(look.scrollSpeed),
						style = LocalType.current.body.tabular(),
						modifier = Modifier.testTag("scroll-speed-shown"),
					)
					Slider(
						ScrollSpeed.ALL.toPersistentList(),
						look.scrollSpeed,
						tag = "scroll-speed",
					) { change { current -> current.copy(scrollSpeed = it) } }
				}
			}
		}
		more()
	}
}

/** A speed as the Input page says it: as a percentage of the usual, "150 %". */
private fun percentOf(speed: ScrollSpeed): String =
	"${(speed.times * 100).roundToInt()} %"
