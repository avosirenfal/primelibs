package prime.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.foundation.v2.maxScrollOffset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The bar beside what scrolls, and its thumb, which is dragged.
 *
 * While the thumb is held, where it is follows from the pointer and from nothing else: the pointer stays at the place
 * on the thumb it took hold of, and what is scrolled is put where the thumb then says. Where the thumb is is never
 * read back from what it scrolled. That is often longer or shorter than it was taken for a moment ago (only what is in
 * sight of a long list or a long text has been laid out, and the rest is a guess), and a thumb moved by adding each
 * movement to what was read back would come away from the pointer by as much as each guess was out, a little more with
 * every movement. Let go, the thumb is again as far along its track as what it scrolls says that it is.
 *
 * What a press on the bar does and whether the thumb is lit under the pointer are one question ([Thumb.part]), asked of
 * the same thumb that is drawn: it is lit where a press would take hold of it, and nowhere else.
 *
 * All a bar knows of what it scrolls is its adapter, and a bar given another adapter is another bar: nothing held, lit
 * or under way for the one is there for the other.
 */

/** The bar beside what scrolls: seen whenever there is more than fits, and darker under the pointer. */
@Composable
fun scrollbarStyle(): ScrollbarStyle {
	val palette = LocalPalette.current

	return ScrollbarStyle(
		minimalHeight = 32.dp,
		thickness = Dims.scrollbar,
		shape = RoundedCornerShape(Dims.scrollbar / 2),
		hoverDurationMillis = 150,
		unhoverColor = palette.textFaint.copy(alpha = 0.45f),
		hoverColor = palette.textMuted.copy(alpha = 0.8f),
	)
}

/**
 * [adapter]'s bar, at the end of the box it is drawn in, the whole of its height. It is told of in [presses] for as long
 * as the pointer has it, wherever the pointer then goes: what it lies over may have a pointer of its own, which is not
 * to be seen while the bar is dragged.
 */
@Composable
fun ScrollbarBeside(
	adapter: ScrollbarAdapter,
	modifier: Modifier = Modifier,
	tag: String = "",
	presses: MutableInteractionSource? = null,
) {
	Box(modifier, contentAlignment = Alignment.CenterEnd) {
		Scrollbar(
			adapter,
			Orientation.Vertical,
			presses,
			Modifier
				.fillMaxHeight()
				.width(Dims.scrollbarRoom)
				.then(
					if (tag.isEmpty())
						Modifier
					else
						Modifier.testTag(tag),
				),
		)
	}
}

/**
 * [adapter]'s bar across the foot of the box it is drawn in, short of the bar beside it, and told of in [presses] as
 * that is.
 */
@Composable
fun ScrollbarBelow(
	adapter: ScrollbarAdapter,
	modifier: Modifier = Modifier,
	presses: MutableInteractionSource? = null,
) {
	Box(modifier, contentAlignment = Alignment.BottomStart) {
		Scrollbar(
			adapter,
			Orientation.Horizontal,
			presses,
			Modifier
				.fillMaxWidth()
				.padding(end = Dims.scrollbarRoom)
				.height(Dims.scrollbarRoom),
		)
	}
}

/** What of a bar is at a place along it: its thumb, or its track before the thumb or after it. */
internal enum class BarPart {
	Before,
	Thumb,
	After,
}

/**
 * A bar's thumb: [length] of a track [track] long, and [along] it from 0, at the track's start, to 1, at its end.
 * However it is made, it is somewhere on its track, and shorter than it.
 */
