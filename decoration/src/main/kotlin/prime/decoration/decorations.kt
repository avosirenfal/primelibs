package prime.decoration

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import prime.text.Change
import prime.text.Rope

/*
 * What is drawn onto a text. Four kinds of thing, each said of places in the text and none of them part of it:
 *
 * - how a stretch looks ([Styled]): its colour, what is behind it, its weight, a line under it;
 * - a note on a stretch ([Note]): what is said when the pointer rests there, usually with a line under it (an error,
 *   a warning);
 * - a hint ([Inlay]): a few words drawn between two characters, as if written there, that no caret enters;
 * - a mark beside lines ([LineMark]): that they were added, or changed, or that lines were taken out there.
 *
 * They are asked for a stretch at a time ([Decorations]), so that what draws a text asks only about what is in sight
 * and what makes them need keep, or work out, no more than that. A text of a million lines is decorated at the cost
 * of the fifty that show.
 *
 * Whoever makes them is usually behind the text: a highlighter that reads what was typed a moment ago. So they say
 * which text they were made for ([Decorations.of]), and are carried over what was typed since ([moved]) until their
 * maker catches up.
 */

/** A line under text. */
@Immutable
data class Underline(
	val shape: Shape = Shape.Straight,
	/** Its colour: the text's own, where none is said. */
	val color: Color = Color.Unspecified,
) {
	enum class Shape { Straight, Wavy, Dotted, Dashed }
}

/** How text looks. Whatever is not said is left as it is under this. */
@Immutable
data class Look(
	val color: Color = Color.Unspecified,
	val background: Color = Color.Unspecified,
	val weight: FontWeight? = null,
	val italic: Boolean? = null,
	val underline: Underline? = null,
	val struck: Boolean? = null,
) {
	/** This over [under]: what this says, and what [under] says where this says nothing. */
	fun over(under: Look): Look =
		Look(
			if (color == Color.Unspecified)
				under.color
			else
				color,
			if (background == Color.Unspecified)
				under.background
			else
				background,
			weight ?: under.weight,
			italic ?: under.italic,
			underline ?: under.underline,
			struck ?: under.struck,
		)

	/** Whether this changes how wide or high text is, and so where the text after it is. */
	val shapes: Boolean get() = weight != null || italic != null

	companion object {
		val None = Look()
	}
}

/** The text from [from] to [until] looks as [look] says. */
@Immutable
data class Styled(
	val from: Long,
	val until: Long,
	val look: Look,
)

/** Something said of the text from [from] to [until], shown when the pointer rests on it. */
@Immutable
data class Note(
	val from: Long,
	val until: Long,
	val text: String,
	/** How what it is about looks: a wavy line under an error, say. */
	val look: Look = Look.None,
)

/** [text] drawn before the character at [at], as if it were written there. It is not in the text. */
@Immutable
data class Inlay(
	val at: Long,
	val text: String,
	val look: Look = Look.None,
	/** What is said when the pointer rests on it. */
	val tip: String? = null,
)

/** What happened to lines. */
enum class Edit { Added, Modified, Removed }

/**
 * The lines from [line] to [until] (the first being 0, [until] not among them) were added or changed; or lines were
 * taken out just before [line], of which there are then none to mark ([until] is [line]).
 */
@Immutable
data class LineMark(
	val line: Int,
	val until: Int,
	val edit: Edit,
)

/**
 * What is drawn onto a text, asked for a stretch at a time. Each answer is in the order of the text; of things at
 * the same place, a later one is drawn over an earlier.
 */
@Immutable
interface Decorations {
	/** The text these were made for; null where they are for whatever text they are asked about. */
	val of: Rope? get() = null

	/** The looks of whatever overlaps [from] to [until]. */
	fun styled(from: Long, until: Long): List<Styled> = emptyList()

	/** The notes on whatever overlaps [from] to [until]; one on nothing at all (an empty stretch) where it is at. */
	fun notes(from: Long, until: Long): List<Note> = emptyList()

	/** The hints at places from [from] to [until], both among them. */
	fun inlays(from: Long, until: Long): List<Inlay> = emptyList()

	/** The marks on lines from [line] to [until], and of lines taken out before any of those or before [until]. */
	fun marks(line: Int, until: Int): List<LineMark> = emptyList()

