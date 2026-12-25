package prime.treeview

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import kotlin.math.floor
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

/*
 * A forest laid out: where each node's box goes, and what is asked of that (which box a point is in, what is in sight,
 * the way from a root to a node, the node next to another). Nothing here draws, and nothing is measured: every box is
 * the same size, so where one goes is arithmetic, and the whole is a pure function of the forest, checked with no
 * window.
 *
 * A forest is laid out on cells, and a cell is two whole numbers. A node's level is how deep it is: a root at none,
 * its children one on. Its rank is its first child's rank, and each child after the first takes the next rank free
 * past all that came of the child before it; so a leaf has a rank to itself, and what comes of a node takes the ranks
 * from its own on, one after another, with nothing of another node's among them. The trees of a forest follow one
 * another as siblings do, a rank left empty between them.
 *
 * Which way the levels go is the forest's [Orientation], and that is all an orientation is. A tree that grows across
 * has its roots at the left, a level a column and a rank a row: a child is to the right of its parent, and siblings
 * are one under another. A tree that grows down has its roots at the top, a level a row and a rank a column: a child
 * is under its parent, and siblings are side by side. The boxes are the same size either way, so the cells are not
 * ([Grid]). Everything here is worked out the one way, by level and rank, with x the way the tree grows and y the way
 * siblings follow: which for a tree that grows across is where things are, and for one that grows down is where they
 * are with x and y changed about ([Orientation.turned]). What is asked is turned as it comes in and what is answered
 * as it goes out, and nothing between knows which way the tree grows.
 *
 * A parent is aligned with its first child, rather than centred on its children, for three reasons. A text gone on
 * from again and again is a straight line, read across as a line of text is or down as a list is, with what branched
 * off it to one side. A node only ever moves to a later rank, and only when something is added before it: a child made
 * of a leaf takes the leaf's own rank and moves nothing, so what the user was looking at stays where it was. And every
 * box is on a whole level and a whole rank, which is what lets a point or a rectangle be looked up in a level's nodes,
 * sorted by rank, without going through them all.
 *
 * Where things are is in world units: a unit is a dp at a zoom of one (viewport.kt).
 */

/** How a node's text came to be, which is what its mark shows. */
enum class NodeKind {
	/** Written by the user. */
	Written,

	/** Written by a model. */
	Completed,

	/** Anything else. */
	Other,
}

/**
 * A node of a forest, as the forest is given: [key] is which node it is, and no two share one; [parent] is the key of
 * the node it came of, and a node whose parent is null, or is no node of the forest, is a root. [label] is the line
 * its box shows, and [kind] what its mark shows.
 */
@Immutable
data class TreeNode<out K>(
	val key: K,
	val parent: K?,
	val label: String,
	val kind: NodeKind,
	/** Whether its box is marked with a star: one the user means to come back to. */
	val starred: Boolean = false,
)

/** Which way a forest grows: where a node's children are from it, and so where its siblings are. */
enum class Orientation {
	/** From left to right: the roots at the left, a child to the right of its parent, siblings one under another. */
	Across,

	/** From top to bottom: the roots at the top, a child under its parent, siblings side by side. */
	Down,
	;

	/**
	 * [point] of the world as the layout works it out, x the way the tree grows and y the way siblings follow; and a
	 * point worked out that way as it is in the world. They are the one turn: done twice, it is undone.
	 */
	internal fun turned(point: Offset): Offset =
		when (this) {
			Across -> point
			Down -> Offset(point.y, point.x)
		}

	/** [rect] turned as a point is. */
	internal fun turned(rect: Rect): Rect =
		when (this) {
			Across -> rect
			Down -> Rect(rect.top, rect.left, rect.bottom, rect.right)
		}
}

/**
 * The sizes a forest is laid out with, in world units, as they are named for a tree that grows across: how large
 * every node's box is, the room between one column and the next and between one row and the next. A box is the same
 * size whichever way the tree grows. [columnGap] is the room between a node and its children whichever way that is,
 * since it is the room their fork is drawn in; [rowGap] is the room between siblings, and side by side they are given
 * more of it ([Grid]).
 */
