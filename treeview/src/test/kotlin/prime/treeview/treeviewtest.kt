package prime.treeview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.MouseInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import prime.keys.Chord
import prime.keys.Trigger
import prime.ui.PrimeTheme
import prime.ui.Palette
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.viewport.Viewport
import kotlinx.collections.immutable.persistentSetOf

/**
 * The tree as a user meets it: composed headless, then clicked, dragged, scrolled and typed at through Compose's own
 * test input, and what it says of that checked. What it is given is kept as a window that owned it would keep it.
 */
@OptIn(ExperimentalTestApi::class)
class TreeViewTest {
	/** What the tree is given, and what it has said. */
	private class Shown(
		val pixels: Float,
		orientation: Orientation,
	) {
		val layout = TreeLayout.of(STORY, orientation = orientation)
		var current by mutableStateOf<String?>("e")
		var viewport by mutableStateOf(Viewport().centredOn(layout.rectOf("e")!!))
		var width by mutableStateOf(800.dp / pixels)
		var size = Size.Zero
		var selected by mutableStateOf(persistentSetOf<String>())
		var drags by mutableStateOf(TreeDrags.DEFAULT)

		/** The nodes picked, the viewports asked for, the menus asked for, and the keys the tree left for others. */
		val picked = ArrayList<String>()
		val asked = ArrayList<Viewport>()
		val menus = ArrayList<Pair<String?, IntOffset>>()
		val left = ArrayList<Key>()

		fun box(key: String) = layout.rectOf(key)!!

		fun inSight(key: String): Boolean =
			viewport.shown(size).let {
				it.contains(box(key).topLeft) &&
					it.contains(box(key).bottomRight)
			}
	}

	/**
	 * The tree in a room of its own, on a display of [pixels] to the dp and growing the way [orientation] says, and
	 * [test] done to it.
	 */
	private fun tree(
		pixels: Float = 1f,
		orientation: Orientation = Orientation.Across,
		test: ComposeUiTest.(Shown) -> Unit,
	) = runComposeUiTest {
		val shown = Shown(pixels, orientation)

		setContent {
			CompositionLocalProvider(LocalDensity provides Density(pixels)) {
				PrimeTheme {
					Box(
						Modifier.size(shown.width, HEIGHT / shown.pixels).onKeyEvent {
							if (it.type == KeyEventType.KeyDown)
								shown.left += it.key

							false
						},
					) {
						TreeView(
							shown.layout,
							shown.current,
							shown.viewport,
							onViewport = {
								shown.asked += it
								shown.viewport = it
							},
							onPick = {
								shown.picked += it
								shown.current = it
							},
							Modifier.fillMaxSize().testTag("tree"),
							onMenu = { key, at -> shown.menus += key to at },
							onSize = { shown.size = it },
							selected = shown.selected,
							onSelect = { shown.selected = it },
							drags = shown.drags,
						)
					}
				}
			}
		}
		waitForIdle()
		test(shown)
	}

	/** Where in the tree's pixels [world] is. */
	private fun ComposeUiTest.pixelOf(shown: Shown, world: Offset): Offset =
		shown.viewport.viewAt(world, shown.size) * shown.pixels

	private fun ComposeUiTest.middleOf(shown: Shown, key: String): Offset =
		pixelOf(shown, shown.box(key).center)

	/** [keys] pressed one after another with the keyboard in the tree. */
	private fun ComposeUiTest.typed(keys: List<Key>) {
		onNodeWithTag("tree").requestFocus()
		for (key in keys)
			onNodeWithTag("tree").performKeyInput { pressKey(key) }
		waitForIdle()
	}

	/** The wheel turned [notches] toward the user at [at], with [held] down. */
	private fun ComposeUiTest.wheel(notches: Float, at: Offset, held: Key? = null) {
		onNodeWithTag("tree").requestFocus()
		held?.let { onNodeWithTag("tree").performKeyInput { keyDown(it) } }
		onNodeWithTag("tree").performMouseInput {
			moveTo(at)
			scroll(notches)
		}
		held?.let { onNodeWithTag("tree").performKeyInput { keyUp(it) } }
		waitForIdle()
	}

	@Test
	fun itIsToldItsSize_InViewUnits() =
		tree { shown ->
			assertEquals(Size(800f, 600f), shown.size)
		}

