package prime.editor

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.awtEventOrNull
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import prime.platform.Os
import prime.text.Selection
import prime.ui.isPrimaryPressed

/*
 * What the keyboard and the pointer do in the editor.
 *
 * A key and what it types come apart. The window tells of a key pressed (which says no character), and then, where
 * the key types something, of each code unit typed, as an event of no type that says only the character: what a
 * layout, a dead key or the Option key made of the keys pressed. A text is typed from those. A key that did something
 * here, or that whoever was asked first took, types nothing; nor does a shortcut's key.
 */

/** Whether this is a Mac, where words are stepped over with Option and shortcuts are made with Command. */
private val MAC = Os.current == Os.MacOS

/** What becomes of what the key last pressed types, when the window tells of it. */
private enum class Typing {
	/** It is typed. */
	Typed,

	/** It is not typed, the key having been a shortcut's, and is left for whoever wants it. */
	Dropped,

	/** It is not typed, the key having been acted on already, and nobody else is to have it. */
	Taken,
}

/** What the keyboard does in [editing]. */
internal class Keys(
	private val editing: Editing,
) {
	/** Who is asked first whether a key is theirs: the composable's. */
	var onKey: (KeyEvent) -> Boolean = { false }

	private var typing = Typing.Typed

	/** The first half of a character of two code units, typed, until its second half is. */
	private var high: Char? = null

	/** Whether the key that makes a third level of the layout's keys (AltGr) is held, as far as can be told. */
	private var right = false
	private var graphed = false

	/** The keyboard went elsewhere: nothing half typed is kept. */
	fun forgotten() {
		typing = Typing.Typed
		high = null
		right = false
		graphed = false
	}

	/** [event] heard: whether it was acted on, and is nobody else's. */
	fun heard(event: KeyEvent): Boolean {
		if (onKey(event)) {
			// What a key taken by another would have typed is not typed.
			if (event.type == KeyEventType.KeyDown)
				typing = Typing.Taken
			if (event.type == KeyEventType.Unknown)
				high = null

			return true
		}

		return when (event.type) {
			KeyEventType.KeyDown -> pressed(event)
			KeyEventType.KeyUp -> {
				if (event.key == Key.AltRight)
					right = false
				else if (!event.key.isModifier)
					typing = Typing.Typed
				false
			}
			else -> typed(event)
		}
	}

	private fun pressed(event: KeyEvent): Boolean {
		if (event.key == Key.AltRight)
			right = true
		if (event.key.isModifier)
			return false

		val alt = event.isAltPressed
		val chord = (event.isCtrlPressed || event.isMetaPressed) && !alt

		graphed = (event.isCtrlPressed && alt) || event.isGraphed
		typing = if (chord) Typing.Dropped else Typing.Typed

		if (done(event)) {
			typing = Typing.Taken

			return true
		}
		// A key made by a test, or by anything else that is not a window: no telling of what it types follows, and
		// it says the character itself.
		if (event.awtEventOrNull == null && !chord && (MAC || !alt) &&
			put(event.utf16CodePoint)
		) {
			typing = Typing.Taken

			return true
		}

		return false
	}

	/** What a key's character does, told of after the key: it is typed, unless the key was a shortcut's or was taken. */
	private fun typed(event: KeyEvent): Boolean {
		if (typing != Typing.Typed) {
			high = null

			return typing == Typing.Taken
		}
		if ((event.isCtrlPressed || event.isMetaPressed) && !event.isAltPressed)
			return false
		// Alt and a key is a menu's, where Option is not what makes a layout's other characters; AltGr is.
		if (event.isAltPressed && !MAC && !(right || graphed || event.isGraphed))
			return false

		return put(event.utf16CodePoint)
	}

	/**
	 * The character, or half of one, [unit] typed: whether it was something to type. A first half waits for its
	 * second, and a half without its other is dropped, so nothing typed is ever half a character.
	 */
	private fun put(unit: Int): Boolean {
		if (unit > Char.MAX_VALUE.code) {
			high = null
			if (!Character.isValidCodePoint(unit))
				return false
			editing.type(String(Character.toChars(unit)))

			return true
		}

		val char = unit.toChar()
		val first = high

		high = null

		return when {
			unit < 0 -> false
			char.isHighSurrogate() -> {
				high = char
				true
			}
			char.isLowSurrogate() -> {
				if (first != null)
					editing.type("$first$char")
				true
			}
			char.isPrintable -> {
				editing.type(char.toString())
				true
			}
			else -> false
		}
	}

	/** What the key of [event] does here, if anything. */
	private fun done(event: KeyEvent): Boolean {
		val key = event.key
		val shift = event.isShiftPressed
		val alt = event.isAltPressed
		val primary = event.isPrimaryPressed
		// The modifier shortcuts are not made with here (Ctrl on a Mac, the Windows key elsewhere): its keys are
		// the system's.
		val foreign = (event.isCtrlPressed || event.isMetaPressed) && !primary
		// What makes an arrow step over a word.
		val word =
			if (MAC)
				alt && !primary
			else
				primary && !alt

		if (foreign || (alt && !MAC))
			return false

		val chosen = editing.selections
		// Neither a shortcut's key nor Option's.
		val bare = !primary && !alt

		when {
			primary && !alt && key == Key.C -> editing.ask(EditorEvent::Copy)
			primary && !alt && key == Key.Insert && !shift -> editing.ask(EditorEvent::Copy)
			primary && !alt && key == Key.X -> editing.ask(EditorEvent::Cut)
			primary && !alt && key == Key.V -> editing.ask(EditorEvent::Paste)
			primary && !alt && key == Key.Z ->
				editing.ask(
					if (shift) EditorEvent.Redo else EditorEvent.Undo,
				)
			primary && !alt && key == Key.Y -> editing.ask(EditorEvent.Redo)
			primary && !alt && key == Key.A ->
				editing.select(Selection(0, editing.rope.length), reveal = false)
			!primary && shift && key == Key.Delete -> editing.ask(EditorEvent::Cut)
			!primary && shift && key == Key.Insert -> editing.ask(EditorEvent::Paste)
			key == Key.DirectionLeft ->
				if (primary && !word)
					editing.edge(end = false, shift)
				else
					editing.step(forward = false, word, shift)
			key == Key.DirectionRight ->
				if (primary && !word)
					editing.edge(end = true, shift)
				else
					editing.step(forward = true, word, shift)
			key == Key.DirectionUp ->
				if (primary)
					editing.edge(end = false, shift, whole = true)
				else
					editing.rows(-1, shift)
			key == Key.DirectionDown ->
				if (primary)
					editing.edge(end = true, shift, whole = true)
				else
					editing.rows(1, shift)
			key == Key.MoveHome -> editing.edge(end = false, shift, whole = primary)
			key == Key.MoveEnd -> editing.edge(end = true, shift, whole = primary)
			key == Key.PageUp && !primary -> editing.rows(-editing.view.page, shift, page = true)
			key == Key.PageDown && !primary -> editing.rows(editing.view.page, shift, page = true)
			key == Key.Backspace -> editing.remove(forward = false, word = word)
			key == Key.Delete -> editing.remove(forward = true, word = word)
			(key == Key.Enter || key == Key.NumPadEnter) && bare -> editing.type("\n")
			key == Key.Tab && bare && !shift -> editing.type("\t")
			// The other carets let go first, and then what the one that is left selects.
			key == Key.Escape && bare && !shift && !chosen.isSingle -> editing.select(chosen.alone)
			key == Key.Escape && bare && !shift && !chosen.primary.isEmpty ->
				editing.select(Selection(chosen.primary.head))
			else -> return false
		}

		return true
	}
}

