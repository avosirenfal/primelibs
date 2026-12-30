package prime.coroutines

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LanesTest {
	private val patience = 150.milliseconds

	/** Work that waits until it is let go, as a call into a server that has gone does; not ended by an interrupt. */
	private class Dead {
		val entered = AtomicInteger()
		val release = CountDownLatch(1)

		fun wait(): String {
			entered.incrementAndGet()
			while (true)
				try {
					release.await()

					return "late"
				} catch (interrupted: InterruptedException) {
					// A wait in the system on a hard mount is not ended by one.
				}
		}
	}

	@Test
	fun whatAnswersIsAnswered_WhatItThrowsIsThrown_AndNothingIsSilent() =
		Pool(cores = 4, most = 8).use { pool ->
			Lanes<String>(pool.waiting, patience).use { lanes ->
				runBlocking<Unit> {
					assertEquals(Reached.Answered(3), lanes.ask("/") { 3 })
					assertThrows(IOException::class.java) {
						runBlocking { lanes.ask<Int>("/") { throw IOException("no such file") } }
					}
					// Much asked at once of what answers is all answered: nothing limits it.
					assertEquals(
						(0 until 500).map { Reached.Answered(it) },
						(0 until 500).map { n -> async { lanes.ask("/") { n } } }.awaitAll(),
					)
					assertEquals(Reached.Answered("done"), lanes.during("/") { "done" })
					assertEquals(emptyMap<String, Silent>(), lanes.standing.value)
				}
			}
		}

	@Test
	fun whatDoesNotAnswerIsGivenUpOn_NothingMoreIsBegunThere_TheRestGoesOn_AndItIsAnsweringAgainWhenItComesBack() =
		Pool(cores = 4, most = 8).use { pool ->
			Lanes<String>(pool.waiting, patience).use { lanes ->
				runBlocking<Unit> {
					val dead = Dead()

					// Three asked before anyone knows: each given up on, and counted.
					val first =
						(0 until 3)
							.map {
								async {
									lanes.ask(
										"/mnt/nas",
									) { dead.wait() }
								}
							}.awaitAll()

					first.forEach { assertInstanceOf(Reached.Unanswered::class.java, it) }
					assertEquals(3, dead.entered.get())
					assertEquals(3, lanes.standing.value["/mnt/nas"]?.calls)

					// Asked again, it is refused at once and nothing more is held up by it.
					val again = lanes.ask("/mnt/nas") { dead.wait() }

					assertEquals("/mnt/nas", (again as Reached.Unanswered).key)
					assertInstanceOf(
						Reached.Unanswered::class.java,
						lanes.during("/mnt/nas") { "written" },
					)
					assertEquals(3, dead.entered.get())
					// What answers still does.
					assertEquals(Reached.Answered("local"), lanes.ask("/") { "local" })

					// It comes back, long after: what it answers goes to nobody, and it is not silent any more.
					dead.release.countDown()
					withTimeout(10.seconds) { lanes.standing.first { it.isEmpty() } }
					assertEquals(Reached.Answered("back"), lanes.ask("/mnt/nas") { "back" })
				}
			}
		}

	@Test
	fun workThatSaysItIsGettingSomewhereIsNotGivenUpOn_AndWorkWaitedForIsSaidSilentWhileItIs() =
		Pool(cores = 4, most = 8).use { pool ->
			Lanes<String>(pool.waiting, patience).use { lanes ->
				runBlocking<Unit> {
					// Four times as long as is waited, a beat each quarter of that.
					assertEquals(
						Reached.Answered("slow"),
						lanes.ask("/mnt/slow") { beat ->
							repeat(16) {
								Thread.sleep(patience.inWholeMilliseconds / 4)
								beat.beat()
							}
							"slow"
						},
					)

					val dead = Dead()
					val writing = async(pool.waiting) { lanes.during("/mnt/nas") { dead.wait() } }

					// Not given up on, and said while it is silent; over, it is not.
					withTimeout(10.seconds) { lanes.standing.first { it["/mnt/nas"]?.calls == 1 } }
					dead.release.countDown()
					assertEquals(Reached.Answered("late"), writing.await())
					withTimeout(10.seconds) { lanes.standing.first { it.isEmpty() } }
				}
			}
		}

	@Test
	fun withEveryThreadHeldByWhatIsSilent_WhatCannotBeBegunSaysSoAndWhatHoldsThem() =
		Pool(cores = 4, most = 3).use { pool ->
			Lanes<String>(pool.waiting, patience, full = { pool.waitingNow >= pool.most }).use { lanes ->
				runBlocking<Unit> {
					val dead = Dead()

					(0 until 3).map { async { lanes.ask("/mnt/nas") { dead.wait() } } }.awaitAll()

					val crowded = lanes.ask("/") { "local" }

					assertEquals(3, (crowded as Reached.Crowded).by["/mnt/nas"]?.calls)
					assertTrue(lanes.standing.value.keys == setOf("/mnt/nas"))

					dead.release.countDown()
					withTimeout(10.seconds) { lanes.standing.first { it.isEmpty() } }
					assertEquals(Reached.Answered("local"), lanes.ask("/") { "local" })
				}
			}
		}

	@Test
	fun whoeverAskedGoingAwayBeforeItsWorkBegan_LeavesNothingSilent() {
		val one = Executors.newFixedThreadPool(1)

		Lanes<String>(one.asCoroutineDispatcher(), patience).use { lanes ->
			runBlocking<Unit> {
				val held = CountDownLatch(1)

				one.execute { held.await() }

				val asking = launch(Dispatchers.Default) { lanes.ask("/mnt/b") { "never" } }

				delay(20)
				asking.cancelAndJoin()
				held.countDown()
				delay(patience * 3)
				assertEquals(Reached.Answered("fine"), lanes.ask("/mnt/b") { "fine" })
				assertEquals(emptyMap<String, Silent>(), lanes.standing.value)
			}
		}
		one.shutdown()
	}

	@Test
	fun workThatWaitsItsTurnBehindWorkThatAnswersIsNotSilent_AndIsWaitedFor() {
		val one = Executors.newFixedThreadPool(1)

		Lanes<String>(one.asCoroutineDispatcher(), patience, full = { true }).use { lanes ->
			runBlocking<Unit> {
				// The one thread busy with work that says it is getting somewhere, for three times what is waited.
				val busy =
					async(Dispatchers.Default) {
						lanes.ask("/") { beat ->
							repeat(12) {
								Thread.sleep(patience.inWholeMilliseconds / 4)
								beat.beat()
							}
							"slow"
						}
					}

				delay(20)

				val queued = async(Dispatchers.Default) { lanes.ask("/mnt/b") { "b" } }

				delay(patience * 2)
				assertEquals(emptyMap<String, Silent>(), lanes.standing.value)
				assertEquals(Reached.Answered("b"), queued.await())
				assertEquals(Reached.Answered("slow"), busy.await())
			}
		}
		one.shutdown()
	}

	@Test
	fun whatIsSilentIsSaidThoughEveryThreadIsHeldAndNobodyWaits() =
		Pool(cores = 4, most = 2).use { pool ->
			Lanes<String>(pool.waiting, patience).use { lanes ->
				runBlocking<Unit> {
					val dead = Dead()
					val asking =
						(0 until 2).map {
							launch(Dispatchers.Default) { lanes.ask("/mnt/nas") { dead.wait() } }
						}

					delay(patience / 3)
					asking.forEach { it.cancelAndJoin() }
					withTimeout(10.seconds) { lanes.standing.first { it["/mnt/nas"]?.calls == 2 } }
					dead.release.countDown()
					withTimeout(10.seconds) { lanes.standing.first { it.isEmpty() } }
				}
			}
		}

	@Test
	fun whatTheWorkWasCancelledByElsewhereIsAFailure_AndClosedItSaysSo() {
		val pool = Pool(cores = 4, most = 4)
		val lanes = Lanes<String>(pool.waiting, patience)

		runBlocking<Unit> {
			val reached =
				async {
					attempted {
						lanes.ask<Int>(
							"/",
						) { throw java.util.concurrent.CancellationException("a future's") }
					}
				}

			assertInstanceOf(
				IllegalStateException::class.java,
				(reached.await() as Attempt.Failed).failure,
			)
			lanes.close()
			assertInstanceOf(
				IllegalStateException::class.java,
				(attempted { lanes.ask("/") { 1 } } as Attempt.Failed).failure,
			)
		}
		pool.close()
	}

	@Test
	fun muchAskedOverAndOverLeavesNothingSilentOnceItIsAllBack() =
		Pool(cores = 4, most = 16).use { pool ->
			val short = 10.milliseconds

			Lanes<Int>(pool.waiting, short).use { lanes ->
				runBlocking<Unit>(Dispatchers.Default) {
					repeat(300) { round ->
						// Work that ends about when it is given up on: the two race.
						(0 until 16)
							.map { n ->
								async {
									lanes.ask(n % 4) {
										java.util.concurrent.locks.LockSupport.parkNanos(
											short.inWholeNanoseconds - 200_000 + (round % 5) * 100_000L,
										)
									}
								}
							}.awaitAll()
					}
					withTimeout(10.seconds) { lanes.standing.first { it.isEmpty() } }
					delay(short * 4)
					assertEquals(emptyMap<Int, Silent>(), lanes.standing.value)
				}
			}
		}
}