@Immutable
data class TreeMetrics(
	val nodeWidth: Float = 224f,
	val nodeHeight: Float = 32f,
	val columnGap: Float = 32f,
	val rowGap: Float = 8f,
) {
	init {
		require(nodeWidth > 0f && nodeHeight > 0f && columnGap > 0f && rowGap > 0f) {
			"a tree's sizes are all more than nothing: $this"
		}
	}

	/** Where the sizes that suit a type are made (treeview.kt). */
	companion object
}

/**
 * The cells a forest of [metrics] is laid out on in [orientation], by the way it grows and not by across and down: a
 * level is how deep a node is, and a rank its place along the way siblings follow one another.
 */
internal class Grid(
	metrics: TreeMetrics,
	orientation: Orientation,
) {
	private val box = orientation.turned(Offset(metrics.nodeWidth, metrics.nodeHeight))

	/** How long a box is the way the tree grows. */
	val length: Float = box.x

	/** How broad a box is the way siblings follow. */
	val breadth: Float = box.y

	/** The room between a level and the next, which a fork is drawn in. */
	val levelGap: Float = metrics.columnGap

	/** The room between a rank and the next. */
	val rankGap: Float =
		when (orientation) {
			Orientation.Across -> metrics.rowGap
			Orientation.Down -> metrics.rowGap * SIDE_BY_SIDE
		}

	/** How far a level is from the next. */
	val level: Float = length + levelGap

	/** How far a rank is from the next. */
	val rank: Float = breadth + rankGap

	private companion object {
		/**
		 * How many times further apart boxes side by side are than boxes one under another: what sets rows of text
		 * apart is too little between the end of one label and the beginning of the next.
		 */
		const val SIDE_BY_SIDE = 2f
	}
}

/** Which node next to a node: what an arrow key goes to. */
enum class Direction {
	/** The node it came of. */
	Parent,

	/** Its first child. */
	Child,

	/** The child before it of the same parent, or the root before it. */
	Previous,

	/** The child after it of the same parent, or the root after it. */
	Next,
}

/** The line between a node and one of its children. */
@Immutable
data class TreeEdge<out K>(
	val parent: K,
	val child: K,
)

/**
 * A forest laid out by [TreeLayout.of]: every node's box, and what can be asked of where they are. It is a value, and
 * never changes: a forest that changed is laid out again, as another.
 *
 * Within the module a node is a number, its place in [nodes], and [NONE] is no node; the arrays say of each node which
 * node its parent is, its first child and the siblings either side of it, and which level and rank it is in. A point
 * or a rectangle that is said to be turned is as the layout works it out ([Orientation.turned]), and any other is of
 * the world.
 */
