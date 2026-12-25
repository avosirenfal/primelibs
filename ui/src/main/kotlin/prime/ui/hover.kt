package prime.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.window.PopupPositionProvider

/*
 * What opens over something when the pointer rests on it: a tip of a few words on a control, or a card about a thing
 * on a page. Every one opens the same way, here: after a moment's rest, beside the pointer and never under it, and
 * within the window. Compose's own placement flips a card that has no room under the pointer up by its own height,
 * which leaves it over the pointer (where it shuts and opens again as the pointer moves), and one that has no room on
 * the right a whole card to the left, which can leave it across the window; zoomed in, where cards are large, both
 * happen everywhere.
 */

/** How long the pointer rests on a control before its tip opens, in milliseconds. */
const val TIP_DELAY = 800

/**
 * How long the pointer rests on a thing of a page before its card opens, in milliseconds: long enough that what the
 * pointer lights (the signs of a word, its English) is seen before the card covers any of it.
 */
const val CARD_DELAY = 550

/** How far under the pointer a card opens: clear of the pointer's arrow. */
private val BELOW = 18.dp

/** How far over the pointer a card opens, where it has no room under it. */
private val ABOVE = 6.dp

/** How far a card is kept from the window's edges. */
private val EDGE = 4.dp

/**
 * Where a card [card] large opens for the pointer at [pointer] in a window [window] large, all in pixels: [below] under
 * the pointer, its left edge at the pointer's; [above] over it where there is no room under it; and beside it, as near
 * its height as the window allows, where there is room neither under nor over it. A card that would run off the
 * window's side is moved back along it, not flipped across the pointer, so that it stays by the pointer. [edge] is
 * kept from every edge of the window.
 */
fun cardPosition(
	pointer: IntOffset,
	card: IntSize,
	window: IntSize,
	below: Int,
	above: Int,
	edge: Int,
): IntOffset {
	// From [start], as far back as [size] must be to end within [room]; never before the edge.
	fun within(start: Int, size: Int, room: Int): Int =
		start.coerceAtMost(room - edge - size).coerceAtLeast(edge)

	val under = pointer.y + below
	val over = pointer.y - above - card.height

	return when {
		under + card.height <= window.height - edge ->
			IntOffset(
				within(pointer.x, card.width, window.width),
				under,
			)
		over >= edge -> IntOffset(within(pointer.x, card.width, window.width), over)
		else -> {
			val right = pointer.x + below

			IntOffset(
				if (right + card.width <= window.width - edge)
					right
				else
					(pointer.x - above - card.width).coerceAtLeast(edge),
				within(pointer.y - card.height / 2, card.height, window.height),
			)
		}
	}
}

/** A card placed by [cardPosition] for a pointer at [pointer] of the thing it opens over. */
private class BesidePointer(
	private val pointer: IntOffset,
	private val below: Int,
	private val above: Int,
	private val edge: Int,
) : PopupPositionProvider {
	override fun calculatePosition(
		anchorBounds: IntRect,
		windowSize: IntSize,
		layoutDirection: LayoutDirection,
		popupContentSize: IntSize,
	): IntOffset =
		cardPosition(
			anchorBounds.topLeft + pointer,
			popupContentSize,
			windowSize,
			below,
			above,
			edge,
		)
}

@OptIn(ExperimentalFoundationApi::class)
private object NearPointer : TooltipPlacement {
	@Composable
	override fun positionProvider(cursorPosition: Offset): PopupPositionProvider {
		val density = LocalDensity.current
		val pointer = cursorPosition.round()

		return remember(pointer, density) {
			with(density) {
				BesidePointer(pointer, BELOW.roundToPx(), ABOVE.roundToPx(), EDGE.roundToPx())
			}
		}
	}
}

/**
 * [content] that opens [card] beside the pointer once the pointer has rested on it for [delayMillis]: how every tip
 * and every card of a window opens.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Hovering(
	card: @Composable () -> Unit,
	modifier: Modifier = Modifier,
	delayMillis: Int = CARD_DELAY,
	content: @Composable () -> Unit,
) = TooltipArea(
	tooltip = card,
	modifier = modifier,
	delayMillis = delayMillis,
	tooltipPlacement = NearPointer,
	content = content,
)

/** What a card that opens on hover is drawn on: raised over the page by [lift], on the overlay's colour, bordered. */
@Composable
fun Modifier.raised(lift: Dp = 8.dp): Modifier {
	val palette = LocalPalette.current
	val shape = RoundedCornerShape(Radius.medium)

	return shadow(lift, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
		.background(palette.overlay, shape)
		.border(1.dp, palette.border, shape)
}
