package prime.linux

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import kotlin.io.path.createDirectory
import kotlin.io.path.writeText
import kotlin.system.measureNanoTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import prime.platform.FileKind
import prime.platform.Os

class EntriesTest {
	@TempDir
	lateinit var work: Path

	private val reading =
		OpenFlags.READ_ONLY or OpenFlags.DIRECTORY or OpenFlags.CLOSE_ON_EXEC

	private fun <T> opened(folder: Path, use: (Fd) -> T): T {
		val dir = (openat(Fd.CWD, folder.toString(), reading) as Sys.Ok).value

		return try {
			use(dir)
		} finally {
			close(dir)
		}
	}

	private fun named(dir: Fd, helped: Helped?, sorted: Boolean = true): List<String> =
		(
			entries(dir, AtFlags.SYMLINK_NO_FOLLOW, helped, {}, sorted) { name, own, _ ->
				"${name.getString(0)} ${own.kind} ${own.size}"
			} as Sys.Ok
		).value.sorted()

	@Test
	fun everyEntryIsAskedAboutOnce_HoweverManyThreadsAsk_AndInWhateverOrder() {
		assumeTrue(Os.current == Os.Linux)
		repeat(7000) { n ->
			if (n % 7 == 0)
				work.resolve("folder-$n").createDirectory()
			else
				work.resolve("file-$n").writeText("x".repeat(n % 13))
		}

		val expected =
			Files.list(work).use { all ->
				all
					.map {
						"${it.fileName} " +
							(
								if (Files.isDirectory(it))
									"${FileKind.Directory} "
								else
									"${FileKind.Regular} "
							) +
							Files.size(it)
					}.toList()
					.sorted()
			}

		val pool = Executors.newFixedThreadPool(3)

		try {
			opened(work) { assertEquals(expected, named(it, null)) }
			opened(work) { assertEquals(expected, named(it, null, sorted = false)) }
			opened(work) { assertEquals(expected, named(it, Helped(pool, 4))) }
			// Help that never comes: all of it is asked about by the thread that asked.
			opened(work) { assertEquals(expected, named(it, Helped({ }, 4))) }
			// What one of them throws is thrown to whoever asked.
			opened(work) { dir ->
				assertThrows(IllegalStateException::class.java) {
					entries(
						dir,
						AtFlags.SYMLINK_NO_FOLLOW,
						Helped(pool, 4),
					) { _, _, _ -> error("thrown") }
				}
			}
		} finally {
			pool.shutdown()
		}
	}

	// A measurement, not a check: run when asked for (PRISM_BENCH=1), since it makes a hundred thousand files.
	@Test
	fun howLongEachWayTakes() {
		assumeTrue(
			Os.current == Os.Linux && System.getenv("PRISM_BENCH") != null,
			"not asked for",
		)
		repeat(100_000) { work.resolve("file-$it").writeText("") }

		val drop = Path.of("/proc/sys/vm/drop_caches")
		val pool = Executors.newFixedThreadPool(32)

		fun once(helped: Helped?, sorted: Boolean): Long =
			opened(work) { dir ->
				measureNanoTime {
					assertEquals(
						100_000,
						(
							entries(dir, AtFlags.SYMLINK_NO_FOLLOW, helped, {
							}, sorted) { _, own, _ -> own } as Sys.Ok
						).value.size,
					)
				}
			}

		val ways =
			listOf(
				"listed order, 1 thread" to { once(null, false) },
				"inode order, 1 thread" to { once(null, true) },
				"inode order, 2 threads" to { once(Helped(pool, 2), true) },
				"inode order, 4 threads" to { once(Helped(pool, 4), true) },
				"inode order, 8 threads" to { once(Helped(pool, 8), true) },
				"inode order, 16 threads" to { once(Helped(pool, 16), true) },
				"listed order, 8 threads" to { once(Helped(pool, 8), false) },
			)

		try {
			ways.forEach { (_, way) -> repeat(3) { way() } }
			ways.forEach { (name, way) ->
				val warm = (0 until 7).minOf { way() }

				val cold =
					if (Files.isWritable(drop))
						(0 until 5).map {
							Files.writeString(drop, "3")
							way() / 1_000_000
						}
					else
						emptyList()

				println("ENTRIES-BENCH $name: warm ${warm / 1_000_000}ms; cold ${cold.sorted()}ms")
			}
		} finally {
			pool.shutdown()
		}
	}
}
