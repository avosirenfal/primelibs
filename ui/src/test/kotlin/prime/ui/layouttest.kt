package prime.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The layouts, laid out headless: a row that sets something, whose title a wide control must leave its room. */
@OptIn(ExperimentalTestApi::class)
class LayoutTest {
	private val title = "Context window"

	/** A row [row] wide whose control is [control] wide, or as wide as it is let be where that is null. */
	private fun ComposeUiTest.setting(row: Dp, control: Dp?) {
		setContent {
			PrimeTheme {
				SettingRow(title, Modifier.width(row).testTag("row"), description = "In tokens") {
					Box(
						(control?.let { Modifier.width(it) } ?: Modifier.weight(1f))
							.height(30.dp)
							.testTag("control"),
					)
				}
			}
		}
	}

	private fun ComposeUiTest.bounds(tag: String) =
		onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

	private fun ComposeUiTest.titleBounds() =
		onNodeWithText(title).fetchSemanticsNode().boundsInRoot

	/** How many lines the title is laid out on. */
	private fun ComposeUiTest.titleLines(): Int {
		val laid = mutableListOf<TextLayoutResult>()

		onNodeWithText(title)
			.fetchSemanticsNode()
			.config[SemanticsActions.GetTextLayoutResult]
			.action
			?.invoke(laid)

		return laid.single().lineCount
	}

	@Test
	fun aControlTooWideToSitBesideTheTitle_GoesUnderIt_AndTheTitleStaysOnOneLine() =
		runComposeUiTest {
			// Beside it, the title would be left a few pixels, and wrap a letter a line.
			setting(row = 360.dp, control = 300.dp)

			assertEquals(1, titleLines())
			assertEquals(300f, bounds("control").width)
			assertTrue(
				bounds("control").top >=
					onNodeWithText("In tokens").fetchSemanticsNode().boundsInRoot.bottom,
			)
			// At the row's end still, inside its room.
			assertEquals(bounds("row").right - 16f, bounds("control").right)
		}

	@Test
	fun aControlThatFitsSitsBesideTheTitle_AtTheRowsEnd_BothInTheMiddleOfTheRow() =
		runComposeUiTest {
			setting(row = 500.dp, control = 200.dp)

			assertEquals(1, titleLines())
			assertEquals(bounds("row").right - 16f, bounds("control").right)
			assertTrue(titleBounds().right <= bounds("control").left)
			assertTrue(bounds("control").top < titleBounds().bottom)
			assertEquals(bounds("row").center.y, bounds("control").center.y, 1f)
		}

	@Test
	fun aControlAsWideAsItIsLetBe_LeavesTheTitleItsRoom() =
		runComposeUiTest {
			setting(row = 500.dp, control = null)

			// 180 of the row's 468 inside its room are the title's, and its gap after them.
			assertEquals(1, titleLines())
			assertEquals(468f - 180f - 16f, bounds("control").width)
			assertEquals(bounds("row").left + 16f, titleBounds().left)

			// In a narrow row, the title is left its share of it, and no more.
			setting(row = 300.dp, control = null)
			waitForIdle()
			assertEquals(268f - (268 * 0.4f).toInt() - 16f, bounds("control").width)
		}
}