	@Test
	fun onADisplayOfTwoPixelsToTheDp_ThePointerIsStillOnWhatItLooksToBeOn() =
		tree(pixels = 2f) { shown ->
			assertEquals(Size(400f, 300f), shown.size)

			val corner = pixelOf(shown, shown.box("e").bottomRight - Offset(2f, 2f))

			onNodeWithTag("tree").performMouseInput { click(corner) }
			waitForIdle()
			assertEquals(listOf("e"), shown.picked)

			val at = middleOf(shown, "e") + Offset(80f, 10f)
			val under = shown.viewport.worldAt(at / shown.pixels, shown.size)

			wheel(-1f, at, held = Key.CtrlLeft)
			assertEquals(1.2f, shown.viewport.zoom, 0.001f)
			assertEquals(under.x, shown.viewport.worldAt(at / shown.pixels, shown.size).x, 0.01f)
			assertEquals(under.y, shown.viewport.worldAt(at / shown.pixels, shown.size).y, 0.01f)

			// A drag of so many pixels moves the tree half as many dp.
			val began = shown.viewport.centre

			onNodeWithTag("tree").performMouseInput {
				moveTo(at)
				press(MouseButton.Tertiary)
				moveBy(Offset(-60f, -24f))
				release(MouseButton.Tertiary)
			}
			waitForIdle()
			assertEquals(30f / 1.2f, shown.viewport.centre.x - began.x, 0.01f)
			assertEquals(12f / 1.2f, shown.viewport.centre.y - began.y, 0.01f)
			assertEquals(listOf("e"), shown.picked)
		}

	@Test
	fun clickingANodePicksIt_AndLeavesTheTreeWhereItIs() =
		tree { shown ->
			onNodeWithTag("tree").performMouseInput { click(middleOf(shown, "f")) }
			waitForIdle()
			assertEquals(listOf("f"), shown.picked)

			// Anywhere in its box, to its corner; and between boxes is no node.
			onNodeWithTag("tree").performMouseInput {
				click(
					pixelOf(
						shown,
						shown.box("b").topLeft + Offset(1f, 1f),
					),
				)
			}
			onNodeWithTag("tree").performMouseInput {
				click(
					pixelOf(
						shown,
						shown.box("b").topLeft - Offset(3f, 3f),
					),
				)
			}
			waitForIdle()
			assertEquals(listOf("f", "b"), shown.picked)
			assertEquals(emptyList<Viewport>(), shown.asked)
		}

	/** [input] done with the mouse while [held] is down. */
	private fun ComposeUiTest.holding(held: Key, input: MouseInjectionScope.() -> Unit) {
		onNodeWithTag("tree").requestFocus()
		onNodeWithTag("tree").performKeyInput { keyDown(held) }
		onNodeWithTag("tree").performMouseInput(input)
		onNodeWithTag("tree").performKeyInput { keyUp(held) }
		waitForIdle()
	}

	@Test
	fun aClickWithCtrlChoosesANodeBesidesTheRest_AndAgainNoLonger() =
		tree { shown ->
			// With nothing chosen, the current node is what it is added to; and none of it picks a node.
			holding(Key.CtrlLeft) { click(middleOf(shown, "g")) }
			assertEquals(setOf("e", "g"), shown.selected)
			holding(Key.CtrlLeft) { click(middleOf(shown, "b")) }
			assertEquals(setOf("e", "g", "b"), shown.selected)
			holding(Key.CtrlLeft) { click(middleOf(shown, "g")) }
			assertEquals(setOf("e", "b"), shown.selected)
			assertEquals(emptyList<String>(), shown.picked)

			// A click with nothing held picks the node, and chooses nothing more.
			onNodeWithTag("tree").performMouseInput { click(middleOf(shown, "f")) }
			waitForIdle()
			assertEquals(emptySet<String>(), shown.selected)
			assertEquals(listOf("f"), shown.picked)
		}

