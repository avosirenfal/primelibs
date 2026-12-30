package prime.text

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.stream.LongStream

/*
 * A file of UTF-8 read into a rope all at once, as fast as the machine reads: the file is cut into stretches, each
 * read and made a rope on a thread of its own, and the ropes are joined, which is no work to speak of. A
 * stretch that is all ASCII, which most of most long files is, is never decoded: its bytes are the characters, and
 * are copied into the leaves as they are.
 *
 * Line ends are made line feeds as they are read ([normalized]), and how they were ended is counted. Bytes that are
 * no UTF-8 are read as the replacement character, and said to have been.
 */

/** What bytes read as text came to. */
class Decoded(
	val text: Rope,
	/** How many lines ended with a carriage return (with a line feed after it or not), and how many with a line feed alone. */
	val returns: Long,
	val feeds: Long,
	/** Whether every byte was UTF-8: where not, what was not is the replacement character in [text]. */
	val faithful: Boolean,
)

/**
 * What a text cannot be kept with: more lines than an `Int` counts, or a line longer than one does ([Rope] says
 * why those are). However long the text is as a whole is no matter.
 */
sealed class Uncounted(
	message: String,
) : Exception(message) {
	class Lines(
		val lines: Long,
	) : Uncounted("a text of $lines lines has more than are counted")

	class Line(
		val length: Long,
	) : Uncounted("a line of $length code units is longer than a line can be")
}

/** How much of a file is read by one thread at a time, in bytes. */
private const val STRETCH = 1 shl 20

/** How many bytes past a stretch's end may be the rest of a character begun in it. */
private const val TRAIL = 3

private const val RETURN = '\r'.code.toByte()
private const val FEED = '\n'.code.toByte()

/** What one stretch was read as. */
private class Stretch(
	val text: Rope,
	val returns: Int,
	val feeds: Int,
	val faithful: Boolean,
	/** How long what is before its first line's end is, and what is after its last: all of it, where it has none. */
	val head: Int,
	val tail: Int,
) {
	val broken: Boolean get() = returns + feeds > 0
}

/** Whether [byte] goes on with a character begun before it. */
private fun continues(byte: Byte): Boolean = byte.toInt() and 0xC0 == 0x80

/**
 * What is in [channel] from [from] to its end, which is text in UTF-8, as a rope. Read on as many threads as the
 * machine has to give, on a thread that may wait; what goes wrong reading is thrown, as is [Uncounted].
 */
fun decoded(channel: FileChannel, from: Long = 0): Decoded {
	val size = channel.size()
	val spare = ConcurrentLinkedQueue<ByteArray>()

	val stretches =
		LongStream
			.range(0, (size - from + STRETCH - 1) / STRETCH)
			.let { if (size - from > STRETCH) it.parallel() else it }
			.mapToObj { index ->
				val buffer = spare.poll() ?: ByteArray(STRETCH + 1 + TRAIL)

				try {
					stretch(channel, buffer, from + index * STRETCH, from, size)
				} finally {
					spare += buffer
				}
			}.toList()

	val lines = stretches.sumOf { it.returns.toLong() + it.feeds } + 1

	if (lines > Int.MAX_VALUE)
		throw Uncounted.Lines(lines)

	// How long the line each stretch goes on with has come to.
	var line = 0L

	for (stretch in stretches) {
		line +=
			if (stretch.broken)
				stretch.head
			else
				stretch.tail
		if (line > Int.MAX_VALUE)
			throw Uncounted.Line(line)
		if (stretch.broken)
			line = stretch.tail.toLong()
	}

	return Decoded(
		// Each stretch is a tree already, raised by the thread that read it: joined, they are the text.
		stretches.fold(Rope.EMPTY) { text, stretch -> text + stretch.text },
		stretches.sumOf { it.returns.toLong() },
		stretches.sumOf { it.feeds.toLong() },
		stretches.all { it.faithful },
	)
}

/**
 * The stretch of [channel] that begins at [at], read through [buffer]: the bytes from [at] to a stretch on, begun
 * and ended where a character does, so that the stretches before and after, read by themselves, begin and end at
 * the same places. [first] is where the text begins in the file, and [size] where the file ends.
 */
