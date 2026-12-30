package prime.syntax

import androidx.compose.runtime.Immutable
import java.util.concurrent.atomic.AtomicReferenceArray
import prime.decoration.Decorations
import prime.decoration.Look
import prime.decoration.Note
import prime.decoration.Styled
import prime.text.Rope

/*
 * A text as far as it has been read in a language. What is kept of a line once read is the state it ended in and
 * nothing else: its tokens are made again from its text where they are asked for, which is a screenful at a time,
 * so a text of a million lines costs a screenful of tokens and, since nearly all of its lines end as their
 * neighbours do, a few words of states.
 *
 * A text that was changed is not read again from its start. The lines before the change ended as they did; the
 * lines after it are the lines they were, and end as they did too if the first of them begins as it did. So what
 * was read of the text before is kept in two ways: as what is known, up to the change, and as what held before
 * ([Stale]), from the change on. Reading goes on from the change, and at the first line that ends as it ended
 * before, everything held from there on is known again.
 */

/** How many lines' tokens a reading remembers: a few screens of them. */
private const val REMEMBERED = 256

/**
 * The longest line that is coloured, in code units. A longer one is read for the state it ends in like any other,
 * where no one waits for it, and is left the colour it is: its tokens would be made where it is drawn, all of them
 * for the few in sight.
 */
const val LONGEST = 16_384

/** How many runs are kept together: as many as are copied to change one of them. */
private const val TOGETHER = 64

/** How the things a [Spans] is of are cut in two, and two of them made one. */
private interface Cut<T> {
	/** The first [lines] lines of [item]. */
	fun take(item: T, lines: Int): T

	/** All but the first [lines] lines of [item]. */
	fun drop(item: T, lines: Int): T

	/** [left] and then [right] as one thing: null where they are kept as two. */
	fun joined(left: T, right: T): T?
}

/**
 * Things one after another, each of so many lines: found by line, cut at a line and put end to end in the time it
 * takes to copy as many as there are, which is kept few ([TOGETHER]) by keeping them two deep ([Runs]).
 */
private class Spans<T>(
	/** How many lines there are up to the end of each. */
	private val ends: IntArray,
	private val items: List<T>,
	private val cut: Cut<T>,
) {
	val lines: Int get() =
		if (ends.isEmpty())
			0
		else
			ends[ends.size - 1]

	val count: Int get() = items.size

	/** Which of them [line] is in. */
	private fun holding(line: Int): Int {
		var low = 0
		var high = ends.size - 1

		while (low < high) {
			val middle = (low + high) ushr 1

			if (ends[middle] <= line)
				low = middle + 1
			else
				high = middle
		}

		return low
	}

	private fun before(index: Int): Int =
		if (index == 0)
			0
		else
			ends[index - 1]

	/** The one [line] is in. */
	operator fun get(line: Int): T = items[holding(line)]

	/** Which line of the one it is in [line] is. */
	fun within(line: Int): Int = line - before(holding(line))

	private fun none(): Spans<T> = Spans(IntArray(0), emptyList(), cut)

	/** The first [lines] lines of these. */
	fun take(lines: Int): Spans<T> =
		when {
			lines <= 0 -> none()
			lines >= this.lines -> this
			else ->
				holding(lines - 1).let { last ->
					Spans(
						ends.copyOf(last + 1).also { it[last] = lines },
						items.subList(0, last) + cut.take(items[last], lines - before(last)),
						cut,
					)
				}
		}

	/** All but the first [lines] lines of these. */
	fun drop(lines: Int): Spans<T> =
		when {
			lines <= 0 -> this
			lines >= this.lines -> none()
			else ->
				holding(lines).let { first ->
					Spans(
						IntArray(count - first) { ends[first + it] - lines },
						listOf(cut.drop(items[first], lines - before(first))) +
							items.subList(first + 1, count),
						cut,
					)
				}
		}

	/** These and then [more], the two either side of the seam made one where they can be. */
	operator fun plus(more: Spans<T>): Spans<T> =
		when {
			more.count == 0 -> this
			count == 0 -> more
			else -> {
				val seam = cut.joined(items.last(), more.items.first())
				val kept =
					if (seam == null)
						count
					else
						count - 1

				Spans(
					IntArray(kept + more.count) {
						if (it < kept)
							ends[it]
						else
							lines + more.ends[it - kept]
					},
					if (seam == null)
						items + more.items
					else
						items.subList(0, kept) + seam + more.items.subList(1, more.count),
					cut,
				)
			}
		}
}

/** States, each that of a run of lines that ended alike: a run cut is the same state, and two that are equal are one. */
private class Alike<S : Any> : Cut<S> {
	override fun take(item: S, lines: Int): S = item

