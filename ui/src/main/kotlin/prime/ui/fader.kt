package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/*
 * A slider over a range of numbers, where [Slider] is over a few named options: the same track and knob, as wide as
 * it is given room. A slide is many values and one change, so it says both: each value as the knob passes it, and
 * that the slide is over, for whoever keeps a history to make one step of it.
 */

/**
 * [value] in [range], along a track: set by the pointer, pressed anywhere on the track or sliding the knob along it,
 * or by Left and Right (Home and End for the ends) when the keyboard is on it. Whole numbers only where [whole].
 * [onValue] is told each value as it is passed, and [onSettle] once the pointer lets go or a key has moved it.
 */
@Composable
fun Fader(
	value: Float,
	range: ClosedFloatingPointRange<Float>,
	modifier: Modifier = Modifier,
	whole: Boolean = false,
	tag: String = "",
	enabled: Boolean = true,
	onSettle: () -> Unit = {},
	onValue: (Float) -> Unit,
) {
	val palette = LocalPalette.current
	val source = remember { MutableInteractionSource() }
	val felt = source.felt()
	val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
	val fraction = ((value - range.start) / span).coerceIn(0f, 1f)

	// Read as the pointer moves, so that a slide goes on from what is shown now, not from where it started.
	val toward by rememberUpdatedState { to: Float ->
		val fitted =
			(
				if (whole)
					to.roundToInt().toFloat()
				else
					to
			).coerceIn(range)

		if (fitted != value)
			onValue(fitted)
	}

	val settled by rememberUpdatedState(onSettle)
	val now by rememberUpdatedState(value)

	// A key moves it a hundredth of the way, or one where the numbers are whole.
	fun nudged(by: Int): Boolean {
		toward(
			now + by * (
				if (whole)
					1f
				else
					span / 100f
			),
		)
		settled()

		return true
	}

	BoxWithConstraints(
		modifier
			.fillMaxWidth()
			.height(LocalType.current.control - 8.dp)
			.alpha(if (enabled) 1f else 0.45f)
			.testTag(tag)
			.semantics {
				progressBarRangeInfo = ProgressBarRangeInfo(value, range)
				if (enabled)
					setProgress { to ->
						toward(to)
						settled()
						true
					}
				else
					disabled()
			}.pointerInput(enabled, range, whole) {
				if (enabled)
					awaitEachGesture {
						val knob = Dims.knob.toPx()
						val travel = (size.width - knob).coerceAtLeast(1f)

						fun slid(x: Float) =
							toward(range.start + ((x - knob / 2) / travel).coerceIn(0f, 1f) * span)

						val down = awaitFirstDown()

						slid(down.position.x)
						down.consume()
						horizontalDrag(down.id) {
							slid(it.position.x)
							it.consume()
						}
						settled()
					}
			}.onKeyEvent {
				when {
					!enabled || it.type != KeyEventType.KeyDown -> false
					it.key == Key.DirectionLeft -> nudged(-1)
					it.key == Key.DirectionRight -> nudged(1)
					it.key == Key.MoveHome -> nudged(-100_000)
					it.key == Key.MoveEnd -> nudged(100_000)
					else -> false
				}
			}.hoverable(source, enabled)
			.focusable(enabled, source),
		contentAlignment = Alignment.CenterStart,
	) {
		val travel = maxWidth - Dims.knob

		Box(
			Modifier
				.padding(horizontal = Dims.knob / 2)
				.fillMaxWidth()
				.height(Dims.sliderTrack)
				.background(palette.borderStrong, CircleShape),
		)
		Box(
			Modifier
				.padding(start = Dims.knob / 2)
				.width(travel * fraction)
				.height(Dims.sliderTrack)
				.background(
					if (felt.hovered &&
						enabled
					)
						palette.accentHover
					else
						palette.accent,
					CircleShape,
				),
		)
		Box(
			Modifier
				.offset(x = travel * fraction)
				.ring(felt.ringed, palette.focus, corner = Dims.knob / 2)
				.size(Dims.knob)
				.shadow(1.dp, CircleShape)
				.background(if (palette.isDark) palette.text else Color.White, CircleShape),
		)
	}
}
