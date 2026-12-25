package prime.treeview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.random.Random
import kotlin.time.measureTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Where a forest's boxes go, checked on random forests against what is true of every tree laid out this way, and
 * against going through every node where the layout looks one up: each of them growing across and growing down. What
 * is true of a tree by the way it grows is checked of its boxes turned ([laid]), and where that puts them in the world
 * is checked on a forest small enough to work out by hand.
 */
class LayoutTest {
	/** A forest as the tests work out what is so of it, from what was given alone and nothing of the layout's. */
	private class Given(
		val nodes: List<TreeNode<Int>>,
	) {
		private val keys = nodes.map { it.key }.toSet()

		/** The node each node came of, where that is a node of the forest. */
		val parent: Map<Int, Int> =
			nodes.filter { it.parent in keys }.associate { it.key to it.parent!! }

		val roots: List<Int> = nodes.map { it.key }.filter { it !in parent }

		/** Each node's children, in the order given. */
		val children: Map<Int, List<Int>> =
			nodes.map { it.key }.filter { it in parent }.groupBy { parent.getValue(it) }

		/** The siblings of [key], itself among them, in the order given: the roots, where it is one. */
		fun siblings(key: Int): List<Int> = parent[key]?.let(children::getValue) ?: roots

		fun pathTo(key: Int): List<Int> =
			generateSequence(key) { parent[it] }.toList().reversed()
	}

	/** Forests of several sizes and shapes: bushy and stringy, in order and not, with parents that are not there. */
	private fun forests(): List<Given> =
		(1..40).map { seed ->
			val random = Random(seed)

			Given(
				forest(
					random,
					count = 1 + random.nextInt(300),
					roots = listOf(0f, 0.04f, 0.3f)[seed % 3],
					near = listOf(1, 3, 12, 300)[seed % 4],
					dangling = if (seed % 5 == 0) 0.1f else 0f,
					shuffled = seed % 2 == 0,
				),
			)
		}

	private fun each(test: (Given, TreeLayout<Int>) -> Unit) =
		Orientation.entries.forEach { orientation ->
			forests().forEach { test(it, TreeLayout.of(it.nodes, orientation = orientation)) }
		}

	private fun <K> TreeLayout<K>.box(key: K): Rect =
		requireNotNull(rectOf(key)) {
			"no box for $key"
		}

	/**
	 * The box of [key] as it would be if the tree grew across: its left and right how far the way the tree grows it
	 * is, and its top and bottom how far the way siblings follow.
	 */
	private fun TreeLayout<Int>.laid(key: Int): Rect = orientation.turned(box(key))

	/** A rectangle somewhere about [layout], of any size from a point's to the whole forest's. */
	private fun Random.rectAbout(layout: TreeLayout<*>): Rect {
		val about = layout.bounds.inflate(100f)

		val corner =
			Offset(
				about.left + nextFloat() * about.width,
				about.top + nextFloat() * about.height,
			)

		val reach = if (nextInt(4) == 0) 1f else 0.2f

		return Rect(
			corner.x,
			corner.y,
			corner.x + nextFloat() * about.width * reach,
			corner.y + nextFloat() * about.height * reach,
		)
	}

	@Test
	fun noTwoBoxesOverlap_AndTheBoundsHoldThemAll() =
		each { given, layout ->
			val boxes = given.nodes.map { layout.box(it.key) }

			for (one in boxes.indices) {
				assertTrue(layout.bounds.contains(boxes[one].topLeft), "the bounds hold box $one")
				assertTrue(
					boxes[one].right <= layout.bounds.right && boxes[one].bottom <= layout.bounds.bottom,
					"the bounds hold box $one",
				)
				for (other in 0 until one)
					assertFalse(boxes[one].overlaps(boxes[other]), "boxes $one and $other overlap")
			}
		}

	@Test
	fun aChildIsALevelOnFromItsParent_ByTheGapBetweenLevels() =
		each { given, layout ->
			for ((child, parent) in given.parent)
				assertEquals(
					layout.laid(parent).right + layout.metrics.columnGap,
					layout.laid(child).left,
					0.01f,
				)
			for (root in given.roots)
				assertEquals(0f, layout.laid(root).left)
		}

	@Test
	fun siblingsKeepTheirOrderRankAfterRank_TheFirstLevelWithItsParent() =
		each { given, layout ->
			for ((parent, children) in given.children) {
				assertEquals(layout.laid(parent).top, layout.laid(children.first()).top)
				for ((elder, younger) in children.zipWithNext())
					assertTrue(layout.laid(elder).bottom < layout.laid(younger).top)
			}
			for ((elder, younger) in given.roots.zipWithNext())
				assertTrue(layout.laid(elder).bottom < layout.laid(younger).top)
		}

