@file:OptIn(ExperimentalComposeUiApi::class)

package prime.keys

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput

/*
 * The mouse's buttons beyond the two every click is: the middle one, and the side buttons (back and forward, the
 * fourth and fifth buttons of most mice), which a chord can be made of, as a key can (bindings.kt). The window gives
 * Compose each button as the platform names it (prime.window), so they are read from Compose's own events.
 */

/**
 * Which of the buttons a chord can be made of [button] is: none, for the two every click is, unless [every] is asked
 * for (by what is done while a button is held).
 */
fun mouseButtonOf(button: PointerButton?, every: Boolean = false): MouseButton? =
	when (button) {
		PointerButton.Tertiary -> MouseButton.Middle
		PointerButton.Back -> MouseButton.Back
		PointerButton.Forward -> MouseButton.Forward
		PointerButton.Primary -> MouseButton.Left.takeIf { every }
		PointerButton.Secondary -> MouseButton.Right.takeIf { every }
		else -> null
	}

/** Whether [button] is down. */
fun PointerButtons.holds(button: MouseButton): Boolean =
	when (button) {
		MouseButton.Left -> isPrimaryPressed
		MouseButton.Right -> isSecondaryPressed
		MouseButton.Middle -> isTertiaryPressed
		MouseButton.Back -> isBackPressed
		MouseButton.Forward -> isForwardPressed
	}

/**
 * The chord [event] is: a button a chord can be made of going down, with the modifiers held. Null for anything else
 * the pointer does, and for the two buttons every click is unless [every] is asked for.
 */
fun mouseChordOf(event: PointerEvent, every: Boolean = false): Chord? {
	val keys = event.keyboardModifiers

	return mouseButtonOf(event.button, every)
		?.takeIf { event.type == PointerEventType.Press }
		?.let {
			Chord(
				Trigger.Mouse(it),
				keys.isCtrlPressed,
				keys.isShiftPressed,
				keys.isAltPressed,
				keys.isMetaPressed,
			)
		}
}

/**
 * The buttons a chord can be made of, pressed anywhere over this, reported to [onChord] with the modifiers held, before
 * anything within sees the press. With [every], the two buttons every click is are reported too, and such a press is
 * then kept from what is within, which would take it for a click: for where a chord is awaited for what is done
 * while a button is held.
 */
@Composable
fun Modifier.mouseChords(every: Boolean = false, onChord: (Chord) -> Unit): Modifier {
	val latest by rememberUpdatedState(onChord)
	val all by rememberUpdatedState(every)

	return pointerInput(Unit) {
		awaitPointerEventScope {
			while (true) {
				val event = awaitPointerEvent(PointerEventPass.Initial)

				mouseChordOf(event, all)?.let { chord ->
					if ((chord.trigger as? Trigger.Mouse)?.button?.everyClick == true)
						event.changes.forEach { it.consume() }
					latest(chord)
				}
			}
		}
	}
}
