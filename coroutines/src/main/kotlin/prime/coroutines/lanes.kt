package prime.coroutines

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** What came of asking something that may never answer. */
sealed interface Reached<out K, out T> {
	data class Answered<T>(
		val value: T,
	) : Reached<Nothing, T>

	/** [key] is not answering ([silent] says since when and how much is held up there): this was not waited for. */
	data class Unanswered<K>(
		val key: K,
		val silent: Silent,
	) : Reached<K, Nothing>

	/** Every thread there is to wait on is held by what does not answer ([by]): this could not be begun. */
	data class Crowded<K>(
		val by: Map<K, Silent>,
	) : Reached<K, Nothing>
}

/**
 * What is held up at something that does not answer: [calls] pieces of work, each holding a thread, the one silent
 * longest for [since].
 */
data class Silent(
	val calls: Int,
	val since: Duration,
)

/** What work says to show it is still getting somewhere, though it has not finished: a listing, with each batch. */
fun interface Beat {
	fun beat()
}

/**
 * Work that waits on something that may never answer (a file system on a server that has gone), kept from taking
 * the rest with it. Each piece of work is asked of a [K] (the mount it is on). Nothing limits how much is asked of
 * one that answers.
 *
 * One is silent while any work begun on it has gone [patience] without finishing or giving a [Beat]. That is never
 * set or cleared by what happens: [standing] is worked out again and again, by one thread that does nothing else,
 * from the work in flight and the time. So it cannot be left saying a thing is silent whose work has all come
 * back, however long after and however it ended: the next working-out, which follows any return while something is
 * silent and comes within a quarter of [patience] regardless, finds no such work. While one is silent nothing more
 * is begun there ([Reached.Unanswered] at once), so what is held up by it is what was asked before it was known,
 * and no more.
 *
 * Work that is given up on ([ask]) is interrupted, and where that does not end it goes on in the system all the
 * same, since nothing can call it back; what it answers or throws, whenever it does, goes to nobody. So [ask] is
 * for what only reads, on nothing shared that an interrupt would close. What changes something is run with
 * [during], which is not given up on, and is counted the same.
 */
