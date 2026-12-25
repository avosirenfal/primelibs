package prime.treeview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentSet
import prime.keys.Chord
import prime.keys.MouseButton
import prime.keys.Trigger
import prime.keys.holds
import prime.keys.mouseChordOf
import prime.ui.Dims
import prime.ui.LINES_A_NOTCH
import prime.ui.LocalPalette
import prime.ui.LocalScrollSpeed
import prime.ui.LocalType
import prime.ui.Palette
import prime.ui.Radius
import prime.ui.Space
import prime.ui.Type
import prime.ui.felt
import prime.ui.isPrimaryPressed
import prime.ui.ring
import prime.values.Handle
import prime.viewport.Viewport
import prime.viewport.wheeled

/*
 * The tree, drawn: one canvas that shows as much of a laid out forest (layout.kt) as a viewport (viewport.kt) has in
 * sight, and follows the pointer and the keyboard. Where things are is the layout's, which way the tree grows among
 * them, and where they are looked at from is the viewport's; here they are drawn, and what the user does is said: a
 * node picked, another viewport asked for.
 *
 * What the view keeps of its own is what a control keeps on any desktop: where the pointer is over it and whether a
 * button is down, and how large it is. Which node is current and where the tree is looked at from are its owner's.
 *
 * Only what is in sight is drawn, found by the layout without going through the forest, so a frame costs what it
 * shows and not what there is. How much of a node is drawn goes by how large it is ([Detail]): its label only where
 * that could be read.
 */

/** The sizes that suit text of [type]: a box as tall as a row of a list, and twelve of its lines wide. */
fun TreeMetrics.Companion.of(type: Type): TreeMetrics =
	TreeMetrics(
		nodeWidth = type.line.value * LINES_WIDE,
		nodeHeight = type.row.value,
		columnGap = Space.xxl.value,
		rowGap = Space.s.value,
	)

/** How many lines of its text's height a box is wide. */
private const val LINES_WIDE = 12f

/** How many labels are kept measured: more than are ever in sight at once. */
private const val LABELS_KEPT = 2048

/** How much of a label is measured at most: more than a box has room for, and a text's first line is all it shows. */
private const val LABEL_LENGTH = 96

/** How much of the tree is left in the view, each way, however far it is moved. */
private val KEPT_IN_SIGHT = 48.dp

/** The button every click is. */
private val PRIMARY = Trigger.Mouse(MouseButton.Left)

/** How far the pointer moves with the button down before it is a drag and no longer a click. */
private val DRAG_SLOP = 4.dp

/** How strongly a box being drawn, and a node that is chosen, are tinted with the accent. */
private const val BOX_FILL = 0.12f
private const val CHOSEN_FILL = 0.3f

/** How much of a node is drawn, which goes by how large it is in the view. */
internal enum class Detail {
	/** A box with its mark and its label. */
	Labelled,

	/** A box in the colour of its kind: a label would be too small to read. */
	Boxes,

	/** A speck in the colour of its kind, and lines without their turns: the shape of the tree, and little else. */
	Specks,
}

/** How much of each node is drawn at [zoom]. */
internal fun detailAt(zoom: Float): Detail =
	when {
		zoom >= 0.6f -> Detail.Labelled
		zoom >= 0.2f -> Detail.Boxes
		else -> Detail.Specks
	}

/** What the pointer is doing over the view, in view units. */
private sealed interface Hand {
	/** Elsewhere. */
	data object Away : Hand

	/** Over the view at [at], no button down. */
	data class Over(
		val at: Offset,
	) : Hand

	/**
	 * A button or a key ([by]) went down at [from] with the tree looked at from [began], and the pointer is now at
	 * [at]: a click still, until it has [dragged], which then does what [by] is held for ([drag]), or nothing.
	 */
	data class Down(
		val from: Offset,
		val began: Viewport,
		val at: Offset,
		val dragged: Boolean,
		val drag: TreeDrag?,
		val by: Trigger,
	) : Hand {
		/** The box it draws, where it draws one: what it touches is chosen when it is let go. */
		val box: Rect?
			get() =
				if (dragged && drag == TreeDrag.Box)
					Rect(
						minOf(from.x, at.x),
						minOf(from.y, at.y),
						maxOf(from.x, at.x),
						maxOf(from.y, at.y),
					)
				else
					null

		/** Whether what it went down with is down still, as [buttons] are: a key is, until it is said to be let go. */
		fun held(buttons: PointerButtons): Boolean =
			when (by) {
				is Trigger.Key -> true
				is Trigger.Mouse -> buttons.holds(by.button)
			}
	}
}