	override fun drop(item: S, lines: Int): S = item

	override fun joined(left: S, right: S): S? = left.takeIf { it == right }
}

/** Runs kept a few together: two lots are one where they are few enough between them. */
private class Together<S : Any> : Cut<Spans<S>> {
	override fun take(item: Spans<S>, lines: Int): Spans<S> = item.take(lines)

	override fun drop(item: Spans<S>, lines: Int): Spans<S> = item.drop(lines)

	override fun joined(left: Spans<S>, right: Spans<S>): Spans<S>? =
		if (left.count + right.count <= TOGETHER)
			left + right
		else
			null
}

/**
 * The states that lines one after another ended in, kept as runs of lines that ended alike: nearly every line of a
 * text ends inside of nothing, so nearly all of a text is a few runs. The runs are kept a few together, and those
 * lots in a row: what is cut out of the middle of a million lines, or put into it, copies one lot and the row.
 */
private typealias Runs<S> = Spans<Spans<S>>

/** The state [line] ended in. */
private fun <S : Any> Runs<S>.ended(line: Int): S = this[line][within(line)]

/** [states], each the state a line ended in, as runs. */
private fun <S : Any> runs(states: List<S> = emptyList()): Runs<S> {
	// The last line of each run, a lot of runs at a time.
	val lots =
		states.indices
			.filter { it == states.lastIndex || states[it] != states[it + 1] }
			.chunked(TOGETHER)
	val alike = Alike<S>()

	return Spans(
		IntArray(lots.size) { lots[it].last() + 1 },
		lots.mapIndexed { index, lasts ->
			val begun =
				if (index == 0)
					0
				else
					lots[index - 1].last() + 1

			Spans(IntArray(lasts.size) { lasts[it] + 1 - begun }, lasts.map { states[it] }, alike)
		},
		Together(),
	)
}

/**
 * What lines ended in when they were last read, from the line [from] on, which may hold still: each of them but the
 * first is a line that has not changed since, and ended as it did if the line before it ends as it did. Nothing is
 * known of the first but how it ended, so the lines after it hold from wherever a line read again ends that way.
 */
private class Stale<S : Any>(
	val from: Int,
	val ends: Runs<S>,
) {
	val until: Int get() = from + ends.lines

	/** What of this is before the line [first], the first that changed. */
	fun before(first: Int): Stale<S>? =
		if (from < first)
			Stale(from, ends.take(first - from))
		else
			null

	/** What of this is from the line [last] on, the last that changed, which is the line [put] of the text now. */
	fun after(last: Int, put: Int): Stale<S>? =
		maxOf(from, last).let { kept ->
			if (kept < until)
				Stale(kept + put - last, ends.drop(kept - from))
			else
				null
		}
}

/** The tokens of [line], as they were made the last time they were asked for. */
private class Told(
	val line: Int,
	val tokens: List<Token>,
)

/** Whether a stretch [from] to [until] shares something with [start] to [end]; an empty asking by touching. */
private fun overlaps(from: Long, until: Long, start: Long, end: Long): Boolean =
	(from < end && until > start) || (start == end && from <= end && until >= start)

/**
 * A [text] as far as it has been read by a [lexer]: its first [read] lines. Nothing in it changes: one read further
 * ([further]), or carried to a newer text ([continued]), is another, which shares what it knows with this one.
 *
 * It is the decorations of its text, in the colours of its [theme]: each token the look of its kind, and a note on
 * each that is wrong. The lines asked about are read again for their tokens, from the states they begin in, so an
 * answer costs what the lines in sight cost. A line has none where the state it begins in is not known, which is
 * every line past the first not read, unless it was read before the text changed; nor has one longer than [LONGEST].
 */
