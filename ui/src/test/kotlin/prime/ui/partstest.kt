package prime.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.assertNotEquals
import kotlinx.collections.immutable.persistentListOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The parts a window is put together from, composed headless and used as a user would: a window of pages, a split
 * pane, a list chosen from, the page shown for a window that failed, a result's menu of actions, a list of results,
 * and a terminal's colours read out of its text.
 */
@OptIn(ExperimentalTestApi::class)
class PartsTest {
	/** [content] in the theme, in a window's room, drawn still. */
	private fun ComposeUiTest.shown(content: @Composable () -> Unit) =
		setContent {
			PrimeTheme {
				CompositionLocalProvider(LocalMotion provides false) {
					Box(Modifier.size(900.dp, 600.dp)) { content() }
				}
			}
		}

	@Test
	fun aWindowOfPagesShowsThePageChosen_AndItsFootAppliesWhatIsChanged() =
		runComposeUiTest {
			val pages = persistentListOf("Rules", "Lexicon", "Output")
			var page by mutableStateOf("Rules")
			var changed by mutableStateOf(true)
			var blocked by mutableStateOf<String?>("A rule is written wrong")
			var closed = 0

			shown {
				NavigationFrame(
					pages,
					page,
					{ it },
					{ page = it },
					footer = { ApplyFoot(changed, { changed = false }, { closed++ }, blocked) },
				) { shown ->
					Page("The $shown page", "What is on it.") {
						Section("A section") {
							Card { SettingRow("A setting") { Switch(true) {} } }
						}
					}
				}
			}

			onNodeWithTag("page:Rules").assertIsSelected()
			onNodeWithText("The Rules page").assertExists()
			onNodeWithTag("page:Output").assertIsNotSelected().performClick()
			onNodeWithTag("page:Output").assertIsSelected()
			onNodeWithText("The Output page").assertExists()
			onNodeWithText("The Rules page").assertDoesNotExist()
			assertEquals("Output", page)

			// While something stops it, it says what, and nothing is applied.
			onNodeWithText("A rule is written wrong").assertExists()
			onNodeWithTag("apply").assertIsNotEnabled()
			blocked = null
			waitForIdle()
			onNodeWithText("Unsaved changes").assertExists()
			onNodeWithTag("apply").performClick()
			onNodeWithTag("apply").assertIsNotEnabled()
			onNodeWithText("Unsaved changes").assertDoesNotExist()
			onNodeWithTag("close").performClick()
			waitForIdle()
			assertEquals(1, closed)
		}

	@Test
	fun aWindowOfPagesWithNoFootHasNone() =
		runComposeUiTest {
			shown {
				NavigationFrame(persistentListOf("One"), "One", { it }, {}) { Text(it) }
			}

			onNodeWithTag("page:One").assertExists()
			onNodeWithTag("apply").assertDoesNotExist()
			onNodeWithTag("settings-state").assertDoesNotExist()
		}

	@Test
	fun theLineBetweenTwoPanesIsDraggedToShareTheRoom_NeitherLeftWithLessThanItsLeast() =
		runComposeUiTest {
			var share by mutableFloatStateOf(0.5f)

			shown {
				SplitPane(
					share,
					{ share = it },
					Modifier.fillMaxSize(),
					least = 180.dp,
					first = { Box(Modifier.fillMaxSize().testTag("first")) },
					second = { Box(Modifier.fillMaxSize().testTag("second")) },
				)
			}

			fun width(tag: String) =
				onNodeWithTag(tag)
					.fetchSemanticsNode()
					.size.width
					.toFloat()

			val room = width("first") + width("second")

			assertEquals(width("first"), width("second"), 2f)

			// Dragged a quarter of the room to the left, the first has a quarter of it.
			onNodeWithTag("splitter").performTouchInput {
				down(center)
				repeat(10) { moveBy(Offset(-room / 40f, 0f)) }
				up()
			}
			waitForIdle()
			assertEquals(0.25f, share, 0.02f)
			assertEquals(room / 4f, width("first"), 4f)

			// Asked for less than its least, a pane keeps its least.
			share = 0.01f
			waitForIdle()
			assertEquals(with(density) { 180.dp.toPx() }, width("first"), 2f)
		}

