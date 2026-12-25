package prime.settings

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import prime.platform.OwnFolders
import prime.stored.JsonFormat
import prime.stored.Stored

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
	/** How what an older version of the program wrote reads now, where it wrote it otherwise ([JsonFormat]). */
	current: ((JsonElement) -> JsonElement)? = null,
) : JsonFormat<P>(serializer, none, SHOWN, current)

/** The preferences' file. */
object PreferenceFile {
	/**
	 * The preferences in [file], as [format] reads them, held, and kept there as they change. Where the file is not
	 * there yet, or leaves out a setting, it is written now, every setting in it, defaults too ([JsonFormat.open]).
	 */
	fun <P> open(format: PreferenceFormat<P>, file: Path): Stored<P> = format.open(file)

	/**
	 * `preferences.json` in a program's folder for what the user sets ([OwnFolders.config]):
	 * `$XDG_CONFIG_HOME/prism` on Linux, `~/Library/Application Support/prism` on macOS, for the program `prism`.
	 */
	fun defaultFile(folders: OwnFolders): Path =
		folders.config.path.resolve("preferences.json")
}
