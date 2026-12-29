package prime.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import prime.keys.typedIn
import prime.ui.Card
import prime.ui.Chip
import prime.ui.Divider
import prime.ui.Field
import prime.ui.Glyph
import prime.ui.GlyphIcon
import prime.ui.LazyScrollArea
import prime.ui.LocalPalette
import prime.ui.LocalType
import prime.ui.Radius
import prime.ui.Space
import prime.ui.Tip
import prime.ui.ToolButton
import prime.window.WindowLocals

/*
 * What every list of keys to bind is made of, whatever is bound in it: the bar over it that narrows it (words typed,
 * what was found by pressing keys, chips that show only some of it, and the button that finds by pressing), the
 * list itself in its card, a group's heading, a row (a mark where it is changed, its name, what it is bound to, and
 * what puts it back), and the window keys are pressed into. The page that rebinds an application's chords is made of
 * these (bindingspage.kt); so is whatever else an application binds that is not a chord to an action (a sequence of
 * keys to a command of a way of editing), so that every such list looks and is used alike.
 */

/**
 * The bar over a list of keys: the field its rows are narrowed by ([words], changed through [onWords], with [hint]
 * in it while it is empty; [filter] is how the keyboard is put in it), then [chips] (what was found, and what shows
 * only some rows), and the button that finds by keys pressed ([onFind]; lit while [finding]), with [finder] under it
 * while that is open.
 */
@Composable
fun KeysBar(
	words: String,
	onWords: (String) -> Unit,
	hint: String,
	filter: FocusRequester,
	finding: Boolean,
	onFind: () -> Unit,
	findTip: String = "Find by shortcut",
	chips: @Composable RowScope.() -> Unit = {},
	finder: @Composable () -> Unit = {},
) {
	Row(
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s),
	) {
		Field(
			words,
			onWords,
			Modifier.weight(1f).typedIn().testTag("bindings-filter"),
			hint = hint,
			leading = Glyph.Search,
			focus = filter,
		)
		chips()
		Box {
			ToolButton(
				Glyph.FindKey,
				findTip,
				enabled = true,
				Modifier.testTag("find-by-key"),
				selected = finding,
				onClick = onFind,
			)
			finder()
		}
	}
}

/**
 * A chip of a [KeysBar] that shows only some of the list's rows while it is [on]: how many there are and what they
 * are ([text]: "3 changed"), clicked to show only those, and again to show all.
 */
@Composable
fun FilterChip(text: String, tag: String, on: Boolean, onClick: () -> Unit) =
	Chip(text, Modifier.testTag(tag), strong = on, onClick = onClick)

/**
 * The list of keys, in its card, filling what room is left under the bar: [content] is its groups and rows, and
 * [empty] is said in their place where it is given (nothing matches what the list is narrowed by).
 */
@Composable
fun ColumnScope.KeyList(
	empty: String? = null,
	tag: String = "bindings",
	content: LazyListScope.() -> Unit,
) {
	val type = LocalType.current
	val list = rememberLazyListState()

	Card(Modifier.weight(1f)) {
		LazyScrollArea(
			Modifier.fillMaxSize(),
			state = list,
			padding = PaddingValues(horizontal = Space.xs, vertical = Space.xs),
			tag = tag,
			scrollbarTag = "$tag-scrollbar",
		) {
			content()
			if (empty != null)
				item(key = "none") {
					Text(
						empty,
						style = type.muted,
						modifier = Modifier.padding(Space.m).testTag("$tag-none"),
					)
				}
		}
	}
}

/**
 * A group's name ([label]) over its rows, with what is true of them all under it ([note]), and a rule over every
 * group but the [first].
 */
@Composable
fun KeyGroupHeading(label: String, note: String? = null, first: Boolean = false) {
	val type = LocalType.current

	Column(Modifier.fillMaxWidth().testTag("key-group:$label")) {
		if (!first) {
			Spacer(Modifier.height(Space.s))
			Divider()
		}
		Text(
			label,
			style = type.strong,
			maxLines = 1,
			modifier = Modifier.padding(start = Space.s, end = Space.s, top = Space.m),
		)
		note?.let {
			Text(it, style = type.muted, modifier = Modifier.padding(horizontal = Space.s))
		}
		Spacer(Modifier.height(Space.xs))
	}
}

