package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import prime.colour.Rgb

/** The chooser of a colour, worked as a person works it, and drawn to be looked at. */
@OptIn(ExperimentalTestApi::class)
class ColourChooserTest {
	/** What the chooser was opened on and has said since. */
	private class Held(
		val before: Rgb,
		val opacityBefore: Float?,
	) {
		var colour by mutableStateOf(before)
		var opacity by mutableStateOf(opacityBefore)

		/** The run each colour and each opacity chosen was said to be one of, in the order they were chosen. */
		val runs = mutableListOf<Any?>()

		/** How many times a drag was let go or a field left, and Enter pressed where the colour is written. */
		var settled = 0
		var entered = 0
	}

	private fun chooser(
		start: String = "#ff0000",
		opacity: Float? = null,
		work: ComposeUiTest.(Held) -> Unit,
	) = runComposeUiTest {
		val held = Held(Rgb.of(start), opacity)

		setContent {
			PrimeTheme(Palette.Dark) {
				ColourChooser(
					held.colour,
					held.before,
					onColour = { colour, run ->
						held.colour = colour
						held.runs += run
					},
					onSettle = { held.settled++ },
					onEnter = { held.entered++ },
					onKey = { false },
					opacity = held.opacity,
					opacityBefore = held.opacityBefore,
					onOpacity = { to, run ->
						held.opacity = to
						held.runs += run
					},
				)
			}
		}
		waitForIdle()
		// Each starts from the same way of choosing, whatever the one before it left.
		click("model:HSV")
		click("strip-0")
		work(held)
	}

	private fun ComposeUiTest.click(tag: String) {
		onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { click() }
		waitForIdle()
	}