/** What holding a button or a key and moving the pointer does in a tree. */
enum class TreeDrag {
	/** Draws a box, which chooses every node it touches. */
	Box,

	/** Moves the tree with the pointer, any way. */
	Pan,
}

/**
 * What each chord, held, does in a tree: as the user has bound them, where its owner says. It is the same one for as
 * long as the bindings are: one made anew is taken for another, and the tree is drawn again for it.
 */
@Handle
fun interface TreeDrags {
	/** What holding [chord] does; null for nothing. */
	fun of(chord: Chord): TreeDrag?

	companion object {
		/** The primary button draws a box, and the middle one pans, whatever is held with them. */
		val DEFAULT =
			TreeDrags { chord ->
				when ((chord.trigger as? Trigger.Mouse)?.button) {
					MouseButton.Left -> TreeDrag.Box
					MouseButton.Middle -> TreeDrag.Pan
					else -> null
				}
			}
	}
}

/** What a click on a node means, by the keys held with it. */
private enum class Click {
	/** Picks the node, and chooses nothing more. */
	Alone,

	/** Chooses the node besides what is chosen, or no longer where it was. */
	Toggled,

	/** Chooses besides what is chosen everything on the way from it to the node. */
	Through,
}

/** What a click with [this] held means: Shift before the primary modifier, where both are. */
private val PointerKeyboardModifiers.click: Click
	get() =
		when {
			isShiftPressed -> Click.Through
			isPrimaryPressed -> Click.Toggled
			else -> Click.Alone
		}

/** The node last clicked, and when: a click on it again soon after is the second of two, which opens it. */
private class Clicked {
	var node: Int = TreeLayout.NONE
	var at: Long = 0
}

/** Where the view is in its window, kept as it is placed. */
private class Placed {
	var coordinates: LayoutCoordinates? = null
}

/**
 * What a view was last given, and what the user's hand comes to with it. The pointer's and the keyboard's handlers
 * outlive the composition that made them, so each reads this as it is called, and none acts on what was so before.
 */
