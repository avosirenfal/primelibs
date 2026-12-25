package prime.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.appearance.Theme
import prime.keys.Bindable
import prime.keys.HearingKeys
import prime.keys.Keyboard
import prime.keys.KeyboardFocus
import prime.keys.KeyboardPlace
import prime.keys.LocalKeyboardFocus
import prime.stored.Stored
import prime.ui.FontFeatures
import prime.ui.PrimeTheme
import prime.ui.ScrollSpeed
import prime.ui.TextPart
import prime.ui.Typography
import prime.ui.featuresOf
import prime.ui.systemFontFamilies
import prime.ui.systemMonospace
import prime.window.ScrollDirection

/**
 * The preferences window as its user meets it, composed headless over an application's pages and clicked and typed at
 * through Compose's own test input: a page chosen, what the pages every application has set, what is changed applied
 * over the preferences as they are by then, undone and done again, and the window left.
 */
@OptIn(ExperimentalTestApi::class)
class SettingsViewTest {
	@Test
	fun thePagesAreListed_TheOneClickedShown_TheApplicationsOwnAmongThem() =
		runComposeUiTest {
			var settings by mutableStateOf(Settings(Prefs()))
			var closed = 0

			setContent {
				PrimeTheme {
					SettingsView(
						settings,
						PAGES,
						{ settings = it },
						onApply = {},
						onClose = { closed++ },
						// The application's own check of what it is given.
						blocked =
							"The endpoint must be a URL"
								.takeIf { !settings.edited.endpoint.startsWith("http") },
					)
				}
			}
			// Where the settings name no page, the first.
			onNodeWithTag("page:Display").assertIsSelected()
			onNodeWithTag("theme:Dark").assertExists()
			onNodeWithTag("endpoint").assertDoesNotExist()
			onNodeWithTag("apply").assertIsNotEnabled()
			onNodeWithTag("settings-state").assertTextEquals("")

			// The application's own page, listed after those every application has.
			onNodeWithTag("page:Inference").performClick()
			waitForIdle()
			assertEquals("inference", settings.page)
			onNodeWithTag("page:Inference").assertIsSelected()
			onNodeWithTag("page:Display").assertIsNotSelected()
			onNodeWithTag("theme:Dark").assertDoesNotExist()
			// A move about the window changes nothing.
			onNodeWithTag("apply").assertIsNotEnabled()

			// Its switch and its field change the application's own settings.
			onNodeWithTag("streams").performClick()
			waitForIdle()
			assertFalse(settings.edited.streams)
			onNodeWithTag("settings-state").assertTextEquals("Unsaved changes")
			onNodeWithTag("apply").assertIsEnabled()

			// Written wrong, nothing is applied until it is put right, and the window says why.
			field("endpoint").performTextReplacement("box:1234")
			waitForIdle()
			assertEquals("box:1234", settings.edited.endpoint)
			onNodeWithTag("settings-state").assertTextEquals("The endpoint must be a URL")
			onNodeWithTag("apply").assertIsNotEnabled()
			field("endpoint").performTextReplacement("http://box:1234/v1")
			waitForIdle()
			onNodeWithTag("settings-state").assertTextEquals("Unsaved changes")
			onNodeWithTag("apply").assertIsEnabled()

			// What was not touched is as it was.
			assertEquals(Prefs().look, settings.edited.look)
			assertEquals(
				Prefs(endpoint = "http://box:1234/v1", streams = false),
				settings.over(Prefs()),
			)

			onNodeWithTag("close").performClick()
			waitForIdle()
			assertEquals(1, closed)
		}

