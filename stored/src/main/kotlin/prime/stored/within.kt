package prime.stored

import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * A [folder] that files are named in by whoever is not trusted with the rest of the disk (a script, a command typed
 * at a console, a name read from a file): a name is found under it or refused, and what is found is where it says it
 * is, so that nothing read or written through here is outside the folder. A name leads out by being absolute, by
 * `..`, or by a link that points elsewhere; each is refused, and says so.
 *
 * What is found to write ([toWrite]) is written whole, as every file here is ([Place.write]): there is no other way
 * to write it.
 */
class Within(
	val folder: Path,
) {
	private val root: Path = folder.toAbsolutePath().normalize()

	/** What a name came to. */
	sealed interface Found {
		/** The file the name is, under the folder. */
		data class At(
			val place: Place,
		) : Found

		/** Nothing there: the places looked in. */
		data class Missing(
			val tried: List<Path>,
		) : Found

		/** A name that may not be had, and [why]: it leads out of the folder, or is no name at all. */
		data class Refused(
			val why: String,
		) : Found
	}

	/** A file under a [Within]'s folder, and nowhere else: made only by one, once the name was found to lead there. */
	class Place internal constructor(
		val path: Path,
	) {
		/** What the file holds, as UTF-8. */
		@Throws(IOException::class)
		fun text(): String = Files.readString(path)

		/** The file made to hold [text] and nothing else, in one step ([Snapshot]): the old file whole until then. */
		@Throws(IOException::class)
		fun write(text: String) = Snapshot.write(path, text)

		override fun equals(other: Any?): Boolean = other is Place && other.path == path

		override fun hashCode(): Int = path.hashCode()

		override fun toString(): String = path.toString()
	}

	/** [name] as a path under the folder, or why it is none. */
	private fun under(name: String): Pair<Path?, Found.Refused?> {
		val given =
			try {
				Path.of(name)
			} catch (unreadable: InvalidPathException) {
				return null to Found.Refused("'$name' is not a file's name: ${unreadable.reason}")
			}

		if (given.isAbsolute)
			return null to
				Found.Refused("'$name' is not under $folder: give the file's name there")

		val path = root.resolve(given).normalize()

		return if (!path.startsWith(root) || path == root)
			null to Found.Refused("'$name' leads out of $folder")
		else
			path to null
	}

	/** The file [name] is, to read: a regular file under the folder, really (not by a link out of it). */
	fun toRead(name: String): Found {
		val (path, refused) = under(name)

		if (path == null)
			return refused!!
		if (!Files.isRegularFile(path))
			return Found.Missing(listOf(path))

		// A link inside the folder to a file outside it leads out as surely as `..` does.
		return try {
			if (path.toRealPath().startsWith(root.toRealPath()))
				Found.At(Place(path))
			else
				Found.Refused("'$name' is a link out of $folder")
		} catch (gone: IOException) {
			Found.Missing(listOf(path))
		}
	}

	/**
	 * Where [name] is written: under the folder, by the same rule as [toRead], whether or not a file is there yet.
	 * Nothing is written through a link, and nothing under a folder that is a link out.
	 */
	fun toWrite(name: String): Found {
		val (path, refused) = under(name)

		return when {
			path == null -> refused!!
			Files.isSymbolicLink(
				path,
			) -> Found.Refused("'$name' is a link: nothing is written through one")
			!reallyWithin(path.parent) -> Found.Refused("'$name' is under a link out of $folder")
			else -> Found.At(Place(path))
		}
	}

	/** Whether [directory], as far as it exists, is really under the folder: its nearest ancestor there is, through any links. */
	private fun reallyWithin(directory: Path): Boolean {
		val existing =
			generateSequence(directory) { it.parent }.firstOrNull { Files.exists(it) }
				?: return true

		return try {
			!Files.exists(root) || existing.toRealPath().startsWith(root.toRealPath())
		} catch (unreadable: IOException) {
			false
		}
	}
}
