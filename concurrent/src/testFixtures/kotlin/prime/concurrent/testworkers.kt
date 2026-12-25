package prime.concurrent

import java.util.concurrent.ConcurrentHashMap

/**
 * Pools of a fixed size for tests, one of each size for the whole test run: a test that wants its work on exactly
 * one or two threads, whatever the machine, without making a pool of its own (whose threads would outlive it).
 */
object TestWorkers {
	private val pools = ConcurrentHashMap<Int, Workers>()

	/** The run's pool of exactly [threads] threads. */
	fun of(threads: Int): Workers =
		pools.computeIfAbsent(threads) {
			Workers(Budget.Exactly(it), name = "test-$it")
		}
}
