package prime.treeview

import androidx.compose.foundation.layout.size
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import prime.ui.PrimeTheme
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import prime.viewport.Viewport

/** A node of the tree opened: clicked twice, or Enter with the keyboard on it. Once clicked, it is only picked. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class OpeningTest {
	@Test
	fun aNodeClickedOnceIsPicked_AndClickedTwiceOrEnteredIsOpened() =
		runComposeUiTest {
			val layout = TreeLayout.of(STORY)
			val view = Size(960f, 540f)
			val viewport = Viewport.fitting(layout.bounds, view, margin = 24f)
			val picked = mutableListOf<String>()
			val opened = mutableListOf<String>()

			setContent {
				androidx.compose.runtime.CompositionLocalProvider(
					androidx.compose.ui.platform.LocalDensity provides Density(1f),
				) {
					PrimeTheme {
						TreeView(
							layout,
							"a",
							viewport,
							{},
							{ picked += it },
							Modifier.size(960.dp, 540.dp).testTag("tree"),
							onOpen = { opened += it },
						)
					}
				}
			}

			val at = viewport.viewAt(layout.rectOf("f")!!.center, view)

			onNodeWithTag("tree").performMouseInput { click(Offset(at.x, at.y)) }
			assertEquals(listOf("f"), picked)
			assertEquals(emptyList<String>(), opened)
			onNodeWithTag("tree").performMouseInput { click(Offset(at.x, at.y)) }
			assertEquals(listOf("f"), opened)
			assertEquals(listOf("f"), picked)
			onNodeWithTag("tree").performKeyInput { pressKey(Key.Enter) }
			assertEquals(listOf("f", "a"), opened)
		}
}