	@Test
	fun whatCameOfANodeIsAmongNothingOfItsSiblings_AndTreesAreFurtherApartThanRanks() =
		each { given, layout ->
			// How far, the way siblings follow, each node and all that came of it reach: worked out from the leaves up.
			val foot = HashMap<Int, Float>()

			val deepestFirst =
				given.nodes
					.map { it.key }
					.sortedByDescending { given.pathTo(it).size }

			for (key in deepestFirst)
				foot[key] =
					maxOf(
						layout.laid(key).bottom,
						given.children[key].orEmpty().maxOfOrNull(foot::getValue) ?: 0f,
					)

			// A node is at the beginning of all that came of it, and the sibling after it begins past all of that.
			for (key in deepestFirst) {
				val siblings = given.siblings(key)
				val next = siblings.getOrNull(siblings.indexOf(key) + 1) ?: continue
				val between = layout.laid(next).top - foot.getValue(key)

				if (key in given.parent)
					assertEquals(layout.grid.rankGap, between, 0.01f)
				else
					assertTrue(between > layout.grid.rank, "trees are a rank apart, and more")
			}
		}

	@Test
	fun aTreeThatGrowsAcrossHasItsChildrenToTheRight_AndItsSiblingsOneUnderAnother() {
		val layout = TreeLayout.of(SMALL)

		assertEquals(Orientation.Across, layout.orientation)
		assertEquals(Rect(0f, 0f, 224f, 32f), layout.box("a"))
		assertEquals(Rect(256f, 0f, 480f, 32f), layout.box("b"))
		assertEquals(Rect(512f, 0f, 736f, 32f), layout.box("d"))
		assertEquals(Rect(256f, 40f, 480f, 72f), layout.box("c"))
		assertEquals(Rect(0f, 120f, 224f, 152f), layout.box("e"))
		assertEquals(Rect(0f, 0f, 736f, 152f), layout.bounds)
		assertEquals(
			listOf(Offset(224f, 16f), Offset(256f, 16f)),
			layout.edgeOf(layout.indexOf("b")),
		)
		assertEquals(
			listOf(Offset(240f, 16f), Offset(240f, 56f), Offset(256f, 56f)),
			layout.edgeOf(layout.indexOf("c")),
		)
	}

	@Test
	fun aTreeThatGrowsDownHasItsChildrenUnderIt_AndItsSiblingsSideBySide() {
		val layout = TreeLayout.of(SMALL, orientation = Orientation.Down)

		// The root at the top, its first child right under it and that one's under that; the second child beside the
		// first; and the second tree beside the first, a box's room left empty between them.
		assertEquals(Orientation.Down, layout.orientation)
		assertEquals(Rect(0f, 0f, 224f, 32f), layout.box("a"))
		assertEquals(Rect(0f, 64f, 224f, 96f), layout.box("b"))
		assertEquals(Rect(0f, 128f, 224f, 160f), layout.box("d"))
		assertEquals(Rect(240f, 64f, 464f, 96f), layout.box("c"))
		assertEquals(Rect(720f, 0f, 944f, 32f), layout.box("e"))
		assertEquals(Rect(0f, 0f, 944f, 160f), layout.bounds)

		// A box holds its own points and the room between boxes is no node's.
		assertEquals("c", layout.nodeAt(Offset(250f, 70f)))
		assertEquals("d", layout.nodeAt(Offset(0f, 128f)))
		assertNull(layout.nodeAt(Offset(230f, 70f)))
		assertNull(layout.nodeAt(Offset(100f, 50f)))
		assertNull(layout.nodeAt(Offset(500f, 10f)))
		assertEquals("e", layout.nodeAt(Offset(943f, 31f)))

		// A first child's line is straight down, from the middle of its parent's bottom edge to the middle of its own
		// top edge; a later child's comes across the fork, half way between them, and then down.
		assertEquals(
			listOf(Offset(112f, 32f), Offset(112f, 64f)),
			layout.edgeOf(layout.indexOf("b")),
		)
		assertEquals(
			listOf(Offset(112f, 48f), Offset(352f, 48f), Offset(352f, 64f)),
			layout.edgeOf(layout.indexOf("c")),
		)

		assertEquals(listOf("b", "c"), layout.nodesIn(Rect(200f, 60f, 260f, 70f)))
		assertEquals(listOf("a", "e"), layout.nodesIn(Rect(100f, 10f, 800f, 20f)))
		assertEquals(listOf(TreeEdge("a", "c")), layout.edgesIn(Rect(300f, 40f, 360f, 50f)))
		assertEquals(listOf(TreeEdge("a", "b")), layout.edgesIn(Rect(100f, 34f, 120f, 40f)))
		assertEquals(
			listOf(TreeEdge("a", "b"), TreeEdge("a", "c"), TreeEdge("b", "d")),
			layout.edgesIn(layout.bounds),
		)
	}

