package prime.syntax

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import prime.decoration.Look
import prime.decoration.Underline

/*
 * The colours of a language: how each kind of token looks. A theme says so of every kind (it is made from a function
 * of them all), and the two here are made to be read on the program's own light and dark surfaces: each hue far
 * enough from the text's colour to be told from it, and none bright enough to be louder than what it colours.
 */

/** How each [Kind] looks. */
@Immutable
class SyntaxTheme(
	look: (Kind) -> Look,
) {
	private val looks = Kind.entries.map(look)

	/**
	 * How a [kind] looks: nothing said ([Look.None]) of one that looks as any text does. That of [Kind.Invalid] is
	 * also how whatever is wrong is marked, of whichever kind it is.
	 */
	operator fun get(kind: Kind): Look = looks[kind.ordinal]

	override fun equals(other: Any?): Boolean = other is SyntaxTheme && looks == other.looks

	override fun hashCode(): Int = looks.hashCode()

	companion object {
		/** On white: a blue for the language's own words, and a hue each for what is told apart. */
		val Light =
			SyntaxTheme {
				when (it) {
					Kind.Keyword -> Look(Color(0xFF0033B3))
					Kind.Name, Kind.Operator -> Look.None
					Kind.Type -> Look(Color(0xFF7A3E9D))
					Kind.Function -> Look(Color(0xFF00627A))
					Kind.Number -> Look(Color(0xFFB5540D))
					Kind.String -> Look(Color(0xFF067D17))
					Kind.Escape -> Look(Color(0xFF0037A6))
					Kind.Comment -> Look(Color(0xFF8C8C8C), italic = true)
					Kind.Punctuation -> Look(Color(0xFF5A5D6B))
					Kind.Annotation -> Look(Color(0xFF9E880D))
					Kind.Label -> Look(Color(0xFFB02A78))
					Kind.Invalid -> wrong(Color(0xFFC42B2B))
				}
			}

		/** On charcoal: the same kinds, each in a hue soft enough for a dark surface. */
		val Dark =
			SyntaxTheme {
				when (it) {
					Kind.Keyword -> Look(Color(0xFFCF8E6D))
					Kind.Name, Kind.Operator -> Look.None
					Kind.Type -> Look(Color(0xFFC77DBB))
					Kind.Function -> Look(Color(0xFF56A8F5))
					Kind.Number -> Look(Color(0xFF2AACB8))
					Kind.String -> Look(Color(0xFF6AAB73))
					Kind.Escape -> Look(Color(0xFFCF8E6D))
					Kind.Comment -> Look(Color(0xFF7A7E85), italic = true)
					Kind.Punctuation -> Look(Color(0xFFA2A5AD))
					Kind.Annotation -> Look(Color(0xFFB3AE60))
					Kind.Label -> Look(Color(0xFFE0B050))
					Kind.Invalid -> wrong(Color(0xFFF07A7A))
				}
			}

		/** The theme for a dark surface, or for a light one. */
		fun of(isDark: Boolean): SyntaxTheme =
			if (isDark)
				Dark
			else
				Light

		/** A wavy line under what is wrong, which is otherwise left the colour it is. */
		private fun wrong(color: Color) =
			Look(underline = Underline(Underline.Shape.Wavy, color))
	}
}