private class Given<K>(
	val layout: TreeLayout<K>,
	val current: K?,
	val viewport: Viewport,
	/** How far a notch of the wheel pans, in view units. */
	val notch: Float,
	val onViewport: (Viewport) -> Unit,
	val onPick: (K) -> Unit,
	val onMenu: ((K?, IntOffset) -> Unit)?,
	val onOpen: (K) -> Unit,
	val selected: PersistentSet<K>,
	val onSelect: (PersistentSet<K>) -> Unit,
	val drags: TreeDrags,
	/** How large the view is, in view units. */
	val room: Size,
) {
	/** What is chosen where nothing was said to be: the current node, which what is chosen next is added to. */
	val chosen: PersistentSet<K> =
		selected.ifEmpty {
			listOfNotNull(current).toPersistentSet()
		}

	/** Where the tree is drawn from, and so where everything the user does begins from: never wholly out of sight. */
	val seen: Viewport = viewport.clampedTo(layout.bounds, room, KEPT_IN_SIGHT.value)

	/** The node under [at] of a view of [size]. */
	fun nodeAt(at: Offset, size: Size): Int = layout.at(seen.worldAt(at, size))

	/** [to] asked for, where it is not where the tree is looked at from already. */
	fun move(to: Viewport) {
		to
			.clampedTo(layout.bounds, room, KEPT_IN_SIGHT.value)
			.takeIf {
				it != viewport
			}?.let(onViewport)
	}

	/** [to] chosen, where it is not what is chosen already. */
	fun select(to: PersistentSet<K>) {
		if (to != selected)
			onSelect(to)
	}

	/**
	 * [node] clicked ([how]); none, for a click on the room between them, which chooses nothing but what is current
	 * unless a key was held with it.
	 */
	fun click(node: Int, how: Click) {
		val key = layout.keyOf(node)

		when (how) {
			Click.Alone -> {
				select(persistentSetOf())
				key?.let(onPick)
			}
			Click.Toggled ->
				key?.let {
					select(
						if (it in chosen)
							chosen.removing(it)
						else
							chosen.adding(it),
					)
				}
			Click.Through ->
				key?.let { to ->
					select(
						chosen.adding(to).addingAll(
							chosen.flatMap { from ->
								layout.between(from, to)
							},
						),
					)
				}
		}
	}

	/**
	 * Everything the box [box] of a view of [size] touches chosen, and nothing else; or, [besides] what was said to
	 * be. The current node is not among them unless the box touches it.
	 */
	fun box(box: Rect, size: Size, besides: Boolean) {
		val touched =
			layout.nodesIn(
				Rect(seen.worldAt(box.topLeft, size), seen.worldAt(box.bottomRight, size)),
			)

		select(
			if (besides)
				selected.addingAll(touched)
			else
				touched.toPersistentSet(),
		)
	}

	/** What holding [chord] does: as it is bound, or as its key or button alone is. */
	fun drag(chord: Chord): TreeDrag? = drags.of(chord) ?: drags.of(Chord(chord.trigger))

	/** [was] with the pointer now at [at]: a drag once it has gone far enough, which pans the tree where it is one. */
	fun moved(was: Hand.Down, at: Offset): Hand.Down {
		val dragged = was.dragged || (at - was.from).getDistance() > DRAG_SLOP.value

		if (dragged && was.drag == TreeDrag.Pan)
			move(was.began.panned(at - was.from))

		return was.copy(at = at, dragged = dragged)
	}

	/** [was] let go in a view of [size]: the box it drew chooses what it touched, [besides] what was chosen or not. */
	fun letGo(was: Hand.Down, size: Size, besides: Boolean) {
		was.box?.let { box(it, size, besides) }
	}

	/** Nothing chosen any longer but what is current, where [key] is Escape and more was; whether it was. */
	fun cleared(key: Key): Boolean =
		(key == Key.Escape && selected.isNotEmpty()).also {
			if (it)
				onSelect(persistentSetOf())
		}

	fun open(node: Int) {
		layout.keyOf(node)?.let(onOpen)
	}

	/** The current node opened, where [key] is Enter and there is one; whether it was. */
	fun entered(key: Key): Boolean =
		(key == Key.Enter || key == Key.NumPadEnter) && current?.also(onOpen) != null

	/**
	 * The node [key] goes to picked, and brought into a view of [size] where it was out of sight; whether [key] went
	 * to one.
	 */
	fun step(key: Key, size: Size): Boolean {
		val to = stepped(layout, current, key) ?: return false

		select(persistentSetOf())
		onPick(to)
		layout.rectOf(to)?.let { move(seen.revealing(it, size, Space.l.value)) }

		return true
	}
}

/**
 * [layout] drawn as [viewport] looks at it, with [current] marked and the way to it from its root set off from the
 * rest of the tree. The viewport is the caller's: [onViewport] is told the one the user asks for, by dragging with
 * what pans held (which moves the tree any way), by the wheel (which pans down, across with Shift, and with Ctrl, or Command on a Mac, zooms about the
 * pointer), and by picking with the keyboard a node that is out of sight. The view's size is no part of a viewport, so
 * nothing is told when the view is resized, and the point at its middle stays there; [onSize] is told the size, in view
 * units, for a caller that reveals a node itself ([Viewport.revealing]). A tree can not be moved wholly out of sight:
 * a viewport that would leave none of it in the view is drawn as the nearest that leaves some.
 *
 * [onPick] is told a node clicked, and the node an arrow key goes to from the current one while the keyboard is here
 * ([focus]): the arrow that points back the way the tree grew to its parent and the one that points on to its first
 * child, the two that point along its siblings to the one before and the one after, and Home to the root of its tree.
 * So in a tree that grows across ([TreeLayout.orientation]) Left is its parent, Right its first child, and Up and Down
 * its siblings; and in one that grows down Up is its parent, Down its first child, and Left and Right its siblings.
 * [onMenu], where there is one, is told a node the secondary button was pressed on, or none where it was pressed
 * on the room between them, and where in the window. [onOpen] is told a node clicked twice, or the
 * current one when Enter is pressed: what going on to work on it would be.
 *
 * More than one node can be chosen at once ([selected], which [onSelect] changes): a click with the primary modifier
 * held chooses the node besides the rest, or no longer where it was chosen; one with Shift held chooses everything
 * on the way through the tree from each node chosen to it. With nothing chosen, the current node is what a click
 * adds to. A click with no key held, a move with the arrows, and Escape choose nothing again. What is chosen is drawn
 * marked; what is done with it is its owner's.
 *
 * What a drag does is what the button or the key held through it is for ([drags]): the primary button draws a box,
 * which chooses every node it touches (besides what was chosen, with Shift or the primary modifier held), and the
 * middle button pans, until its owner says otherwise. A key is held with the pointer over the view, and the drag is
 * the pointer's from there until the key is let go. A button that drags nothing still clicks.
 */
