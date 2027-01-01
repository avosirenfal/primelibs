package prime.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.collections.immutable.PersistentList
import kotlinx.coroutines.delay
import prime.decoration.Decorations
import prime.decoration.Look
import prime.decoration.Styled
import prime.decoration.Underline
import prime.decoration.decorations
import prime.text.Change
import prime.text.Rope
import prime.text.Selection
import prime.text.Selections
import prime.ui.LocalMotion
import prime.ui.LocalPalette
import prime.ui.LocalType
import prime.ui.Radius
import prime.ui.ScrollbarBelow
import prime.ui.ScrollbarBeside
import prime.ui.Space
import prime.ui.wheelScrolled
import prime.values.Handle
import prime.values.Value
import prime.window.LocalNativeWindow

/*
 * The text editor: a composable that shows a text and says what the user did to it.
 *
 * The text is its caller's. The editor shows the text it is given and reports each change the user makes to it
 * ([EditorEvent.Replaced]); its caller makes the same change to its own text and gives that back. What the editor
 * keeps for itself is what is not the text: where the caret is, what is selected, how far it is scrolled. So
 * anything may change the text (a paste, an undo, a model writing), by giving the editor another.
 *
 * The text is a rope (prime.text), which is changed anywhere, and compared with the one it was made from, in
 * the time it takes to find the place: a text of a million lines, or of one line of thirty megabytes, is typed
 * into and scrolled through as a short one is, since no more of it is ever laid out than is in sight (pieces.kt,
 * view.kt).
 *
 * Every place is a number of UTF-16 code units from the text's start. A line ends with a line feed alone: the text
 * given holds no carriage return and no half of a surrogate pair, and neither does anything the editor reports.
 *
 * The editor touches no clipboard and keeps no history: copying, cutting, pasting, undoing and redoing are reported
 * as what the user asked for, and are its caller's to do.
 *
 * There is one caret, unless its caller asks for more ([EditorOptions.multiple]): then several ranges may be
 * selected at once ([Selections]), each with a caret, and what is typed, rubbed out and moved is so at every one.
 * A caller that asked for none of this is told nothing it was not told before.
 *
 * For example, a caller that keeps the text and does nothing else:
 *
 * ```kotlin
 * var text by remember { mutableStateOf(Rope.EMPTY) }
 * val editor = rememberEditorController()
 *
 * Editor(
 *     text,
 *     onEvent = { event ->
 *         when (event) {
 *             is EditorEvent.Replaced -> text = text.replaced(event.from, event.until, event.text)
 *             is EditorEvent.Paste -> {
 *                 val pasted = normalized(clipboard())
 *                 text = text.replaced(event.selection.from, event.selection.until, pasted)
 *                 editor.select(Selection(event.selection.from + pasted.length))
 *             }
 *             else -> Unit
 *         }
 *     },
 *     controller = editor,
 * )
 * ```
 */

/** How an editor shows its text. */
@Immutable
data class EditorOptions(
	/** Whether a line wider than the editor goes on in a row below; otherwise it is one row, scrolled sideways. */
	val wrap: Boolean = true,
	/** Whether each line's number is shown beside it. The marks beside lines show whenever there are any. */
	val lineNumbers: Boolean = false,
	/** How many spaces wide a tab's stops are apart: a tab reaches the next of them. */
	val tabWidth: Int = 4,
	/** Whether the line the caret is in has a faint band behind it. */
	val currentLine: Boolean = false,
	/**
	 * Whether room is kept beside the lines for their marks while no line has one: where marks come and go as the
	 * text is typed (what was changed since it was saved), the text does not move aside for the first of them.
	 */
	val markRoom: Boolean = false,
	/**
	 * Whether more than one range may be selected at once, each with a caret of its own: what is typed is typed at
	 * every one, and the keys that move a caret or rub out move and rub out at each. Then a press with Alt held
	 * puts a caret beside those there are, Escape leaves the primary alone, and a caller adds carets and selects
	 * through [EditorController]; and what is done in several places at once is told as [EditorEvent.Edited].
	 */
	val multiple: Boolean = false,
	/** How the caret is drawn. */
	val caret: CaretShape = CaretShape.Bar,
)

