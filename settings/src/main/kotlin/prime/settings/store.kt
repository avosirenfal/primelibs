package prime.settings

import prime.platform.OwnFolders
import prime.stored.JsonFormat
import prime.stored.Stored
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.KSerializer

/*
 * Where the preferences are kept, and how a change reaches every window. They are a value kept in a file
 * (prime.stored.Stored): the store holds what they are now as a state every window collects, and a change is made
 * through the store alone, which reads the file as it is, makes the change to that, writes it whole, and hands it
 * to every window. No window reads the file, and nothing reads it again because it changed. A process has one
 * store of the file, read once as it starts; a file changed by hand while the program runs is as it was written the
 * next time the program starts.
 */

/**
 * Preferences as a file: JSON, as [serializer] writes them, every setting written, defaults too, so the file shows
 * what can be set, and read leniently (a setting it does not know is left alone). A file that does not read as
 * preferences is every default meanwhile ([none]), and is kept beside itself (`.unreadable`) before anything is
 * written over it.
 */
class PreferenceFormat<P>(
	serializer: KSerializer<P>,
	none: P,
) : JsonFormat<P>(serializer, none, SHOWN)

/** The preferences' file. */
object PreferenceFile {
	/**
	 * The preferences in [file], as [format] reads them, held, and kept there as they change. Where the file is not
	 * there yet, or leaves out a setting ([PreferenceFormat.lacksAny]), it is written now, every setting in it,
	 * defaults too: so that what can be set is there to be seen and changed by hand from the first. A file that cannot
	 * be read is left as it is until something is changed, and one that cannot be written is only held.
	 */
	fun <P> open(format: PreferenceFormat<P>, file: Path): Stored<P> =
		Stored.of(file, format).also { store ->
			val complete =
				store.problem != null ||
					try {
						Files.exists(file) && !format.lacksAny(Files.readAllBytes(file))
					} catch (unread: IOException) {
						true
					}

			if (!complete)
				try {
					store.update { this }
				} catch (unwritten: IOException) {
					// Held, and written with the first change, where it can be by then.
				}
		}

	/**
	 * `preferences.json` in a program's folder for what the user sets ([OwnFolders.config]):
	 * `$XDG_CONFIG_HOME/prism` on Linux, `~/Library/Application Support/prism` on macOS, for the program `prism`.
	 */
	fun defaultFile(folders: OwnFolders): Path =
		folders.config.path.resolve("preferences.json")
}
