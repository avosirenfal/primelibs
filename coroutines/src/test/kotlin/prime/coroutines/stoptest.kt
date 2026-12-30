package prime.coroutines

import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StopTest {
	@Test
	fun whatIsNotStoppedAnswers_AndWhatItThrowsIsThrown() =
		runBlocking<Unit> {
			val stop = Stop()

			assertEquals(3, stop.unlessStopped { 3 })
			assertEquals(
				"no",
				assertThrows(IllegalStateException::class.java) {
					runBlocking { stop.unlessStopped<Int> { error("no") } }
				}.message,
			)
			assertFalse(stop.asked)
			assertEquals(4, stop.unlessStopped { 4 })
		}

	@Test
	fun stoppedPartOfTheWayItAnswersNothing_AndItsDoerGoesOn_AndNothingBeginsAfterwards() =
		runBlocking<Unit> {
			val stop = Stop()
			val begun = CompletableDeferred<Unit>()
			val tidied = AtomicInteger()

			launch {
				begun.await()
				stop.stop()
			}

			val answered =
				stop.unlessStopped {
					try {
						begun.complete(Unit)
						awaitCancellation()
					} finally {
						whole {
							yield()
							tidied.incrementAndGet()
						}
					}
				}

			// The doer is here, not cancelled, to say what it did.
			assertNull(answered)
			assertEquals(1, tidied.get())
			assertTrue(stop.asked)
			assertNull(stop.unlessStopped { error("not begun") })
			stop.stop()
		}

	@Test
	fun whatIsBlockedInTheSystemIsInterrupted() =
		runBlocking<Unit> {
			val stop = Stop()
			val blocked = CountDownLatch(1)

			launch(Dispatchers.Default) {
				blocked.await()
				stop.stop()
			}

			assertNull(
				withTimeoutOrNull(10.seconds) {
					stop.unlessStopped(Dispatchers.IO) {
						blocked.countDown()
						Thread.sleep(60_000)
						"slept through"
					} ?: "stopped"
				}.takeUnless { it == "stopped" },
			)
		}

	private suspend fun <T : Any> Stop.unlessStopped(
		on: kotlin.coroutines.CoroutineContext,
		block: () -> T,
	): T? = unlessStopped { runInterruptible(on) { block() } }

	@Test
	fun theDoerCancelledIsCancelled_NotStopped() =
		runBlocking<Unit> {
			val stop = Stop()
			val begun = CompletableDeferred<Unit>()
			val came = CompletableDeferred<String>()

			val doer =
				launch {
					try {
						stop.unlessStopped {
							begun.complete(Unit)
							awaitCancellation()
						}
						came.complete("went on")
					} catch (cancelled: CancellationException) {
						came.complete("cancelled")
						throw cancelled
					}
				}

			begun.await()
			doer.cancelAndJoin()
			assertEquals("cancelled", came.await())
			assertFalse(stop.asked)
		}

	@Test
	fun aStopRacingManyPiecesLosesNone() =
		runBlocking(Dispatchers.Default) {
			repeat(20_000) { round ->
				val stop = Stop()
				val done = AtomicInteger()

				val stopper =
					launch {
						repeat(round % 7) { yield() }
						stop.stop()
					}

				// Each piece is done whole or not at all, and after a stop none is.
				val answered =
					(0 until 8).map {
						stop.unlessStopped {
							yield()
							done.incrementAndGet()
						}
					}

				stopper.join()

				val went = answered.takeWhile { it != null }

				assertTrue(answered.drop(went.size).all { it == null }, "$answered")
				assertTrue(done.get() in went.size..went.size + 1, "$answered ${done.get()}")
				assertNull(stop.unlessStopped { 1 })
			}
		}

	@Test
	fun whatIsToBeCalledIsCalledOnce_AtOnceWhereItWasAskedAlready_AndNotOnceTakenBack() {
		val stop = Stop()
		val called = AtomicInteger()
		val taken = AtomicInteger()

		stop.whenAsked { called.incrementAndGet() }
		stop.whenAsked { taken.incrementAndGet() }.close()
		stop.stop()
		stop.stop()
		assertEquals(1, called.get())
		assertEquals(0, taken.get())
		stop.whenAsked { called.incrementAndGet() }
		assertEquals(2, called.get())
	}

	@Test
	fun whatFailsIsAValue_AndBeingCancelledIsNot() =
		runBlocking<Unit> {
			assertEquals(Attempt.Did(2), attempted { 2 })
			assertEquals("x", (attempted { error("x") } as Attempt.Failed).failure.message)
			assertEquals(7, attempted<Int> { error("x") }.or { 7 })

			val swallowed = CompletableDeferred<Boolean>()

			val job =
				launch {
					attempted { delay(60_000) }
					swallowed.complete(true)
				}

			yield()
			job.cancelAndJoin()
			assertFalse(swallowed.isCompleted)
		}
}