internal class Thumb private constructor(
	private val track: Float,
	val length: Float,
	val along: Double,
) {
	/** Where along the track it begins, and where it ends. */
	val from: Float get() = ((track - length) * along).toFloat()
	val until: Float get() = from + length

	/**
	 * What of the bar is at [place] along the track. What is past an end of the track (the room around it) is what is
	 * at that end: a thumb as far as it goes is taken hold of from the very edge.
	 */
	fun part(place: Float): BarPart =
		place.coerceIn(0f, track).let {
			when {
				it < from -> BarPart.Before
				it > until -> BarPart.After
				else -> BarPart.Thumb
			}
		}

	/** It held by the pointer at [place] along the track. */
	fun held(place: Float): Hold = Hold((place - from) / length, place)

	/** It where [hold] has it: at the pointer, by the place it is held by, or as near that as its track goes. */
	fun under(hold: Hold): Thumb =
		Thumb(
			track,
			length,
			((hold.place - hold.grip * length) / (track - length)).toDouble().coerceIn(0.0, 1.0),
		)

	companion object {
		/**
		 * The thumb of [adapter]'s bar on a track [track] long, no shorter than [least]: none, where there is
		 * nothing to scroll, or no room for a thumb to move in.
		 */
		fun of(adapter: ScrollbarAdapter, track: Float, least: Float): Thumb? {
			val most = adapter.maxScrollOffset

			if (most <= 0.0)
				return null

			val length =
				(track * adapter.viewportSize / adapter.contentSize).toFloat().coerceAtLeast(least)

			return if (length < track)
				Thumb(track, length, (adapter.scrollOffset / most).coerceIn(0.0, 1.0))
			else
				null
		}
	}
}

/**
 * A thumb held by the pointer, which is at [place] along the track: by what place on the thumb ([grip], as a share of
 * the thumb's length, so that it is the same place however long the thumb comes to be).
 */
internal data class Hold(
	val grip: Float,
	val place: Float,
)

