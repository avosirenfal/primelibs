package prime.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList
import prime.keys.Chord
import prime.keys.isPrimaryPressed
import prime.stored.Stored
import prime.ui.Edits
import prime.ui.HostedWindow
import prime.ui.KeyboardUse
import prime.ui.LocalKeyboardUse
import prime.ui.LocalPalette
import prime.ui.LocalType
import prime.ui.Palette
import prime.ui.Scaled
import prime.ui.Space
import prime.ui.TransientFor
import prime.ui.Typography
import prime.ui.Undone
import prime.ui.usedBy
import prime.ui.zoomedByWheel
import prime.window.NativeHandle
import prime.window.NativeWindow
import prime.window.Window

/*
 * The preferences window as an application opens it: its edits, kept while it is open and saved over the preferences
 * as they are by then ([StoredSettings]), and the window of the desktop's they are shown in ([SettingsWindow]). The
 * first is a part like any other, and is as well shown in a layer over the application's own window
 * ([SettingsLayer]).
 */

/** How large a window of settings opens. */
val SETTINGS_SIZE = DpSize(980.dp, 680.dp)

/**
 * The preferences window over the preferences [store] keeps: its edits, kept while it is composed, and saved over
 * the preferences as they are by then ([Editable.over]) when the user applies, at which the window stays open,
 * editing from what is applied. It opens at [page] (a page's key), and goes to it each time [raised] changes (asked
 * for again at its key bindings, say), what was being edited kept. Preferences changed elsewhere meanwhile are taken
 * up, with what was changed here still changed.
 *
 * The edits not yet applied are undone and done again by [undo] and [redo], each as it was made, the window going
 * back to where it was made; they are the window's own, and forgotten once applied or closed. While something stops
 * what is changed from being applied, [blocked] says what.
 */
@Composable
fun <P : Editable<P>> StoredSettings(
	store: Stored<P>,
	pages: PersistentList<SettingsPage<P>>,
	onClose: () -> Unit,
	modifier: Modifier = Modifier,
	page: String? = null,
	raised: Int = 0,
	undo: PersistentList<Chord> = SettingsKeys.UNDO,
	redo: PersistentList<Chord> = SettingsKeys.REDO,
	blocked: (P) -> String? = { null },
) {
	var settings by remember(store) {
		mutableStateOf(Settings(store.value.value, page = page))
	}
	var edits by remember(store) { mutableStateOf(Edits<Settings<P>>()) }

	LaunchedEffect(raised) { page?.let { settings = settings.at(it) } }
	LaunchedEffect(store) { store.value.collect { settings = settings.rebased(it) } }

	fun stepped(undone: Undone<Settings<P>>?) {
		undone?.let {
			edits = it.edits
			settings = it.to.rebased(store.value.value)
		}
	}

	SettingsView(
		settings,
		pages,
		onChange = {
			edits = edits.changed(settings, it)
			settings = it
		},
		// Applied, the window stays open, editing from what is applied.
		onApply = {
			settings = settings.applied(store.update { settings.over(this) })
			edits = Edits()
		},
		onClose = onClose,
		modifier = modifier,
		undo = undo,
		redo = redo,
		onUndo = { stepped(edits.undo(settings)) },
		onRedo = { stepped(edits.redo(settings)) },
		blocked = blocked(settings.edited),
	)
}

/** How large a window is drawn ([scale] times its usual size), and what is done with a size it is zoomed to. */
class Zooming(
	val scale: Float,
	val onScale: (Float) -> Unit,
) {
	/** The size [steps] of the zoom's steps from this one: from the nearest step to it, as far as there are steps. */
	fun stepped(steps: Int): Float = Look(scale = scale).zoomed(steps).scale
}

/**
 * A window of the desktop's for settings, [title]d and of [size], hosted as every window of the program is, in
 * [palette] and [typography], with a title bar where [decorated]. Closing it by its title bar asks [onClose], and it
 * is closed by composing it no longer; what goes wrong in it is told to [onFailure]. Each time [raised] changes, it
 * is brought to the front. It is drawn as large as [zoom] says, which Ctrl and the wheel change, as they zoom a page
 * in a web browser (and Ctrl with + and -, and Ctrl+0 back to its usual size). Where [parent] is given, it is that
 * window's dialog, kept over it by the window manager, where both are X11 windows.
 *
 * It is opened where the application's windows are (within `application`). The ring that shows where the keyboard
 * is, is drawn in it only while the keyboard was used last.
 */
@Composable
fun SettingsWindow(
	title: String,
	palette: Palette,
	onClose: () -> Unit,
	size: DpSize = SETTINGS_SIZE,
	typography: Typography = Typography(),
	decorated: Boolean = true,
	onFailure: ((Throwable) -> Unit)? = null,
	raised: Int = 0,
	zoom: Zooming = Zooming(1f) {},
	parent: NativeWindow? = null,
	content: @Composable (NativeWindow) -> Unit,
) {
	Window(
		onCloseRequest = onClose,
		title = title,
		size = size,
		decorated = decorated,
		onFailure = onFailure,
	) {
		val native = window
		val keyboard = remember { KeyboardUse() }

		TransientFor(native, (parent?.handle as? NativeHandle.X11)?.window)
		LaunchedEffect(raised) {
			if (raised > 0)
				native.raise()
		}
		HostedWindow(native, palette, typography) {
			CompositionLocalProvider(LocalKeyboardUse provides keyboard) {
				Column(
					Modifier
						.fillMaxSize()
						.background(LocalPalette.current.canvas)
						.usedBy(keyboard)
						.zoomedByWheel { zoom.onScale(zoom.stepped(it)) }
						// Where nothing within took the key: a chord awaited for a binding is that binding's.
						.onKeyEvent { zoomKey(it, zoom) },
				) {
					Scaled(zoom.scale) {
						Column(Modifier.fillMaxSize()) {
							if (!decorated)
								Text(
									title,
									style = LocalType.current.heading,
									modifier = Modifier.padding(start = Space.xl, top = Space.l),
								)
							Box(Modifier.weight(1f).fillMaxWidth()) { content(native) }
						}
					}
				}
			}
		}
	}
}

/**
 * Ctrl (Command, on a Mac) with + or - zooming a window a step, and with 0 back to its usual size: whether [key] was
 * one of them.
 */
private fun zoomKey(key: KeyEvent, zoom: Zooming): Boolean {
	if (key.type != KeyEventType.KeyDown || !key.isPrimaryPressed || key.isAltPressed)
		return false

	val scale =
		when (key.key) {
			Key.Equals, Key.Plus, Key.NumPadAdd -> zoom.stepped(1)
			Key.Minus, Key.NumPadSubtract -> zoom.stepped(-1)
			Key.Zero, Key.NumPad0 -> 1f
			else -> return false
		}

	zoom.onScale(scale)

	return true
}