	@Test
	fun aListIsNarrowedByWhatIsTyped_AndARowOfItIsChosenByAClick() =
		runComposeUiTest {
			var chosen by mutableStateOf("a-stems")
			var opened = 0

			shown {
				SplitPane(
					0.5f,
					{},
					first = {
						ChoiceList(
							persistentListOf(
								"Nouns" to persistentListOf("a-stems", "i-stems"),
								"Verbs" to persistentListOf("Strong", "Weak"),
							),
							chosen,
							{ it },
							tag = "classes",
							modifier = Modifier.fillMaxSize(),
						) { chosen = it }
					},
					second = {
						ListRow(
							"A row",
							Modifier.testTag("row"),
							subtitle = "Under it",
							onDoubleClick = { opened++ },
						) {}
					},
				)
			}

			onNodeWithText("Nouns").assertExists()
			onNodeWithTag("classes:a-stems").assertIsSelected()
			onNodeWithTag("classes:Weak").performClick()
			onNodeWithTag("classes:Weak").assertIsSelected()
			assertEquals("Weak", chosen)

			val filter = hasSetTextAction() and hasAnyAncestor(hasTestTag("classes-filter"))

			onNode(filter).performTextInput("stem")
			waitForIdle()
			onNodeWithTag("classes:i-stems").assertExists()
			onNodeWithTag("classes:Weak").assertDoesNotExist()
			// A group with nothing left in it has no heading.
			onNodeWithText("Verbs").assertDoesNotExist()
			onNode(filter).performTextInput("xyz")
			waitForIdle()
			onNodeWithText("No matches").assertExists()

			onNodeWithText("Under it").assertExists()
			onNodeWithTag("row").performMouseInput { doubleClick() }
			waitForIdle()
			assertEquals(1, opened)
		}

	@Test
	fun whatFailedIsSaid_AndItsButtonsCopyOpenAgainAndClose() =
		runComposeUiTest {
			val failure =
				Failure.of(
					IllegalStateException(
						"Vertically scrollable component was measured with an infinity maximum height constraints",
					),
				)

			var copied: String? = null
			var again = 0
			var closed = 0

			shown {
				FailedView(
					"Lexicon",
					failure,
					{ again++ },
					{ copied = it },
					{ closed++ },
					detail = "Also in the log.",
				)
			}

			onNodeWithText("Lexicon ran into a problem").assertExists()
			onNodeWithText(FAILED_DESCRIPTION).assertExists()
			onNodeWithText(failure.summary).assertExists()
			onNodeWithText("Also in the log.").assertExists()
			onNodeWithTag("failed-copy").performClick()
			onNodeWithTag("failed-again").performClick()
			onNodeWithTag("failed-close").performClick()
			waitForIdle()

			// What is copied is what a report of it wants: what failed, in a line, and where, in full.
			assertTrue(
				copied.orEmpty().startsWith("Lexicon: IllegalStateException: Vertically"),
				copied,
			)
			assertTrue("at prime.ui.PartsTest" in copied.orEmpty(), copied)
			assertEquals(1 to 1, again to closed)
		}

	@Test
	fun whatCannotBeOpenedAgainHasNothingToOpenAgain_AndItIsDrawn() =
		runComposeUiTest {
			val failure = Failure.of(IllegalStateException("no room"))

			shown { FailedView("Preferences", failure, null, {}, {}) }

			onNodeWithText("Preferences ran into a problem").assertExists()
			onNodeWithTag("failed-again").assertDoesNotExist()
			onNodeWithTag("failed-close").assertExists()

			for (palette in listOf(Palette.Light, Palette.Dark)) {
				val png =
					renderedPng(760, 560, palette, scale = 2f) {
						FailedView("Preferences", failure, {}, {}, {})
					}

				assertTrue(png.size > 20_000, "${png.size} bytes")
			}
		}

	@Test
	fun theMenuOfAResultsActionsHasTheArrowsOnOne_NeverPastEitherEnd() {
		val menu = ActionMenu.of(listOf("open", "derive", "copy"))

		assertNull(ActionMenu.of(emptyList<String>()))
		assertNotNull(menu)
		assertEquals("open", menu!!.current)
		assertEquals("derive", menu.moved(1).current)
		assertEquals("copy", menu.moved(5).current)
		assertEquals("open", menu.moved(-5).current)
		assertEquals("copy", menu.movedTo(last = true).current)
		assertEquals(menu, menu.moved(1).movedTo(last = false))
	}

