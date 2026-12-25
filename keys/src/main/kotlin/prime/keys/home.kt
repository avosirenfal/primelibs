package prime.keys

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/*
 * Where the keyboard is when it is nowhere else. Compose gives a key to whatever has the keyboard and to what that
 * is within, and to nothing when nothing has it: a window just opened, or one whose button was pressed and then
 * went or was greyed, hears none of its shortcuts until something in it is clicked. So what hears a window's keys
 * can take the keyboard itself, and takes it whenever nothing within has it ([keyboardHome]). [HearingKeys] is one
 * such, so a window composed within it hears its keys from the first; a window that reads its keys itself puts
 * [keyboardHome] where it reads them.
 */

/**
 * What this is on has the keyboard whenever nothing within it has: as it is first drawn, and again when what had
 * the keyboard is gone or can no longer have it. Put before the modifiers that read the keys (`onKeyEvent`,
 * [hearing]), which then hear them wherever the keyboard is within. What asks for the keyboard as it opens (a field
 * that is typed in at once) keeps it: the keyboard is taken here only while it is nowhere.
 *
 * One for each window, around everything in it: two, side by side, would each take the keyboard from the other.
 * [home] asks for it here at other times (a window that waits for a key brings the keyboard back to itself).
 */
@Composable
fun Modifier.keyboardHome(
	home: FocusRequester = remember { FocusRequester() },
): Modifier {
	// Whether the keyboard is here or within: told as it moves, and watched by the one that brings it back, not by
	// what is drawn, which is not composed again for it.
	val held = remember { mutableStateOf(false) }

	LaunchedEffect(home) {
		// Asked for after the move that left it nowhere is over, and only if it is nowhere still: what took the
		// keyboard in the meantime has it.
		snapshotFlow { held.value }.collect { within ->
			if (!within)
				home.requestFocus()
		}
	}

	return onFocusChanged { held.value = it.hasFocus }
		.focusRequester(home)
		.focusable()
}
