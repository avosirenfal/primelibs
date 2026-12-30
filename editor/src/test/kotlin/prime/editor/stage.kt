package prime.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import prime.decoration.Decorations
import prime.text.Change
import prime.text.Rope
import prime.text.changed
import prime.ui.Palette
import prime.ui.PrimeTheme

/**
 * A caller of the editor for a test to stand in: it keeps the text, makes each change it is told of to its own, and
 * gives the editor whatever the test says of how the text is shown. Everything is a pixel to the unit, so that what
 * a test measures is what it reads.
 */
internal class Stage(
	text: Rope,
	options: EditorOptions = EditorOptions(),
	onto: Decorations = Decorations.None,
	val style: TextStyle = Mono,
	size: IntSize = IntSize(400, 300),
) {
	constructor(
		text: String,
		options: EditorOptions = EditorOptions(),
		onto: Decorations = Decorations.None,
		style: TextStyle = Mono,
		size: IntSize = IntSize(400, 300),
	) : this(Rope.of(text), options, onto, style, size)

	var rope by mutableStateOf(text)
	var options by mutableStateOf(options)
	var onto by mutableStateOf(onto)
	var size by mutableStateOf(size)

	/** The stretch the caller says leads somewhere: none, unless a test says. */
	var link by mutableStateOf<LongRange?>(null)

	/** Each place the editor said the pointer aimed at, and each place it said was followed. */
	val aims = ArrayList<Long?>()
	val follows = ArrayList<Long>()

	val controller = EditorController()

	/** The keys the caller takes for itself: none, unless a test says. */
	var onKey: (KeyEvent) -> Boolean = { false }
	val events = ArrayList<EditorEvent>()

	@Composable
	fun Shown() {
		PrimeTheme {
			Box(Modifier.size(size.width.dp, size.height.dp)) {
				Editor(
					rope,
					onEvent = { event ->
						events += event
						if (event is EditorEvent.Replaced)
							rope = rope.changed(Change(event.from, event.until, event.text))
						if (event is EditorEvent.Edited)
							rope = rope.changed(event.changes)
					},
					Modifier.fillMaxSize().testTag(TAG),
					controller,
					decorations = onto,
					options = options,
					style = style,
					onKey = { onKey(it) },
					onFollow = { follows += it },
					onAim = { aims += it },
					link = link,
				)
			}
		}
	}

	companion object {
		const val TAG = "editor"

		/** Rows of 30 pixels, of characters 12 wide: under 8 of room, and 12 in from the edge. */
		val Mono =
			TextStyle(fontFamily = FontFamily.Monospace, fontSize = 20.sp, lineHeight = 30.sp)

		/** The same rows, of characters each its own width. */
		val Sans =
			TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 20.sp, lineHeight = 30.sp)

		const val LINE = 30f
	}
}

/** A [stage] being shown, for a test to do things to and look at. */
@OptIn(ExperimentalTestApi::class)
internal class Staged(
	val ui: ComposeUiTest,
	val stage: Stage,
) {
	/** The editor's own doings, read from its node. */
	val editing: Editing
		get() = ui.onNodeWithTag(Stage.TAG).fetchSemanticsNode().config[EditorDoings]

	val view: View get() = editing.view

	/** [what] done to the editor as the user's keys do it, and all that follows from it settled. */
	fun <T> doing(what: Editing.() -> T): T {
		val editing = editing

		return ui.runOnIdle { editing.what() }.also { ui.waitForIdle() }
	}

	/** Something read of how the text is seen, once nothing is left to settle. */
	fun <T> seeing(what: View.() -> T): T {
		val view = view

		return ui.runOnIdle { view.what() }
	}

	/** Where the caret would be drawn at [offset]: its row's box there. In sight, or the test fails. */
	fun box(offset: Long, leaning: Boolean = false): Rect =
		seeing { requireNotNull(box(Caret(offset, leaning))) { "$offset is not in sight" } }

	fun x(offset: Long): Float = box(offset).left

	fun top(offset: Long): Float = box(offset).top

	/** The same of a place found in a string, which counts as a string does. */
	fun box(offset: Int, leaning: Boolean = false): Rect = box(offset.toLong(), leaning)

	fun x(offset: Int): Float = x(offset.toLong())

	fun top(offset: Int): Float = top(offset.toLong())

	/** Where across the editor rows begin. */
	fun origin(): Float = seeing { frame().origin }

	/** The pieces in sight. */
	fun shown(): List<Shown> = seeing { frame().shown }

	/** How many pieces have been laid out so far. */
	fun made(): Int = seeing { layouts.made }

	fun press(at: Offset) {
		// Long enough after the press before it to be a press of its own.
		ui.onNodeWithTag(Stage.TAG).performMouseInput {
			advanceEventTime(1_000)
			click(at)
		}
		ui.waitForIdle()
	}

	/** The editor as it is drawn now. */
	fun drawn(): PixelMap {
		ui.waitForIdle()

		return ui
			.onNodeWithTag(Stage.TAG)
			.captureToImage()
			.toPixelMap()
	}

	val palette: Palette get() = Palette.Light
}

/** How many pixels of [color] there are in [columns] by [rows]. */
internal fun PixelMap.count(
	color: Color,
	columns: IntRange = 0 until width,
	rows: IntRange = 0 until height,
): Int {
	var found = 0

	for (y in rows)
		for (x in columns)
			if (this[x, y].toArgb() == color.toArgb())
				found++

	return found
}

/** How many pixels in [columns] by [rows] are of [hue] more than of any other: red, green or blue. */
internal fun PixelMap.tinted(
	hue: Color,
	columns: IntRange = 0 until width,
	rows: IntRange = 0 until height,
): Int {
	fun strength(color: Color): Float =
		color.red * hue.red + color.green * hue.green + color.blue * hue.blue -
			(
				color.red * (1 - hue.red) + color.green * (1 - hue.green) +
					color.blue * (1 - hue.blue)
			) /
			2

	var found = 0

	for (y in rows)
		for (x in columns)
			if (strength(this[x, y]) > 0.25f)
				found++

	return found
}

/** [stage] shown, with the keyboard, and [test] done to it. */
@OptIn(ExperimentalTestApi::class)
internal fun staged(stage: Stage, test: Staged.() -> Unit) =
	runComposeUiTest {
		setContent { stage.Shown() }
		stage.controller.focus()
		waitForIdle()
		stage.events.clear()
		Staged(this, stage).test()
	}
