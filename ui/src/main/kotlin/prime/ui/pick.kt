package prime.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import prime.window.WindowLocals
import kotlinx.collections.immutable.PersistentList

/*
 * A button to pick one of many by: pressed, a list of them opens under it, with a field over it that has the keyboard
 * at once, and what is typed there narrows the list, as a combo box's is narrowed (combo.kt). Nothing is chosen in it
 * beforehand, and nothing stays chosen: what is picked is told, and the list closes (a model added to those kept, an
 * action to a menu).
 */

/** How wide the list a [PickButton] opens is, at least: wide enough for a model's whole name. */
private val PICK_WIDTH = 360.dp

/**
 * A button, [label] on it after [glyph], that opens a list of the options in [groups] under it, each named by [name],
 * in their groups under their headings, to pick one from: what is typed into the field over the list narrows it to
 * the options whose names ([terms]) have it in them, the closest first in each group ([narrowed]); Up and Down go
 * through them, and Enter picks the one lit, as a click picks any. Picking tells [onPick] and closes the list;
 * Escape, or a click outside, closes it with nothing picked. With nothing to pick from, the button cannot be pressed.
 * The button is tagged [tag], the field [tag]`-search`, and each option [tag]`-option:` and its name.
 */
@Composable
fun <T> PickButton(
	label: String,
	groups: PersistentList<OptionGroup<T>>,
	name: (T) -> String,
	modifier: Modifier = Modifier,
	tag: String = "pick",
	hint: String = "Search",
	glyph: Glyph? = Glyph.Plus,
	emphasis: Emphasis = Emphasis.Secondary,
	terms: (T) -> List<String> = { listOf(name(it)) },
	onPick: (T) -> Unit,
) {
	var open by remember { mutableStateOf(false) }
	var width by remember { mutableIntStateOf(0) }

	Box(modifier) {
		PushButton(
			label,
			emphasis,
			enabled = groups.any { it.options.isNotEmpty() },
			Modifier.onSizeChanged { width = it.width }.testTag(tag),
			glyph = glyph,
		) { open = true }
		if (open)
			Popup(
				popupPositionProvider = Below,
				onDismissRequest = { open = false },
				// The list takes the keyboard, for its field.
				properties = PopupProperties(focusable = true),
			) {
				WindowLocals {
					PickList(
						groups,
						name,
						terms,
						tag,
						hint,
						maxOf(with(LocalDensity.current) { width.toDp() }, PICK_WIDTH),
						onClose = { open = false },
					) {
						open = false
						onPick(it)
					}
				}
			}
	}
}

/** The list a [PickButton] opens: the field that narrows it, which has the keyboard, over the options it leaves. */
@Composable
private fun <T> PickList(
	groups: PersistentList<OptionGroup<T>>,
	name: (T) -> String,
	terms: (T) -> List<String>,
	tag: String,
	hint: String,
	width: Dp,
	onClose: () -> Unit,
	onPick: (T) -> Unit,
) {
	val focus = remember { FocusRequester() }
	var typed by remember { mutableStateOf("") }
	val shown = listedOf(groups, typed.trim(), name, terms)
	// Narrowed, the list lights the first that is left: the closest.
	var lit by remember(typed) { mutableIntStateOf(0) }

	LaunchedEffect(Unit) { focus.requestFocus() }

	fun key(key: KeyEvent): Boolean {
		if (key.type != KeyEventType.KeyDown)
			return false

		when (key.key) {
			Key.DirectionDown -> lit = (lit + 1).coerceAtMost(shown.lastIndex)
			Key.DirectionUp -> lit = (lit - 1).coerceAtLeast(0)
			Key.Enter, Key.NumPadEnter -> shown.getOrNull(lit)?.let { onPick(it.option) }
			Key.Escape -> onClose()
			else -> return false
		}

		return true
	}

	OptionPanel(width, spacing = Space.xs) {
		Field(
			typed,
			{ typed = it },
			Modifier.fillMaxWidth().testTag("$tag-search"),
			hint = hint,
			leading = Glyph.Search,
			focus = focus,
			onKey = ::key,
		)
		GroupedOptions(
			shown,
			lit,
			ticked = { null },
			tag = { "$tag-option:$it" },
			onHover = { lit = it },
			onChoose = onPick,
		)
	}
}
