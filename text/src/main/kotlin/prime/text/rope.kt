package prime.text

import androidx.compose.runtime.Immutable

/*
 * A rope: a text kept as a tree of short strings, so that a change anywhere in it, however long it is, makes a new
 * text that shares all but a few of the old one's strings, and a line is found by counting down the tree and not
 * along the text. Nothing in a rope is ever changed: one that is changed is another rope.
 *
 * The tree is a B-tree as ropes have them: every leaf is as deep as every other, a leaf holds a string of at most
 * LEAF code units and a branch at most FAN children, and each branch knows, for each child, how many code units and
 * how many line feeds there are up to its end. A node may hold less than half of what it can: what keeps the tree
 * from thinning out is that two trees are joined along their seam, where short neighbours are made one.
 *
 * Places are counted in UTF-16 code units, as a String counts its characters, and a line ends with a line feed alone
 * ([normalized]). A text of one line a hundred megabytes long is the same tree as one of a million lines: the leaves
 * are cut by length, not by line.
 *
 * A place in a text is a `Long`: a text is as long as there is memory to hold it, which is longer than an `Int`
 * counts. Its lines are counted in an `Int`, and so is a place within one line: a line is a `String` to whatever
 * reads it, lays it out or colours it, and a `String` is no longer than that.
 */

/** The most code units in a leaf. */
private const val LEAF = 1024

/** How long the leaves of a text made all at once are: with room to be typed into before they are cut. */
private const val CUT = 768

/** The most children of a branch. */
private const val FAN = 16

private sealed interface Node {
	val chars: Long
	val feeds: Int
	val height: Int
}

private class Leaf(
	val text: String,
	override val feeds: Int,
) : Node {
	constructor(text: String) : this(text, text.count { it == '\n' })

	override val chars: Long get() = text.length.toLong()
	override val height: Int get() = 0
}

/**
 * A short piece of a text to be made all at once ([Rope.of]): no longer than a leaf may be, with how many line
 * feeds it has, which whoever read it counted as it was read.
 */
class Piece(
	val text: String,
	val feeds: Int,
) {
	init {
		require(text.length <= LEAF) {
			"a piece of ${text.length} code units is longer than a leaf"
		}
	}

	companion object {
		/** How long the pieces of a text made all at once are best cut: with room to be typed into. */
		const val LENGTH = CUT
	}
}

/** [leaves], in their order, as a tree: as many levels of branches over them as it takes to have one at the top. */
private fun raised(leaves: List<Node>): Node {
	var level = leaves

	while (level.size > 1)
		// Each a list of its own: the one chunking hands over is used again for the next.
		level = level.chunked(FAN) { Branch(it.toList()) }

	return level[0]
}

private class Branch(
	val children: List<Node>,
) : Node {
	/** How many code units, and how many line feeds, there are up to the end of each child. */
	val ends = LongArray(children.size)
	val fed = IntArray(children.size)

	override val height: Int = children[0].height + 1

	init {
		var chars = 0L
		var feeds = 0

		for (index in children.indices) {
			chars += children[index].chars
			// More lines than an `Int` counts are no text a rope can be: said, and not counted wrongly.
			feeds = Math.addExact(feeds, children[index].feeds)
			ends[index] = chars
			fed[index] = feeds
		}
	}

	override val chars: Long get() = ends[ends.size - 1]
	override val feeds: Int get() = fed[fed.size - 1]

	/** Which child [offset] is in: the one that begins there, where it is between two, and the last at the end. */
	fun holding(offset: Long): Int {
		var index = 0

		while (index < children.size - 1 && offset >= ends[index])
			index++

		return index
	}

	/** Which child the [feed]th line feed is in, the first being 1. */
	fun feeding(feed: Int): Int {
		var index = 0

		while (fed[index] < feed)
			index++

		return index
	}

	fun begun(index: Int): Long =
		if (index == 0)
			0
		else
			ends[index - 1]

	fun fedBefore(index: Int): Int =
		if (index == 0)
			0
		else
			fed[index - 1]
}