@Composable
fun <K> TreeView(
	layout: TreeLayout<K>,
	current: K?,
	viewport: Viewport,
	onViewport: (Viewport) -> Unit,
	onPick: (K) -> Unit,
	modifier: Modifier = Modifier,
	onMenu: ((K?, IntOffset) -> Unit)? = null,
	onSize: (Size) -> Unit = {},
	focus: FocusRequester = remember { FocusRequester() },
	onOpen: (K) -> Unit = {},
	selected: PersistentSet<K> = persistentSetOf(),
	onSelect: (PersistentSet<K>) -> Unit = {},
	drags: TreeDrags = TreeDrags.DEFAULT,
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val pixels = LocalDensity.current.density
	val labels = rememberTextMeasurer(LABELS_KEPT)
	val source = remember { MutableInteractionSource() }
	val felt = source.felt()
	val placed = remember { Placed() }
	var room by remember { mutableStateOf(Size.Zero) }
	var hand by remember { mutableStateOf<Hand>(Hand.Away) }

	// The way to the current node from its root; nothing, where no node is current.
	val line =
		remember(layout, current) {
			current
				?.let(layout::indexOf)
				?.takeIf { it != TreeLayout.NONE }
				?.let(layout::line)
				?: IntArray(0)
		}
	// A notch of the wheel pans as far as it scrolls a list.
	val notch = type.line.value * LINES_A_NOTCH * LocalScrollSpeed.current.times
	val clicked = remember { Clicked() }
	val marked =
		remember(layout, selected) {
			selected.map(layout::indexOf).filterTo(HashSet()) { it != TreeLayout.NONE }
		}

	val given =
		Given(
			layout,
			current,
			viewport,
			notch,
			onViewport,
			onPick,
			onMenu,
			onOpen,
			selected,
			onSelect,
			drags,
			room,
		)

	val latest by rememberUpdatedState(given)

	Canvas(
		modifier
			.clipToBounds()
			.background(palette.canvas)
			.onSizeChanged {
				room = Size(it.width / pixels, it.height / pixels)
				onSize(room)
			}.onGloballyPositioned { placed.coordinates = it }
			.focusRequester(focus)
			.focusable(interactionSource = source)
			.onKeyEvent {
				val was = hand
				val key = Trigger.Key(it.key.nativeKeyCode)

				when {
					// The key a drag is held with: let go, the drag is done; and it is no other key meanwhile.
					was is Hand.Down && was.by == key -> {
						if (it.type == KeyEventType.KeyUp) {
							latest.letGo(was, room, it.isShiftPressed || it.isPrimaryPressed)
							hand = Hand.Over(was.at)
						}
						true
					}
					it.type != KeyEventType.KeyDown -> false
					was is Hand.Over && Chord.of(it)?.let(latest::drag) != null -> {
						hand =
							Hand.Down(
								was.at,
								latest.seen,
								was.at,
								dragged = false,
								Chord.of(it)?.let(latest::drag),
								key,
							)
						true
					}
					else ->
						it.isPlain &&
							(
								latest.step(it.key, room) || latest.entered(it.key) ||
									latest.cleared(it.key)
							)
				}
			}.pointerInput(focus) {
				awaitPointerEventScope {
					while (true) {
						val event = awaitPointerEvent()
						val change = event.changes.firstOrNull() ?: continue
						val at = change.position / density
						val was = hand
						// Where the pointer is left when the button is let go.
						val rested =
							if (Rect(Offset.Zero, room).contains(at))
								Hand.Over(at)
							else
								Hand.Away

						/** The menu asked for at the pointer; whether there is one to ask for. */
						fun menu(): Boolean {
							val menu = latest.onMenu
							val key = latest.layout.keyOf(latest.nodeAt(at, room))
							val point = placed.coordinates?.localToWindow(change.position)

							// With no menu to open, it is left to whatever is around the view.
							if (menu == null || point == null)
								return false

							focus.requestFocus()
							menu(key, IntOffset(point.x.roundToInt(), point.y.roundToInt()))

							return true
						}

						when {
							was is Hand.Down && was.held(event.buttons) -> {
								hand = latest.moved(was, at)
								if (was.dragged || hand != was.copy(at = at))
									change.consume()
							}
							was is Hand.Down -> {
								val node = latest.nodeAt(at, room)
								val how = event.keyboardModifiers.click
								val button = (was.by as? Trigger.Mouse)?.button

								when {
									was.dragged -> latest.letGo(was, room, how != Click.Alone)
									// Let go where it was pressed: the secondary button asks for the menu.
									button == MouseButton.Right -> menu()
									// And the primary one clicks, where it is still on the node it was pressed on.
									button == MouseButton.Left && node == latest.nodeAt(was.from, room) -> {
										// The first click of two has picked it already: the second opens it.
										val again =
											how == Click.Alone && node != TreeLayout.NONE &&
												node == clicked.node &&
												change.uptimeMillis - clicked.at <=
												viewConfiguration.doubleTapTimeoutMillis

										if (again)
											latest.open(node)
										else
											latest.click(node, how)
										clicked.node =
											if (again || how != Click.Alone)
												TreeLayout.NONE
											else
												node
										clicked.at = change.uptimeMillis
									}
								}
								hand = rested
							}
							event.type == PointerEventType.Scroll -> {
								latest.move(latest.seen.wheeled(event, at, room, latest.notch))
								change.consume()
							}
							event.type == PointerEventType.Press && change.changedToDown() -> {
								val chord = mouseChordOf(event, every = true)
								val button = (chord?.trigger as? Trigger.Mouse)?.button
								val drag = chord?.let(latest::drag)

								when {
									chord == null || button == null -> hand = Hand.Over(at)
									// The secondary button asks for the menu at once, where it drags nothing.
									button == MouseButton.Right && drag == null -> {
										if (menu())
											change.consume()
										hand = Hand.Over(at)
									}
									// The primary one is a click even where it drags nothing; the rest are nothing.
									drag == null && button != MouseButton.Left -> hand = Hand.Over(at)
									else -> {
										focus.requestFocus()
										hand = Hand.Down(at, latest.seen, at, dragged = false, drag, chord.trigger)
										change.consume()
									}
								}
							}
							event.type == PointerEventType.Exit -> hand = Hand.Away
							else -> hand = Hand.Over(at)
						}
					}
				}
			},
	) {
		val touched = hand

		drawTree(
			given.layout,
			given.seen,
			line,
			hovered =
				if (touched is Hand.Over)
					given.nodeAt(touched.at, room)
				else
					TreeLayout.NONE,
			pressed =
				if (touched is Hand.Down && !touched.dragged && touched.by == PRIMARY)
					given.nodeAt(touched.from, room)
				else
					TreeLayout.NONE,
			marked,
			palette,
			type.body,
			labels,
		)

		(touched as? Hand.Down)?.box?.let {
			val box = Rect(it.topLeft * density, it.bottomRight * density)

			drawRect(palette.accent.copy(alpha = BOX_FILL), box.topLeft, box.size)
			drawRect(palette.accent, box.topLeft, box.size, style = Stroke(1.dp.toPx()))
		}
	}
}

