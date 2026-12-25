package prime.concurrent

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout

/** The shared pool, its strands and its typed locks, on pools small enough to see the order work runs in. */
@Timeout(30, unit = TimeUnit.SECONDS)
class WorkersTest {
	/** A pool's one general thread held busy until [release], so the general lanes' jobs queue up behind it. */
	private class Held(
		val workers: Workers,
	) {
		private val gate = CountDownLatch(1)
		private val running = CountDownLatch(1)

		init {
			workers.submit(Priority(Lane.Bulk, Long.MIN_VALUE)) {
				running.countDown()
				gate.await()
			}
			running.await()
		}

		fun release() = gate.countDown()
	}

	@Test
	fun `budgets leave the frame its core and never ask for none`() {
		assertEquals(6, Budget.BesideFrame.threads(8))
		assertEquals(1, Budget.BesideFrame.threads(3))
		assertEquals(1, Budget.BesideFrame.threads(2))
		assertEquals(1, Budget.BesideFrame.threads(1))
		assertEquals(8, Budget.AllCores.threads(8))
		assertEquals(1, Budget.AllCores.threads(0))
		assertThrows(IllegalArgumentException::class.java) { Budget.Exactly(0) }
	}

	@Test
	fun `queued jobs run by lane, then by rank, then in the order submitted`() {
		// The general lanes, on the one general thread: control's jobs run on a thread of their own beside them.
		Workers(Budget.Exactly(1)).use { workers ->
			val held = Held(workers)
			val order = Collections.synchronizedList(ArrayList<String>())
			val done = CountDownLatch(6)

			// Waited for by a latch: an awaited job that has not started runs on the waiting thread, in the waiter's order.
			listOf(
				Priority(Lane.Far, 1) to "far 1",
				Priority(Lane.Near, 5) to "near 5",
				Priority(Lane.Bulk, 0) to "bulk",
				Priority(Lane.Near, 2) to "near 2a",
				Priority(Lane.Near, 2) to "near 2b",
				Priority(Lane.Terrain, 9) to "terrain",
			).forEach { (p, label) ->
				workers.submit(p) {
					order += label
					done.countDown()
				}
			}
			held.release()
			done.await()
			assertEquals(listOf("terrain", "near 2a", "near 2b", "near 5", "far 1", "bulk"), order)
		}
	}

	@Test
	fun `nearest first keeps the order of distances`() {
		val ranks = listOf(0f, 0.5f, 1f, 3f, 1000f).map { Priority.nearest(Lane.Far, it) }

		assertEquals(ranks.sorted(), ranks)
		assertEquals(Priority.nearest(Lane.Far, 0f), Priority.nearest(Lane.Far, -2f))
	}

	@Test
	fun `a job awaited before it starts runs on the thread that waits`() {
		Workers(Budget.Exactly(1)).use { workers ->
			// The pool's only thread waits for a job queued behind itself: it runs that job rather than wait forever.
			val outer =
				workers.submit(Priority(Lane.Near)) {
					val inner = workers.submit(Priority(Lane.Far)) { Thread.currentThread().name }

					inner.await() to Thread.currentThread().name
				}
			val (innerThread, outerThread) = outer.await()

			assertEquals(outerThread, innerThread)
		}
	}

	@Test
	fun `a loop split from inside a job finishes on a pool of one thread`() {
		Workers(Budget.Exactly(1)).use { workers ->
			val sum =
				workers
					.submit(Priority(Lane.Near)) {
						workers.parallelMap(1000, Priority(Lane.Near)) { it.toLong() }.sum()
					}.await()

			assertEquals(999L * 1000 / 2, sum)
		}
	}

	@Test
	fun `a split loop uses the threads it has and throws the first failure`() {
		Workers(Budget.Exactly(4)).use { workers ->
			val threads = Collections.synchronizedSet(HashSet<String>())
			val started = CountDownLatch(4)

			workers.parallelFor(4, Priority(Lane.Bulk)) {
				threads += Thread.currentThread().name
				started.countDown()
				// Every index waits for the others: only four threads at once can finish.
				started.await()
			}
			assertEquals(4, threads.size)
		}

		// On one thread the indices run in order: those after the failure are skipped.
		Workers(Budget.Exactly(1)).use { workers ->
			val ran = AtomicInteger()
			val failure =
				assertThrows(IllegalStateException::class.java) {
					workers.parallelFor(100, Priority(Lane.Bulk)) { i ->
						ran.incrementAndGet()
						check(i != 3) { "index 3" }
					}
				}

			assertEquals("index 3", failure.message)
			assertEquals(4, ran.get())
		}
	}

