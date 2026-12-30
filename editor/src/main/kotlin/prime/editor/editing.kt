package prime.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.collections.immutable.toPersistentList
import prime.decoration.Decorations
import prime.decoration.Step
import prime.decoration.through
import prime.text.Change
import prime.text.Rope
import prime.text.Selection
import prime.text.Selections
import prime.text.changed
import prime.text.characterAfter
import prime.text.characterAt
import prime.text.characterBefore
import prime.text.find
import prime.text.selected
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

/** A run of changes, as its last left it: of [kind], the carets at [carets], made at [at]. */
private class Typed(
	val kind: Kind,
	val carets: Selections,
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

	/**
	 * What is selected: one range, or several where there may be ([multiple]); and whether the primary's caret
	 * leans back to the end of the row before ([Caret]).
	 */
	var selections = Selections.of(Selection(text.length))
		private set
	private var leaning = false

	/** The primary range: all that is selected, where there is one caret. */
	val selection: Selection get() = selections.primary

	/** The primary's caret, and every range's, in the text's order. */
	val caret: Caret get() = Caret(selection.head, leaning)
	val carets: List<Caret> get() = selections.ranges.indices.map(::caret)

	/** The caret of the range at [index]. */
	private fun caret(index: Int): Caret =
		Caret(selections.ranges[index].head, leaning && index == selections.main)

	/** Whether there may be more than one range: the composable's, set as it is drawn. Where not, the primary is all. */
	var multiple = false
		set(value) {
			field = value
			if (!value && !selections.isSingle) {
				chosen(selections)
				said()
			}
		}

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
	private var told: Selections? = null

	/** Whether the text has been shown yet: its caret is scrolled to when it first is. */
	private var opened = false

	/** How far across each caret is to be kept as it goes up and down rows: where it was when it began to. */
	private var wanted: List<Double>? = null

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
			if (awaited && rope.differs(text) == null) {
				// The change just reported, carried on in another document: the same text, and the same place in it.
				taken(text)
			} else {
				rope = text
				awaited = false
				history = emptyList()
				run = null
				view.opened()
				chosen(Selections.of(Selection(text.length)))
				reveal = true
			}
		} else {
			val answering = awaited

			// What the caller says it made of the text, where it says: made here as it says them, and so found
			// to be the text given.
			asked.edit?.let { made(it, text) }
			if (taken(text))
				// What was typed made into something else by the caller goes on being typed; anything else the
				// caller did to the text ends what was being typed.
				run =
					run?.takeIf { answering && selections.ranges.all { it.isEmpty } }?.let {
						Typed(it.kind, selections, it.at)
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
			if (selections == it)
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
	 * and the caret is moved as the least change between the two moves the place it is at. Whether it was another
	 * text.
	 */
	private fun taken(text: Rope): Boolean {
		awaited = false
		if (text === rope)
			return false

		val differs = rope.differs(text)
		val had = selections

		when {
			// The same text, and the caller's own: what it gives next is made from this one, and shares all but
			// what it changes with it.
			differs == null -> rope = text
			// More put in than a change holds: another text where this one was, with nothing carried over to it.
			differs.put > Int.MAX_VALUE -> {
				rope = text
				history = emptyList()
				carry(given)
				view.replaced()
				chosen(
					had.each {
						Selection(
							minOf(it.anchor, differs.from),
							minOf(it.head, differs.from),
						)
					},
				)
			}
			else ->
				Change(
					differs.from,
					differs.until,
					text.slice(differs.from, differs.from + differs.put),
				).let {
					changed(it, text)
					chosen(had.moved(it))
				}
		}

		return differs != null
	}

	/**
	 * The caller says the text it gives next ([next]) is this one with [changes] made to it: where that is so, they
	 * are made, each by itself, so that what is drawn onto the text is carried over each and not over all that lies
	 * between the first and the last. Where it is not so, nothing is done, and the text is taken as any other.
	 */
	private fun made(changes: List<Change>, next: Rope) {
		val apart = changes.zipWithNext().all { (one, other) -> one.until <= other.from }

		if (awaited || !apart || changes.isEmpty() || changes.last().until > rope.length ||
			rope.changed(changes).differs(next) != null
		)
			return

		val had = selections

		changes.asReversed().forEach {
			if (!it.isNothing)
				changed(it, rope.changed(it), changes.size)
		}
		run = null
		chosen(had.moved(changes))
	}

	/**
	 * The text is [after], by [change]: written down, what is drawn onto the text carried over the change, and
	 * what is seen kept where it was. The text is then ready to be painted as it is, before anything is composed
	 * again: what a key changed is drawn ahead of the frame (sight.kt).
	 */
	private fun changed(change: Change, after: Rope, together: Int = 1) {
		val before = rope

		rope = after
		// All of what was done at once is kept, however many places it was done in.
		history = (history + Step(before, change, after)).takeLast(maxOf(STEPS, 2 * together))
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
	private fun whole(offset: Long): Long = rope.characterAt(offset.coerceIn(0, rope.length))

	/** [selections] selected, as near as the text allows: the primary alone, where there may be one range only. */
	private fun chosen(selections: Selections, leaning: Boolean = false) {
		val within =
			(if (multiple) selections else selections.alone)
				.each { Selection(whole(it.anchor), whole(it.head)) }

		if (within != this.selections || leaning != this.leaning) {
			this.selections = within
			this.leaning = leaning
			wanted = null
			stirred++
			view.changed()
		}
	}

	/** What is selected said to the controller, for whoever reads it there. */
	private fun said() {
		if (controller.selections != selections)
			controller.selections = selections
	}

	/** The caret scrolled to. */
	fun reveal() = view.reveal(caret)

	/** The caller told where the caret is, where it is not where it was last told: once for all a frame's moves. */
	fun flush() {
		val now = selections

		if (told != now) {
			told = now
			onEvent(EditorEvent.Selected(now))
		}
	}

	/** Something asked of the caller, which it does itself: [event] of what is selected now. */
	fun ask(event: (Selections) -> EditorEvent) {
		told = selections
		onEvent(event(selections))
	}

	fun ask(event: EditorEvent) = onEvent(event)

	/**
	 * The primary's caret put at [to] by the user. Where that is [extended], what is between it and where the
	 * primary began is selected, and the other ranges are left; otherwise it is the only caret there is. Nothing
	 * typed after goes on from before. The caret is scrolled to, unless it is not to be ([reveal]).
	 */
	fun move(to: Caret, extended: Boolean = false, reveal: Boolean = true) =
		select(
			if (extended)
				selections.primary(Selection(selection.anchor, to.offset))
			else
				Selections.of(Selection(to.offset)),
			to.leaning,
			reveal,
		)

	/** [selection] selected, and nothing else, by the user. */
	fun select(selection: Selection, leaning: Boolean = false, reveal: Boolean = true) =
		select(Selections.of(selection), leaning, reveal)

	/** [selections] selected, by the user. */
	fun select(selections: Selections, leaning: Boolean = false, reveal: Boolean = true) {
		val had = this.selections

		chosen(selections, leaning)
		if (this.selections != had)
			run = null
		said()
		if (reveal)
			reveal()
	}

	/**
	 * Every caret put where [to] says the one of the range at an index goes, by the user: with what is between it
	 * and where its range began selected, where that is [extended].
	 */
	private fun carried(extended: Boolean, to: (Int) -> Caret) {
		var lean = false

		val moved =
			selections.ranges.mapIndexed { index, range ->
				val at = to(index)

				if (index == selections.main)
					lean = at.leaning
				Selection(if (extended) range.anchor else at.offset, at.offset)
			}

		select(Selections.of(moved, selections.main), lean)
	}

	/** Each caret a character on, or back: a word, where it is by [word]. What is selected is left for its end. */
	fun step(forward: Boolean, word: Boolean, extended: Boolean) =
		carried(extended) { index ->
			val range = selections.ranges[index]
			val head = range.head

			Caret(
				when {
					word ->
						if (forward)
							rope.wordAfter(head)
						else
							rope.wordBefore(head)
					!extended && !range.isEmpty -> if (forward) range.until else range.from
					forward -> rope.characterAfter(head)
					else -> rope.characterBefore(head)
				},
			)
		}

	/**
	 * Each caret [by] rows down (up, where less than none), as far across as it was when it began to go up or down.
	 * From the last row, one row down is the text's end, and from the first, one up its start.
	 */
	fun rows(by: Int, extended: Boolean, page: Boolean = false) {
		val across =
			wanted?.takeIf { it.size == selections.size }
				?: selections.ranges.indices.map { view.across(caret(it)) }

		carried(extended) { index ->
			view.stepped(caret(index), by, across[index])
				// A page from the last row is nowhere to go: the caret is shown where it is.
				?: if (page)
					caret(index)
				else
					Caret(if (by > 0) rope.length else 0)
		}
		// Carets that came together are one, which begins again from where it is.
		wanted = across.takeIf { it.size == selections.size }
	}

	/** Each caret at its row's start or [end], or at the text's ([whole]). */
	fun edge(end: Boolean, extended: Boolean, whole: Boolean = false) =
		carried(extended) { index ->
			if (whole)
				Caret(if (end) rope.length else 0)
			else
				view.edge(caret(index), end)
		}

	/**
	 * A caret put at [at] beside those there are, by the user, and made the primary; or, where there is a caret
	 * there already and it is not the only one, that one taken away. Where there may be one range only, the caret
	 * is put there. Whether there is a caret there after.
	 */
	fun add(at: Caret): Boolean {
		val there = selections.ranges.indexOfFirst { it.isEmpty && it.head == at.offset }
		val taken = multiple && there >= 0 && !selections.isSingle

		select(
			when {
				!multiple -> Selections.of(Selection(at.offset))
				taken -> selections.without(there)
				else -> selections.with(Selection(at.offset))
			},
			at.leaning && !taken,
			reveal = false,
		)

		return !taken
	}

	/**
	 * A caret added a row under every caret there is ([below]), or over it, as far across as that one is; the one
	 * added for the primary is the primary. Nothing, where there may be one range only.
	 */
	fun addRow(below: Boolean) {
		if (!multiple)
			return

		val by = if (below) 1 else -1

		val added =
			selections.ranges.indices.map { index ->
				view
					.stepped(
						caret(index),
						by,
						view.across(caret(index)),
					)?.let { Selection(it.offset) }
			}

		val more = added.filterNotNull()

		if (more.isEmpty())
			return reveal()

		// The one under the primary; where the primary had no row to go to, the furthest of those added.
		val primary =
			added[selections.main]?.let(more::indexOf)
				?: if (below) more.lastIndex else 0

		select(Selections.of(selections.ranges + more, selections.size + primary))
	}

	/**
	 * What the primary selects found where it next is in the text, after the primary and then from the text's
	 * start, and selected with what is: the primary, and scrolled to. Where a caret selects nothing, the word it is
	 * in is selected first. Nothing, where there may be one range only.
	 */
	fun selectNext() {
		if (!multiple)
			return
		if (selection.isEmpty)
			return select(
				selections.each { range ->
					if (range.isEmpty)
						rope.wordAt(range.head).let { Selection(it.first, it.second) }
					else
						range
				},
			)

		// More selected than a string holds is in the text once.
		val sought = rope.selected(Selections.of(selection)) ?: return
		var from = selection.until
		var around = false

		while (true) {
			val found = rope.find(sought, from)

			when {
				found < 0 && around -> return reveal()
				found < 0 -> {
					around = true
					from = 0
				}
				// Come round to where it began.
				around && found >= selection.from -> return reveal()
				selections.ranges.any { found < it.until && found + sought.length > it.from } ->
					from = found + 1
				else -> return select(selections.with(Selection(found, found + sought.length)))
			}
		}
	}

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

	/**
	 * [changes] made by the user, one to each range and in their order, with [after] selected then; told as one
	 * thing done, going on from the run before where it is of [kind] and begins where that ended.
	 */
	private fun replaced(changes: List<Change>, kind: Kind?, after: Selections) {
		val now = time.markNow()
		val joined =
			run?.let {
				kind != null && it.kind == kind && it.carets == selections &&
					now - it.at <= PAUSE
			} ==
				true

		// The last first: a change moves nothing that is before it.
		changes.asReversed().forEach {
			if (!it.isNothing)
				changed(it, rope.changed(it), changes.size)
		}
		awaited = true
		chosen(after)
		run = kind?.let { Typed(it, selections, now) }
		told = selections
		view.tip = null
		stirred++
		said()
		reveal()

		// With one caret left it is told as a change in one place; with several, as theirs, whatever of them changed.
		val made = changes.filterNot { it.isNothing }

		onEvent(
			made.singleOrNull()?.takeIf { selections.isSingle }?.let {
				EditorEvent.Replaced(it.from, it.until, it.text, joined, selection)
			}
				?: EditorEvent.Edited(made.toPersistentList(), joined, selections),
		)
	}

	/** [text] typed: put in place of what is selected, or at the caret, of every range. */
	fun type(text: String) {
		val changes = selections.replacing(text)

		// What replaces a selection goes on from nothing (a selection made ended what went before), and is gone on from.
		if (changes.any { !it.isNothing })
			replaced(changes, Kind.Typing.takeIf { '\n' !in text }, selections.after(changes))
	}

	/**
	 * What is selected taken out, of every range; where a range selects nothing, the character before its caret
	 * (the one after, [forward]), or the [word] there. A line's end is taken out as a character is, joining the lines.
	 */
	fun remove(forward: Boolean, word: Boolean) {
		// What two carets would both take out is taken out once.
		val taken =
			selections.each { range ->
				val head = range.head

				when {
					!range.isEmpty -> range
					word && forward -> Selection(head, rope.wordAfter(head))
					word -> Selection(rope.wordBefore(head), head)
					forward -> Selection(head, rope.characterAfter(head))
					else -> Selection(rope.characterBefore(head), head)
				}
			}

		// Nothing there to take out: the caret is shown where it is.
		if (taken.ranges.all { it.isEmpty })
			return reveal()

		// One character rubbed out at each caret goes on from the one rubbed out before it.
		val rubbed =
			!forward && !word && selections.ranges.all { it.isEmpty } &&
				taken.ranges.none { !it.isEmpty && rope[it.from] == '\n' }
		val changes = taken.replacing("")

		replaced(changes, Kind.Rubbing.takeIf { rubbed }, taken.after(changes))
	}
}