/** Whether a key was pressed with none of the keys that make it mean something else. */
private val KeyEvent.isPlain: Boolean
	get() = !isCtrlPressed && !isAltPressed && !isMetaPressed && !isShiftPressed

/**
 * [key] as it is in a tree that grows across, where it is an arrow: the arrow that points the same way by how this
 * tree grows, as a point is turned. Any other key is itself.
 */
private fun Orientation.turned(key: Key): Key =
	when (this) {
		Orientation.Across -> key
		Orientation.Down ->
			when (key) {
				Key.DirectionUp -> Key.DirectionLeft
				Key.DirectionLeft -> Key.DirectionUp
				Key.DirectionDown -> Key.DirectionRight
				Key.DirectionRight -> Key.DirectionDown
				else -> key
			}
	}

/**
 * The node [key] goes to from [current] in [layout]: none where it is no key of the tree's, or there is no node that
 * way. From no node, any of the tree's keys goes to the first root. The arrows are said here as they are in a tree
 * that grows across, and a key is turned to that.
 */
private fun <K> stepped(layout: TreeLayout<K>, current: K?, key: Key): K? {
	val direction =
		when (layout.orientation.turned(key)) {
			Key.DirectionLeft -> Direction.Parent
			Key.DirectionRight -> Direction.Child
			Key.DirectionUp -> Direction.Previous
			Key.DirectionDown -> Direction.Next
			Key.MoveHome -> null
			else -> return null
		}

	return when {
		current == null || current !in layout -> layout.keyOf(layout.first)
		direction == null -> layout.rootOf(current).takeIf { it != current }
		else -> layout.neighbour(current, direction)
	}
}

