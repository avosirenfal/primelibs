package prime.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentSet

/*
 * A roster: a list of things the user keeps (models, the services that serve them), as a preferences page shows one.
 * A field narrows it and the caller's buttons add to it, over a card of its rows, each with its name, what is said of
 * it, a pencil that opens it to be changed and a cross that deletes it. Rows are chosen as a desktop's are (a click,
 * Ctrl and a click, Shift and a click, the arrows), deleted together, and dragged into order, alone or together; where
 * they are in groups, each group is under a heading that folds it away.
 *
 * The list is its caller's: a roster keeps only how it is looked at (what is typed into its field, which rows are
 * chosen, which groups are folded, what it is asking leave to delete), and every change to the list is told whole.
 */

/**
 * Which rows of a list are chosen, each known by its key: the [keys] chosen; the [anchor], which a range chosen by
 * Shift is reckoned from; and the [lead], the row last clicked or gone to, which the arrows go on from. Every way of
 * choosing is told the keys of the rows [shown], in their order, since a range, and a step, are among those.
 */
@Immutable
data class Chosen<K : Any>(
	val keys: PersistentSet<K> = persistentSetOf(),
	val anchor: K? = null,
	val lead: K? = null,
) {
	val size: Int get() = keys.size

	fun isEmpty(): Boolean = keys.isEmpty()

	operator fun contains(key: K): Boolean = key in keys

	/** [key] chosen, and nothing else. */
	fun only(key: K): Chosen<K> = Chosen(persistentSetOf(key), key, key)

	/** Every one of [shown] chosen. */
	fun all(shown: List<K>): Chosen<K> =
		Chosen(shown.toPersistentSet(), shown.firstOrNull(), shown.lastOrNull())

	/**
	 * [key] clicked: it is chosen alone; with [ctrl], chosen as well, or no longer; with [shift], every row from the
	 * anchor to it is chosen instead of what was (as well as what was, with [ctrl] too), the anchor staying where it
	 * is, so that the range is made longer or shorter by the next such click.
	 */
	fun clicked(
		key: K,
		shown: List<K>,
		ctrl: Boolean = false,
		shift: Boolean = false,
	): Chosen<K> {
		val from = shown.indexOf(anchor)
		val to = shown.indexOf(key)

		return when {
			shift && from >= 0 && to >= 0 -> {
				val range = shown.subList(minOf(from, to), maxOf(from, to) + 1)

				copy(
					keys =
						(
							if (ctrl)
								keys + range
							else
								range
						).toPersistentSet(),
					lead = key,
				)
			}
			ctrl && !shift ->
				Chosen(
					if (key in keys)
						keys.removing(key)
					else
						keys.adding(key),
					key,
					key,
				)
			else -> only(key)
		}
	}

	/**
	 * The row [by] rows after the lead (before it, where negative) chosen alone, or, with [shift], every row from the
	 * anchor to it: the first row, or going up the last, where there is no lead to go on from.
	 */
	fun stepped(by: Int, shown: List<K>, shift: Boolean = false): Chosen<K> {
		val from = shown.indexOf(lead)

		val to =
			when {
				from >= 0 -> (from + by).coerceIn(shown.indices)
				by > 0 -> 0
				else -> shown.lastIndex
			}

		return shown.getOrNull(to)?.let { clicked(it, shown, shift = shift) } ?: this
	}

	/** What is left chosen where only [present] are still there to be: what is chosen after a deletion. */
	fun among(present: Set<K>): Chosen<K> =
		Chosen(
			keys.filter { it in present }.toPersistentSet(),
			anchor?.takeIf { it in present },
			lead?.takeIf { it in present },
		)

	/** The keys chosen, in the order [shown] has them. */
	fun ordered(shown: List<K>): List<K> = shown.filter { it in keys }
}

/** A group of a roster's rows under its [title]: the rows that are under no heading where that is empty. */
@Immutable
internal data class Band<T>(
	val title: String,
	val rows: PersistentList<T>,
)

