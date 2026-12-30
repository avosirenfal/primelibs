package prime.coroutines

import java.io.InterruptedIOException
import java.nio.channels.ClosedByInterruptException
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * [block], which waits in the system, done where being cancelled (or stopped, inside [Stop.unlessStopped])
 * interrupts its thread, which ends a read or a write that is waiting; and ended so, it is cancelled, whatever the
 * system threw to say it was interrupted. `runInterruptible` alone lets a channel's "closed by interrupt" through
 * as a failure of the work, which it is not.
 */
suspend fun <T> interruptibly(
	context: CoroutineContext = EmptyCoroutineContext,
	block: () -> T,
): T =
	try {
		runInterruptible(context, block)
	} catch (interrupted: ClosedByInterruptException) {
		currentCoroutineContext().ensureActive()
		throw interrupted
	} catch (interrupted: InterruptedIOException) {
		currentCoroutineContext().ensureActive()
		throw interrupted
	}

/**
 * [block], which waits on something an interrupt does not end (a process, which is killed; a socket, which is
 * closed), done where being cancelled or stopped ends it as [block] says how: it calls what it is given with what
 * ends it, once it knows. Cancelled before it has said, it is ended as it says. [block] is waited for either way,
 * since what ends it is what lets it come back.
 */
suspend fun <T> endedBy(
	context: CoroutineContext = EmptyCoroutineContext,
	block: (ends: (how: () -> Unit) -> Unit) -> T,
): T =
	coroutineScope {
		val ending = AtomicReference<Ending>(Ending.Unsaid)

		// Cancelled with this scope, though the block is in the system and sees nothing of it; and on no thread of
		// its own, so that it is ended by whoever cancels as they do, not when some thread is next free.
		val guard =
			launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
				try {
					awaitCancellation()
				} finally {
					(
						ending.getAndUpdate {
							if (it ==
								Ending.Over
							) it else Ending.Asked
						} as? Ending.By
					)?.how?.invoke()
				}
			}

		try {
			withContext(context) {
				block { how ->
					val was =
						ending.getAndUpdate {
							when (it) {
								Ending.Unsaid, is Ending.By -> Ending.By(how)
								Ending.Asked, Ending.Over -> it
							}
						}

					if (was == Ending.Asked)
						how()
				}
			}
		} finally {
			ending.set(Ending.Over)
			guard.cancel()
		}
	}

private sealed interface Ending {
	/** Not cancelled, and how to end it not said yet. */
	data object Unsaid : Ending

	/** Not cancelled; [how] ends it. */
	data class By(
		val how: () -> Unit,
	) : Ending

	/** Cancelled: ended as soon as how is said, where it was not yet. */
	data object Asked : Ending

	/** The block is back: nothing is owed. */
	data object Over : Ending
}
