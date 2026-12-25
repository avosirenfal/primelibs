package prime.text

import java.io.InputStreamReader
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/*
 * A file read into a rope a piece at a time, each piece told as it arrives: so a long file is shown, and gone to a
 * line of, as soon as that much of it is read, and not when all of it is. Each telling is a whole text, sharing all
 * but its end with the one before.
 */

/** A text as far as it has been read. */
data class Reading(
	val text: Rope,
	/** Whether that is all of it. */
	val done: Boolean,
) {
	/** Whether [line] has been read to its end, and so is where it will be. */
	fun holds(line: Int): Boolean = done || line < text.lines - 1
}

/** How much is read at a time, in code units. */
const val PIECE = 256 * 1024

/**
 * What is in [path], as it is read: first what there is after one [piece], then after two, and so on to the whole,
 * which is the last told and the only one that is [Reading.done]. Line ends are made line feeds as they are read
 * ([normalized]), and bytes that are no text in [charset] are read as the replacement character. Read on a thread
 * that may wait; what goes wrong reading is thrown to whoever collects.
 */
fun read(
	path: Path,
	charset: Charset = Charsets.UTF_8,
	piece: Int = PIECE,
): Flow<Reading> =
	flow {
		InputStreamReader(Files.newInputStream(path), charset).use { reader ->
			val buffer = CharArray(piece)
			var text = Rope.EMPTY
			// A carriage return was the last thing read: a line feed next is the same line's end.
			var returned = false

			while (true) {
				val count = reader.read(buffer)

				if (count < 0)
					break

				val read = StringBuilder(count)

				for (index in 0 until count) {
					val char = buffer[index]

					when {
						char == '\r' -> read.append('\n')
						char == '\n' && returned -> Unit
						else -> read.append(char)
					}
					returned = char == '\r'
				}
				text += read
				emit(Reading(text, done = false))
			}
			emit(Reading(text, done = true))
		}
	}.flowOn(Dispatchers.IO)
