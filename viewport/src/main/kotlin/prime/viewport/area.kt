package prime.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import prime.keys.Chord
import prime.keys.MouseButton
import prime.keys.Trigger
import prime.keys.holds
import prime.keys.mouseChordOf
import prime.ui.LINES_A_NOTCH
import prime.ui.LocalPalette
import prime.ui.LocalScrollSpeed
import prime.ui.LocalType
import prime.values.Handle

/*
 * An area that is panned and zoomed: whatever is drawn in it is drawn in its own units (the world's), and looked at
 * through a viewport, which a drag moves and the wheel moves or zooms. The viewport is the owner's, as a value: the
 * area is given one and says which it would have instead, so an owner that keeps the viewport with what it shows
 * (a document's, a place's in a history) has nothing to keep in step.
 */

/**
 * Which chords, held, move what is in an area with the pointer: as the user has bound them, where its owner says. It
 * is the same one for as long as the bindings are: one made anew is taken for another.
 */
@Handle
fun interface PanChords {
	/** Whether holding [chord] and moving the pointer pans. */
	fun pans(chord: Chord): Boolean

	companion object {
		/** The middle button pans, whatever is held with it: the primary one is left for what is drawn to be clicked. */
		val MIDDLE = PanChords { (it.trigger as? Trigger.Mouse)?.button == MouseButton.Middle }

		/** The primary button pans as well, for an area with nothing in it to click or choose. */
		val PRIMARY_OR_MIDDLE =
			PanChords {
				when ((it.trigger as? Trigger.Mouse)?.button) {
					MouseButton.Left, MouseButton.Middle -> true
					else -> false
				}
			}
	}
}

/** A drag that pans: the button it is held by, where it went down, and where the area was looked at from then. */
private data class Panning(
	val by: MouseButton,
	val from: Offset,
	val began: Viewport,
)

/** What an area was last given: its handlers outlive the composition that made them, and read this as they are called. */
private class Area(
	val viewport: Viewport,
	val bounds: Rect?,
	val room: Size,
	val notch: Float,
	val pans: PanChords,
	val onViewport: (Viewport) -> Unit,
) {
	/** Where the area is drawn from: never with all of what it shows out of sight, where it is said how large that is. */
	val seen: Viewport = clamped(viewport)

	private fun clamped(to: Viewport): Viewport =
		bounds?.let { to.clampedTo(it, room, KEPT_IN_SIGHT.value) } ?: to

	/** [to] asked for, where it is not where the area is looked at from already. */
	fun move(to: Viewport) {
		clamped(to).takeIf { it != viewport }?.let(onViewport)
	}
}

/** How much of what is shown is left in the view, each way, however far it is moved. */
private val KEPT_IN_SIGHT = 48.dp

/**
 * An area looked at through [viewport], with [draw] drawing what is in it, in world units: a world unit is drawn as
 * many dp as the zoom says, and the point of the world at the viewport's centre is at the middle of the area. [draw]
 * is told the viewport it is drawn from and the part of the world that is in sight (so that it draws no more than
 * that), and draws as if nothing were moved or zoomed: a line a unit wide is a dp wide at a zoom of one, and is given
 * `1 / zoom` to stay a dp wide at any.
 *
 * The viewport is the caller's: [onViewport] is told the one the user asks for, by dragging with a button that pans
 * held ([pans]: the middle one, until its owner says otherwise), and by the wheel, which pans down, across with
 * Shift, and with Ctrl (Command on a Mac) zooms about the pointer. Where [bounds] says how large what is shown is,
 * it can not be moved wholly out of sight: a viewport that would leave none of it in the area is drawn as the
 * nearest that leaves some. [onSize] is told the area's size, in dp, as it changes, for a caller that fits or reveals
 * something itself ([Viewport.fitting], [Viewport.revealing]); the size is no part of a viewport, so nothing else is
 * told when the area is resized, and the point at its middle stays there.
 */
@Composable
fun ViewportArea(
	viewport: Viewport,
	onViewport: (Viewport) -> Unit,
	modifier: Modifier = Modifier,
	bounds: Rect? = null,
	pans: PanChords = PanChords.MIDDLE,
	onSize: (Size) -> Unit = {},
	draw: DrawScope.(seen: Viewport, shown: Rect) -> Unit,
) {
	val pixels = LocalDensity.current.density
	var room by remember { mutableStateOf(Size.Zero) }
	// A notch of the wheel pans as far as it scrolls a list.
	val notch = LocalType.current.line.value * LINES_A_NOTCH * LocalScrollSpeed.current.times
	val area = Area(viewport, bounds, room, notch, pans, onViewport)
	val latest by rememberUpdatedState(area)

	Canvas(
		modifier
			.clipToBounds()
			.background(LocalPalette.current.canvas)
			.onSizeChanged {
				room = Size(it.width / pixels, it.height / pixels)
				onSize(room)
			}.pointerInput(Unit) {
				awaitPointerEventScope {
					var panning: Panning? = null

					while (true) {
						val event = awaitPointerEvent()
						val change = event.changes.firstOrNull() ?: continue
						val at = change.position / density
						val was = panning

						when {
							was != null && event.buttons.holds(was.by) -> {
								latest.move(was.began.panned(at - was.from))
								change.consume()
							}
							was != null -> panning = null
							event.type == PointerEventType.Scroll -> {
								latest.move(latest.seen.wheeled(event, at, latest.room, latest.notch))
								change.consume()
							}
							event.type == PointerEventType.Press && change.changedToDown() ->
								mouseChordOf(event, every = true)
									?.takeIf(latest.pans::pans)
									?.let { it.trigger as? Trigger.Mouse }
									?.let {
										panning = Panning(it.button, at, latest.seen)
										change.consume()
									}
						}
					}
				}
			},
	) {
		val seen = area.seen
		val scale = seen.zoom * density

		withTransform({
			translate(size.width / 2, size.height / 2)
			scale(scale, scale, Offset.Zero)
			translate(-seen.centre.x, -seen.centre.y)
		}) {
			draw(seen, seen.shown(Size(size.width / density, size.height / density)))
		}
	}
}