/**
 * Those of [items] that [query] names by [terms], in their order (every one, where nothing is typed), in the groups
 * [group] puts them in: the group with no heading first, then each in the order of its first item among [items],
 * found or not, so that narrowing never reorders the groups; a group nothing is found in is left out. With no
 * [group], they are one group under no heading.
 */
internal fun <T> bandsOf(
	items: List<T>,
	query: String,
	terms: (T) -> List<String>,
	group: ((T) -> String)?,
): PersistentList<Band<T>> =
	items
		.groupBy { group?.invoke(it).orEmpty() }
		.map { (title, rows) ->
			Band(
				title,
				rows
					.filter { query.isEmpty() || matchOf(query, terms(it)) != null }
					.toPersistentList(),
			)
		}.filter { it.rows.isNotEmpty() }
		.sortedBy { it.title.isNotEmpty() }
		.toPersistentList()

/**
 * How a roster is looked at, which is all it keeps: what is typed into its [filter], which rows are [chosen], which
 * groups are [folded] away, and the rows it is asking leave to delete ([doomed]: none, while it asks nothing).
 */
@Immutable
private data class Looking(
	val filter: String = "",
	val chosen: Chosen<Any> = Chosen(),
	val folded: PersistentSet<String> = persistentSetOf(),
	val doomed: PersistentList<Any> = persistentListOf(),
)

/** What a row's context menu asks for: [Edit], the row it opened over changed; [Delete], the rows of those keys gone. */
private sealed interface Asked<out T> {
	data class Edit<T>(
		val item: T,
	) : Asked<T>

	data class Delete(
		val keys: PersistentList<Any>,
	) : Asked<Nothing>
}

/**
 * [items], each told apart by its [key], as a list the user keeps: a field that narrows it to the rows whose [terms]
 * have what is typed in them, with whatever [actions] draws after it (the buttons that add to the list); a line that
 * says how many there are (of [one] or [many] of them), and what can be done with those chosen; and a card of the
 * rows, scrolled within it, which fills what height the roster is given, so the roster is given one (a weight in a
 * column, say).
 *
 * A row shows its [glyph], its [label], a small [pill] after it, and its [detail] under it; a pencil, which is
 * [onEdit], as a double click is, and Enter; and a cross, which deletes it, once a modal has asked, or at once with
 * Shift held. Rows are chosen by a click (Ctrl and a click one more or fewer, Shift and a click a range) and by the
 * arrows, all of them by Ctrl+A and none by Escape; the cross of one of several chosen deletes them all, as Delete
 * and "Delete selected" do, and the right button's menu offers the same. A row dragged is moved, with every other row
 * chosen where it is; rows hidden by the field keep their places ([movedAmong]). Every change to the list is told
 * whole to [onChange].
 *
 * Where [group] is given, rows are under the headings it names, each group where its first item is in [items] and
 * those with an empty heading first, under none; a heading clicked folds its group away. A row is dragged within its
 * group only.
 *
 * Tags: the field [tag]`-filter`, the card [tag]`-list`, each row [tag]`:` and its label, its pencil
 * [tag]`-edit:` and its cross [tag]`-delete:` and its label, a heading [tag]`-group:` and its title, the count
 * [tag]`-count`, "Delete selected" [tag]`-delete-selected`, "Clear selection" [tag]`-clear-selection`, and the modal
 * that asks [tag]`-confirm`, with its buttons [tag]`-confirm-yes` and [tag]`-confirm-no`.
 */