	@Test
	fun whichWayATreeGrowsChangesNothingOfWhichNodeIsNextToWhich() {
		val across = TreeLayout.of(SMALL)
		val down = TreeLayout.of(SMALL, orientation = Orientation.Down)

		for (node in SMALL) {
			assertEquals(across.pathTo(node.key), down.pathTo(node.key))
			assertEquals(across.rootOf(node.key), down.rootOf(node.key))
			for (direction in Direction.entries)
				assertEquals(
					across.neighbour(node.key, direction),
					down.neighbour(node.key, direction),
				)
		}
		assertEquals(listOf("a", "b", "d"), down.pathTo("d"))
		assertEquals("c", down.neighbour("b", Direction.Next))
		assertEquals("e", down.neighbour("a", Direction.Next))
	}

	@Test
	fun sideBySideBoxesAreAsLargeAsOneUnderAnother_AndFurtherApart() {
		val metrics =
			TreeMetrics(nodeWidth = 100f, nodeHeight = 20f, columnGap = 30f, rowGap = 6f)
		val across = TreeLayout.of(SMALL, metrics)
		val down = TreeLayout.of(SMALL, metrics, Orientation.Down)

		for (node in SMALL) {
			assertEquals(Size(100f, 20f), across.box(node.key).size)
			assertEquals(Size(100f, 20f), down.box(node.key).size)
		}
		// Between a node and its child, the room a fork is drawn in, whichever way that is.
		assertEquals(30f, across.box("b").left - across.box("a").right)
		assertEquals(30f, down.box("b").top - down.box("a").bottom)
		assertEquals(6f, across.box("c").top - across.box("b").bottom)
		assertEquals(12f, down.box("c").left - down.box("b").right)
	}

	@Test
	fun theSameForestIsLaidOutTheSameWay() =
		each { given, layout ->
			val again = TreeLayout.of(given.nodes.toList(), orientation = layout.orientation)

			assertEquals(layout.bounds, again.bounds)
			for (node in given.nodes)
				assertEquals(layout.rectOf(node.key), again.rectOf(node.key))
		}

	@Test
	fun aNodeWhoseParentIsNotThereIsARoot() {
		val layout =
			TreeLayout.of(
				listOf(
					TreeNode("orphan", "gone", "", NodeKind.Other),
					TreeNode("child", "orphan", "", NodeKind.Other),
					TreeNode("root", null, "", NodeKind.Other),
				),
			)

		assertEquals(listOf("orphan", "child"), layout.pathTo("child"))
		assertEquals("orphan", layout.rootOf("child"))
		assertNull(layout.neighbour("orphan", Direction.Parent))
		assertEquals("root", layout.neighbour("orphan", Direction.Next))
		assertEquals(0f, layout.rectOf("orphan")!!.left)
		assertFalse("gone" in layout)
		assertNull(layout.rectOf("gone"))
		assertEquals(emptyList<String>(), layout.pathTo("gone"))
	}

	@Test
	fun nodesThatAreEachOthersAncestorsAreLaidOutAllTheSame_TheFirstGivenARoot() {
		val layout =
			TreeLayout.of(
				listOf(
					TreeNode(1, 3, "", NodeKind.Other),
					TreeNode(2, 1, "", NodeKind.Other),
					TreeNode(3, 2, "", NodeKind.Other),
					TreeNode(4, 2, "", NodeKind.Other),
					TreeNode(5, 5, "", NodeKind.Other),
				),
			)

		assertEquals(listOf(1, 2, 3), layout.pathTo(3))
		assertEquals(listOf(1, 2, 4), layout.pathTo(4))
		assertEquals(listOf(5), layout.pathTo(5))
		assertEquals(5, layout.neighbour(1, Direction.Next))
		assertEquals(5, layout.nodesIn(layout.bounds).size)
	}

	@Test
	fun twoNodesOfOneKeyAreRefused_AndSizesOfNothing() {
		assertThrows(IllegalArgumentException::class.java) {
			TreeLayout.of(
				listOf(TreeNode(1, null, "", NodeKind.Other), TreeNode(1, null, "", NodeKind.Other)),
			)
		}
		assertThrows(IllegalArgumentException::class.java) { TreeMetrics(rowGap = 0f) }
	}

