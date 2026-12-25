package prime.stored

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** A folder that names are found in and never out of. */
class WithinTest {
	@Test
	fun aNameIsFoundUnderTheFolder_AndOneThatLeadsOutOfItIsRefused(
		@TempDir root: Path,
	) {
		val home = Files.createDirectories(root.resolve("home"))
		val outside = Files.writeString(root.resolve("secret.cfg"), "quit")
		val within = Within(home)

		Files.createDirectories(home.resolve("sets"))
		Files.writeString(home.resolve("sets/shadows.cfg"), "on")
		Files.createSymbolicLink(home.resolve("link.cfg"), outside)

		val found = assertIs<Within.Found.At>(within.toRead("sets/shadows.cfg"))

		assertEquals(home.resolve("sets/shadows.cfg"), found.place.path)
		assertEquals("on", found.place.text())
		assertEquals(
			Within.Found.Missing(listOf(home.resolve("missing.cfg"))),
			within.toRead("missing.cfg"),
		)
		for (name in listOf(
			outside.toString(),
			"../secret.cfg",
			"sets/../../secret.cfg",
			"link.cfg",
			"",
		))
			assertIs<Within.Found.Refused>(within.toRead(name), name)
	}

	@Test
	fun whatIsWrittenIsUnderTheFolder_AndNeverThroughALink(
		@TempDir root: Path,
	) {
		val home = Files.createDirectories(root.resolve("home"))
		val within = Within(home)

		Files.createSymbolicLink(
			home.resolve("out"),
			Files.createDirectories(root.resolve("elsewhere")),
		)
		Files.createSymbolicLink(home.resolve("link.cfg"), root.resolve("elsewhere/target.cfg"))
		for (name in listOf(
			"../x.cfg",
			"out/x.cfg",
			root.resolve("y.cfg").toString(),
			"link.cfg",
			".",
		))
			assertIs<Within.Found.Refused>(within.toWrite(name), name)

		val place = assertIs<Within.Found.At>(within.toWrite("sets/mine.cfg")).place

		place.write("wind 0.9\n")
		assertEquals("wind 0.9\n", Files.readString(home.resolve("sets/mine.cfg")))
		// Written whole: nothing is left beside it.
		assertEquals(
			listOf("mine.cfg"),
			Files.list(home.resolve("sets")).use { all ->
				all.map { it.fileName.toString() }.toList()
			},
		)
		assertTrue(Files.notExists(root.resolve("elsewhere/x.cfg")))
	}

	@Test
	fun aFolderNotThereYetIsWrittenInto(
		@TempDir root: Path,
	) {
		val place =
			assertIs<Within.Found.At>(
				Within(root.resolve("new")).toWrite("a.cfg"),
			).place

		place.write("x")
		assertEquals("x", place.text())
	}
}