@Composable
fun <T> Roster(
	items: PersistentList<T>,
	key: (T) -> Any,
	label: (T) -> String,
	onEdit: (T) -> Unit,
	onChange: (PersistentList<T>) -> Unit,
	modifier: Modifier = Modifier,
	tag: String = "roster",
	one: String = "item",
	many: String = "items",
	detail: (T) -> String? = { null },
	pill: (T) -> String? = { null },
	group: ((T) -> String)? = null,
	terms: (T) -> List<String> = { listOfNotNull(label(it), detail(it)) },
	glyph: Glyph? = null,
	actions: @Composable RowScope.() -> Unit = {},
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	var looking by remember { mutableStateOf(Looking()) }
	val bands = bandsOf(items, looking.filter.trim(), terms, group)
	val found = bands.sumOf { it.rows.size }
	// The rows in sight, which are those there are to choose: one hidden is never deleted unseen.
	val shown = bands.filterNot { it.title in looking.folded }.flatMap { it.rows }.map(key)
	val chosen = looking.chosen.among(shown.toSet())
	val doomed = items.filter { key(it) in looking.doomed }
	val menus = rememberContextMenus<Asked<T>>()
	val scroll = rememberScrollState()
	val focus = remember { FocusRequester() }
	val source = remember { MutableInteractionSource() }

	fun counted(count: Int): String = "$count ${if (count == 1) one else many}"

	fun choose(chosen: Chosen<Any>) {
		looking = looking.copy(chosen = chosen)
	}

	fun itemOf(itsKey: Any): T? = items.firstOrNull { key(it) == itsKey }

	fun delete(keys: Collection<Any>) {
		val gone = keys.toSet()

		looking =
			looking.copy(
				chosen = chosen.among(shown.toSet() - gone),
				doomed = persistentListOf(),
			)
		onChange(items.filterNot { key(it) in gone }.toPersistentList())
	}

	/** The rows of [keys] deleted: [atOnce], or once the modal that asks has been answered. */
	fun ask(keys: List<Any>, atOnce: Boolean = false) {
		if (atOnce)
			delete(keys)
		else
			looking = looking.copy(doomed = keys.toPersistentList())
	}

	/** What the cross of the row of [itsKey] deletes: every row chosen, where it is one of several; else it alone. */
	fun doomedBy(itsKey: Any): List<Any> =
		if (itsKey in chosen && chosen.size > 1)
			chosen.ordered(shown)
		else
			listOf(itsKey)

	fun keyed(event: KeyEvent): Boolean {
		if (event.type != KeyEventType.KeyDown)
			return false

		when (event.key) {
			Key.Delete, Key.Backspace ->
				if (chosen.isEmpty())
					return false
				else
					ask(chosen.ordered(shown), atOnce = event.isShiftPressed)
			Key.Enter, Key.NumPadEnter ->
				chosen.keys
					.singleOrNull()
					?.let(::itemOf)
					?.let(onEdit) ?: return false
			Key.A ->
				if (event.isPrimaryPressed)
					choose(chosen.all(shown))
				else
					return false
			Key.Escape ->
				if (chosen.isEmpty())
					return false
				else
					choose(Chosen())
			Key.DirectionDown -> choose(chosen.stepped(1, shown, event.isShiftPressed))
			Key.DirectionUp -> choose(chosen.stepped(-1, shown, event.isShiftPressed))
			else -> return false
		}

		return true
	}

	Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s)) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.s),
		) {
			Field(
				looking.filter,
				{ looking = looking.copy(filter = it) },
				Modifier.weight(1f).testTag("$tag-filter"),
				hint = "Filter",
				leading = Glyph.Search,
				onClear = { looking = looking.copy(filter = "") },
			)
			actions()
		}
		// As tall with nothing chosen as with its buttons, so that choosing a row moves none.
		Row(
			Modifier.heightIn(min = type.control),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Space.s),
		) {
			Text(
				if (found < items.size)
					"$found of ${counted(items.size)} shown"
				else
					counted(items.size),
				style = type.muted,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f).testTag("$tag-count"),
			)
			if (!chosen.isEmpty()) {
				Text(
					"${chosen.size} selected",
					style = type.muted,
					maxLines = 1,
					modifier = Modifier.testTag("$tag-selected"),
				)
				PushButton(
					"Delete selected",
					Emphasis.Quiet,
					enabled = true,
					Modifier.testTag("$tag-delete-selected"),
				) { ask(chosen.ordered(shown)) }
				PushButton(
					"Clear selection",
					Emphasis.Quiet,
					enabled = true,
					Modifier.testTag("$tag-clear-selection"),
				) { choose(Chosen()) }
			}
		}
		Card(
			Modifier
				.weight(1f)
				.ring(source.felt().ringed, palette.focus, Radius.large)
				// A press anywhere in the list brings the keyboard to it, for Delete and the arrows.
				.pointerInput(Unit) {
					awaitPointerEventScope {
						while (true)
							if (awaitPointerEvent(PointerEventPass.Initial).type ==
								PointerEventType.Press
							)
								focus.requestFocus()
					}
				}.onKeyEvent(::keyed)
				.focusRequester(focus)
				.focusable(interactionSource = source)
				.testTag("$tag-list"),
		) {
			if (bands.isEmpty())
				EmptyState(
					glyph?.takeIf { items.isEmpty() } ?: Glyph.Search,
					if (items.isEmpty())
						"No $many"
					else
						"No matching $many",
					null,
					Modifier.fillMaxSize(),
				)
			else
				ScrollArea(
					Modifier.fillMaxSize(),
					scroll,
					PaddingValues(Space.xs),
					tag = "$tag-scrollbar",
				) {
					bands.forEach { band ->
						key(band.title) {
							val folded = band.title in looking.folded
							val top = remember { Top() }

							if (band.title.isNotEmpty())
								Heading(
									band.title,
									band.rows.size,
									folded,
									Modifier.testTag("$tag-group:${band.title}"),
								) {
									looking =
										looking.copy(
											folded =
												if (folded)
													looking.folded.removing(band.title)
												else
													looking.folded.adding(band.title),
										)
								}
							if (!folded)
								ReorderableColumn(
									band.rows,
									key,
									Moving.Several,
									// Moved among the rows of its group in sight: the rest keep their places.
									onMove = {
										onChange(
											items.movedAmong(band.rows, key, it).toPersistentList(),
										)
									},
									Modifier.onPlaced { top.y = it.positionInParent().y },
									scroll = scroll,
									choosing =
										Choosing(chosen.keys) { clicked, click ->
											choose(
												chosen.clicked(clicked, shown, click.primary, click.shift),
											)
											if (click.count == 2 && !click.primary && !click.shift)
												itemOf(clicked)?.let(onEdit)
										},
									above = { top.y },
								) { item, grip ->
									val itsKey = key(item)
									val name = label(item)

									Entry(
										name,
										detail(item),
										pill(item),
										glyph,
										grip.lit,
										lead = itsKey == chosen.lead,
										tag,
										grip.entry.contextMenu(
											menus,
											opening = {
												if (itsKey !in chosen)
													choose(chosen.only(itsKey))
											},
										) {
											val keys = doomedBy(itsKey)

											menu<Asked<T>> {
												item("Edit", Asked.Edit(item))
												item(
													if (keys.size > 1)
														"Delete ${counted(keys.size)}"
													else
														"Delete",
													Asked.Delete(keys.toPersistentList()),
												)
											}
										},
										onEdit = { onEdit(item) },
										onDelete = { atOnce -> ask(doomedBy(itsKey), atOnce) },
									)
								}
						}
					}
				}
		}
	}
	ContextMenuHost(menus) { asked ->
		when (asked) {
			is Asked.Edit -> onEdit(asked.item)
			is Asked.Delete -> ask(asked.keys)
		}
	}
	if (doomed.isNotEmpty()) {
		val yes = remember { FocusRequester() }

		fun cancel() {
			looking = looking.copy(doomed = persistentListOf())
		}

		Modal(
			doomed.singleOrNull()?.let { "Delete ${label(it)}?" }
				?: "Delete ${counted(doomed.size)}?",
			::cancel,
			width = ModalWidth.Small,
			tag = "$tag-confirm",
			focus = yes,
			buttons = {
				ButtonRow(
					Act("Delete", "$tag-confirm-yes", focus = yes) { delete(doomed.map(key)) },
					secondary = persistentListOf(Act("Cancel", "$tag-confirm-no", onClick = ::cancel)),
					danger = true,
				)
			},
		) {
			// Which they are, where there are several: what the count stands for.
			if (doomed.size > 1)
				Text(
					doomed.joinToString(", ", transform = label),
					style = type.muted,
					maxLines = 3,
					overflow = TextOverflow.Ellipsis,
				)
		}
	}
}

