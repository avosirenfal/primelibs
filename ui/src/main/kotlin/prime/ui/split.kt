package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Two things side by side that share a window's width, with a line between them that is dragged to give one more of
 * it and the other less: a list and what is chosen in it, a text and what is said of it. How the room is shared is its
 * caller's, as what a control shows always is ([SplitPane]'s `share`); the line only reports where it was dragged to.
 */

/** The least of the room either side of a [SplitPane] keeps, where there is twice that to share. */
val LEAST_SIDE = 160.dp

/**
 * [first] and [second] side by side, a line between them: [first] has [share] of the width (0 to 1) and [second] the
 * rest, but neither ever less than [least] (half each, where there is not room for that). The line is dragged to
 * share the room otherwise, which [onShare] is told as it is; its handle is tagged [tag].
 */
@Composable
fun SplitPane(
	share: Float,
	onShare: (Float) -> Unit,
	modifier: Modifier = Modifier,
	least: Dp = LEAST_SIDE,
	tag: String = "splitter",
	first: @Composable () -> Unit,
	second: @Composable () -> Unit,
) {
	val palette = LocalPalette.current

	BoxWithConstraints(modifier) {
		val room = maxWidth
		// As much of the room as was asked for, but never so little of it that either side cannot be read;
		// half each, where there is not room for that.
		val kept = minOf(least, room / 2)
		val left = (room * share).coerceIn(kept, room - kept)

		Row(Modifier.fillMaxSize()) {
			Box(Modifier.width(left).fillMaxHeight()) { first() }
			Box(Modifier.width(1.dp).fillMaxHeight().background(palette.border))
			Box(Modifier.weight(1f).fillMaxHeight()) { second() }
		}
		// Over the line between them, and wider than it, so that it can be taken hold of.
		Splitter(Modifier.offset(x = left - Space.xs), tag) { dragged ->
			onShare(((left + dragged) / room).coerceIn(0f, 1f))
		}
	}
}

/**
 * What is taken hold of to drag the line between two things side by side, and share the room between them otherwise:
 * [onDrag] is told how far it has still to go to be under the pointer, each time the pointer moves with it held.
 */
@Composable
fun Splitter(modifier: Modifier, tag: String = "splitter", onDrag: (Dp) -> Unit) {
	val density = LocalDensity.current
	val latest by rememberUpdatedState(onDrag)

	Box(
		modifier
			.width(Space.s)
			.fillMaxHeight()
			.pointerHoverIcon(PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR)))
			.pointerInput(Unit) {
				awaitPointerEventScope {
					// Where in it the pointer took hold of it. It follows the pointer as it is dragged, so how far
					// the pointer is from there is how far it has still to go, which is what is reported.
					var held: Float? = null

					while (true) {
						val event = awaitPointerEvent()
						val change = event.changes.firstOrNull() ?: continue

						when (event.type) {
							PointerEventType.Press -> {
								held = change.position.x
								change.consume()
							}
							PointerEventType.Release -> held = null
							PointerEventType.Move ->
								held?.takeIf { change.pressed }?.let {
									latest(with(density) { (change.position.x - it).toDp() })
									change.consume()
								}
						}
					}
				}
			}.testTag(tag),
	)
}