/** How a caret is drawn: what a way of editing by keys shows which of its modes it is in by. */
enum class CaretShape {
	/** A bar between two characters: what is typed goes there. */
	Bar,

	/**
	 * A block on the character after the caret, which is read through it: a space wide, where there is none. Of a
	 * range selected forwards it is on the last character selected, as the ways of editing that draw a block have
	 * it: what is selected there takes in the character the caret is on.
	 */
	Block,

	/** A line under the character a block would be on. */
	Underline,
}

/** Where down what is seen a line of the text is brought to. */
enum class Edge {
	Top,
	Centre,
	Bottom,
}

/** What the text is scrolled by. */
enum class Extent {
	/** A row. */
	Row,

	/** Half of the rows that are in sight. */
	HalfPage,

	/** The rows that are in sight, less one that stays. */
	Page,
}

/** A scrolling a caller asks of an editor ([EditorController.scroll]). The caret stays where it is in the text. */
@Value
sealed interface Scroll {
	/** [line] of the text, the first being 0, brought [to] the top, the middle or the foot of what is seen. */
	data class Line(
		val line: Int,
		val to: Edge,
	) : Scroll

	/** The text moved up by [count] of [of], so that what is further down it is seen: down, where less than none. */
	data class By(
		val count: Int,
		val of: Extent,
	) : Scroll
}

/** What the user did in the editor, for its caller to act on. */
@Value
sealed interface EditorEvent {
	/**
	 * The user changed the text: what was from [from] to [until] is now [text], and the editor already shows it
	 * so, with [selection] as it is after. The caller makes the same change and gives the editor the text that comes
	 * of it; if it gives another (the change refused, or what was typed made into something else), the editor
	 * shows that.
	 *
	 * [joined] says the change goes on from the one reported before it, and is undone with it: a letter typed after
	 * a letter, or a character rubbed out after another, where the caret was left, with no pause.
	 */
	data class Replaced(
		val from: Long,
		val until: Long,
		val text: String,
		val joined: Boolean,
		val selection: Selection,
	) : EditorEvent

	/**
	 * The user changed the text in several places at once, having a caret in each: [changes] are changes to the
	 * text as it was before any of them, in its order ([prime.text.changed] makes them), and the editor already
	 * shows them made, with [selections] as they are after. It is answered as [Replaced] is, and [joined] says of
	 * all of it what it says there. Told only where there may be several ranges ([EditorOptions.multiple]), and
	 * then of every change that leaves several, though it changed the text at one of them alone (the others had
	 * nothing before them to rub out); a change that leaves one caret is [Replaced] there too.
	 */
	data class Edited(
		val changes: PersistentList<Change>,
		val joined: Boolean,
		val selections: Selections,
	) : EditorEvent

	/** The user asked to copy what is selected ([selections]; [selection] of them the primary). Nothing has been done. */
	data class Copy(
		val selections: Selections,
	) : EditorEvent {
		constructor(selection: Selection) : this(Selections.of(selection))

		val selection: Selection get() = selections.primary
	}

	/** The user asked to cut what is selected. Nothing has been done: the text is as it was. */
	data class Cut(
		val selections: Selections,
	) : EditorEvent {
		constructor(selection: Selection) : this(Selections.of(selection))

		val selection: Selection get() = selections.primary
	}

	/** The user asked to paste over what is selected. Nothing has been done. */
	data class Paste(
		val selections: Selections,
	) : EditorEvent {
		constructor(selection: Selection) : this(Selections.of(selection))

		val selection: Selection get() = selections.primary
	}

	/** The user asked to undo. */
	data object Undo : EditorEvent

	/** The user asked to redo. */
	data object Redo : EditorEvent

	/**
	 * The caret, or what is selected, is now [selections] ([selection] of them the primary, and all of them where
	 * there is one caret), and the text did not change with it (a change says where the caret is itself). Told once
	 * for however many moves were made in one frame, by the keys or by the pointer, and also when the editor itself
	 * moved the caret: to keep it in a text its caller changed, or to the end of another document. Not told of what
	 * its caller asked for ([EditorController.select]): so a caller that takes every key for itself ([Editor]'s
	 * `onKey`) is told here of what the pointer selected, and of nothing else.
	 */
	data class Selected(
		val selections: Selections,
	) : EditorEvent {
		constructor(selection: Selection) : this(Selections.of(selection))

		val selection: Selection get() = selections.primary
	}
}

