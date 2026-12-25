package prime.window

import java.nio.ByteBuffer
import java.nio.file.InvalidPathException
import java.nio.file.Path
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.suspendCancellableCoroutine
import org.lwjgl.sdl.SDLDialog.SDL_FILEDIALOG_OPENFILE
import org.lwjgl.sdl.SDLDialog.SDL_FILEDIALOG_OPENFOLDER
import org.lwjgl.sdl.SDLDialog.SDL_FILEDIALOG_SAVEFILE
import org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_FILTERS_POINTER
import org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_LOCATION_STRING
import org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_MANY_BOOLEAN
import org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_NFILTERS_NUMBER
import org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_TITLE_STRING
import org.lwjgl.sdl.SDLDialog.SDL_PROP_FILE_DIALOG_WINDOW_POINTER
import org.lwjgl.sdl.SDLDialog.SDL_ShowFileDialogWithProperties
import org.lwjgl.sdl.SDLError.SDL_GetError
import org.lwjgl.sdl.SDLProperties.SDL_CreateProperties
import org.lwjgl.sdl.SDLProperties.SDL_DestroyProperties
import org.lwjgl.sdl.SDLProperties.SDL_SetBooleanProperty
import org.lwjgl.sdl.SDLProperties.SDL_SetNumberProperty
import org.lwjgl.sdl.SDLProperties.SDL_SetPointerProperty
import org.lwjgl.sdl.SDLProperties.SDL_SetStringProperty
import org.lwjgl.sdl.SDL_DialogFileCallback
import org.lwjgl.sdl.SDL_DialogFileFilter
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.Pointer

/*
 * The platform's own dialogs for choosing a folder, a file or several, and a file to save as, as SDL shows them:
 * the desktop's portal on Linux (or zenity where there is none), the system's panel on a Mac and on Windows. One is
 * asked for and answered later, the windows going on meanwhile, and a platform that has no such dialog says so,
 * which is an answer like the others: whoever asks has another way to be told a file.
 */

/** What asking the user to choose came to. */
sealed interface Choice<out T> {
	data class Chose<T>(
		val chosen: T,
	) : Choice<T>

	/** The user closed the dialog without choosing. */
	data object Cancelled : Choice<Nothing>

	/** No dialog could be shown, or what it gave could not be read, and [why]. */
	data class Unavailable(
		val why: String,
	) : Choice<Nothing>
}

/**
 * A kind of file a dialog offers to show: its [name] as the dialog lists it ("Pictures"), and the [extensions] of
 * the files that are of it, each without its dot (`png`, `jpg`). One with no extensions is every file.
 */
data class FileKind(
	val name: String,
	val extensions: PersistentList<String> = persistentListOf(),
) {
	init {
		require(name.isNotBlank()) { "a kind of file has a name to be listed by" }
		// What SDL takes an extension to be: letters, digits, `-`, `_` and `.`, and none of what parts its list.
		require(
			extensions.all {
				it.isNotEmpty() && it.all(::extensionCharacter) &&
					!it.startsWith(".")
			},
		) {
			"extensions are written without the dot, of letters, digits, '-', '_' and '.': $extensions"
		}
	}

	/** The extensions as SDL takes them: parted by `;`, and `*` for every file. */
	internal val pattern: String get() = extensions.joinToString(";").ifEmpty { "*" }

	companion object {
		/** Every file, under [name]. */
		fun every(name: String = "All files"): FileKind = FileKind(name)

		private fun extensionCharacter(character: Char): Boolean =
			character.isLetterOrDigit() || character in "-_."
	}
}

/**
 * The user asked for a folder, in a dialog over this window, titled [title] and opened at [from] where the platform
 * takes one. It returns when they have chosen, or closed it.
 */
suspend fun NativeWindow.chooseFolder(title: String, from: Path? = null): Choice<Path> =
	asked(SDL_FILEDIALOG_OPENFOLDER, title, from, persistentListOf(), many = false).one()

/**
 * The user asked for a file that is there, of one of [kinds] (any file, where none is named), in a dialog over this
 * window titled [title] and opened at [from], a folder, where the platform takes one.
 */
suspend fun NativeWindow.chooseFile(
	title: String,
	from: Path? = null,
	kinds: PersistentList<FileKind> = persistentListOf(),
): Choice<Path> = asked(SDL_FILEDIALOG_OPENFILE, title, from, kinds, many = false).one()

