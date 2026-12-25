package prime.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The menus as a user meets them: a button's menu and a context menu composed headless, then clicked and typed at
 * through Compose's own test input, and what they show and what they give checked.
 */
@OptIn(ExperimentalTestApi::class)
class MenuViewTest {
	/** What a menu here gives when an entry of it is chosen. */
	private sealed interface Did {
		data class Toggled(
			val kind: String,
		) : Did

		data class Only(
			val kind: String,
		) : Did

		data object Cleared : Did

		data object ToggledHiddenFolders : Did

		data object ToggledHiddenFiles : Did

		data class Sorted(
			val by: String,
		) : Did

		data class Viewed(
			val shown: String,
		) : Did

		data class Done(
			val what: String,
		) : Did
	}

	/** What the menus set, and what was done from them, as whatever a window keeps would be. */
	private class Shown {
		var kinds by mutableStateOf(emptySet<String>())
		var hiddenFolders by mutableStateOf(false)
		var hiddenFiles by mutableStateOf(true)
		var sort by mutableStateOf("Name")
		var view by mutableStateOf("List")
		var done = emptyList<String>()

		fun act(did: Did) {
			when (did) {
				is Did.Toggled ->
					kinds =
						if (did.kind in kinds)
							kinds - did.kind
						else
							kinds + did.kind
				is Did.Only -> kinds = setOf(did.kind)
				Did.Cleared -> kinds = emptySet()
				Did.ToggledHiddenFolders -> hiddenFolders = !hiddenFolders
				Did.ToggledHiddenFiles -> hiddenFiles = !hiddenFiles
				is Did.Sorted -> sort = did.by
				is Did.Viewed -> view = did.shown
				is Did.Done -> done = done + did.what
			}
		}

		/** A box for each kind, under what clears them; and what is hidden, shown or not, apart from the kinds. */
		fun filters(): Menu<Did> =
			menu {
				button("Clear filters", Did.Cleared, enabled = kinds.isNotEmpty())
				separator()
				for (kind in KINDS)
					check(kind, kind in kinds, Did.Toggled(kind), alternate = Did.Only(kind))
				separator()
				check("Show hidden folders", hiddenFolders, Did.ToggledHiddenFolders)
				check("Show hidden files", hiddenFiles, Did.ToggledHiddenFiles)
			}

		/** The menu of the space around the rows: what is rarely wanted only with Shift held as it opens. */
		fun context(held: Set<Held>): Menu<Did> =
			menu {
				item("New folder", Did.Done("New folder"), keys = "Ctrl+Shift+N")
				separator()
				submenu("Sort by") {
					for (by in listOf("Name", "Size"))
						radio(by, sort == by, Did.Sorted(by))
				}
				submenu("View") {
					for (shown in listOf("List", "Gallery"))
						radio(shown, view == shown, Did.Viewed(shown))
				}
				if (Held.Shift in held) {
					separator()
					item("Refresh", Did.Done("Refresh"), keys = "F5")
					check("Show hidden folders", hiddenFolders, Did.ToggledHiddenFolders)
					check("Show hidden files", hiddenFiles, Did.ToggledHiddenFiles)
				}
			}
	}

	/** A window of a toolbar with a filters button, over an area with a context menu: what [test] works. */
	private fun menus(test: ComposeUiTest.(Shown) -> Unit) =
		runComposeUiTest {
			val shown = Shown()

			setContent {
				PrimeTheme {
					val menus = rememberContextMenus<Did>()

					Column(Modifier.fillMaxSize()) {
						MenuButton(
							Glyph.Filter,
							"Filters",
							menu = shown::filters,
							onAction = shown::act,
							modifier = Modifier.testTag("filters"),
							selected = shown.kinds.isNotEmpty(),
						)
						Box(
							Modifier
								.fillMaxSize()
								.focusable()
								.contextMenu(menus) { held -> shown.context(held) }
								.testTag("area"),
						)
					}
					ContextMenuHost(menus, shown::act)
				}
			}
			test(shown)
		}

	/** What has the keyboard: the menu open, where one is. */
	private fun ComposeUiTest.focused(): SemanticsNodeInteraction =
		(isFocused() and hasTestTag("menu"))
			.takeIf { onAllNodes(it).fetchSemanticsNodes().isNotEmpty() }
			?.let { onNode(it) }
			?: onNode(isFocused())

	private fun ComposeUiTest.press(key: Key) = focused().performKeyInput { pressKey(key) }

