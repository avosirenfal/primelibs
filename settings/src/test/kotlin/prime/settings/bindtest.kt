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
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import prime.keys.Bindable
import prime.keys.Bindings
import prime.keys.Chord
import prime.keys.Scope
import prime.ui.PrimeTheme

/**
 * The window that binds a key to one action: the key pressed in it offered, what else has it said to lose it, one the
 * action would be heard nowhere with refused, the keys it has taken away, and nothing kept until it is applied.
 */
@OptIn(ExperimentalTestApi::class)
class BindTest {
	/** What the window was left with: how many times, and the bindings it gave, where it gave any. */
	private class Done {
		var times by mutableStateOf(0)
		var bindings: Bindings? = null
	}

	/** [test] run on the window that binds a key to [action], over the bindings as they come. */
	private fun binding(action: Bindable, test: ComposeUiTest.(Done) -> Unit) =
		runComposeUiTest {
			val done = Done()

			setContent {
				PrimeTheme {
					if (done.times == 0)
						BindLayer(action, Act.DEFAULT) {
							done.bindings = it
							done.times++
						}
				}
			}
			waitForIdle()
			test(done)
		}

	/** [key] pressed in the window's field, with Ctrl held where [ctrl]. */
	private fun ComposeUiTest.pressed(key: Key, ctrl: Boolean = false) {
		onNodeWithTag("bind-field").performKeyInput {
			if (ctrl)
				withKeyDown(Key.CtrlLeft) { pressKey(key) }
			else
				pressKey(key)
		}
		waitForIdle()
	}

	@Test
	fun theKeyPressedIsOffered_WhatElseHasItSaidToLoseIt_AndKeptWhenApplied() =
		binding(Act.Save) { done ->
			onNodeWithTag("bind-label").assertTextEquals("Save project")
			onNodeWithTag("bind-where").assertTextEquals("anywhere")
			onNodeWithTag("bind-key:Ctrl+S").assertExists()
			onNodeWithTag("bind-pressed").assertTextEquals("Press keys or a mouse button")
			onNodeWithTag("bind-apply").assertIsNotEnabled()

			// A key nothing has: offered, and nothing loses it.
			pressed(Key.F8)
			onNodeWithTag("bind-pressed").assertTextEquals("F8")
			onNodeWithTag("bind-clash:Replaces").assertDoesNotExist()
			onNodeWithTag("bind-apply").assertIsEnabled()

			// One that refreshing has takes its place: refreshing would lose it.
			pressed(Key.F5)
			onNodeWithTag("bind-pressed").assertTextEquals("F5")
			onNodeWithTag("bind-clash:Replaces").assertExists()
			onNodeWithText("Refresh").assertExists()

			// The one it has already is not offered again.
			pressed(Key.S, ctrl = true)
			onNodeWithTag("bind-already").assertExists()
			onNodeWithTag("bind-apply").assertIsNotEnabled()

			pressed(Key.F5)
			onNodeWithTag("bind-apply").performClick()
			waitForIdle()
			assertEquals(1, done.times)
			assertEquals(listOf(chord("Ctrl+S"), chord("F5")), done.bindings!!.of(Act.Save))
			assertEquals(listOf(chord("Ctrl+R")), done.bindings!!.of(Act.Refresh))
			onNodeWithTag("bind").assertDoesNotExist()
		}

	@Test
	fun aKeyItsActionWouldBeHeardNowhereWithIsRefused_AndAMouseButtonIsAKey() =
		binding(Act.Run) { done ->
			onNodeWithTag("bind-where").assertTextEquals(Act.Run.where!!)

			// The editor's: a letter is a letter there.
			pressed(Key.K)
			onNodeWithTag("bind-refused")
				.assertTextEquals("K edits text in the editor, so it needs Ctrl or Alt.")
			onNodeWithTag("bind-apply").assertIsNotEnabled()

			// A mouse's button pressed over the field types nothing.
			onNodeWithTag("bind-field").performMouseInput {
				moveTo(center)
				press(MouseButton.Tertiary)
				release(MouseButton.Tertiary)
			}
			waitForIdle()
			onNodeWithTag("bind-pressed").assertTextEquals("Mouse Middle")
			onNodeWithTag("bind-refused").assertDoesNotExist()
			onNodeWithTag("bind-apply").performClick()
			waitForIdle()
			assertEquals(
				listOf(chord("Ctrl+Enter"), chord("Mouse Middle")),
				done.bindings!!.of(Act.Run),
			)
		}

	/** What a drag does: done while its chord is held. */
	private object Drag : Bindable {
		override val key = "Drag"
		override val label = "Drag"
		override val group = Groups.View
		override val scope = Scope.Window
		override val defaults = emptyList<Chord>()
		override val held = true
	}

	@Test
	fun theButtonsEveryClickIsAreOfferedOnlyForWhatIsDoneWhileOneIsHeld() {
		binding(Act.Refresh) {
			onNodeWithTag("bind-field").performMouseInput { click(center) }
			waitForIdle()
			onNodeWithTag("bind-pressed").assertTextEquals("Press keys or a mouse button")
		}
		binding(Drag) { done ->
			onNodeWithTag("bind-field").performMouseInput { click(center) }
			waitForIdle()
			onNodeWithTag("bind-pressed").assertTextEquals("Mouse Left")
			onNodeWithTag("bind-field").performMouseInput { rightClick(center) }
			waitForIdle()
			onNodeWithTag("bind-pressed").assertTextEquals("Mouse Right")
			onNodeWithTag("bind-apply").performClick()
			waitForIdle()
			assertEquals(listOf(chord("Mouse Right")), done.bindings!!.of(Drag))
		}
	}

	@Test
	fun theKeysItHasAreTakenAwayThere_AndNothingIsKeptOnCancelOrEscape() {
		binding(Act.Refresh) { done ->
			onNodeWithTag("bind-remove:F5").performClick()
			waitForIdle()
			onNodeWithTag("bind-key:F5").assertDoesNotExist()
			onNodeWithTag("bind-key:Ctrl+R").assertExists()
			onNodeWithTag("bind-remove:Ctrl+R").performClick()
			waitForIdle()
			onNodeWithTag("bind-none").assertExists()
			onNodeWithTag("bind-apply").performClick()
			waitForIdle()
			assertEquals(emptyList<Any>(), done.bindings!!.of(Act.Refresh))
			assertEquals(Act.Save.defaults, done.bindings!!.of(Act.Save))
		}
		binding(Act.Refresh) { done ->
			onNodeWithTag("bind-remove:F5").performClick()
			waitForIdle()
			onNodeWithTag("bind-cancel").performClick()
			waitForIdle()
			assertEquals(1, done.times)
			assertNull(done.bindings)
		}
		// Escape is never the key offered: it leaves.
		binding(Act.Refresh) { done ->
			pressed(Key.F8)
			pressed(Key.Escape)
			assertEquals(1, done.times)
			assertNull(done.bindings)
		}
	}
}
