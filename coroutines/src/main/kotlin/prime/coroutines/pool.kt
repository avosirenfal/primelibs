package prime.coroutines

import java.util.concurrent.LinkedTransferQueue
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel

/**
 * How soon work is done when there is more of it than threads: the lower [rank] first, and the earlier asked among
 * equals. A coroutine carries it in its context (`launch(pool.compute + Rank.SEEN)`), and what it launches carries
 * it on.
 */
data class Rank(
	val rank: Int,
) : AbstractCoroutineContextElement(Rank) {
	companion object Key : CoroutineContext.Key<Rank> {
		/** What someone is looking at and waiting for. */
		val SEEN = Rank(0)

		/** What is done unless something says otherwise. */
		val USUAL = Rank(100)

		/** What nobody waits for: a whole disk read, a store compacted. */
		val BULK = Rank(200)
	}
}

/**
 * A process's background threads, in the two kinds there are, kept apart so that neither can take the other's:
 *
 * - [compute], for work that uses a core while it runs. It has as many threads as the machine has cores, less the
 *   ones [beside] says are someone else's (the thread that draws frames): however much is asked of it, that thread
 *   finds a core free, by there being no more threads than that and not by any priority the system may or may not
 *   honour. What is asked is done in the order of its [Rank].
 * - [waiting], for work that spends its time waiting in the system (a file read, a folder listed). A thread that
 *   waits uses no core, so these are not counted against the cores; there are at most [most] of them, made as they
 *   are needed and let go when idle, and what is asked beyond that waits its turn in the order asked.
 *
 * Work that waits must not be put on [compute]: it would hold a core's thread from work that needs one.
 */
class Pool(
	cores: Int = Runtime.getRuntime().availableProcessors(),
	/** How many cores are left to threads that are not this pool's. */
	beside: Int = 1,
	/** The most threads that may be waiting in the system at once. */
	val most: Int = 256,
	private val name: String = "pool",
) : AutoCloseable {
	/** How many threads compute. */
	val threads: Int = (cores - beside).coerceAtLeast(1)

	private class Ranked(
		val rank: Int,
		val seq: Long,
		val block: Runnable,
	) : Comparable<Ranked>,
		Runnable by block {
		override fun compareTo(other: Ranked): Int =
			compareValuesBy(this, other, { it.rank }, { it.seq })
	}

	private val seq = AtomicLong()
	private val numbered = AtomicInteger()

	private fun thread(kind: String) =
		{ work: java.lang.Runnable ->
			Thread(work, "$name-$kind-${numbered.incrementAndGet()}").apply { isDaemon = true }
		}

	private val computing =
		ThreadPoolExecutor(
			threads,
			threads,
			0,
			TimeUnit.SECONDS,
			PriorityBlockingQueue(),
			thread("compute"),
		)

	/**
	 * Given to a thread that is idle, else to a new one while there are fewer than [most], else queued: an executor
	 * of its own accord makes a thread for each thing asked until it has all it may, idle ones or no.
	 */
	private val waits =
		ThreadPoolExecutor(
			0,
			most,
			30,
			TimeUnit.SECONDS,
			object : LinkedTransferQueue<java.lang.Runnable>() {
				override fun offer(work: java.lang.Runnable): Boolean = tryTransfer(work)
			},
			thread("wait"),
		) { work, pool ->
			if (pool.isShutdown)
				throw RejectedExecutionException("pool closed")
			pool.queue.put(work)
		}

	val compute: CoroutineDispatcher =
		object : CoroutineDispatcher() {
			@Suppress("ktlint:house:no-global-dispatchers")
			override fun dispatch(context: CoroutineContext, block: Runnable) {
				try {
					computing.execute(
						Ranked((context[Rank] ?: Rank.USUAL).rank, seq.getAndIncrement(), block),
					)
				} catch (closed: RejectedExecutionException) {
					// Closed, what is still to run is cancelled, and run elsewhere so that it ends and tidies up.
					context.cancel(CancellationException("pool closed", closed))
					Dispatchers.IO.dispatch(context, block)
				}
			}
		}

	val waiting: CoroutineDispatcher = waits.asCoroutineDispatcher()

	/** How many of [waiting]'s threads have work now, and how many are waited for by work that has none. */
	val waitingNow: Int get() = waits.activeCount

	val queuedToWait: Int get() = waits.queue.size

	override fun close() {
		// What is queued is still run: dropped, the coroutines it belongs to would never end.
		computing.shutdown()
		waits.shutdown()
	}

	companion object {
		/** This process's: every module's, so that together they ask the machine for no more than it has. */
		val machine: Pool by lazy { Pool() }
	}
}