/** How far down what scrolls a group's rows begin, kept as they are placed, for a drag near an edge to scroll by. */
private class Top {
	var y = 0f
}

/** Whether Shift was held as the pointer last did anything over what this is kept for: at a click, as it was made. */
private class ShiftHeld {
	var now = false
}

/**
 * One row of a roster: its [glyph], its [label] with its [pill] after it, its [detail] under them, and at its end the
 * pencil that changes it and the cross that deletes it, told whether Shift was held (at once, then). The row [lit] is
 * chosen, or dragged; the one the arrows last went to ([lead]) is scrolled into sight.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Entry(
	label: String,
	detail: String?,
	pill: String?,
	glyph: Glyph?,
	lit: Boolean,
	lead: Boolean,
	tag: String,
	modifier: Modifier,
	onEdit: () -> Unit,
	onDelete: (atOnce: Boolean) -> Unit,
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()
	val sight = remember { BringIntoViewRequester() }
	val shift = remember { ShiftHeld() }

	if (lead)
		LaunchedEffect(Unit) { sight.bringIntoView() }

	Row(
		Modifier
			.fillMaxWidth()
			.bringIntoViewRequester(sight)
			.then(modifier)
			.heightIn(min = type.row * 1.6f)
			.background(
				when {
					lit -> palette.chosen
					hovered -> palette.hover
					else -> Color.Transparent
				},
				RoundedCornerShape(Radius.medium),
			).hoverable(source)
			.testTag("$tag:$label")
			.padding(horizontal = Space.s, vertical = Space.xs),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.m),
	) {
		glyph?.let {
			GlyphIcon(
				it,
				if (lit)
					palette.accentText
				else
					palette.textMuted,
				type.icon,
			)
		}
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xxs)) {
			Row(
				verticalAlignment = Alignment.CenterVertically,
				horizontalArrangement = Arrangement.spacedBy(Space.s),
			) {
				Text(
					label,
					style = type.body,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
					modifier = Modifier.weight(1f, fill = false),
				)
				pill?.let { Pill(it) }
			}
			detail?.let {
				Text(it, style = type.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
		Row {
			ToolButton(
				Glyph.Edit,
				"Edit",
				enabled = true,
				Modifier.testTag("$tag-edit:$label"),
				onClick = onEdit,
			)
			ToolButton(
				Glyph.Close,
				"Delete",
				enabled = true,
				Modifier
					.testTag("$tag-delete:$label")
					// Seen before the button takes its click, so that the click knows what was held.
					.pointerInput(shift) {
						awaitPointerEventScope {
							while (true)
								shift.now =
									awaitPointerEvent(PointerEventPass.Initial)
										.keyboardModifiers
										.isShiftPressed
						}
					},
			) { onDelete(shift.now) }
		}
	}
}

/** A group's name over its rows, with how many there are: clicked, they fold away, or come back. */
@Composable
private fun Heading(
	title: String,
	count: Int,
	folded: Boolean,
	modifier: Modifier,
	onFold: () -> Unit,
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()

	Row(
		Modifier
			.fillMaxWidth()
			.padding(top = Space.s)
			.background(
				if (hovered) palette.hover else Color.Transparent,
				RoundedCornerShape(Radius.medium),
			).hoverable(source)
			// The keyboard stays in the list, whose keys are for its rows.
			.focusProperties { canFocus = false }
			.clickable(source, indication = null, onClick = onFold)
			.then(modifier)
			.padding(horizontal = Space.s, vertical = Space.s),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s),
	) {
		GlyphIcon(
			if (folded) Glyph.Chevron else Glyph.ChevronDown,
			palette.textMuted,
			type.icon * 0.7f,
		)
		Text(title, style = type.strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
		Text("$count", style = type.muted)
	}
}

/** A small label after a row's name: what kind it is, where it comes from. */
@Composable
private fun Pill(text: String) {
	val palette = LocalPalette.current
	val shape = RoundedCornerShape(Radius.small)

	Text(
		text,
		style = LocalType.current.muted,
		maxLines = 1,
		modifier =
			Modifier
				.border(1.dp, palette.textMuted.copy(alpha = 0.45f), shape)
				.padding(horizontal = Space.xs + Space.xxs),
	)
}