/**
 * What of [layout] [viewport] has in sight, drawn: the lines, then the way to the current node over them ([line], from
 * its root; nothing, where no node is current), then the boxes. [hovered] and [pressed] are the nodes the pointer is
 * over and has pressed, and [marked] the ones chosen, which are tinted and edged with the accent.
 *
 * Where each thing goes is worked out from its level and rank in more figures than a world point is kept in, so that
 * the boxes of a tree a hundred thousand ranks long are as evenly spaced at its end as at its beginning. And it is
 * worked out as the layout works it out, by how far the way the tree grows and how far the way siblings follow, and
 * turned to the view as it is drawn ([Orientation.turned]): so a tree is drawn the one way, whichever way it grows.
 */
private fun <K> DrawScope.drawTree(
	layout: TreeLayout<K>,
	viewport: Viewport,
	line: IntArray,
	hovered: Int,
	pressed: Int,
	marked: Set<Int>,
	palette: Palette,
	style: TextStyle,
	labels: TextMeasurer,
) {
	val metrics = layout.metrics
	val grid = layout.grid
	val turn = layout.orientation
	val zoom = viewport.zoom
	val detail = detailAt(zoom)
	// How many pixels a world unit is, and the world point at the view's corner.
	val scale = (zoom * density).toDouble()
	val left = viewport.centre.x - size.width / (2 * scale)
	val top = viewport.centre.y - size.height / (2 * scale)
	// The same corner, by how far the way the tree grows and how far the way siblings follow.
	val fore: Double
	val side: Double

	when (turn) {
		Orientation.Across -> {
			fore = left
			side = top
		}
		Orientation.Down -> {
			fore = top
			side = left
		}
	}

	// A line's width: a dp, and as much more as the tree is drawn larger than it was laid out.
	val hair = 1.dp.toPx() * zoom.coerceAtLeast(1f)
	val box =
		Size((metrics.nodeWidth * scale).toFloat(), (metrics.nodeHeight * scale).toFloat())
	// How broad a box is the way siblings follow, and the room between a level and the next.
	val breadth = (grid.breadth * scale).toFloat()
	val gap = (grid.levelGap * scale).toFloat()
	val corner = (Radius.medium.toPx() * zoom).coerceAtMost(box.height / 2)

	// What is in sight, and a little around it, so that a line's width is not cut off at the edge.
	val sight =
		Rect(
			(left - hair / scale).toFloat(),
			(top - hair / scale).toFloat(),
			(left + (size.width + hair) / scale).toFloat(),
			(top + (size.height + hair) / scale).toFloat(),
		)

	// What is in sight as the layout works it out, and how far before and past the view, the way siblings follow, a
	// fork is drawn to where it goes on out of sight.
	val turned = turn.turned(sight)
	val above = -2 * hair
	val below = turn.turned(Offset(size.width, size.height)).y + 2 * hair

	fun alongOf(node: Int): Float {
		val world = layout.depth[node] * grid.level.toDouble()

		return ((world - fore) * scale).toFloat()
	}

	fun overOf(node: Int): Float {
		val world = layout.rank[node] * grid.rank.toDouble()

		return ((world - side) * scale).toFloat()
	}

	fun middleOf(node: Int): Float = overOf(node) + breadth / 2

	/** Where in the view the corner of [node]'s box is. */
	fun cornerOf(node: Int): Offset = turn.turned(Offset(alongOf(node), overOf(node)))

	// A path's steps, said by how far along and how far over, and turned to the view.
	fun Path.from(along: Float, over: Float) {
		val to = turn.turned(Offset(along, over))

		moveTo(to.x, to.y)
	}

	fun Path.on(along: Float, over: Float) {
		val to = turn.turned(Offset(along, over))

		lineTo(to.x, to.y)
	}

	fun Path.round(byAlong: Float, byOver: Float, along: Float, over: Float) {
		val by = turn.turned(Offset(byAlong, byOver))
		val to = turn.turned(Offset(along, over))

		quadraticTo(by.x, by.y, to.x, to.y)
	}

	fun onLine(node: Int): Boolean =
		layout.depth[node] < line.size && line[layout.depth[node]] == node

	/**
	 * A line along the fork at [fork] from [from] to [to] and then on to [end]: beginning by turning off the line on
	 * at [from] where that comes from [start], and straight along the fork where it comes from nowhere (it goes on
	 * from the line to the sibling before). Where [from] and [to] are level, it is the line on and no more. [start],
	 * [fork] and [end] are how far the way the tree grows, and [from] and [to] how far the way siblings follow: so in
	 * a tree that grows across the fork goes down and the line on across, and in one that grows down the fork goes
	 * across and the line on down.
	 */
	fun Path.elbow(
		start: Float?,
		from: Float,
		fork: Float,
		to: Float,
		end: Float,
	) {
		val bend =
			if (detail == Detail.Specks)
				0f
			else
				minOf(corner, gap / 2, (to - from) / 2)

		when {
			to <= from ->
				start?.let {
					from(it, to)
					on(end, to)
				}
			from < above -> from(fork, above)
			// From where the line to the sibling before left the fork to turn on, so that the fork has no break.
			start == null -> from(fork, from - bend)
			else -> {
				from(start, from)
				on(fork - bend, from)
				round(fork, from, fork, from + bend)
			}
		}
		when {
			to <= from -> Unit
			to > below -> on(fork, below)
			else -> {
				on(fork, to - bend)
				round(fork, to, fork + bend, to)
				on(end, to)
			}
		}
	}

	// The lines: each fork's, a child at a time, as one path, drawn once.
	val edges = Path()

	layout.eachEdgeIn(sight) { node ->
		val elder = layout.before[node]
		val end = alongOf(node)

		when {
			elder == TreeLayout.NONE ->
				edges.elbow(
					end - gap,
					middleOf(node),
					end - gap / 2,
					middleOf(node),
					end,
				)
			// The first to leave the line on turns off it; the rest go on down from where the one before turned.
			layout.before[elder] == TreeLayout.NONE ->
				edges.elbow(
					end - gap / 2 - minOf(corner, gap / 2),
					middleOf(elder),
					end - gap / 2,
					middleOf(node),
					end,
				)
			else -> edges.elbow(null, middleOf(elder), end - gap / 2, middleOf(node), end)
		}
	}
	drawPath(
		edges,
		palette.borderStrong,
		style = Stroke(hair, cap = StrokeCap.Round, join = StrokeJoin.Round),
	)

	// The way to the current node, over them: from each node on it to the next, all the way along the fork between.
	val way = Path()

	for (level in layout.levelsNear(turned.left, turned.right))
		if (level in 1 until line.size) {
			val node = line[level]
			val end = alongOf(node)

			way.elbow(end - gap, middleOf(line[level - 1]), end - gap / 2, middleOf(node), end)
		}
	drawPath(
		way,
		palette.accent,
		style = Stroke(2 * hair, cap = StrokeCap.Round, join = StrokeJoin.Round),
	)

	when (detail) {
		Detail.Labelled -> {
			// The mark, the label and the room around them, across a box.
			val inset = Space.s.toPx() * zoom
			val mark = Space.s.toPx() * zoom
			val room = ((metrics.nodeWidth - 6 * Space.s.value) * density).toInt()

			layout.eachNodeIn(sight) { node ->
				val current = line.isNotEmpty() && node == line.last()

				// A box begins on a whole pixel, so that its edge is one sharp line.
				val corner0 =
					cornerOf(
						node,
					).let { Offset(it.x.roundToInt().toFloat(), it.y.roundToInt().toFloat()) }

				val chosen = node in marked
				val edge =
					if (current || chosen)
						2 * hair
					else
						hair

				drawRoundRect(
					if (current) palette.chosen else palette.raised,
					corner0,
					box,
					CornerRadius(corner),
				)
				if (chosen)
					drawRoundRect(
						palette.accent.copy(alpha = CHOSEN_FILL),
						corner0,
						box,
						CornerRadius(corner),
					)
				when (node) {
					pressed -> drawRoundRect(palette.pressed, corner0, box, CornerRadius(corner))
					hovered -> drawRoundRect(palette.hover, corner0, box, CornerRadius(corner))
				}
				drawRoundRect(
					when {
						onLine(node) || chosen -> palette.accent
						node == hovered || node == pressed -> palette.borderStrong
						else -> palette.border
					},
					corner0 + Offset(edge / 2, edge / 2),
					Size(box.width - edge, box.height - edge),
					CornerRadius((corner - edge / 2).coerceAtLeast(0f)),
					style = Stroke(edge),
				)
				drawMark(
					layout.nodes[node].kind,
					corner0 + Offset(inset + mark / 2, box.height / 2),
					mark,
					zoom,
					palette,
				)

				if (layout.nodes[node].starred)
					drawStar(
						corner0 + Offset(box.width - inset - mark / 2, box.height / 2),
						mark * 0.8f,
						palette.accent,
					)

				if (room > 0) {
					val label =
						labels.measure(
							layout.nodes[node].label.shown(),
							style,
							overflow = TextOverflow.Ellipsis,
							softWrap = false,
							maxLines = 1,
							constraints = Constraints(maxWidth = room),
						)

					// Laid out once, at the size it was measured, and drawn as much larger as the tree is: the same
					// label serves at every zoom.
					withTransform({
						translate(
							corner0.x + inset + mark + inset,
							corner0.y + (box.height - label.size.height * zoom) / 2,
						)
						scale(zoom, zoom, Offset.Zero)
					}) {
						drawText(label, palette.text)
					}
				}
			}
		}
		Detail.Boxes, Detail.Specks -> {
			val here = line.lastOrNull() ?: TreeLayout.NONE
			val round =
				if (detail == Detail.Specks)
					CornerRadius.Zero
				else
					CornerRadius(corner)

			// A box at a time even where a whole forest is in sight: that many plain boxes are drawn sooner one by
			// one than as the one shape they make together.
			layout.eachNodeIn(sight) { node ->
				val at = cornerOf(node)

				drawRoundRect(
					when {
						node == here || node in marked -> palette.accent
						onLine(node) -> palette.chosen
						else -> palette.tintOf(layout.nodes[node].kind)
					},
					at,
					box,
					round,
				)
				if (onLine(node) || node == hovered || node == pressed)
					drawRoundRect(
						if (onLine(node))
							palette.accent
						else
							palette.text,
						at,
						box,
						round,
						style = Stroke(hair),
					)
			}

			// The current node ringed where it is a speck, so that it can be found.
			if (detail == Detail.Specks && here != TreeLayout.NONE &&
				layout.boxMeets(here, turned)
			) {
				val out = Space.xs.toPx()

				drawRoundRect(
					palette.accent,
					cornerOf(here) - Offset(out, out),
					Size(box.width + 2 * out, box.height + 2 * out),
					CornerRadius(out),
					style = Stroke(2 * hair),
				)
			}
		}
	}
}