	@Test
	fun aForestOfNothingIsLaidOutAsNothing() {
		val layout = TreeLayout.of(emptyList<TreeNode<Int>>())

		assertEquals(Rect.Zero, layout.bounds)
		assertNull(layout.nodeAt(Offset.Zero))
		assertEquals(emptyList<Int>(), layout.nodesIn(Rect(-100f, -100f, 100f, 100f)))
		assertEquals(emptyList<TreeEdge<Int>>(), layout.edgesIn(Rect(-100f, -100f, 100f, 100f)))
	}

	@Test
	fun theNodeAtAPointIsTheOneWhoseBoxHoldsIt() =
		each { given, layout ->
			val random = Random(given.nodes.size)
			val about = layout.bounds.inflate(50f)

			// Anywhere about the forest; and on each box's corners, which are its own at the top left and not beyond.
			val points =
				List(400) {
					Offset(
						about.left + random.nextFloat() * about.width,
						about.top + random.nextFloat() * about.height,
					)
				} +
					given.nodes.take(50).flatMap {
						layout.box(it.key).let { box ->
							listOf(box.topLeft, box.center, box.bottomRight)
						}
					}

			for (point in points)
				assertEquals(
					given.nodes.firstOrNull { layout.box(it.key).contains(point) }?.key,
					layout.nodeAt(point),
					"at $point",
				)
		}

	@Test
	fun theNodesInARectangleAreThoseWhoseBoxesOverlapIt() =
		each { given, layout ->
			val random = Random(given.nodes.size)

			repeat(200) {
				val rect = random.rectAbout(layout)
				val found = layout.nodesIn(rect)

				assertEquals(
					given.nodes
						.map { it.key }
						.filter { layout.box(it).overlaps(rect) }
						.toSet(),
					found.toSet(),
					"in $rect",
				)
				assertEquals(found.size, found.toSet().size, "each once")
			}
		}

	/** Whether the line from [from] to [to], which is straight across or straight down, touches [rect]. */
	private fun touches(from: Offset, to: Offset, rect: Rect): Boolean =
		minOf(from.x, to.x) <= rect.right && maxOf(from.x, to.x) >= rect.left &&
			minOf(from.y, to.y) <= rect.bottom && maxOf(from.y, to.y) >= rect.top

	@Test
	fun theEdgesInARectangleAreThoseWhoseLinesTouchIt() =
		each { given, layout ->
			val random = Random(given.nodes.size)

			repeat(200) {
				val rect = random.rectAbout(layout)
				val found = layout.edgesIn(rect)

				assertEquals(
					given.parent
						.filterKeys { child ->
							layout.edgeOf(layout.indexOf(child)).zipWithNext().any { (from, to) ->
								touches(from, to, rect)
							}
						}.map { (child, parent) -> TreeEdge(parent, child) }
						.toSet(),
					found.toSet(),
					"in $rect",
				)
				assertEquals(found.size, found.toSet().size, "each once")
			}
		}

	@Test
	fun aLineGoesFromItsParentsFarEdgeToItsChildsNear_ByTheForkBetweenThem() =
		each { given, layout ->
			/** The corners of the line to [key], as they would be if the tree grew across. */
			fun lineTo(key: Int): List<Offset> =
				layout.edgeOf(layout.indexOf(key)).map { layout.orientation.turned(it) }

			for ((child, parent) in given.parent) {
				val line = lineTo(child)
				val elder = given.siblings(child).let { it.getOrNull(it.indexOf(child) - 1) }

				// Every piece of it is straight across or straight down, and it ends at the middle of the child's near
				// edge: its left in a tree that grows across, its top in one that grows down.
				for ((from, to) in line.zipWithNext())
					assertTrue(from.x == to.x || from.y == to.y)
				assertEquals(layout.laid(child).centerLeft, line.last())
				assertEquals(
					when (layout.orientation) {
						Orientation.Across -> layout.box(child).centerLeft
						Orientation.Down -> layout.box(child).topCenter
					},
					layout.edgeOf(layout.indexOf(child)).last(),
				)

				if (elder == null) {
					assertEquals(layout.laid(parent).centerRight, line.first())
				} else {
					// It goes on from where the line of the child before it turned: the lines of a fork are one line.
					val turned = lineTo(elder).dropLast(1).last()

					assertEquals(turned.y, line.first().y)
					assertEquals(layout.laid(child).left - layout.metrics.columnGap / 2, line.first().x)
				}
			}
		}

