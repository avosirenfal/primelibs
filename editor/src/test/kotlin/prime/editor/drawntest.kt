package prime.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.math.abs
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.decoration.Decorations
import prime.decoration.Edit
import prime.decoration.Inlay
import prime.decoration.LineMark
import prime.decoration.Look
import prime.decoration.Note
import prime.decoration.Styled
import prime.decoration.Underline
import prime.decoration.decorations
import prime.syntax.Highlighted
import prime.syntax.Kind
import prime.syntax.Kotlin
import prime.syntax.SyntaxTheme
import prime.text.Rope
import prime.text.Selection
import prime.ui.LocalMotion
import prime.ui.LocalPalette
import prime.ui.Palette
import prime.ui.renderedPng

/**
 * The editor as it is drawn, in both palettes: headless, and what was drawn looked at pixel by pixel where what should
 * be there is known. With `-Peditor.screenshots=DIR` the pictures are kept there to look at.
 */
class DrawnTest {
	/** The pixels of a picture, each as its colour. */
	private class Pixels(
		png: ByteArray,
	) {
		private val bitmap = Bitmap.makeFromImage(requireNotNull(Image.makeFromEncoded(png)))
		val width = bitmap.width
		val height = bitmap.height

		operator fun get(x: Int, y: Int): Int = bitmap.getColor(x, y)

		fun count(
			color: Color,
			rows: IntRange = 0 until height,
			columns: IntRange = 0 until width,
		): Int {
			var found = 0

			for (y in rows)
				for (x in columns)
					if (this[x, y] == color.toArgb())
						found++

			return found
		}

		/** How many pixels in [rows] are nearly [color]: within a tenth of it in each of red, green and blue. */
		fun nearly(color: Color, rows: IntRange): Int {
			var found = 0

			for (y in rows)
				for (x in 0 until width) {
					val pixel = Color(this[x, y])

					if (abs(pixel.red - color.red) < 0.1f && abs(pixel.green - color.green) < 0.1f &&
						abs(pixel.blue - color.blue) < 0.1f
					)
						found++
				}

			return found
		}
	}

	private fun kept(name: String, png: ByteArray): Pixels {
		System.getProperty("editor.screenshots")?.takeIf { it.isNotBlank() }?.let { dir ->
			Path
				.of(dir)
				.createDirectories()
				.resolve("$name.png")
				.writeBytes(png)
		}

		return Pixels(png)
	}