/** The first line of a label, and no more of it than a box could ever show. */
private fun String.shown(): String =
	if (length <= LABEL_LENGTH && '\n' !in this)
		this
	else
		lineSequence().first().take(LABEL_LENGTH)

/** The colour of a box of [kind], where a box is all that is drawn of a node. */
private fun Palette.tintOf(kind: NodeKind): Color =
	when (kind) {
		NodeKind.Written -> textMuted
		NodeKind.Completed -> textFaint
		NodeKind.Other -> borderStrong
	}

/** A star of five points, filled, reaching [reach] from [centre]. */
private fun DrawScope.drawStar(centre: Offset, reach: Float, color: Color) =
	drawPath(
		Path().apply {
			repeat(10) { point ->
				val far =
					if (point % 2 == 0)
						reach
					else
						reach * 0.42f
				val turn = -PI / 2 + point * PI / 5
				val at = centre + Offset((far * cos(turn)).toFloat(), (far * sin(turn)).toFloat())

				if (point == 0)
					moveTo(at.x, at.y)
				else
					lineTo(at.x, at.y)
			}
			close()
		},
		color,
	)

/**
 * The mark of [kind], [size] across, about [centre]: a disc for what the user wrote, a ring for what a model wrote,
 * and a small square for anything else.
 */
private fun DrawScope.drawMark(
	kind: NodeKind,
	centre: Offset,
	size: Float,
	zoom: Float,
	palette: Palette,
) {
	when (kind) {
		NodeKind.Written -> drawCircle(palette.text, size / 2, centre)
		NodeKind.Completed -> {
			val stroke = 1.5.dp.toPx() * zoom

			drawCircle(palette.textMuted, (size - stroke) / 2, centre, style = Stroke(stroke))
		}
		NodeKind.Other ->
			drawRect(
				palette.textFaint,
				centre - Offset(size / 4, size / 4),
				Size(size / 2, size / 2),
			)
	}
}
