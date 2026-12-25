package prime.syntax

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.decoration.Decorations
import prime.text.Rope

/**
 * Texts read as they arrive, on the threads they are read on in a program and in the time that takes: nothing here
 * is hurried or held back by a clock of the test's.
 */
class HighlightingTest {
	private val theme = SyntaxTheme.Light

	/** What is drawn onto the last [lines] lines of [text] by [this], which was made for it. */
	private fun Decorations.last(text: Rope, lines: Int = 200) =
		(text.lineStart(text.lines - lines) to text.length).let { (from, until) ->
			styled(from, until) to notes(from, until)
		}

	private fun whole(text: Rope) = Highlighted(text, Kotlin, theme).further()

	@Test
	fun aLongTextIsToldAsFarAsItIsReadAndThenWhole() =
		runBlocking {
			val text = Rope.of(sample(600_000))
			val began = TimeSource.Monotonic.markNow()
			val told =
				withTimeout(60.seconds) {
					highlighting(flowOf(text), Kotlin, theme)
						.map { (it as Highlighted<*>) to began.elapsedNow() }
						.toList()
				}
			val (first, soon) = told.first()
			val (last, late) = told.last()

			println(
				"syntax driver: 600000 lines told ${told.size} times, first after $soon " +
					"(${first.read} lines read), whole after $late",
			)
			assertTrue(told.size > 2)
			assertTrue(first.read in 1 until text.lines)
			assertTrue(soon < late / 2)
			assertTrue(told.zipWithNext().all { (one, next) -> one.first.read <= next.first.read })
			assertTrue(told.all { it.first.of === text })
			assertTrue(last.done)
			assertEquals(whole(text).last(text), last.last(text))
		}

	@Test
	fun textsThatArriveFasterThanTheyAreReadCostOneReadingBetweenThem() =
		runBlocking {
			val lexer = Counting(Kotlin)
			val first = Rope.of(sample(400_000))
			// Typed near the start, a character every two milliseconds: each before the one before is read.
			val texts =
				generateSequence(first) { it.replaced(it.lineEnd(100), it.lineEnd(100), "x") }
					.take(60)
					.toList()

			val told =
				withTimeout(60.seconds) {
					highlighting(
						flow {
							for (text in texts) {
								emit(text)
								delay(2.milliseconds)
							}
						},
						lexer,
						theme,
					).map { it as Highlighted<*> }.toList()
				}

			println(
				"syntax driver: ${texts.size} texts of ${first.lines} lines told " +
					"${told.size} times, ${lexer.read.get()} lines read",
			)
			assertTrue(told.last().done)
			assertSame(texts.last(), told.last().of)
			assertEquals(whole(texts.last()).last(texts.last()), told.last().last(texts.last()))
			assertEquals(
				whole(texts.last()).styled(0, 5_000),
				told.last().styled(0, 5_000),
			)
			// Every text was read from what was read of the one before: none of them from its start.
			assertTrue(lexer.read.get() < first.lines * 3 / 2) { "${lexer.read.get()} lines read" }
		}

	@Test
	fun aReadingNoOneWaitsForIsStopped() =
		runBlocking {
			val lexer = Counting(Kotlin)
			val text = Rope.of(sample(600_000))

			val reading =
				launch {
					highlighting(
						flow {
							emit(text)
							awaitCancellation()
						},
						lexer,
						theme,
					).collect {}
				}

			withTimeout(60.seconds) {
				while (lexer.read.get() == 0)
					delay(1.milliseconds)
				reading.cancelAndJoin()
			}

			val read = lexer.read.get()

			delay(100.milliseconds)
			assertTrue(read < text.lines) { "$read lines read" }
			assertEquals(read, lexer.read.get())
		}

	@OptIn(ExperimentalTestApi::class)
	@Test
	fun aComposableIsGivenTheDecorationsOfTheTextItShows() =
		runComposeUiTest {
			var text by mutableStateOf(Rope.of(sample(5_000)))
			var shown: Decorations = Decorations.None

			/** Whether what is shown is all of [text], read. */
			fun read() = shown.of === text && (shown as Highlighted<*>).done

			setContent { shown = rememberHighlighting(text, Kotlin, theme) }
			waitUntil(timeoutMillis = 30_000) { read() }
			assertEquals(whole(text).last(text), shown.last(text))

			text = text.replaced(0, 0, "/* ")
			waitUntil(timeoutMillis = 30_000) { read() }
			assertEquals(whole(text).last(text), shown.last(text))
			assertEquals(listOf(theme[Kind.Comment]), shown.styled(0, 20).map { it.look })
		}
}
