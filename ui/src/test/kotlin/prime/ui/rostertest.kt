package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * A roster: which of its rows are chosen, as a value; the groups it shows them in; and the roster itself, composed
 * headless over a list of models and worked as a user works one, by the pointer and the keys.
 */
@OptIn(ExperimentalTestApi::class)
class RosterTest {
	private val shown = listOf("a", "b", "c", "d", "e")

	private fun chosen(vararg keys: String) = persistentSetOf(*keys)

	@Test
	fun aClickChoosesOne_CtrlOneMoreOrFewer_ShiftARangeFromWhereTheLastClickWas() {
		val one = Chosen<String>().clicked("b", shown)

		assertEquals(Chosen(chosen("b"), "b", "b"), one)
		// A click with nothing held chooses that row and no other, whatever was chosen.
		assertEquals(chosen("d"), one.clicked("c", shown, ctrl = true).clicked("d", shown).keys)

		// Ctrl adds a row, or takes it away again, and the next range is reckoned from it.
		val two = one.clicked("d", shown, ctrl = true)

		assertEquals(chosen("b", "d"), two.keys)
		assertEquals(chosen("b"), two.clicked("d", shown, ctrl = true).keys)
		assertEquals(chosen("d", "e"), two.clicked("e", shown, shift = true).keys)

		// Shift chooses from the anchor to the row clicked, either way, in place of what was chosen; the anchor
		// stays, so the next such click makes the range longer or shorter.
		val range = one.clicked("d", shown, shift = true)

		assertEquals(chosen("b", "c", "d"), range.keys)
		assertEquals("b", range.anchor)
		assertEquals(chosen("a", "b"), range.clicked("a", shown, shift = true).keys)
		assertEquals(chosen("b", "c"), range.clicked("c", shown, shift = true).keys)
		// With Ctrl too, the range is added to what was chosen.
		assertEquals(
			chosen("a", "c", "d", "e"),
			Chosen<String>()
				.clicked("a", shown)
				.clicked("c", shown, ctrl = true)
				.clicked("e", shown, ctrl = true, shift = true)
				.keys,
		)
		// With no anchor among the rows shown, Shift and a click choose the row alone.
		assertEquals(
			Chosen(chosen("c"), "c", "c"),
			Chosen<String>().clicked("c", shown, shift = true),
		)
		assertEquals(chosen("c"), one.clicked("c", listOf("c", "d"), shift = true).keys)
	}

	@Test
	fun everyRowIsChosenAtOnce_TheArrowsStepAndExtend_AndWhatIsDeletedIsNoLongerChosen() {
		val all = Chosen<String>().all(shown)

		assertEquals(shown.toSet(), all.keys)
		assertEquals(5, all.size)
		assertEquals(Chosen<String>(), Chosen<String>().all(emptyList()))

		// With nothing to go on from, Down goes to the first row and Up to the last; then each a row on, to the end.
		val first = Chosen<String>().stepped(1, shown)

		assertEquals(Chosen(chosen("a"), "a", "a"), first)
		assertEquals(chosen("e"), Chosen<String>().stepped(-1, shown).keys)
		assertEquals(chosen("b"), first.stepped(1, shown).keys)
		assertEquals(chosen("a"), first.stepped(-1, shown).keys)
		assertEquals(Chosen<String>(), Chosen<String>().stepped(1, emptyList()))

		// With Shift the range grows from where it began, and shrinks again going back.
		val grown = first.stepped(1, shown, shift = true).stepped(1, shown, shift = true)

		assertEquals(chosen("a", "b", "c"), grown.keys)
		assertEquals(chosen("a", "b"), grown.stepped(-1, shown, shift = true).keys)

		// What is deleted, or hidden, is no longer chosen, nor gone on from.
		assertEquals(Chosen(chosen("a", "c"), "a", "c"), grown.among(setOf("a", "c", "d")))
		assertEquals(Chosen(chosen("b", "c"), null, "c"), grown.among(setOf("b", "c")))
		assertEquals(Chosen<String>(), grown.among(setOf("d", "e")))
		assertTrue(grown.among(emptySet()).isEmpty())
		assertEquals(listOf("a", "c"), Chosen(chosen("c", "a")).ordered(shown))
		assertTrue("c" in grown && "d" !in grown)
	}

	private data class Model(
		val id: Int,
		val name: String,
		val maker: String,
		val note: String? = null,
	)

