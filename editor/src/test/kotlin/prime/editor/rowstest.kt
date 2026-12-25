package prime.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.platform.SystemFont
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.ui.systemFontFamilies

/**
 * A row is as tall as the engine makes it, in whatever font: a font that says there is room between its lines gets
 * taller rows than were asked for, and what is drawn by rows has to be where those are.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalTextApi::class)
class RowsTest {
	@Test
	fun inEveryFontTheSystemHas_ARowIsAsTallAsTheEngineLaysItOut() =
		runComposeUiTest {
			var resolver: FontFamily.Resolver? = null

			setContent { resolver = LocalFontFamilyResolver.current }
			waitForIdle()

			val families =
				listOf(FontFamily.Monospace, FontFamily.Default) +
					systemFontFamilies().map { name ->
						FontFamily(FontWeight.Normal.let { SystemFont(name, it) })
					}

			for (family in families)
				for (density in listOf(1f, 1.5f)) {
					val setting =
						Setting(
							TextStyle(fontSize = 13.6.sp, lineHeight = 19.sp, fontFamily = family),
							Color.Black,
							Color.Gray,
							Color.Gray,
							tabs = 4,
							mono = FontFamily.Monospace,
							Density(density),
							resolver!!,
							LocaleList("en"),
						)

					val wrapped =
						setting.paragraph(
							"The quick brown fox jumps over the lazy dog ".repeat(60),
							setting.style,
							300,
						)

					assertTrue(wrapped.lineCount > 3, "$family")
					// Every row begins where rows of that height put it, to the pixel the engine says it to, however
					// far down it is; and all of them are the paragraph.
					for (row in 0 until wrapped.lineCount)
						assertEquals(
							row * setting.line,
							wrapped.getLineTop(row) - wrapped.getLineTop(0),
							1.25f,
							"$family at $density, row $row",
						)
					assertEquals(
						wrapped.lineCount * setting.line,
						wrapped.height,
						1f,
						"$family at $density",
					)
				}
		}
}
