package prime.viewport

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Where a tree is looked at from, moved: the arithmetic of it, with no window. */
class ViewportTest {
	private val view = Size(800f, 600f)

	private fun assertNear(expected: Offset, actual: Offset, within: Float = 0.01f) {
		assertEquals(expected.x, actual.x, within, "across: $expected and $actual")
		assertEquals(expected.y, actual.y, within, "down: $expected and $actual")
	}

	private fun Random.point(within: Size): Offset =
		Offset(
			nextFloat() * within.width,
			nextFloat() * within.height,
		)

	private fun Random.viewport(): Viewport =
		Viewport(
			Offset(nextFloat() * 4000f - 2000f, nextFloat() * 4000f - 2000f),
			0.1f + nextFloat() * 3f,
		)

	@Test
	fun aPointOfTheViewAndThePointOfTheWorldThereAreEachOthers() {
		val random = Random(1)

		repeat(200) {
			val viewport = random.viewport()
			val at = random.point(view)

			assertNear(at, viewport.viewAt(viewport.worldAt(at, view), view))
		}

		val viewport = Viewport(Offset(100f, 50f), zoom = 2f)

		assertEquals(Offset(100f, 50f), viewport.worldAt(view.center, view))
		assertEquals(Offset(-100f, -100f), viewport.origin(view))
		assertEquals(Rect(-100f, -100f, 300f, 200f), viewport.shown(view))
	}

	@Test
	fun zoomingAboutAPointLeavesThatPointWhereItWas() {
		val random = Random(2)

		repeat(200) {
			val viewport = random.viewport()
			val at = random.point(view)
			// Closer and further, and sometimes by more than the zoom has left to go.
			val zoomed = viewport.zoomedAbout(at, 0.05f + random.nextFloat() * 6f, view)

			assertNear(viewport.worldAt(at, view), zoomed.worldAt(at, view), 0.05f)
			assertTrue(zoomed.zoom in Viewport.LEAST_ZOOM..Viewport.MOST_ZOOM)
		}
	}

	@Test
	fun theZoomGoesNoFurtherThanItsEnds_AndNoViewportIsMadeBeyondThem() {
		val viewport = Viewport()

		assertEquals(Viewport.MOST_ZOOM, viewport.zoomedAbout(Offset.Zero, 1000f, view).zoom)
		assertEquals(Viewport.LEAST_ZOOM, viewport.zoomedAbout(Offset.Zero, 0.0001f, view).zoom)
		assertEquals(2f, viewport.zoomedAbout(view.center, 2f, view).zoom)
		assertEquals(viewport, viewport.zoomedAbout(view.center, Float.NaN, view))
		assertThrows(IllegalArgumentException::class.java) { Viewport(zoom = 0f) }
		assertThrows(IllegalArgumentException::class.java) { Viewport(zoom = Float.NaN) }
		assertThrows(IllegalArgumentException::class.java) { Viewport(Offset.Unspecified) }
	}

	@Test
	fun panningMovesTheTreeWithThePointer() {
		val random = Random(3)

		repeat(200) {
			val viewport = random.viewport()
			val at = random.point(view)
			val by = random.point(view) - view.center

			// What was under the pointer is under it still, where the pointer has gone to.
			assertNear(
				viewport.worldAt(at, view),
				viewport.panned(by).worldAt(at + by, view),
				0.05f,
			)
			assertEquals(viewport.zoom, viewport.panned(by).zoom)
		}
	}

	@Test
	fun aViewResizedShowsTheSamePointAtItsMiddle_WithNothingDoneToTheViewport() {
		val random = Random(4)

		repeat(100) {
			val viewport = random.viewport()
			val one = Size(1f + random.nextFloat() * 2000f, 1f + random.nextFloat() * 2000f)
			val other = Size(1f + random.nextFloat() * 2000f, 1f + random.nextFloat() * 2000f)

			assertNear(viewport.centre, viewport.worldAt(one.center, one))
			assertNear(viewport.worldAt(one.center, one), viewport.worldAt(other.center, other))
			assertNear(viewport.shown(one).center, viewport.shown(other).center)
		}
		assertEquals(Offset(3f, 4f), Viewport(Offset(3f, 4f)).worldAt(Offset.Zero, Size.Zero))
	}

