package prime.ui

import kotlinx.serialization.Serializable

/**
 * A part of a window whose text has its own font and size: the context menus and the window's menu; the window's main
 * content (what is written in it, what is read: an editor's text, a tree's rows); and everything else. Each part's
 * text is [points] large unless the user says otherwise. The default is a desktop's usual body text (GNOME's and KDE's
 * are 10 to 11 points), with menus a little larger, for being easier to read and to hit.
 */
@Serializable
enum class TextPart(
	val label: String,
	val points: Float,
) {
	General("Interface", 11f),
	Content("Content", 11f),
	Menus("Menus", 12f),
}

/**
 * The font chosen for a part of a window: a [family] by its name as the system knows it (`Inter`, `Noto Sans`), and a
 * size in [points]. Either left null is the default's, so that a later default reaches whoever never chose one.
 * Its [features] are what the font is asked for beyond what it does of itself: ligatures, a slashed zero.
 */
@Serializable
data class FontChoice(
	val family: String? = null,
	val points: Float? = null,
	val features: FontFeatures = FontFeatures(),
)

/**
 * The font of each part of a window ([TextPart]): what the user chose for it, and its default where they chose
 * nothing. A family the system does not have is drawn in the default font. How the letters of all of them are put
 * onto the screen's pixels is their [rendering].
 */
@Serializable
data class Typography(
	val general: FontChoice = FontChoice(),
	val content: FontChoice = FontChoice(),
	val menus: FontChoice = FontChoice(),
	val rendering: Rendering = Rendering(),
) {
	operator fun get(part: TextPart): FontChoice =
		when (part) {
			TextPart.General -> general
			TextPart.Content -> content
			TextPart.Menus -> menus
		}

	/** These, with [part]'s font chosen as [choice]. */
	fun with(part: TextPart, choice: FontChoice): Typography =
		when (part) {
			TextPart.General -> copy(general = choice)
			TextPart.Content -> copy(content = choice)
			TextPart.Menus -> copy(menus = choice)
		}

	/** How large [part]'s text is, in points: as chosen, within [SMALLEST] to [LARGEST], or its default. */
	fun pointsOf(part: TextPart): Float =
		this[part].points?.takeUnless { it.isNaN() }?.coerceIn(SMALLEST, LARGEST) ?: part.points

	/** These, [part]'s text [points] large, within what can be read. */
	fun sized(part: TextPart, points: Float): Typography =
		with(part, this[part].copy(points = points.coerceIn(SMALLEST, LARGEST)))

	/** The family [part]'s text is drawn in: as chosen, or the default's, where null. */
	fun familyOf(part: TextPart): String? = this[part].family?.takeIf { it.isNotBlank() }

	/** These, [part]'s text [by] steps larger (or smaller, for a negative [by]), within what can be read. */
	fun stepped(part: TextPart, by: Int): Typography =
		sized(part, pointsOf(part) + by * STEP)

	companion object {
		const val SMALLEST = 6f

		/** Larger than anyone reads at, on any screen: a bound on what is typed, not on what is wanted. */
		const val LARGEST = 144f

		/** How much a size changes by, a step at a time. */
		const val STEP = 0.5f
	}
}

/** How the edges of letters are drawn onto pixels. */
@Serializable
enum class Smoothing(
	val label: String,
) {
	Default("Default"),
	None("None"),
	Greyscale("Greyscale"),
	Subpixel("Subpixel"),
}

/** How far the outlines of letters are moved onto the pixel grid, to be sharper at small sizes. */
@Serializable
enum class Hinting(
	val label: String,
) {
	Default("Default"),
	None("None"),
	Slight("Slight"),
	Normal("Normal"),
	Full("Full"),
}

/** Whether a letter is put where its line says, between pixels, or on the nearest whole one. */
@Serializable
enum class Positioning(
	val label: String,
) {
	Default("Default"),
	Fractional("Fractional"),
	Whole("Whole pixels"),
}

/**
 * How letters are put onto the screen's pixels, in every part of a window: each as the platform does it, where
 * nothing else is chosen. [autoHinting] has the outlines hinted by FreeType's own rules, not the font's.
 */
@Serializable
data class Rendering(
	val smoothing: Smoothing = Smoothing.Default,
	val hinting: Hinting = Hinting.Default,
	val positioning: Positioning = Positioning.Default,
	val autoHinting: Boolean = false,
)