	@Test
	fun theDisplayPageChoosesTheThemeEachPartsFontAndSizeAndHowLargeWindowsAreDrawn() =
		runComposeUiTest {
			var settings by mutableStateOf(Settings(Prefs(), page = Pages.DISPLAY))

			setContent {
				PrimeTheme {
					SettingsView(settings, PAGES, { settings = it }, onApply = {}, onClose = {})
				}
			}

			// The theme, one of those this platform offers.
			onNodeWithTag("theme:Dark").performClick()
			waitForIdle()
			assertEquals(Theme.Dark, settings.edited.look.theme)
			onNodeWithTag("theme:Dark").assertIsSelected()
			onNodeWithTag("theme:Light").assertIsNotSelected()

			// A part's text a step larger, and another's two smaller: each its own.
			val usual = Typography()

			fun typed() = settings.edited.look.typography

			fun points(part: TextPart) = typed().pointsOf(part)

			onNodeWithTag("size:General:larger").performClick()
			waitForIdle()
			assertEquals(
				usual.stepped(TextPart.General, 1).pointsOf(TextPart.General),
				points(TextPart.General),
			)
			repeat(2) {
				onNodeWithTag("size:Menus:smaller").performClick()
				waitForIdle()
			}
			assertEquals(
				usual.stepped(TextPart.Menus, -2).pointsOf(TextPart.Menus),
				points(TextPart.Menus),
			)
			assertTrue(points(TextPart.Menus) < usual.pointsOf(TextPart.Menus))
			assertEquals(usual.pointsOf(TextPart.Content), points(TextPart.Content))
			// What the application says a part is, where it says.
			onNodeWithText("The editor and the tree").assertExists()
			onNodeWithText(descriptionOf(TextPart.Menus)).assertExists()

			// A font of the system's, where it has any, chosen from the box of them.
			systemFontFamilies().firstOrNull()?.let { family ->
				onNodeWithTag("font:${TextPart.Content.label}").performClick()
				waitForIdle()
				onNodeWithTag("option:$family").performClick()
				waitForIdle()
				assertEquals(family, typed()[TextPart.Content].family)
				// And the default again, which is no family at all.
				onNodeWithTag("font:${TextPart.Content.label}").performClick()
				waitForIdle()
				onNodeWithTag("option:Default font").performClick()
				waitForIdle()
				assertEquals(null, typed()[TextPart.Content].family)
			}

			// A size typed, with or without its unit, within what there is.
			onNodeWithTag("size:Content:typed").performTextReplacement("30")
			onNodeWithTag("size:Content:typed").performKeyInput { pressKey(Key.Enter) }
			waitForIdle()
			assertEquals(30f, points(TextPart.Content))
			onNodeWithTag("size:Content:typed").performTextReplacement("9000 pt")
			onNodeWithTag("size:Content:typed").performKeyInput { pressKey(Key.Enter) }
			waitForIdle()
			assertEquals(Typography.LARGEST, points(TextPart.Content))

			// A part's font's features, each by a switch in their own dialog: on as the font has it, and off.
			onNodeWithTag("features:Content").performClick()
			waitForIdle()
			onNodeWithTag("feature:calt").assertIsOn()
			onNodeWithTag("feature:zero").assertIsOff()
			onNodeWithTag("features-reset").assertIsNotEnabled()
			// Whatever the font has, a switch that is there to press says what is asked.
			if (featuresOf(typed()[TextPart.Content].family ?: systemMonospace).any {
					it.tag.name ==
						"calt"
				}
			) {
				onNodeWithTag("feature:calt").performClick()
				waitForIdle()
				assertEquals(FontFeatures.of("-calt"), typed()[TextPart.Content].features)
				assertEquals(FontFeatures(), typed()[TextPart.General].features)
				onNodeWithTag("features-reset").performClick()
				waitForIdle()
				assertEquals(FontFeatures(), typed()[TextPart.Content].features)
			}
			onNodeWithTag("features-done").performClick()
			waitForIdle()
			onNodeWithTag("features").assertDoesNotExist()

			// Windows without their title bar, and drawn a step larger, then two smaller.
			onNodeWithTag("titlebar").assertIsOn()
			onNodeWithTag("titlebar").performClick()
			waitForIdle()
			assertFalse(settings.edited.look.titlebar)
			onNodeWithText("100 %").assertExists()
			onNodeWithTag("zoom:larger").performClick()
			waitForIdle()
			assertEquals(1.1f, settings.edited.look.scale)
			onNodeWithText("110 %").assertExists()
			repeat(2) {
				onNodeWithTag("zoom:smaller").performClick()
				waitForIdle()
			}
			assertEquals(0.9f, settings.edited.look.scale)

			// Nothing but how windows look was changed.
			assertEquals(Prefs(look = settings.edited.look), settings.over(Prefs()))
			onNodeWithTag("apply").assertIsEnabled()
		}

	/** Everything a window edits, where the preferences are one part of it, kept apart from the rest. */
	private data class Whole(
		val preferences: Prefs = Prefs(),
		val models: Int = 0,
	)

