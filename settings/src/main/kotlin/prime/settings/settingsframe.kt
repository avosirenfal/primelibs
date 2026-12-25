package prime.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import prime.keys.Chord
import prime.keys.Keyboard
import prime.keys.Rebinding
import prime.keys.defaultChords
import prime.keys.isPrimaryPressed
import prime.keys.mouseChords
import prime.ui.Act
import prime.ui.ButtonRow
import prime.ui.Dims
import prime.ui.Divider
import prime.ui.Glyph
import prime.ui.ListRow
import prime.ui.LocalPalette
import prime.ui.LocalType
import prime.ui.Space
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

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
 * [onClose] leaves the window, as Escape does where nothing in it uses the key. While something stops what is changed
 * from being applied (a field written wrong), [blocked] says what, and nothing is.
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
	content: @Composable (T) -> Unit,
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val root = remember { FocusRequester() }
	val latest by rememberUpdatedState(rebinding)
	val change by rememberUpdatedState(onRebinding)
	val listening = rebinding?.listening == true

	// The keyboard starts in the window, where its keys (Ctrl+F) are heard; and goes back there to wait for a chord.
	LaunchedEffect(listening) {
		root.requestFocus()
	}

	Row(
		modifier
			.fillMaxSize()
			.background(palette.canvas)
			// A mouse's button pressed anywhere over the window, while a chord is awaited, is that chord.
			// What is done while a button is held can be given the two every click is, too.
			.mouseChords(listening && rebinding.awaited?.action?.held == true) { chord ->
				latest?.takeIf { it.listening }?.let { change(it.pressed(chord)) }
			}.focusRequester(root)
			// Left on nothing (a button pressed that then goes, or can no longer be pressed), the keyboard comes back
			// to the window, where Escape and Ctrl+F are heard.
			.onFocusChanged {
				if (!it.hasFocus)
					root.requestFocus()
			}.focusable()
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
					key.key == Key.Escape -> true.also { onClose() }
					chord in undo -> true.also { onUndo() }
					chord in redo -> true.also { onRedo() }
					else -> false
				}
			},
	) {
		Column(
			Modifier
				.width(Dims.navigation)
				.fillMaxHeight()
				.background(palette.pane)
				.padding(Space.s),
			verticalArrangement = Arrangement.spacedBy(Space.xxs),
		) {
			pages.forEach { each ->
				ListRow(
					label(each),
					Modifier.testTag("page:${label(each)}"),
					chosen = each == page,
					glyph = glyph(each),
				) { onPage(each) }
			}
		}
		Divider(vertical = true)
		Column(Modifier.weight(1f).fillMaxHeight()) {
			Box(Modifier.weight(1f).fillMaxWidth()) { content(page) }
			Divider()
			Row(
				Modifier
					.fillMaxWidth()
					.background(palette.window)
					.padding(horizontal = Space.xl, vertical = Space.m),
				verticalAlignment = Alignment.CenterVertically,
			) {
				Text(
					when {
						blocked != null -> blocked
						changed -> "Unsaved changes"
						else -> ""
					},
					style =
						if (blocked != null)
							type.muted.copy(color = palette.dangerText)
						else
							type.muted,
					modifier = Modifier.weight(1f).testTag("settings-state"),
				)
				// Applied, the window stays: what was changed shows in every window, and more can be changed.
				ButtonRow(
					Act("Apply", "apply", changed && blocked == null, onClick = onApply),
					Modifier.width(IntrinsicSize.Max),
					secondary = listOf(Act("Close", "close", onClick = onClose)).toPersistentList(),
				)
			}
		}
	}
}

/** Whether [key] is Ctrl+F going down (Command+F, on a Mac): what goes to a page's filter. */
private fun seeks(key: KeyEvent): Boolean =
	key.type == KeyEventType.KeyDown && key.isPrimaryPressed && key.key == Key.F