	/** [key] pressed with Ctrl held, on whatever has the keyboard. */
	private fun ComposeUiTest.ctrl(key: Key) =
		focused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(key) } }

	/** What is tagged [tag] clicked with Ctrl held. */
	private fun ComposeUiTest.ctrlClick(tag: String) {
		focused().performKeyInput { keyDown(Key.CtrlLeft) }
		onNodeWithTag(tag).performMouseInput { click() }
		focused().performKeyInput { keyUp(Key.CtrlLeft) }
	}

	/** The area pressed with the right button, with Shift held where [shift]. */
	private fun ComposeUiTest.rightClickArea(shift: Boolean = false) {
		if (shift) {
			onNodeWithTag("area").requestFocus()
			onNodeWithTag("area").performKeyInput { keyDown(Key.ShiftLeft) }
		}
		onNodeWithTag("area").performMouseInput { rightClick(center) }
		if (shift)
			onNodeWithTag("area").performKeyInput { keyUp(Key.ShiftLeft) }
		waitForIdle()
	}

	/** No menu is open. */
	private fun ComposeUiTest.noMenu() =
		assertEquals(0, onAllNodes(hasTestTag("menu")).fetchSemanticsNodes().size)

	@Test
	fun theFilterMenuTicksKindsStayingOpenAndClearsThem() =
		menus { shown ->
			// Nothing is ticked, so there is nothing to clear.
			onNodeWithTag("filters").performClick()
			onNodeWithTag("menu:Clear filters").assertIsNotEnabled()
			onNodeWithTag("menu:Images").assertIsNotSelected()

			// A box ticked shows its kind alone, and the menu is still there to tick another in.
			onNodeWithTag("menu:Images").performClick()
			onNodeWithTag("menu:Images").assertIsSelected()
			assertEquals(setOf("Images"), shown.kinds)
			onNodeWithTag("menu:Videos").performClick()
			onNodeWithTag("menu:Videos").assertIsSelected()
			onNodeWithTag("menu:Images").assertIsSelected()
			assertEquals(setOf("Images", "Videos"), shown.kinds)
			onNodeWithTag("menu:Clear filters").assertIsEnabled()

			// Unticked, a kind is no longer shown, and the rest are as they were; ticked again, it is back.
			onNodeWithTag("menu:Images").performClick()
			onNodeWithTag("menu:Images").assertIsNotSelected()
			onNodeWithTag("menu:Videos").assertIsSelected()
			onNodeWithTag("menu:Images").performClick()
			assertEquals(setOf("Images", "Videos"), shown.kinds)

			// With Ctrl, a third is the only one ticked, whichever were; and the menu is open still.
			ctrlClick("menu:Folders")
			onNodeWithTag("menu:Folders").assertIsSelected()
			onNodeWithTag("menu:Images").assertIsNotSelected()
			onNodeWithTag("menu:Videos").assertIsNotSelected()
			assertEquals(setOf("Folders"), shown.kinds)

			// With Ctrl on the one ticked, it stays the one.
			ctrlClick("menu:Folders")
			onNodeWithTag("menu:Folders").assertIsSelected()

			// Cleared, every kind is shown, the menu is closed, and the button no longer says a filter is on.
			onNodeWithTag("menu:Clear filters").performClick()
			noMenu()
			assertEquals(emptySet<String>(), shown.kinds)
			onNodeWithTag("filters").assertIsNotSelected()

			// What is hidden is shown or not apart from the kinds, each box leaving the menu open; Ctrl means
			// nothing to them.
			onNodeWithTag("filters").performClick()
			onNodeWithTag("menu:Show hidden folders").performClick()
			onNodeWithTag("menu:Show hidden folders").assertIsSelected()
			ctrlClick("menu:Show hidden files")
			onNodeWithTag("menu:Show hidden files").assertIsNotSelected()
			onNodeWithTag("menu:Show hidden folders").assertIsSelected()
			assertEquals(true to false, shown.hiddenFolders to shown.hiddenFiles)
		}

	@Test
	fun aMenuIsWorkedByTheKeyboard() =
		menus { shown ->
			onNodeWithTag("filters").performClick()
			// There is nothing to clear, so Down lights Folders first; Enter ticks it, and the menu stays.
			press(Key.DirectionDown)
			press(Key.Enter)
			onNodeWithTag("menu:Folders").assertIsSelected()
			assertEquals(setOf("Folders"), shown.kinds)

			// Space ticks as Enter does: the images as well.
			press(Key.DirectionDown)
			press(Key.Spacebar)
			onNodeWithTag("menu:Images").assertIsSelected()
			onNodeWithTag("menu:Folders").assertIsSelected()

			// With Ctrl, the one lit is the only one ticked.
			press(Key.DirectionDown)
			ctrl(Key.Enter)
			onNodeWithTag("menu:Videos").assertIsSelected()
			onNodeWithTag("menu:Images").assertIsNotSelected()
			onNodeWithTag("menu:Folders").assertIsNotSelected()
			assertEquals(setOf("Videos"), shown.kinds)

			// Home lights what clears them, now that there is something to clear: Enter does it, and closes the menu.
			press(Key.MoveHome)
			press(Key.Enter)
			noMenu()
			assertEquals(emptySet<String>(), shown.kinds)

			// Escape closes a menu, and does nothing else.
			onNodeWithTag("filters").performClick()
			press(Key.Escape)
			noMenu()
			assertEquals(emptySet<String>(), shown.kinds)
		}

	@Test
	fun aSubmenuIsOpenedAndLeftByTheArrows_AndARingChosenClosesTheMenu() =
		menus { shown ->
			rightClickArea()
			// Down to "Sort by", past what makes a folder; Right opens it, its first entry lit.
			press(Key.DirectionDown)
			press(Key.DirectionDown)
			press(Key.DirectionRight)
			onNodeWithTag("menu:Size").assertExists()
			onNodeWithTag("menu:Name").assertIsSelected()

			// Left closes the submenu alone.
			press(Key.DirectionLeft)
			waitForIdle()
			assertEquals(0, onAllNodes(hasTestTag("menu:Size")).fetchSemanticsNodes().size)
			onNodeWithTag("menu:Sort by").assertExists()

			// Opened again, Down and Enter choose the other of the ring: one of several is what the menu was for.
			press(Key.DirectionRight)
			press(Key.DirectionDown)
			press(Key.Enter)
			noMenu()
			assertEquals("Size", shown.sort)
		}

	@Test
	fun whatIsRarelyWantedIsInAContextMenuOpenedWithShiftHeld() =
		menus {
			rightClickArea()
			onNodeWithTag("menu:New folder").assertExists()
			onNodeWithTag("menu:Refresh").assertDoesNotExist()
			onNodeWithTag("menu:Show hidden files").assertDoesNotExist()
			press(Key.Escape)
			noMenu()

			// Shift held as it opens: refreshing, and showing what is hidden, are there too.
			rightClickArea(shift = true)
			onNodeWithTag("menu:Refresh").assertExists()
			onNodeWithTag("menu:Show hidden files").assertExists()
		}

	@Test
	fun aBoxInAContextMenuLeavesItOpenAndShowsWhatItWasSetTo() =
		menus { shown ->
			// The area's menu, with Shift held, has what is hidden in it: each a box.
			rightClickArea(shift = true)
			onNodeWithTag("menu:Show hidden folders").assertIsNotSelected()
			onNodeWithTag("menu:Show hidden files").assertIsSelected()

			onNodeWithTag("menu:Show hidden folders").performClick()
			onNodeWithTag("menu:Show hidden folders").assertIsSelected()
			assertEquals(true, shown.hiddenFolders)
			onNodeWithTag("menu:Show hidden files").performClick()
			onNodeWithTag("menu:Show hidden files").assertIsNotSelected()
			assertEquals(false, shown.hiddenFiles)
			// And back again, in the same visit.
			onNodeWithTag("menu:Show hidden files").performClick()
			onNodeWithTag("menu:Show hidden files").assertIsSelected()
			assertEquals(true, shown.hiddenFiles)

			// Something done closes it, as it always did.
			onNodeWithTag("menu:Refresh").performClick()
			noMenu()
			assertEquals(listOf("Refresh"), shown.done)
		}

	@Test
	fun aSubmenuClosesWhenThePointerMovesToAnotherEntry() =
		menus {
			rightClickArea()
			onNodeWithTag("menu:Sort by").performMouseInput { moveTo(center) }
			onNodeWithTag("menu:Size").assertExists()

			// Up the menu, off the submenu's entry: its submenu closes, and the entry under the pointer is lit.
			onNodeWithTag("menu:New folder").performMouseInput { moveTo(center) }
			waitForIdle()
			assertEquals(0, onAllNodes(hasTestTag("menu:Size")).fetchSemanticsNodes().size)

			// From one submenu's entry to the next, the first closes and the second opens.
			onNodeWithTag("menu:Sort by").performMouseInput { moveTo(center) }
			onNodeWithTag("menu:View").performMouseInput { moveTo(center) }
			waitForIdle()
			assertEquals(0, onAllNodes(hasTestTag("menu:Size")).fetchSemanticsNodes().size)
			onNodeWithTag("menu:Gallery").assertExists()
		}

	private companion object {
		val KINDS = listOf("Folders", "Images", "Videos")
	}
}