	@Test
	fun preferencesKeptWithinWhatTheWindowEditsAreSetThroughWhateverReadsThem() =
		runComposeUiTest {
			val pages =
				persistentListOf<SettingsPage<Whole>>(
					displayPage({ it.preferences.look }) {
						copy(preferences = preferences.copy(look = it))
					},
					bindingsPage(Act.ALL, { it.preferences.bindings }, keyboard = Keyboard.Pc) {
						copy(preferences = preferences.copy(bindings = it))
					},
				)

			var settings by mutableStateOf(Settings(Whole(models = 3)))

			setContent {
				PrimeTheme {
					SettingsView(settings, pages, { settings = it }, onApply = {}, onClose = {})
				}
			}
			onNodeWithTag("theme:Light").performClick()
			waitForIdle()
			onNodeWithTag("page:Key bindings").performClick()
			waitForIdle()
			onNodeWithTag("remove:Alt+Left").performClick()
			waitForIdle()

			assertEquals(
				Whole(
					Prefs(
						look = Look(theme = Theme.Light),
						bindings = persistentMapOf("Back" to persistentListOf("Mouse Back")),
					),
					models = 3,
				),
				settings.edited,
			)
		}

	@Test
	fun theInputPageReversesTheWheel_AndSlidesItsSpeedByThePointerAndTheKeys() =
		runComposeUiTest {
			var settings by mutableStateOf(Settings(Prefs(), page = Pages.BINDINGS))

			setContent {
				PrimeTheme {
					SettingsView(settings, PAGES, { settings = it }, onApply = {}, onClose = {})
				}
			}

			// Scrolling is not the key bindings' to set.
			onNodeWithTag("scroll-reversed").assertDoesNotExist()
			onNodeWithTag("page:Input").performClick()
			waitForIdle()

			// The wheel's way, turned round.
			onNodeWithTag("scroll-reversed").assertIsOff()
			onNodeWithTag("scroll-reversed").performClick()
			waitForIdle()
			assertEquals(ScrollDirection.Reversed, settings.edited.look.scrolling)

			// As fast as it usually is, until the track is pressed at its far end: as fast as it goes.
			onNodeWithTag("scroll-speed-shown").assertTextEquals("100 %")
			onNodeWithTag("scroll-speed").performMouseInput { click(centerRight) }
			waitForIdle()
			assertEquals(ScrollSpeed.ALL.last(), settings.edited.look.scrollSpeed)
			onNodeWithTag("scroll-speed-shown").assertTextEquals("300 %")

			// A step back by the keys, then to the slowest.
			onNodeWithTag("scroll-speed").requestFocus()
			onNodeWithTag("scroll-speed").performKeyInput { pressKey(Key.DirectionLeft) }
			waitForIdle()
			onNodeWithTag("scroll-speed-shown").assertTextEquals("275 %")
			onNodeWithTag("scroll-speed").performKeyInput { pressKey(Key.MoveHome) }
			waitForIdle()
			assertEquals(ScrollSpeed.ALL.first(), settings.edited.look.scrollSpeed)

			onNodeWithTag("apply").assertIsEnabled()
			assertEquals(ScrollSpeed.ALL.first(), settings.over(Prefs()).look.scrollSpeed)
		}

	@Test
	fun whatIsChangedIsAppliedOverThePreferencesAsTheyAreByThen_AndTheWindowStaysOpen() =
		runComposeUiTest {
			val store = Stored.inMemory(Prefs())
			var closed = 0

			setContent {
				PrimeTheme { StoredSettings(store, PAGES, onClose = { closed++ }) }
			}
			onNodeWithTag("theme:Dark").performClick()
			waitForIdle()
			onNodeWithTag("apply").assertIsEnabled()
			// Nothing is kept until it is applied.
			assertEquals(Prefs(), store.value.value)

			// The application's window zoomed, and its tree folded away, meanwhile: the page shows the zoom, with the
			// theme still changed.
			store.update { copy(tree = false, look = look.copy(scale = 1.25f)) }
			waitForIdle()
			onNodeWithText("125 %").assertExists()
			onNodeWithTag("theme:Dark").assertIsSelected()
			onNodeWithTag("apply").assertIsEnabled()

			onNodeWithTag("apply").performClick()
			waitForIdle()
			assertEquals(
				Prefs(tree = false, look = Look(theme = Theme.Dark, scale = 1.25f)),
				store.value.value,
			)
			// The window is still there, editing from what is applied.
			assertEquals(0, closed)
			onNodeWithTag("theme:Dark").assertIsSelected()
			onNodeWithTag("apply").assertIsNotEnabled()
			onNodeWithTag("settings-state").assertTextEquals("")

			// And what is changed after is applied too.
			onNodeWithTag("zoom:smaller").performClick()
			waitForIdle()
			onNodeWithTag("apply").performClick()
			waitForIdle()
			assertEquals(1.1f, store.value.value.look.scale)
			assertFalse(store.value.value.tree)
		}