/** [text] as a tree, made all at once. */
private fun built(text: CharSequence): Node {
	if (text.length <= LEAF)
		return Leaf(text.toString())

	return raised(
		(0 until text.length step CUT).map {
			Leaf(text.substring(it, minOf(it + CUT, text.length)))
		},
	)
}

/** [nodes], all as high as each other, as one node: none where there are none. */
private fun gathered(nodes: List<Node>): Node? =
	when (nodes.size) {
		0 -> null
		1 -> nodes[0]
		else -> Branch(nodes)
	}

/** As many children as two branches may have between them, as one branch or two. */
private fun packed(children: List<Node>): List<Node> =
	if (children.size <= FAN)
		listOf(Branch(children))
	else
		(children.size / 2).let {
			listOf(
				Branch(children.subList(0, it).toList()),
				Branch(children.subList(it, children.size).toList()),
			)
		}

/**
 * [left] and then [right] as one node or two, each as high as the higher of them. Along the seam between them, what
 * is short is made one with its neighbour.
 */
private fun level(left: Node, right: Node): List<Node> =
	when {
		left is Leaf && right is Leaf ->
			when {
				left.text.length + right.text.length <= LEAF -> listOf(Leaf(left.text + right.text))
				// A sliver beside a full leaf: the two cut again in the middle.
				minOf(left.text.length, right.text.length) < LEAF / 4 ->
					(left.text + right.text).let {
						listOf(Leaf(it.substring(0, it.length / 2)), Leaf(it.substring(it.length / 2)))
					}
				else -> listOf(left, right)
			}
		left is Branch && right is Branch && left.height == right.height ->
			packed(
				left.children.dropLast(1) +
					level(left.children.last(), right.children.first()) +
					right.children.drop(1),
			)
		left is Branch && left.height > right.height ->
			packed(left.children.dropLast(1) + level(left.children.last(), right))
		right is Branch ->
			packed(level(left, right.children.first()) + right.children.drop(1))
		else -> error("a leaf is no higher than anything")
	}

/** [left] and then [right] as one tree; either may be nothing. */
private fun joined(left: Node?, right: Node?): Node? =
	when {
		left == null -> right
		right == null -> left
		else -> gathered(level(left, right))
	}

/** What of [node] is before [at], and what is from it on. */
private fun split(node: Node, at: Long): Pair<Node?, Node?> =
	when {
		at <= 0 -> null to node
		at >= node.chars -> node to null
		// Within the leaf, which the two lines above say: a place in a string.
		node is Leaf ->
			at.toInt().let { Leaf(node.text.substring(0, it)) to Leaf(node.text.substring(it)) }
		node is Branch -> {
			val index = node.holding(at)
			val (before, after) = split(node.children[index], at - node.begun(index))

			joined(gathered(node.children.take(index)), before) to
				joined(after, gathered(node.children.drop(index + 1)))
		}
		else -> error("a node is a leaf or a branch")
	}

/**
 * A tree walked a node at a time from one end, by whoever reads it choosing at each node to step past all of it or
 * into it. Kept to the one comparison it serves, which is why it is changed as it goes.
 */
private class Walk(
	root: Node,
	private val backward: Boolean,
) {
	private val branches = ArrayList<Branch>()
	private val places = ArrayList<Int>()

	/** The node that is next, none of it read yet: null past the end. */
	var node: Node? = root
		private set

	private fun child(of: Branch, place: Int): Node =
		of.children[
			if (backward)
				of.children.size - 1 - place
			else
				place,
		]

	/** Past the node that is next, whatever is in it. */
	fun past() {
		while (branches.isNotEmpty()) {
			val branch = branches.last()
			val place = places.removeLast() + 1

			if (place < branch.children.size) {
				places += place
				node = child(branch, place)

				return
			}
			branches.removeLast()
		}
		node = null
	}

	/** Into [branch], which is the node that is next: to the first of its children. */
	fun into(branch: Branch) {
		branches += branch
		places += 0
		node = child(branch, 0)
	}
}

