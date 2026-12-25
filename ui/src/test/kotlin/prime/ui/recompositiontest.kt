package prime.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.values.Value

/**
 * How much of a window a change composes again: only what shows what changed. A form of many fields, each a part of
 * one value, is typed into and switched; what was composed for it is counted ([composedDuring]). Wired through a
 * [Changer], a letter composes the one field it was typed in. Wired the way that reads most easily without one, it
 * composes every field of the form, which is why nothing here is wired so.
 */
@OptIn(ExperimentalTestApi::class)
class RecompositionTest {
	/** What the form edits: many names, and a switch that has nothing to do with them. */
	@Value
	data class Form(
		val names: PersistentList<String> = List(ROWS) { "name $it" }.toPersistentList(),
		val shared: Boolean = false,
	)

	private var form by mutableStateOf(Form())

	/** A row of the form: one name, and what changes it. */
	@Composable
	private fun NameRow(at: Int, name: String, change: Changer<String>) {
		Field(name, change.set, Modifier.testTag("name-$at"))
	}

	/** The form as a part with a Changer wires it: each control handed its own part's. */
	@Composable
	private fun Wired(form: Form, change: Changer<Form>) {
		val names = change.rememberPart(Form::names) { copy(names = it) }
		val shared = change.rememberPart(Form::shared) { copy(shared = it) }

		Column {
			Switch(form.shared, Modifier.testTag("shared"), onChange = shared.set)
			form.names.forEachIndexed { at, name -> NameRow(at, name, names.rememberItem(at)) }
		}
	}

	/** The same form with each control handed a function that holds the form it was composed with. */
	@Composable
	private fun Captured(form: Form, onForm: (Form) -> Unit) {
		Column {
			Switch(form.shared, Modifier.testTag("shared")) { onForm(form.copy(shared = it)) }
			form.names.forEachIndexed { at, name ->
				Field(
					name,
					{ onForm(form.copy(names = form.names.replacingAt(at, it))) },
					Modifier.testTag("name-$at"),
				)
			}
		}
	}

	/** What is composed again while [steps] are done to the form drawn by [content]. */
	private fun composedBy(
		content: @Composable () -> Unit,
		steps: ComposeUiTest.() -> Unit,
	): Composed {
		var composed: Composed? = null

		runComposeUiTest {
			setContent { PrimeTheme(content = content) }
			waitForIdle()
			// The keyboard is put in the field first: taking it is not what is measured.
			onNodeWithTag("name-3").performClick()
			waitForIdle()
			composed = composedDuring { steps() }.second
		}

		return composed!!
	}

	/** [letters] typed one at a time at the end of the fourth name, the window settling after each. */
	private fun ComposeUiTest.typed(letters: String) {
		for (letter in letters) {
			onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("name-3")))
				.performTextInput(letter.toString())
			waitForIdle()
		}
	}

	@Test
	fun aLetterTypedComposesTheFieldItWasTypedIn_AndNoOther() {
		val composed =
			composedBy({ Wired(form, rememberChanger(form) { form = it }) }) { typed(LETTERS) }

		assertEquals("name 3$LETTERS", form.names[3])
		assertEquals(LETTERS.length, composed["Field"], "$composed")
		assertEquals(LETTERS.length, composed["NameRow"], "$composed")
		assertEquals(0, composed["Switch"], "$composed")
	}

	@Test
	fun aSwitchThrownComposesNoField() {
		val composed =
			composedBy({ Wired(form, rememberChanger(form) { form = it }) }) {
				repeat(4) {
					onNodeWithTag("shared").performClick()
					waitForIdle()
				}
			}

		assertEquals(false, form.shared)
		assertEquals(0, composed["NameRow"], "$composed")
		// The one field that had the keyboard draws itself without it, once, as the switch takes it.
		assertEquals(1, composed["Field"], "$composed")
	}

	@Test
	fun wiredWithoutAChanger_ALetterTypedComposesEveryField() {
		val composed = composedBy({ Captured(form) { form = it } }) { typed(LETTERS) }

		assertEquals("name 3$LETTERS", form.names[3])
		// Every field is handed a new function for every letter, and so is composed again for it: what the count
		// above is held against.
		assertTrue(composed["Field"] >= ROWS * LETTERS.length, "$composed")
	}

	private companion object {
		const val ROWS = 40
		const val LETTERS = "abcdefgh"
	}
}