	@Test
	fun aClickWithShiftChoosesTheWayThroughTheTreeToTheNode() =
		tree { shown ->
			shown.viewport = Viewport.fitting(shown.layout.bounds, shown.size, margin = 24f)
			waitForIdle()
			// On from the current node to one made from it, through everything between.
			holding(Key.ShiftLeft) { click(middleOf(shown, "i")) }
			assertEquals(setOf("e", "f", "i"), shown.selected)

			// And back from each of those to one they were made from.
			holding(Key.ShiftLeft) { click(middleOf(shown, "a")) }
			assertEquals(setOf("e", "f", "i", "b", "a"), shown.selected)
			assertEquals(emptyList<String>(), shown.picked)

			// Escape chooses nothing again, and an arrow does as it moves.
			typed(listOf(Key.Escape))
			assertEquals(emptySet<String>(), shown.selected)
			holding(Key.CtrlLeft) { click(middleOf(shown, "g")) }
			typed(listOf(Key.DirectionLeft))
			assertEquals(emptySet<String>(), shown.selected)
			assertEquals(listOf("b"), shown.picked)
		}

	@Test
	fun theWayBetweenTwoNodesTurnsAtTheNearestNodeBothWereMadeFrom() {
		val layout = TreeLayout.of(STORY)

		assertEquals(listOf("j", "h", "f", "e", "g"), layout.between("j", "g"))
		assertEquals(listOf("e", "f", "h"), layout.between("e", "h"))
		assertEquals(listOf("h", "f", "e"), layout.between("h", "e"))
		assertEquals(listOf("e"), layout.between("e", "e"))
		// In different trees there is no way between them: the two alone.
		assertEquals(listOf("m", "n"), layout.between("m", "n"))
		assertEquals(emptyList<String>(), layout.between("m", "nowhere"))
	}

	@Test
	fun aDragWithShiftDrawsABoxThatChoosesWhatItTouches_AndMovesNothing() =
		tree { shown ->
			val from = pixelOf(shown, shown.box("f").topLeft - Offset(6f, 6f))
			val to = pixelOf(shown, shown.box("g").bottomRight - Offset(6f, 6f))

			holding(Key.ShiftLeft) {
				moveTo(from)
				press()
				moveTo((from + to) / 2f)
				moveTo(to)
				release()
			}
			// From the room beside one box to inside another: both, and not the current node, which it did not touch.
			assertEquals(setOf("f", "g"), shown.selected)
			assertEquals(emptyList<Viewport>(), shown.asked)
			assertEquals(emptyList<String>(), shown.picked)
		}

	@Test
	fun aDragDrawsABoxThatChoosesWhatItTouchesAndNothingElse() =
		tree { shown ->
			val from = pixelOf(shown, shown.box("f").topLeft - Offset(6f, 6f))
			val to = pixelOf(shown, shown.box("g").bottomRight - Offset(6f, 6f))

			shown.selected = persistentSetOf("a")
			waitForIdle()
			onNodeWithTag("tree").performMouseInput {
				moveTo(from)
				press()
				moveTo((from + to) / 2f)
				moveTo(to)
				release()
			}
			waitForIdle()
			// With nothing held, what was chosen before is chosen no longer; and nothing moved or was picked.
			assertEquals(setOf("f", "g"), shown.selected)
			assertEquals(emptyList<Viewport>(), shown.asked)
			assertEquals(emptyList<String>(), shown.picked)
		}

	@Test
	fun whatAButtonOrAKeyHeldDoesIsWhatItIsBoundTo_AndAKeyDragsFromWhereThePointerIs() =
		tree { shown ->
			val space = Chord(Trigger.Key(java.awt.event.KeyEvent.VK_SPACE))

			// The primary button pans, the secondary one draws the box, and Space held pans too.
			shown.drags =
				TreeDrags { chord ->
					when (chord) {
						Chord(Trigger.Mouse(prime.keys.MouseButton.Left)), space -> TreeDrag.Pan
						Chord(Trigger.Mouse(prime.keys.MouseButton.Right)) -> TreeDrag.Box
						else -> null
					}
				}
			waitForIdle()

			val began = shown.viewport.centre

			onNodeWithTag("tree").performMouseInput {
				moveTo(Offset(300f, 300f))
				press()
				moveBy(Offset(-40f, -30f))
				release()
			}
			waitForIdle()
			// Both ways at once: nothing keeps it to one of them.
			assertEquals(Offset(40f, 30f), shown.viewport.centre - began)
			assertEquals(emptySet<String>(), shown.selected)

			val from = pixelOf(shown, shown.box("f").topLeft - Offset(6f, 6f))
			val to = pixelOf(shown, shown.box("g").bottomRight - Offset(6f, 6f))

			onNodeWithTag("tree").performMouseInput {
				moveTo(from)
				press(MouseButton.Secondary)
				moveTo(to)
				release(MouseButton.Secondary)
			}
			waitForIdle()
			assertEquals(setOf("f", "g"), shown.selected)
			// A drag asked for no menu; the button let go where it was pressed still does.
			assertEquals(0, shown.menus.size)
			onNodeWithTag("tree").performMouseInput { rightClick(middleOf(shown, "f")) }
			waitForIdle()
			assertEquals(listOf<String?>("f"), shown.menus.map { it.first })

			val before = shown.viewport.centre

			onNodeWithTag("tree").requestFocus()
			onNodeWithTag("tree").performMouseInput { moveTo(Offset(300f, 300f)) }
			onNodeWithTag("tree").performKeyInput { keyDown(Key.Spacebar) }
			onNodeWithTag("tree").performMouseInput { moveBy(Offset(-20f, -15f)) }
			onNodeWithTag("tree").performKeyInput { keyUp(Key.Spacebar) }
			onNodeWithTag("tree").performMouseInput { moveBy(Offset(-200f, 200f)) }
			waitForIdle()
			assertEquals(Offset(20f, 15f), shown.viewport.centre - before)
		}

