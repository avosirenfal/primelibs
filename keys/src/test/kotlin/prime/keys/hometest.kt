package prime.keys

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * A window's keys heard from the moment it opens: a window composed headless and pressed at before anything in it
 * was clicked or given the keyboard, after what had the keyboard went, and with something of its own that asks for
 * the keyboard as it opens. Each is a way an application's shortcuts once did nothing until something was clicked.
 */
@OptIn(ExperimentalTestApi::class)
class HomeTest {
	private val heard = mutableListOf<Bindable>()

	/** Whether the window's button is there, can be pressed, and whether a window is open over the rest. */
	private var shown by mutableStateOf(true)
	private var enabled by mutableStateOf(true)
	private var over by mutableStateOf(false)
	private val named = TextFieldState()

	@Composable
	private fun Window(content: @Composable () -> Unit) {
		HearingKeys(
			Act.DEFAULT,
			Modifier.fillMaxSize().testTag("window"),
			onAction = { action, _ -> true.also { heard += action } },
		) {
			Column { content() }
		}
	}

	@Composable
	private fun Button() {
		if (shown)
			Box(
				Modifier
					.testTag("button")
					.size(200.dp, 30.dp)
					.focusProperties { canFocus = enabled }
					.focusable(),
			)
	}

	/** Ctrl+S pressed on the window, wherever its keyboard is: nothing is asked to take the keyboard first. */
	private fun ComposeUiTest.save() {
		onNodeWithTag(
			"window",
		).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
		waitForIdle()
	}

	@Test
	fun aKeyIsHeardBeforeAnythingHasBeenGivenTheKeyboard() =
		runComposeUiTest {
			setContent { Window { Button() } }
			waitForIdle()

			save()

			assertEquals(listOf<Bindable>(Act.Save), heard)
		}

	@Test
	fun aWindowWithNothingInItThatTakesTheKeyboardHearsItsKeys() =
		runComposeUiTest {
			setContent { Window { Box(Modifier.size(200.dp, 30.dp)) } }
			waitForIdle()

			save()

			assertEquals(listOf<Bindable>(Act.Save), heard)
		}

	@Test
	fun theKeysAreHeardAfterWhatHadTheKeyboardIsGone() =
		runComposeUiTest {
			setContent { Window { Button() } }
			onNodeWithTag("button").requestFocus()
			waitForIdle()

			shown = false
			waitForIdle()
			save()

			assertEquals(listOf<Bindable>(Act.Save), heard)
		}

	@Test
	fun theKeysAreHeardAfterWhatHadTheKeyboardCanNoLongerHaveIt() =
		runComposeUiTest {
			setContent { Window { Button() } }
			onNodeWithTag("button").requestFocus()
			waitForIdle()

			enabled = false
			waitForIdle()
			save()

			assertEquals(listOf<Bindable>(Act.Save), heard)
		}

	@Test
	fun whatAsksForTheKeyboardAsTheWindowOpensKeepsIt() =
		runComposeUiTest {
			setContent {
				Window {
					val field = remember { FocusRequester() }

					LaunchedEffect(Unit) { field.requestFocus() }
					Button()
					BasicTextField(
						named,
						Modifier
							.typedIn()
							.focusRequester(field)
							.testTag("name")
							.size(200.dp, 30.dp),
					)
				}
			}
			waitForIdle()

			onNodeWithTag("name").assertIsFocused()
			save()

			assertEquals(listOf<Bindable>(Act.Save), heard)
		}

	@Test
	fun whatIsGivenTheKeyboardKeepsIt() =
		runComposeUiTest {
			setContent { Window { Button() } }
			waitForIdle()

			onNodeWithTag("button").requestFocus()
			waitForIdle()

			onNodeWithTag("button").assertIsFocused()
		}

	@Test
	fun aWindowOpenOverTheRestKeepsTheKeyboardItTook() =
		runComposeUiTest {
			setContent {
				Window {
					Button()
					if (over)
						Popup(properties = PopupProperties(focusable = true)) {
							val field = remember { FocusRequester() }

							LaunchedEffect(Unit) { field.requestFocus() }
							BasicTextField(
								named,
								Modifier.focusRequester(field).testTag("name").size(200.dp, 30.dp),
							)
						}
				}
			}
			waitForIdle()

			over = true
			waitForIdle()

			onNodeWithTag("name").assertIsFocused()
			onNodeWithTag("name").performTextInput("kept")
			assertEquals("kept", named.text.toString())

			// And closed, the keyboard is the window's again.
			over = false
			waitForIdle()
			save()

			assertEquals(listOf<Bindable>(Act.Save), heard)
		}
}