	/** These, and [over] drawn over them. */
	operator fun plus(over: Decorations): Decorations =
		when {
			over === None -> this
			this === None -> over
			else -> Layered(this, over)
		}

	/** Nothing drawn onto a text. */
	companion object None : Decorations
}

private class Layered(
	val under: Decorations,
	val over: Decorations,
) : Decorations {
	/** The text both were made for, where that is one text: each is of its own otherwise ([through]). */
	override val of: Rope? get() = over.of.takeIf { it == under.of }

	override fun styled(from: Long, until: Long) =
		under.styled(from, until) + over.styled(from, until)

	override fun notes(from: Long, until: Long) =
		under.notes(from, until) + over.notes(from, until)

	override fun inlays(from: Long, until: Long) =
		(under.inlays(from, until) + over.inlays(from, until)).sortedBy { it.at }

	override fun marks(line: Int, until: Int) =
		under.marks(line, until) + over.marks(line, until)
}

/**
 * Stretches kept in the order they begin, found by where they are: whichever overlap a stretch asked about, in the
 * time it takes to find the first and read those.
 */
private class Stretches<T>(
	given: List<T>,
	from: (T) -> Long,
	until: (T) -> Long,
) {
	val all: List<T> = given.sortedBy(from)

	/** Where each begins and ends, and the furthest end of any up to and including each. */
	private val starts = LongArray(all.size) { from(all[it]) }
	private val ends = LongArray(all.size) { until(all[it]) }
	private val reach = LongArray(all.size)

	init {
		var furthest = Long.MIN_VALUE

		for (index in all.indices) {
			furthest = maxOf(furthest, ends[index])
			reach[index] = furthest
		}
	}

	/** The first stretch that reaches [place] or past it. */
	private fun reaching(place: Long): Int {
		var low = 0
		var high = all.size

		while (low < high) {
			val middle = (low + high) ushr 1

			if (reach[middle] < place)
				low = middle + 1
			else
				high = middle
		}

		return low
	}

	/** Those that share something with [start] to [end]; an empty stretch, or an empty asking, by touching. */
	fun within(start: Long, end: Long): List<T> {
		val found = ArrayList<T>()
		var index = reaching(start)

		while (index < all.size && starts[index] <= end) {
			val from = starts[index]
			val until = ends[index]
			val overlaps = from < end && until > start
			val touches = (from == until || start == end) && from <= end && until >= start

			if (overlaps || touches)
				found += all[index]
			index++
		}

		return found
	}

	/** Those whose stretch, both ends among it, holds something of [start] to [end], both among it. */
	fun touching(start: Long, end: Long): List<T> {
		val found = ArrayList<T>()
		var index = reaching(start)

		while (index < all.size && starts[index] <= end) {
			if (ends[index] >= start)
				found += all[index]
			index++
		}

		return found
	}
}

private class Listed(
	override val of: Rope?,
	styled: List<Styled>,
	notes: List<Note>,
	inlays: List<Inlay>,
	marks: List<LineMark>,
) : Decorations {
	private val styled =
		Stretches(styled.filter { it.until > it.from }, Styled::from, Styled::until)
	private val notes = Stretches(notes, Note::from, Note::until)
	private val inlays = Stretches(inlays, Inlay::at, Inlay::at)
	private val marks = Stretches(marks, { it.line.toLong() }, { it.until.toLong() })

	override fun styled(from: Long, until: Long) = styled.within(from, until)

	override fun notes(from: Long, until: Long) = notes.within(from, until)

	override fun inlays(from: Long, until: Long) = inlays.touching(from, until)

	override fun marks(line: Int, until: Int) = marks.within(line.toLong(), until.toLong())
}

/** Decorations that are lists: each in any order, of a text of any length, found by where they are. */
fun decorations(
	of: Rope? = null,
	styled: List<Styled> = emptyList(),
	notes: List<Note> = emptyList(),
	inlays: List<Inlay> = emptyList(),
	marks: List<LineMark> = emptyList(),
): Decorations =
	if (styled.isEmpty() && notes.isEmpty() && inlays.isEmpty() && marks.isEmpty() &&
		of == null
	)
		Decorations.None
	else
		Listed(of, styled, notes, inlays, marks)

