package prime.text

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ReadingTest {
	@TempDir
	lateinit var folder: Path

	@Test
	fun aFileIsReadAPieceAtATime_ItsLineEndsMadeLineFeeds() {
		val written = "one\r\ntwo\rthree\nfour 😀 hé\r\n"
		val file = folder.resolve("text").also { Files.writeString(it, written) }

		// Whatever the piece, and so wherever a line's end or a character is cut in two.
		for (piece in 1..9) {
			val told = runBlocking { read(file, piece = piece).toList() }

			assertEquals(normalized(written), told.last().text.toString())
			assertTrue(told.last().done)
			assertTrue(told.dropLast(1).none { it.done })
			assertTrue(
				told.zipWithNext().all { (one, next) ->
					next.text.length >= one.text.length
				},
			)
		}
	}

	@Test
	fun aLineOfALongFileIsThereBeforeTheFileIs() {
		val file =
			folder.resolve("long").also { path ->
				Files.newBufferedWriter(path).use { out ->
					repeat(200_000) { out.write("line $it of a long file\n") }
				}
			}
		val reading = runBlocking { read(file).first { it.holds(1_000) } }

		assertFalse(reading.done)
		assertEquals("line 1000 of a long file", reading.text.line(1_000))
		assertEquals(200_001, runBlocking { read(file).toList() }.last().text.lines)
	}
}
