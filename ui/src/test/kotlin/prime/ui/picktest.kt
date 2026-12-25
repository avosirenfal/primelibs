package prime.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A pick button, composed headless: its list opened, narrowed by typing, and picked from by the keys and a click. */
@OptIn(ExperimentalTestApi::class)
class PickTest {
	private data class Model(
		val name: String,
		val id: String,
	)

	private val groups =
		persistentListOf(
			OptionGroup(
				persistentListOf(Model("Opal", "nw-opal-4"), Model("Quartz", "nw-quartz-2")),
				heading = "Northwind",
			),
			OptionGroup(
				persistentListOf(Model("Basalt", "ts-basalt"), Model("Flint", "ts-flint-mini")),
				heading = "Tailspin",
			),
		)

	private fun ComposeUiTest.picker(
		groups: PersistentList<OptionGroup<Model>> = this@PickTest.groups,
	): MutableList<String> {
		val picked = mutableListOf<String>()

		setContent {
			PrimeTheme {
				Box(Modifier.size(600.dp, 500.dp)) {
					PickButton(
						"Add model",
						groups,
						{ it.name },
						tag = "add",
						terms = { listOf(it.name, it.id) },
					) { picked += it.name }
				}
			}
		}

		return picked
	}

	private fun ComposeUiTest.search(): SemanticsNodeInteraction =
		onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("add-search")))

	@Test
	fun theButtonOpensItsOptionsInTheirGroups_WideEnough_TheFieldHavingTheKeyboard() =
		runComposeUiTest {
			val picked = picker()

			onNodeWithTag("options").assertDoesNotExist()
			onNodeWithTag("add").performClick()
			waitForIdle()
			search().assertIsFocused()
			onNodeWithText("Northwind").assertExists()
			onNodeWithText("Tailspin").assertExists()
			onNodeWithTag("add-option:Flint").assertExists()
			// As wide as a list of long names needs, wider than its button: 360, less its room inside its edges.
			assertEquals(
				360 - 2 * 4,
				onNodeWithTag("options")
					.fetchSemanticsNode()
					.size.width,
			)

			// Escape closes it, with nothing picked.
			search().performKeyInput { pressKey(Key.Escape) }
			waitForIdle()
			onNodeWithTag("options").assertDoesNotExist()
			assertEquals(emptyList<String>(), picked)
		}

	@Test
	fun whatIsTypedNarrowsTheOptions_EnterPicksTheOneLit_AndAClickAnyOfThem() =
		runComposeUiTest {
			val picked = picker()

			// By any of its names: "mini" is in Flint's id alone, and Enter picks it, the first left.
			onNodeWithTag("add").performClick()
			waitForIdle()
			search().performTextReplacement("mini")
			waitForIdle()
			onNodeWithTag("add-option:Flint").assertExists()
			onNodeWithTag("add-option:Opal").assertDoesNotExist()
			onNodeWithText("Northwind").assertDoesNotExist()
			search().performKeyInput { pressKey(Key.Enter) }
			waitForIdle()
			assertEquals(listOf("Flint"), picked)
			onNodeWithTag("options").assertDoesNotExist()

			// Opened again, nothing is typed; Down goes through the options, across their groups.
			onNodeWithTag("add").performClick()
			waitForIdle()
			onNodeWithTag("add-option:Opal").assertExists()
			search().performKeyInput {
				pressKey(Key.DirectionDown)
				pressKey(Key.DirectionDown)
				pressKey(Key.DirectionDown)
				pressKey(Key.DirectionUp)
				pressKey(Key.Enter)
			}
			waitForIdle()
			assertEquals(listOf("Flint", "Basalt"), picked)

			onNodeWithTag("add").performClick()
			waitForIdle()
			onNodeWithTag("add-option:Quartz").performClick()
			waitForIdle()
			assertEquals(listOf("Flint", "Basalt", "Quartz"), picked)
			onNodeWithTag("options").assertDoesNotExist()

			// What names none picks none.
			onNodeWithTag("add").performClick()
			waitForIdle()
			search().performTextReplacement("granite")
			waitForIdle()
			onNodeWithText("No matches").assertExists()
			search().performKeyInput { pressKey(Key.Enter) }
			waitForIdle()
			assertEquals(3, picked.size)
		}

	@Test
	fun withNothingToPickFrom_TheButtonCannotBePressed() =
		runComposeUiTest {
			picker(persistentListOf(OptionGroup(persistentListOf(), heading = "Northwind")))

			onNodeWithTag("add").assertIsNotEnabled()
		}
}
