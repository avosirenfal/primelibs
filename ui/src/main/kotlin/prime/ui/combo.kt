package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import prime.window.WindowLocals

/*
 * A combo box: a field that shows what is chosen, and a list that opens under it, as a desktop's editable drop-down is.
 * Clicked, it shows every option; typed into, it shows those whose names have what is typed in them, the closest first
 * (a name that is what is typed, then those that begin with it, then those it is in: [Match]), and lit, so that Enter
 * chooses it. Its options come in groups, each set apart from the one before it, under a heading where it has
 * one, and drawn faint where they are there to be chosen but are not the likely choice. The field keeps the keyboard
 * throughout, and what is typed is the box's own: what is chosen is its caller's.
 */

/**
 * A group of a [ComboBox]'s [options], under [heading] where there is one, drawn [faint] where they can be chosen but
 * are not the likely choice (a terminal that is not installed, say).
 */
@Immutable
data class OptionGroup<T>(
	val options: PersistentList<T>,
	val heading: String? = null,
	val faint: Boolean = false,
)

/**
 * An option as an open list shows it: its [name], its group's look and [heading], and whether it is the [first] of
 * its group shown.
 */
@Immutable
internal data class Listed<T>(
	val option: T,
	val name: String,
	val faint: Boolean,
	val heading: String?,
	val first: Boolean,
)

/**
 * The options of [groups] an open list shows for what is typed ([query]): each group's as [narrowed] leaves them, by
 * the names [terms] gives them, one group after another.
 */
internal fun <T> listedOf(
	groups: List<OptionGroup<T>>,
	query: String,
	label: (T) -> String,
	terms: (T) -> List<String>,
): PersistentList<Listed<T>> =
	groups
		.flatMap { group ->
			narrowed(group.options, query, terms).mapIndexed { index, option ->
				Listed(option, label(option), group.faint, group.heading, index == 0)
			}
		}.toPersistentList()

/** How closely what is typed names an option, the closest first: it is a name of it, begins one, or is in one. */
enum class Match {
	Exact,
	Start,
	Inside,
}

/** How closely [query] names something by [terms] (its names): the closest of them, without case; none, for none. */
fun matchOf(query: String, terms: List<String>): Match? =
	terms
		.mapNotNull { term ->
			when {
				term.equals(query, ignoreCase = true) -> Match.Exact
				term.startsWith(query, ignoreCase = true) -> Match.Start
				term.contains(query, ignoreCase = true) -> Match.Inside
				else -> null
			}
		}.minOrNull()

/**
 * Those of [options] that [query] names by [terms], the closest first ([matchOf]), and in their own order otherwise;
 * every one, where nothing is typed.
 */
fun <T> narrowed(options: List<T>, query: String, terms: (T) -> List<String>): List<T> =
	if (query.isEmpty())
		options
	else
		options
			.mapNotNull { option -> matchOf(query, terms(option))?.let { option to it } }
			.sortedBy { (_, match) -> match }
			.map { (option, _) -> option }

/**
 * One of the options in [groups], each named by [label], chosen by typing into the box or from the list it opens:
 * clicked, the list shows every option; typed into, those whose names have what is typed in them, the closest first
 * in each group ([narrowed]). An option's names are its label, and whatever else [terms] says it is called (a filter
 * of files, its extensions). Up and Down go through the list, Enter chooses the one lit, and Escape, or the keyboard
 * leaving, puts the box back as it was: nothing but an option is ever chosen. The field is tagged [tag], and each
 * option `option:` and its name.
 */
