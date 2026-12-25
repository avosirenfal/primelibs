package prime.syntax

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import prime.decoration.Decorations
import prime.text.Rope
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest

/*
 * A text read as it changes, off the thread that draws it: each text it is given is read from where it differs from
 * the one before, a slice of lines at a time, and how far it has been read is told as it goes. Whoever draws the
 * text draws the last it was told, and is never made to wait for a line to be read.
 */

/** How many lines are read between one look at whether to stop, or to tell, and the next. */
private const val SLICE = 512

/** How long a text is read for before how far it has been read is told. */
private val PACE = 10.milliseconds

/**
 * The decorations of each of [texts] as [lexer] reads it, in the colours of [theme]: each told a [Highlighted], first
 * as far as it is read after a moment ([PACE]), then further at that pace, and last read whole. A newer text stops the
 * reading of an older one, which then is told no further, and is read from what was read of that one
 * ([Highlighted.continued]): so texts that arrive faster than they are read cost one reading between them. What is
 * told and not yet taken is dropped for what is told next. It reads on a thread of its own ([Dispatchers.Default]),
 * whoever collects it.
 *
 * A reading is stopped between one slice of lines and the next, so a line of many megabytes is read to its end
 * before a newer text is turned to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun <S : Any> highlighting(
	texts: Flow<Rope>,
	lexer: Lexer<S>,
	theme: SyntaxTheme,
): Flow<Decorations> =
	flow<Decorations> {
		// Each text is turned to only once the one before is let go of, so these are one reader's at a time.
		var reading = Highlighted(Rope.EMPTY, lexer, theme)
		var told = TimeSource.Monotonic.markNow()

		emitAll(
			texts.transformLatest { text ->
				reading = reading.continued(text)
				while (!reading.done) {
					currentCoroutineContext().ensureActive()
					reading = reading.further(SLICE)
					if (!reading.done && told.elapsedNow() >= PACE) {
						emit(reading)
						told = TimeSource.Monotonic.markNow()
					}
				}
				// Told even where nothing was left to read: the text may be one never told, stopped as it was done.
				emit(reading)
				told = TimeSource.Monotonic.markNow()
			},
		)
	}.conflate().flowOn(Dispatchers.Default)

/**
 * The decorations of [text] as [lexer] reads it, in the colours of [theme]: none at first, then those of the text
 * as far as it is read ([highlighting]), each time the text is another.
 */
@Composable
fun rememberHighlighting(text: Rope, lexer: Lexer<*>, theme: SyntaxTheme): Decorations {
	val latest = rememberUpdatedState(text)
	val told =
		remember(lexer, theme) { highlighting(snapshotFlow { latest.value }, lexer, theme) }

	return told.collectAsState(Decorations.None).value
}
