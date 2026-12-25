package prime.concurrent

import java.util.concurrent.locks.AbstractQueuedSynchronizer
import kotlin.time.Duration

/**
 * A count of work in flight that waiters drain: [enter] before a piece of work, [exit] after, and [awaitZero]
 * blocks until nothing is in flight. Unlike a count-down latch it can be reused: work may enter again after
 * it drained, and a waiter sees the count as it stands when it arrives. Built on the JDK's queued
 * synchronizer, so waiting parks the thread and waking is exact.
 */
class DrainLatch {
	private class Sync : AbstractQueuedSynchronizer() {
		fun enter() {
			while (true) {
				val now = state

				if (compareAndSetState(now, now + 1))
					return
			}
		}

		/** Shared acquisition succeeds only when nothing is in flight. */
		override fun tryAcquireShared(ignored: Int): Int = if (state == 0) 1 else -1

		/** Releasing one piece of work frees the waiters when it was the last. */
		override fun tryReleaseShared(ignored: Int): Boolean {
			while (true) {
				val now = state

				check(now > 0) { "exit without a matching enter" }
				if (compareAndSetState(now, now - 1))
					return now == 1
			}
		}

		val inFlight: Int get() = state
	}

	private val sync = Sync()

	/** How many pieces of work are in flight now. */
	val inFlight: Int get() = sync.inFlight

	fun enter() = sync.enter()

	fun exit() {
		sync.releaseShared(1)
	}

	/** Runs [block] as one piece of work. */
	inline fun <T> entered(block: () -> T): T {
		enter()
		try {
			return block()
		} finally {
			exit()
		}
	}

	/** Waits until nothing is in flight. */
	fun awaitZero() = sync.acquireSharedInterruptibly(1)

	/** Waits until nothing is in flight or [timeout] passes: whether it drained. */
	fun awaitZero(timeout: Duration): Boolean =
		sync.tryAcquireSharedNanos(1, timeout.inWholeNanoseconds)
}
