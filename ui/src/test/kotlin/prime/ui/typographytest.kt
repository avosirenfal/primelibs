package prime.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

/**
 * The values a window is told how to draw by, as they are kept: the fonts of its parts, and how far the wheel
 * scrolls.
 */
class TypographyTest {
	private val json = Json { encodeDefaults = true }

	@Test
	fun theTypographyIsWrittenAndReadBack_WhatIsNotChosenTheDefault() {
		val read =
			json.decodeFromString(
				Typography.serializer(),
				"""{ "menus": { "points": 13.5 }, "content": { "family": "Inter" } }""",
			)

		assertEquals("Inter", read.familyOf(TextPart.Content))
		assertEquals(13.5f, read.pointsOf(TextPart.Menus))
		// What is not chosen is the default.
		assertEquals(TextPart.General.points, read.pointsOf(TextPart.General))
		assertEquals(null, read.general.points)
		assertEquals(
			read,
			json.decodeFromString(
				Typography.serializer(),
				json.encodeToString(Typography.serializer(), read),
			),
		)
		// A size is within what can be read, and steps half a point at a time.
		assertEquals(
			Typography.LARGEST,
			Typography(general = FontChoice(points = 90f)).pointsOf(TextPart.General),
		)
		assertEquals(
			11.5f,
			Typography().stepped(TextPart.General, 1).pointsOf(TextPart.General),
		)
	}

	@Test
	fun eachPartsTextIsSteppedApart_TheContentsAsTheWheelZoomsIt() {
		val larger = Typography().stepped(TextPart.Content, 4)

		assertEquals(TextPart.Content.points + 2f, larger.pointsOf(TextPart.Content))
		assertEquals(TextPart.General.points, larger.pointsOf(TextPart.General))
		assertEquals(TextPart.Menus.points, larger.pointsOf(TextPart.Menus))
		assertEquals(
			Typography.SMALLEST,
			larger.stepped(TextPart.Content, -100).pointsOf(TextPart.Content),
		)

		// The types a window draws with are made from them: the content's lines taller as its text is larger.
		val types = Types.of(Palette.Light, larger)

		assertEquals(types.general, Type.of(Palette.Light))
		assertEquals(Type.of(Palette.Light, TextPart.Content.points + 2f), types.content)
	}

	@Test
	fun whatIsWrittenAtLengthIsSetInTheFamilyChosenForItsPart_AndMonospaceWhereNoneIs() {
		val usual = Types.of(Palette.Light, Typography())

		val chosen =
			Types.of(
				Palette.Light,
				Typography().with(TextPart.Content, FontChoice(family = "DejaVu Serif")),
			)

		// As a command's words but for its line, which keeps the room a line's height gives over and under the letters.
		assertEquals(
			usual.content.mono,
			usual.content.written.copy(lineHeightStyle = usual.content.mono.lineHeightStyle),
		)
		assertEquals(
			LineHeightStyle.Trim.None,
			usual.content.written.lineHeightStyle
				?.trim,
		)
		assertNotEquals(
			LineHeightStyle.Trim.None,
			usual.content.mono.lineHeightStyle
				?.trim,
		)
		// The system's own monospace, where it names one that is; Compose's list of them, where it does not.
		assertEquals(Monospace, usual.content.written.fontFamily)
		assertEquals(systemMonospace == null, Monospace == FontFamily.Monospace)
		assertNotEquals(Monospace, chosen.content.written.fontFamily)
		assertEquals(chosen.content.body.fontFamily, chosen.content.written.fontFamily)
		// A command's words are set as they are typed, whatever is chosen; and the other parts are as they were.
		assertEquals(Monospace, chosen.content.mono.fontFamily)
		assertEquals(usual.general, chosen.general)
	}

	@Test
	fun aWheelSpedUpIsWrittenAsTimes_AndReadAsTheNearestSpeed() {
		assertEquals(1f, ScrollSpeed.USUAL.times)

		val faster = ScrollSpeed.nearest(1.5f)
		val written = json.encodeToString(ScrollSpeed.serializer(), faster)

		assertEquals("1.5", written)
		assertEquals(faster, json.decodeFromString(ScrollSpeed.serializer(), written))

		// Written by hand past the fastest, or between two speeds: read as the nearest there is.
		fun read(times: String) = json.decodeFromString(ScrollSpeed.serializer(), times)

		assertEquals(ScrollSpeed.ALL.last(), read("40"))
		assertEquals(ScrollSpeed.ALL.first(), read("0"))
		assertEquals(1.25f, read("1.3").times)
	}
}