	@Test
	fun draggingPansTheTree_AndPicksNothing() =
		tree { shown ->
			val from = middleOf(shown, "e")
			val by = Offset(-180f, -70f)
			val under = shown.viewport.worldAt(from / shown.pixels, shown.size)

			onNodeWithTag("tree").performMouseInput {
				moveTo(from)
				press(MouseButton.Tertiary)
				moveBy(by / 2f)
				moveBy(by / 2f)
				release(MouseButton.Tertiary)
			}
			waitForIdle()

			// What was under the pointer went with it; and a drag that began on a node did not pick it.
			assertEquals(emptyList<String>(), shown.picked)
			assertEquals(
				under.x,
				shown.viewport.worldAt((from + by) / shown.pixels, shown.size).x,
				0.01f,
			)
			assertEquals(
				under.y,
				shown.viewport.worldAt((from + by) / shown.pixels, shown.size).y,
				0.01f,
			)
			assertEquals(1f, shown.viewport.zoom)
		}

	@Test
	fun aPressThatBarelyMovesIsStillAClick() =
		tree { shown ->
			onNodeWithTag("tree").performMouseInput {
				moveTo(middleOf(shown, "g"))
				press()
				moveBy(Offset(2f, 1f))
				release()
			}
			waitForIdle()
			assertEquals(listOf("g"), shown.picked)
			assertEquals(emptyList<Viewport>(), shown.asked)
		}

	@Test
	fun theTreeCanNotBeDraggedOutOfSight() =
		tree { shown ->
			repeat(6) {
				onNodeWithTag("tree").performMouseInput {
					moveTo(Offset(700f, 500f))
					press(MouseButton.Tertiary)
					moveBy(Offset(-650f, -450f))
					release(MouseButton.Tertiary)
				}
			}
			waitForIdle()
			// Some of the tree is still in the view: its far corner, in the view's near one.
			assertTrue(shown.viewport.shown(shown.size).overlaps(shown.layout.bounds))
			assertTrue(shown.viewport.centre.x > shown.layout.bounds.right)
			assertTrue(shown.viewport.centre.y > shown.layout.bounds.bottom)
		}

	@Test
	fun theWheelPansDown_AndAcrossWithShift() =
		tree { shown ->
			val began = shown.viewport

			wheel(1f, Offset(400f, 300f))

			val once = shown.viewport.centre - began.centre

			assertTrue(once.y > 0f, "down the tree")
			assertEquals(0f, once.x)

			// Each notch as far as the one before, and back again by as much.
			wheel(2f, Offset(400f, 300f))
			assertEquals(3 * once.y, (shown.viewport.centre - began.centre).y, 0.01f)
			wheel(-1f, Offset(400f, 300f))
			assertEquals(2 * once.y, (shown.viewport.centre - began.centre).y, 0.01f)

			wheel(1f, Offset(400f, 300f), held = Key.ShiftLeft)
			assertEquals(once.y, (shown.viewport.centre - began.centre).x, 0.01f)
			assertEquals(2 * once.y, (shown.viewport.centre - began.centre).y, 0.01f)
			assertEquals(1f, shown.viewport.zoom)
			assertEquals(emptyList<String>(), shown.picked)
		}