	@Test
	fun theWayToANodeAndTheNodesNextToItAreAsTheForestSays() =
		each { given, layout ->
			for (node in given.nodes) {
				val key = node.key
				val siblings = given.siblings(key)
				val place = siblings.indexOf(key)

				assertEquals(given.pathTo(key), layout.pathTo(key))
				assertEquals(given.pathTo(key).first(), layout.rootOf(key))
				assertEquals(given.parent[key], layout.neighbour(key, Direction.Parent))
				assertEquals(given.children[key]?.first(), layout.neighbour(key, Direction.Child))
				assertEquals(siblings.getOrNull(place - 1), layout.neighbour(key, Direction.Previous))
				assertEquals(siblings.getOrNull(place + 1), layout.neighbour(key, Direction.Next))
			}
			assertNull(layout.neighbour(-7, Direction.Parent))
		}

	@Test
	fun aHundredThousandNodesAreLaidOutAndLookedUpInNoTime() =
		Orientation.entries.forEach(::aHundredThousandNodesAreLaidOutAndLookedUpInNoTime)

	private fun aHundredThousandNodesAreLaidOutAndLookedUpInNoTime(
		orientation: Orientation,
	) {
		val nodes = forest(Random(7), 100_000, roots = 0.0005f, near = 40)

		// Once before it is timed, so that what is timed is the layout and not the JVM coming to it.
		TreeLayout.of(nodes, orientation = orientation)

		lateinit var layout: TreeLayout<Int>
		val laidOut = measureTime { layout = TreeLayout.of(nodes, orientation = orientation) }

		// What a window has in sight, asked for all over the forest: each is a few hundred nodes, however many there are.
		val random = Random(7)
		var found = 0

		val asked =
			measureTime {
				repeat(10_000) {
					// About a node, since most of what holds a forest this size is empty.
					val corner = layout.rectOf(random.nextInt(nodes.size))!!.center - Offset(960f, 540f)
					val sight = Rect(corner.x, corner.y, corner.x + 1920f, corner.y + 1080f)

					found += layout.nodesIn(sight).size + layout.edgesIn(sight).size
					layout.nodeAt(corner)
				}
			}

		println("treeview: 100000 nodes growing $orientation laid out in $laidOut")
		println("treeview: 10000 windows of them, ${found / 10_000} things each, in $asked")
		assertEquals(100_000, layout.nodes.size)
		assertTrue(laidOut.inWholeMilliseconds < 2_000, "laid out in $laidOut")
		assertTrue(asked.inWholeMilliseconds < 5_000, "looked up in $asked")
	}

	@Test
	fun aChainTenThousandDeepIsLaidOutWithoutGoingTenThousandDeepItself() {
		lateinit var layout: TreeLayout<Int>
		val laidOut = measureTime { layout = TreeLayout.of(chain(10_000)) }

		println("treeview: a chain 10000 deep laid out in $laidOut")
		assertTrue(laidOut.inWholeMilliseconds < 2_000, "laid out in $laidOut")
		assertEquals((0 until 10_000).toList(), layout.pathTo(9_999))
		assertEquals(0, layout.rootOf(9_999))
		assertEquals(layout.metrics.nodeHeight, layout.bounds.height)
		assertEquals(
			10_000 * (layout.metrics.nodeWidth + layout.metrics.columnGap) -
				layout.metrics.columnGap,
			layout.bounds.width,
			1f,
		)
		assertEquals(9_999, layout.nodeAt(layout.rectOf(9_999)!!.center))

		// Growing down it is as deep, and one box wide.
		val down = TreeLayout.of(chain(10_000), orientation = Orientation.Down)

		assertEquals(down.metrics.nodeWidth, down.bounds.width)
		assertEquals(
			10_000 * (down.metrics.nodeHeight + down.metrics.columnGap) - down.metrics.columnGap,
			down.bounds.height,
			1f,
		)
		assertEquals(9_999, down.nodeAt(down.rectOf(9_999)!!.center))
	}

	private companion object {
		/** A root with two children, the first of which has a child of its own; and a second tree, of a root alone. */
		val SMALL: List<TreeNode<String>> =
			listOf(
				TreeNode("a", null, "", NodeKind.Written),
				TreeNode("b", "a", "", NodeKind.Completed),
				TreeNode("c", "a", "", NodeKind.Completed),
				TreeNode("d", "b", "", NodeKind.Written),
				TreeNode("e", null, "", NodeKind.Other),
			)
	}
}