@Composable
fun <T> ComboBox(
	groups: PersistentList<OptionGroup<T>>,
	chosen: T,
	label: (T) -> String,
	modifier: Modifier = Modifier,
	tag: String = "combo",
	hint: String = "Search",
	terms: (T) -> List<String> = { listOf(label(it)) },
	onChoose: (T) -> Unit,
) {
	// What is typed, while something is: the box shows what is chosen otherwise.
	var typed by remember { mutableStateOf<String?>(null) }
	var open by remember { mutableStateOf(false) }
	var width by remember { mutableIntStateOf(0) }
	val query = typed?.trim().orEmpty()

	val shown = listedOf(groups, query, label, terms)

	var lit by remember { mutableIntStateOf(0) }
	// Clicked, or chosen from, the box's text is selected, so that what is typed next starts afresh.
	var reselect by remember { mutableIntStateOf(0) }

	// Opened, the list lights what is chosen; narrowed, the first that is left.
	LaunchedEffect(open, query) {
		lit =
			if (query.isEmpty())
				shown.indexOfFirst { it.option == chosen }.coerceAtLeast(0)
			else
				0
	}

	fun close() {
		typed = null
		open = false
	}

	fun choose(option: T) {
		close()
		reselect++
		if (option != chosen)
			onChoose(option)
	}

	fun key(key: KeyEvent): Boolean {
		if (key.type != KeyEventType.KeyDown)
			return false

		when (key.key) {
			Key.DirectionDown ->
				if (!open)
					open = true
				else
					lit = (lit + 1).coerceAtMost(shown.lastIndex)
			Key.DirectionUp -> lit = (lit - 1).coerceAtLeast(0)
			Key.Enter, Key.NumPadEnter ->
				if (open)
					shown.getOrNull(lit)?.let { choose(it.option) } ?: close()
				else
					return false
			Key.Escape ->
				if (open || typed != null)
					close()
				else
					return false
			else -> return false
		}

		return true
	}

	Box(modifier.onSizeChanged { width = it.width }) {
		Field(
			typed ?: label(chosen),
			{
				typed = it
				open = true
			},
			Modifier
				.fillMaxWidth()
				// A press anywhere on the box opens its list, and the field takes the keyboard as it would.
				.pointerInput(Unit) {
					awaitEachGesture {
						awaitFirstDown(pass = PointerEventPass.Initial)
						open = true
						reselect++
					}
				}.testTag(tag),
			hint = hint,
			trailing = Glyph.ChevronDown,
			reselect = reselect,
			onLeave = ::close,
			onKey = ::key,
		)
		if (open)
			Popup(
				popupPositionProvider = Below,
				onDismissRequest = ::close,
				// The field keeps the keyboard while the list is open: what is typed narrows it.
				properties = PopupProperties(focusable = false),
			) {
				WindowLocals {
					ComboList(
						shown,
						chosen,
						lit,
						with(
							LocalDensity.current,
						) { width.toDp() },
						onHover = {
							lit =
								it
						},
					) {
						choose(it)
					}
				}
			}
	}
}

/** The list an open [ComboBox] shows: [shown], in their groups, the one [lit] lit and the one [chosen] ticked. */
@Composable
private fun <T> ComboList(
	shown: PersistentList<Listed<T>>,
	chosen: T,
	lit: Int,
	width: Dp,
	onHover: (Int) -> Unit,
	onChoose: (T) -> Unit,
) {
	OptionPanel(maxOf(width, 220.dp)) {
		GroupedOptions(shown, lit, ticked = {
			it == chosen
		}, onHover = onHover, onChoose = onChoose)
	}
}

/**
 * What a list of options that opens over the window is drawn in, as a combo box's, a drop-down list's and a pick
 * button's are: a raised surface [width] wide, with a shadow under it, tagged `options`.
 */