/** As [chooseFile], for as many files as the user chooses: one at least, where they chose. */
suspend fun NativeWindow.chooseFiles(
	title: String,
	from: Path? = null,
	kinds: PersistentList<FileKind> = persistentListOf(),
): Choice<PersistentList<Path>> =
	asked(SDL_FILEDIALOG_OPENFILE, title, from, kinds, many = true)

/**
 * The user asked where to save a file, of one of [kinds], in a dialog over this window titled [title] and opened at
 * [from]: a folder, or a file whose name is the one offered. What is chosen may be a file that is there, which the
 * platform's dialog has by then asked the user about writing over.
 */
suspend fun NativeWindow.chooseSaveFile(
	title: String,
	from: Path? = null,
	kinds: PersistentList<FileKind> = persistentListOf(),
): Choice<Path> = asked(SDL_FILEDIALOG_SAVEFILE, title, from, kinds, many = false).one()

/** The one path chosen, of a dialog that lets one be chosen. */
private fun Choice<PersistentList<Path>>.one(): Choice<Path> =
	when (this) {
		is Choice.Chose -> Choice.Chose(chosen.first())
		Choice.Cancelled -> Choice.Cancelled
		is Choice.Unavailable -> this
	}

/**
 * What a dialog's answer says: [names] is what SDL gave its callback, the paths chosen, none where the user chose
 * nothing, and null where no dialog was shown ([failure] then says why, where SDL does).
 */
internal fun choiceOf(
	names: List<String>?,
	failure: String?,
): Choice<PersistentList<Path>> =
	when {
		names == null ->
			Choice.Unavailable(failure?.takeIf { it.isNotBlank() } ?: "No dialog could be shown")
		names.isEmpty() -> Choice.Cancelled
		else ->
			try {
				Choice.Chose(names.map { Path.of(it) }.toPersistentList())
			} catch (unreadable: InvalidPathException) {
				Choice.Unavailable(unreadable.message ?: "What was chosen is not a file's name")
			}
	}

/** The dialog of SDL's [kind] shown over this window, and what it was answered with. */
private suspend fun NativeWindow.asked(
	kind: Int,
	title: String,
	from: Path?,
	kinds: PersistentList<FileKind>,
	many: Boolean,
): Choice<PersistentList<Path>> =
	suspendCancellableCoroutine { asked ->
		Ui.call {
			// What SDL reads until it answers, and no longer: the callback, the kinds, and the text of each.
			lateinit var callback: SDL_DialogFileCallback

			val texts = ArrayList<ByteBuffer>()
			val filters =
				kinds
					.takeIf {
						it.isNotEmpty()
					}?.let { SDL_DialogFileFilter.calloc(it.size) }

			fun text(of: String): ByteBuffer = MemoryUtil.memUTF8(of).also(texts::add)

			kinds.forEachIndexed { at, each ->
				filters!![at].name(text(each.name)).pattern(text(each.pattern))
			}
			callback =
				SDL_DialogFileCallback.create { _, chosen, _ ->
					val names =
						chosen.takeIf { it != 0L }?.let { list ->
							generateSequence(0) { it + 1 }
								.map { MemoryUtil.memGetAddress(list + it.toLong() * Pointer.POINTER_SIZE) }
								.takeWhile { it != 0L }
								.map { MemoryUtil.memUTF8(it) }
								.toList()
						}

					val choice = choiceOf(names, if (names == null) SDL_GetError() else null)

					// Freed once it has returned, not from within itself.
					Ui.dispatch(EmptyCoroutineContext) {
						callback.free()
						filters?.free()
						texts.forEach(MemoryUtil::memFree)
					}
					if (asked.isActive)
						asked.resume(choice)
				}

			val properties = SDL_CreateProperties()

			SDL_SetPointerProperty(properties, SDL_PROP_FILE_DIALOG_WINDOW_POINTER, sdl)
			SDL_SetStringProperty(properties, SDL_PROP_FILE_DIALOG_TITLE_STRING, title)
			SDL_SetBooleanProperty(properties, SDL_PROP_FILE_DIALOG_MANY_BOOLEAN, many)
			from?.let {
				SDL_SetStringProperty(properties, SDL_PROP_FILE_DIALOG_LOCATION_STRING, it.toString())
			}
			filters?.let {
				SDL_SetPointerProperty(properties, SDL_PROP_FILE_DIALOG_FILTERS_POINTER, it.address())
				SDL_SetNumberProperty(
					properties,
					SDL_PROP_FILE_DIALOG_NFILTERS_NUMBER,
					kinds.size.toLong(),
				)
			}
			SDL_ShowFileDialogWithProperties(kind, callback, 0L, properties)
			SDL_DestroyProperties(properties)
		}
	}
