package prime.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithTag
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The controls as a user meets them, each composed headless by itself, then clicked and typed at through Compose's own
 * test input: a field, a combo box, a drop-down list, a slider, a stepper and a segmented choice; and the values some
 * of them are worked by.
 */
@OptIn(ExperimentalTestApi::class)
class ControlsTest {
	/** A kind of file a save offers: its name, and the extensions it is also known by. */
	private data class Filter(
		val label: String,
		val extensions: List<String> = emptyList(),
	)

	private val photoshop = Filter("Photoshop", listOf("psd", "pdd"))
	private val png = Filter("PNG", listOf("png"))
	private val jpeg = Filter("JPEG", listOf("jpg", "jpeg", "jpe"))
	private val webp = Filter("WebP", listOf("webp"))
	private val tiff = Filter("TIFF", listOf("tif", "tiff"))
	private val sequence = Filter("PNG sequence")

	private fun ComposeUiTest.field(tag: String): SemanticsNodeInteraction =
		onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)))

	@Test
	fun whatIsTypedFindsTheClosestFirst_ByNameOrExtension() {
		val options = listOf(sequence, tiff, png, jpeg, photoshop)

		fun found(query: String) =
			narrowed(options, query) {
				listOf(it.label) + it.extensions
			}.map { it.label }

		// "png" is PNG's name and its extension; the sequence's name begins with it.
		assertEquals(listOf("PNG", "PNG sequence"), found("png"))
		// "jp" begins JPEG's name, and its extensions.
		assertEquals(listOf("JPEG"), found("jp"))
		// "tif" is an extension of TIFF's, and begins its name; "if" is only in it.
		assertEquals(listOf("TIFF"), found("tif"))
		assertEquals(listOf("TIFF"), found("if"))
		// "p": what begins with it before what has it inside, each in the order offered.
		assertEquals(listOf("PNG sequence", "PNG", "Photoshop", "JPEG"), found("p"))
		// Nothing typed, every one, as offered; nothing named, none.
		assertEquals(options.map { it.label }, found(""))
		assertEquals(emptyList<String>(), found("gif"))

		assertEquals(Match.Exact, matchOf("Png", listOf("PNG sequence", "png")))
		assertEquals(Match.Start, matchOf("png", listOf("PNG sequence")))
		assertEquals(Match.Inside, matchOf("seq", listOf("PNG sequence")))
		assertNull(matchOf("gif", listOf("PNG")))
	}

	@Test
	fun aComboBoxsOptionIsFoundByTyping_AndNothingButAnOptionIsEverChosen() =
		runComposeUiTest {
			var chosen by mutableStateOf(photoshop)

			setContent {
				PrimeTheme {
					ComboBox(
						persistentListOf(
							OptionGroup(persistentListOf(photoshop)),
							OptionGroup(persistentListOf(png, jpeg, webp), heading = "Pictures", faint = true),
						),
						chosen,
						{ it.label },
						Modifier.width(240.dp),
						tag = "filter",
						terms = { listOf(it.label) + it.extensions },
					) { chosen = it }
				}
			}

			// The box clicked, every option is listed, each group after the first under its heading.
			field("filter").performClick()
			waitForIdle()
			onNodeWithTag("option:Photoshop").assertIsSelected()
			onNodeWithTag("option:WebP").assertExists()
			onNodeWithText("Pictures").assertExists()

			// What it shows is chosen to be typed over: "jp" finds JPEG, by its name and extension, and Enter
			// chooses it.
			field("filter").performTextReplacement("jp")
			onNodeWithTag("option:JPEG").assertExists()
			onNodeWithTag("option:PNG").assertDoesNotExist()
			field("filter").performKeyInput { pressKey(Key.Enter) }
			waitForIdle()
			assertEquals(jpeg, chosen)
			field("filter").assertTextEquals("JPEG")
			assertEquals(0, onAllNodesWithTag("options").fetchSemanticsNodes().size)

			// What names none is no option: left, the box shows what is chosen, as it was.
			field("filter").performClick()
			field("filter").performTextReplacement("gif")
			onNodeWithText("No matches").assertExists()
			field("filter").performKeyInput { pressKey(Key.Enter) }
			field("filter").performKeyInput { pressKey(Key.Escape) }
			waitForIdle()
			assertEquals(jpeg, chosen)
			field("filter").assertTextEquals("JPEG")

			// Down opens the list where it is closed, and goes through it; an option clicked is chosen.
			field("filter").performKeyInput { pressKey(Key.DirectionDown) }
			waitForIdle()
			onNodeWithTag("option:WebP").performClick()
			waitForIdle()
			assertEquals(webp, chosen)
		}

	@Test
	fun aDropDownListIsChosenFromByTheArrowsAndByAClick_ALongOneNarrowedByTyping() =
		runComposeUiTest {
			val fonts = (1..20).map { "Font %02d".format(it) }.toPersistentList()
			var size by mutableStateOf("Medium")
			var font by mutableStateOf(fonts[4])

			setContent {
				PrimeTheme {
					Column(Modifier.width(240.dp)) {
						Select(
							persistentListOf("Small", "Medium", "Large"),
							size,
							{ it },
							Modifier.testTag("size"),
						) { size = it }
						Select(fonts, font, { it }, Modifier.testTag("font")) { font = it }
					}
				}
			}

			// Up and Down choose without opening the list.
			val control = hasAnyAncestor(hasTestTag("size")) and isFocused()

			onNodeWithText("Medium").performClick()
			waitForIdle()
			onNodeWithTag("option:Medium").assertIsSelected()
			onNodeWithTag("option:Large").performClick()
			waitForIdle()
			assertEquals("Large", size)
			assertEquals(0, onAllNodesWithTag("options").fetchSemanticsNodes().size)
			onNode(control).performKeyInput { pressKey(Key.DirectionUp) }
			waitForIdle()
			assertEquals("Medium", size)

			// A long list has a field that narrows it as it is typed into; Enter chooses the one lit.
			onNodeWithText("Font 05").performClick()
			waitForIdle()
			field("options-filter").performTextReplacement("font 1")
			waitForIdle()
			onNodeWithTag("option:Font 10").assertExists()
			onNodeWithTag("option:Font 05").assertDoesNotExist()
			field("options-filter").performKeyInput {
				pressKey(Key.DirectionDown)
				pressKey(Key.Enter)
			}
			waitForIdle()
			assertEquals("Font 11", font)
		}

	@Test
	fun aSliderIsSlidByThePointerAndTheKeys() =
		runComposeUiTest {
			var speed by mutableStateOf(ScrollSpeed.USUAL)

			setContent {
				PrimeTheme {
					Column {
						Slider(
							ScrollSpeed.ALL.toPersistentList(),
							speed,
							tag = "scroll-speed",
						) { speed = it }
						Text("${(speed.times * 100).toInt()} %", Modifier.testTag("scroll-speed-shown"))
					}
				}
			}

			// As fast as it usually is, until the track is pressed at its far end: as fast as it goes.
			onNodeWithTag("scroll-speed-shown").assertTextEquals("100 %")
			onNodeWithTag("scroll-speed").performMouseInput { click(centerRight) }
			waitForIdle()
			assertEquals(ScrollSpeed.ALL.last(), speed)
			onNodeWithTag("scroll-speed-shown").assertTextEquals("300 %")

			// A step back by the keys, then to the slowest.
			onNodeWithTag("scroll-speed").requestFocus()
			onNodeWithTag("scroll-speed").performKeyInput { pressKey(Key.DirectionLeft) }
			waitForIdle()
			onNodeWithTag("scroll-speed-shown").assertTextEquals("275 %")
			onNodeWithTag("scroll-speed").performKeyInput { pressKey(Key.MoveHome) }
			waitForIdle()
			assertEquals(ScrollSpeed.ALL.first(), speed)
		}

	@Test
	fun anOpenListStaysWhereItIsUnderThePointer_AndIsScrolledByTheArrows() =
		runComposeUiTest {
			val fonts = (1..60).map { "Font %02d".format(it) }.toPersistentList()

			setContent {
				PrimeTheme {
					Column(Modifier.width(240.dp)) {
						Select(fonts, fonts[0], { it }, Modifier.testTag("font")) {}
					}
				}
			}
			onNodeWithText("Font 01").performClick()
			waitForIdle()

			// The pointer on the last option in sight, and then the first: nothing moves under it.
			fun inSight() =
				fonts.filter { onAllNodesWithTag("option:$it").fetchSemanticsNodes().isNotEmpty() }

			val before = inSight()

			for (name in listOf(before.last(), before[before.size - 2], before.first())) {
				onNodeWithTag("option:$name").performMouseInput { moveTo(center) }
				waitForIdle()
				assertEquals(before, inSight(), name)
			}
			// The arrows go on past what is in sight, and bring it into sight.
			repeat(before.size + 3) {
				field("options-filter").performKeyInput { pressKey(Key.DirectionDown) }
			}
			waitForIdle()
			assertTrue(fonts[before.size + 3] in inSight())
			assertTrue(fonts[0] !in inSight())
		}

	@Test
	fun aSteppersButtonsAreTheSameSize_InWhateverFontAndAtWhateverSize() =
		runComposeUiTest {
			var typography by mutableStateOf(Typography())
			var shown by mutableStateOf("12 pt")
			var room by mutableStateOf(700.dp)
			var pixels by mutableStateOf(1f)

			setContent {
				CompositionLocalProvider(
					LocalDensity provides Density(pixels),
				) {
					PrimeTheme(typography = typography) {
						Box(Modifier.width(room)) {
							SettingRow("Content", description = "The main view") {
								Select(
									persistentListOf("Default font"),
									"Default font",
									{ it },
									Modifier.weight(1f, fill = false).widthIn(min = 120.dp, max = 220.dp),
								) {}
								Stepper(shown, smaller = true, larger = true, tag = "size") {}
							}
						}
					}
				}
			}

			fun width(of: String) = onNodeWithTag("size:$of").fetchSemanticsNode().size.width

			fun height(of: String) = onNodeWithTag("size:$of").fetchSemanticsNode().size.height

			for (family in listOf(null, systemFontFamilies().firstOrNull()))
				for (points in listOf(11f, 16f))
					for (density in listOf(1f, 1.5f))
						for (wide in listOf(300, 360, 380, 400, 420, 440, 480, 520, 560, 600, 700)) {
							typography =
								Typography().with(TextPart.General, FontChoice(family, points))
							pixels = density
							room = wide.dp
							waitForIdle()
							assertEquals(
								width("smaller"),
								width("larger"),
								"at $points x$density in $wide",
							)
							// And as tall as a control is: wider than it is tall, by nothing or a pixel.
							assertTrue(
								height("larger") >= width("larger") - 2,
								"at $points x$density in $wide: ${height("larger")} tall",
							)
						}
		}

	@Test
	fun aSteppersValueIsTypedOver_GivenAtEnterOrAsTheKeyboardLeaves_AndLeftAtEscape() =
		runComposeUiTest {
			var points by mutableStateOf(11f)
			val typed = mutableListOf<String>()

			setContent {
				PrimeTheme {
					Column {
						Stepper(
							"$points pt",
							smaller = true,
							larger = true,
							tag = "size",
							onType = { text ->
								typed += text
								text.removeSuffix(" pt").toFloatOrNull()?.let { points = it }
							},
						) { points += it }
						Stepper("still", smaller = true, larger = true, tag = "other") {}
					}
				}
			}

			// Typed over what is shown, and given at Enter; the buttons step from what was typed.
			onNodeWithTag("size:typed").performTextReplacement("30")
			onNodeWithTag("size:typed").performKeyInput { pressKey(Key.Enter) }
			waitForIdle()
			assertEquals(30f, points)
			onNodeWithTag("size:typed").assertTextEquals("30.0 pt")
			onNodeWithTag("size:larger").performClick()
			waitForIdle()
			assertEquals(31f, points)

			// What is typed and left at Escape is not given; nor is what was not changed.
			onNodeWithTag("size:typed").performTextReplacement("99")
			onNodeWithTag("size:typed").performKeyInput { pressKey(Key.Escape) }
			waitForIdle()
			assertEquals(31f, points)
			onNodeWithTag("size:typed").assertTextEquals("31.0 pt")
			assertEquals(listOf("30"), typed)

			// What cannot be made anything of leaves the value as it was.
			onNodeWithTag("size:typed").performTextReplacement("large")
			onNodeWithTag("size:typed").performKeyInput { pressKey(Key.Enter) }
			waitForIdle()
			assertEquals(31f, points)
			onNodeWithTag("size:typed").assertTextEquals("31.0 pt")
			// A value that is not typed has no field.
			onNodeWithTag("other:typed").assertDoesNotExist()
		}

	@Test
	fun aStepperStepsAsFarAsItMay_AndASegmentedChoiceIsChosenByAClickOrTheArrows() =
		runComposeUiTest {
			var typography by mutableStateOf(Typography())
			var view by mutableStateOf("List")

			setContent {
				PrimeTheme {
					val points = typography.pointsOf(TextPart.Content)

					Column {
						Stepper(
							"$points pt",
							smaller = points > Typography.SMALLEST,
							larger = points < Typography.LARGEST,
							tag = "content-size",
						) { typography = typography.stepped(TextPart.Content, it) }
						Segmented(
							persistentListOf("List", "Tree", "Graph"),
							view,
							{ it },
							Modifier.testTag("view"),
							tag = "view",
						) { view = it }
					}
				}
			}

			onNodeWithText("11.0 pt").assertExists()
			onNodeWithTag("content-size:larger").performClick()
			onNodeWithTag("content-size:larger").performClick()
			onNodeWithTag("content-size:smaller").performClick()
			waitForIdle()
			onNodeWithText("11.5 pt").assertExists()
			assertEquals(11.5f, typography.pointsOf(TextPart.Content))

			onNodeWithTag("view:List").assertIsSelected()
			onNodeWithTag("view:Graph").performClick()
			waitForIdle()
			assertEquals("Graph", view)
			onNodeWithTag("view").requestFocus()
			onNodeWithTag("view").performKeyInput { pressKey(Key.DirectionLeft) }
			waitForIdle()
			assertEquals("Tree", view)
			onNodeWithTag("view:Tree").assertIsSelected()
		}

	private val inputs = listOf("field", "between", "after")

	/** Which of [inputs] has the keyboard: the one the focused node is, or is inside. */
	private fun ComposeUiTest.focused(): String? =
		onAllNodes(isFocused()).fetchSemanticsNodes().firstNotNullOfOrNull { focused ->
			inputs.firstOrNull { tag ->
				onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().any { tagged ->
					generateSequence(focused) { it.parent }.any { it.id == tagged.id }
				}
			}
		}

	private fun ComposeUiTest.tab(back: Boolean = false) {
		onAllNodes(isFocused())[0].performKeyInput {
			if (back)
				withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) }
			else
				pressKey(Key.Tab)
		}
		waitForIdle()
	}

	@Test
	fun tabMovesTheKeyboardOnFromEveryTextInput_AndShiftTabBack_TypingNothing() =
		runComposeUiTest {
			val texts: List<MutableState<String>> = inputs.map { mutableStateOf("") }

			setContent {
				PrimeTheme {
					Column {
						Field(texts[0].value, { texts[0].value = it }, Modifier.testTag("field"))
						Field(texts[1].value, { texts[1].value = it }, Modifier.testTag("between"))
						Field(texts[2].value, { texts[2].value = it }, Modifier.testTag("after"))
					}
				}
			}

			onNodeWithTag("field").performClick()
			waitForIdle()

			val forward = listOf(focused()) + (1..2).map { tab().let { focused() } }
			val backward = (1..2).map { tab(back = true).let { focused() } }

			assertEquals(listOf("field", "between", "after"), forward)
			assertEquals(listOf("between", "field"), backward)
			assertEquals(listOf("", "", ""), texts.map { it.value })
		}

	@Test
	fun aFieldSaysWhatIsTyped_AndItsCrossEmptiesIt() =
		runComposeUiTest {
			var text by mutableStateOf("")

			setContent {
				PrimeTheme {
					Field(text, { text = it }, Modifier.testTag("name"), hint = "Name", onClear = {
						text =
							""
					})
				}
			}

			onNodeWithText("Name").assertExists()
			onNodeWithTag("field-clear").assertDoesNotExist()
			field("name").performTextReplacement("draft")
			waitForIdle()
			assertEquals("draft", text)
			onNodeWithTag("field-clear").performClick()
			waitForIdle()
			assertEquals("", text)
			field("name").assertTextEquals("")
		}

	@Test
	fun aProgressBarSaysHowFarAlongItIs_AndIsFilledThatFar() =
		runComposeUiTest {
			var done by mutableStateOf(0.25f)

			setContent {
				PrimeTheme {
					Box(Modifier.width(200.dp)) { ProgressBar(done, Modifier.testTag("progress")) }
				}
			}

			fun said() =
				onNodeWithTag(
					"progress",
				).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]

			assertEquals(ProgressBarRangeInfo(0.25f, 0f..1f), said())
			done = 1f
			waitForIdle()
			assertEquals(ProgressBarRangeInfo(1f, 0f..1f), said())
		}

	@Test
	fun editsAreStepsToUndoAndToDoAgain_AndAnEditAfterAnUndoForgetsWhatWasUndone() {
		val edits = Edits<String>().edited("a").edited("ab")
		val undone = edits.undo("abc")

		assertEquals("ab", undone?.to)
		assertEquals("a", undone?.edits?.undo("ab")?.to)
		assertEquals("abc", undone?.edits?.redo("ab")?.to)
		assertEquals(edits, undone?.edits?.redo("ab")?.edits)
		assertEquals(null, undone?.edits?.edited("ab")?.redo("abd"))
		assertEquals(null, Edits<String>().undo("a"))
		assertEquals(null, Edits<String>().redo("a"))
	}
}
