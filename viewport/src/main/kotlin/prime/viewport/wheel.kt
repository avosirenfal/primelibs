package prime.viewport

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.isShiftPressed
import kotlin.math.pow
import prime.ui.isPrimaryPressed

/** How many times closer a notch of the wheel zooms. */
const val ZOOM_A_NOTCH = 1.2f

/**
 * This as the wheel turned in [event] at [at] of a view of [size] leaves it: zoomed about the pointer with the
 * primary modifier held (Ctrl, or Command on a Mac), and otherwise panned [notch] view units a notch, down, or across
 * with Shift held or where the wheel itself turned across.
 */
fun Viewport.wheeled(
	event: PointerEvent,
	at: Offset,
	size: Size,
	notch: Float,
): Viewport {
	val turned = event.changes.fold(Offset.Zero) { sum, change -> sum + change.scrollDelta }

	return when {
		event.keyboardModifiers.isPrimaryPressed ->
			zoomedAbout(at, ZOOM_A_NOTCH.pow(-turned.y), size)
		event.keyboardModifiers.isShiftPressed && turned.x == 0f ->
			panned(Offset(-turned.y * notch, 0f))
		else -> panned(-turned * notch)
	}
}
