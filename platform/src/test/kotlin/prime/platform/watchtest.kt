package prime.platform

import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A folder watched. */
class WatchTest {
	@Test
	fun `a file written in a watched folder is told, and nothing after the watch is closed`() {
		val folder = Files.createTempDirectory("watch")
		val told = LinkedBlockingQueue<Set<java.nio.file.Path>>()
		val watch = assertNotNull(FolderWatch.of(folder) { told.put(it) })
		val file = folder.resolve("a.json")

		file.writeText("{}")

		// Where the platform is looked at every few seconds, it is waited for as long.
		val first = assertNotNull(told.poll(30, TimeUnit.SECONDS))

		assertTrue(file in first)
		watch.close()
		told.clear()
		file.writeText("{ }")
		assertNull(told.poll(500, TimeUnit.MILLISECONDS))
	}

	@Test
	fun `what is no folder is not watched`() {
		assertNull(FolderWatch.of(Files.createTempDirectory("watch").resolve("gone")) { })
	}
}