	/** Lines of 22 at a density of 2: 44 pixels each, under 16 of room, the text 24 in from the edge. */
	private val mono =
		TextStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 22.sp)
	private val prosaic =
		TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 24.sp)

	/** Where line [line]'s box begins down the picture, when nothing is scrolled. */
	private fun top(line: Int) = 16 + 44 * line

	private val tones = listOf("light" to Palette.Light, "dark" to Palette.Dark)

	/** An editor on [text], filling a picture of [width] by [height], with [select] selected where one is given. */
	private fun drawn(
		name: String,
		palette: Palette,
		text: String,
		onto: Decorations = Decorations.None,
		options: EditorOptions = EditorOptions(wrap = false),
		select: Selection? = null,
		focus: Boolean = false,
		style: TextStyle = mono,
		width: Int = 520,
		height: Int = 300,
	): Pixels =
		kept(
			name,
			renderedPng(width, height, palette, scale = 2f) {
				CompositionLocalProvider(LocalMotion provides false) {
					Shown(Rope.of(text), onto, options, select, focus, style)
				}
			},
		)

	@Composable
	private fun Shown(
		text: Rope,
		onto: Decorations,
		options: EditorOptions,
		select: Selection?,
		focus: Boolean,
		style: TextStyle,
	) {
		val controller = rememberEditorController()
		val window = LocalWindowInfo.current

		remember {
			select?.let(controller::select)
			if (focus)
				controller.focus()
		}
		// A picture is drawn in no window: the one it is drawn as if in has the keyboard, so that a caret shows.
		CompositionLocalProvider(
			LocalWindowInfo provides
				remember(window) {
					object : WindowInfo by window {
						override val isWindowFocused: Boolean get() = true
					}
				},
		) {
			Box(Modifier.fillMaxSize().background(LocalPalette.current.canvas)) {
				Editor(
					text,
					{},
					Modifier.fillMaxSize(),
					controller,
					decorations = onto,
					options = options,
					style = style,
				)
			}
		}
	}

	private fun behind(from: Int, until: Int, color: Color) =
		Styled(from.toLong(), until.toLong(), Look(background = color))

	/** The colours runs of text from different sources are painted in, in a light palette and in a dark one. */
	private fun tints(palette: Palette): List<Color> =
		if (palette.isDark)
			listOf(Color(0xFF1F3A5F), Color(0xFF4A3A1A), Color(0xFF244A2E), Color(0xFF4A2440))
		else
			listOf(Color(0xFFD6E6FF), Color(0xFFFFE8B8), Color(0xFFD4F2DA), Color(0xFFF6D6EE))

	private val prose =
		listOf(
			"The quick brown fox jumps over the lazy dog,",
			"and every character says where it came from:",
			"typed by hand, written by a model, or pasted.",
			"",
			"Wide ones too: 你好，世界 and 😀 and a\ttab.",
			"The last line has no end.",
		).joinToString("\n")

	@Test
	fun whatIsBehindTheTextIsPaintedAcrossLines_AndNoFurtherThanTheText() {
		for ((tone, palette) in tones) {
			val (blue, amber, green, pink) = tints(palette)
			val second = prose.indexOf("and every")
			val third = prose.indexOf("typed by")
			val last = prose.indexOf("The last")

			val onto =
				decorations(
					styled =
						listOf(
							// Within a line; from the middle of one line, over the whole of the next, into the one
							// after (and over an empty line); to past the text's end; and wholly past it.
							behind(4, 9, blue),
							behind(second + 10, third + 5, amber),
							behind(third + 20, prose.indexOf("Wide") + 4, green),
							behind(last + 4, prose.length + 500, pink),
							behind(prose.length + 10, prose.length + 20, blue),
						),
				)

			val pixels = drawn("behind-$tone", palette, prose, onto)
			val surface = palette.surface.toArgb()

			// The first line: the surface before the stretch, and its colour in it, the whole height of the line.
			assertEquals(surface, pixels[26, top(0) + 1])
			assertTrue(pixels.count(blue) > 5 * 10 * 30, "blue: ${pixels.count(blue)}")
			// Where the second line's stretch began there is surface before it; the third line is painted from its
			// start, and the second to its end and a little past it, for the line's end.
			assertEquals(surface, pixels[26, top(1) + 1])
			assertEquals(amber.toArgb(), pixels[25, top(2) + 1])
			assertEquals(amber.toArgb(), pixels[25, top(2) + 42])
			// The empty line within a stretch shows it, a little wide.
			assertEquals(green.toArgb(), pixels[26, top(3) + 20])
			assertEquals(surface, pixels[60, top(3) + 20])
			assertEquals(green.toArgb(), pixels[26, top(4) + 1])
			// The last line is painted to its end and no further, whatever the stretch says.
			assertTrue(pixels.count(pink) in 1_000..44 * 22 * 20, "pink: ${pixels.count(pink)}")
			assertEquals(surface, pixels[26, top(6) + 20])
		}
	}

	@Test
	fun whatIsSelectedAndTheCaretAreDrawnOverWhatIsBehindTheText() {
		for ((tone, palette) in tones) {
			val (blue, amber) = tints(palette)
			val onto = decorations(styled = listOf(behind(0, 44, blue), behind(45, 120, amber)))

			val pixels =
				drawn(
					"selected-$tone",
					palette,
					prose,
					onto,
					select = Selection(20, 70),
					focus = true,
				)

			// What is selected is washed over, and what is not is as it was.
			assertEquals(blue.toArgb(), pixels[26, top(0) + 1])
			assertTrue(pixels[26, top(1) + 1] != amber.toArgb())
			assertTrue(pixels.count(amber) > 1_000)
			// The caret, at the selection's head, in the accent.
			assertTrue(pixels.count(palette.accent) >= 4 * 20, "${pixels.count(palette.accent)}")
		}
	}

	@Test
	fun theCaretIsDrawnBetweenTheCharactersBesideIt_AndNotOverThem() {
		val palette = Palette.Light

		fun shown(text: String, at: Int?) =
			drawn(
				"caret-$text-${at ?: "none"}",
				palette,
				text,
				select = at?.let(::Selection),
				focus = at != null,
				style = prosaic,
				width = 120,
				height = 60,
			)

		/** The pixels across that are drawn on at all: a character's, or the caret's where they are in [color]. */
		fun Pixels.columns(color: Int? = null): List<Int> =
			(0 until width).filter { x ->
				(0 until height).any {
					if (color != null)
						this[x, it] == color
					else
						abs((this[x, it] and 0xFF) - (this[0, 0] and 0xFF)) > 64
				}
			}

		// An r is drawn on to its very end, and an o not: a caret set about where the one ends and the next begins
		// would be over the r's arm. Where there is room between two characters, it is in it.
		for (text in listOf("her", "ohm")) {
			val letters = shown(text, null).columns()

			for (at in 1..3) {
				val caret = shown(text, at).columns(palette.accent.toArgb())

				assertEquals(4, caret.size, "$text at $at")
				assertTrue(caret.none(letters::contains), "$text at $at: $caret")
			}
		}

		// A full stop after an r is set under its arm, so it begins inside the r, and there is no room between them:
		// the caret is then over the edge of each, and not all of it over the r.
		val arm = shown("her", null).columns().last()
		val caret = shown("her.", 3).columns(palette.accent.toArgb())

		assertTrue(caret.first() >= arm - 1 && caret.first() <= arm + 1, "$caret, $arm")
	}

	@Test
	fun whatIsBehindTheTextScrollsWithIt() {
		val lines = (1..300).map { "line $it of a long text, with something to say" }
		val text = lines.joinToString("\n")

		for ((tone, palette) in tones) {
			val (blue, amber, green) = tints(palette)
			var from = 0

			// Every line its own stretch, of three colours in turn: thousands of them.
			val onto =
				decorations(
					styled =
						lines.mapIndexed { index, line ->
							behind(from + 5, from + line.length, listOf(blue, amber, green)[index % 3])
								.also { from += line.length + 1 }
						},
				)

			val at = text.indexOf("line 150 ")
			val pixels = drawn("scrolled-$tone", palette, text, onto, select = Selection(at))

			// Line 150 was scrolled to, and the lines in sight are painted in their own colours, a third each.
			val counts = listOf(blue, amber, green).map { pixels.count(it) }

			assertTrue(counts.all { it > 20_000 }, "$counts")
			assertTrue(counts.max() < counts.min() * 2, "$counts")
		}
	}

	@Test
	fun proseIsWrappedAtTheEditorsWidth_WithWhatIsBehindItFollowingTheRows() {
		val text =
			listOf(
				"The editor shows a text and says what was done to it. Each stretch of the text " +
					"remembers where it came from: typed by hand, written by a model, or pasted " +
					"in from somewhere else, and is painted so.",
				"",
				"A paragraph is one line, however long, and is wrapped at the width of the window: " +
					"resize it and the rows are broken again. Nothing of the text is cut off, and " +
					"nothing scrolls sideways.",
				"",
				"Short lines stay as they are.",
			).joinToString("\n")

		for ((tone, palette) in tones) {
			val (blue, amber, green, pink) = tints(palette)
			val model = text.indexOf("Each stretch")
			val pasted = text.indexOf("A paragraph")
			val hand = text.indexOf("resize it")

			val pixels =
				drawn(
					"prose-$tone",
					palette,
					text,
					decorations(
						styled =
							listOf(
								behind(0, model, blue),
								behind(model, pasted - 2, amber),
								behind(pasted, hand, green),
								behind(hand, text.length, pink),
							),
					),
					EditorOptions(wrap = true),
					style = prosaic,
					width = 560,
					height = 360,
				)

			// Wrapped: every colour is there, and nothing is drawn past the room kept for the bar.
			for (tint in listOf(blue, amber, green, pink))
				assertTrue(pixels.count(tint) > 10_000, "$tone: ${pixels.count(tint)}")
			assertEquals(0, pixels.count(amber, columns = pixels.width - 20 until pixels.width))
		}
	}

	private val code =
		listOf(
			"package prime.example",
			"",
			"/** Counts the words of a text. */",
			"fun words(text: String): Int {",
			"\tval found = text.split(' ', '\\n')",
			"\tvar count = 0",
			"",
			"\tfor (word in found)",
			"\t\tif (word.isNotBlank())",
			"\t\t\tcount += 1",
			"",
			"\treturn cuont",
			"}",
			"",
			"val greeting = \"héllo, wörld 👋\"",
			"val total = words(greeting) + 0x2A",
		).joinToString("\n")

	/** [text] coloured as a program is: its words that say what it is, its strings, its numbers and its comments. */
	private fun coloured(text: String, palette: Palette): List<Styled> {
		val keyword =
			if (palette.isDark)
				Color(0xFFCF8E6D)
			else
				Color(0xFF0033B3)

		val string =
			if (palette.isDark)
				Color(0xFF6AAB73)
			else
				Color(0xFF067D17)

		val number =
			if (palette.isDark)
				Color(0xFF2AACB8)
			else
				Color(0xFF1750EB)

		val comment =
			if (palette.isDark)
				Color(0xFF7A7E85)
			else
				Color(0xFF8C8C8C)

		val name =
			if (palette.isDark)
				Color(0xFF56A8F5)
			else
				Color(0xFF00627A)

		fun all(pattern: String, look: Look) =
			Regex(pattern)
				.findAll(text)
				.map {
					Styled(it.range.first.toLong(), (it.range.last + 1).toLong(), look)
				}.toList()

		return all(
			"""\b(package|fun|val|var|for|in|if|return)\b""",
			Look(keyword, weight = FontWeight.Medium),
		) +
			all("""\b(0x[0-9A-F]+|\d+)\b""", Look(number)) +
			all("""\b(words)\b""", Look(name)) +
			all(""""[^"\n]*"|'[^'\n]*'""", Look(string)) +
			all("""/\*\*.*?\*/""", Look(comment, italic = true))
	}

	@Test
	fun aProgramIsDrawnWithItsNumbersItsMarksItsColoursItsNotesAndItsHints() {
		for ((tone, palette) in tones) {
			val wrong = code.indexOf("cuont")
			val found = code.indexOf("found =") + 5
			val greeting = code.indexOf("greeting =") + 8
			val call = code.indexOf("(greeting)") + 1
			val count = code.indexOf("var count")

			val pixels =
				drawn(
					"program-$tone",
					palette,
					code,
					decorations(
						styled =
							coloured(code, palette) +
								Styled(
									(count + 4).toLong(),
									(count + 9).toLong(),
									Look(underline = Underline(Underline.Shape.Dotted)),
								) +
								Styled(
									code.indexOf("isNotBlank").toLong(),
									(code.indexOf("isNotBlank") + 10).toLong(),
									Look(underline = Underline(Underline.Shape.Dashed, palette.textFaint)),
								) +
								Styled(
									code.indexOf("text.split").toLong(),
									(code.indexOf("text.split") + 4).toLong(),
									Look(struck = true),
								),
						notes =
							listOf(
								Note(
									wrong.toLong(),
									(wrong + 5).toLong(),
									"Unresolved reference: cuont",
									Look(underline = Underline(Underline.Shape.Wavy, palette.danger)),
								),
							),
						inlays =
							listOf(
								Inlay(found.toLong(), ": List<String>"),
								Inlay(greeting.toLong(), ": String", tip = "The type the compiler works out."),
								Inlay(call.toLong(), "text:"),
							),
						marks =
							listOf(
								LineMark(2, 3, Edit.Added),
								LineMark(4, 6, Edit.Modified),
								LineMark(10, 10, Edit.Removed),
								LineMark(14, 16, Edit.Added),
							),
					),
					EditorOptions(wrap = false, lineNumbers = true, currentLine = true),
					select = Selection(code.indexOf("count += 1") + 5),
					focus = true,
					width = 600,
					height = 400,
				)

			// The marks are in the gutter, one above another, and nowhere in the text.
			val tones = Tones(palette)

			for (mark in listOf(tones.added, tones.modified, tones.removed))
				assertTrue(pixels.count(mark, columns = 0 until 90) > 20, "$tone: $mark")
			assertTrue(pixels.count(palette.danger) > 20, "the wave under what is wrong")
			assertEquals(0, pixels.count(tones.added, columns = 100 until pixels.width))
		}
	}

	@Test
	fun aProgramIsDrawnInTheColoursThePrimesOwnHighlighterGivesIt() {
		val program =
			listOf(
				"package prime.example",
				"",
				"import kotlin.math.max",
				"",
				"/**",
				" * A text's longest line: how many characters it has, and which line it is.",
				" */",
				"@Immutable",
				"data class Longest(val line: Int, val length: Int) {",
				"\tcompanion object {",
				"\t\tfun of(text: String): Longest? =",
				"\t\t\ttext",
				"\t\t\t\t.lineSequence() // one at a time",
				"\t\t\t\t.withIndex()",
				"\t\t\t\t.maxByOrNull { it.value.length }",
				"\t\t\t\t?.let { Longest(it.index, max(it.value.length, 0x10)) }",
				"\t}",
				"",
				"\toverride fun toString() = \"line ${'$'}line: ${'$'}{length}\\tcharacters\"",
				"}",
				"",
				"val wrong = 'ab' + \"not ended",
				"val after = 12_000L",
			).joinToString("\n")

		for ((tone, palette) in tones) {
			val text = Rope.of(program)
			val onto = Highlighted(text, Kotlin, SyntaxTheme.of(palette.isDark)).further()

			assertTrue(onto.done)

			val pixels =
				kept(
					"highlighted-$tone",
					renderedPng(640, 540, palette, scale = 2f) {
						CompositionLocalProvider(LocalMotion provides false) {
							Shown(
								text,
								onto,
								EditorOptions(wrap = false, lineNumbers = true, currentLine = true),
								Selection(program.indexOf("max(it")),
								focus = true,
								mono,
							)
						}
					},
				)

			// What is wrong has its wave under it, in the theme's colour for what is wrong, and only there.
			val wrong =
				requireNotNull(
					SyntaxTheme.of(palette.isDark)[Kind.Invalid].underline,
				).color

			assertTrue(wrong.isSpecified)
			assertEquals(0, pixels.nearly(wrong, 0 until top(21) + 30))
			assertTrue(pixels.nearly(wrong, top(21) + 30 until top(22)) > 40)
		}
	}

	@Test
	fun tabsReachTheirStops_InAnyFont() {
		val text =
			listOf(
				"name\tkind\tsize",
				"a\tfile\t12",
				"longer name\tfolder\t3",
				"\tindented\tonce",
				"\t\tindented\ttwice",
				"你好\twide\t😀\tones",
			).joinToString("\n")

		for ((tone, palette) in tones)
			for ((face, style) in listOf("mono" to mono, "sans" to prosaic)) {
				val pixels =
					drawn(
						"tabs-$face-$tone",
						palette,
						text,
						options = EditorOptions(wrap = false, tabWidth = 8),
						style = style,
						width = 520,
						height = 200,
					)

				assertEquals(1040, pixels.width)
			}
	}

	private val scripts =
		listOf(
			"English, Ελληνικά, Русский, and 日本語の文章。",
			"Emoji: 😀 👨‍👩‍👧‍👦 🇫🇷 👍🏽 and é (an e and its accent).",
			"עברית: שלום עולם, and back to Latin.",
			"العربية: مرحبا بالعالم 123 والسلام.",
			"한국어 텍스트와 中文文本，全角标点。",
			"Thai: สวัสดีชาวโลก; Hindi: नमस्ते दुनिया.",
		).joinToString("\n")

	@Test
	fun everyScriptIsDrawn_AndSelectedWhereItIsWritten() {
		for ((tone, palette) in tones) {
			val pixels =
				drawn(
					"scripts-$tone",
					palette,
					scripts,
					options = EditorOptions(wrap = true, lineNumbers = true),
					select = Selection(scripts.indexOf("שלום") + 2, scripts.indexOf("مرحبا") + 3),
					focus = true,
					style = prosaic,
					width = 520,
					height = 240,
				)

			assertEquals(1040, pixels.width)
		}
	}

	@Test
	fun whatIsSelectedFillsItsRows_AcrossRowsBrokenAndLinesEnded() {
		val text =
			"A selection that begins in the middle of a row and goes on over rows the line was " +
				"broken into fills each of them to where its text ends.\n\nAn empty line within it " +
				"shows as a little of a row, and so does each line's end.\nThe last line."

		for ((tone, palette) in tones) {
			val pixels =
				drawn(
					"selection-$tone",
					palette,
					text,
					options = EditorOptions(wrap = true),
					select = Selection(text.indexOf("begins"), text.indexOf("last")),
					focus = true,
					width = 420,
					height = 260,
				)

			assertEquals(840, pixels.width)
		}
	}

	@Test
	fun aLineWiderThanItsRoomAndATextTallerHaveTheirBars() {
		val text =
			(1..40).joinToString("\n") { line ->
				"$line: " +
					"a long line that goes on and on past the edge of what it is seen in, "
						.repeat(if (line == 3) 4 else 1)
			}

		for ((tone, palette) in tones) {
			val pixels =
				drawn(
					"bars-$tone",
					palette,
					text,
					options = EditorOptions(wrap = false, lineNumbers = true),
					select = Selection(0),
				)

			assertEquals(1040, pixels.width)
			assertEquals(600, pixels.height)
		}
	}
}