	@Test
	fun revealingWhatIsInSightMovesNothing() {
		val random = Random(5)

		repeat(200) {
			val viewport = random.viewport()
			val shown = viewport.shown(view)

			val corner =
				Offset(
					shown.left + random.nextFloat() * shown.width,
					shown.top + random.nextFloat() * shown.height,
				)

			val inSight =
				Rect(
					corner.x,
					corner.y,
					corner.x + random.nextFloat() * (shown.right - corner.x),
					corner.y + random.nextFloat() * (shown.bottom - corner.y),
				)

			// Not even where it is nearer the edge than the margin: it is in sight, and the tree stays where it is.
			assertEquals(viewport, viewport.revealing(inSight, view, margin = 16f))
		}
	}

	@Test
	fun revealingWhatIsOutOfSightMovesByTheLeastThatShowsIt() {
		val viewport = Viewport(Offset(400f, 300f))
		val box = Size(100f, 40f)

		fun revealed(corner: Offset, margin: Float = 0f) =
			viewport.revealing(Rect(corner, box), view, margin)

		// Out to the right: moved across by how far it was out, and not down.
		assertEquals(Offset(500f, 300f), revealed(Offset(800f, 100f)).centre)
		// Half out at the top: moved up by the half.
		assertEquals(Offset(400f, 280f), revealed(Offset(100f, -20f)).centre)
		// Out at a corner: by both, and with room to spare where that is asked for.
		assertEquals(Offset(350f, 240f), revealed(Offset(-50f, -60f)).centre)
		assertEquals(Offset(334f, 224f), revealed(Offset(-50f, -60f), margin = 16f).centre)
		assertEquals(Offset(516f, 300f), revealed(Offset(800f, 100f), margin = 16f).centre)

		// And by no more: brought in, it is at the edge it came in by, from anywhere about.
		val random = Random(6)

		repeat(200) {
			val from = random.viewport()

			val rect =
				Rect(
					Offset(
						random.nextFloat() * 6000f - 3000f,
						random.nextFloat() * 6000f - 3000f,
					),
					box,
				)

			val to = from.revealing(rect, view)
			val before = from.shown(view)
			val after = to.shown(view)

			assertEquals(from.zoom, to.zoom)
			assertTrue(
				after.inflate(0.01f).let {
					it.contains(rect.topLeft) &&
						it.contains(rect.bottomRight)
				},
				"in sight",
			)
			assertEquals(
				when {
					rect.left < before.left -> rect.left - before.left
					rect.right > before.right -> rect.right - before.right
					else -> 0f
				},
				to.centre.x - from.centre.x,
				0.01f,
			)
			assertEquals(
				when {
					rect.top < before.top -> rect.top - before.top
					rect.bottom > before.bottom -> rect.bottom - before.bottom
					else -> 0f
				},
				to.centre.y - from.centre.y,
				0.01f,
			)
			assertEquals(to, to.revealing(rect, view), "revealed, it is in sight")
		}
	}

	@Test
	fun revealingWhatIsLargerThanTheViewFillsTheViewWithIt_AndAViewOfNoSizeIsCentredOnIt() {
		val viewport = Viewport(Offset(400f, 300f))
		val wide = Rect(900f, 100f, 2900f, 140f)

		// Its near end is brought to the view's far edge, and no further: the view is all it, across.
		assertEquals(Offset(1300f, 300f), viewport.revealing(wide, view, margin = 16f).centre)
		// Already across all of the view: nothing to bring in.
		assertEquals(
			Viewport(Offset(1500f, 300f)),
			Viewport(Offset(1500f, 300f)).revealing(wide, view),
		)
		// The margin is no more than there is room for.
		assertEquals(
			Offset(400f, -10f),
			viewport.revealing(Rect(100f, -310f, 200f, 290f), view, margin = 50f).centre,
		)

		assertEquals(wide.center, viewport.revealing(wide, Size.Zero).centre)
	}

	@Test
	fun centredOnARectangleItsMiddleIsTheViews() {
		val viewport =
			Viewport(
				Offset(1f, 2f),
				zoom = 0.5f,
			).centredOn(Rect(100f, 100f, 300f, 200f))

		assertEquals(Viewport(Offset(200f, 150f), zoom = 0.5f), viewport)
		assertEquals(view.center, viewport.viewAt(Offset(200f, 150f), view))
	}

