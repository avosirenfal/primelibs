package prime.settings

import prime.appearance.Theme
import prime.window.ScrollDirection
import prime.ui.ScrollSpeed
import prime.ui.Typography
import kotlin.math.abs
import kotlinx.serialization.Serializable

/*
 * What every application sets of how its windows look and are scrolled, as one value its preferences hold: the Display
 * and Input pages set it (lookpages.kt), and whoever opens the windows draws them by it.
 */

/**
 * How every window looks, and how it is scrolled: the [theme] it is drawn in; the font and size of each part of its
 * text ([typography]); how large it is drawn, as many times its usual size ([scale]); whether it has a title bar, to
 * move it by and close it from, read as each window opens ([titlebar]); and which way the wheel and a touchpad
 * scroll it ([scrolling]), and how far ([scrollSpeed]).
 */
@Serializable
data class Look(
	val theme: Theme = Theme.Auto,
	val typography: Typography = Typography(),
	val scale: Float = 1f,
	val titlebar: Boolean = true,
	val scrolling: ScrollDirection = ScrollDirection.AsTheSystem,
	val scrollSpeed: ScrollSpeed = ScrollSpeed.USUAL,
) : Editable<Look> {
	/** How large a window is drawn: [scale], within what can be read and laid out. */
	val zoom: Float
		get() = scale.takeUnless { it.isNaN() }?.coerceIn(SMALLEST, LARGEST) ?: 1f

	/**
	 * These, drawn [steps] of the zoom's steps larger (smaller, for a negative number): from the step nearest how
	 * large they are drawn, as far as there are steps.
	 */
	fun zoomed(steps: Int): Look {
		val at = SCALES.indices.minBy { abs(SCALES[it] - zoom) }

		return copy(scale = SCALES[(at + steps).coerceIn(0, SCALES.lastIndex)])
	}

	override fun over(base: Look, current: Look): Look =
		Look(
			theme = kept(base.theme, theme, current.theme),
			typography = kept(base.typography, typography, current.typography),
			scale = kept(base.scale, scale, current.scale),
			titlebar = kept(base.titlebar, titlebar, current.titlebar),
			scrolling = kept(base.scrolling, scrolling, current.scrolling),
			scrollSpeed = kept(base.scrollSpeed, scrollSpeed, current.scrollSpeed),
		)

	companion object {
		const val SMALLEST = 0.5f
		const val LARGEST = 5f

		/** The sizes a window is zoomed through, as a web browser's are: from half its usual size to five times it. */
		val SCALES: List<Float> =
			listOf(
				0.5f,
				0.67f,
				0.75f,
				0.8f,
				0.9f,
				1f,
				1.1f,
				1.25f,
				1.5f,
				1.75f,
				2f,
				2.5f,
				3f,
				4f,
				5f,
			)
	}
}
