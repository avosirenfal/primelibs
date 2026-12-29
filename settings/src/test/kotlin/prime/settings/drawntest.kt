package prime.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.appearance.Theme
import prime.keys.Finding
import prime.keys.Rebinding
import prime.keys.Slot
import prime.ui.LocalMotion
import prime.ui.LocalPalette
import prime.ui.Palette
import prime.ui.ScrollSpeed
import prime.ui.TextPart
import prime.ui.renderedPng

/**
 * The preferences window, drawn headless in both palettes, as large as a window of settings: each of the pages every
 * application has, and one of its own. That they compose and draw at all is the test; with
 * `-Psettings.screenshots=DIR` what was drawn is kept there to look at.
 */
class DrawnTest {
	private fun kept(name: String, png: ByteArray) {
		assertTrue(png.size > 20_000, "$name: ${png.size} bytes")
		System.getProperty("settings.screenshots")?.takeIf { it.isNotBlank() }?.let { dir ->
			Path
				.of(dir)
				.createDirectories()
				.resolve("$name.png")
				.writeBytes(png)
		}
	}

	/** [content] on a window's surface, in both palettes, with nothing moving for its own sake. */
	private fun drawn(name: String, content: @Composable () -> Unit) {
		for ((tone, palette) in listOf("light" to Palette.Light, "dark" to Palette.Dark))
			kept(
				"$name-$tone",
				renderedPng(WIDTH, HEIGHT, palette, scale = 2f) {
					CompositionLocalProvider(LocalMotion provides false) {
						Box(Modifier.fillMaxSize().background(LocalPalette.current.canvas)) { content() }
					}
				},
			)
	}

	/** The window over [settings], which nothing changes. */
	private fun window(name: String, settings: Settings<Prefs>) =
		drawn(name) { SettingsView(settings, PAGES, {}, onApply = {}, onClose = {}) }

	@Test
	fun theDisplayPageDraws() =
		window(
			"settings-display",
			Settings(Prefs(), page = Pages.DISPLAY).edited {
				it.copy(
					look =
						it.look.copy(
							theme = Theme.Dark,
							typography = it.look.typography.stepped(TextPart.Content, 2),
						),
				)
			},
		)

	@Test
	fun theInputPageDraws() =
		window(
			"settings-input",
			Settings(
				Prefs(look = Look(scrollSpeed = ScrollSpeed.nearest(1.5f))),
				page = Pages.INPUT,
			),
		)

	@Test
	fun theKeyBindingsPageDraws_AsItComes_WithAChordTakenAndOneAwaited_AndFoundByWords() {
		val opened = Settings(Prefs(), page = Pages.BINDINGS)

		/** [settings] as the page leaves them once [made] of its keys. */
		fun Settings<Prefs>.keyed(made: (Rebinding) -> Rebinding): Settings<Prefs> =
			KEYS.rebound(this, made(KEYS.rebinding(this)))

		window("settings-keys", opened)

		// Saving given F5, which refreshing had: said over the list, both marked, and only the two shown.
		val saving = Slot.Bound(Act.Save, chord("Ctrl+S"))
		val given = opened.keyed { it.awaiting(saving).pressed(chord("F5")) }

		window("settings-keys-changed", given.keyed { it.finding(Finding.Changed) })
		// Going back waiting for one more chord.
		window("settings-keys-awaited", given.keyed { it.awaiting(Slot.New(Act.Back)) })
		// A key refused, where the action is heard while text is edited.
		window(
			"settings-keys-refused",
			opened.keyed {
				it.awaiting(Slot.Bound(Act.Run, chord("Ctrl+Enter"))).pressed(chord("K"))
			},
		)
		window("settings-keys-found", opened.keyed { it.finding(Finding.Words("zoom")) })
	}

	@Test
	fun theKeysOfALayerDraw_InheritedAndSetThere_WithWhatTheApplicationMarks() {
		val opened =
			Settings(
				Prefs(picker = persistentMapOf("Refresh" to persistentListOf("F7"))),
				page = "${Pages.BINDINGS}:picker",
			)

		drawn("settings-layer") {
			SettingsView(opened, LAYER_PAGES, {}, onApply = {}, onClose = {})
		}
	}

	@Test
	fun theApplicationsOwnPageDraws() =
		window("settings-own", Settings(Prefs(), page = "inference"))

	@Test
	fun theWindowThatBindsOneKeyDraws() =
		drawn("settings-bind") { BindLayer(Act.Save, Act.DEFAULT) {} }

	private companion object {
		const val WIDTH = 900
		const val HEIGHT = 640
	}
}