/**
 * One row of a list of keys: a dot where it is [changed] (tagged [changedTag]), its [label], what more there is to
 * say of it under that ([where], faintly, and then [under]), what it is bound to ([content], which is the wider
 * part), and at its end what puts it back ([reset], clicked through [onReset], where it is changed) or, where it is
 * not, where what it has comes from ([idle], with [idleTip] when the pointer rests on it). The row is tinted under
 * the pointer, to be read across, and the room of what is not there is kept, so that every row's parts begin at the
 * same places.
 */
@Composable
fun KeyRow(
	tag: String,
	label: String,
	changed: Boolean,
	modifier: Modifier = Modifier,
	changedTag: String = "",
	where: String? = null,
	reset: String = "Reset",
	resetTag: String = "",
	onReset: () -> Unit = {},
	idle: String? = null,
	idleTip: String? = null,
	labelStyle: TextStyle? = null,
	under: @Composable ColumnScope.() -> Unit = {},
	content: @Composable () -> Unit,
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val hover = remember { MutableInteractionSource() }
	val hovered by hover.collectIsHoveredAsState()

	Row(
		modifier
			.fillMaxWidth()
			.background(
				if (hovered) palette.hover else Color.Transparent,
				RoundedCornerShape(Radius.medium),
			).hoverable(hover)
			.padding(horizontal = Space.s, vertical = Space.xs)
			.testTag(tag),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.m),
	) {
		Row(
			Modifier.weight(0.45f),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.s),
		) {
			Box(
				Modifier
					.size(6.dp)
					.background(
						if (changed)
							palette.accent
						else
							Color.Transparent,
						CircleShape,
					).then(
						if (changed)
							Modifier.testTag(changedTag)
						else
							Modifier,
					),
			)
			Column(Modifier.weight(1f)) {
				Text(
					label,
					style = labelStyle ?: type.body,
					maxLines = 2,
					overflow = TextOverflow.Ellipsis,
				)
				where?.let {
					Text(
						it,
						style = type.muted.copy(color = palette.textFaint),
						maxLines = 2,
						overflow = TextOverflow.Ellipsis,
					)
				}
				under()
			}
		}
		Box(Modifier.weight(0.55f)) { content() }
		// As wide as the widest thing it ever says, whichever it says now.
		Box(contentAlignment = Alignment.CenterEnd) {
			for (word in listOfNotNull(reset, idle))
				Text(
					word,
					style = type.body.copy(color = Color.Transparent),
					maxLines = 1,
					modifier = Modifier.padding(horizontal = Space.xs),
				)
			when {
				changed ->
					Text(
						reset,
						style = type.body.copy(color = palette.accentText),
						maxLines = 1,
						modifier =
							Modifier
								.clickable(onClick = onReset)
								.testTag(resetTag)
								.padding(horizontal = Space.xs),
					)
				idle != null -> {
					val said =
						@Composable {
							Text(
								idle,
								style = type.muted.copy(color = palette.textFaint),
								maxLines = 1,
								modifier = Modifier.padding(horizontal = Space.xs),
							)
						}

					idleTip?.let { Tip(it) { said() } } ?: said()
				}
			}
		}
	}
}

/**
 * Where a window keys are pressed into opens: under what it is opened from, its start at that thing's start (or its
 * end at that thing's end, where [atEnd]); over it where there is no room under; and never past the window's edge.
 */
private class Under(
	private val atEnd: Boolean,
	private val gap: Int,
) : PopupPositionProvider {
	override fun calculatePosition(
		anchorBounds: IntRect,
		windowSize: IntSize,
		layoutDirection: LayoutDirection,
		popupContentSize: IntSize,
	): IntOffset {
		val x =
			if (atEnd)
				anchorBounds.right - popupContentSize.width
			else
				anchorBounds.left

		val below = anchorBounds.bottom + gap
		val y =
			if (below + popupContentSize.height <= windowSize.height)
				below
			else
				anchorBounds.top - gap - popupContentSize.height

		return IntOffset(
			x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
			y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
		)
	}
}

