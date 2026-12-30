package prime.linux

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantReadWriteLock
import prime.platform.Stat

/**
 * Who helps ask about a directory's entries: [width] threads at once at the most, the one that asked among them, the
 * rest whichever of [on] come to it. The one that asked waits for none of them to begin: it asks about what no
 * other has taken, so that with [on] busy the entries are asked about as they would be with no help.
 */
class Helped(
	val on: Executor,
	val width: Int,
) {
	init {
		require(width >= 1) { "asked about by $width threads" }
	}
}

/**
 * Every entry of [dir] but `.` and `..`, each asked about by `statx` under [flags] and given to [each] as its name
 * (a C string, where the kernel wrote it, for a call relative to [dir]) and what it is; what [each] makes of them,
 * in no order, less those it makes nothing of and those gone between being listed and being asked about.
 *
 * It is asked as a directory is asked quickest. Each entry is named to the kernel by its name alone under [dir],
 * which finds it in one step however deep the directory. The entries of a bufferful are asked about in the order
 * of their inodes, which on a disk are laid out by number, so that one not in memory is read from beside the
 * last. And with [helped], a bufferful large enough to be worth it is asked about by several threads at once.
 *
 * [each] is called from those threads, any of them at once, each with a [scratch] of its own for a further call
 * (what a link leads to). [beat] is called, from any of them, every so many entries: a sign that it goes on.
 */
fun <T : Any> entries(
	dir: Fd,
	flags: AtFlags,
	helped: Helped? = null,
	beat: () -> Unit = {},
	each: (name: MemorySegment, own: Stat, scratch: MemorySegment) -> T?,
): Sys<List<T>> = entries(dir, flags, helped, beat, sorted = true, each)

/** As [entries]; not [sorted], they are asked about in the order they are listed, which is there to be measured. */
internal fun <T : Any> entries(
	dir: Fd,
	flags: AtFlags,
	helped: Helped?,
	beat: () -> Unit,
	sorted: Boolean,
	each: (name: MemorySegment, own: Stat, scratch: MemorySegment) -> T?,
): Sys<List<T>> =
	// Shared, since those that help read the names where they are.
	Arena.ofShared().use { arena ->
		val buffer = DirentBuffer(arena, LISTED_BYTES)
		val own = Scratches(arena)
		val found = ArrayList<T>()

		while (true) {
			val length =
				when (val filled = buffer.fill(dir)) {
					is Sys.Ok -> filled.value
					is Sys.Failed -> return@use filled
				}

			if (length == 0)
				break
			beat()

			val listed = listed(buffer, length, sorted)
			val made = arrayOfNulls<Any?>(listed.size)
			val next = AtomicInteger()

			fun asked(scratches: Scratches) {
				while (true) {
					val from = next.getAndAdd(TAKEN_AT_ONCE)

					if (from >= listed.size)
						break
					for (at in from until minOf(listed.size, from + TAKEN_AT_ONCE)) {
						val name = buffer.segment.asSlice(nameOf(listed[at]), lengthOf(listed[at]) + 1L)
						val read = statx(dir, name, flags, scratches.own)

						if (read is Sys.Ok)
							made[at] = each(name, read.value, scratches.further)
					}
					beat()
				}
			}

			if (helped == null || helped.width == 1 || listed.size < WORTH_HELP) {
				asked(own)
			} else {
				val helping = Helping()

				repeat(helped.width - 1) {
					try {
						helped.on.execute { helping.within { asked(Scratches(arena)) } }
					} catch (refused: RejectedExecutionException) {
						// No help to be had: what it would have asked about is asked about here.
					}
				}
				helping.within { asked(own) }
				helping.over()
			}

			@Suppress("UNCHECKED_CAST")
			made.forEach { one ->
				if (one != null)
					found += one as T
			}
		}

		Sys.Ok(found)
	}

/** What one thread's calls write into: what an entry is, and room for a further call about it. */
private class Scratches(
	arena: Arena,
) {
	val own: MemorySegment = arena.allocate(STATX_SIZE, 8)
	val further: MemorySegment = arena.allocate(STATX_SIZE, 8)
}

/**
 * The asking about one bufferful by several threads: over only once every thread that began has ended, and none
 * begins after. So nothing reads the buffer once it is filled again or freed, whenever a thread that was asked to
 * help comes to it. The first thing any of them threw is thrown to the one that asked.
 */
private class Helping {
	private val lock = ReentrantReadWriteLock()
	private val thrown = AtomicReference<Throwable?>(null)
	private var over = false

	// What is thrown on another's thread would be lost there: it is kept for the thread that asked, whatever it is.
	@Suppress("ktlint:house:no-broad-catch")
	fun within(work: () -> Unit) {
		lock.readLock().lock()
		try {
			if (!over)
				work()
		} catch (failed: Throwable) {
			thrown.compareAndSet(null, failed)
		} finally {
			lock.readLock().unlock()
		}
	}

	/** Waits for those within, however long, and whatever interrupts: they are reading what is this thread's to free. */
	fun over() {
		lock.writeLock().lock()
		over = true
		lock.writeLock().unlock()
		thrown.get()?.let { throw it }
	}
}

/**
 * The entries of [buffer]'s first [length] bytes, each as one number: its inode's low bits, then where its name
 * starts and how long it is. [sorted], they are in the order of those inodes. An inode number too large for its
 * bits is ordered by what is left of it, which costs a seek and nothing else.
 */
private fun listed(buffer: DirentBuffer, length: Int, sorted: Boolean): LongArray {
	var count = 0

	buffer.forEach(length) { _, _, _, _ -> count++ }

	val listed = LongArray(count)
	var at = 0

	buffer.forEach(length) { ino, _, name, nameLength ->
		listed[at++] =
			(ino shl (NAME_BITS + LENGTH_BITS)) or (name shl LENGTH_BITS) or nameLength.toLong()
	}
	if (sorted)
		listed.sort()

	return listed
}

private fun nameOf(listed: Long): Long =
	(listed ushr LENGTH_BITS) and ((1L shl NAME_BITS) - 1)

private fun lengthOf(listed: Long): Int = (listed and ((1L shl LENGTH_BITS) - 1)).toInt()

/** A name is 255 bytes at the most. */
private const val LENGTH_BITS = 8

/** Where a name starts in a buffer of [LISTED_BYTES]. */
private const val NAME_BITS = 16

private const val LISTED_BYTES = 1 shl NAME_BITS

/** How many entries a thread takes at a time: few enough that the threads end together, many enough to be cheap. */
private const val TAKEN_AT_ONCE = 64

/** How many entries a bufferful holds before help is asked for: fewer are as soon asked about by one thread. */
private const val WORTH_HELP = 256