	@Test
	fun anEditIsUndoneAndDoneAgainByItsChords_TheWindowGoingBackToWhereItWasMade() =
		runComposeUiTest {
			val store = Stored.inMemory(Prefs())

			setContent {
				PrimeTheme { StoredSettings(store, PAGES, onClose = {}) }
			}
			onNodeWithTag("theme:Dark").performClick()
			waitForIdle()
			onNodeWithTag("page:Inference").performClick()
			waitForIdle()
			onNodeWithTag("streams").performClick()
			waitForIdle()
			onNodeWithTag("streams").assertIsOff()

			// The last change undone: the page it was made on is where the window already is.
			ctrl(Key.Z)
			onNodeWithTag("streams").assertIsOn()
			onNodeWithTag("apply").assertIsEnabled()

			// The one before: the window goes back to its page, and nothing is left to apply.
			ctrl(Key.Z)
			onNodeWithTag("page:Display").assertIsSelected()
			onNodeWithTag("theme:Dark").assertIsNotSelected()
			onNodeWithTag("apply").assertIsNotEnabled()
			// Nothing more to undo.
			ctrl(Key.Z)
			onNodeWithTag("page:Display").assertIsSelected()

			// Done again, each in turn, by Ctrl+Shift+Z and by Ctrl+Y: the window is where it was when each was undone.
			ctrl(Key.Z, shift = true)
			onNodeWithTag("page:Inference").assertIsSelected()
			onNodeWithTag("streams").assertIsOn()
			onNodeWithTag("apply").assertIsEnabled()
			onNodeWithTag("page:Display").performClick()
			waitForIdle()
			onNodeWithTag("theme:Dark").assertIsSelected()
			// A move about the window forgets nothing that was undone.
			ctrl(Key.Y)
			onNodeWithTag("page:Inference").assertIsSelected()
			onNodeWithTag("streams").assertIsOff()

			// Applied, the edits are forgotten: there is nothing to undo.
			onNodeWithTag("apply").performClick()
			waitForIdle()
			assertEquals(
				Prefs(look = Look(theme = Theme.Dark), streams = false),
				store.value.value,
			)
			ctrl(Key.Z)
			onNodeWithTag("streams").assertIsOff()
			onNodeWithTag("apply").assertIsNotEnabled()
		}

	@Test
	fun askedForAgainAtAPage_TheWindowGoesThereWithWhatWasEditedKept() =
		runComposeUiTest {
			val store = Stored.inMemory(Prefs())
			var page by mutableStateOf<String?>(Pages.INPUT)
			var raised by mutableStateOf(0)

			setContent {
				PrimeTheme {
					StoredSettings(store, PAGES, onClose = {}, page = page, raised = raised)
				}
			}
			onNodeWithTag("page:Input").assertIsSelected()
			onNodeWithTag("scroll-reversed").performClick()
			waitForIdle()

			// "Key bindings…" chosen from the application's menu while the window is open.
			page = Pages.BINDINGS
			raised++
			waitForIdle()
			onNodeWithTag("page:Key bindings").assertIsSelected()
			onNodeWithTag("bindings").assertExists()
			onNodeWithTag("apply").assertIsEnabled()

			// Asked for again where the user has since gone elsewhere.
			onNodeWithTag("page:Display").performClick()
			waitForIdle()
			raised++
			waitForIdle()
			onNodeWithTag("page:Key bindings").assertIsSelected()
		}