/**
 * What a caller asks of an editor that is not the text: where the caret is, and for it to be elsewhere, for a place
 * to be scrolled to, for the keyboard. It is the same one for as long as the editor is shown.
 */
@Handle
class EditorController {
	/**
	 * What is selected now, in the text the editor shows: one range, a caret alone where nothing is selected, or
	 * several where there may be ([EditorOptions.multiple]). After [select], what was asked for.
	 */
	var selections: Selections by mutableStateOf(Selections.of(Selection(0)))
		internal set

	/** The primary of what is selected now: all of it, where there is one caret. */
	val selection: Selection get() = selections.primary

	/** What was asked for since the editor last looked. Whoever draws the editor takes them ([taken]). */
	private var selecting: Selections? = null
	private var editing: List<Change>? = null
	private var revealing: Long? = null
	private var lining: Int? = null
	private var focusing = false

	/** Counted up with each thing asked, so that the editor, which reads it as it is drawn, is drawn again. */
	internal var asked: Int by mutableIntStateOf(0)
		private set

	/**
	 * The caret put at [selection]'s head, with what is between its ends selected, and scrolled to. The places are
	 * of the text the editor is next given: a caller that changes the text and says where the caret goes in what it
	 * changed it to does both at once, in either order.
	 */
	fun select(selection: Selection) = select(Selections.of(selection))

	/**
	 * [selections] selected, the primary scrolled to, as [select] selects one: the primary alone, where there may
	 * be one range only.
	 */
	fun select(selections: Selections) {
		selecting = selections
		this.selections = selections
		asked++
	}

	/**
	 * The caller says what it made of the text: the text the editor is next given is the one it shows with
	 * [changes] made to it ([prime.text.changed]: changes to the text as it is, in its order), and [selections] are
	 * selected in it. The caller still gives that text, as it gives any; said so, what is drawn onto the text is
	 * carried over each change by itself, however far apart they are. It is how a way of editing that takes the
	 * keys for itself does what a command does to many places as one thing. Where the text given is not what the
	 * changes make, it is taken as any other text is.
	 */
	fun edit(changes: List<Change>, selections: Selections) {
		editing = changes
		select(selections)
	}

	/**
	 * [offset] of the text scrolled to, where it is not in sight: to a third of the way down what is seen, with
	 * what comes before it above. The caret stays where it is. The place is of the text the editor is next given.
	 */
	fun reveal(offset: Long) {
		revealing = offset
		lining = null
		asked++
	}

	/** The start of [line], the first being 0, scrolled to as [reveal] scrolls to a place. */
	fun revealLine(line: Int) {
		lining = line
		revealing = null
		asked++
	}

	/** The editor's own doings, for as long as it is shown: what is asked of it at once is asked of these. */
	internal var shown: Editing? by mutableStateOf(null)

	/**
	 * Where [offset] of the text is drawn, in the editor's own pixels: the height of its row, at the place.
	 * Nothing where it is not in sight, or no editor is shown. Read by what is composed or drawn, it is read
	 * again when the text is scrolled or changed: what is shown at the caret (a list of what could be written
	 * there) is placed by this.
	 */
	fun box(offset: Long): Rect? =
		shown?.view?.let { view ->
			if (view.height > 0f)
				view.box(Caret(offset.coerceIn(0, view.text.length)))
			else
				null
		}

	/**
	 * The lines of the text that are in sight, the first being 0: those seen whole, or the one seen in part where
	 * none is. Nothing where no editor is shown. It is of the text as it is scrolled now, and so also straight
	 * after [scroll].
	 */
	val visible: IntRange? get() = shown?.view?.inSight()

