package prime.keys

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput

/*
 * How a window hears its keys. The window's content is composed within [HearingKeys], which is given the bindings
 * and told of each action a key or a mouse button pressed does, and says whether it did anything. It never names a
 * key: a press is made a chord, and the chord looked up, as the keyboard is then ([Bindings.before],
 * [Bindings.after]).
 *
 * What is bound in the window is heard anywhere, for a chord no text field types (one with Ctrl, Alt or Meta, a
 * function key, a mouse button), before whatever has the keyboard sees it; and for any other chord where no text is
 * typed, if whatever has the keyboard does not use the key. What is bound in the content is heard while the content
 * has the keyboard: in content that types (an editor), for a chord no text field types, before the content sees it;
 * in content that does not (a list), for any. What is left over is heard wherever whatever has the keyboard does not
 * use the key itself (Escape, undo). And what is bound in a window open over the rest is heard while it is open, when
 * nothing else is, before whatever has the keyboard sees it.
 *
 * Where the keyboard is, the parts of the window say, as it moves ([KeyboardFocus]): the content, with
 * [heardAs]; a text field that is not the content, with [typedIn].
 */

/**
 * Where the keyboard is in a window: in a part of its content, in a text field that is not the content, or
 * elsewhere. Told as it moves, by the parts themselves ([heardAs], [typedIn]), and read as a key arrives, not
 * watched, so that the window is not composed again for every move of the keyboard.
 */
@Stable
class KeyboardFocus {
	/** The parts of the content the keyboard is in, each as what it said it is: the last to say so last. */
	private val contents = LinkedHashMap<Any, Scope.Content>()

	/** The text fields the keyboard is in. */
	private val fields = HashSet<Any>()

	/**
	 * Where the keyboard is now. A field inside the content is a field: what is typed in it is its own, and not the
	 * content's.
	 */
	val place: KeyboardPlace
		get() =
			when {
				fields.isNotEmpty() -> KeyboardPlace.TextField
				else ->
					contents.values
						.lastOrNull()
						?.let(KeyboardPlace::Content)
						?: KeyboardPlace.Elsewhere
			}

	/** The keyboard is in [part] of the content, which is [scope], or has left it (none). */
	internal fun content(part: Any, scope: Scope.Content?) {
		contents.remove(part)
		scope?.let { contents[part] = it }
	}

	/** The keyboard is in the text field [part], where [within], or has left it. */
	internal fun field(part: Any, within: Boolean) {
		if (within)
			fields += part
		else
			fields -= part
	}
}

/** Where the keyboard is in the window composed within: told by its parts, and read by what hears its keys. */
val LocalKeyboardFocus = staticCompositionLocalOf { KeyboardFocus() }

/**
 * What is within this is the application's content, or the part of it that is [scope]: while the keyboard is
 * anywhere in it, what is bound in [scope] is heard. Put before what takes the keyboard there (its `focusable`, or
 * the editor itself), which it watches. Told to [focus], the window's. What goes while it has the keyboard, or is the
 * content no longer, has lost it: Compose says so to whatever watched.
 */
@Composable
fun Modifier.heardAs(
	scope: Scope.Content,
	focus: KeyboardFocus = LocalKeyboardFocus.current,
): Modifier {
	val part = remember { Any() }

	return onFocusChanged {
		focus.content(
			part,
			if (it.hasFocus)
				scope
			else
				null,
		)
	}
}

/**
 * What is within this is a text field that is not the content (a search's, a name's): while the keyboard is in it, a
 * key that types is its own, and the window's actions are heard only for chords no text field types. Put before the
 * field, which it watches. Told to [focus], the window's.
 */
@Composable
fun Modifier.typedIn(focus: KeyboardFocus = LocalKeyboardFocus.current): Modifier {
	val part = remember { Any() }

	return onFocusChanged { focus.field(part, it.hasFocus) }
}

/**
 * [content], hearing the keys and the mouse's buttons as [bindings] bind them: [onAction] is told what each chord
 * pressed does, where the keyboard is as it is pressed, and says whether it did anything; where it did not, whatever
 * else the chord does there is tried, and then the chord is left to whatever has the keyboard. While a window of the
 * application's own is open over the rest ([modal]), only what is bound in it is heard.
 *
 * Within, the bindings are [LocalBindings], for a menu or a tooltip to say an action's chord; and where the keyboard
 * is, is [LocalKeyboardFocus] ([focus]), which the content and the text fields tell of ([heardAs], [typedIn]).
 *
 * The keys are heard from the moment this is drawn, and whatever becomes of what had the keyboard: this has the
 * keyboard itself whenever nothing within has ([keyboardHome]). It is for a whole window, one to a window.
 */
