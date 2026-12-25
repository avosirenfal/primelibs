package prime.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import prime.keys.Bindings
import prime.keys.Finding
import prime.keys.Hearing
import prime.keys.Rebinding
import prime.ui.PrimeTheme
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The page that rebinds keys as a player rebinds a game's: a binding clicked waits, and the next chord pressed, a key
 * with its modifiers or a mouse button, is it; Escape stops waiting; what had the chord loses it, and the page says
 * so; one its action would be heard nowhere with is refused; and what is changed is put back, one action's or all.
 */
@OptIn(ExperimentalTestApi::class)
class BindingsPageTest {
	/** The window's edits, as the test's own state holds them. */
	private class Window {
		var settings by mutableStateOf(Settings(Prefs(), page = Pages.BINDINGS))

		/** What is written of the keys: what differs from their defaults. */
		val written: Map<String, List<String>> get() = settings.edited.bindings

		val rebinding: Rebinding get() = KEYS.rebinding(settings)
		val bindings: Bindings get() = rebinding.bindings
	}

	/** [test] run on the preferences window, open at its key bindings. */
	private fun windowed(test: ComposeUiTest.(Window) -> Unit) =
		runComposeUiTest {
			val window = Window()

			setContent {
				PrimeTheme {
					SettingsView(
						window.settings,
						PAGES,
						{ window.settings = it },
						onApply = {},
						onClose = {},
					)
				}
			}
			test(window)
		}

	/** Only the actions [words] find shown: the list holds more than is in sight. */
	private fun ComposeUiTest.find(words: String) {
		field("bindings-filter").performTextReplacement(words)
		waitForIdle()
	}

	@Test
	fun aBindingClickedTakesTheNextChordPressed_AKeyOrAMouseButton() =
		windowed { window ->
			onNodeWithTag("apply").assertIsNotEnabled()
			onNodeWithTag("reset-all").assertIsNotEnabled()

			// Back: its first chord clicked, then Escape, which changes nothing.
			onNodeWithTag("chord:Alt+Left").performClick()
			waitForIdle()
			onNodeWithText("Press a key…").assertExists()
			press(Key.Escape)
			assertEquals(Act.Back.defaults, window.bindings.of(Act.Back))
			onNodeWithText("Press a key…").assertDoesNotExist()

			// Back given another chord, from the mouse's middle button, pressed anywhere over the window.
			onNode(hasTestTag("chord:+") and hasAnyAncestor(hasTestTag("binding:Back")))
				.performClick()
			waitForIdle()
			onNodeWithTag("chord:awaited").assertExists()
			onNodeWithTag("page:Display").performMouseInput {
				moveTo(center)
				press(MouseButton.Tertiary)
				release(MouseButton.Tertiary)
			}
			waitForIdle()
			assertEquals(Act.Back.defaults + chord("Mouse Middle"), window.bindings.of(Act.Back))
			// The press was the chord's, and not the page's it was over.
			assertEquals(Pages.BINDINGS, window.settings.page)
			onNodeWithTag("chord:Mouse Middle").assertExists()

			// And a chord removed by its ×.
			onNodeWithTag("remove:Alt+Left").performClick()
			waitForIdle()
			assertEquals(
				listOf(chord("Mouse Back"), chord("Mouse Middle")),
				window.bindings.of(Act.Back),
			)
			onNodeWithTag("apply").assertIsEnabled()

			// Refreshing, found by its name: its first chord clicked, waiting, then Ctrl+K.
			find("Refresh")
			onNodeWithTag("chord:F5").performClick()
			waitForIdle()
			onNodeWithTag("chord:awaited").assertExists()
			ctrl(Key.K)
			assertEquals(listOf(chord("Ctrl+K"), chord("Ctrl+R")), window.bindings.of(Act.Refresh))
			onNodeWithTag("chord:Ctrl+K").assertExists()

			// What is written of them is what differs from their defaults, and nothing else.
			assertEquals(
				persistentMapOf(
					"Back" to persistentListOf("Mouse Back", "Mouse Middle"),
					"Refresh" to persistentListOf("Ctrl+K", "Ctrl+R"),
				),
				window.settings.over(Prefs()).bindings,
			)
		}