private class Moved(
	val before: Decorations,
	val change: Change,
	/** The line the change begins in, how many line ends it took out, and how many it put in. */
	val line: Int,
	val taken: Int,
	val put: Int,
	override val of: Rope,
) : Decorations {
	private val after: Long get() = change.from + change.text.length

	/** Where a place of the text after was in the text before: an end of what was replaced, from inside what is new. */
	private fun was(place: Long, end: Boolean): Long =
		when {
			place <= change.from -> place
			place >= after -> place - change.grown
			else -> if (end) change.until else change.from
		}

	/** A stretch of the text before, in the text after: none, where all of it was replaced. */
	private fun <T> carried(from: Long, until: Long, make: (Long, Long) -> T): T? {
		val start =
			if (from <= change.from)
				from
			else
				maxOf(from + change.grown, after)

		val end =
			if (until < change.until)
				minOf(until, change.from)
			else
				until + change.grown

		return if (end > start || (from == until && end == start))
			make(start, end)
		else
			null
	}

	override fun styled(from: Long, until: Long) =
		before.styled(was(from, false), was(until, true)).mapNotNull {
			carried(it.from, it.until) { start, end -> it.copy(from = start, until = end) }
				?.takeIf { moved -> moved.from < until && moved.until > from }
		}

	override fun notes(from: Long, until: Long) =
		before.notes(was(from, false), was(until, true)).mapNotNull {
			carried(it.from, it.until) { start, end -> it.copy(from = start, until = end) }
		}

	override fun inlays(from: Long, until: Long) =
		before
			.inlays(was(from, false), was(until, true))
			// A hint inside what was replaced has nothing left to be a hint about.
			.filter { it.at <= change.from || it.at >= change.until }
			.map {
				it.copy(
					at =
						if (it.at <= change.from)
							it.at
						else
							it.at + change.grown,
				)
			}.filter { it.at in from..until }

	private fun lineWas(at: Int): Int =
		if (at <= line)
			at
		else
			maxOf(at - put + taken, line)

	private fun lineIs(at: Int): Int =
		if (at <= line)
			at
		else
			maxOf(at - taken + put, line)

	override fun marks(line: Int, until: Int) =
		before.marks(lineWas(line), lineWas(until) + if (taken > 0) taken else 0).mapNotNull {
			val start = lineIs(it.line)
			val end = maxOf(lineIs(it.until), start)

			it
				.copy(line = start, until = if (it.edit == Edit.Removed) start else end)
				.takeIf { moved -> moved.edit == Edit.Removed || moved.until > moved.line }
		}
}

/**
 * These, made for [before], as they are in the text [change] makes of it ([after]): what was after the change is as
 * far from the end as it was, what the change is inside of grows or shrinks with it, and what it replaced whole is
 * gone. So text typed into a word is the word's colour at once, before whatever colours words has read it.
 */
fun Decorations.moved(change: Change, before: Rope, after: Rope): Decorations =
	if (this === Decorations.None)
		this
	else
		before.lineOf(change.from).let { line ->
			Moved(
				this,
				change,
				line,
				taken = before.lineOf(change.until) - line,
				put = change.text.count { it == '\n' },
				of = after,
			)
		}

/** A text made into another by one change. */
@Immutable
data class Step(
	val before: Rope,
	val change: Change,
	val after: Rope,
) {
	init {
		require(change.until <= before.length) { "the change is of the text before it" }
	}
}

/**
 * These as they are of the text [steps] end at, each step the change made to the text of the one before it: carried
 * over every change made since the text they were made for ([moved]), where that is one of the texts the steps
 * passed through. Layers are carried each from its own text, a highlighter that is behind under hints that are not.
 * Themselves, where they are of no text in particular, of the last already, or of a text the steps never were.
 */
fun Decorations.through(steps: List<Step>): Decorations =
	when (this) {
		is Layered -> under.through(steps) + over.through(steps)
		else ->
			steps
				// Of the text the steps end at, they are carried nowhere: though that text be what an earlier one
				// was too, as all of a text is when it is cut and put back.
				.takeIf { it.lastOrNull()?.after != of }
				.orEmpty()
				.indexOfLast { it.before == of }
				.takeIf { it >= 0 }
				?.let { steps.subList(it, steps.size) }
				.orEmpty()
				.fold(this) { carried, step -> carried.moved(step.change, step.before, step.after) }
	}