@Composable
fun HearingKeys(
	bindings: Bindings,
	modifier: Modifier = Modifier,
	modal: Scope.Modal? = null,
	focus: KeyboardFocus = remember { KeyboardFocus() },
	onAction: (action: Bindable, chord: Chord) -> Boolean,
	content: @Composable BoxScope.() -> Unit,
) {
	CompositionLocalProvider(
		LocalBindings provides bindings,
		LocalKeyboardFocus provides focus,
	) {
		Box(
			modifier.keyboardHome().hearing(bindings, focus, modal, onAction),
			content = content,
		)
	}
}

/**
 * What is within this, hearing the keys and the mouse's buttons as [bindings] bind them, the keyboard being where
 * [focus] says: as [HearingKeys] does, for a window that provides the bindings and the keyboard's place itself (a
 * popup's, whose keys the window behind it is not told of). The keys reach it only while the keyboard is within:
 * a popup gives its own content the keyboard as it opens, or is put after [keyboardHome].
 */
@Composable
fun Modifier.hearing(
	bindings: Bindings,
	focus: KeyboardFocus,
	modal: Scope.Modal? = null,
	onAction: (action: Bindable, chord: Chord) -> Boolean,
): Modifier {
	val act by rememberUpdatedState(onAction)
	val bound by rememberUpdatedState(bindings)
	val open by rememberUpdatedState(modal)
	val taken = remember { Taken() }

	/** Each of [actions] tried in turn for [chord], until one has something to do: whether any had. */
	fun done(actions: List<Bindable>, chord: Chord): Boolean = actions.any { act(it, chord) }

	// The mouse's buttons, bound as the keys are.
	return mouseChords { chord -> done(bound.heard(chord, focus.place, open), chord) }
		.onPreviewKeyEvent { key ->
			shortcut(key, taken) { chord -> done(bound.before(chord, focus.place, open), chord) }
		}.onKeyEvent { key ->
			afterwards(key, taken) { chord -> done(bound.after(chord, focus.place, open), chord) }
		}
}

/**
 * Whether the key last pressed was taken as a binding: the character it types, told of after the press and apart from
 * it, is then the chord's, and goes nowhere.
 */
private class Taken {
	var last: Boolean = false
}

/**
 * The actions heard before the control the keyboard is on sees the key ([heard]: a window's, bound to chords no text
 * field types), so they work wherever the keyboard is.
 */
private fun shortcut(key: KeyEvent, taken: Taken, heard: (Chord) -> Boolean): Boolean {
	// A chord with Ctrl (or Command) types its character as well, after it (Ctrl+2 types a "2"), which a text field
	// would take as typing: it is the chord's, and goes nowhere. Ctrl with Alt is AltGr on many keyboards, which types
	// for real. So does a plain key's, where the key was taken for what it is bound to (a letter, pressed where no
	// text is typed): what it did may have put the keyboard in a field, which is not typed into by the same press.
	if (key.type == KeyEventType.Unknown)
		return key.utf16CodePoint >= ' '.code &&
			(
				taken.last ||
					((key.isCtrlPressed || key.isPrimaryPressed) && !key.isAltPressed)
			)

	val chord = Chord.of(key) ?: return false

	// The key let go: whatever is typed next is not its.
	if (key.type != KeyEventType.KeyDown) {
		taken.last = false

		return false
	}

	taken.last = heard(chord)

	return taken.last
}

/**
 * The actions left to the window by whatever has the keyboard, which sees them first ([heard]): Escape (a field leaves
 * what it is doing first), and undo and redo, except in a text field, whose own typing they undo; and a window's bound
 * to a plain key, where no text is typed.
 */
private fun afterwards(key: KeyEvent, taken: Taken, heard: (Chord) -> Boolean): Boolean {
	if (key.type != KeyEventType.KeyDown)
		return false

	val chord = Chord.of(key) ?: return false

	return heard(chord).also {
		if (it)
			taken.last = true
	}
}

/**
 * [onUsed] told which was used last in what this is on: the keyboard, as a key goes down anywhere in it, or the
 * pointer, as a button goes down. Seen before anything inside sees either, and left for it. The ring that shows where
 * the keyboard is, is drawn only when the keyboard was used last, as a browser draws its focus ring only for the
 * keyboard (`:focus-visible`); whoever draws it is told here.
 */
@Composable
fun Modifier.usedBy(onUsed: (keyboard: Boolean) -> Unit): Modifier {
	val latest by rememberUpdatedState(onUsed)

	return onPreviewKeyEvent {
		if (it.type == KeyEventType.KeyDown)
			latest(true)

		false
	}.pointerInput(Unit) {
		awaitPointerEventScope {
			while (true) {
				if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press)
					latest(false)
			}
		}
	}
}