/**
 * How many code units [left] and [right] begin with alike, or end with alike where it is [backward] they are read.
 * Whatever the two share, a leaf or a whole branch of leaves, is stepped past and not read, so two texts made from
 * one another are compared in the time it takes to find where they part, however long they are.
 */
private fun shared(left: Node, right: Node, backward: Boolean): Long {
	val lefts = Walk(left, backward)
	val rights = Walk(right, backward)
	// How much of each side's next node, a leaf, is read already.
	var into = 0
	var along = 0
	var alike = 0L

	while (true) {
		val one = lefts.node ?: return alike
		val other = rights.node ?: return alike

		when {
			one === other && into == along -> {
				alike += one.chars - into
				into = 0
				along = 0
				lefts.past()
				rights.past()
			}
			// A branch is gone into where the other side is part way through a leaf, or is no higher than it.
			one is Branch && (into != along || other !is Branch || one.height >= other.height) ->
				lefts.into(one)
			other is Branch -> rights.into(other)
			one is Leaf && other is Leaf -> {
				val ones = one.text
				val others = other.text
				val run = minOf(ones.length - into, others.length - along)

				for (step in 0 until run) {
					val differs =
						if (backward)
							ones[ones.length - 1 - into - step] !=
								others[others.length - 1 - along - step]
						else
							ones[into + step] != others[along + step]

					if (differs)
						return alike + step
				}
				alike += run
				into += run
				along += run
				if (into == ones.length) {
					into = 0
					lefts.past()
				}
				if (along == others.length) {
					along = 0
					rights.past()
				}
			}
			else -> error("a node is a leaf or a branch")
		}
	}
}

/**
 * Where two texts differ: what was from [from] to [until] of the one is [put] code units of the other, from [from]
 * of it.
 */
@Immutable
data class Differing(
	val from: Long,
	val until: Long,
	val put: Long,
) {
	/** How much longer the other text is. */
	val grown: Long get() = put - (until - from)
}

/** A leaf of a rope and where in the rope it begins. */
internal class Held(
	val text: String,
	val begins: Long,
)

/**
 * What of [rope] is from [from], [length] code units of it, as a `CharSequence`: read where it is and not copied,
 * for what reads a text through one (a pattern sought, a word's edges). The leaf last read is kept, so that reading
 * along it costs a walk down the tree once a leaf and not once a character; whichever thread reads it keeps its own
 * or another's, which is the same leaf either way.
 */
private class Window(
	private val rope: Rope,
	private val from: Long,
	override val length: Int,
) : CharSequence {
	private var held: Held? = null

	override fun get(index: Int): Char {
		if (index !in 0 until length)
			throw IndexOutOfBoundsException("$index of $length")

		val at = from + index
		val leaf =
			held?.takeIf { at >= it.begins && at - it.begins < it.text.length }
				?: rope.holding(at).also { held = it }

		return leaf.text[(at - leaf.begins).toInt()]
	}

	override fun subSequence(startIndex: Int, endIndex: Int): CharSequence {
		if (startIndex !in 0..endIndex || endIndex > length)
			throw IndexOutOfBoundsException("$startIndex..$endIndex of $length")

		return Window(rope, from + startIndex, endIndex - startIndex)
	}

	override fun toString(): String = rope.slice(from, from + length)
}

