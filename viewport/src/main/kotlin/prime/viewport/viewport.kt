package prime.viewport

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isFinite
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf

/*
 * Where something drawn on a canvas is looked at from, as a value, and the arithmetic of moving it: nothing here
 * draws or knows of a window, so all of it is checked with no window. What is looked at is said here as a tree, which
 * is what it was first written for (the treeview library); it is as true of a map, a graph or a picture.
 *
 * Two kinds of units meet here. World units are the tree's own, the ones its boxes are laid out in. View
 * units are dp within the view, from its top left corner: a point of the view, the view's size. A world unit is as many
 * view units as the zoom says, so at a zoom of one a box is as large in dp as it was laid out.
 *
 * A viewport says which point of the world is at the middle of the view, and not which is at its corner. So it does
 * not hold the view's size, and has nothing to keep in step with it: a view that is resized shows the same point at its
 * middle with nothing told to anyone, and a viewport remembered in a window of one size is right in a window of
 * another. What does depend on the view's size (the point of the world under the pointer, whether a box is in sight) is
 * asked with the size, which the view knows as it draws and tells its owner as it changes.
 *
 * The viewport is its owner's, not the view's: the view is given one and says which it would have instead as the user
 * pans and zooms. That is what lets an application that keeps a history of the places it has shown put each one's
 * viewport back ([ViewportMemory]). What it is meant to do, each a line of its own:
 *
 * - First shown, the tree is centred on the node that is current (`Viewport().centredOn(box)`), or fitted whole
 *   ([Viewport.fitting]).
 * - As it leaves a place, however it leaves it, it remembers the viewport it had there ([ViewportMemory.remembering]).
 * - Going back or forward to a place, it puts back what it remembered ([ViewportMemory.recalled]), as it was, even if
 *   the node that is current there is out of sight in it: that is how the user left it.
 * - A node picked in the tree itself leaves the viewport alone: the node is under the pointer, and the tree must not
 *   move under it.
 * - Coming to a node any other way (one just made, one chosen in a list, a place gone back to that nothing is
 *   remembered of), it moves the viewport by the least that brings the node into sight ([Viewport.revealing]), which
 *   is not at all where it is in sight already. The view does this itself for a node picked by the keyboard.
 */

/**
 * Where a tree is looked at from: [centre] is the point of the world at the middle of the view, and [zoom] how many
 * view units a world unit is drawn as, never less than [LEAST_ZOOM] or more than [MOST_ZOOM].
 */