	@Test
	fun theBindingsAreFoundByTheirWordsOrByAShortcutPressed_AndTheListsBarShowsItScrolls() =
		windowed { window ->
			onNodeWithTag("bindings-scrollbar").assertExists()
			onNodeWithTag("key-group:Navigation").assertExists()

			// Ctrl+F, from wherever the keyboard is, goes to the filter; words typed there leave the rest out: an
			// action's name, its group's, or a chord's.
			ctrl(Key.F)
			field("bindings-filter").performTextReplacement("palette")
			waitForIdle()
			assertEquals(Finding.Words("palette"), window.rebinding.finding)
			onNodeWithTag("binding:Commands").assertExists()
			onNodeWithTag("binding:Choose").assertExists()
			onNodeWithTag("binding:Back").assertDoesNotExist()
			onNodeWithTag("key-group:Navigation").assertDoesNotExist()
			// What is true of a group's every action is said under its name.
			onNodeWithText("Heard while the palette is open.").assertExists()
			find("ctrl+shift")
			onNodeWithTag("binding:Retry").assertExists()
			onNodeWithTag("binding:Choose").assertDoesNotExist()
			find("no such thing")
			onNodeWithText("No matching actions.").assertExists()

			// The window that finds a shortcut takes a key pressed while it is open, shows what it does, and binds
			// nothing.
			onNodeWithTag("find-by-key").performClick()
			waitForIdle()
			onNodeWithTag("find-shortcut").assertExists()
			onNodeWithText("Press a shortcut").assertExists()
			onNodeWithTag("shortcut-field").performKeyInput {
				withKeyDown(Key.CtrlLeft) { pressKey(Key.S) }
			}
			waitForIdle()
			assertEquals(Hearing.Seeking(chord("Ctrl+S")), window.rebinding.hearing)
			assertEquals(Finding.Shortcut(chord("Ctrl+S")), window.rebinding.finding)
			onNodeWithTag("binding:Save").assertExists()
			onNodeWithTag("binding:Open").assertDoesNotExist()
			assertTrue(window.written.isEmpty())
			assertFalse(window.settings.changed)

			// A mouse's button pressed over its lower part is a shortcut too: one nothing has.
			onNodeWithTag("mouse-shortcut").performMouseInput {
				moveTo(center)
				press(MouseButton.Tertiary)
				release(MouseButton.Tertiary)
			}
			waitForIdle()
			assertEquals(Finding.Shortcut(chord("Mouse Middle")), window.rebinding.finding)
			onNodeWithText("Mouse Middle isn't assigned to anything.").assertExists()

			// Closed, it takes no more keys; what it found is still what is shown, on a cap by the filter, until the
			// cap's × lets go of it.
			onNodeWithTag("shortcut-field").performKeyInput { pressKey(Key.Escape) }
			waitForIdle()
			onNodeWithTag("find-shortcut").assertDoesNotExist()
			assertEquals(
				Hearing.Idle(Finding.Shortcut(chord("Mouse Middle"))),
				window.rebinding.hearing,
			)
			assertFalse(window.rebinding.listening)
			onNodeWithTag("binding:Back").assertDoesNotExist()
			onNodeWithTag("found:remove").performClick()
			waitForIdle()
			assertEquals(Finding.ALL, window.rebinding.finding)
			onNodeWithTag("binding:Back").assertExists()
		}

	@Test
	fun aChordAnotherActionHasIsTakenFromIt_ThePageSaysSo_AndWhatIsChangedIsPutBack() =
		windowed { window ->
			// Saving given F5, which refreshing has.
			find("project")
			onNodeWithTag("chord:Ctrl+S").performClick()
			waitForIdle()
			press(Key.F5)
			assertEquals(listOf(chord("F5")), window.bindings.of(Act.Save))
			assertEquals(listOf(chord("Ctrl+R")), window.bindings.of(Act.Refresh))
			onNodeWithTag("bindings-took").assertTextEquals("F5 was removed from “Refresh”.")
			onNodeWithTag("binding-changed:Save", useUnmergedTree = true).assertExists()
			onNodeWithTag("binding-changed:Open", useUnmergedTree = true).assertDoesNotExist()

			// How many are changed is said by the filter: clicked, only those are shown.
			onNodeWithText("2 changed").assertExists()
			onNodeWithTag("bindings-changed").performClick()
			waitForIdle()
			assertEquals(Finding.Changed, window.rebinding.finding)
			onNodeWithTag("binding:Save").assertExists()
			onNodeWithTag("binding:Refresh").assertExists()
			onNodeWithTag("binding:Open").assertDoesNotExist()

			// One action's put back: its own chords as they came, and no more said of what it took.
			onNodeWithTag("reset:Refresh").performClick()
			waitForIdle()
			assertEquals(Act.Refresh.defaults, window.bindings.of(Act.Refresh))
			onNodeWithTag("reset:Refresh").assertDoesNotExist()
			onNodeWithTag("bindings-took").assertDoesNotExist()

			// All of them: nothing is changed, and nothing waits to be applied.
			onNodeWithTag("reset-all").assertIsEnabled()
			onNodeWithTag("reset-all").performClick()
			waitForIdle()
			assertEquals(Act.DEFAULT, window.bindings)
			assertTrue(window.written.isEmpty())
			onNodeWithText("No shortcuts have been changed.").assertExists()
			onNodeWithTag("reset-all").assertIsNotEnabled()
			onNodeWithTag("apply").assertIsNotEnabled()
		}

	@Test
	fun aKeyThatTypesIsRefusedWhereItsActionIsHeardInText_AndStillAwaited() =
		windowed { window ->
			// The editor's: heard while text is edited, where a letter is a letter, and Backspace takes one away.
			find("run completion")
			onNodeWithTag("chord:Ctrl+Enter").performClick()
			waitForIdle()
			press(Key.K)
			onNodeWithTag("bindings-refused")
				.assertTextEquals("K edits text in the editor, so it needs Ctrl or Alt.")
			assertEquals(chord("K"), window.rebinding.refused)
			assertEquals(Act.DEFAULT, window.bindings)
			// Another is still awaited, and one that types nothing is taken.
			onNodeWithTag("chord:awaited").assertExists()
			ctrl(Key.K)
			assertEquals(listOf(chord("Ctrl+K")), window.bindings.of(Act.Run))
			assertNull(window.rebinding.refused)
			onNodeWithTag("bindings-refused").assertDoesNotExist()

			// The palette's: its keyboard is always in its field, where an arrow moves about and a letter is typed.
			find("run command")
			onNodeWithTag("chord:Enter").performClick()
			waitForIdle()
			press(Key.K)
			onNodeWithTag("bindings-refused")
				.assertTextEquals("K types text, so it needs Ctrl or Alt.")
			press(Key.DirectionDown)
			assertEquals(listOf(chord("Down")), window.bindings.of(Act.Choose))

			// A window's is heard wherever no text is typed: a letter is taken.
			find("refresh")
			onNodeWithTag("chord:F5").performClick()
			waitForIdle()
			press(Key.K)
			assertEquals(listOf(chord("K"), chord("Ctrl+R")), window.bindings.of(Act.Refresh))
			onNodeWithTag("bindings-refused").assertDoesNotExist()
		}
}
