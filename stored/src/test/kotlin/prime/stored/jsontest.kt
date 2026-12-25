package prime.stored

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.Serializable
import org.junit.jupiter.api.Test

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
}
