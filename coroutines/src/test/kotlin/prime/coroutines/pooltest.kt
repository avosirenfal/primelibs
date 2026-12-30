package prime.coroutines

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PoolTest {
	@Test
	fun computingNeverTakesMoreThreadsThanTheCoresLessTheOnesLeft_HoweverMuchIsAsked() =
		Pool(cores = 4).use { pool ->
			assertEquals(3, pool.threads)
			assertEquals(1, Pool(cores = 1).also { it.close() }.threads)

			val seen = ConcurrentHashMap.newKeySet<Thread>()

			runBlocking {
				(0 until 2_000)
					.map {
						launch(pool.compute) {
							seen += Thread.currentThread()
							// What waits is on other threads, and those are not counted.
							launch(pool.waiting) { Thread.sleep(1) }
						}
					}.joinAll()
			}
			assertTrue(seen.size <= 3, "${seen.size} threads computed")
		}

	@Test
	fun whatIsLookedAtIsDoneBeforeWhatNobodyWaitsFor() =
		Pool(cores = 2).use { pool ->
			val order = CopyOnWriteArrayList<String>()
			val held = CountDownLatch(1)

			runBlocking {
				// The one thread held, so that what follows is queued together.
				val holding = launch(pool.compute) { held.await() }
				val bulk = (0 until 5).map { launch(pool.compute + Rank.BULK) { order += "bulk" } }
				val usual = launch(pool.compute) { order += "usual" }
				val seen = launch(pool.compute + Rank.SEEN) { order += "seen" }

				held.countDown()
				(bulk + usual + seen + holding).joinAll()
			}
			assertEquals(listOf("seen", "usual") + List(5) { "bulk" }, order.toList())
		}

	@Test
	fun whatWaitsUsesAThreadThatIsIdleBeforeANewOne_AndNoMoreThanItMay() =
		Pool(cores = 2, most = 4).use { pool ->
			val seen = ConcurrentHashMap.newKeySet<Thread>()

			runBlocking {
				repeat(64) { launch(pool.waiting) { seen += Thread.currentThread() }.join() }
			}
			// One that has only just finished may not be waiting yet, so a second or third is made; not one each.
			assertTrue(seen.size < 4, "${seen.size} threads for work done one after another")

			val most = ConcurrentHashMap.newKeySet<Thread>()

			runBlocking {
				(0 until 64)
					.map {
						launch(pool.waiting) {
							most += Thread.currentThread()
							Thread.sleep(5)
						}
					}.joinAll()
			}
			assertEquals(4, most.size)
		}

	@Test
	fun closedWhatIsStillToRunIsCancelledAndEnds() {
		val pool = Pool(cores = 2)
		val tidied = CountDownLatch(1)

		runBlocking {
			val sleeping =
				launch(pool.compute) {
					try {
						kotlinx.coroutines.delay(60_000)
					} finally {
						tidied.countDown()
					}
				}

			kotlinx.coroutines.delay(50)
			pool.close()

			// What sleeps is woken by nothing here; what is started now is refused, cancelled, and ends.
			val late = launch(pool.compute) { kotlinx.coroutines.delay(60_000) }

			late.join()
			assertTrue(late.isCancelled)
			sleeping.cancel()
			sleeping.join()
		}
		assertTrue(tidied.await(5, java.util.concurrent.TimeUnit.SECONDS))
	}

	@Test
	fun threadsLentAreNotComputedOn_SoTheTwoTogetherAreNoMoreThanThereAre() =
		Pool(cores = 5).use { pool ->
			assertEquals(4, pool.threads)

			val scan = pool.lend(8)

			// All but one, however many were asked for; and a second borrower gets the least there is.
			assertEquals(3, scan.threads)
			assertEquals(1, pool.computingNow)
			assertEquals(1, pool.lend(2).also { it.close() }.threads)

			val seen = ConcurrentHashMap.newKeySet<Thread>()

			runBlocking {
				(0 until 200)
					.map {
						launch(pool.compute) {
							seen += Thread.currentThread()
							Thread.sleep(1)
						}
					}.joinAll()
			}
			assertEquals(1, seen.size)
			scan.close()
			scan.close()
			assertEquals(4, pool.computingNow)
		}
}