	@Test
	fun ctrlAndTheWheelZoomAboutThePointer() =
		tree { shown ->
			val at = middleOf(shown, "g") + Offset(20f, 5f)
			val under = shown.viewport.worldAt(at / shown.pixels, shown.size)

			// Away from the user, closer: and what was under the pointer is under it still.
			wheel(-2f, at, held = Key.CtrlLeft)
			assertEquals(1.44f, shown.viewport.zoom, 0.001f)
			assertEquals(
				under.x,
				shown.viewport.worldAt(at / shown.pixels, shown.size).x,
				0.01f,
			)
			assertEquals(
				under.y,
				shown.viewport.worldAt(at / shown.pixels, shown.size).y,
				0.01f,
			)

			// Toward the user, further; and a click there afterwards is on the same node.
			wheel(3f, at, held = Key.CtrlLeft)
			assertEquals(1f / 1.2f, shown.viewport.zoom, 0.001f)
			assertEquals(
				under.x,
				shown.viewport.worldAt(at / shown.pixels, shown.size).x,
				0.01f,
			)
			onNodeWithTag("tree").performMouseInput { click(at) }
			waitForIdle()
			assertEquals(listOf("g"), shown.picked)
		}

	@Test
	fun theArrowKeysPickTheNodesNextToTheCurrentOne_AndHomeTheRootOfItsTree() =
		tree { shown ->
			// From "e": to its first child, that one's next sibling and back, its own parent, and the root.
			typed(listOf(Key.DirectionRight))
			assertEquals(listOf("f"), shown.picked)
			typed(listOf(Key.DirectionDown, Key.DirectionUp, Key.DirectionLeft, Key.DirectionLeft))
			assertEquals(listOf("f", "g", "f", "e", "b"), shown.picked)
			typed(listOf(Key.DirectionDown, Key.DirectionDown, Key.MoveHome))
			assertEquals(listOf("f", "g", "f", "e", "b", "c", "d", "a"), shown.picked)

			// From a root, down to the next tree's.
			typed(listOf(Key.DirectionDown))
			assertEquals("n", shown.current)
		}

	@Test
	fun inATreeThatGrowsDown_TheArrowKeysPointTheWayTheTreeIsDrawn() =
		tree(orientation = Orientation.Down) { shown ->
			// From "e": down to its first child, across to that one's next sibling and back, up to its own parent,
			// and the root.
			typed(listOf(Key.DirectionDown))
			assertEquals(listOf("f"), shown.picked)
			typed(listOf(Key.DirectionRight, Key.DirectionLeft, Key.DirectionUp, Key.DirectionUp))
			assertEquals(listOf("f", "g", "f", "e", "b"), shown.picked)
			typed(listOf(Key.DirectionRight, Key.DirectionRight, Key.MoveHome))
			assertEquals(listOf("f", "g", "f", "e", "b", "c", "d", "a"), shown.picked)

			// From a root, across to the next tree's; and no further up than a root, or along than the last.
			typed(listOf(Key.DirectionRight))
			assertEquals("n", shown.current)
			typed(listOf(Key.DirectionUp, Key.DirectionRight))
			assertEquals("n", shown.current)
			assertEquals(listOf(Key.DirectionUp, Key.DirectionRight), shown.left)
		}

	@Test
	fun inATreeThatGrowsDown_ANodeIsClickedAndRevealedWhereItIsDrawn() =
		tree(orientation = Orientation.Down) { shown ->
			// "f" is right under "e", and its children under it: "h" right under, and "i" beside "h".
			assertEquals(shown.box("e").left, shown.box("f").left)
			assertTrue(shown.box("f").top > shown.box("e").bottom)
			assertEquals(shown.box("h").top, shown.box("i").top)
			assertTrue(shown.box("i").left > shown.box("h").right)

			onNodeWithTag("tree").performMouseInput { click(middleOf(shown, "i")) }
			waitForIdle()
			assertEquals(listOf("i"), shown.picked)
			assertEquals(emptyList<Viewport>(), shown.asked)

			typed(listOf(Key.MoveHome, Key.DirectionRight))
			assertEquals("n", shown.current)
			assertTrue(shown.inSight("n"), "the node gone to is in sight")
			assertEquals(1f, shown.viewport.zoom)
		}