@Immutable
data class Viewport(
	val centre: Offset = Offset.Zero,
	val zoom: Float = 1f,
) {
	init {
		require(centre.isFinite && zoom in LEAST_ZOOM..MOST_ZOOM) {
			"no viewport: $centre at $zoom"
		}
	}

	/** The point of the world at the top left corner of a view of [viewSize]. */
	fun origin(viewSize: Size): Offset = worldAt(Offset.Zero, viewSize)

	/** What of the world a view of [viewSize] shows. */
	fun shown(viewSize: Size): Rect = Rect(origin(viewSize), viewSize / zoom)

	/** The point of the world that is at [viewPoint] of a view of [viewSize]. */
	fun worldAt(viewPoint: Offset, viewSize: Size): Offset =
		centre + (viewPoint - viewSize.center) / zoom

	/** Where in a view of [viewSize] [worldPoint] is. */
	fun viewAt(worldPoint: Offset, viewSize: Size): Offset =
		viewSize.center + (worldPoint - centre) * zoom

	/** The tree moved [by] this far across the view, as a drag moves it: what was under the pointer stays under it. */
	fun panned(by: Offset): Viewport = copy(centre = centre - by / zoom)

	/**
	 * Zoomed [factor] times closer (further, where it is less than one), as far as the zoom may go, with the point of
	 * the world at [viewPoint] of a view of [viewSize] staying there: what is under the pointer stays under it.
	 */
	fun zoomedAbout(viewPoint: Offset, factor: Float, viewSize: Size): Viewport {
		val closer = (zoom * factor).takeUnless { it.isNaN() } ?: zoom
		val to = closer.coerceIn(LEAST_ZOOM, MOST_ZOOM)

		return Viewport(worldAt(viewPoint, viewSize) - (viewPoint - viewSize.center) / to, to)
	}

	/**
	 * Moved by the least that brings [rect] of the world wholly into a view of [viewSize]: not at all, where it is
	 * wholly in sight already. Brought in, it is left [margin] view units clear of the edge it came in by, or as much
	 * of that as there is room for. Where it is larger than the view, across or down, it is moved by the least that
	 * fills the view with it. In a view of no size, which is one not yet laid out, it is centred instead.
	 */
	fun revealing(rect: Rect, viewSize: Size, margin: Float = 0f): Viewport {
		if (viewSize.isEmpty())
			return centredOn(rect)

		val shown = shown(viewSize)

		return copy(
			centre =
				centre +
					Offset(
						shift(rect.left, rect.right, shown.left, shown.right, margin / zoom, SLACK / zoom),
						shift(rect.top, rect.bottom, shown.top, shown.bottom, margin / zoom, SLACK / zoom),
					),
		)
	}

	/** With the middle of [rect] of the world at the middle of the view. */
	fun centredOn(rect: Rect): Viewport = copy(centre = rect.center)

	/**
	 * As near to this as leaves some of a tree of [bounds] in a view of [size]: at least [kept] view units of it,
	 * each way, so that however far the tree is moved it can be found again, and a tree much narrower than the view
	 * is moved across it as freely as along it. A view of no size yet keeps its middle over the tree.
	 */
	fun clampedTo(bounds: Rect, size: Size = Size.Zero, kept: Float = 0f): Viewport {
		val across = (size.width / 2 - kept).coerceAtLeast(0f) / zoom
		val down = (size.height / 2 - kept).coerceAtLeast(0f) / zoom

		return copy(
			centre =
				Offset(
					centre.x.coerceIn(bounds.left - across, bounds.right + across),
					centre.y.coerceIn(bounds.top - down, bounds.bottom + down),
				),
		)
	}

	companion object {
		/** The furthest away a tree is looked at from: a box a twentieth of the size it was laid out. */
		const val LEAST_ZOOM = 0.05f

		/** The closest a tree is looked at from. */
		const val MOST_ZOOM = 4f

		/**
		 * The viewport that shows all of [bounds] in a view of [viewSize], [margin] view units clear of its edges, and
		 * centred: no closer than the size it was laid out, and no further than [LEAST_ZOOM], at which a tree too
		 * large to show whole is shown by its middle.
		 */
		fun fitting(bounds: Rect, viewSize: Size, margin: Float = 0f): Viewport {
			fun zoomFor(room: Float, of: Float) =
				if (of > 0f)
					(room - 2 * margin) / of
				else
					1f

			val whole =
				minOf(
					1f,
					zoomFor(viewSize.width, bounds.width),
					zoomFor(viewSize.height, bounds.height),
				)

			return Viewport(bounds.center, whole.coerceIn(LEAST_ZOOM, MOST_ZOOM))
		}

		/**
		 * How far a view showing from [low] to [high] moves to show what is from [from] to [to], along one axis, with
		 * [margin] to spare. What is out of sight by less than [SLACK] is in sight: so what was just brought in, to
		 * the last figure a point is kept in, is not brought in again.
		 */
		private fun shift(
			from: Float,
			to: Float,
			low: Float,
			high: Float,
			margin: Float,
			slack: Float,
		): Float {
			val room = (high - low) - (to - from)
			val spare = margin.coerceIn(0f, (room / 2).coerceAtLeast(0f))

			return when {
				from >= low - slack && to <= high + slack -> 0f
				// It fits: the end of it that is out of sight is brought just in.
				room >= 0f ->
					if (from < low)
						from - spare - low
					else
						to + spare - high
				// It does not: the end of it that is in sight is taken to the view's edge, and the view is all it.
				from > low + slack -> from - low
				to < high - slack -> to - high
				else -> 0f
			}
		}

		/** How far out of sight, in view units, is as good as in sight: far less than a pixel. */
		private const val SLACK = 0.01f
	}
}

/**
 * The viewport each place was left with, for an application that goes back and forward through the places it has
 * shown: a place is whatever it says one is (the node shown, an entry of its history). It is a value: remembering
 * gives another, and the one before is as it was.
 */
@Immutable
data class ViewportMemory<P>(
	val places: PersistentMap<P, Viewport> = persistentMapOf(),
) {
	/** With [place] left looking from [viewport]. */
	fun remembering(place: P, viewport: Viewport): ViewportMemory<P> =
		ViewportMemory(places.putting(place, viewport))

	/** Where [place] was looked at from as it was last left; none, where it never was. */
	fun recalled(place: P): Viewport? = places[place]

	/** With nothing remembered of [place]: it is gone, and there is no going back to it. */
	fun forgetting(place: P): ViewportMemory<P> = ViewportMemory(places.removing(place))
}