private fun stretch(
	channel: FileChannel,
	buffer: ByteArray,
	at: Long,
	first: Long,
	size: Long,
): Stretch {
	// With the byte before it, which says whether a line feed it begins with is the rest of a line's end, and
	// with what may be the rest of its last character.
	val before = if (at > first) 1 else 0
	val wanted = minOf(STRETCH + before + TRAIL.toLong(), size - at + before).toInt()
	val read = ByteBuffer.wrap(buffer, 0, wanted)

	while (read.hasRemaining())
		if (channel.read(read, at - before + read.position()) < 0)
			break

	val held = read.position()

	/** Where the character at or after [place] begins: [place] itself, at either end of the text. */
	fun begun(place: Int): Int {
		var index = place

		if (place > before || at > first)
			while (index < held && index < place + TRAIL && continues(buffer[index]))
				index++

		return index
	}

	var start = begun(before)
	val end =
		if (held > before + STRETCH)
			begun(before + STRETCH)
		else
			held

	// The line feed after a carriage return the stretch before ended with is that line's end, read already.
	if (before == 1 && start == 1 && start < end && buffer[0] == RETURN && buffer[1] == FEED)
		start++

	// Line ends made line feeds where they are, which never makes more bytes than there were; and whether all of
	// it is ASCII, counted on the way.
	var returns = 0
	var feeds = 0
	var plain = true
	var into = start
	var index = start
	// Where its first line's end and its last were put: nowhere, where it has none.
	var first = -1
	var last = -1

	while (index < end) {
		val byte = buffer[index]

		when {
			byte == RETURN -> {
				returns++
				if (first < 0)
					first = into
				last = into
				buffer[into++] = FEED
				if (index + 1 < end && buffer[index + 1] == FEED)
					index++
			}
			byte == FEED -> {
				feeds++
				if (first < 0)
					first = into
				last = into
				buffer[into++] = byte
			}
			else -> {
				if (byte < 0)
					plain = false
				buffer[into++] = byte
			}
		}
		index++
	}

	/** [text], which is what the bytes are as characters, as a stretch. */
	fun read(text: String, faithful: Boolean): Stretch =
		Stretch(
			Rope.of(cut(text)),
			returns,
			feeds,
			faithful,
			head = text.indexOf('\n').let { if (it < 0) text.length else it },
			tail = text.length - 1 - text.lastIndexOf('\n'),
		)

	return if (plain)
		Stretch(
			Rope.of(cut(buffer, start, into)),
			returns,
			feeds,
			faithful = true,
			head = (if (first < 0) into else first) - start,
			tail =
				into - 1 - (
					if (last < 0)
						start - 1
					else
						last
				),
		)
	else
		try {
			read(
				Charsets.UTF_8
					.newDecoder()
					.onMalformedInput(CodingErrorAction.REPORT)
					.onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(ByteBuffer.wrap(buffer, start, into - start))
					.toString(),
				faithful = true,
			)
		} catch (malformed: CharacterCodingException) {
			read(String(buffer, start, into - start, Charsets.UTF_8), faithful = false)
		}
}

/** The bytes of [buffer] from [from] to [until], all ASCII, as pieces: each a copy of its bytes, and no more read. */
private fun cut(buffer: ByteArray, from: Int, until: Int): List<Piece> {
	val pieces = ArrayList<Piece>((until - from) / Piece.LENGTH + 1)
	var at = from

	while (at < until) {
		val end = minOf(at + Piece.LENGTH, until)
		var feeds = 0

		for (index in at until end)
			if (buffer[index] == FEED)
				feeds++
		pieces += Piece(String(buffer, at, end - at, Charsets.ISO_8859_1), feeds)
		at = end
	}

	return pieces
}

/** [text] as pieces. */
private fun cut(text: String): List<Piece> =
	(0 until text.length step Piece.LENGTH).map { at ->
		text.substring(at, minOf(at + Piece.LENGTH, text.length)).let { piece ->
			Piece(piece, piece.count { it == '\n' })
		}
	}