	@Test
	fun escapeLeavesTheWindow_ButOnlyStopsWaitingWhileAChordIsAwaited() =
		runComposeUiTest {
			var settings by mutableStateOf(Settings(Prefs(), page = Pages.BINDINGS))
			var closed = 0

			setContent {
				PrimeTheme {
					SettingsView(
						settings,
						PAGES,
						{ settings = it },
						onApply = {},
						onClose = { closed++ },
					)
				}
			}
			onNodeWithTag("chord:Alt+Left").performClick()
			waitForIdle()
			onNodeWithTag("chord:awaited").assertExists()

			press(Key.Escape)
			onNodeWithTag("chord:awaited").assertDoesNotExist()
			assertEquals(0, closed)
			assertEquals(Act.DEFAULT, KEYS.bindings(settings.edited))

			press(Key.Escape)
			assertEquals(1, closed)

			// A chord awaited is awaited no longer on another page, where Escape leaves.
			onNodeWithTag("chord:Alt+Left").performClick()
			waitForIdle()
			onNodeWithTag("page:Input").performClick()
			waitForIdle()
			assertFalse(KEYS.rebinding(settings).listening)
			press(Key.Escape)
			assertEquals(2, closed)
		}

	@Test
	fun aPagesFieldsSayTheKeyboardIsInText() =
		runComposeUiTest {
			val focus = KeyboardFocus()
			var settings by mutableStateOf(Settings(Prefs(), page = Pages.BINDINGS))

			setContent {
				PrimeTheme {
					CompositionLocalProvider(LocalKeyboardFocus provides focus) {
						SettingsView(settings, PAGES, { settings = it }, onApply = {}, onClose = {})
					}
				}
			}
			assertEquals(KeyboardPlace.Elsewhere, focus.place)

			// Ctrl+F, from wherever the keyboard is, goes to the page's filter.
			ctrl(Key.F)
			field("bindings-filter").assertExists()
			assertEquals(KeyboardPlace.TextField, focus.place)

			// The page gone, so is its field.
			onNodeWithTag("page:Inference").performClick()
			waitForIdle()
			assertEquals(KeyboardPlace.Elsewhere, focus.place)
			field("endpoint").performClick()
			waitForIdle()
			assertEquals(KeyboardPlace.TextField, focus.place)
			// Ctrl+F is nothing on a page that finds nothing.
			ctrl(Key.F)
			assertEquals(KeyboardPlace.TextField, focus.place)
		}

	@Test
	fun inALayerOverTheApplicationsWindow_AKeyPressedIsNotAlsoWhatTheWindowBehindDoes() =
		runComposeUiTest {
			val heard = mutableListOf<Bindable>()
			var settings by mutableStateOf(Settings(Prefs(), page = Pages.BINDINGS))
			var open by mutableStateOf(true)

			setContent {
				PrimeTheme {
					HearingKeys(Act.DEFAULT, onAction = { action, _ -> true.also { heard += action } }) {
						Box(Modifier.fillMaxSize().testTag("behind").focusable())
						if (open)
							SettingsLayer {
								SettingsView(
									settings,
									PAGES,
									{ settings = it },
									onApply = {},
									onClose = { open = false },
								)
							}
					}
				}
			}
			onNodeWithTag("settings-layer").assertExists()

			// Going back given Ctrl+S, which saving had: the chord is the binding's, and nothing is saved.
			onNodeWithTag("chord:Alt+Left").performClick()
			waitForIdle()
			onNodeWithTag("chord:awaited").performKeyInput {
				withKeyDown(Key.CtrlLeft) { pressKey(Key.S) }
			}
			waitForIdle()
			assertEquals(
				listOf(chord("Ctrl+S"), chord("Mouse Back")),
				KEYS.bindings(settings.edited).of(Act.Back),
			)
			assertTrue(heard.isEmpty())

			// Nor is a chord pressed there while none is awaited.
			onNodeWithTag("bindings").performKeyInput {
				withKeyDown(Key.CtrlLeft) { pressKey(Key.O) }
			}
			waitForIdle()
			assertTrue(heard.isEmpty())

			// Escape leaves the layer, and the window behind hears its keys again.
			onNodeWithTag("bindings").performKeyInput { pressKey(Key.Escape) }
			waitForIdle()
			onNodeWithTag("settings-layer").assertDoesNotExist()
			onNodeWithTag("behind").requestFocus()
			onNodeWithTag("behind").performKeyInput {
				withKeyDown(Key.CtrlLeft) { pressKey(Key.O) }
			}
			waitForIdle()
			assertEquals(listOf<Bindable>(Act.Open), heard)
		}
}
