package prime.memory

/*
 * Workspaces that are lent. A loop that needs somewhere to work (a buffer to read a row into, another to write
 * the changed row to) should make that once and not once a row; but a workspace kept in a field is shared by
 * whoever calls, and one handed about can be kept by whoever was handed it. Here it is lent to a block and taken
 * back when the block ends, on the thread that asked, so that two threads never have the same one, a block inside
 * a block has another, and the only way to one is to be lent it.
 */

/**
 * Workspaces of one kind, each made by [make] the first time a thread needs one more than it has, and made ready
 * by [ready] each time it is lent.
 *
 * What [use]'s block returns must not let the workspace out: return what was read from it, or a copy.
 */
class Scratch<T : Any>(
	private val make: () -> T,
	private val ready: (T) -> Unit = {},
) {
	private val free = ThreadLocal.withInitial { ArrayList<T>() }

	/** [block] with a workspace that is its alone until it ends. */
	inline fun <R> use(block: (T) -> R): R {
		val lent = lend()

		try {
			return block(lent)
		} finally {
			giveBack(lent)
		}
	}

	/** [block] with two workspaces, which are different ones: a loop's source and its destination. */
	inline fun <R> use2(block: (T, T) -> R): R =
		use { first -> use { second -> block(first, second) } }

	@PublishedApi
	internal fun lend(): T {
		val mine = free.get()
		val lent = if (mine.isEmpty()) make() else mine.removeLast()

		ready(lent)

		return lent
	}

	@PublishedApi
	internal fun giveBack(lent: T) {
		free.get().add(lent)
	}

	companion object {
		/** Growing arrays of ints, lent empty. */
		val ints: Scratch<IntBuilder> = Scratch(::IntBuilder, IntBuilder::clear)
	}
}