@Composable
internal fun OptionPanel(
	width: Dp,
	modifier: Modifier = Modifier,
	spacing: Dp = 0.dp,
	content: @Composable ColumnScope.() -> Unit,
) {
	val palette = LocalPalette.current
	val shape = RoundedCornerShape(Radius.medium)

	Column(
		Modifier
			.width(width)
			.shadow(12.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
			.background(palette.overlay, shape)
			.border(1.dp, palette.border, shape)
			.then(modifier)
			.padding(Space.xs)
			.testTag("options"),
		verticalArrangement = Arrangement.spacedBy(spacing),
		content = content,
	)
}

/** The option the pointer last lit: under the pointer, so in sight, and nothing is scrolled to show it. */
@Stable
internal class Pointed {
	var index: Int = -1
}

/**
 * [list] scrolled, whenever which option is [lit] changes (or [narrowed] does), so that the one lit is in sight: where
 * the keyboard lit it, or the list was opened on it. One the pointer lit ([pointed]) is where the pointer is, and a
 * list that scrolled to it would move under the pointer, light another, and scroll again.
 */
@Composable
internal fun LitInSight(
	list: LazyListState,
	lit: Int,
	narrowed: Any? = null,
	pointed: Pointed? = null,
) {
	LaunchedEffect(lit, narrowed) {
		val visible = list.layoutInfo.visibleItemsInfo.map { it.index }

		if (lit != pointed?.index && lit !in visible.drop(1).dropLast(1))
			list.scrollToItem((lit - 2).coerceAtLeast(0))
		pointed?.index = -1
	}
}

/** What an open list says where what is typed names none of its options. */
@Composable
internal fun NoMatches() {
	Text("No matches", style = LocalType.current.muted, modifier = Modifier.padding(Space.s))
}

/**
 * Options [shown] in their groups, ten rows of them in sight and the rest scrolled to: each group after the first set
 * apart by a line, under its heading where it has one; the one [lit] lit, and each ticked as [ticked] says (with no
 * room kept for a tick where it says null: a list nothing in which is the one chosen). Each is tagged what [tag] makes
 * of its name.
 */
@Composable
internal fun <T> GroupedOptions(
	shown: PersistentList<Listed<T>>,
	lit: Int,
	ticked: (T) -> Boolean?,
	tag: (String) -> String = { "option:$it" },
	onHover: (Int) -> Unit,
	onChoose: (T) -> Unit,
) {
	val type = LocalType.current
	val list = rememberLazyListState()

	val pointed = remember { Pointed() }

	LitInSight(list, lit, pointed = pointed)
	if (shown.isEmpty())
		NoMatches()
	LazyScrollArea(Modifier.heightIn(max = type.row * 10), state = list) {
		items(shown.size) { index ->
			val listed = shown[index]

			Column {
				// A group after the first is set apart by a line, and its heading, where it has one.
				if (listed.first && index > 0)
					Divider(Modifier.padding(vertical = Space.xs))
				if (listed.first)
					listed.heading?.let { ListHeading(it) }
				OptionRow(
					listed.name,
					ticked = ticked(listed.option),
					lit = index == lit,
					faint = listed.faint,
					tag = tag(listed.name),
					onHover = {
						pointed.index = index
						onHover(index)
					},
				) { onChoose(listed.option) }
			}
		}
	}
}

/**
 * One option of an open list: its name, [ticked] where it is the one chosen (null where none of the list is, and no
 * room is kept for a tick), lit where the pointer or the arrows are, [faint] where it is not the likely choice.
 */
@Composable
internal fun OptionRow(
	name: String,
	ticked: Boolean?,
	lit: Boolean,
	faint: Boolean = false,
	tag: String = "option:$name",
	wrong: Boolean = false,
	onHover: () -> Unit,
	onClick: () -> Unit,
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val source = remember { MutableInteractionSource() }
	val hovered by source.collectIsHoveredAsState()

	LaunchedEffect(hovered) {
		if (hovered)
			onHover()
	}

	Row(
		Modifier
			.fillMaxWidth()
			.height(type.row)
			.background(
				if (lit) palette.chosen else Color.Transparent,
				RoundedCornerShape(Radius.small),
			).hoverable(source)
			// Chosen without taking the keyboard from the field, which would close a combo box's list first.
			.focusProperties { canFocus = false }
			.clickable(source, indication = null, onClick = onClick)
			.semantics { selected = ticked == true }
			.testTag(tag)
			.padding(horizontal = Space.s),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(Space.s),
	) {
		if (ticked != null)
			Box(Modifier.width(type.icon), contentAlignment = Alignment.Center) {
				if (ticked)
					GlyphIcon(Glyph.Check, palette.accentText, type.icon * 0.8f)
			}
		Text(
			name,
			style =
				type.body.copy(
					color =
						when {
							wrong -> palette.dangerText
							faint -> palette.textFaint
							else -> palette.text
						},
				),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
	}
}
