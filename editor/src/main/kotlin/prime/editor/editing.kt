package prime.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import prime.decoration.Decorations
import prime.decoration.Step
import prime.decoration.through
import prime.text.Change
import prime.text.Rope
import prime.text.Selection
import prime.text.characterAfter
import prime.text.characterAt
import prime.text.characterBefore
import prime.text.wordAfter
import prime.text.wordAt
import prime.text.wordBefore

/*
 * What is done in the editor, and what its caller is told of it: the text it shows, which is the caller's with the
 * user's changes made to it until the caller answers them; the user's typing and rubbing out made changes to that
 * text and reported, each said to go on from the one before or not; the caret's moves reported; and the caller's
 * text, and what it asks through the controller, taken in.
 *
 * The text is a rope, and a rope that is changed is another rope: so the text shown, the text the caller last gave
 * and every text between them are each a value, and which of them the caller gives next is found by looking
 * ([Rope.differing] reads only what the two do not share).
 */

/** The clock a run of typing is timed by: the tests' own, where they give one. */
internal val LocalEditorTime =
	staticCompositionLocalOf<TimeSource.WithComparableMarks> { TimeSource.Monotonic }

/** How long after a change the next still goes on from it. */
private val PAUSE = 700.milliseconds

/** How many of the last changes to the text are kept, for what is drawn onto an older text to be carried over. */
private const val STEPS = 64

/** What a run of changes is made of. */
private enum class Kind {
	Typing,
	Rubbing,
}

/** A run of changes, as its last left it: of [kind], the caret at [caret], made at [at]. */
private class Typed(
	val kind: Kind,
	val caret: Int,
	val at: ComparableTimeMark,
)

/** What a press of the pointer selects, and what dragging on from it selects by. */
internal enum class Grain {
	Character,
	Word,
	Line,
}

/**
 * An editor's doings, for as long as it is shown: the text it shows as [session], what is selected in it, how it
 * is seen ([view]), and what it tells [controller]'s owner.
 */