	/**
	 * The text scrolled as [scroll] says, at once: whether there was an editor to scroll. The caret is left where
	 * it is in the text, in sight or not.
	 */
	fun scroll(scroll: Scroll): Boolean {
		val view = shown?.view ?: return false

		when (scroll) {
			is Scroll.Line -> view.bring(scroll.line, scroll.to)
			is Scroll.By -> view.paged(scroll.count, scroll.of)
		}

		return true
	}

	/**
	 * A caret added a row under every caret there is ([below]), or over it, where there may be several
	 * ([EditorOptions.multiple]) and an editor is shown: what a key bound to it does.
	 */
	fun addCaret(below: Boolean) {
		shown?.addRow(below)
	}

	/**
	 * What is selected found where it next is in the text and selected too, each time this is asked one more;
	 * where nothing is selected, the word at the caret first. Where there may be several ranges
	 * ([EditorOptions.multiple]) and an editor is shown: what a key bound to it does.
	 */
	fun selectNext() {
		shown?.selectNext()
	}

	/** The keyboard given to the editor. */
	fun focus() {
		focusing = true
		asked++
	}

	/**
	 * What has been asked for since this was last called, each once: for whatever draws the editor, which is drawn
	 * again when anything more is asked ([asked] is read here for that).
	 */
	internal fun taken(): Asked {
		asked

		return Asked(selecting, editing, revealing, lining, focusing).also {
			selecting = null
			editing = null
			revealing = null
			lining = null
			focusing = false
		}
	}

	/**
	 * What a caller asked for: [select] selected, the text it gives said to be made by [edit], [reveal] or [line]
	 * scrolled to, the keyboard taken ([focus]).
	 */
	internal class Asked(
		val select: Selections?,
		val edit: List<Change>?,
		val reveal: Long?,
		val line: Int?,
		val focus: Boolean,
	)
}

/** An editor's controller, kept for as long as what calls this is shown. */
@Composable
fun rememberEditorController(): EditorController = remember { EditorController() }

/** The text an editor shows, and all it is doing, for a test to read: said of the editor's node. */
internal val EditorText = SemanticsPropertyKey<() -> Rope>("EditorText")
internal val EditorDoings = SemanticsPropertyKey<Editing>("EditorDoings")

/** How long the caret is lit, and then not, while nothing is typed. */
private const val BLINK_MILLIS = 530L

/**
 * An editor showing [text], which is its caller's: what the user does is told to [onEvent], and the text shown
 * changes when another is given.
 *
 * Given the text it already shows (the one that comes of a change it reported), nothing happens. Given any other,
 * it shows that one, scrolled where it was, the caret where [EditorController.select] put it or else kept in place
 * in the text around it; no [EditorEvent.Replaced] is told for it. Which it is given is found by looking at the
 * two, which reads only what they do not share: a text that grows at its end many times a second costs nothing
 * for what of it was already there.
 *
 * A change reported is answered in [onEvent] itself, as a text field's is: the text the editor is composed with next
 * is taken for the answer, and if it is still the text from before the change, the change was refused and is undone.
 * So the answer is to be where what is composed reads it by the time [onEvent] returns (a state written there), and
 * not come a moment later, as what is collected from a flow does: the editor is composed again for its own caret,
 * and would take the text from before the change, given it once more, for a refusal.
 *
 * [session] says which document the text is. While it is the same, another text is the same document changed.
 * When it changes, the text is another document: the caret goes to its end (or where [EditorController.select] put
 * it) and is scrolled to, and nothing typed before joins what is typed next. A session that changes as the answer
 * to a change the editor reported, with the text that comes of that change, is the same text carried on elsewhere
 * (a copy made to be edited): the caret and the scrolling stay.
 *
 * [decorations] are drawn onto the text: colours and weights, what is painted behind stretches and under them,
 * notes said when the pointer rests on a stretch, hints set between characters, and marks beside lines. They are
 * usually made for a text a little older than the one shown (they say which); the editor carries them over the
 * changes made since, so what colours a text need not keep up with what is typed.
 *
 * [options] say whether lines are wrapped, numbered, and how far a tab reaches. [style] is the text's: any font,
 * of one width or not; its size is how the text is zoomed. Not [enabled], it shows its text and takes neither the
 * keyboard nor the pointer. [onKey] sees each key before the editor does, and says whether it took it: the editor
 * then does nothing with it, nor types what it would have typed. One that takes them all leaves the editor to show
 * the text and to be pointed at, and does all else itself: a way of editing by keys, which then says what is
 * selected ([EditorController.select]), what it made of the text ([EditorController.edit]), how the caret is drawn
 * ([EditorOptions.caret]) and where the text is scrolled to ([EditorController.scroll]).
 *
 * With [fit], it is as tall as its text is in the width it has, and is part of whatever it is in: it has no ground
 * of its own and scrolls nothing, the wheel being left to what is around it. That lays the whole text out, so it is
 * for a text short enough to be read whole.
 *
 * A right click puts the caret where it is, unless that is in what is selected, takes the keyboard, and is left
 * for [modifier] to open a menu on. The wheel with Ctrl held is left for whatever zooms. Where there is an
 * [onFollow], a click with Ctrl held (Command, on a Mac) puts the caret there and tells it where: what a text whose
 * places lead somewhere does with it. Which places do is the caller's to say: [onAim] is told the place of the
 * character the pointer is over while that modifier is held, each time it is another, and null once it is over
 * none or the modifier is let go; and [link], the stretch the caller then finds to lead somewhere, is drawn
 * underlined in the accent, with a hand for a pointer over it.
 */
