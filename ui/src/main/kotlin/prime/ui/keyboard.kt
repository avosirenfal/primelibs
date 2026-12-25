package prime.ui

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import prime.platform.Os

/*
 * How a platform's keyboard is used. A shortcut on Linux and Windows is made with Ctrl (Ctrl+C), and on macOS with
 * Command (⌘C); Ctrl there is a key of its own, which the system takes for itself with the arrows (Ctrl+Left goes to
 * the Space on the left). So where a control means "the key shortcuts are made with", it says the primary modifier:
 * what zooms with the wheel, what does a menu item's alternate.
 */

/** Whether shortcuts are made with Command here, as on a Mac, and not with Ctrl. */
private val COMMAND = Os.current == Os.MacOS

/** Whether this keyboard's primary modifier is held: Ctrl, or Command on a Mac. */
val KeyEvent.isPrimaryPressed: Boolean
	get() = if (COMMAND) isMetaPressed else isCtrlPressed

/** Whether this keyboard's primary modifier is held: Ctrl, or Command on a Mac. */
val PointerKeyboardModifiers.isPrimaryPressed: Boolean
	get() = if (COMMAND) isMetaPressed else isCtrlPressed