@Immutable
class TreeLayout<K> private constructor(
	/** The forest, as it was given. */
	val nodes: PersistentList<TreeNode<K>>,
	/** The sizes it was laid out with. */
	val metrics: TreeMetrics,
	/** Which way it grows. */
	val orientation: Orientation,
	private val places: Map<K, Int>,
	internal val parent: IntArray,
	internal val child: IntArray,
	internal val before: IntArray,
	internal val after: IntArray,
	internal val depth: IntArray,
	internal val rank: IntArray,
	/** Where each level's nodes begin in [ranked], and after the last level where they all end. */
	internal val levels: IntArray,
	/** The nodes a level at a time, each level's from its first rank on. */
	internal val ranked: IntArray,
	/** The first root, which the others follow as siblings do. */
	internal val first: Int,
	ranks: Int,
) {
	/** The cells it is laid out on. */
	internal val grid: Grid = Grid(metrics, orientation)

	/** How many levels there are: one more than the deepest node is deep. */
	internal val levelCount: Int get() = levels.size - 1

	/** What holds every box: from the first root's corner, at nothing, to the last level and the last rank. */
	val bounds: Rect =
		if (nodes.isEmpty())
			Rect.Zero
		else
			orientation.turned(
				Rect(
					0f,
					0f,
					levelCount * grid.level - grid.levelGap,
					ranks * grid.rank - grid.rankGap,
				),
			)

	/** Whether [key] is a node of the forest. */
	operator fun contains(key: K): Boolean = key in places

	/** The box of [key]; none, where it is no node of the forest. */
	fun rectOf(key: K): Rect? = places[key]?.let(::rect)

	/** The node whose box [point] is in. */
	fun nodeAt(point: Offset): K? = keyOf(at(point))

	/** The nodes whose boxes are at least partly in [rect], a level at a time, each from its first rank on. */
	fun nodesIn(rect: Rect): List<K> = buildList { eachNodeIn(rect) { add(nodes[it].key) } }

	/**
	 * The edges whose lines touch [rect], by the level of the child, each level's from its first rank on. A first
	 * child's line is straight on from its parent, the way the tree grows; a later child's comes along from the line
	 * of the child before it, half way between the levels, and then on. So the lines to a node's children are one
	 * fork between them, and none of it is drawn twice.
	 */
	fun edgesIn(rect: Rect): List<TreeEdge<K>> =
		buildList { eachEdgeIn(rect) { add(TreeEdge(nodes[parent[it]].key, nodes[it].key)) } }

	/** The way to [key] from the root of its tree, both among them; nothing, where it is no node of the forest. */
	fun pathTo(key: K): List<K> =
		places[key]?.let { line(it).map { node -> nodes[node].key } }.orEmpty()

	/**
	 * The nodes on the way from [from] to [to] through the tree, both among them: back to the nearest node both were
	 * made from, and on from it. Only the two themselves, where they are in different trees; nothing, where either
	 * is no node of the forest.
	 */
	fun between(from: K, to: K): List<K> {
		val back = line(places[from] ?: return emptyList())
		val on = line(places[to] ?: return emptyList())
		val shared = back.zip(on).takeWhile { (one, other) -> one == other }.size

		return if (shared == 0)
			listOf(from, to)
		else
			(back.drop(shared - 1).reversed() + on.drop(shared)).map { nodes[it].key }
	}

	/** The root of the tree [key] is in. */
	fun rootOf(key: K): K? {
		var at = places[key] ?: return null

		while (parent[at] != NONE)
			at = parent[at]

		return nodes[at].key
	}

	/** The node next to [key] in [direction]; none, where there is none that way. */
	fun neighbour(key: K, direction: Direction): K? =
		places[key]?.let {
			keyOf(
				when (direction) {
					Direction.Parent -> parent[it]
					Direction.Child -> child[it]
					Direction.Previous -> before[it]
					Direction.Next -> after[it]
				},
			)
		}

	/** Which node [key] is; [NONE], where it is none. */
	internal fun indexOf(key: K): Int = places[key] ?: NONE

	internal fun keyOf(node: Int): K? =
		if (node == NONE)
			null
		else
			nodes[node].key

	/** How far the way the tree grows [node]'s box begins. */
	internal fun along(node: Int): Float = depth[node] * grid.level

	/** How far the way siblings follow [node]'s box begins. */
	internal fun over(node: Int): Float = rank[node] * grid.rank

	/** How far the way siblings follow the middle of [node]'s box is, which is where its lines meet it. */
	internal fun middle(node: Int): Float = over(node) + grid.breadth / 2

	internal fun rect(node: Int): Rect =
		orientation.turned(
			Rect(
				along(node),
				over(node),
				along(node) + grid.length,
				over(node) + grid.breadth,
			),
		)

	/** The nodes from the root of [node]'s tree to [node], the node at each depth in turn. */
	internal fun line(node: Int): IntArray {
		val line = IntArray(depth[node] + 1)
		var at = node

		for (place in line.indices.reversed()) {
			line[place] = at
			at = parent[at]
		}

		return line
	}

	/** The node whose box [point] is in; [NONE], where it is in none. No two boxes overlap, so it is in one at most. */
	internal fun at(point: Offset): Int {
		val turned = orientation.turned(point)
		val ranks = ranksNear(turned.y, turned.y)

		for (level in levelsNear(turned.x, turned.x)) {
			var at = seek(level, ranks.first)

			while (at < levels[level + 1] && rank[ranked[at]] <= ranks.last) {
				val node = ranked[at++]

				if (turned.x >= along(node) && turned.x < along(node) + grid.length &&
					turned.y >= over(node) && turned.y < over(node) + grid.breadth
				)
					return node
			}
		}

		return NONE
	}

	/** [action] done for each node whose box is at least partly in [rect]. */
	internal inline fun eachNodeIn(rect: Rect, action: (Int) -> Unit) {
		val turned = orientation.turned(rect)
		val ranks = ranksNear(turned.top, turned.bottom)

		for (level in levelsNear(turned.left, turned.right)) {
			var at = seek(level, ranks.first)

			while (at < levels[level + 1] && rank[ranked[at]] <= ranks.last) {
				val node = ranked[at++]

				if (boxMeets(node, turned))
					action(node)
			}
		}
	}

	/** [action] done for each node the line to which, from its parent's fork, touches [rect]. */
	internal inline fun eachEdgeIn(rect: Rect, action: (Int) -> Unit) {
		val turned = orientation.turned(rect)
		val ranks = ranksNear(turned.top, turned.bottom)
		val near = levelsNear(turned.left, turned.right)

		// A root has no line to it, and the first level is all roots.
		for (level in near.first.coerceAtLeast(1)..near.last) {
			var at = seek(level, ranks.first)

			while (at < levels[level + 1]) {
				val node = ranked[at++]

				if (edgeMeets(node, turned))
					action(node)
				// The line to a node comes along from the sibling before it, and all that came of that sibling is
				// between them: so of the nodes past these ranks, only the first has a line that reaches back into them.
				if (rank[node] > ranks.last)
					break
			}
		}
	}

	/** Whether [node]'s box and [turned] overlap. */
	internal fun boxMeets(node: Int, turned: Rect): Boolean =
		along(node) < turned.right && turned.left < along(node) + grid.length &&
			over(node) < turned.bottom && turned.top < over(node) + grid.breadth

	/** Whether the line to [node], which is not a root, touches [turned]: [edgeOf], without making it. */
	internal fun edgeMeets(node: Int, turned: Rect): Boolean {
		val elder = before[node]
		val y = middle(node)
		val on = y >= turned.top && y <= turned.bottom && along(node) >= turned.left

		if (elder == NONE)
			return on && along(parent[node]) + grid.length <= turned.right

		val fork = fork(node)
		val over = fork >= turned.left && middle(elder) <= turned.bottom && y >= turned.top

		return fork <= turned.right && (on || over)
	}

	/**
	 * The corners of the line to [node], which is not a root. A first child's is straight on the way the tree grows,
	 * from the middle of its parent's far edge to the middle of its own near edge: from right edge to left in a tree
	 * that grows across, from bottom edge to top in one that grows down. A later child's begins on the fork where the
	 * line of the child before it turned off, goes along the fork to its own rank, and then on.
	 */
	internal fun edgeOf(node: Int): List<Offset> {
		val elder = before[node]
		val end = Offset(along(node), middle(node))

		val corners =
			if (elder == NONE)
				listOf(Offset(along(parent[node]) + grid.length, end.y), end)
			else
				listOf(Offset(fork(node), middle(elder)), Offset(fork(node), end.y), end)

		return corners.map { orientation.turned(it) }
	}

	/**
	 * How far the way the tree grows the fork to [node] and its siblings is: half way between their level and their
	 * parent's.
	 */
	internal fun fork(node: Int): Float = along(node) - grid.levelGap / 2

	/** The levels that boxes anywhere from [low] to [high], or the lines into them, are in: no fewer, a few more. */
	internal fun levelsNear(low: Float, high: Float): IntRange {
		val first = cell(low, grid.level) - 1
		val last = cell(high, grid.level) + 1

		return first.coerceAtLeast(0)..last.coerceAtMost(levelCount - 1)
	}

	/** The ranks that boxes anywhere from [low] to [high] are in: no fewer, a few more. */
	internal fun ranksNear(low: Float, high: Float): IntRange =
		(cell(low, grid.rank) - 1)..(cell(high, grid.rank) + 1)

	/** Where in [ranked] the first node of [level] at [rank] or past it is: the level's end, where there is none. */
	internal fun seek(level: Int, rank: Int): Int {
		var low = levels[level]
		var high = levels[level + 1]

		while (low < high) {
			val middle = (low + high) ushr 1

			if (this.rank[ranked[middle]] < rank)
				low = middle + 1
			else
				high = middle
		}

		return low
	}

	companion object {
		/** No node: what a root's parent is, a leaf's child, and the sibling beyond the first and the last. */
		internal const val NONE = -1

		/** How many ranks are left empty between one tree of a forest and the next. */
		private const val RANKS_BETWEEN = 1

		/** Further than any tree reaches, in levels or ranks: where what is off the scale is counted as being. */
		private const val FAR = 1e9f

		/** Which level or rank, each [pitch] from the next, [at] is in. */
		private fun cell(at: Float, pitch: Float): Int =
			floor(at / pitch).coerceIn(-FAR, FAR).toInt()

		/**
		 * [nodes] laid out with [metrics], growing the way [orientation] says: the children of each node in the order
		 * they are given in, and the roots too. It takes a time in proportion to how many nodes there are, and no more room for a deep tree than for a
		 * shallow one. Nodes that are each other's ancestors, which is no forest, are laid out all the same: the first
		 * given of them is taken for a root.
		 */
		fun <K> of(
			nodes: List<TreeNode<K>>,
			metrics: TreeMetrics = TreeMetrics(),
			orientation: Orientation = Orientation.Across,
		): TreeLayout<K> {
			val given = nodes.toPersistentList()
			val count = given.size
			val places = HashMap<K, Int>(count * 2)

			given.forEachIndexed { node, one ->
				require(places.put(one.key, node) == null) { "two nodes of a forest are ${one.key}" }
			}

			val parent = IntArray(count)

			given.forEachIndexed { node, one ->
				parent[node] = one.parent?.let(places::get) ?: NONE
			}

			// A node that is its own ancestor hangs from no root. Each node is walked up from once, as far as a node
			// walked before: a walk that comes back to a node of its own has gone round a ring, which is cut there.
			val walked = IntArray(count)

			for (start in 0 until count) {
				var at = start

				while (at != NONE && walked[at] == 0) {
					walked[at] = start + 1
					at = parent[at]
				}
				if (at != NONE && walked[at] == start + 1)
					parent[at] = NONE
			}

			// Each node's children, and the roots, as a chain from the first to the last in the order given.
			val child = IntArray(count) { NONE }
			val before = IntArray(count) { NONE }
			val after = IntArray(count) { NONE }
			val youngest = IntArray(count) { NONE }
			var first = NONE
			var last = NONE

			for (node in 0 until count) {
				val of = parent[node]
				val elder =
					if (of == NONE)
						last
					else
						youngest[of]

				before[node] = elder
				when {
					elder != NONE -> after[elder] = node
					of != NONE -> child[of] = node
					else -> first = node
				}
				if (of == NONE)
					last = node
				else
					youngest[of] = node
			}

			// Through each tree, a node before what came of it, by following the chains and never by calling itself: a
			// node is given the next free rank as it is come to, and a leaf uses that rank up.
			val depth = IntArray(count)
			val rank = IntArray(count)
			val order = IntArray(count)
			var ranks = 0
			var come = 0
			var at = first

			while (at != NONE) {
				depth[at] =
					if (parent[at] == NONE)
						0
					else
						depth[parent[at]] + 1
				rank[at] = ranks
				order[come++] = at

				if (child[at] != NONE) {
					at = child[at]
				} else {
					ranks++
					while (at != NONE && after[at] == NONE)
						at = parent[at]
					if (at != NONE) {
						if (parent[at] == NONE)
							ranks += RANKS_BETWEEN
						at = after[at]
					}
				}
			}

			// The nodes of each level, by rank: a node is come to before any other of its depth at a later rank.
			val levels = IntArray((depth.maxOrNull() ?: -1) + 2)

			for (deep in depth)
				levels[deep + 1]++
			for (level in 1 until levels.size)
				levels[level] += levels[level - 1]

			val filled = levels.copyOf()
			val ranked = IntArray(count)

			for (node in order)
				ranked[filled[depth[node]]++] = node

			return TreeLayout(
				given,
				metrics,
				orientation,
				places,
				parent,
				child,
				before,
				after,
				depth,
				rank,
				levels,
				ranked,
				first,
				ranks,
			)
		}
	}
}