/** Whether this key only changes what other keys do. */
private val Key.isModifier: Boolean
	get() =
		when (this) {
			Key.ShiftLeft, Key.ShiftRight, Key.CtrlLeft, Key.CtrlRight, Key.AltLeft, Key.AltRight,
			Key.MetaLeft, Key.MetaRight, Key.CapsLock, Key.NumLock, Key.ScrollLock, Key.Function,
			-> true
			else -> false
		}

/** Whether the window says the key that makes a layout's third level was held. */
private val KeyEvent.isGraphed: Boolean
	get() = awtEventOrNull?.isAltGraphDown == true

/** Whether this is a character of a text, and not one that only says what to do. */
private val Char.isPrintable: Boolean
	get() = this >= ' ' && this != '\u007F' && this !in '\u0080'..'\u009F' && this < '\uFFFE'

/** How long between two presses still makes them a double click, and how far apart. */
private const val AGAIN_MILLIS = 400L

/** How far past an edge the pointer is taken to be, at most, for how fast what is selected scrolls after it. */
private const val REACH = 2f

/**
 * What the pointer does in [editing]: a press puts the caret there (with Shift, selects as far as there) and asks for
 * the keyboard with [focus]; a second press at the same place selects the word there, a third the line; dragging
 * selects, by words or lines where it began with one, and scrolls where the pointer is held past an edge. The other
 * button's press puts the caret there, unless it is in what is selected, and is left for whoever opens a menu on it.
 * Where there may be several carets, a press with Alt held puts one there beside those there are, or takes away
 * the one that is there, and dragging on from it selects from the one it put.
 * Where there is something to [follow] from a place in the text, a press with the primary modifier held puts the
 * caret there and follows it, and selects nothing.
 */
