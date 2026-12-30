package prime.concurrent

import java.util.PriorityQueue

/**
 * Tasks that run one at a time, in their own order, on [Workers]: what a thread of its own looping on a queue was,
 * without the thread. A task may keep state that only the strand's tasks touch, as a thread's loop could, since no
 * two of them ever run at once and each sees all the earlier ones' writes. Tasks run lowest rank first, in the order
 * posted among equal ranks ([post] with no rank: in the order posted); one task is one job on the pool, so the
 * strand takes one thread at most and others' work interleaves with its.
 *
 * A task that throws is reported with the strand's [name], and the strand goes on to the next.
 */
class Strand internal constructor(
	private val workers: Workers,
	private val name: String,
	private val lane: Lane,
) {
	private class Queued(
		val rank: Long,
		val seq: Long,
		val task: () -> Unit,
	) : Comparable<Queued> {
		override fun compareTo(other: Queued): Int =
			compareValuesBy(this, other, { it.rank }, { it.seq })
	}

	/** The tasks waiting, and whether one is running or handed to the pool. */
	private class State {
		val waiting = PriorityQueue<Queued>()
		var seq = 0L
		var scheduled = false
	}

	private val state = Guarded(State())

	/** Tasks posted and not yet begun: from inside a task, whether more are waiting behind it. */
	val waiting: Int get() = state.guarded { waiting.size }

	/** [task] run after every task of a lower rank, and every one of its rank posted before it. */
	fun post(rank: Long = 0L, task: () -> Unit) {
		val schedule =
			state.guarded {
				val idle = !scheduled

				waiting.add(Queued(rank, seq++, task))
				scheduled = true
				idle
			}

		if (schedule)
			next()
	}

	/** [task] at a distance's rank: nearest first ([Priority.nearest]). */
	fun postNearest(distance: Float, task: () -> Unit) =
		post(Priority.nearest(lane, distance).rank, task)

	/** [task] posted after [delayNanos]: a wait that holds no thread. */
	fun postAfter(delayNanos: Long, rank: Long = 0L, task: () -> Unit) {
		workers.schedule(delayNanos) { post(rank, task) }
	}

	/** Hands the best waiting task to the pool as one job, which hands on the next when it is done. */
	private fun next() {
		val rank = state.guarded { waiting.peek()?.rank } ?: return

		workers.submit(Priority(lane, rank)) { runOne() }
	}

	// A worker thread's loop outlives whatever one task throws, and nothing here is a coroutine to be cancelled.
	@Suppress("ktlint:house:no-broad-catch")
	private fun runOne() {
		val task = state.guarded { waiting.poll() }

		try {
			task?.task?.invoke()
		} catch (t: Throwable) {
			System.err.println("$name: a task failed: $t")
		} finally {
			val more =
				state.guarded {
					scheduled = waiting.isNotEmpty()
					scheduled
				}

			if (more)
				next()
		}
	}
}