@Immutable
class Rope private constructor(
	private val root: Node,
) {
	/** How many UTF-16 code units long it is. */
	val length: Long get() = root.chars

	/** How many lines it has: one more than it has line feeds, so a text that ends with one ends with an empty line. */
	val lines: Int get() = root.feeds + 1

	fun isEmpty(): Boolean = root.chars == 0L

	fun isNotEmpty(): Boolean = root.chars != 0L

	/** The leaf [offset] is in, which is within the text. */
	internal fun holding(offset: Long): Held {
		var node = root
		var within = offset

		while (node is Branch) {
			val child = node.holding(within)

			within -= node.begun(child)
			node = node.children[child]
		}

		return Held((node as Leaf).text, offset - within)
	}

	operator fun get(index: Long): Char {
		if (index !in 0 until length)
			throw IndexOutOfBoundsException("$index of $length")

		var node = root
		var offset = index

		while (node is Branch) {
			val child = node.holding(offset)

			offset -= node.begun(child)
			node = node.children[child]
		}

		// Within the leaf the walk came down to.
		return (node as Leaf).text[offset.toInt()]
	}

	/** The character at [index], counted as a string counts: for a place found in one. */
	operator fun get(index: Int): Char = get(index.toLong())

	/**
	 * What is from [from] to [until], as a text of its own: made of what this is made of, and so of any length,
	 * where [slice] copies what it gives and gives no more than a string holds.
	 */
	fun part(from: Long, until: Long): Rope =
		when {
			from == 0L && until == length -> this
			else -> replaced(until, length, "").replaced(0L, from, "")
		}

	/** The character at [index]: none, where that is outside the text. */
	fun getOrNull(index: Long): Char? =
		if (index in 0 until length)
			get(index)
		else
			null

	/**
	 * What is from [from] to [until], read where it is: for whatever reads a text as a `CharSequence`, whose places
	 * are counted from [from] and in an `Int`, so it is no longer than that counts. A text is sought through, or
	 * read for its words, a stretch at a time or a line at a time, and never all at once.
	 */
	fun chars(from: Long = 0, until: Long = length): CharSequence {
		require(from in 0..until && until <= length) { "$from..$until is not within $length" }
		if (until - from > Int.MAX_VALUE)
			throw Overlong(until - from)

		return Window(this, from, (until - from).toInt())
	}

	/** What is from [from] to [until], as a string: no more than a string holds. */
	fun slice(from: Long, until: Long): String {
		require(from in 0..until && until <= length) { "$from..$until is not within $length" }
		if (until - from > Int.MAX_VALUE)
			throw Overlong(until - from)

		return StringBuilder((until - from).toInt())
			.also {
				put(root, it, from, until)
			}.toString()
	}

	/** What is from [from] to [until], places counted as a string counts them. */
	fun slice(from: Int, until: Int): String = slice(from.toLong(), until.toLong())

	private fun put(node: Node, into: StringBuilder, from: Long, until: Long) {
		when (node) {
			// Both within the leaf, as whoever came down to it made them.
			is Leaf -> into.append(node.text, from.toInt(), until.toInt())
			is Branch -> {
				var index = node.holding(from)

				while (index < node.children.size && node.begun(index) < until) {
					val begun = node.begun(index)
					val child = node.children[index]

					put(child, into, maxOf(from - begun, 0), minOf(until - begun, child.chars))
					index++
				}
			}
		}
	}

	/** Where [line] begins, the first being 0. A line past the last is the text's end. */
	fun lineStart(line: Int): Long {
		if (line <= 0)
			return 0
		if (line >= lines)
			return length

		var node = root
		var feed = line
		var before = 0L

		while (node is Branch) {
			val child = node.feeding(feed)

			feed -= node.fedBefore(child)
			before += node.begun(child)
			node = node.children[child]
		}

		val text = (node as Leaf).text
		var at = -1

		repeat(feed) { at = text.indexOf('\n', at + 1) }

		return before + at + 1
	}

	/** Where [line] ends: before its line feed, or at the text's end. */
	fun lineEnd(line: Int): Long =
		if (line >= lines - 1)
			length
		else
			lineStart(line + 1) - 1

	/**
	 * How long [line] is, without its line feed. A line is no longer than an `Int` counts: one that is, which a
	 * file is not read with ([decoded]) and only joining the lines of a very long text makes, is said here and
	 * not counted wrongly.
	 */
	fun lineLength(line: Int): Int = Math.toIntExact(lineEnd(line) - lineStart(line))

	/** [line], without its line feed. */
	fun line(line: Int): String = slice(lineStart(line), lineEnd(line))

	/** Which line [offset] is in. An offset outside the text is its nearest end. */
	fun lineOf(offset: Long): Int {
		var node = root
		var within = offset.coerceIn(0, length)
		var fed = 0

		while (node is Branch) {
			val child = node.holding(within)

			fed += node.fedBefore(child)
			within -= node.begun(child)
			node = node.children[child]
		}

		val text = (node as Leaf).text

		return fed + (0 until within.toInt()).count { text[it] == '\n' }
	}

	fun lineOf(offset: Int): Int = lineOf(offset.toLong())

	/** Where [offset] is as lines count it. */
	fun placeOf(offset: Long): Place =
		offset.coerceIn(0, length).let { at ->
			lineOf(at).let { Place(it, Math.toIntExact(at - lineStart(it))) }
		}

	fun placeOf(offset: Int): Place = placeOf(offset.toLong())

	/** How many code units into the text [place] is: its line's end, where the column is past it. */
	fun offsetOf(place: Place): Long =
		when {
			place.line < 0 -> 0
			place.line >= lines -> length
			else ->
				(lineStart(place.line) + place.column.coerceAtLeast(0))
					.coerceAtMost(lineEnd(place.line))
		}

	/** This with what was from [from] to [until] being [text] instead. */
	fun replaced(from: Long, until: Long, text: CharSequence): Rope =
		replaced(
			from,
			until,
			if (text.isEmpty())
				null
			else
				built(text),
		)

	/** This with what was from [from] to [until] being [text] instead, which is shared and not copied. */
	fun replaced(from: Long, until: Long, text: Rope): Rope =
		replaced(
			from,
			until,
			if (text.isEmpty())
				null
			else
				text.root,
		)

	/** This with what was from [from] to [until], counted as a string counts, being [text] instead. */
	fun replaced(from: Int, until: Int, text: CharSequence): Rope =
		replaced(from.toLong(), until.toLong(), text)

	private fun replaced(from: Long, until: Long, put: Node?): Rope {
		require(from in 0..until && until <= length) { "$from..$until is not within $length" }

		if (from == until && put == null)
			return this

		val before = split(root, from).first
		val after = split(root, until).second

		return Rope(settled(joined(joined(before, put), after)))
	}

	/** This with [change] made to it. */
	fun changed(change: Change): Rope = replaced(change.from, change.until, change.text)

	/** This with [text] after it. */
	operator fun plus(text: CharSequence): Rope = replaced(length, length, text)

	/** This with [text] after it, which is shared and not copied. */
	operator fun plus(text: Rope): Rope = replaced(length, length, text)

	/**
	 * Where this and [after] differ: what is between the longest beginning and the longest end the two share,
	 * neither edge of it inside a character of two code units. Null where they are the same text. It is found
	 * without reading what they share, where one was made from the other.
	 */
	fun differs(after: Rope): Differing? {
		if (root === after.root)
			return null

		val least = minOf(length, after.length)
		var start = shared(root, after.root, backward = false)

		if (start == least && length == after.length)
			return null
		if (start > 0 && this[start - 1].isHighSurrogate())
			start--

		var end = minOf(shared(root, after.root, backward = true), least - start)

		if (end > 0 && this[length - end].isLowSurrogate())
			end--

		return Differing(start, length - end, after.length - end - start)
	}

	/**
	 * The least change that makes this into [after] ([differs]), or null where they are the same text. What a change
	 * puts in is a string: two texts that differ by more than a string holds have no such change, which is said
	 * and not made wrongly. Whoever only asks where they differ asks [differs].
	 */
	fun differing(after: Rope): Change? =
		differs(
			after,
		)?.let { Change(it.from, it.until, after.slice(it.from, it.from + it.put)) }

	/** Whether this is the same text as [other]. */
	override fun equals(other: Any?): Boolean =
		this === other ||
			(
				other is Rope && length == other.length &&
					shared(root, other.root, backward = false) == length
			)

	/** Of its length, and of where it begins and ends: two texts that differ in the middle alone share it. */
	override fun hashCode(): Int =
		(slice(0, minOf(length, SAMPLED)) + slice(maxOf(length - SAMPLED, 0), length))
			.hashCode() * 31 + length.hashCode()

	/** The whole text as a string: null where it is more than a string holds. */
	fun whole(): String? =
		if (length <= Int.MAX_VALUE)
			slice(0, length)
		else
			null

	/**
	 * The whole text. One longer than a string holds has no string to be, which is said and not answered with
	 * something that is not the text: whoever may be given such a text asks for it [whole], or reads it a stretch
	 * at a time ([chars], [slice]).
	 */
	override fun toString(): String = whole() ?: throw Overlong(length)

	companion object {
		private const val SAMPLED = 32L

		/** No text. */
		val EMPTY = Rope(Leaf(""))

		/** [text] as a rope. */
		fun of(text: CharSequence): Rope =
			if (text.isEmpty())
				EMPTY
			else
				Rope(built(text))

		/**
		 * [pieces], in their order, as one text, made all at once: what a long text read a piece at a time, on
		 * as many threads as read it, is made of, in the time it takes to count the pieces.
		 */
		fun of(pieces: List<Piece>): Rope =
			pieces
				.filter { it.text.isNotEmpty() }
				.let { read ->
					if (read.isEmpty())
						EMPTY
					else
						Rope(raised(read.map { Leaf(it.text, it.feeds) }))
				}

		/** A tree to keep: with no branch at its top that has one child alone. */
		private fun settled(node: Node?): Node {
			var top = node ?: return EMPTY.root

			while (top is Branch && top.children.size == 1)
				top = top.children[0]

			return top
		}
	}
}

