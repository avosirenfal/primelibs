package prime.coroutines

import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * A way to stop work from outside it without cancelling whoever is doing it: the work ends early and its doer goes
 * on, to say what was done before it was stopped. Cancelling a coroutine cannot do that, since a cancelled coroutine
 * answers nothing.
 *
 * The doer runs each piece that may be cut short in [unlessStopped], which answers with nothing where the piece was
 * stopped, before it began or part of the way; and goes on from there as it sees fit (tidies up in [whole], answers
 * with what it has). Anyone, on any thread, at any time, calls [stop], once or often. Asked once, it is asked for
 * good: one of these is for one piece of work.
 *
 * Being cancelled is something else and stays what it is: where the doer's own scope is cancelled, [unlessStopped]
 * throws as any suspending call does.
 */
class Stop {
	private sealed interface State {
		/** Not asked: the pieces that a stop ends, while any are running, and what else it is to call ([calls]). */
		data class Open(
			val running: Set<Job> = emptySet(),
			val calls: Set<Call> = emptySet(),
		) : State

		data object Asked : State
	}

	/** Something to call when it is asked to stop: itself, and no other that calls the same. */
	private class Call(
		val how: () -> Unit,
	)

	private val state = AtomicReference<State>(State.Open())

	/** Whether it has been asked to stop. */
	val asked: Boolean get() = state.get() == State.Asked

	/** Asked to stop: every piece running is ended, and none begins. */
	fun stop() {
		// A job cancelled once it has ended is not changed by it, so nothing is owed for a piece that ends meanwhile.
		(state.getAndSet(State.Asked) as? State.Open)?.let { open ->
			open.running.forEach { it.cancel(Stopped()) }
			// Each called, whatever another threw; and what the first threw is thrown once all have been.
			open.calls
				.mapNotNull { (attempted { it.how() } as? Attempt.Failed)?.failure }
				.firstOrNull()
				?.let { throw it }
		}
	}

	/**
	 * [how] called when it is asked to stop, and at once where it has been: for work that a cancellation does not
	 * end and that answers all the same once it is ended (a process, which is killed and says how it ended). Closed,
	 * what this answers takes it back: a stop asked afterwards does not call it.
	 */
	fun whenAsked(how: () -> Unit): AutoCloseable {
		val call = Call(how)

		val entered =
			state.updateAndGet {
				when (it) {
					is State.Open -> it.copy(calls = it.calls + call)
					State.Asked -> it
				}
			}

		if (entered == State.Asked)
			how()

		return AutoCloseable {
			state.updateAndGet {
				when (it) {
					is State.Open -> it.copy(calls = it.calls - call)
					State.Asked -> it
				}
			}
		}
	}

	/**
	 * What [block] answers, or nothing where it was stopped: not begun where that was asked already, and ended at
	 * its next suspension (or the interrupt of what it is blocked in, inside [kotlinx.coroutines.runInterruptible])
	 * where it is asked meanwhile. What it throws is thrown; the caller cancelled, that is thrown.
	 */
	suspend fun <T : Any> unlessStopped(block: suspend CoroutineScope.() -> T): T? =
		coroutineScope {
			val piece = async(start = CoroutineStart.LAZY, block = block)

			val entered =
				state.updateAndGet {
					when (it) {
						is State.Open -> it.copy(running = it.running + piece)
						State.Asked -> it
					}
				}

			if (entered == State.Asked) {
				piece.cancel(Stopped())
				null
			} else {
				try {
					piece.await()
				} catch (ended: CancellationException) {
					// The caller's own cancellation first: it is not a stop, whatever else was asked.
					currentCoroutineContext().ensureActive()

					// Neither stopped nor cancelled, it was cancelled from elsewhere: a failure, not a way to end unseen.
					if (asked)
						null
					else
						throw foreign(ended)
				} finally {
					state.updateAndGet {
						when (it) {
							is State.Open -> it.copy(running = it.running - piece)
							State.Asked -> it
						}
					}
				}
			}
		}

	private class Stopped : CancellationException("stopped")
}

/**
 * [block] done to its end, whoever stops or cancels the work meanwhile: what must not be left half done (a record
 * and what it records, what is removed after a stop). A stop or a cancellation asked meanwhile is met when it is
 * done.
 */
suspend fun <T> whole(block: suspend CoroutineScope.() -> T): T =
	withContext(NonCancellable, block)
