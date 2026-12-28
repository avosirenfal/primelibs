package prime.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * A number that is typed: the one way there is to type one, for a colour's numbers and for a setting's. What is
 * typed is the number as soon as it is one, so that what it sets is seen while it is typed.
 */

/** How a number is written: to [places] decimals, and none where it is whole. */
private fun written(value: Float, places: Int): String =
	if (places == 0)
		value.roundToInt().toString()
	else
		"%.${places}f".format(value)

/**
 * [value] to type over, written to [places] decimals. Each number typed is given to [onValue] once [within] has
 * made it one that is allowed; Up and Down move it by its last decimal. [onLeave] is told when the keyboard goes,
 * and [onKey] is given the keys this does not take.
 */
@Composable
fun NumberField(
	value: Float,
	places: Int,
	within: (Float) -> Float,
	modifier: Modifier = Modifier,
	focus: FocusRequester = remember { FocusRequester() },
	height: Dp = LocalType.current.control,
	style: TextStyle = LocalType.current.body.tabular(),
	onKey: (KeyEvent) -> Boolean = { false },
	onLeave: () -> Unit = {},
	onValue: (Float) -> Unit,
) {
	// What is being typed, while it is: the number as it is written is not always what was typed ("1" is "1.0").
	var typing by remember { mutableStateOf<String?>(null) }
	val step = 10f.pow(-places)

	Field(
		typing ?: written(value, places),
		{ typed ->
			typing = typed
			typed
				.trim()
				.replace(',', '.')
				.toFloatOrNull()
				?.takeIf(Float::isFinite)
				?.let { onValue(within(it)) }
		},
		modifier,
		height = height,
		focus = focus,
		onLeave = {
			typing = null
			onLeave()
		},
		onKey = { event ->
			val by =
				when (event.key.takeIf { event.type == KeyEventType.KeyDown }) {
					Key.DirectionUp -> step
					Key.DirectionDown -> -step
					else -> null
				}

			if (by == null) {
				onKey(event)
			} else {
				typing = null
				onValue(within(value + by))
				true
			}
		},
		style = style,
	)
}
