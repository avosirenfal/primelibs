package prime.text

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class DecodingTest {
	@TempDir
	lateinit var folder: Path

	private fun decoded(bytes: ByteArray, from: Long = 0): Decoded =
		folder.resolve("text").let { file ->
			Files.write(file, bytes)
			FileChannel.open(file).use { decoded(it, from) }
		}

	/** Text of some [length] bytes: words of one, two, three and four bytes a character, ended every way lines are. */
	private fun written(random: Random, length: Int): String =
		buildString {
			val letters = listOf("a", "b", "é", "ж", "語", "€", "😀", "𝄞", " ", " ")
			val ends = listOf("\n", "\n", "\r\n", "\r\n", "\r", "\n\n", "\r\r\n")

			while (this.length < length)
				if (random.nextInt(40) == 0)
					append(ends.random(random))
				else
					append(letters.random(random))
		}

	@Test
	fun aLongFileIsReadAsItIsWrittenWhereverItIsCut() {
		// Longer than several stretches, so that characters and line ends are cut by their seams, each time elsewhere.
		repeat(6) { seed ->
			val random = Random(seed)
			val text = "x".repeat(seed) + written(random, 2_600_000)
			val read = decoded(text.toByteArray())
			val returns = Regex("\r").findAll(text).count().toLong()

			assertTrue(read.faithful)
			assertEquals(text.replace("\r\n", "\n").replace('\r', '\n'), read.text.toString())
			assertEquals(returns, read.returns)
			assertEquals(
				text.count {
					it == '\n'
				} - Regex("\r\n").findAll(text).count().toLong(),
				read.feeds,
			)
			assertEquals(read.text.toString().count { it == '\n' } + 1, read.text.lines)
		}
	}

	@Test
	fun plainTextIsReadAsItIs_AndFromWhereItIsSaidToBegin() {
		val lines =
			(0 until 200_000).joinToString("\n") {
				"line $it of a log, plain as they come"
			}
		val read = decoded(lines.toByteArray())

		assertEquals(lines, read.text.toString())
		assertEquals(200_000, read.text.lines)
		assertEquals(0, read.returns)
		assertEquals(199_999, read.feeds)
		assertTrue(read.faithful)
		assertEquals(lines.drop(3), decoded(lines.toByteArray(), from = 3).text.toString())
		// A line found by its number is where it is.
		assertEquals("line 123456 of a log, plain as they come", read.text.line(123_456))
	}

	@Test
	fun nothingAndLittleAreRead() {
		assertEquals("", decoded(ByteArray(0)).text.toString())
		assertEquals("a\nb", decoded("a\r\nb".toByteArray()).text.toString())
		assertEquals("\n", decoded("\r".toByteArray()).text.toString())
	}

	@Test
	fun bytesThatAreNoTextAreTheReplacementCharacter_AndSaidToBe() {
		val bytes = written(Random(1), 2_200_000).toByteArray()

		// Around a seam and far from one.
		for (at in listOf(100, (1 shl 20) - 1, 1 shl 20, (1 shl 20) + 1, 2_000_000))
			bytes[at] = 0xFF.toByte()

		val read = decoded(bytes)

		assertFalse(read.faithful)
		assertTrue(read.text.toString().count { it == '\uFFFD' } >= 5)
		// And what is around them is read all the same.
		assertTrue(read.text.length > 1_000_000)
	}
}