	private fun ComposeUiTest.field(tag: String) =
		onNode(
			hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))),
			useUnmergedTree = true,
		)

	private fun ComposeUiTest.typed(tag: String, text: String) {
		field(tag).performTextReplacement(text)
		waitForIdle()
	}

	/** A press at the share ([x], [y]) of the way across and down what is tagged [tag]. */
	private fun ComposeUiTest.pressAt(tag: String, x: Float, y: Float) {
		onNodeWithTag(tag, useUnmergedTree = true).performMouseInput {
			click(Offset(width * x, height * y))
		}
		waitForIdle()
	}

	/** A drag in what is tagged [tag] from its middle to the share ([x], [y]) of it, which may be past its edge. */
	private fun ComposeUiTest.dragTo(tag: String, x: Float, y: Float) {
		onNodeWithTag(tag, useUnmergedTree = true).performMouseInput {
			moveTo(center)
			press()
			moveTo(Offset(width * x, height * y))
			release()
		}
		waitForIdle()
	}

	@Test
	fun `a press in the square sets the two numbers it is of and the strip the third`() =
		chooser { held ->
			// Red: the middle of the square is half the saturation and half the value.
			pressAt("colour-field", 0.5f, 0.5f)
			assertEquals("#804040", held.colour.hex)
			field("channel-1").assertTextEquals("50")
			// A third of the way up the strip of hues, from red at the bottom, is green.
			pressAt("colour-strip", 0.5f, 2f / 3f)
			assertEquals("#408040", held.colour.hex)
			field("channel-0").assertTextEquals("120")
			// Dragged past the bottom of the square it is black, and the hue is still the one chosen.
			dragTo("colour-field", 0.5f, 1.2f)
			assertEquals("#000000", held.colour.hex)
			field("channel-0").assertTextEquals("120")
			dragTo("colour-field", 1.3f, -0.2f)
			assertEquals("#00ff00", held.colour.hex)
			// Every place of a drag is of the one run, and each drag let go is said once.
			assertEquals(listOf<Any?>("square", "strip", "square"), held.runs.distinctRuns())
			assertEquals(4, held.settled)
		}

	@Test
	fun `a number typed or stepped and the colour as it is written set the colour`() =
		chooser { held ->
			typed("channel-0", "240")
			assertEquals("#0000ff", held.colour.hex)
			field("hex").assertTextEquals("0000ff")
			typed("hex", "#3A6EA5")
			assertEquals("#3a6ea5", held.colour.hex)
			field("channel-0").assertTextEquals("211")
			// What is not a colour yet changes nothing.
			typed("hex", "3a6e")
			assertEquals("#3a6ea5", held.colour.hex)
			field("hex").performKeyInput { pressKey(Key.Enter) }
			waitForIdle()
			assertEquals(1, held.entered)
			// Up moves a number a step; past its most, an angle turns round and the others stop.
			typed("channel-0", "359")
			field("channel-0").performKeyInput { pressKey(Key.DirectionUp) }
			waitForIdle()
			field("channel-0").assertTextEquals("0")
			typed("channel-1", "400")
			field("channel-1").performKeyInput { pressKey(Key.DirectionDown) }
			waitForIdle()
			field("channel-1").assertTextEquals("99")
			assertEquals(
				listOf("channel" to 0, "hex", "channel" to 0, "channel" to 1),
				held.runs.distinctRuns(),
			)
		}

	@Test
	fun `another model says the same colour and chooses it in its own numbers`() =
		chooser { held ->
			click("model:OKLCH")
			assertEquals("#ff0000", held.colour.hex)
			field("channel-0").assertTextEquals("62.8")
			field("channel-1").assertTextEquals("0.258")
			field("channel-2").assertTextEquals("29.2")
			// More than sRGB shows of this hue: the strongest it does is chosen, and the number says so.
			typed("channel-1", "0.4")
			assertEquals("#ff0000", held.colour.hex)
			click("model:RGB")
			field("channel-0").assertTextEquals("255")
			typed("channel-2", "128")
			assertEquals("#ff0080", held.colour.hex)
			// Another channel on the strip: its top is the channel's most.
			click("strip-1")
			dragTo("colour-strip", 0.5f, -0.1f)
			assertEquals("#ffff80", held.colour.hex)
			click("model:OKLab")
			assertEquals("#ffff80", held.colour.hex)
			dragTo("colour-strip", 0.5f, 1.1f)
			assertEquals("#000000", held.colour.hex)
		}

	@Test
	fun `a number is dragged along its track`() =
		chooser { held ->
			// Red, its hue dragged a third of the way along: green.
			dragTo("slider-0", 1f / 3f, 0.3f)
			assertEquals("#00ff00", held.colour.hex)
			field("channel-0").assertTextEquals("120")
			dragTo("slider-2", 0f, 0.3f)
			assertEquals("#000000", held.colour.hex)
			// In another model the tracks are that model's: its own numbers, over their own ranges.
			typed("hex", "808080")
			click("model:RGB")
			dragTo("slider-0", 1f, 0.3f)
			assertEquals("#ff8080", held.colour.hex)
			dragTo("slider-2", 0f, 0.3f)
			assertEquals("#ff8000", held.colour.hex)
			click("model:OKLCH")
			dragTo("slider-0", 1f, 0.3f)
			assertEquals("#ffffff", held.colour.hex)
			dragTo("slider-0", 0f, 0.3f)
			assertEquals("#000000", held.colour.hex)
		}

	@Test
	fun `a colour with no opacity shows nothing of one`() =
		chooser { held ->
			for (tag in listOf("opacity", "opacity-slider"))
				assertEquals(
					0,
					onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size,
					tag,
				)
			typed("hex", "112233")
			click("colour-current")
			assertEquals("#ff0000", held.colour.hex)
			assertEquals(null, held.opacity)
			assertEquals(listOf("hex", null), held.runs.distinctRuns())
		}

	@Test
	fun `how much of a colour there is is typed, dragged and gone back to`() =
		chooser("#3a6ea5", opacity = 0.5f) { held ->
			field("opacity").assertTextEquals("50")
			typed("opacity", "25")
			assertEquals(0.25f, held.opacity)
			// Past all of it is all of it; a step is a hundredth.
			typed("opacity", "140")
			assertEquals(1f, held.opacity)
			field("opacity").performKeyInput { pressKey(Key.DirectionDown) }
			waitForIdle()
			field("opacity").assertTextEquals("99")
			dragTo("opacity-slider", 0f, 0.3f)
			assertEquals(0f, held.opacity)
			field("opacity").assertTextEquals("0")
			dragTo("opacity-slider", 1.2f, 0.3f)
			assertEquals(1f, held.opacity)
			// The colour is its own: none of that changed it.
			assertEquals("#3a6ea5", held.colour.hex)
			assertEquals(listOf<Any?>("opacity"), held.runs.distinctRuns())
			typed("hex", "112233")
			click("colour-current")
			assertEquals("#3a6ea5", held.colour.hex)
			assertEquals(0.5f, held.opacity)
			assertEquals(listOf<Any?>(null, null), held.runs.takeLast(2))
		}

	@Test
	fun `a colour is as Compose draws it and back`() {
		val colour = Rgb.of("#3a6ea5")

		assertEquals(Color(0xff3a6ea5), colour.color())
		assertEquals(Color(0x803a6ea5), colour.color(128 / 255f))
		assertEquals(colour, colour.color(0.25f).rgb())
		assertEquals(Rgb.of("#ffffff"), Color.White.rgb())
		assertEquals(Rgb.of("#000000"), Color.Transparent.rgb())
		// Pixels are the colours they were given as, with as much seen through them as was said.
		assertEquals(
			listOf(0xffff0000.toInt(), 0x8000ff00.toInt(), 0x00000000, 0xffffffff.toInt()),
			IntArray(4)
				.also {
					bitmapOf(
						2,
						2,
						intArrayOf(0xffff0000.toInt(), 0x8000ff00.toInt(), 0x00000000, 0xffffffff.toInt()),
					).readPixels(it)
				}.toList(),
		)
	}

	@Test
	fun `the chooser is drawn with everything in it`() {
		for ((name, palette, opacity) in listOf(
			Triple("colour-chooser-light", Palette.Light, null),
			Triple("colour-chooser-dark", Palette.Dark, 0.6f),
		)) {
			val png =
				renderedPng(680, 400, palette, scale = 2f) {
					Box(
						Modifier.fillMaxSize().background(LocalPalette.current.canvas).padding(Space.l),
					) {
						ColourChooser(
							Rgb.of("#3a6ea5"),
							Rgb.of("#c8a04b"),
							{ _, _ -> },
							{},
							{},
							{ false },
							opacity = opacity,
							opacityBefore = opacity?.let { 1f },
						)
					}
				}

			assertTrue(png.size > 10_000, "$name drew next to nothing: ${png.size} bytes")
			System.getProperty("ui.screenshots")?.takeIf { it.isNotBlank() }?.let { dir ->
				Path
					.of(dir)
					.createDirectories()
					.resolve("$name.png")
					.writeBytes(png)
			}
		}
	}

	/** These with each run of the same one said once. */
	private fun List<Any?>.distinctRuns(): List<Any?> =
		fold(emptyList()) { runs, run ->
			if (runs.lastOrNull() == run && runs.isNotEmpty())
				runs
			else
				runs + run
		}
}
