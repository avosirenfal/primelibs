package prime.coroutines

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** What came of trying something: what it [Did], or how it [Failed]. */
sealed interface Attempt<out T> {
	data class Did<T>(
		val value: T,
	) : Attempt<T>

	data class Failed(
		val failure: Exception,
	) : Attempt<Nothing>
}

/**
 * [block] done, and what it threw made a value: the one place an exception of any kind is caught, so the one place
 * that has to know what must never be. Being cancelled is not a failure and is thrown on, as is what no program
 * goes on from (an [Error]). Everything else that would catch `Exception` or use `runCatching` uses this instead,
 * which the house lint holds it to.
 */
@Suppress("ktlint:house:no-broad-catch")
inline fun <T> attempted(block: () -> T): Attempt<T> =
	try {
		Attempt.Did(block())
	} catch (cancelled: CancellationException) {
		throw cancelled
	} catch (interrupted: InterruptedException) {
		// How a thread is told to stop: not a failure either.
		throw interrupted
	} catch (failed: Exception) {
		Attempt.Failed(failed)
	}

/** What it did, or what [otherwise] makes of how it failed. */
inline fun <T> Attempt<T>.or(otherwise: (Exception) -> T): T =
	when (this) {
		is Attempt.Did -> value
		is Attempt.Failed -> otherwise(failure)
	}

/**
 * [thrown], as something to throw into a coroutine that is not cancelled: a cancellation that came from elsewhere
 * (a future someone cancelled, a deferred of another scope) would end it without a word, so it is thrown as the
 * failure it is to whoever gets it.
 */
fun foreign(thrown: Exception): Exception =
	if (thrown is CancellationException)
		IllegalStateException("cancelled from elsewhere", thrown)
	else
		thrown

/** As [attempted], where it is known who is cancelled: a cancellation that is not this coroutine's own is a failure. */
@Suppress("ktlint:house:no-swallowed-cancellation")
suspend inline fun <T> attemptedHere(block: () -> T): Attempt<T> =
	try {
		attempted(block)
	} catch (cancelled: CancellationException) {
		currentCoroutineContext().ensureActive()
		Attempt.Failed(foreign(cancelled))
	}