@Composable
fun Editor(
	text: Rope,
	onEvent: (EditorEvent) -> Unit,
	modifier: Modifier = Modifier,
	controller: EditorController = rememberEditorController(),
	session: String = "",
	decorations: Decorations = Decorations.None,
	options: EditorOptions = EditorOptions(),
	style: TextStyle = LocalType.current.mono,
	enabled: Boolean = true,
	onKey: (KeyEvent) -> Boolean = { false },
	onFollow: ((offset: Long) -> Unit)? = null,
	onAim: ((offset: Long?) -> Unit)? = null,
	link: LongRange? = null,
	fit: Boolean = false,
) {
	val following by rememberUpdatedState(onFollow)
	val aiming by rememberUpdatedState(onAim)
	val palette = LocalPalette.current
	val density = LocalDensity.current
	val resolver = LocalFontFamilyResolver.current
	val locales = LocalLocaleList.current
	val mono = LocalType.current.mono.fontFamily
	val motion = LocalMotion.current

	val setting =
		remember(style, palette, options.tabWidth, mono, density, resolver, locales) {
			Setting(
				style,
				palette.text,
				palette.textMuted,
				palette.textFaint,
				options.tabWidth,
				mono,
				density,
				resolver,
				locales,
			)
		}

	val tones = remember(palette) { Tones(palette) }
	val editing = remember(controller) { Editing(text, session, controller) }
	val view = editing.view
	val keys = remember(editing) { Keys(editing) }
	val aim = remember(view) { Aim() }
	// Whether a bar has the pointer, which is then the bar's wherever it is dragged to.
	val bars = remember { MutableInteractionSource() }
	val barred by bars.collectIsPressedAsState()

	// The caller's decorations, and over them the stretch that leads somewhere, as a link is written.
	val drawn =
		remember(decorations, link, palette.accentText) {
			decorations +
				decorations(
					styled =
						listOfNotNull(
							link?.let {
								Styled(
									it.first,
									it.last + 1,
									Look(
										color = palette.accentText,
										underline = Underline(color = palette.accentText),
									),
								)
							},
						),
				)
		}

	val requester = remember { FocusRequester() }
	// How tall the text was last found to be, where the editor is as tall as its text.
	val fitted = remember(view) { Fitted() }
	var focused by remember { mutableStateOf(false) }
	val shown = focused && enabled && LocalWindowInfo.current.isWindowFocused
	// Whether there are marks beside any lines: looked for once for each set of decorations given.
	val marked =
		remember(decorations) { decorations.marks(0, EVERY_LINE).isNotEmpty() } ||
			options.markRoom

	DisposableEffect(controller, editing) {
		controller.shown = editing
		onDispose { controller.shown = null }
	}

	editing.onEvent = onEvent
	editing.time = LocalEditorTime.current
	keys.onKey = onKey

	// The caret is lit while it has just moved or typed, and then blinks, where anything moves for its own sake.
	// What is kept is the stir it was last put out for: it is lit again the moment it is stirred, as the key is
	// heard and before anything is composed, which is when it is first painted again (sight.kt).
	var out by remember { mutableStateOf<Int?>(null) }

	LaunchedEffect(editing.stirred, shown, motion) {
		out = null
		if (shown && motion)
			while (true) {
				delay(BLINK_MILLIS)
				out = if (out == null) editing.stirred else null
			}
	}

	/** The carets, where they are painted now: none, while they are out. */
	fun carets(): List<Caret> =
		when {
			!shown || out == editing.stirred -> emptyList()
			options.caret == CaretShape.Bar -> editing.carets
			// A block or a line is on a character: of a range selected forwards, the last of it.
			else ->
				editing.selections.ranges.map {
					Caret(
						if (it.head > it.anchor)
							it.head - 1
						else
							it.head,
					)
				}
		}

	// What was last painted, and where in the window: what a key changed of it is drawn ahead of the frame.
	val window = LocalNativeWindow.current
	val painted = remember(view) { Before() }

	/** What the key just heard changed of what is painted, asked to be drawn ahead of the frame: a few rows, or nothing. */
	fun early() {
		val was = painted.sight ?: return

		val rows =
			was.differing(
				Sight.of(view, editing.selections, carets(), options.caret),
				setting.line * EARLY_ROWS,
			)
				?: return

		val spill = ceil(setting.line * EARLY_SPILL)

		val area =
			Rect(
				painted.within.left,
				painted.at.y + rows.start - spill,
				painted.within.right,
				painted.at.y + rows.endInclusive + spill,
			).intersect(painted.within)

		if (!area.isEmpty)
			window?.ahead(
				IntRect(
					floor(area.left).toInt(),
					floor(area.top).toInt(),
					ceil(area.right).toInt(),
					ceil(area.bottom).toInt(),
				),
			)
	}

	BoxWithConstraints(
		modifier
			.clipToBounds()
			.then(
				if (fit)
					Modifier
				else
					Modifier.background(tones.surface),
			).semantics {
				this[EditorText] = { editing.rope }
				this[EditorDoings] = editing
			}.then(
				if (fit)
					Modifier
				else
					Modifier.wheelScrolled(
						view.down,
						with(density) { setting.line.toDp() },
						across = view.sideways,
					),
			).then(
				if (enabled)
					Modifier
						.pointerHoverIcon(
							when {
								barred -> PointerIcon.Default
								link != null && aim.at?.let { it in link } == true -> PointerIcon.Hand
								else -> PointerIcon.Text
							},
						).rested(view)
						.aimed(view, aim) { aiming }
						.pointed(editing, { following }) { requester.requestFocus() }
						.onFocusChanged {
							focused = it.isFocused
							if (!it.isFocused)
								keys.forgotten()
						}.focusRequester(requester)
						.onKeyEvent { event ->
							keys.heard(event).also { heard ->
								if (heard)
									early()
							}
						}.focusable()
				else
					Modifier,
			),
	) {
		// As large as it is let be; where it is let be any size, as large as a page of a book.
		val width =
			if (constraints.hasBoundedWidth)
				constraints.maxWidth
			else
				(setting.advance * UNBOUNDED_COLUMNS).roundToInt().coerceAtLeast(constraints.minWidth)

		val room =
			when {
				fit -> fitted.height
				constraints.hasBoundedHeight -> constraints.maxHeight
				else ->
					(setting.line * UNBOUNDED_ROWS).roundToInt().coerceAtLeast(constraints.minHeight)
			}

		// The room, and then the caller's text and what it asked, taken in before anything is made of the text.
		view.snug = fit
		view.room(setting, options, marked, width.toFloat(), room.toFloat())
		editing.multiple = options.multiple
		editing.given(text, session, drawn)

		// As tall as the text is found to be, now that it is the caller's: the room is that, where it was not.
		val height =
			if (fit)
				ceil(view.whole()).toInt().also {
					if (it != room) {
						fitted.height = it
						view.room(setting, options, marked, width.toFloat(), it.toFloat())
					}
				}
			else
				room

		// Read as this is composed, so that it is composed again, and the caller told, when the caret moves.
		controller.selections

		val tall by remember(view) { derivedStateOf { view.tall } }
		val wide by remember(view) { derivedStateOf { view.wide } }
		val gutter by remember(view) { derivedStateOf { view.frame().gutter } }

		Box(
			Modifier
				.layout { measurable, _ ->
					val placed = measurable.measure(Constraints.fixed(width, height))

					layout(placed.width, placed.height) { placed.place(0, 0) }
				}.onGloballyPositioned {
					painted.at = it.positionInWindow()
					painted.within = it.boundsInWindow()
				}.drawBehind {
					view.seen

					val carets = carets()

					if (window != null)
						painted.sight = Sight.of(view, editing.selections, carets, options.caret)
					editor(view, tones, editing.selections, carets, options.caret)
				},
		) {
			if (tall)
				ScrollbarBeside(view.beside, Modifier.matchParentSize(), presses = bars)
			// The bar across is the text's, which the gutter is not part of.
			if (wide)
				ScrollbarBelow(
					view.below,
					Modifier.matchParentSize().padding(start = with(density) { gutter.toDp() }),
					presses = bars,
				)
			view.tip?.let { (said, at) -> Tip(said.text, at) }
		}

		// The keyboard asked for through the controller, taken; and what the caret came to this frame, told once.
		SideEffect {
			if (editing.focusing) {
				editing.focusing = false
				if (enabled)
					requester.requestFocus()
			}
			editing.flush()
		}
	}
}