	private val models =
		persistentListOf(
			Model(1, "Opal", "Northwind", "200k context"),
			Model(2, "Basalt", "Tailspin", "32k context"),
			Model(3, "Quartz", "Northwind", "1M context"),
			Model(4, "Local", "", "On this computer"),
			Model(5, "Flint", "Tailspin"),
		)

	@Test
	fun groupsAreWhereTheirFirstRowIs_ThoseUnderNoHeadingFirst_AndNarrowedInOrder() {
		fun bands(query: String, grouped: Boolean = true) =
			bandsOf(
				models,
				query,
				{ listOfNotNull(it.name, it.note) },
				if (grouped)
					{ it -> it.maker }
				else
					null,
			).map { band -> band.title to band.rows.map { it.name } }

		assertEquals(
			listOf(
				"" to listOf("Local"),
				"Northwind" to listOf("Opal", "Quartz"),
				"Tailspin" to listOf("Basalt", "Flint"),
			),
			bands(""),
		)
		// What is typed is looked for in every name of a row; a group nothing is found in is left out.
		assertEquals(
			listOf(
				"" to listOf("Local"),
				"Northwind" to listOf("Opal", "Quartz"),
				"Tailspin" to listOf("Basalt"),
			),
			bands("a"),
		)
		assertEquals(
			listOf("Northwind" to listOf("Opal"), "Tailspin" to listOf("Basalt")),
			bands("k context"),
		)
		assertEquals(emptyList<Pair<String, List<String>>>(), bands("granite"))
		// Ungrouped, they are one group, in their order.
		assertEquals(
			listOf("" to listOf("Opal", "Basalt", "Quartz", "Local")),
			bands("a", grouped = false),
		)
	}

	@Test
	fun aMoveAmongTheRowsOfAGroup_LeavesTheRowsOfOtherGroupsWhereTheyAre() {
		val tailspin = models.filter { it.maker == "Tailspin" }
		val northwind = models.filter { it.maker == "Northwind" }

		// Flint dragged over Basalt: it goes just before it, and the rest keep their places.
		assertEquals(
			listOf("Opal", "Flint", "Basalt", "Quartz", "Local"),
			models.movedAmong(tailspin, { it.id }, Moved.of(1, 0)).map { it.name },
		)
		// Opal dragged under Quartz: it goes just after it.
		assertEquals(
			listOf("Basalt", "Quartz", "Opal", "Local", "Flint"),
			models.movedAmong(northwind, { it.id }, Moved.of(0, 1)).map { it.name },
		)
		// Several, chosen among those a filter shows, go together, in their order.
		assertEquals(
			listOf("Opal", "Basalt", "Flint", "Quartz", "Local"),
			models
				.movedAmong(
					models.filter { it.name != "Basalt" },
					{ it.id },
					Moved(persistentListOf(1, 2), 2),
				).map { it.name },
		)
	}

	/** The models kept, as the roster changes them, and those it was asked to open. */
	private class Kept(
		models: PersistentList<Model>,
	) {
		var models by mutableStateOf(models)
		var edited = emptyList<String>()
		val names get() = models.map { it.name }
	}

	private fun ComposeUiTest.roster(
		grouped: Boolean = false,
		models: PersistentList<Model> = this@RosterTest.models,
		palette: Palette = Palette.Light,
	): Kept {
		val kept = Kept(models)

		setContent {
			PrimeTheme(palette) {
				Column(
					Modifier
						.size(
							520.dp,
							440.dp,
						).background(LocalPalette.current.canvas)
						.padding(Space.l),
				) {
					Roster(
						kept.models,
						{ it.id },
						{ it.name },
						onEdit = { kept.edited += it.name },
						onChange = { kept.models = it },
						Modifier.weight(1f),
						one = "model",
						many = "models",
						detail = { it.note },
						pill = { "local".takeIf { _ -> it.maker.isEmpty() } },
						group =
							if (grouped)
								{ it -> it.maker }
							else
								null,
						glyph = Glyph.Bolt,
					) {
						PushButton("Add model", Emphasis.Primary, enabled = true, glyph = Glyph.Plus) {}
					}
				}
			}
		}

		return kept
	}

	private fun ComposeUiTest.row(name: String): SemanticsNodeInteraction =
		onNodeWithTag("roster:$name")

	/** Where a row is nothing of its own to press: its name. */
	private val room = Offset(120f, 20f)

	private fun ComposeUiTest.click(name: String, held: Key? = null) {
		onNodeWithTag("roster-list").requestFocus()
		onNodeWithTag("roster-list").performKeyInput { held?.let { keyDown(it) } }
		row(name).performMouseInput { click(room) }
		onNodeWithTag("roster-list").performKeyInput { held?.let { keyUp(it) } }
		waitForIdle()
	}