@Immutable
class Highlighted<S : Any> private constructor(
	val text: Rope,
	val lexer: Lexer<S>,
	val theme: SyntaxTheme,
	/** What each line read ended in. */
	private val known: Runs<S>,
	/** What lines not read yet ended in before the text changed, in the order they are in the text. */
	private val stale: List<Stale<S>>,
) : Decorations {
	/** [text] with nothing of it read yet. */
	constructor(text: Rope, lexer: Lexer<S>, theme: SyntaxTheme) :
		this(text, lexer, theme, runs(), emptyList())

	/**
	 * The tokens of the lines asked about last, each where its line's number puts it. Nothing they are made from
	 * changes, so it matters to no one which thread made them or whether two did.
	 */
	private val told = AtomicReferenceArray<Told?>(REMEMBERED)

	override val of: Rope get() = text

	/** How many lines have been read, from the first on. */
	val read: Int get() = known.lines

	/** Whether all of the text has been read. */
	val done: Boolean get() = read == text.lines

	/**
	 * This with up to [lines] more lines read; all of them, where none is said. A line is not read where what it
	 * ended in before still holds, so a text changed in one place is done in a few lines wherever that is, unless the
	 * change opened or closed something: then it is read to where that ends.
	 */
	fun further(lines: Int = Int.MAX_VALUE): Highlighted<S> {
		var known = known
		val fresh = ArrayList<S>()
		var line = read
		var begun = text.lineStart(line)
		var state =
			if (line == 0)
				lexer.start
			else
				known.ended(line - 1)
		// Each state met, once: lines end in few ways, and all that end in one then share one value.
		val met = hashMapOf(lexer.start to lexer.start, state to state)
		var held = 0
		var left = lines

		while (left-- > 0 && line < text.lines) {
			val end = text.lineEnd(line)
			val ended = lexer.end(text.slice(begun, end), state)

			if (ended != state)
				state = met.getOrPut(ended) { ended }
			fresh += state
			begun = end + 1
			line++

			while (held < stale.size && stale[held].until < line)
				held++

			val before = stale.getOrNull(held)?.takeIf { it.from < line }

			// The line ended as it did before: so does every line that was read after it then.
			if (before != null && before.ends.ended(line - 1 - before.from) == state) {
				known = known + runs(fresh) + before.ends.drop(line - before.from)
				fresh.clear()
				line = before.until
				begun = text.lineStart(line)
				state = known.ended(line - 1)
				held++
			}
		}

		return if (line == read)
			this
		else
			Highlighted(
				text,
				lexer,
				theme,
				known + runs(fresh),
				stale.drop(held).dropWhile { it.until <= line },
			)
	}

	/**
	 * This for [text], a newer text made from this one's: with what was read of the lines before the first that
	 * differs still known, and what was read from the last that differs on held to be met again. Nothing is read
	 * here, and it takes the time to find where two texts made from one another differ ([Rope.differing]).
	 */
	fun continued(text: Rope): Highlighted<S> {
		if (text === this.text)
			return this
		if (read == 0 && stale.isEmpty())
			return Highlighted(text, lexer, theme)

		val change =
			this.text.differing(text) ?: return Highlighted(text, lexer, theme, known, stale)
		val first = this.text.lineOf(change.from)
		val last = this.text.lineOf(change.until)
		val put = text.lineOf(change.from + change.text.length)

		return Highlighted(
			text,
			lexer,
			theme,
			known.take(first),
			stale.mapNotNull { it.before(first) } +
				(listOf(Stale(0, known)) + stale).mapNotNull { it.after(last, put) },
		)
	}

	/**
	 * The state [line] begins in: null where that is not known. It is known of every line read and of the one after
	 * them; and of a line not read again since the text changed it is what the line before it ended in then, so such
	 * a line is coloured as it was until it is read.
	 */
	private fun begins(line: Int): S? =
		when {
			line == 0 -> lexer.start
			line <= read -> known.ended(line - 1)
			else ->
				stale.firstOrNull { line > it.from && line < it.until }?.let {
					it.ends.ended(line - 1 - it.from)
				}
		}

	/** The tokens of [line], which is from [from] to [until] of the text: none where it is not read, or too long. */
	private fun tokens(line: Int, from: Long, until: Long): List<Token> {
		val slot = line % REMEMBERED

		told.get(slot)?.takeIf { it.line == line }?.let { return it.tokens }

		val state = begins(line)
		val tokens =
			if (state == null || until - from > LONGEST)
				emptyList()
			else
				lexer.line(text.slice(from, until), state).tokens

		told.set(slot, Told(line, tokens))

		return tokens
	}

	/** What [make] makes of each token that overlaps [from] to [until], given where its line begins. */
	private inline fun <T> found(
		from: Long,
		until: Long,
		make: (Long, Token) -> T?,
	): List<T> {
		val start = from.coerceIn(0, text.length)
		val end = until.coerceIn(start, text.length)
		val found = ArrayList<T>()

		for (line in text.lineOf(start)..text.lineOf(end)) {
			val begun = text.lineStart(line)

			for (token in tokens(line, begun, text.lineEnd(line)))
				if (overlaps(begun + token.from, begun + token.until, start, end))
					make(begun, token)?.let(found::add)
		}

		return found
	}

	override fun styled(from: Long, until: Long): List<Styled> =
		found(from, until) { begun, token ->
			theme[token.kind].takeIf { it != Look.None }?.let {
				Styled(begun + token.from, begun + token.until, it)
			}
		}

	override fun notes(from: Long, until: Long): List<Note> =
		found(from, until) { begun, token ->
			token.message?.let {
				Note(begun + token.from, begun + token.until, it, theme[Kind.Invalid])
			}
		}
}