internal class Editing(
	text: Rope,
	private var session: String,
	private val controller: EditorController,
) {
	/** The text shown: the caller's, and what the user has done to it since. */
	var rope: Rope = text
		private set

	/** Whether the user has changed the text since the caller last gave one. */
	private var awaited = false

	/** What is selected, and whether the caret leans back to the end of the row before ([Caret]). */
	var selection = Selection(text.length)
		private set
	private var leaning = false

	val caret: Caret get() = Caret(selection.head, leaning)

	/** The last changes made to the text, by the user or by the caller, the oldest first. */
	private var history: List<Step> = emptyList()

	/** What the caller has drawn onto the text, and that carried over the changes made since it was made. */
	private var given: Decorations = Decorations.None
	private var carried: List<Step> = history
	var decorations: Decorations = Decorations.None
		private set

	val view = View(this)

	/** Whom to tell, and the clock: the composable's, set as it is drawn. */
	var onEvent: (EditorEvent) -> Unit = {}
	var time: TimeSource.WithComparableMarks = TimeSource.Monotonic

	/** Whether the keyboard was asked for and has not been taken yet: taken by the composable, once it is drawn. */
	var focusing = false

	/** Counted up each time the caret is to be seen again: moved, or typed at. */
	var stirred by mutableIntStateOf(0)
		private set

	/** The run of changes that what is typed or rubbed out next may go on from. */
	private var run: Typed? = null

	/** What the caller was last told is selected, or asked for and got. */
	private var told: Selection? = null

	/** Whether the text has been shown yet: its caret is scrolled to when it first is. */
	private var opened = false

	/** How far across the caret is to be kept as it goes up and down rows: where it was when it began to. */
	private var wanted: Double? = null

	/**
	 * The caller's [text] and [session], what it draws onto the text ([onto]), and what it asked through the
	 * controller since, taken in, as the editor is composed: nothing is told of any of it.
	 */
	fun given(text: Rope, session: String, onto: Decorations) {
		val asked = controller.taken()
		var reveal = !opened

		opened = true
		if (session != this.session) {
			this.session = session
			if (awaited && rope.differing(text) == null) {
				// The change just reported, carried on in another document: the same text, and the same place in it.
				taken(text)
			} else {
				rope = text
				awaited = false
				history = emptyList()
				run = null
				view.opened()
				chosen(Selection(text.length))
				reveal = true
			}
		} else {
			val answering = awaited

			if (taken(text) != null)
				// What was typed made into something else by the caller goes on being typed; anything else the
				// caller did to the text ends what was being typed.
				run =
					run?.takeIf { answering && selection.isEmpty }?.let {
						Typed(it.kind, selection.head, it.at)
					}
		}
		if (onto !== given || carried !== history) {
			val were = decorations

			carry(onto)
			if (decorations !== were)
				view.redecorated()
		}
		asked.select?.let {
			chosen(it)
			run = null
			if (selection == it)
				told = it
			reveal = true
		}
		// A place asked for is settled on first: the caret, put there in the same breath, is then in sight already,
		// and is not brought to the nearest edge instead.
		asked.reveal?.let { view.reveal(Caret(whole(it)), settled = true) }
		asked.line?.let {
			view.reveal(Caret(rope.lineStart(it.coerceIn(0, rope.lines - 1))), settled = true)
		}
		if (reveal)
			view.reveal(caret)
		if (asked.focus)
			focusing = true
		said()
	}

	/**
	 * [text] is the caller's text now. Where it is the text shown, nothing is done. Where it is not, it is shown,
	 * and the caret is moved as the least change between the two moves the place it is at. That change, or null
	 * where there was none.
	 */
	private fun taken(text: Rope): Change? {
		awaited = false
		if (text === rope)
			return null

		val change = rope.differing(text)

		if (change == null) {
			// The same text, and the caller's own: what it gives next is made from this one, and shares all but
			// what it changes with it.
			rope = text

			return null
		}

		val had = selection

		changed(change, text)
		chosen(had.moved(change))

		return change
	}

	/**
	 * The text is [after], by [change]: written down, what is drawn onto the text carried over the change, and
	 * what is seen kept where it was. The text is then ready to be painted as it is, before anything is composed
	 * again: what a key changed is drawn ahead of the frame (sight.kt).
	 */
	private fun changed(change: Change, after: Rope) {
		val before = rope

		rope = after
		history = (history + Step(before, change, after)).takeLast(STEPS)
		carry(given)
		view.changed(before, change)
	}

	/** What the caller draws onto the text is [onto]: carried over the changes made since it was made. */
	private fun carry(onto: Decorations) {
		given = onto
		carried = history
		decorations = onto.through(history)
	}

	/** [offset], or where the character it is inside of begins: no caret is ever inside a character. */
	private fun whole(offset: Int): Int = rope.characterAt(offset.coerceIn(0, rope.length))

	/** [selection] selected, as near as the text allows. */
	private fun chosen(selection: Selection, leaning: Boolean = false) {
		val within = Selection(whole(selection.anchor), whole(selection.head))

		if (within != this.selection || leaning != this.leaning) {
			this.selection = within
			this.leaning = leaning
			wanted = null
			stirred++
			view.changed()
		}
	}

	/** What is selected said to the controller, for whoever reads it there. */
	private fun said() {
		if (controller.selection != selection)
			controller.selection = selection
	}

	/** The caret scrolled to. */
	fun reveal() = view.reveal(caret)

	/** The caller told where the caret is, where it is not where it was last told: once for all a frame's moves. */
	fun flush() {
		val now = selection

		if (told != now) {
			told = now
			onEvent(EditorEvent.Selected(now))
		}
	}

	/** Something asked of the caller, which it does itself: [event] of what is selected now. */
	fun ask(event: (Selection) -> EditorEvent) {
		told = selection
		onEvent(event(selection))
	}

	fun ask(event: EditorEvent) = onEvent(event)

	/**
	 * The caret put at [to] by the user, with what is between it and where what is selected began selected where
	 * that is [extended]: nothing typed after goes on from before. The caret is scrolled to, unless it is not to
	 * be ([reveal]).
	 */
	fun move(to: Caret, extended: Boolean = false, reveal: Boolean = true) =
		select(
			Selection(if (extended) selection.anchor else to.offset, to.offset),
			to.leaning,
			reveal,
		)

	/** [selection] selected, by the user. */
	fun select(selection: Selection, leaning: Boolean = false, reveal: Boolean = true) {
		val had = this.selection

		chosen(selection, leaning)
		if (this.selection != had)
			run = null
		said()
		if (reveal)
			reveal()
	}

	/** The caret a character on, or back: a word, where it is by [word]. What is selected is left for its end. */
	fun step(forward: Boolean, word: Boolean, extended: Boolean) {
		val head = selection.head

		move(
			Caret(
				when {
					word ->
						if (forward)
							rope.wordAfter(head)
						else
							rope.wordBefore(head)
					!extended && !selection.isEmpty -> if (forward) selection.until else selection.from
					forward -> rope.characterAfter(head)
					else -> rope.characterBefore(head)
				},
			),
			extended,
		)
	}

	/**
	 * The caret [by] rows down (up, where less than none), as far across as it was when it began to go up or down.
	 * From the last row, one row down is the text's end, and from the first, one up its start.
	 */
	fun rows(by: Int, extended: Boolean, page: Boolean = false) {
		val x = wanted ?: view.across(caret)
		val to = view.stepped(caret, by, x)

		when {
			to != null -> move(to, extended)
			!page -> move(Caret(if (by > 0) rope.length else 0), extended)
			// A page from the last row is nowhere to go: the caret is shown where it is.
			else -> reveal()
		}
		wanted = x
	}

	/** The caret at its row's start or [end], or at the text's ([whole]). */
	fun edge(end: Boolean, extended: Boolean, whole: Boolean = false) =
		move(
			if (whole)
				Caret(if (end) rope.length else 0)
			else
				view.edge(caret, end),
			extended,
		)

	/** What a press at [at] selects by [grain]: the place, the word there, or the line. */
	fun grasp(at: Caret, grain: Grain): Selection =
		when (grain) {
			Grain.Character -> Selection(at.offset)
			Grain.Word -> rope.wordAt(at.offset).let { Selection(it.first, it.second) }
			Grain.Line ->
				rope.lineOf(at.offset).let { Selection(rope.lineStart(it), rope.lineStart(it + 1)) }
		}

	/** What was selected by a press ([held]) reaching on to what is at [at], as the pointer is dragged there. */
	fun reach(held: Selection, at: Caret, grain: Grain) {
		if (grain == Grain.Character)
			return move(at, extended = true, reveal = false)

		val there = grasp(at, grain)

		select(
			if (there.from < held.from)
				Selection(held.until, there.from)
			else
				Selection(held.from, maxOf(there.until, held.until)),
			reveal = false,
		)
	}

	/** [change] made by the user, told: going on from the run before where it is of [kind] and begins where that ended. */
	private fun replaced(change: Change, kind: Kind?, begins: Int, ends: Int) {
		val now = time.markNow()
		val joined =
			run?.let {
				kind != null && it.kind == kind && it.caret == begins &&
					now - it.at <= PAUSE
			} ==
				true

		changed(change, rope.changed(change))
		awaited = true
		chosen(Selection(change.from + change.text.length))
		run = kind?.let { Typed(it, ends, now) }
		told = selection
		view.tip = null
		stirred++
		said()
		reveal()
		onEvent(
			EditorEvent.Replaced(change.from, change.until, change.text, joined, selection),
		)
	}

	/** [text] typed: put in place of what is selected, or at the caret. */
	fun type(text: String) {
		val change = Change(selection.from, selection.until, text)

		// What replaces a selection goes on from nothing (a selection made ended what went before), and is gone on from.
		if (!change.isNothing)
			replaced(
				change,
				Kind.Typing.takeIf { '\n' !in text },
				change.from,
				change.from + text.length,
			)
	}

	/**
	 * What is selected taken out; where nothing is, the character before the caret (the one after, [forward]), or
	 * the [word] there. A line's end is taken out as a character is, joining the lines.
	 */
	fun remove(forward: Boolean, word: Boolean) {
		val head = selection.head
		val (from, until) =
			when {
				!selection.isEmpty -> selection.from to selection.until
				word && forward -> head to rope.wordAfter(head)
				word -> rope.wordBefore(head) to head
				forward -> head to rope.characterAfter(head)
				else -> rope.characterBefore(head) to head
			}

		// Nothing there to take out: the caret is shown where it is.
		if (from == until)
			return reveal()

		// One character rubbed out at the caret goes on from the one rubbed out before it.
		val rubbed = selection.isEmpty && !forward && !word && rope[from] != '\n'

		replaced(Change(from, until, ""), Kind.Rubbing.takeIf { rubbed }, until, from)
	}
}