/**
 * A small window over the page that takes the keyboard while it is open, for keys to be pressed into: under what it
 * is put in, its end at that thing's end where [atEnd]; [width] wide; left by a click elsewhere ([onClose]). What
 * closes it by a key is its [content]'s to say ([KeyField]).
 */
@Composable
fun KeyPopup(
	onClose: () -> Unit,
	tag: String,
	atEnd: Boolean = false,
	width: Dp = 360.dp,
	content: @Composable ColumnScope.() -> Unit,
) {
	val palette = LocalPalette.current
	val shape = RoundedCornerShape(Radius.large)
	val gap = with(LocalDensity.current) { Space.xs.roundToPx() }

	Popup(
		popupPositionProvider = remember(atEnd, gap) { Under(atEnd, gap) },
		onDismissRequest = onClose,
		properties = PopupProperties(focusable = true),
	) {
		WindowLocals {
			Column(
				Modifier
					.width(width)
					.shadow(16.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
					.background(palette.overlay, shape)
					.border(1.dp, palette.border, shape)
					.testTag(tag),
				content = content,
			)
		}
	}
}

/**
 * The field of a [KeyPopup] that hears keys: it takes the keyboard as it is shown, and every key pressed while it
 * has it is told to [onKey] and reaches nothing else, but Escape, which is [onClose]. What was pressed so far is
 * [shown], in [style]; nothing yet, where that is null, and [hint] is said instead.
 */
@Composable
fun KeyField(
	shown: String?,
	hint: String,
	onKey: (KeyEvent) -> Unit,
	onClose: () -> Unit,
	modifier: Modifier = Modifier,
	tag: String = "shortcut-field",
	style: TextStyle? = null,
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val keys = remember { FocusRequester() }
	val source = remember { MutableInteractionSource() }

	Row(
		modifier
			.fillMaxWidth()
			.height(type.control)
			.background(palette.field, RoundedCornerShape(Radius.medium))
			.border(2.dp, palette.focus, RoundedCornerShape(Radius.medium))
			.focusRequester(keys)
			.focusable()
			.onPreviewKeyEvent { key ->
				when {
					key.key == Key.Escape ->
						true.also {
							if (key.type == KeyEventType.KeyDown)
								onClose()
						}
					else -> true.also { onKey(key) }
				}
			}.clickable(source, indication = null) { keys.requestFocus() }
			.testTag(tag)
			.padding(horizontal = Space.m),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s),
	) {
		GlyphIcon(Glyph.Keyboard, palette.textMuted, type.icon * 0.9f)
		Text(
			shown ?: hint,
			style =
				if (shown == null)
					type.body.copy(color = palette.textFaint)
				else
					style ?: type.strong,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
	LaunchedEffect(Unit) { keys.requestFocus() }
}

/**
 * The window that finds by keys pressed, as JetBrains' "Find by shortcut": below its button, over the page, taking
 * the keys while it is open. What was pressed is [shown] (nothing yet, where null), each key told to [onKey];
 * Escape, or a click elsewhere, closes it ([onClose]). [below] is what more it says under its field, and [foot] its
 * lower part, set apart.
 */
@Composable
fun KeyFinder(
	title: String,
	shown: String?,
	hint: String,
	onKey: (KeyEvent) -> Unit,
	onClose: () -> Unit,
	style: TextStyle? = null,
	below: @Composable ColumnScope.() -> Unit = {},
	foot: (@Composable () -> Unit)? = null,
) {
	val type = LocalType.current

	KeyPopup(onClose, "find-shortcut", atEnd = true) {
		Column(
			Modifier.padding(Space.l),
			verticalArrangement = Arrangement.spacedBy(Space.m),
		) {
			Text(
				title,
				style = type.title,
				textAlign = TextAlign.Center,
				modifier = Modifier.fillMaxWidth(),
			)
			KeyField(shown, hint, onKey, onClose, style = style)
			below()
		}
		foot?.let {
			Divider()
			it()
		}
	}
}
