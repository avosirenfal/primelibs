package prime.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import prime.appearance.Theme
import prime.ui.Card
import prime.ui.Page
import prime.ui.PrimeTheme
import prime.ui.ScrollSpeed
import prime.ui.Section
import prime.ui.TextPart
import prime.ui.Typography
import prime.ui.rememberChanger
import prime.ui.rememberPart
import prime.window.ScrollDirection

/**
 * The sections and rows the Display and Input pages are made of, on a page of an application's own: one whose
 * preferences hold these settings each by itself, and no [Look], and which has no zoom of a whole window to offer.
 */
@OptIn(ExperimentalTestApi::class)
class SectionsTest {
	/** An application's preferences, flat: what it holds of how its windows look, each as its own setting. */
	private data class Flat(
		val typography: Typography = Typography(),
		val theme: Theme = Theme.Light,
		val titlebar: Boolean = true,
		val scrolling: ScrollDirection = ScrollDirection.AsTheSystem,
		val scrollSpeed: ScrollSpeed = ScrollSpeed.USUAL,
	)

	@Test
	fun anApplicationsOwnPageIsMadeOfTheSectionsItWants_EachChangingWhatItIsGiven() =
		runComposeUiTest {
			var flat by mutableStateOf(Flat())

			setContent {
				PrimeTheme {
					val change = rememberChanger(flat) { flat = it }

					Page("Everything") {
						TextSection(
							flat.typography,
							change.rememberPart(Flat::typography) { copy(typography = it) },
						)
						Section("Windows") {
							Card {
								ThemeRow(flat.theme) { theme -> change { it.copy(theme = theme) } }
								TitlebarRow(flat.titlebar) { shown -> change { it.copy(titlebar = shown) } }
							}
						}
						ScrollingSection(
							flat.scrolling,
							flat.scrollSpeed,
							onScrolling = { way -> change { it.copy(scrolling = way) } },
							onSpeed = { speed -> change { it.copy(scrollSpeed = speed) } },
						)
					}
				}
			}

			// A part's text, a step larger: that part's alone.
			onNodeWithTag("size:Content:larger").performClick()
			waitForIdle()
			assertEquals(Typography().stepped(TextPart.Content, 1), flat.typography)

			onNodeWithTag("theme:Dark").performClick()
			waitForIdle()
			assertEquals(Theme.Dark, flat.theme)

			onNodeWithTag("titlebar").assertIsOn()
			onNodeWithTag("titlebar").performClick()
			waitForIdle()
			assertFalse(flat.titlebar)

			onNodeWithTag("scroll-reversed").assertIsOff()
			onNodeWithTag("scroll-reversed").performClick()
			waitForIdle()
			assertEquals(ScrollDirection.Reversed, flat.scrolling)
			onNodeWithTag("scroll-reversed").performClick()
			waitForIdle()
			assertEquals(ScrollDirection.AsTheSystem, flat.scrolling)

			onNodeWithTag("scroll-speed-shown").assertTextEquals("100 %")
			onNodeWithTag("scroll-speed").performMouseInput { click(centerRight) }
			waitForIdle()
			assertEquals(ScrollSpeed.ALL.last(), flat.scrollSpeed)

			// There is no zoom of a whole window on a page that did not ask for one.
			onNodeWithTag("zoom:larger").assertDoesNotExist()
			// And each change left the rest as it was.
			assertEquals(
				Flat(
					Typography().stepped(TextPart.Content, 1),
					Theme.Dark,
					titlebar = false,
					scrollSpeed = ScrollSpeed.ALL.last(),
				),
				flat,
			)
		}
}
