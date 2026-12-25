package prime.stored

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** A value as a file of JSON. */
class JsonFormatTest {
	@Serializable
	data class Inner(
		val depth: Int = 1,
	)

	@Serializable
	data class Kept(
		val name: String = "none",
		val count: Int = 0,
		val inner: Inner = Inner(),
	)

	private val kept = JsonFormat(Kept.serializer(), Kept())
	private val shown = JsonFormat(Kept.serializer(), Kept(), JsonFormat.SHOWN)

	@Test
	fun whatIsWrittenIsReadBackAsItWas() {
		val value = Kept("a", 3, Inner(7))

		for (format in listOf(kept, shown))
			assertEquals(Loaded.Read(value), format.read(format.written(value)))
	}

	@Test
	fun aKeyNotKnownIsLeftAlone_AndWhatIsNotTheValueIsUnreadable() {
		assertEquals(
			Loaded.Read(Kept(name = "a")),
			kept.read("""{"name": "a", "later": true}""".toByteArray()),
		)
		assertIs<Loaded.Unreadable>(kept.read("not json".toByteArray()))
		assertIs<Loaded.Unreadable>(kept.read("""{"count": "many"}""".toByteArray()))
	}

	@Test
	fun onlyWhatIsShownWritesDefaults_AndSaysWhatAFileLeavesOut() {
		assertEquals("{}\n", kept.written(Kept()).decodeToString())
		assertTrue("\"count\": 0" in shown.written(Kept()).decodeToString())
		assertTrue(shown.lacksAny("""{"name": "a"}""".toByteArray()))
		assertTrue(shown.lacksAny("""{"name": "a", "count": 1, "inner": {}}""".toByteArray()))
		assertFalse(shown.lacksAny(shown.written(Kept("a"))))
		// Nothing says what an unreadable file should hold.
		assertFalse(shown.lacksAny("not json".toByteArray()))
	}

	/** A value an older version wrote with its count called `number`. */
	private val renamed =
		JsonFormat(Kept.serializer(), Kept(), JsonFormat.SHOWN) { read ->
			val old = (read as? JsonObject)?.get("number")?.takeUnless { "count" in read }

			old?.let { JsonObject(read - "number" + ("count" to it)) } ?: read
		}

	@Test
	fun whatAnOlderVersionWroteIsReadAsThisOneWritesIt_AndTheFileWrittenAgainSayingSo(
		@TempDir folder: Path,
	) {
		val older = """{"name": "a", "number": 4, "inner": {"depth": 1}}"""

		assertEquals(Loaded.Read(Kept("a", 4, Inner(1))), renamed.read(older.toByteArray()))
		// What this version writes is read as it is, whatever else the file says.
		assertEquals(
			Loaded.Read(Kept("a", 5)),
			renamed.read("""{"name": "a", "number": 4, "count": 5}""".toByteArray()),
		)
		// And what is no value is unreadable still.
		assertIs<Loaded.Unreadable>(renamed.read("not json".toByteArray()))
		assertIs<Loaded.Unreadable>(renamed.read("""{"number": "many"}""".toByteArray()))

		val file = folder.resolve("kept.json").also { Files.writeString(it, older) }

		assertEquals(Kept("a", 4, Inner(1)), renamed.open(file).value.value)
		assertEquals(
			renamed.written(Kept("a", 4, Inner(1))).decodeToString(),
			Files.readString(file),
		)
	}

	@Test
	fun aFileOpenedIsMadeWhole_AndOneThatIsWholeIsLeftAsItIs(
		@TempDir folder: Path,
	) {
		val file = folder.resolve("kept.json")

		// Not there yet: written, every key in it.
		assertEquals(Kept(), shown.open(file).value.value)
		assertEquals(shown.written(Kept()).decodeToString(), Files.readString(file))

		// Whole, but not as this would lay it out: left alone.
		val whole = """{"name":"a","count":1,"inner":{"depth":2}}"""

		Files.writeString(file, whole)
		assertEquals(Kept("a", 1, Inner(2)), shown.open(file).value.value)
		assertEquals(whole, Files.readString(file))

		// Unreadable: every default meanwhile, and the file as it was.
		Files.writeString(file, "not json")
		shown.open(file).let {
			assertEquals(Kept(), it.value.value)
			assertTrue(it.problem != null)
		}
		assertEquals("not json", Files.readString(file))
	}
}
