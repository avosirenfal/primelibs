package prime.linux

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectory
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import prime.platform.FileKind

/** The calls that change names, and a ring asked what plain calls are asked: each must say the same. */
class RingTest {
	@TempDir
	lateinit var dir: Path

	@Test
	fun aRenameThatMayNotReplaceIsRefusedWhereSomethingIsThere_AndWhatIsThereIsUntouched() {
		dir.resolve("a").writeText("a")
		dir.resolve("b").writeText("b")

		withOpened(Fd.CWD, dir.toString(), OpenFlags.DIRECTORY_FOR_READING) { fd ->
			assertEquals(
				Sys.Failed("renameat2", Errno.EEXIST),
				rename(fd, "a", fd, "b", RenameFlags.NO_REPLACE),
			)
			assertEquals(Sys.Ok(Unit), rename(fd, "a", fd, "c", RenameFlags.NO_REPLACE))
			Sys.Ok(Unit)
		}.orThrow()
		assertEquals("b", Files.readString(dir.resolve("b")))
		assertEquals("a", Files.readString(dir.resolve("c")))
		assertTrue(Files.notExists(dir.resolve("a")))
	}

	@Test
	fun anEntryIsRemovedFromTheDirectoryThatIsOpen_AFolderOnlyWhenAskedAsOneAndEmpty() {
		val folder = dir.resolve("folder").createDirectory()

		folder.resolve("file").writeText("x")
		withOpened(Fd.CWD, dir.toString(), OpenFlags.DIRECTORY_FOR_READING) { fd ->
			assertEquals(
				Sys.Failed("unlinkat", Errno.EISDIR),
				unlink(fd, "folder", directory = false),
			)
			assertEquals(
				Sys.Failed("unlinkat", Errno.ENOTEMPTY),
				unlink(fd, "folder", directory = true),
			)
			assertEquals(Sys.Ok(Unit), unlink(fd, "folder/file", directory = false))
			assertEquals(Sys.Ok(Unit), unlink(fd, "folder", directory = true))
			assertEquals(
				Sys.Failed("unlinkat", Errno.ENOENT),
				unlink(fd, "folder", directory = true),
			)
			Sys.Ok(Unit)
		}.orThrow()
	}

	@Test
	fun aRingAskedManyAtOnceSaysOfEachWhatAskingAloneSays() {
		assumeTrue(Ring.supported, "no io_uring here")

		val names = (0 until 1000).map { "file-$it" }

		names.forEachIndexed { index, name ->
			if (index % 3 == 0)
				dir.resolve(name).createDirectory()
			else if (index % 3 == 1)
				dir.resolve(name).writeText("x".repeat(index))
		}

		val (ringed, alone) =
			withOpened(Fd.CWD, dir.toString(), OpenFlags.DIRECTORY_FOR_READING) { fd ->
				Ring.open(64).map { ring ->
					ring.use {
						// More than the ring holds, twice over: asked in pieces, and the ring used again.
						it.statx(fd, names, AtFlags.SYMLINK_NO_FOLLOW).also { first ->
							assertEquals(first, it.statx(fd, names, AtFlags.SYMLINK_NO_FOLLOW))
						} to names.map { name -> statx(fd, name, AtFlags.SYMLINK_NO_FOLLOW) }
					}
				}
			}.orThrow()

		assertEquals(alone, ringed)
		assertEquals(FileKind.Directory, (ringed[0] as Sys.Ok).value.kind)
		assertEquals(Sys.Failed("statx", Errno.ENOENT), ringed[2])
		assertEquals(997L, (ringed[997] as Sys.Ok).value.size)
	}
}