	@Test
	fun aResultsActionsAreDrawnByItsRow_AndOneIsDoneByAClick() =
		runComposeUiTest {
			var chose: Int? = null
			var dismissed = 0

			shown {
				ActionMenuLayer(Rect(100f, 100f, 400f, 130f), onDismiss = { dismissed++ }) {
					ActionMenuPanel(
						persistentListOf(
							MenuLine("Open", persistentListOf("↵")),
							MenuLine("Derive", persistentListOf("Ctrl", "D")),
						),
						highlighted = 0,
						onChoose = { chose = it },
					)
				}
			}

			onNodeWithTag("actions-layer").assertExists()
			onNodeWithTag("actions:Open").assertIsSelected()
			onNodeWithTag("actions:Derive").assertIsNotSelected().performClick()
			waitForIdle()
			assertEquals(1, chose)
			assertEquals(0, dismissed)
		}

	@Test
	fun aListOfResultsKeepsTheOneTheArrowsAreOnInSight_AndARowIsChosenByAClick() =
		runComposeUiTest {
			var highlighted by mutableStateOf<Int?>(0)
			var chose: Int? = null

			shown {
				ResultList(
					count = 200,
					itemAt = { it },
					highlighted = highlighted,
					rowHeight = 30.dp,
					height = 150.dp,
					heading = { if (it == 0) "Words" else null },
					rowTag = { "result:$it" },
					onChoose = { chose = it },
				) { at -> ResultText("word $at", "what is said of it", "noun") }
			}

			onNodeWithTag("results-heading:Words").assertExists()
			onNodeWithTag("result:0").assertIsSelected()
			onNodeWithTag("result:150").assertDoesNotExist()
			onNodeWithTag("result:1").performClick()
			waitForIdle()
			assertEquals(1, chose)

			// The arrows moved far down the list, it scrolls to where they are.
			highlighted = 150
			waitForIdle()
			onNodeWithTag("result:150").assertIsSelected()
			onNodeWithTag("result:0").assertDoesNotExist()
		}

	@Test
	fun aTerminalsColoursAreReadOutOfTheText() {
		val esc = "\u001B"
		val (line, left) = inked("$esc[1;34mfun$esc[0m main() $esc[38;5;208m{$esc[38;2;1;2;3m}")

		assertEquals("fun main() {}", line.text)
		assertEquals(
			listOf(
				Inked(0..2, Ink(AnsiColor.Indexed(4), bold = true)),
				Inked(11..11, Ink(AnsiColor.Indexed(208))),
				Inked(12..12, Ink(AnsiColor.Rgb(1, 2, 3))),
			),
			line.runs,
		)
		// A colour not put back is the next line's too.
		assertEquals(Ink(AnsiColor.Rgb(1, 2, 3)), left)
		assertEquals(
			listOf(
				InkedLine("a", persistentListOf(Inked(0..0, Ink(AnsiColor.Indexed(2))))),
				InkedLine("b", persistentListOf(Inked(0..0, Ink(AnsiColor.Indexed(2))))),
				InkedLine("c"),
			),
			inkedLines(sequenceOf("$esc[32ma", "b$esc[m", "c")).toList(),
		)
		// What moves the cursor or sets the title says nothing, and is not text.
		assertEquals(InkedLine("ab"), inked("a$esc[K$esc]0;title\u0007b").first)
	}

	@Test
	fun aTerminalsColourIsThePalettesOwnForItsSixteen_AndXtermsForTheRest() {
		// Its own sixteen differ by the surface they are read on, and every one of them is some colour.
		for (index in 0..15)
			assertNotEquals(
				Palette.Light.ansi(AnsiColor.Indexed(index)),
				Palette.Dark.ansi(AnsiColor.Indexed(index)),
			)
		// The cube's corners, and a step within it; the greys after it; and a colour said outright.
		for (palette in listOf(Palette.Light, Palette.Dark)) {
			assertEquals(Color(0, 0, 0), palette.ansi(AnsiColor.Indexed(16)))
			assertEquals(Color(255, 255, 255), palette.ansi(AnsiColor.Indexed(231)))
			assertEquals(Color(255, 135, 0), palette.ansi(AnsiColor.Indexed(208)))
			assertEquals(Color(8, 8, 8), palette.ansi(AnsiColor.Indexed(232)))
			assertEquals(Color(238, 238, 238), palette.ansi(AnsiColor.Indexed(255)))
			assertEquals(Color(1, 2, 3), palette.ansi(AnsiColor.Rgb(1, 2, 3)))
		}
	}
}