/** What the pointer does on [adapter]'s bar, and where its thumb therefore is. */
private class Bar(
	private val adapter: ScrollbarAdapter,
	private val orientation: Orientation,
	/** What a thumb is never shorter than, and the room at either end of the track, in pixels. */
	private val least: Float,
	private val inset: Float,
	private val scope: CoroutineScope,
) {
	/** How large the bar is, track and the room around it. */
	var size by mutableStateOf(IntSize.Zero)

	/** Where along the track the pointer is, where it is on the bar; and its hold of the thumb, while it has one. */
	private var pointer: Float? by mutableStateOf(null)
	private var hold: Hold? by mutableStateOf(null)

	private val track: Float
		get() =
			when (orientation) {
				Orientation.Vertical -> size.height
				Orientation.Horizontal -> size.width
			} - 2 * inset

	/** The thumb as it is now: where the pointer has it, or else where what is scrolled says. */
	private val thumb: Thumb?
		get() =
			Thumb.of(adapter, track, least)?.let { thumb ->
				hold?.let(thumb::under) ?: thumb
			}

	/** Whether the thumb is held, or a press would take hold of it. */
	val lit: Boolean
		get() = hold != null || pointer?.let { thumb?.part(it) } == BarPart.Thumb

	/** How far along the track [position] on the bar is. */
	private fun place(position: Offset): Float =
		when (orientation) {
			Orientation.Vertical -> position.y
			Orientation.Horizontal -> position.x
		} - inset

	/** Where the pointer is kept, as it comes, moves and goes. */
	suspend fun AwaitPointerEventScope.followed() {
		while (true) {
			val event = awaitPointerEvent()
			val at = event.changes.first().position
			val on = at.x >= 0f && at.y >= 0f && at.x < size.width && at.y < size.height

			pointer = place(at).takeIf { on && event.type != PointerEventType.Exit }
		}
	}

	/** A press: of the thumb, which is then dragged; or of the track beside it, which goes a page that way. */
	suspend fun AwaitPointerEventScope.pressed(presses: MutableInteractionSource?) {
		val down = awaitFirstDown()
		val place = place(down.position)
		val thumb = thumb ?: return
		val press = PressInteraction.Press(down.position)

		down.consume()
		try {
			presses?.tryEmit(press)
			when (val part = thumb.part(place)) {
				BarPart.Thumb -> dragged(down, thumb.held(place))
				BarPart.Before, BarPart.After -> paged(down, part)
			}
		} finally {
			presses?.tryEmit(PressInteraction.Release(press))
		}
	}

	private suspend fun AwaitPointerEventScope.dragged(
		down: PointerInputChange,
		taken: Hold,
	) {
		try {
			hold = taken
			drag(down.id) {
				hold = taken.copy(place = place(it.position))
				it.consume()
				scrolled()
			}
		} finally {
			hold = null
		}
	}

	/** What is scrolled put where the thumb says. */
	private fun scrolled() {
		val along = thumb?.along ?: return

		// At once, where nothing else is scrolling it. Where the one before this has yet to be done, this is in its
		// place: each says where to go, and not how much further.
		scope.launch(start = CoroutineStart.UNDISPATCHED) {
			adapter.scrollTo(along * adapter.maxScrollOffset)
		}
	}

	/** A page towards the pointer, pressed on [towards], and again for as long as it is held, until the thumb is there. */
	private suspend fun AwaitPointerEventScope.paged(
		down: PointerInputChange,
		towards: BarPart,
	) {
		var place = place(down.position)

		suspend fun page() {
			if (thumb?.part(place) == towards)
				adapter.scrollTo(
					adapter.scrollOffset +
						if (towards == BarPart.After)
							adapter.viewportSize
						else
							-adapter.viewportSize,
				)
		}

		val paging =
			scope.launch {
				page()
				delay(BEFORE_AGAIN_MILLIS)
				while (true) {
					page()
					delay(AGAIN_MILLIS)
				}
			}

		try {
			drag(down.id) {
				place = place(it.position)
				it.consume()
			}
		} finally {
			paging.cancel()
		}
	}

	/** The thumb drawn in [color], in the middle of the bar's width. */
	fun DrawScope.drawn(style: ScrollbarStyle, color: Color) {
		val thumb = thumb ?: return
		val thickness = style.thickness.toPx()

		val (at, area) =
			when (orientation) {
				Orientation.Vertical ->
					Offset((size.width - thickness) / 2, inset + thumb.from) to
						Size(thickness, thumb.length)
				Orientation.Horizontal ->
					Offset(inset + thumb.from, (size.height - thickness) / 2) to
						Size(thumb.length, thickness)
			}

		translate(at.x, at.y) {
			drawOutline(style.shape.createOutline(area, layoutDirection, this), color)
		}
	}

	private companion object {
		/** How long the track is held before it goes a second page, and how long between each after that. */
		const val BEFORE_AGAIN_MILLIS = 300L
		const val AGAIN_MILLIS = 100L
	}
}

/**
 * [adapter]'s bar, as large as [modifier] says: all of that is the bar's, to press and to point at, and the track is
 * drawn down the middle of it.
 */
@Composable
private fun Scrollbar(
	adapter: ScrollbarAdapter,
	orientation: Orientation,
	presses: MutableInteractionSource?,
	modifier: Modifier,
) = key(adapter, orientation) {
	val style = scrollbarStyle()
	val scope = rememberCoroutineScope()
	val density = LocalDensity.current

	val bar =
		remember(style.minimalHeight, density) {
			with(density) {
				Bar(adapter, orientation, style.minimalHeight.toPx(), Space.xxs.toPx(), scope)
			}
		}

	val lit by remember(bar) { derivedStateOf { bar.lit } }

	val color =
		animateColorAsState(
			if (lit) style.hoverColor else style.unhoverColor,
			tween(style.hoverDurationMillis),
		)

	Box(
		modifier
			.onSizeChanged { bar.size = it }
			// What it lies over may be text, which has a pointer of its own.
			.pointerHoverIcon(PointerIcon.Default)
			.pointerInput(bar) { awaitPointerEventScope { with(bar) { followed() } } }
			.pointerInput(bar, presses) { awaitEachGesture { with(bar) { pressed(presses) } } }
			.drawBehind { with(bar) { drawn(style, color.value) } },
	)
}
