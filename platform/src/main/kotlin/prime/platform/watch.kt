package prime.platform

import java.io.IOException
import java.nio.file.ClosedWatchServiceException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.nio.file.WatchService
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/*
 * A folder watched for what is made, changed and taken away in it, on every platform: through what the platform
 * itself tells a program of its files (inotify on Linux, the directory's change notices on Windows), and by
 * looking again every few seconds where the Java runtime has nothing better (macOS).
 */

/**
 * The folder [folder] watched, until it is [close]d: the files directly in it that were made, changed or taken
 * away are told to whoever asked, a burst of changes at once, on a thread of the watch's own.
 */
class FolderWatch private constructor(
	private val service: WatchService,
) : AutoCloseable {
	/** No more is told, once what is being told now is. */
	override fun close() {
		try {
			service.close()
		} catch (_: IOException) {
			// One that cannot be closed is one that says no more.
		}
	}

	companion object {
		/** How long after a change the next is waited for, so that a file written in pieces is told once. */
		private const val SETTLE_MILLIS = 80L

		/**
		 * [folder] watched, each burst of changes given to [changed] as the paths changed; null where it is no
		 * folder, or the platform will not watch it. What [changed] throws ends nothing.
		 */
		@Suppress("ktlint:house:no-broad-catch")
		fun of(folder: Path, changed: (Set<Path>) -> Unit): FolderWatch? {
			val service =
				try {
					folder.fileSystem.newWatchService().also {
						folder.register(it, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE)
					}
				} catch (_: IOException) {
					return null
				} catch (_: UnsupportedOperationException) {
					return null
				}

			thread(isDaemon = true, name = "watch ${folder.fileName}") {
				try {
					while (true) {
						val seen = mutableSetOf<Path>()
						var key = service.take()

						// What follows closely is part of the same change.
						while (key != null) {
							key.pollEvents().mapNotNullTo(
								seen,
							) { (it.context() as? Path)?.let(folder::resolve) }
							if (!key.reset() && !Files.isDirectory(folder))
								return@thread
							key = service.poll(SETTLE_MILLIS, TimeUnit.MILLISECONDS)
						}
						try {
							changed(seen)
						} catch (_: Exception) {
							// Whoever is told is not what watches: this is the whole of the thread that does, and
							// nothing thrown by another's code is to end it.
						}
					}
				} catch (_: ClosedWatchServiceException) {
					// Closed: nothing more is told.
				} catch (_: InterruptedException) {
					// The same.
				}
			}

			return FolderWatch(service)
		}
	}
}
