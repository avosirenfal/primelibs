package prime.stored

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * A value as a file of JSON, as [serializer] writes it with [json]: UTF-8, ended by a new line. A file that does not
 * read as the value is [Loaded.Unreadable], with what kotlinx.serialization said of it, and never an exception: so a
 * file written wrong by hand is [none] meanwhile, and is set aside before anything is written over it ([OnDisk]).
 *
 * [json] decides what a file may leave out and what is written: [KEPT], by default, reads leniently (a key it does
 * not know is left alone, so a file of a later version still reads) and writes only what is not a default;
 * [SHOWN] writes every key, defaults too, for a file meant to be read and changed by hand.
 */
open class JsonFormat<T>(
	private val serializer: KSerializer<T>,
	override val none: T,
	private val json: Json = KEPT,
) : Format<T> {
	final override fun read(bytes: ByteArray): Parsed<T> =
		try {
			Loaded.Read(json.decodeFromString(serializer, bytes.toString(Charsets.UTF_8)))
		} catch (wrong: SerializationException) {
			Loaded.Unreadable(wrong.message ?: wrong.toString())
		} catch (wrong: IllegalArgumentException) {
			// What a value's own `init` refuses, read from a file that says it.
			Loaded.Unreadable(wrong.message ?: wrong.toString())
		}

	final override fun written(value: T): ByteArray =
		(json.encodeToString(serializer, value) + "\n").toByteArray(Charsets.UTF_8)

	/**
	 * Whether [bytes] leave out anything the file of what they say would have ([written]): a key this version writes
	 * that the version that wrote them did not, or a file written by hand that leaves out what it does not change.
	 * Every object of what would be written is looked at, inside one another. Bytes that do not read as the value
	 * lack nothing: there is no value to say what they should hold.
	 */
	fun lacksAny(bytes: ByteArray): Boolean {
		val read = read(bytes) as? Loaded.Read ?: return false

		fun lacks(whole: JsonElement, had: JsonElement?): Boolean =
			when (whole) {
				is JsonObject ->
					had !is JsonObject ||
						whole.any { (key, value) -> key !in had || lacks(value, had[key]) }
				else -> false
			}

		return try {
			lacks(
				json.encodeToJsonElement(serializer, read.value),
				json.parseToJsonElement(bytes.toString(Charsets.UTF_8)),
			)
		} catch (wrong: SerializationException) {
			false
		}
	}

	companion object {
		/** For what a program keeps for itself: read leniently, and only what is not a default written. */
		val KEPT: Json =
			Json {
				prettyPrint = true
				ignoreUnknownKeys = true
				encodeDefaults = false
			}

		/** For what a person reads and changes by hand: read leniently, and every key written, defaults too. */
		val SHOWN: Json =
			Json {
				prettyPrint = true
				ignoreUnknownKeys = true
				encodeDefaults = true
			}
	}
}