/**
 * What an editor last painted ([sight]), where in its window it is ([at]), and how much of the window it is seen in
 * ([within]), in the window's pixels: kept between one painting and the next key.
 */
private class Before {
	var sight: Sight? = null
	var at = Offset.Zero
	var within = Rect.Zero
}

/** How many rows a key may have changed and still have them drawn ahead of the frame; more is left to the frame. */
private const val EARLY_ROWS = 8

/** How far above and below the rows that changed is drawn with them, in heights of a row: what hangs out of a row. */
private const val EARLY_SPILL = 0.25f

/** How tall an editor as tall as its text was last found to be, in pixels: kept between one drawing and the next. */
private class Fitted {
	var height = 0
}

/** More lines than any text has, and few enough to be counted on from. */
private const val EVERY_LINE = Int.MAX_VALUE / 4

/** How large an editor is where nothing says: so many characters wide, and so many rows high. */
private const val UNBOUNDED_COLUMNS = 80
private const val UNBOUNDED_ROWS = 24

/** [text] said beside the pointer, which is [at] in what it is said of: in the look of every tip (prime.ui). */
@Composable
private fun Tip(text: String, at: Offset) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val shape = RoundedCornerShape(Radius.medium)
	val below = with(LocalDensity.current) { TIP_BELOW.roundToPx() }

	Popup(
		popupPositionProvider =
			remember(at, below) {
				object : PopupPositionProvider {
					override fun calculatePosition(
						anchorBounds: IntRect,
						windowSize: IntSize,
						layoutDirection: LayoutDirection,
						popupContentSize: IntSize,
					): IntOffset {
						val x = anchorBounds.left + at.x.roundToInt()
						val y = anchorBounds.top + at.y.roundToInt() + below

						return IntOffset(
							x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
							// Above the pointer, where there is no room below it.
							if (y + popupContentSize.height > windowSize.height)
								(y - 2 * below - popupContentSize.height).coerceAtLeast(0)
							else
								y,
						)
					}
				}
			},
	) {
		BasicText(
			text,
			Modifier
				.testTag(TIP_TAG)
				.widthIn(max = 360.dp)
				.shadow(6.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
				.background(palette.overlay, shape)
				.border(1.dp, palette.border, shape)
				.padding(horizontal = Space.s, vertical = Space.xs),
			style = type.muted.copy(color = palette.text),
		)
	}
}

internal const val TIP_TAG = "editor tip"
private val TIP_BELOW = 20.dp