/**
 * That [length] code units of a text were asked for as one string, or to be read as one `CharSequence`, and those
 * hold no more than `Int.MAX_VALUE`: what [Rope.slice], [Rope.chars] and [Rope.toString] say of a stretch too long
 * for them. Whoever may be asked for so much says so to whoever asked, and nothing is cut short.
 */
class Overlong(
	val length: Long,
) : IllegalArgumentException("$length code units are more than a string holds")

/** How much of a text is read at a time by what looks along it for a character ([firstFrom], [lastBefore]). */
const val ALONG: Long = 1L shl 16

/**
 * The first place at or after [from], and before [until], whose character [found] says is the one: null, where
 * there is none. The text is read along a stretch at a time, where it is, so that this costs what reading a
 * string along costs, however long the text and wherever in it this looks.
 */
inline fun Rope.firstFrom(
	from: Long,
	until: Long = length,
	found: (Char) -> Boolean,
): Long? {
	val end = until.coerceAtMost(length)
	var base = from.coerceAtLeast(0)

	while (base < end) {
		val read = chars(base, minOf(end, base + ALONG))

		for (index in 0 until read.length)
			if (found(read[index]))
				return base + index
		base += read.length
	}

	return null
}

/**
 * The last place before [until], and at or after [from], whose character [found] says is the one: null, where
 * there is none. Read along backwards as [firstFrom] reads forwards.
 */
inline fun Rope.lastBefore(until: Long, from: Long = 0, found: (Char) -> Boolean): Long? {
	val start = from.coerceAtLeast(0)
	var end = until.coerceAtMost(length)

	while (end > start) {
		val base = maxOf(start, end - ALONG)
		val read = chars(base, end)

		for (index in read.length - 1 downTo 0)
			if (found(read[index]))
				return base + index
		end = base
	}

	return null
}
