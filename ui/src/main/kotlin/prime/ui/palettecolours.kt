package prime.ui

import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import prime.colour.Rgb

/*
 * The palette's colours by name: what a program that lets its user make a theme lists, reads from a palette and
 * writes into one. Each colour is said here once, with what it is called, which of the palette's it is, and how a
 * palette is made with another in its place; nothing else names them one by one (palettecolourstest.kt holds that
 * none is left out, and that each writes the one it reads).
 */

/** What a colour of the palette is for, as a list of them is headed. */
enum class ColourGroup(
	val label: String,
) {
	Surfaces("Surfaces"),
	Lines("Borders and lines"),
	Text("Text"),
	Accent("Accent"),
	Danger("Danger"),
	States("Hover, press and selection"),
	Fields("Text fields"),
	Icons("File icons"),
	Marks("Search highlights"),
}

/**
 * One of the palette's colours: its [label] as a person reads it, what it is for ([group]), its colour [of] a
 * palette, and a palette with another in its place ([Palette.with]). Its name is how a file writes it.
 */
enum class PaletteColour(
	val label: String,
	val group: ColourGroup,
	val of: (Palette) -> Color,
	private val put: Palette.(Color) -> Palette,
) {
	Window("Window frame", ColourGroup.Surfaces, Palette::window, { copy(window = it) }),
	Pane("Sidebar", ColourGroup.Surfaces, Palette::pane, { copy(pane = it) }),
	Surface("Content", ColourGroup.Surfaces, Palette::surface, { copy(surface = it) }),
	Canvas("Page background", ColourGroup.Surfaces, Palette::canvas, { copy(canvas = it) }),
	Raised("Card", ColourGroup.Surfaces, Palette::raised, { copy(raised = it) }),
	Overlay(
		"Menu and popup",
		ColourGroup.Surfaces,
		Palette::overlay,
		{ copy(overlay = it) },
	),
	Sunken("Track", ColourGroup.Surfaces, Palette::sunken, { copy(sunken = it) }),
	Thumb("Track's chosen segment", ColourGroup.Surfaces, Palette::thumb, {
		copy(thumb = it)
	}),
	Scrim("Behind a dialog", ColourGroup.Surfaces, Palette::scrim, { copy(scrim = it) }),
	Shadow("Shadow", ColourGroup.Surfaces, Palette::shadow, { copy(shadow = it) }),
	Border("Border", ColourGroup.Lines, Palette::border, { copy(border = it) }),
	BorderStrong("Strong border", ColourGroup.Lines, Palette::borderStrong, {
		copy(borderStrong = it)
	}),
	Divider("Divider", ColourGroup.Lines, Palette::divider, { copy(divider = it) }),
	Focus("Keyboard focus ring", ColourGroup.Lines, Palette::focus, { copy(focus = it) }),
	Text("Text", ColourGroup.Text, Palette::text, { copy(text = it) }),
	TextMuted("Muted text", ColourGroup.Text, Palette::textMuted, { copy(textMuted = it) }),
	TextFaint("Faint text", ColourGroup.Text, Palette::textFaint, { copy(textFaint = it) }),
	Accent("Accent", ColourGroup.Accent, Palette::accent, { copy(accent = it) }),
	AccentHover("Accent, hovered", ColourGroup.Accent, Palette::accentHover, {
		copy(accentHover = it)
	}),
	AccentPressed("Accent, pressed", ColourGroup.Accent, Palette::accentPressed, {
		copy(accentPressed = it)
	}),
	OnAccent("Text on accent", ColourGroup.Accent, Palette::onAccent, {
		copy(onAccent = it)
	}),
	AccentText("Accent as text", ColourGroup.Accent, Palette::accentText, {
		copy(accentText = it)
	}),
	Danger("Danger", ColourGroup.Danger, Palette::danger, { copy(danger = it) }),
	DangerHover("Danger, hovered", ColourGroup.Danger, Palette::dangerHover, {
		copy(dangerHover = it)
	}),
	OnDanger("Text on danger", ColourGroup.Danger, Palette::onDanger, {
		copy(onDanger = it)
	}),
	DangerText("Danger as text", ColourGroup.Danger, Palette::dangerText, {
		copy(dangerText = it)
	}),
	Hover("Hovered", ColourGroup.States, Palette::hover, { copy(hover = it) }),
	Pressed("Pressed", ColourGroup.States, Palette::pressed, { copy(pressed = it) }),
	Chosen("Selected row", ColourGroup.States, Palette::chosen, { copy(chosen = it) }),
	Field("Field", ColourGroup.Fields, Palette::field, { copy(field = it) }),
	FieldEdge("Field border", ColourGroup.Fields, Palette::fieldEdge, {
		copy(fieldEdge = it)
	}),
	FieldEdgeHover("Field border, hovered", ColourGroup.Fields, Palette::fieldEdgeHover, {
		copy(fieldEdgeHover = it)
	}),
	Folder("Folder", ColourGroup.Icons, Palette::folder, { copy(folder = it) }),
	FolderFront("Folder's front", ColourGroup.Icons, Palette::folderFront, {
		copy(folderFront = it)
	}),
	Page("File", ColourGroup.Icons, Palette::page, { copy(page = it) }),
	PageEdge("File's edge", ColourGroup.Icons, Palette::pageEdge, { copy(pageEdge = it) }),
	Match("Search match", ColourGroup.Marks, Palette::match, { copy(match = it) }),
	Sought("Found in file", ColourGroup.Marks, Palette::sought, { copy(sought = it) }),
	MatchLine("Line of the match", ColourGroup.Marks, Palette::matchLine, {
		copy(matchLine = it)
	}),
	;

	/** [palette] with this colour of it [colour]. */
	internal fun into(palette: Palette, colour: Color): Palette = palette.put(colour)
}

/** This palette's [which]. */
operator fun Palette.get(which: PaletteColour): Color = which.of(this)

/** This palette with its [which] as [colour], and every other as it is. */
fun Palette.with(which: PaletteColour, colour: Color): Palette = which.into(this, colour)

/** A colour as a file writes it: `#rrggbb`, and `#rrggbbaa` where it can be seen through. */
fun Color.written(): String =
	rgb().hex + (alpha * 255f).roundToInt().let { if (it == 255) "" else "%02x".format(it) }

/** What [text] writes as a colour ([written]), the `#` or not; null where it writes none. */
fun colourWritten(text: String): Color? {
	val digits = text.trim().removePrefix("#")
	val rgb = Rgb.read(digits.take(6)) ?: return null

	return when (digits.length) {
		6 -> rgb.color()
		8 -> digits.drop(6).toIntOrNull(16)?.let { rgb.color(it / 255f) }
		else -> null
	}
}

/** Every colour of this palette as a file writes it, by its name ([PaletteColour]'s). */
fun Palette.written(): Map<String, String> =
	PaletteColour.entries.associate {
		it.name to
			this[it].written()
	}

/**
 * This palette with each colour [written] names as it is written there. A colour left out, or written as none is,
 * stays this palette's; a name no colour has is left alone: so what was written by hand, or by another version, reads.
 */
fun Palette.reading(written: Map<String, String>): Palette =
	PaletteColour.entries.fold(this) { palette, which ->
		written[which.name]?.let(::colourWritten)?.let { palette.with(which, it) } ?: palette
	}
