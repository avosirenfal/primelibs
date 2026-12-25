package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The controls, the layouts, the menus and the glyphs as they are drawn, in both palettes. Drawn headless, which is
 * the test that they compose at all; with `-Pui.screenshots=DIR` what was drawn is kept there to look at.
 */
class DrawnTest {
	private fun kept(name: String, png: ByteArray, least: Int = 20_000) {
		assertTrue(png.size > least, "$name: ${png.size} bytes")
		System.getProperty("ui.screenshots")?.takeIf { it.isNotBlank() }?.let { dir ->
			Path
				.of(dir)
				.createDirectories()
				.resolve("$name.png")
				.writeBytes(png)
		}
	}

	/** [content] on a window's surface, in both palettes, with nothing moving for its own sake. */
	private fun drawn(
		name: String,
		width: Int,
		height: Int,
		least: Int = 20_000,
		content: @Composable () -> Unit,
	) {
		for ((tone, palette) in listOf("light" to Palette.Light, "dark" to Palette.Dark))
			kept(
				"$name-$tone",
				renderedPng(width, height, palette, scale = 2f) {
					CompositionLocalProvider(LocalMotion provides false) {
						Box(Modifier.fillMaxSize().background(LocalPalette.current.canvas)) { content() }
					}
				},
				least,
			)
	}

	@Test
	fun aMenuWithItsBoxesItsRingsAndAMenuOfThingsToDoDraw() {
		// Something done, a box and a ring each look like what they are, in every menu.
		val filters =
			menu<Unit> {
				button("Clear filters", Unit)
				separator()
				check("Folders", on = false, Unit)
				check("Images", on = true, Unit)
				check("Videos", on = true, Unit)
				separator()
				check("Show hidden files", on = false, Unit)
			}

		val sort =
			menu<Unit> {
				radio("Name", on = true, Unit)
				radio("Size", on = false, Unit)
				radio("Modified", on = false, Unit, enabled = false)
			}

		val row =
			menu<Unit> {
				item("Open", Unit, keys = "Enter")
				separator()
				item("Rename", Unit, keys = "F2")
				item("Copy", Unit, keys = "Ctrl+C")
				item("Paste", Unit, keys = "Ctrl+V", enabled = false)
				submenu("Sort by") {
					radio("Name", on = true, Unit)
				}
				separator()
				item("Delete", Unit, keys = "Delete")
			}

		drawn("menus", 1100, 420) {
			for ((menu, at) in listOf(filters to 40, sort to 780, row to 1480))
				MenuPopup(menu, MenuAnchor.At(IntOffset(at, 40)), {}, {})
		}
	}