internal fun Modifier.pointed(
	editing: Editing,
	follow: () -> ((Long) -> Unit)?,
	focus: () -> Unit,
): Modifier =
	pointerInput(editing) {
		val view = editing.view

		coroutineScope {
			val scope = this
			var presses = 0
			var last = 0L
			var where = Offset.Zero

			awaitEachGesture {
				val down = awaitPress()

				// A press on a bar is the bar's.
				if (view.barred(down.position))
					return@awaitEachGesture

				val buttons = currentEvent.buttons
				val place = view.at(down.position)

				val followed = follow().takeIf { currentEvent.keyboardModifiers.isPrimaryPressed }

				if (buttons.isPrimaryPressed && followed != null) {
					// A press with the primary modifier held follows what is there, where anything can be followed.
					focus()
					editing.move(place)
					down.consume()
					followed(place.offset)
				} else if (buttons.isPrimaryPressed) {
					val again =
						down.uptimeMillis - last <= AGAIN_MILLIS &&
							(down.position - where).getDistance() <= viewConfiguration.touchSlop

					presses =
						if (again)
							presses % 3 + 1
						else
							1
					last = down.uptimeMillis
					where = down.position
					focus()

					// A caret beside the others is put by one press: there is no word of them all to select.
					val beside = editing.multiple && currentEvent.keyboardModifiers.isAltPressed

					if (beside)
						presses = 1

					val grain = Grain.entries[presses - 1]

					down.consume()
					if (beside) {
						// One taken away leaves nothing to drag on from.
						if (!editing.add(place))
							return@awaitEachGesture
					} else if (grain == Grain.Character) {
						editing.move(place, currentEvent.keyboardModifiers.isShiftPressed)
					} else {
						editing.select(editing.grasp(place, grain))
					}

					val grasped = editing.selection
					var held = down.position
					var dragged = presses == 1

					// Held past an edge, the text scrolls under the pointer, faster the further past, and what is
					// selected goes with it: a frame at a time, for as long as it is held there.
					var scrolling: Job? = null

					fun scrolled() {
						if (scrolling?.isActive == true)
							return
						scrolling =
							scope.launch {
								while (true) {
									val across = past(held.x, size.width.toFloat())
									val along = past(held.y, size.height.toFloat())

									if (!dragged || (across == 0f && along == 0f))
										break
									withFrameNanos { }
									view.slide(across * view.setting.line)
									view.scroll(along * view.setting.line)
									editing.reach(grasped, view.at(held), grain)
								}
							}
					}

					try {
						drag(down.id) { change ->
							held = change.position
							// A hand that trembles on its second press does not unselect the word.
							if (!dragged)
								dragged = (held - down.position).getDistance() > viewConfiguration.touchSlop
							if (dragged) {
								editing.reach(grasped, view.at(held), grain)
								editing.reveal()
								scrolled()
							}
							change.consume()
						}
					} finally {
						scrolling?.cancel()
					}
				} else if (buttons.isSecondaryPressed) {
					focus()
					if (editing.selections.ranges.none {
							!it.isEmpty && place.offset in it.from..it.until
						}
					)
						editing.move(place)
				}
			}
		}
	}

/**
 * The next press of any button that nothing has taken. (Compose's own wait for a press hears the first button only,
 * on a desktop.)
 */
