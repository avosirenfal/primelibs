package prime.platform

import java.nio.file.Path
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FoldersTest {
	private val home = Path.of("/home/a")

	@Test
	fun linuxsAreTheXdgFoldersOrTheirDefaults() {
		val defaults = OwnFolders.of(Program("prime"), Os.Linux, emptyMap(), home)

		assertEquals(
			OwnFolder(Path.of("/home/a/.config/prime"), "\$XDG_CONFIG_HOME/prime"),
			defaults.config,
		)
		assertEquals(Path.of("/home/a/.cache/prime"), defaults.cache.path)
		assertEquals(Path.of("/home/a/.local/state/prime"), defaults.state.path)
		assertEquals(Runtime.Missing("XDG_RUNTIME_DIR is not set"), defaults.runtime)

		val said =
			OwnFolders.of(
				Program("prime"),
				Os.Linux,
				mapOf(
					"XDG_CACHE_HOME" to "/c",
					"XDG_STATE_HOME" to "relative",
					"XDG_RUNTIME_DIR" to "/run/user/1",
				),
				home,
			)

		assertEquals(Path.of("/c/prime"), said.cache.path)
		assertEquals(
			Path.of("/home/a/.local/state/prime"),
			said.state.path,
			"a relative folder is no folder",
		)
		assertEquals(
			Runtime.At(
				OwnFolder(Path.of("/run/user/1/prime"), "\$XDG_RUNTIME_DIR/prime"),
			),
			said.runtime,
		)
	}

	@Test
	fun macOSsAreTheLibrarysAndTheUsersTemporaryFolder() {
		val folders =
			OwnFolders.of(
				Program("prime"),
				Os.MacOS,
				mapOf("TMPDIR" to "/var/folders/xy/abc/T/"),
				home,
				null,
			)

		assertEquals(
			OwnFolder(
				Path.of("/home/a/Library/Application Support/prime"),
				"~/Library/Application Support/prime",
			),
			folders.config,
		)
		assertEquals(folders.config, folders.state)
		assertEquals(
			OwnFolder(
				Path.of("/home/a/Library/Caches/prime"),
				"~/Library/Caches/prime",
			),
			folders.cache,
		)
		assertEquals(
			Runtime.At(
				OwnFolder(Path.of("/var/folders/xy/abc/T/prime"), "\$TMPDIR/prime"),
			),
			folders.runtime,
		)
		assertEquals(
			Runtime.Missing("TMPDIR is not set"),
			OwnFolders.of(Program("prime"), Os.MacOS, emptyMap(), home, null).runtime,
		)
		// The system's own word for it comes before the variable: a daemon launchd starts is given no variable,
		// and a shell may be given another's.
		assertEquals(
			Runtime.At(
				OwnFolder(Path.of("/var/folders/xy/abc/T/prime"), "\$TMPDIR/prime"),
			),
			OwnFolders
				.of(
					Program("prime"),
					Os.MacOS,
					mapOf("TMPDIR" to "/tmp/nix-shell"),
					home,
					Path.of("/var/folders/xy/abc/T"),
				).runtime,
		)
	}

	@Test
	fun aProgramsNameIsOneFoldersName() {
		for (name in listOf("", " ", ".", "..", "a/b", "a\\b", "/abs"))
			assertFailsWith<IllegalArgumentException>(name) { Program(name) }
		assertEquals("prism", Program("prism").name)
	}

	@Test
	fun theJvmsNamesAreThePlatforms() {
		assertEquals(Os.MacOS, Os.named("Mac OS X"))
		assertEquals(Os.Windows, Os.named("Windows 11"))
		assertEquals(Os.Linux, Os.named("Linux"))
	}
}