	@Test
	fun `a lower budget runs fewer jobs at once`() {
		Workers(Budget.Exactly(4)).use { workers ->
			assertEquals(4, workers.threads)
			workers.budget = Budget.Exactly(1)
			assertEquals(1, workers.threads)

			val now = AtomicInteger()
			val most = AtomicInteger()
			val done = CountDownLatch(20)

			repeat(20) {
				workers.submit(Priority(Lane.Near)) {
					most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
					Thread.sleep(2)
					now.decrementAndGet()
					done.countDown()
				}
			}
			done.await()
			assertEquals(1, most.get())
			workers.budget = Budget.AllCores
			assertEquals(
				Budget.AllCores.threads(Runtime.getRuntime().availableProcessors()),
				workers.threads,
			)
		}
	}

	@Test
	fun `a split loop's helpers stop once the budget has no room for them`() {
		Workers(Budget.Exactly(4)).use { workers ->
			val threads = Collections.synchronizedSet(HashSet<String>())
			val lowered = CountDownLatch(1)
			val done = AtomicInteger()

			workers.parallelFor(200, Priority(Lane.Bulk)) { i ->
				threads += Thread.currentThread().name
				if (i == 20) {
					workers.budget = Budget.Exactly(1)
					lowered.countDown()
				}
				Thread.sleep(1)
				done.incrementAndGet()
			}
			assertEquals(200, done.get(), "every index ran, whoever ran it")
			assertTrue(lowered.await(1, TimeUnit.SECONDS))

			// After the budget fell, only the caller and the one general thread left took indices.
			val late = Collections.synchronizedSet(HashSet<String>())

			workers.parallelFor(100, Priority(Lane.Bulk)) {
				late += Thread.currentThread().name
				Thread.sleep(1)
			}
			assertTrue(late.size <= 2, "the caller and one worker: $late")
		}
	}

	@Test
	fun `a withdrawn job never runs`() {
		Workers(Budget.Exactly(1)).use { workers ->
			val held = Held(workers)
			val ran = AtomicInteger()
			val job = workers.submit(Priority(Lane.Far)) { ran.incrementAndGet() }

			assertTrue(job.withdraw())
			assertFalse(job.withdraw(), "only once")
			held.release()
			workers.submit(Priority(Lane.Bulk)) {}.await()
			assertEquals(0, ran.get())
			assertTrue(job.isDone())
		}
	}

	@Test
	fun `a strand runs its tasks one at a time, by rank, and outlives a failure`() {
		Workers(Budget.Exactly(4)).use { workers ->
			val strand = workers.strand("test", Lane.Near)
			val order = Collections.synchronizedList(ArrayList<Int>())
			val now = AtomicInteger()
			val most = AtomicInteger()
			val done = CountDownLatch(1)
			val begun = CountDownLatch(1)
			val first = CountDownLatch(1)

			// The first task holds the strand while the rest are posted, so they wait and are ordered by rank.
			strand.post(0) {
				begun.countDown()
				first.await()
				order += 0
			}
			begun.await()
			for (rank in listOf(5L, 3L, 9L, 3L))
				strand.post(rank) {
					most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
					Thread.sleep(1)
					order += rank.toInt()
					now.decrementAndGet()
				}
			strand.post(4) { error("a failing task") }
			assertEquals(5, strand.waiting)
			first.countDown()
			strand.post(100) { done.countDown() }
			assertTrue(done.await(10, TimeUnit.SECONDS))
			assertEquals(listOf(0, 3, 3, 5, 9), order)
			assertEquals(1, most.get())
		}
	}

	@Test
	fun `a monitor's waiters wake on the change that passes their test`() {
		val monitor = Monitor(0)
		val seen =
			Thread {
				assertEquals(3, monitor.await { it >= 3 })
			}.apply { start() }

		monitor.update { it + 1 }
		monitor.update { it + 2 }
		seen.join(5_000)
		assertFalse(seen.isAlive)
		assertNull(monitor.await(1_000_000L) { it > 10 }, "a timeout")
		assertEquals("took 3", monitor.change { s -> 0 to "took $s" })
		assertEquals(0, monitor.value)
	}

	@Test
	fun `control jobs run while every general thread is held by a long job`() {
		Workers(Budget.Exactly(1)).use { workers ->
			val held = CountDownLatch(1)

			workers.submit(Priority(Lane.Far)) { held.await() }

			// The one general thread waits on the latch; the control thread still answers.
			val answered = CountDownLatch(1)

			workers.submit(Priority(Lane.Control)) { answered.countDown() }
			assertTrue(answered.await(5, TimeUnit.SECONDS))
			held.countDown()
		}
	}

	@Test
	fun `a guarded value is reached only under its lock`() {
		val counter = Guarded(IntArray(1))

		Workers(Budget.Exactly(4)).use { workers ->
			workers.parallelFor(10_000, Priority(Lane.Near)) { counter.guarded { this[0]++ } }
		}
		assertEquals(10_000, counter.guarded { this[0] })
	}
}