class BlockingTest {
	@Test
	fun aChannelClosedByAStopIsAStop_NotAFailure() =
		runBlocking<Unit> {
			val stop = Stop()
			val file =
				java.nio.file.Files
					.createTempFile("interruptibly", ".bin")

			val pipe =
				java.nio.channels.Pipe
					.open()

			try {
				launch(Dispatchers.Default) {
					delay(100)
					stop.stop()
				}
				// A read that never comes, on a channel an interrupt closes.
				assertNull(
					stop.unlessStopped {
						interruptibly(Dispatchers.IO) {
							pipe.source().read(java.nio.ByteBuffer.allocate(8))
						}
					},
				)
				assertFalse(pipe.source().isOpen)
			} finally {
				java.nio.file.Files
					.delete(file)
				pipe.sink().close()
			}
		}

	@Test
	fun whatAnInterruptDoesNotEndIsEndedAsItSays_BeforeOrAfterItSaysHow() =
		runBlocking<Unit> {
			// Stopped once it has said how.
			val stop = Stop()
			val released = CountDownLatch(1)
			val begun = CountDownLatch(1)

			launch(Dispatchers.Default) {
				begun.await()
				stop.stop()
			}
			assertNull(
				stop.unlessStopped {
					endedBy(Dispatchers.IO) { ends ->
						ends { released.countDown() }
						begun.countDown()
						released.await()
						"came back"
					}
				},
			)

			// Stopped before it says how: ended as it says.
			val early = Stop()
			val said = CountDownLatch(1)
			val ended = AtomicInteger()

			val entered = CountDownLatch(1)

			launch(Dispatchers.Default) {
				entered.await()
				early.stop()
				said.countDown()
			}
			early.unlessStopped {
				endedBy(Dispatchers.IO) { ends ->
					entered.countDown()
					said.await()
					ends { ended.incrementAndGet() }
				}
			}
			assertEquals(1, ended.get())

			// Not stopped, what ends it is never called.
			val never = AtomicInteger()

			assertEquals(
				"done",
				endedBy(Dispatchers.IO) { ends ->
					ends {
						never.incrementAndGet()
					}.let { "done" }
				},
			)
			assertEquals(0, never.get())
		}
}

class RunsTest {
	@Test
	fun workIsStoppedByItsName_AllOfItWhenClosed_AndAtOnceWhereItBeginsAfterwards() {
		val runs = Runs<String>()
		val copy = runs.begin("copy")
		val again = runs.begin("copy")
		val delete = runs.begin("delete")
		val over = runs.begin("copy")

		over.close()
		runs.stop("copy")
		assertEquals(
			listOf(true, true, false, false),
			listOf(copy, again, delete, over).map {
				it.stop.asked
			},
		)
		runs.close()
		assertTrue(delete.stop.asked)
		// What was over when they were closed was nobody's to stop.
		assertFalse(over.stop.asked)
		assertTrue(runs.begin("late").stop.asked)
	}

	@Test
	fun closedWhileWorkBegins_NoneGoesOnUnstopped() =
		runBlocking(Dispatchers.Default) {
			repeat(20_000) {
				val runs = Runs<Int>()
				val closing = launch { runs.close() }
				val begun = (0 until 4).map { n -> async { runs.begin(n) } }.awaitAll()

				closing.join()
				assertTrue(begun.all { it.stop.asked })
			}
		}
}
