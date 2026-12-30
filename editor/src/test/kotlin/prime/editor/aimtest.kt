package prime.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the pointer aims at with the primary modifier held, and the stretch a caller says leads somewhere. */
@OptIn(ExperimentalTestApi::class)
class AimTest {
	private fun Staged.editor() = ui.onNodeWithTag(Stage.TAG)

	private fun Staged.aims(): List<Long?> = stage.aims.toList().also { stage.aims.clear() }

	// Rows are 30 tall under 8 of room, and characters 12 wide after 12 of room.
	@Test
	fun thePlaceUnderThePointerIsToldWhileTheModifierIsHeld() =
		staged(Stage("alpha beta gamma\nsecond")) {
			// Nothing is aimed at with no modifier held.
			editor().performMouseInput { moveTo(Offset(40f, 23f)) }
			ui.waitForIdle()
			assertEquals(emptyList(), aims())

			// The modifier pressed with the pointer still: the character it is over.
			editor().performKeyInput { keyDown(Key.CtrlLeft) }
			ui.waitForIdle()
			assertEquals(listOf<Long?>(2L), aims())

			// Told once for each place, and not again for the same.
			editor().performMouseInput { moveTo(Offset(41f, 23f)) }
			editor().performMouseInput { moveTo(Offset(100f, 23f)) }
			ui.waitForIdle()
			assertEquals(listOf<Long?>(7L), aims())

			// Past the end of a row there is no character.
			editor().performMouseInput { moveTo(Offset(300f, 53f)) }
			ui.waitForIdle()
			assertEquals(listOf<Long?>(null), aims())

			editor().performMouseInput { moveTo(Offset(40f, 53f)) }
			ui.waitForIdle()
			assertEquals(listOf<Long?>(19L), aims())

			// The modifier let go: nothing is aimed at.
			editor().performKeyInput { keyUp(Key.CtrlLeft) }
			ui.waitForIdle()
			assertEquals(listOf<Long?>(null), aims())
		}

	@Test
	fun theStretchThatLeadsSomewhereIsWrittenAsALink() =
		staged(Stage("alpha beta gamma")) {
			fun accented() = drawn().count(palette.accentText, 0 until 400, 0 until 40)

			assertEquals(0, accented())
			stage.link = Link(6, 10)
			ui.waitForIdle()
			// Its letters and the line under it.
			assertTrue(accented() > 40, "the link is drawn in the accent")
			stage.link = null
			ui.waitForIdle()
			assertEquals(0, accented())
		}
}
