package prime.treeview

import kotlin.random.Random

/*
 * Forests to lay out and to draw: random ones, made from a seed so that a test that fails fails again, and a small one
 * that reads as a project's texts would.
 */

/**
 * A forest of [count] nodes numbered from nothing: each a root, [roots] of the time, and otherwise the child of one of
 * the [near] nodes made before it, so that the trees are deep and not only wide. A node is [dangling], that often,
 * the child of a node that is not there. [shuffled], the nodes are given in another order than they were made in, so
 * that a child may be given before its parent.
 */
internal fun forest(
	random: Random,
	count: Int,
	roots: Float = 0.04f,
	near: Int = 12,
	dangling: Float = 0f,
	shuffled: Boolean = false,
): List<TreeNode<Int>> {
	val made =
		List(count) { node ->
			val parent =
				when {
					node == 0 || random.nextFloat() < roots -> null
					random.nextFloat() < dangling -> -1 - random.nextInt(count)
					else -> random.nextInt((node - near).coerceAtLeast(0), node)
				}

			TreeNode(
				node,
				parent,
				"node $node",
				NodeKind.entries[random.nextInt(NodeKind.entries.size)],
			)
		}

	return if (shuffled) made.shuffled(random) else made
}

/** A chain of [count] nodes, each the only child of the one before. */
internal fun chain(count: Int): List<TreeNode<Int>> =
	List(count) { node ->
		TreeNode(node, (node - 1).takeIf { it >= 0 }, "node $node", NodeKind.Written)
	}

/**
 * A story begun by the user, gone on with by a model three ways, one of them changed by hand and gone on with again;
 * and a second text, which is a tree of its own.
 */
internal val STORY: List<TreeNode<String>> =
	run {
		fun written(key: String, parent: String?, label: String) =
			TreeNode(key, parent, label, NodeKind.Written)

		fun completed(key: String, parent: String?, label: String) =
			TreeNode(key, parent, label, NodeKind.Completed)

		listOf(
			written("a", null, "Once upon a time, in a village by the sea"),
			completed("b", "a", "there lived a clockmaker who had never seen a clock"),
			completed("c", "a", "the tide went out one morning and did not come back"),
			completed("d", "a", "nobody could remember whose turn it was to light the lamp"),
			written("e", "b", "there lived a clockmaker who had never seen the sea"),
			completed("f", "e", "though he could hear it from his bench"),
			completed("g", "e", "and did not much want to"),
			completed("h", "f", "On the first day of spring he put down his tools"),
			completed("i", "f", "Every hour he wound was an hour nearer to it"),
			written("j", "h", "and walked down to the harbour"),
			completed("k", "c", "The boats lay on their sides in the mud"),
			TreeNode("l", "c", "Imported from notes.txt", NodeKind.Other),
			completed("m", "k", "and the children ran out among them"),
			written("n", null, "A list of names for a cat"),
			completed("o", "n", "Biscuit, Marmalade, Professor Whiskers"),
			completed("p", "n", "Soot, Ash, Cinder, Ember"),
		)
	}