private suspend fun AwaitPointerEventScope.awaitPress(): PointerInputChange {
	while (true) {
		val event = awaitPointerEvent()

		if (event.type == PointerEventType.Press && event.changes.none { it.isConsumed })
			return event.changes.first()
	}
}

/** How far [at] is past either end of a stretch [length] long, as a share of a line a frame: none, within it. */
private fun past(at: Float, length: Float): Float =
	when {
		at < 0f -> (at / 24f).coerceAtLeast(-REACH) - 0.25f
		at > length -> ((at - length) / 24f).coerceAtMost(REACH) + 0.25f
		else -> 0f
	}

/**
 * What the pointer is aimed at: the character it is over while the primary modifier is held, which is how a place
 * that leads somewhere is asked for before it is pressed. Kept as what was last heard of the pointer and of the
 * modifier, since either changes without the other.
 */
internal class Aim {
	private var pointer: Offset? = null
	private var held = false

	/** The place aimed at, as it was last told: none, where the modifier is not held or the pointer is on no character. */
	var at: Long? by mutableStateOf(null)
		private set

	/** The pointer is at [pointer] (nowhere over the text, where null), with the primary modifier [held] or not. */
	fun pointed(view: View, pointer: Offset?, held: Boolean, tell: ((Long?) -> Unit)?) {
		this.pointer = pointer
		keyed(view, held, tell)
	}

	/** The primary modifier is [held] or not, with the pointer where it was. */
	fun keyed(view: View, held: Boolean, tell: ((Long?) -> Unit)?) {
		this.held = held

		val now = pointer?.takeIf { held && tell != null }?.let(view::over)

		if (now != at) {
			at = now
			tell?.invoke(now)
		}
	}
}

/** Whether the primary modifier is held once [event] has happened: its own press and release are of itself. */
private fun primaryAfter(event: KeyEvent): Boolean =
	when (event.key) {
		Key.CtrlLeft, Key.CtrlRight ->
			if (MAC)
				event.isPrimaryPressed
			else
				event.type ==
					KeyEventType.KeyDown
		Key.MetaLeft, Key.MetaRight ->
			if (MAC)
				event.type == KeyEventType.KeyDown
			else
				event.isPrimaryPressed
		else -> event.isPrimaryPressed
	}

/**
 * What the pointer aims at ([Aim]) kept as the pointer moves over [view]'s text and as the primary modifier is
 * pressed and let go, and [tell] told each time it is another place, or none.
 */
internal fun Modifier.aimed(
	view: View,
	aim: Aim,
	tell: () -> ((Long?) -> Unit)?,
): Modifier =
	pointerInput(view) {
		awaitPointerEventScope {
			while (true) {
				val event = awaitPointerEvent(PointerEventPass.Main)
				val change = event.changes.first()

				aim.pointed(
					view,
					change.position.takeUnless { event.type == PointerEventType.Exit || change.pressed },
					event.keyboardModifiers.isPrimaryPressed,
					tell(),
				)
			}
		}
	}.onPreviewKeyEvent { event ->
		aim.keyed(view, primaryAfter(event), tell())
		false
	}

/** How long the pointer rests on something before what it has to say is shown. */
private const val REST_MILLIS = 600L

/**
 * What the pointer says by resting: on something of [view]'s text that has something to say (a note, a hint), that
 * is shown once it has rested there a moment, and until it leaves it, or presses, or the wheel turns.
 */
internal fun Modifier.rested(view: View): Modifier =
	pointerInput(view) {
		coroutineScope {
			var waiting: Job? = null
			var over: Said? = null

			awaitPointerEventScope {
				while (true) {
					val event = awaitPointerEvent(PointerEventPass.Main)
					val at = event.changes.first().position

					val said =
						when (event.type) {
							PointerEventType.Move, PointerEventType.Enter ->
								if (event.changes.any { it.pressed })
									null
								else
									view.said(at)
							else -> null
						}

					if (said == over && said == view.tip?.first)
						continue
					if (said != over || said == null) {
						waiting?.cancel()
						view.tip = null
						over = said
						if (said != null)
							waiting =
								launch {
									delay(REST_MILLIS)
									view.tip = said to at
								}
					}
				}
			}
		}
	}