	@Test
	fun theControlsDraw() =
		drawn("controls", 900, 760) {
			Column(
				Modifier.padding(Space.xl),
				verticalArrangement = Arrangement.spacedBy(Space.l),
			) {
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.s),
				) {
					PushButton("Generate", Emphasis.Primary, enabled = true, glyph = Glyph.Play) {}
					PushButton("Delete", Emphasis.Danger, enabled = true) {}
					PushButton("Cancel", Emphasis.Secondary, enabled = true) {}
					PushButton("Reset", Emphasis.Quiet, enabled = true) {}
					PushButton("Disabled", Emphasis.Secondary, enabled = false) {}
					ToolButton(Glyph.Undo, "Undo", enabled = true) {}
					ToolButton(Glyph.Redo, "Redo", enabled = false) {}
					ToolButton(Glyph.Tree, "Tree", enabled = true, selected = true) {}
				}
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.l),
				) {
					Field("", {}, Modifier.width(220.dp), hint = "Search", leading = Glyph.Search)
					Field("claude", {}, Modifier.width(160.dp), onClear = {})
					Select(persistentListOf("Small", "Medium", "Large"), "Medium", {
						it
					}, Modifier.width(140.dp)) {}
					ComboBox(
						persistentListOf(OptionGroup(persistentListOf("Inter", "Noto Sans"))),
						"Inter",
						{ it },
						Modifier.width(180.dp),
					) {}
				}
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.l),
				) {
					CheckBox("Stream", checked = true) {}
					CheckBox("Echo", checked = false) {}
					TriBox("All", androidx.compose.ui.state.ToggleableState.Indeterminate) {}
					Switch(on = true) {}
					Switch(on = false) {}
					Radio(chosen = true)
					Radio(chosen = false)
					Spinner(LocalPalette.current.accent)
				}
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.l),
				) {
					Segmented(persistentListOf("Editor", "Tree", "Both"), "Tree", { it }) {}
					Toggles(
						persistentListOf(Held.Shift, Held.Ctrl, Held.Alt),
						persistentSetOf(Held.Ctrl),
						{ it.label },
					) {}
					Stepper("11 pt", smaller = true, larger = true) {}
					Slider(ScrollSpeed.ALL.toPersistentList(), ScrollSpeed.nearest(2f)) {}
				}
				Row(
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(Space.s),
				) {
					Chip("temperature 0.8") {}
					Chip("top-p 0.95", onRemove = {}) {}
					Chip("Press a key", strong = true) {}
				}
				Tabs(persistentListOf("Sampling", "Model", "Keys"), "Model", { it }) {}
				EmptyState(Glyph.Branch, "No branches yet", "Generate a completion to start one.")
			}
		}

	@Test
	fun aPageOfCardsAndAModalOverItDraw() =
		drawn("page", 900, 760) {
			Page("Sampling", "How the next token is chosen.") {
				Section("Text", description = "Font and size for each part of a window.") {
					Card {
						SettingRow("Content", description = "The editor and the tree") {
							Stepper("11 pt", smaller = true, larger = true) {}
						}
						SettingRow("Stream", description = "Show tokens as they come") {
							Switch(on = true) {}
						}
						Notice("Connected", Tone.Good, detail = "The model answers.")
						Notice("No API key", Tone.Bad, detail = "Requests will be refused.")
						CardItem {
							Labelled("Model", help = "As the provider names it.", tip = "More to say.") {
								Field("", {}, hint = "Name")
							}
						}
					}
				}
				Section("Branches") {
					Card {
						Column(Modifier.fillMaxWidth().padding(Space.xs)) {
							ListHeading("Recent")
							ListRow("main", chosen = true, glyph = Glyph.Branch, subtitle = "12 nodes") {}
							ListRow("alternative ending", glyph = Glyph.Branch) {}
						}
					}
				}
			}
			Modal(
				"Delete this branch?",
				onDismiss = {},
				width = ModalWidth.Small,
				buttons = {
					ButtonRow(
						Act("Delete", "yes") {},
						secondary = persistentListOf(Act("Cancel", "no") {}),
						aside = persistentListOf(Act("Copy", "copy") {}),
						danger = true,
						note = "Cannot be undone",
					)
				},
			) {
				Text("Its nodes go with it.", style = LocalType.current.body)
			}
		}

	@Test
	fun everyGlyphDraws_AtAnySize() =
		drawn("glyphs", 900, 560) {
			val palette = LocalPalette.current
			val type = LocalType.current

			Column(
				Modifier.padding(Space.l),
				verticalArrangement = Arrangement.spacedBy(Space.m),
			) {
				for (row in Glyph.entries.chunked(8))
					Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
						for (glyph in row)
							Row(
								Modifier.width(100.dp),
								verticalAlignment = Alignment.CenterVertically,
								horizontalArrangement = Arrangement.spacedBy(Space.xs),
							) {
								GlyphIcon(glyph, palette.text, 24.dp)
								GlyphIcon(glyph, palette.textMuted, type.icon)
								Text(glyph.name, style = type.muted, maxLines = 1)
							}
					}
			}
		}

	@Test
	fun contentDrawnLargerIsLaidOutAgainAtThatSize() {
		@Composable
		fun Sample() =
			Column(
				Modifier.padding(Space.l),
				verticalArrangement = Arrangement.spacedBy(Space.s),
			) {
				Text("The quick brown fox", style = LocalType.current.body)
				PushButton("Generate", Emphasis.Primary, enabled = true) {}
			}

		drawn("scaled", 600, 260, least = 5_000) {
			Row {
				Box(Modifier.width(200.dp)) { Sample() }
				Box(Modifier.width(400.dp)) { Scaled(1.5f) { Sample() } }
			}
		}
	}
}