class Lanes<K : Any>(
	on: CoroutineDispatcher,
	private val patience: Duration,
	/** Whether every thread of [on] is held, as it is asked: [Pool.waitingNow] against [Pool.most]. */
	private val full: () -> Boolean = { false },
	private val clock: () -> Long = System::nanoTime,
) : AutoCloseable {
	private inner class Call(
		val key: K,
	) : Beat {
		private val last = AtomicLong()

		/** Whether a thread has it: until then it waits its turn, which is nothing's silence. */
		@Volatile
		var begun = false
			private set

		fun begin() {
			last.set(clock())
			begun = true
		}

		override fun beat() = last.set(clock())

		fun quiet(now: Long): Duration = (now - last.get()).nanoseconds

		fun silent(now: Long): Boolean = begun && quiet(now) >= patience
	}

	/** What a piece of work came to, as a value: its deferred cancelled then only ever means it was given up on. */
	private sealed interface Came<out T> {
		data class Back<T>(
			val value: T,
		) : Came<T>

		data class Threw(
			val thrown: Exception,
		) : Came<Nothing>
	}

	private val scope = CoroutineScope(SupervisorJob() + on)
	private val flying = ConcurrentHashMap.newKeySet<Call>()
	private val count = AtomicInteger()
	private val shown = MutableStateFlow<Map<K, Silent>>(emptyMap())
	private val changed = Semaphore(0)

	/**
	 * The workings-out of [standing], numbered: the last begun, and the last told. One begun after something happened
	 * knows of it, so whoever waits for that one to be told is told of what happened.
	 */
	private val begun = AtomicLong()
	private val told = MutableStateFlow(0L)
	private val closed = AtomicBoolean(false)

	/** What is silent, and what is held up at each. Written by [teller] alone. */
	val standing: StateFlow<Map<K, Silent>> = shown.asStateFlow()

	private fun silent(now: Long = clock()): Map<K, Silent> =
		flying
			.filter { it.silent(now) }
			.groupBy { it.key }
			.mapValues { (_, calls) -> Silent(calls.size, calls.maxOf { it.quiet(now) }) }

	/**
	 * The one writer of [standing], on a thread of its own, which the work cannot hold: it says what is silent
	 * whenever it is told something changed, and each quarter of [patience] while there is work in flight or
	 * something was silent; with neither, it waits to be told.
	 */
	private val teller =
		Thread({
			val tick = (patience / 4).inWholeNanoseconds.coerceAtLeast(1_000_000)

			while (!closed.get()) {
				val number = begun.incrementAndGet()
				val said = silent().also { shown.value = it }

				told.value = number

				try {
					if (said.isEmpty() && count.get() == 0)
						changed.acquire()
					else
						changed.tryAcquire(tick, TimeUnit.NANOSECONDS)
					changed.drainPermits()
				} catch (ended: InterruptedException) {
					return@Thread
				}
			}
		}, "lanes").apply {
			isDaemon = true
			start()
		}

	private fun enter(call: Call) {
		flying += call
		if (count.getAndIncrement() == 0)
			changed.release()
	}

	private fun leave(call: Call) {
		if (flying.remove(call)) {
			count.decrementAndGet()
			if (shown.value.isNotEmpty())
				changed.release()
		}
	}

	/**
	 * What is waiting on [key], where it is silent as things are now: worked out from what is in flight, and not
	 * read from [standing], which may yet say what was so a moment ago.
	 */
	fun silentOn(key: K): Silent? =
		silent(clock())[key].also {
			if ((it == null) != (shown.value[key] == null))
				changed.release()
		}

	private fun unanswered(key: K): Reached.Unanswered<K>? =
		silentOn(key)?.let {
			Reached.Unanswered(key, it)
		}

	/**
	 * What [work] answers, on a thread of [on], waited for as long as it finishes or gives a beat within
	 * [patience]; given up on where it has gone silent; not begun where [key] is silent already.
	 */
	@Suppress("ktlint:house:no-broad-catch")
	suspend fun <T> ask(key: K, work: (Beat) -> T): Reached<K, T> {
		// Looked for in what was last said, which costs nothing; and where it is there, made sure of.
		shown.value[key]?.let { silentOn(key) }?.let { return Reached.Unanswered(key, it) }
		check(!closed.get()) { "asked of lanes that are closed" }

		val call = Call(key)

		enter(call)

		val answer: Deferred<Came<T>> =
			scope.async {
				call.begin()
				try {
					Came.Back(runInterruptible { work(call) })
				} catch (thrown: Exception) {
					// Given up on, it is cancelled and says nothing; what the work threw of its own is what it came to.
					ensureActive()
					Came.Threw(thrown)
				}
			}

		// Whether it ran or was cancelled before it could: either way it is in flight no longer.
		answer.invokeOnCompletion { leave(call) }

		val came =
			try {
				waited(call, answer)
			} catch (cancelled: CancellationException) {
				answer.cancel()
				throw cancelled
			}

		return when (came) {
			null -> {
				answer.cancel()
				said()
				if (call.begun)
					Reached.Unanswered(key, shown.value[key] ?: Silent(1, call.quiet(clock())))
				else
					Reached.Crowded(shown.value)
			}
			is Came.Back -> Reached.Answered(came.value)
			is Came.Threw -> throw foreign(came.thrown)
		}
	}

	/**
	 * Waits until [standing] has been worked out afresh from how things are now: by a working-out begun from here
	 * on, since one under way may have looked already. So whoever is answered that something is silent finds it in
	 * [standing], or finds that it has answered since; never a [standing] that has yet to hear of it.
	 */
	private suspend fun said() {
		val next = begun.get() + 1

		changed.release()
		told.first { it >= next || closed.get() }
	}

	/** What [answer] came to; or null once [call] is silent, or cannot begin for every thread being held by what is. */
	private suspend fun <T> waited(call: Call, answer: Deferred<Came<T>>): Came<T>? {
		while (true) {
			val left =
				if (call.begun)
					patience - call.quiet(clock())
				else
					patience

			withTimeoutOrNull(left.coerceAtLeast(1.milliseconds)) { answer.join() }
			when {
				// Looked at before anything else: what finished as the wait ran out finished.
				answer.isCompleted ->
					return try {
						answer.await()
					} catch (closed: CancellationException) {
						currentCoroutineContext().ensureActive()
						throw IllegalStateException("asked of lanes that are closed", closed)
					}
				call.silent(clock()) -> return null
				// Waiting its turn behind work that answers is no reason to give up; behind what never will, it is.
				!call.begun && full() && silent().isNotEmpty() -> return null
			}
		}
	}

	/**
	 * [work] done here, counted against [key] as [ask] counts it, and waited for however long it takes: what changes
	 * something is not left to finish unseen. Not begun where [key] is silent.
	 */
	suspend fun <T> during(key: K, work: suspend (Beat) -> T): Reached<K, T> {
		unanswered(key)?.let { return it }

		val call = Call(key)

		call.begin()
		enter(call)

		return try {
			Reached.Answered(work(call))
		} finally {
			leave(call)
		}
	}

	override fun close() {
		closed.set(true)
		teller.interrupt()
		// Nobody is left waiting to be told by a teller that has gone.
		told.update { it + 1 }
		scope.cancel()
	}
}
