package prime.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import prime.keys.Bindable
import prime.keys.Bindings
import prime.keys.Chord
import prime.keys.Keyboard
import prime.keys.mouseChords
import prime.ui.Act
import prime.ui.ButtonRow
import prime.ui.Chip
import prime.ui.Glyph
import prime.ui.GlyphIcon
import prime.ui.LocalPalette
import prime.ui.LocalType
import prime.ui.Modal
import prime.ui.Radius
import prime.ui.Space
import prime.ui.Tip

/*
 * The window that binds a key to one action, wherever one is bound apart from the page that binds them all (from a
 * menu's "Bind shortcut…", say). A key pressed in its field, or a mouse button pressed over it, is the key offered;
 * and under it, where the action is heard, the keys it has, and what else has the key offered, which would lose it
 * ("Replaces"). A key the action would be heard nowhere with is said to be, and is not offered. Its keys as they are
 * can be taken away there too. "Apply" keeps what was done; Escape, or "Cancel", leaves it undone. Escape is never
 * offered, since it leaves; nor Tab, which goes on to the buttons.
 */

/**
 * The window that binds a key to [action], one of those [bindings] bind. [onDone] is told the bindings as they are to
 * be, or none, for nothing changed.
 */
@Composable
fun BindLayer(action: Bindable, bindings: Bindings, onDone: (Bindings?) -> Unit) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val keyboard = bindings.keyboard
	// The keys as this window has them: those taken away here gone, the one pressed not yet among them.
	var draft by remember(bindings, action) { mutableStateOf(bindings) }
	var pressed by remember(action) { mutableStateOf<Chord?>(null) }
	val field = remember { FocusRequester() }
	var listening by remember { mutableStateOf(false) }
	val keys = draft.of(action).toPersistentList()
	// The key offered, where the action can be given it and has it not.
	val offered = pressed?.takeIf { action.scope.takes(it) && it !in keys }
	val made = offered?.let { draft.bound(action, keys.size, it) } ?: draft
	val replaced = offered?.let { draft.clashes(action, it) }.orEmpty()

	Modal(
		"Bind shortcut",
		onDismiss = { onDone(null) },
		tag = "bind",
		focus = field,
		buttons = {
			ButtonRow(
				Act("Apply", "bind-apply", made != bindings) { onDone(made) },
				secondary = listOf(Act("Cancel", "bind-cancel") { onDone(null) }).toPersistentList(),
			)
		},
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.s),
		) {
			GlyphIcon(Glyph.Keyboard, palette.textMuted, type.icon)
			Text(
				action.label,
				style = type.strong,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.testTag("bind-label"),
			)
		}
		// The field that hears the key: a key pressed in it, or a mouse button pressed over it.
		Row(
			Modifier
				.fillMaxWidth()
				.height(type.control)
				.background(palette.field, RoundedCornerShape(Radius.medium))
				.border(
					if (listening) 2.dp else 1.dp,
					if (listening)
						palette.focus
					else
						palette.fieldEdge,
					RoundedCornerShape(Radius.medium),
				).focusRequester(field)
				.onFocusChanged { listening = it.isFocused }
				.focusable()
				.onPreviewKeyEvent { key ->
					when {
						// Escape leaves, as in any modal; Tab goes on to the buttons.
						key.key == Key.Escape || key.key == Key.Tab -> false
						key.type != KeyEventType.KeyDown -> true
						else -> true.also { Chord.of(key)?.let { pressed = it } }
					}
				}.mouseChords(action.held) { pressed = it }
				.testTag("bind-field")
				.padding(horizontal = Space.m),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.s),
		) {
			GlyphIcon(Glyph.Keyboard, palette.textMuted, type.icon * 0.9f)
			Text(
				pressed?.said(keyboard) ?: "Press keys or a mouse button",
				style =
					if (pressed == null)
						type.body.copy(color = palette.textFaint)
					else
						type.strong,
				maxLines = 1,
				modifier = Modifier.testTag("bind-pressed"),
			)
		}
		Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
			Line("Works", null) {
				Text(
					action.where ?: "anywhere",
					style = type.body,
					modifier = Modifier.testTag("bind-where"),
				)
			}
			Line("Current", null) {
				Keys(keys, keyboard, onRemove = { removed ->
					draft = draft.unbound(action, draft.of(action).indexOf(removed))
				})
			}
			pressed?.let { chord ->
				when {
					chord in keys ->
						Line("", null) {
							Text(
								"Already bound",
								style = type.muted,
								modifier = Modifier.testTag("bind-already"),
							)
						}
					!action.scope.takes(chord) ->
						Line("", null) {
							Text(
								refusalOf(action.scope, chord, keyboard),
								style = type.body.copy(color = palette.dangerText),
								modifier = Modifier.testTag("bind-refused"),
							)
						}
				}
			}
			if (replaced.isNotEmpty())
				Line("Replaces", "Loses this shortcut") {
					Column(Modifier.testTag("bind-clash:Replaces")) {
						for (other in replaced)
							Text(
								listOfNotNull(other.label, other.where).joinToString(" · "),
								style = type.body.copy(color = palette.dangerText),
								maxLines = 2,
								overflow = TextOverflow.Ellipsis,
							)
					}
				}
		}
		LaunchedEffect(Unit) { field.requestFocus() }
	}
}

/** How wide the labels down the side of the window that binds a key are. */
private val LABEL = 112.dp

/** One line of what the window says: [label] (and its [tip]) down the side, and [value] beside it. */
@Composable
private fun Line(label: String, tip: String?, value: @Composable RowScope.() -> Unit) {
	val type = LocalType.current

	Row(
		verticalAlignment = Alignment.Top,
		horizontalArrangement = Arrangement.spacedBy(Space.m),
	) {
		Row(Modifier.width(LABEL)) {
			val text = @Composable { Text(label, style = type.muted, maxLines = 1) }

			tip?.let { Tip(it) { text() } } ?: text()
		}
		value()
	}
}

/** The keys bound as they are, as [keyboard] names them: each on a cap, taken away by its ×; or none. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowScope.Keys(
	keys: PersistentList<Chord>,
	keyboard: Keyboard,
	onRemove: (Chord) -> Unit,
) {
	val type = LocalType.current

	if (keys.isEmpty())
		Text("None", style = type.muted, modifier = Modifier.testTag("bind-none"))
	else
		FlowRow(
			Modifier.weight(1f),
			horizontalArrangement = Arrangement.spacedBy(Space.xs),
			verticalArrangement = Arrangement.spacedBy(Space.xs),
		) {
			for (key in keys) {
				val said = key.said(keyboard)

				Chip(
					said,
					Modifier.testTag("bind-key:$said"),
					removeTag = "bind-remove:$said",
					onRemove = { onRemove(key) },
				) {}
			}
		}
}