	private fun ComposeUiTest.keys(
		press: androidx.compose.ui.test.KeyInjectionScope.() -> Unit,
	) {
		onNodeWithTag("roster-list").performKeyInput(press)
		waitForIdle()
	}

	private fun ComposeUiTest.count(): SemanticsNodeInteraction =
		onNodeWithTag("roster-count")

	@Test
	fun whatIsTypedNarrowsTheRows_ByNameOrByWhatIsSaidOfThem() =
		runComposeUiTest {
			roster()

			count().assertTextEquals("5 models")
			onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("roster-filter")))
				.performTextReplacement("1m")
			waitForIdle()
			row("Quartz").assertExists()
			row("Opal").assertDoesNotExist()
			count().assertTextEquals("1 of 5 models shown")

			onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("roster-filter")))
				.performTextReplacement("granite")
			waitForIdle()
			onNodeWithText("No matching models").assertExists()
			onNodeWithTag("field-clear").performClick()
			waitForIdle()
			row("Opal").assertExists()
			count().assertTextEquals("5 models")
		}

	@Test
	fun aListOfNoneSaysSo_AndOfOneCountsOne() =
		runComposeUiTest {
			val kept = roster(models = persistentListOf(models[0]))

			count().assertTextEquals("1 model")
			kept.models = persistentListOf()
			waitForIdle()
			onNodeWithText("No models").assertExists()
			count().assertTextEquals("0 models")
		}

	@Test
	fun thePencilAndADoubleClickOpenARow_AndAClickOnlyChoosesIt() =
		runComposeUiTest {
			val kept = roster()

			onNodeWithTag("roster-edit:Basalt").performClick()
			waitForIdle()
			assertEquals(listOf("Basalt"), kept.edited)
			// The pencil is the row's own to press: the row is not chosen by it.
			row("Basalt").assertIsNotSelected()

			click("Quartz")
			row("Quartz").assertIsSelected()
			assertEquals(listOf("Basalt"), kept.edited)
			mainClock.advanceTimeBy(1_000)
			row("Opal").performMouseInput { doubleClick(room) }
			waitForIdle()
			assertEquals(listOf("Basalt", "Opal"), kept.edited)
			assertEquals(models, kept.models)
		}

	@Test
	fun theCrossAsksBeforeItDeletes_AndWithShiftHeldDeletesAtOnce() =
		runComposeUiTest {
			val kept = roster()

			onNodeWithTag("roster-delete:Basalt").performClick()
			waitForIdle()
			onNodeWithTag("roster-confirm").assertExists()
			onNodeWithText("Delete Basalt?").assertExists()
			assertEquals(5, kept.models.size)
			onNodeWithTag("roster-confirm-no").performClick()
			waitForIdle()
			onNodeWithTag("roster-confirm").assertDoesNotExist()
			assertEquals(5, kept.models.size)

			onNodeWithTag("roster-delete:Basalt").performClick()
			waitForIdle()
			onNodeWithTag("roster-confirm-yes").performClick()
			waitForIdle()
			onNodeWithTag("roster-confirm").assertDoesNotExist()
			assertEquals(listOf("Opal", "Quartz", "Local", "Flint"), kept.names)
			count().assertTextEquals("4 models")

			onNodeWithTag("roster-list").requestFocus()
			onNodeWithTag("roster-list").performKeyInput { keyDown(Key.ShiftLeft) }
			onNodeWithTag("roster-delete:Quartz").performMouseInput { click() }
			onNodeWithTag("roster-list").performKeyInput { keyUp(Key.ShiftLeft) }
			waitForIdle()
			onNodeWithTag("roster-confirm").assertDoesNotExist()
			assertEquals(listOf("Opal", "Local", "Flint"), kept.names)
		}

	@Test
	fun severalAreChosenByCtrlAndByShift_AndDeletedTogetherByTheCrossOfOneOfThem() =
		runComposeUiTest {
			val kept = roster()

			click("Opal")
			click("Quartz", Key.CtrlLeft)
			row("Opal").assertIsSelected()
			row("Basalt").assertIsNotSelected()
			row("Quartz").assertIsSelected()
			onNodeWithTag("roster-selected").assertTextEquals("2 selected")

			// The cross of a row that is not one of them deletes that row alone.
			onNodeWithTag("roster-delete:Flint").performClick()
			waitForIdle()
			onNodeWithText("Delete Flint?").assertExists()
			onNodeWithTag("roster-confirm-no").performClick()
			waitForIdle()

			// The cross of one of them deletes them all, and says so.
			onNodeWithTag("roster-delete:Quartz").performClick()
			waitForIdle()
			onNodeWithText("Delete 2 models?").assertExists()
			onNodeWithText("Opal, Quartz").assertExists()
			onNodeWithTag("roster-confirm-yes").performClick()
			waitForIdle()
			assertEquals(listOf("Basalt", "Local", "Flint"), kept.names)
			onNodeWithTag("roster-selected").assertDoesNotExist()

			// Shift and a click choose a range, which "Delete selected" deletes; "Clear selection" chooses none.
			click("Basalt")
			click("Flint", Key.ShiftLeft)
			onNodeWithTag("roster-selected").assertTextEquals("3 selected")
			onNodeWithTag("roster-clear-selection").performClick()
			waitForIdle()
			row("Basalt").assertIsNotSelected()
			click("Local")
			click("Flint", Key.ShiftLeft)
			onNodeWithTag("roster-delete-selected").performClick()
			waitForIdle()
			onNodeWithText("Delete 2 models?").assertExists()
			onNodeWithTag("roster-confirm-yes").performClick()
			waitForIdle()
			assertEquals(listOf("Basalt"), kept.names)
		}

	@Test
	fun theKeysChooseOpenAndDeleteRows() =
		runComposeUiTest {
			val kept = roster()

			onNodeWithTag("roster-list").requestFocus()
			keys { pressKey(Key.DirectionDown) }
			row("Opal").assertIsSelected()
			keys { pressKey(Key.DirectionDown) }
			row("Opal").assertIsNotSelected()
			row("Basalt").assertIsSelected()
			keys { pressKey(Key.Enter) }
			assertEquals(listOf("Basalt"), kept.edited)

			keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionDown) } }
			row("Basalt").assertIsSelected()
			row("Quartz").assertIsSelected()
			// Enter opens one row, and not several.
			keys { pressKey(Key.Enter) }
			assertEquals(listOf("Basalt"), kept.edited)

			// Delete asks, and the modal's Delete has the keyboard; Shift+Delete does not ask.
			keys { pressKey(Key.Delete) }
			onNodeWithText("Delete 2 models?").assertExists()
			onNodeWithTag("roster-confirm-yes").performClick()
			waitForIdle()
			assertEquals(listOf("Opal", "Local", "Flint"), kept.names)

			keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) } }
			onNodeWithTag("roster-selected").assertTextEquals("3 selected")
			keys { pressKey(Key.Escape) }
			onNodeWithTag("roster-selected").assertDoesNotExist()
			keys { pressKey(Key.DirectionUp) }
			row("Flint").assertIsSelected()
			keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.Delete) } }
			onNodeWithTag("roster-confirm").assertDoesNotExist()
			assertEquals(listOf("Opal", "Local"), kept.names)
		}

	@Test
	fun theRightButtonsMenuOpensARowOrDeletesWhatIsChosen() =
		runComposeUiTest {
			val kept = roster()

			// Over a row that is not chosen, it is chosen alone first.
			click("Opal")
			row("Basalt").performMouseInput { rightClick(room) }
			waitForIdle()
			row("Basalt").assertIsSelected()
			row("Opal").assertIsNotSelected()
			onNodeWithTag("menu:Edit").performClick()
			waitForIdle()
			assertEquals(listOf("Basalt"), kept.edited)

			// Over one of several chosen, it deletes them all, and opens the one it is over.
			click("Quartz", Key.CtrlLeft)
			row("Quartz").performMouseInput { rightClick(room) }
			waitForIdle()
			onNodeWithTag("menu:Edit").performClick()
			waitForIdle()
			assertEquals(listOf("Basalt", "Quartz"), kept.edited)
			row("Basalt").performMouseInput { rightClick(room) }
			waitForIdle()
			onNodeWithTag("menu:Delete 2 models").performClick()
			waitForIdle()
			onNodeWithText("Delete 2 models?").assertExists()
			onNodeWithTag("roster-confirm-yes").performClick()
			waitForIdle()
			assertEquals(listOf("Opal", "Local", "Flint"), kept.names)
		}

	/** [name]'s row taken by its name and dragged [rows] rows down (up, where negative), a quarter of a row at a time. */
	private fun ComposeUiTest.drag(name: String, rows: Int) {
		val height =
			row(name)
				.fetchSemanticsNode()
				.size.height
				.toFloat()
		val step = Offset(0f, height * 0.25f * sign(rows.toFloat()))

		row(name).performTouchInput {
			down(room)
			repeat(abs(rows) * 4) { moveBy(step) }
			up()
		}
		waitForIdle()
	}

	@Test
	fun aRowDraggedIsMoved_WithTheOthersChosen_AndAmongThoseAFilterShows() =
		runComposeUiTest {
			val kept = roster()

			drag("Opal", 2)
			assertEquals(listOf("Basalt", "Quartz", "Opal", "Local", "Flint"), kept.names)
			// Dragged, it is the one chosen.
			row("Opal").assertIsSelected()

			// Two chosen go together, gathered in their order, where the one held is dragged to.
			click("Basalt")
			click("Local", Key.CtrlLeft)
			drag("Local", 1)
			assertEquals(listOf("Quartz", "Opal", "Flint", "Basalt", "Local"), kept.names)
			row("Basalt").assertIsSelected()
			row("Local").assertIsSelected()

			// Among the rows a filter shows, a row goes next to the one it is dropped by; the hidden keep their places.
			onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("roster-filter")))
				.performTextReplacement("context")
			waitForIdle()
			drag("Basalt", -2)
			assertEquals(listOf("Basalt", "Quartz", "Opal", "Flint", "Local"), kept.names)
		}

	@Test
	fun groupsAreUnderHeadingsThatFoldThemAway_AndARowIsDraggedWithinItsGroupOnly() =
		runComposeUiTest {
			val kept = roster(grouped = true)

			fun top(tag: String) =
				onNodeWithTag(tag)
					.fetchSemanticsNode()
					.boundsInRoot.top

			// Those under no heading first, then each group where its first row is in the list.
			onNodeWithTag("roster-group:").assertDoesNotExist()
			assertEquals(
				listOf(
					"roster:Local",
					"roster-group:Northwind",
					"roster:Opal",
					"roster:Quartz",
					"roster-group:Tailspin",
					"roster:Basalt",
					"roster:Flint",
				),
				listOf(
					"roster:Flint",
					"roster-group:Tailspin",
					"roster:Quartz",
					"roster-group:Northwind",
					"roster:Basalt",
					"roster:Opal",
					"roster:Local",
				).sortedBy(::top),
			)

			// A range by Shift is of the rows as they are shown.
			click("Quartz")
			click("Basalt", Key.ShiftLeft)
			onNodeWithTag("roster-selected").assertTextEquals("2 selected")

			// Folded away, a group's rows are neither shown nor chosen, and come back as they were.
			onNodeWithTag("roster-group:Tailspin").performClick()
			waitForIdle()
			row("Basalt").assertDoesNotExist()
			row("Flint").assertDoesNotExist()
			row("Quartz").assertIsSelected()
			onNodeWithTag("roster-selected").assertTextEquals("1 selected")
			count().assertTextEquals("5 models")
			onNodeWithTag("roster-group:Tailspin").performClick()
			waitForIdle()
			row("Basalt").assertExists()

			// Dragged far past its group's end, a row goes to the end of its group, and no further.
			drag("Opal", 4)
			assertEquals(listOf("Basalt", "Quartz", "Opal", "Local", "Flint"), kept.names)
			drag("Flint", -1)
			assertEquals(listOf("Flint", "Basalt", "Quartz", "Opal", "Local"), kept.names)
		}

	@Test
	fun theArrowsScrollTheRowTheyGoToIntoSight() =
		runComposeUiTest {
			roster(models = (1..40).map { Model(it, "Model $it", "") }.toPersistentList())

			onNodeWithTag("roster-list").requestFocus()
			repeat(30) { keys { pressKey(Key.DirectionDown) } }
			row("Model 30").assertIsSelected()
			row("Model 30").assertIsDisplayed()
		}

	@Test
	fun aGroupedRosterWithRowsChosenDraws() {
		for ((tone, palette) in listOf("light" to Palette.Light, "dark" to Palette.Dark))
			runComposeUiTest {
				roster(grouped = true, palette = palette)
				click("Opal")
				click("Basalt", Key.CtrlLeft)
				onNodeWithTag("roster-group:Tailspin").assertExists()

				val png =
					requireNotNull(
						Image
							.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap())
							.encodeToData(EncodedImageFormat.PNG),
					).bytes

				assertTrue(png.size > 5_000, "roster-$tone: ${png.size} bytes")
				System.getProperty("ui.screenshots")?.takeIf { it.isNotBlank() }?.let { dir ->
					Path
						.of(dir)
						.createDirectories()
						.resolve("roster-$tone.png")
						.writeBytes(png)
				}
			}
	}
}