	@Test
	fun fittingShowsAllOfTheBounds_NoLargerThanLaidOut_AndNoSmallerThanCanBeSeen() {
		val bounds = Rect(0f, 0f, 3200f, 600f)
		val fitted = Viewport.fitting(bounds, view, margin = 16f)

		assertEquals(0.24f, fitted.zoom, 0.0001f)
		assertEquals(bounds.center, fitted.centre)
		assertTrue(
			fitted.shown(view).let {
				it.contains(bounds.topLeft) &&
					it.contains(bounds.bottomRight)
			},
		)
		// As much room each side as the margin, where it is the tightest.
		assertEquals(16f, fitted.viewAt(bounds.topLeft, view).x, 0.01f)

		assertEquals(
			Viewport(Offset(50f, 20f)),
			Viewport.fitting(Rect(0f, 0f, 100f, 40f), view),
		)
		assertEquals(Viewport.LEAST_ZOOM, Viewport.fitting(Rect(0f, 0f, 1e6f, 1e6f), view).zoom)
		assertEquals(Viewport(), Viewport.fitting(Rect.Zero, view))
		assertEquals(
			Viewport.LEAST_ZOOM,
			Viewport.fitting(bounds, Size.Zero, margin = 16f).zoom,
		)
	}

	@Test
	fun clampedToItsBoundsTheMiddleOfTheViewIsOverTheTree() {
		val bounds = Rect(0f, 0f, 1000f, 400f)

		assertEquals(
			Viewport(Offset(500f, 200f)),
			Viewport(Offset(500f, 200f)).clampedTo(bounds),
		)
		assertEquals(Offset(1000f, 0f), Viewport(Offset(5000f, -30f)).clampedTo(bounds).centre)
		assertEquals(
			Offset(0f, 400f),
			Viewport(Offset(-1f, 401f), zoom = 3f).clampedTo(bounds).centre,
		)
		assertEquals(3f, Viewport(Offset(-1f, 401f), zoom = 3f).clampedTo(bounds).zoom)
		// So some of the tree is in sight, in a view of any size.
		assertTrue(
			Viewport(
				Offset(5000f, 5000f),
			).clampedTo(bounds).shown(Size(10f, 10f)).overlaps(bounds.inflate(1f)),
		)
		assertEquals(Viewport(), Viewport(Offset(9f, 9f)).clampedTo(Rect.Zero))
	}

	@Test
	fun clampedInAViewOfASizeTheTreeGoesAsFarAsLeavesSomeOfItInSight_EitherWay() {
		// A tree of one line of nodes: much narrower than the view.
		val bounds = Rect(0f, 0f, 100f, 2000f)
		val size = Size(800f, 600f)

		// Well within what leaves it in sight, it is left where it was put: across as freely as along.
		assertEquals(
			Offset(-250f, 900f),
			Viewport(Offset(-250f, 900f)).clampedTo(bounds, size, 40f).centre,
		)
		// And past that, as far as leaves so much of it in the view, however near it is looked at from.
		for (zoom in listOf(0.5f, 1f, 2f))
			for (far in listOf(Offset(-9000f, -9000f), Offset(9000f, 9000f), Offset(9000f, 50f))) {
				val shown = Viewport(far, zoom).clampedTo(bounds, size, 40f).shown(size)
				val seen = shown.intersect(bounds)

				assertTrue(seen.width * zoom >= 39.9f, "$zoom $far: ${seen.width} across")
				assertTrue(seen.height * zoom >= 39.9f, "$zoom $far: ${seen.height} down")
			}
	}

	@Test
	fun aPlacesViewportIsRecalledAsItWasLeft_AndTheMemoryBeforeIsAsItWas() {
		val empty = ViewportMemory<String>()
		val first = Viewport(Offset(10f, 20f), zoom = 2f)
		val second = Viewport(Offset(30f, 40f))
		val one = empty.remembering("a", first)
		val two = one.remembering("b", second).remembering("a", second)

		assertNull(empty.recalled("a"))
		assertEquals(first, one.recalled("a"))
		assertNull(one.recalled("b"))
		assertEquals(second, two.recalled("a"))
		assertEquals(second, two.recalled("b"))
		assertNull(two.forgetting("a").recalled("a"))
		assertEquals(second, two.forgetting("a").recalled("b"))
		assertEquals(one, ViewportMemory<String>().remembering("a", first))
	}
}