	@Test
	fun aNodePickedByTheKeyboardOutOfSightIsBroughtIntoSight_AndOneInSightMovesNothing() =
		tree { shown ->
			typed(listOf(Key.DirectionRight))
			assertEquals("f", shown.current)
			assertEquals(emptyList<Viewport>(), shown.asked)

			typed(listOf(Key.DirectionRight, Key.DirectionRight))
			assertEquals("j", shown.current)
			assertTrue(shown.inSight("j"), "the node gone to is in sight")
			assertEquals(1f, shown.viewport.zoom)

			typed(listOf(Key.MoveHome))
			assertTrue(shown.inSight("a"), "and the root gone back to")
		}

	@Test
	fun fromNoNodeAKeyOfTheTreesGoesToTheFirstRoot() =
		tree { shown ->
			shown.current = null
			waitForIdle()
			typed(listOf(Key.DirectionDown))
			assertEquals(listOf("a"), shown.picked)
		}

	@Test
	fun keysTheTreeDoesNotUseAreLeftForWhateverIsAroundIt() =
		tree { shown ->
			// A key that is none of its own; one of its own with nowhere to go; and one of its own with Ctrl, which
			// is another key.
			shown.current = "a"
			waitForIdle()
			typed(listOf(Key.A, Key.DirectionLeft, Key.DirectionUp, Key.MoveHome))
			onNodeWithTag("tree").performKeyInput {
				withKeyDown(Key.CtrlLeft) { pressKey(Key.DirectionRight) }
			}
			waitForIdle()
			assertEquals(emptyList<String>(), shown.picked)
			assertEquals(
				listOf(
					Key.A,
					Key.DirectionLeft,
					Key.DirectionUp,
					Key.MoveHome,
					Key.CtrlLeft,
					Key.DirectionRight,
				),
				shown.left,
			)

			// The keys it uses go no further.
			typed(listOf(Key.DirectionRight, Key.DirectionDown))
			assertEquals(listOf("b", "c"), shown.picked)
			assertEquals(6, shown.left.size)
		}

	@Test
	fun theSecondaryButtonOnANodeAsksForItsMenu_WhereThePointerIs() =
		tree { shown ->
			val at = middleOf(shown, "f") + Offset(10f, 4f)

			onNodeWithTag("tree").performMouseInput { rightClick(at) }

			// Off every node, the menu asked for is of no node: the tree's own.
			val off = pixelOf(shown, shown.box("f").bottomRight + Offset(4f, 4f))

			onNodeWithTag("tree").performMouseInput { rightClick(off) }
			waitForIdle()

			assertEquals(
				listOf(
					"f" to IntOffset(at.x.toInt(), at.y.toInt()),
					null to IntOffset(off.x.toInt(), off.y.toInt()),
				),
				shown.menus,
			)
			assertEquals(emptyList<String>(), shown.picked)
		}

	@Test
	fun aViewResizedKeepsWhatWasAtItsMiddleThere_WithNothingAskedOfItsOwner() =
		tree { shown ->
			for (width in listOf(500.dp, 1000.dp, 640.dp)) {
				shown.width = width
				waitForIdle()

				// "e" was at the middle, and is: a click at the middle of the view, whatever its size, is on it.
				assertEquals(Size(width.value, HEIGHT.value), shown.size)
				assertEquals(emptyList<Viewport>(), shown.asked)
				onNodeWithTag(
					"tree",
				).performMouseInput { click(pixelOf(shown, shown.viewport.centre)) }
				waitForIdle()
				assertEquals("e", shown.picked.last())
			}
		}

	@Test
	fun theNodeUnderThePointerShowsIt() =
		tree { shown ->
			fun colourAt(at: Offset): Color =
				onNodeWithTag("tree").captureToImage().toPixelMap()[at.x.toInt(), at.y.toInt()]

			// The far end of a box, clear of its label and its edge; and a place between boxes.
			val onBox = pixelOf(shown, shown.box("g").centerRight - Offset(6f, 0f))
			val offBox = pixelOf(shown, shown.box("g").bottomRight + Offset(10f, 10f))

			assertEquals(Palette.Light.raised, colourAt(onBox))
			onNodeWithTag("tree").performMouseInput { moveTo(onBox) }
			waitForIdle()
			assertNotEquals(Palette.Light.raised, colourAt(onBox))
			onNodeWithTag("tree").performMouseInput { moveTo(offBox) }
			waitForIdle()
			assertEquals(Palette.Light.raised, colourAt(onBox))
		}

	private companion object {
		val HEIGHT: Dp = 600.dp
	}
}
