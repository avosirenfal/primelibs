package prime.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.keys.Bindable
import prime.keys.Finding
import prime.keys.Keyboard
import prime.keys.Slot
import prime.ui.PrimeTheme
import prime.ui.Act as Does

/** What the application says of its picker's keys: saving is the dialog's own there, until it is given up. */
internal fun pickerMarks(preferences: Prefs, onGive: () -> Unit = {}): BindingMarks {
	val taken = preferences.layered.bindings(Act.ALL, PICKER, Keyboard.Pc).of(Act.Save)

	return BindingMarks(
		"taken by the dialog",
		if (taken.isEmpty())
			persistentMapOf()
		else
			persistentMapOf<Bindable, BindingMark>(
				Act.Save to
					BindingMark(
						persistentMapOf(taken.first() to ChordMark("The dialog saves with this")),
						"The dialog has ${taken.first().said(Keyboard.Pc)} first",
						remedy = Does("Unbind here", "give:Save", onClick = onGive),
					),
			),
	)
}

/** The pages of an application whose keys are in layers: those that hold everywhere, and a picker's over them. */
internal val LAYER_PAGES: PersistentList<SettingsPage<Prefs>> by lazy {
	persistentListOf(
		layerPage(
			Act.ALL,
			EVERYWHERE,
			Prefs::layered,
			"Key bindings",
			Pages.BINDINGS,
			Keyboard.Pc,
		) {
			layered(it)
		},
		layerPage(
			Act.ALL,
			PICKER,
			Prefs::layered,
			keyboard = Keyboard.Pc,
			marks = { pickerMarks(it) },
		) { layered(it) },
	)
}

/**
 * The page that rebinds the keys of one layer: every action's chords are what the layer inherits until they are set
 * there, the page says which are, and puts one or all back to what is inherited; and what the application marks of
 * the actions is shown, counted, and found.
 */
@OptIn(ExperimentalTestApi::class)
class LayerPageTest {
	/** Only the actions [words] find shown. */
	private fun ComposeUiTest.find(words: String) {
		field("bindings-filter").performTextReplacement(words)
		waitForIdle()
	}

	/** What is tagged [tag], clicked. */
	private fun ComposeUiTest.click(tag: String) {
		onNodeWithTag(tag).performClick()
		waitForIdle()
	}

	/** The words of what is tagged [tag]. */
	private fun ComposeUiTest.said(tag: String): String =
		onNodeWithTag(tag)
			.fetchSemanticsNode()
			.config
			.getOrNull(SemanticsProperties.Text)
			.orEmpty()
			.joinToString("") { it.text }

	@Test
	fun aLayersKeysAreInheritedUntilSetThere_ThePageSaysWhichAre_AndPutsThemBack() =
		runComposeUiTest {
			var settings by mutableStateOf(
				Settings(
					Prefs(bindings = persistentMapOf("Refresh" to persistentListOf("F6"))),
					page = PICKED,
				),
			)

			val keys = LAYER_PAGES[1].keys!!

			setContent {
				PrimeTheme {
					SettingsView(settings, LAYER_PAGES, { settings = it }, onApply = {}, onClose = {})
				}
			}
			assertEquals(PICKED, LAYER_PAGES[1].key)
			assertEquals("Picker", LAYER_PAGES[1].label)
			// What holds everywhere is what the picker has, changed there as it is: nothing is set here.
			find("Refresh")
			onNodeWithTag("chord:F6").assertExists()
			onNodeWithTag("binding-changed:Refresh").assertDoesNotExist()
			onNodeWithTag("bindings-changed").assertDoesNotExist()
			onNodeWithTag("reset-all").assertIsNotEnabled()
			assertTrue(onAllNodesWithText("Everywhere").fetchSemanticsNodes().isNotEmpty())

			// Given a chord here, it is the picker's alone, and the page says so.
			settings =
				keys.rebound(
					settings,
					keys
						.rebinding(settings)
						.awaiting(Slot.Bound(Act.Refresh, chord("F6")))
						.pressed(chord("F7")),
				)
			waitForIdle()
			assertEquals(
				persistentMapOf("Refresh" to persistentListOf("F7")),
				settings.edited.picker,
			)
			assertEquals(
				persistentMapOf("Refresh" to persistentListOf("F6")),
				settings.edited.bindings,
			)
			onNodeWithTag("binding-changed:Refresh").assertExists()
			assertEquals("1 set for Picker", said("bindings-changed"))
			onNodeWithTag("reset:Refresh").assertExists()
			onNodeWithTag("reset-all").assertIsEnabled()

			// Inherited again, it is what holds everywhere, and not what the action came with.
			click("reset:Refresh")
			assertEquals(persistentMapOf<String, PersistentList<String>>(), settings.edited.picker)
			onNodeWithTag("chord:F6").assertExists()
			onNodeWithTag("binding-changed:Refresh").assertDoesNotExist()
		}

	@Test
	fun whatTheApplicationMarksIsShownOnItsRows_Counted_Found_AndPutRightInOneClick() =
		runComposeUiTest {
			var settings by mutableStateOf(Settings(Prefs(), page = PICKED))
			val keys = LAYER_PAGES[1].keys!!

			val pages =
				persistentListOf(
					bindingsPage(keys, "Picker", PICKED) { preferences ->
						pickerMarks(preferences) {
							settings =
								keys.rebound(
									settings,
									keys
										.rebinding(settings)
										.removed(Slot.Bound(Act.Save, chord("Ctrl+S"))),
								)
						}
					},
				)

			setContent {
				PrimeTheme {
					SettingsView(settings, pages, { settings = it }, onApply = {}, onClose = {})
				}
			}
			assertEquals("1 taken by the dialog", said("bindings-marked"))
			// Only what is marked, where that is asked for.
			click("bindings-marked")
			assertEquals(Finding.Marked, keys.rebinding(settings).finding)
			onNodeWithTag("binding:Save").assertExists()
			onNodeWithTag("binding:Back").assertDoesNotExist()
			assertEquals("The dialog has Ctrl+S first", said("binding-note:Save"))

			// What puts it right is the application's to do: the chord is unbound here, and nothing is marked.
			click("give:Save")
			assertEquals(
				persistentMapOf("Save" to persistentListOf<String>()),
				settings.edited.picker,
			)
			onNodeWithTag("binding-note:Save").assertDoesNotExist()
			// The filter stays to be let go of, and is gone once it is.
			assertEquals("0 taken by the dialog", said("bindings-marked"))
			click("bindings-marked")
			onNodeWithTag("bindings-marked").assertDoesNotExist()
		}

	private companion object {
		/** The key of the page of the picker's keys. */
		const val PICKED = "${Pages.BINDINGS}:picker"
	}
}
