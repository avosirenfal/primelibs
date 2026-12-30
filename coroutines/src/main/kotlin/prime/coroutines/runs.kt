package prime.coroutines

import java.util.concurrent.atomic.AtomicReference
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf

/**
 * The work someone has under way, each piece of it with its own [Stop], named by a [K] it can be stopped by
 * ([stop]), and all of it stopped when they are done with ([close]): a window's tasks, stopped one by one from a
 * button and together when the window is closed.
 *
 * It is one value, changed whole. So a piece of work was either among those a [close] or a [stop] found, and was
 * stopped by it, or began after a [close], and is stopped as it begins: there is no moment between at which one
 * goes on unstopped.
 */
class Runs<K : Any> : AutoCloseable {
	/** One piece of work under way: what stops it, and (closed) that it is over. */
	inner class Run internal constructor(
		val key: K,
	) : AutoCloseable {
		val stop = Stop()

		override fun close() {
			state.updateAndGet {
				(it as? State.Open<K>)?.let { open -> State.Open(open.running.removing(this)) }
					?: it
			}
		}
	}

	private sealed interface State<out K : Any> {
		data class Open<K : Any>(
			val running: PersistentMap<Runs<K>.Run, K> = persistentMapOf(),
		) : State<K>

		data object Closed : State<Nothing>
	}

	private val state = AtomicReference<State<K>>(State.Open())

	/** A piece of work named [key] begun: stopped already, where these are closed. Closed when the work is over. */
	fun begin(key: K): Run {
		val run = Run(key)

		val now =
			state.updateAndGet {
				(it as? State.Open<K>)?.let { open -> State.Open(open.running.putting(run, key)) }
					?: it
			}

		if (now == State.Closed)
			run.stop.stop()

		return run
	}

	/** Every piece of work named [key] that is under way, stopped. */
	fun stop(key: K) {
		(state.get() as? State.Open<K>)
			?.running
			?.filterValues { it == key }
			?.keys
			.orEmpty()
			.stopped()
	}

	/** Each of these stopped, whatever stopping another came to: the first of what was thrown, thrown after. */
	private fun Iterable<Run>.stopped() {
		mapNotNull {
			(
				attempted {
					it.stop.stop()
				} as? Attempt.Failed
			)?.failure
		}.firstOrNull()?.let { throw it }
	}

	/** All of it stopped, and whatever begins from now on with it. */
	override fun close() {
		(state.getAndSet(State.Closed) as? State.Open<K>)
			?.running
			?.keys
			.orEmpty()
			.stopped()
	}
}
