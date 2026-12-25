package prime.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import prime.keys.Chord
import prime.keys.Keyboard
import prime.keys.Rebinding
import prime.keys.defaultChords
import prime.keys.isPrimaryPressed
import prime.keys.keyboardHome
import prime.keys.mouseChords
import prime.ui.ApplyFoot
import prime.ui.Glyph
import prime.ui.NavigationFrame

/*
 * What every window of settings is: its pages listed down the left, the one chosen beside them, and along the bottom
 * whether anything is changed, Apply and Close. Whoever shows one says what its pages are and draws them, and this is
 * the rest. It is a part like any other, with nothing of a window's own in it: it fills whatever it is put in, a
 * window of its own or a layer over another's.
 *
 * A page that rebinds keys gives its bindings: while a chord is awaited there, every key pressed in the frame is
 * that chord and nothing else sees it, a mouse's button too; Escape stops waiting; and Ctrl+F goes to the page's
 * filter. Escape that nothing used leaves the window.
 */

/** The chords that undo and do again in a window of settings, until its application says which it binds to them. */
object SettingsKeys {
	val UNDO: PersistentList<Chord> = chords("Undo", "Primary+Z")

	/** Ctrl+Y too, but on a Mac, where it is no such thing. */
	val REDO: PersistentList<Chord> =
		if (Keyboard.current == Keyboard.Mac)
			chords("Redo", "Primary+Shift+Z")
		else
			chords("Redo", "Primary+Shift+Z", "Primary+Y")

	private fun chords(owner: String, vararg written: String): PersistentList<Chord> =
		defaultChords(owner, written.toList(), Keyboard.current).toPersistentList()
}

/**
 * A window of settings: [pages], each listed by its [label] and [glyph], the one shown ([page]) drawn by [content],
 * another chosen through [onPage]. [changed] says whether anything waits to be applied, which [onApply] does;
 * [onClose] leaves the window, as Escape does where nothing in it uses the key ([onEscape]: the same, until the
 * application says otherwise; nothing, and the key left to whatever the window is in, where it is none). While
 * something stops what is changed from being applied (a field written wrong), [blocked] says what, and nothing is.
 *
 * [rebinding] is the bindings the page shown rebinds, where it rebinds any, each change to them made through
 * [onRebinding]; [filter] is the page's field that Ctrl+F goes to, on a page that rebinds or otherwise [finds]. Undo
 * and redo, by the chords [undo] and [redo], are [onUndo] and [onRedo], wherever nothing that has the keyboard takes
 * them first (a field's own typing).
 */
@Composable
fun <T> SettingsFrame(
	pages: PersistentList<T>,
	page: T,
	label: (T) -> String,
	glyph: (T) -> Glyph,
	onPage: (T) -> Unit,
	rebinding: Rebinding?,
	onRebinding: (Rebinding) -> Unit,
	changed: Boolean,
	onApply: () -> Unit,
	onClose: () -> Unit,
	modifier: Modifier = Modifier,
	undo: PersistentList<Chord> = SettingsKeys.UNDO,
	redo: PersistentList<Chord> = SettingsKeys.REDO,
	onUndo: () -> Unit = {},
	onRedo: () -> Unit = {},
	filter: FocusRequester = remember { FocusRequester() },
	blocked: String? = null,
	finds: Boolean = rebinding != null,
	onEscape: (() -> Unit)? = onClose,
	content: @Composable (T) -> Unit,
) {
	val root = remember { FocusRequester() }
	val latest by rememberUpdatedState(rebinding)
	val change by rememberUpdatedState(onRebinding)
	val listening = rebinding?.listening == true

	// The keyboard starts in the window, where its keys (Ctrl+F) are heard; and goes back there to wait for a chord.
	LaunchedEffect(listening) {
		root.requestFocus()
	}

	NavigationFrame(
		pages,
		page,
		label,
		onPage,
		modifier
			// A mouse's button pressed anywhere over the window, while a chord is awaited, is that chord.
			// What is done while a button is held can be given the two every click is, too.
			.mouseChords(listening && rebinding.awaited?.action?.held == true) { chord ->
				latest?.takeIf { it.listening }?.let { change(it.pressed(chord)) }
			}
			// Left on nothing (a button pressed that then goes, or can no longer be pressed), the keyboard comes back
			// to the window, where Escape and Ctrl+F are heard.
			.keyboardHome(root)
			.onPreviewKeyEvent { key ->
				// While a chord is awaited, every key is it: none reaches a field, nor moves the keyboard on. Ctrl+F on
				// a page that rebinds goes to its filter, as it does in a browser's page.
				when {
					!finds -> false
					rebinding == null || !listening ->
						seeks(key).also {
							if (it)
								filter.requestFocus()
						}
					key.type != KeyEventType.KeyDown -> true
					key.key == Key.Escape -> true.also { onRebinding(rebinding.cancelled()) }
					else -> true.also { Chord.of(key)?.let { onRebinding(rebinding.pressed(it)) } }
				}
			}.onKeyEvent { key ->
				val chord = Chord.of(key)

				// Left by whatever has the keyboard: a field undoes its own typing first, and leaves what it is doing.
				when {
					key.type != KeyEventType.KeyDown -> false
					key.key == Key.Escape -> onEscape?.also { it() } != null
					chord in undo -> true.also { onUndo() }
					chord in redo -> true.also { onRedo() }
					else -> false
				}
			},
		glyph,
		footer = { ApplyFoot(changed, onApply, onClose, blocked) },
		content = content,
	)
}

/** Whether [key] is Ctrl+F going down (Command+F, on a Mac): what goes to a page's filter. */
private fun seeks(key: KeyEvent): Boolean =
	key.type == KeyEventType.KeyDown && key.isPrimaryPressed && key.key == Key.F
