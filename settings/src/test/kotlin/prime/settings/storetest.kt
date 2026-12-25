package prime.settings

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import prime.appearance.Theme
import prime.platform.Os
import prime.platform.OwnFolders
import prime.platform.Program
import prime.stored.Loaded
import prime.ui.ScrollSpeed
import prime.ui.TextPart
import prime.window.ScrollDirection

/**
 * The preferences' file: written whole, defaults too, from the first; read leniently; one that cannot be read kept
 * beside itself; and a change written and handed to whoever holds the preferences.
 */
class StoreTest {
	private val format = PreferenceFormat(Prefs.serializer(), Prefs())

	@Test
	fun aFileNotThereIsWrittenWithEverySettingAndAChangeIsKeptAndHandedOn(
		@TempDir folder: Path,
	) {
		val file = folder.resolve("config/preferences.json")
		val store = PreferenceFile.open(format, file)

		assertEquals(Prefs(), store.value.value)
		assertNull(store.problem)
		// Every setting is there to be seen and changed by hand, defaults too.
		assertTrue(file.exists())
		assertFalse(format.lacksAny(Files.readAllBytes(file)))

		val settings = listOf("\"theme\": \"Auto\"", "\"scrollSpeed\": 1.0", "\"bindings\": {}")

		for (setting in settings)
			assertTrue(setting in file.readText(), setting)

		val changed =
			store.update {
				copy(
					look = look.copy(theme = Theme.Dark, scrolling = ScrollDirection.Reversed),
					bindings = persistentMapOf("Save" to persistentListOf("F5")),
				)
			}

		assertEquals(changed, store.value.value)
		// Read again, as the program started again reads it.
		assertEquals(changed, PreferenceFile.open(format, file).value.value)
		assertEquals(listOf(chord("F5")), changed.keys.of(Act.Save))
	}

	@Test
	fun aFileThatLeavesSettingsOutIsReadAndThenWrittenWhole(
		@TempDir folder: Path,
	) {
		val file = folder.resolve("preferences.json")

		// Written by hand, or by a version before the rest: one setting, and one this version does not know.
		file.writeText(
			"""{"look": {"theme": "Light", "scrollSpeed": 1.6}, "telemetry": true}""",
		)
		assertTrue(format.lacksAny(Files.readAllBytes(file)))

		val store = PreferenceFile.open(format, file)

		assertEquals(Theme.Light, store.value.value.look.theme)
		// A speed the slider has no place for is the nearest it has.
		assertEquals(ScrollSpeed.nearest(1.5f), store.value.value.look.scrollSpeed)
		assertEquals(Prefs().endpoint, store.value.value.endpoint)
		assertFalse(format.lacksAny(Files.readAllBytes(file)))
		assertTrue("\"endpoint\"" in file.readText())
	}

	@Test
	fun aFileThatCannotBeReadIsEveryDefaultAndIsKeptBesideItselfBeforeItIsWrittenOver(
		@TempDir folder: Path,
	) {
		val file = folder.resolve("preferences.json")

		file.writeText("""{"look": {"theme": "Sepia"}}""")

		val store = PreferenceFile.open(format, file)

		assertEquals(Prefs(), store.value.value)
		assertNotNull(store.problem)
		// Left as it is until something is changed.
		assertEquals("""{"look": {"theme": "Sepia"}}""", file.readText())
		assertFalse(format.lacksAny(Files.readAllBytes(file)))

		store.update { copy(streams = false) }

		assertEquals(
			"""{"look": {"theme": "Sepia"}}""",
			folder.resolve("preferences.json.unreadable").readText(),
		)
		assertEquals(Loaded.Read(Prefs(streams = false)), format.read(Files.readAllBytes(file)))
		assertNull(store.problem)
	}

	@Test
	fun howWindowsLookIsWrittenAsItIsSetAndReadBackTheSame() {
		val looks = PreferenceFormat(Look.serializer(), Look())

		val look =
			Look(
				theme = Theme.Dark,
				typography = Look().typography.stepped(TextPart.Menus, 3),
				scale = 1.25f,
				titlebar = false,
				scrolling = ScrollDirection.Reversed,
				scrollSpeed = ScrollSpeed.nearest(2.25f),
			)

		assertEquals(Loaded.Read(look), looks.read(looks.written(look)))
		assertEquals(Loaded.Read(Look()), looks.read("{}".toByteArray()))
		assertTrue(looks.read("[]".toByteArray()) is Loaded.Unreadable)
		assertEquals(Look(), looks.none)
	}

	@Test
	fun thePreferencesAreInTheFolderForWhatTheUserSets() {
		val folders =
			OwnFolders.of(
				Program("prism"),
				Os.Linux,
				mapOf("XDG_CONFIG_HOME" to "/home/avery/.config"),
				Path.of("/home/avery"),
			)

		assertEquals(
			Path.of("/home/avery/.config/prism/preferences.json"),
			PreferenceFile.defaultFile(folders),
		)
	}
}
