package prime.treeview

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import prime.ui.PrimeTheme
import prime.ui.Palette
import prime.ui.renderedPng
import java.io.ByteArrayInputStream
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.viewport.Viewport

/**
 * The tree as it is drawn, in both palettes and at every level of detail. Drawn headless, which is the test that it
 * draws at all; with `-Ptreeview.screenshots=DIR` what was drawn is kept there to look at.
 */
class DrawnTest {
	private val view = Size(960f, 540f)

	/** How many pixels of each colour a picture has. */
	private fun coloursOf(png: ByteArray): Map<Int, Int> {
		val image = ImageIO.read(ByteArrayInputStream(png))
		val counted = HashMap<Int, Int>()

		for (y in 0 until image.height)
			for (x in 0 until image.width)
				counted.merge(image.getRGB(x, y), 1, Int::plus)

		return counted
	}

	/**
	 * [layout] drawn from [viewport] with [current] marked, in both palettes: kept, where pictures are; something
	 * drawn on the canvas, and something of it in the accent, which is the current node and the way to it.
	 */
	private fun <K> drawn(
		name: String,
		layout: TreeLayout<K>,
		current: K,
		viewport: Viewport,
	) {
		for ((tone, palette) in listOf("light" to Palette.Light, "dark" to Palette.Dark)) {
			val png =
				renderedPng(view.width.toInt(), view.height.toInt(), palette, scale = 2f) {
					TreeView(layout, current, viewport, {}, {}, Modifier.fillMaxSize())
				}

			System.getProperty("treeview.screenshots")?.takeIf { it.isNotBlank() }?.let { dir ->
				Path
					.of(dir)
					.createDirectories()
					.resolve("$name-$tone.png")
					.writeBytes(png)
			}

			val colours = coloursOf(png)

			fun pixels(colour: Color) = colours[colour.toArgb()] ?: 0

			assertTrue(pixels(palette.canvas) > 0, "$name-$tone: the canvas shows")
			assertTrue(colours.size > 3, "$name-$tone: something is drawn on it")
			assertTrue(
				pixels(palette.accent) > 50,
				"$name-$tone: the current node is marked: ${pixels(palette.accent)}",
			)
		}
	}

	@Test
	fun aSmallTreeDraws_ItsLabelsItsMarksAndTheWayToTheCurrentNode() {
		val layout = TreeLayout.of(STORY)

		drawn("story", layout, "j", Viewport.fitting(layout.bounds, view, margin = 24f))
		drawn("story-close", layout, "i", Viewport(layout.rectOf("f")!!.center, zoom = 2f))
		drawn("story-far", layout, "m", Viewport(layout.bounds.center, zoom = 0.4f))
	}

	@Test
	fun aSmallTreeThatGrowsDownDraws_ItsChildrenUnderItAndItsForksAcross() {
		val layout = TreeLayout.of(STORY, orientation = Orientation.Down)

		drawn("story-down", layout, "j", Viewport.fitting(layout.bounds, view, margin = 24f))
		drawn("story-down-near", layout, "i", Viewport(layout.rectOf("e")!!.center))
		drawn("story-down-close", layout, "i", Viewport(layout.rectOf("f")!!.center, zoom = 2f))
		drawn("story-down-far", layout, "m", Viewport(layout.bounds.center, zoom = 0.4f))
	}

	@Test
	fun aLargeTreeThatGrowsDownDraws_AsBoxesAndAsSpecksWhereItIsFarAway() {
		val layout =
			TreeLayout.of(
				forest(Random(11), 6_000, roots = 0.001f, near = 60),
				orientation = Orientation.Down,
			)

		val current = 5_400
		val about = layout.rectOf(current)!!

		drawn("large-down", layout, current, Viewport().centredOn(about))
		drawn("large-down-boxes", layout, current, Viewport(zoom = 0.3f).centredOn(about))
		drawn("large-down-specks", layout, current, Viewport(zoom = 0.08f).centredOn(about))
	}

	@Test
	fun aLargeTreeDraws_AsBoxesAndAsSpecksWhereItIsFarAway() {
		val layout = TreeLayout.of(forest(Random(11), 6_000, roots = 0.001f, near = 60))
		val current = 5_400
		val about = layout.rectOf(current)!!

		drawn("large", layout, current, Viewport().centredOn(about))
		drawn("large-boxes", layout, current, Viewport(zoom = 0.3f).centredOn(about))
		drawn("large-specks", layout, current, Viewport(zoom = 0.08f).centredOn(about))
		drawn("large-whole", layout, current, Viewport.fitting(layout.bounds, view))
	}

	@Test
	fun aFanOfAThousandChildrenDraws_FromTheMiddleOfIt() {
		val fan =
			listOf(TreeNode(0, null, "one prompt, a thousand ways on", NodeKind.Written)) +
				List(1_000) { TreeNode(it + 1, 0, "completion ${it + 1}", NodeKind.Completed) }
		val layout = TreeLayout.of(fan)

		drawn("fan", layout, 500, Viewport(layout.rectOf(500)!!.centerLeft - Offset(40f, 0f)))
	}

	/** How long a frame of [layout] takes at each of [zooms], looked at from about [key], in a window's worth. */
	private fun frames(
		layout: TreeLayout<Int>,
		key: Int,
		zooms: List<Float>,
	): Map<Float, Duration> {
		val about = layout.rectOf(key)!!
		var viewport by mutableStateOf(Viewport().centredOn(about))

		val scene =
			ImageComposeScene(1920, 1080, Density(1f)) {
				PrimeTheme { TreeView(layout, key, viewport, {}, {}, Modifier.fillMaxSize()) }
			}

		try {
			return zooms.associateWith { zoom ->
				val frames = 30
				var time = 0L

				viewport = Viewport(zoom = zoom).centredOn(about)
				repeat(5) { scene.render(time++ * 16_000_000) }

				val drawn =
					measureTime {
						// Panned a little each frame, so that each is drawn afresh.
						repeat(frames) {
							viewport = viewport.panned(Offset(-3f, -2f))
							scene.render(time++ * 16_000_000)
						}
					} / frames
				val inSight = layout.nodesIn(viewport.shown(Size(1920f, 1080f))).size

				println("treeview: a frame of $inSight nodes in sight at zoom $zoom in $drawn")
				drawn
			}
		} finally {
			scene.close()
		}
	}

	@Test
	fun aFrameOfAHundredThousandNodesCostsWhatItShows_NotWhatThereIs() {
		// Drawn here by the CPU alone, and on whatever else the machine is doing: bounds that only a frame that went
		// through the whole forest where little of it is in sight, or took seconds over all of it, would pass.
		val zooms = listOf(1f, 0.6f, 0.3f, 0.1f, Viewport.LEAST_ZOOM)

		for (orientation in Orientation.entries) {
			val deep =
				TreeLayout.of(
					forest(Random(7), 100_000, roots = 0.0005f, near = 40),
					orientation = orientation,
				)

			println("treeview: a forest of 100000, deep and sparse, growing $orientation")
			assertTrue(frames(deep, 60_000, zooms).values.all { it < 500.milliseconds })
		}

		// As dense as a forest gets: five hundred and forty chains from one root, each of them a hundred and
		// eighty-five long, which at its furthest away is all in sight at once.
		val chains = 540
		val long = 185

		val comb =
			TreeLayout.of(
				listOf(TreeNode(0, null, "root", NodeKind.Written)) +
					List(chains * long) {
						val parent = if (it % long == 0) 0 else it
						val kind = NodeKind.entries[it % 3]

						TreeNode(it + 1, parent, "node ${it + 1}", kind)
					},
			)

		println("treeview: a forest of ${comb.nodes.size}, as dense as one gets")
		assertTrue(
			frames(comb, chains * long / 2, zooms).values.all { it < 2_000.milliseconds },
		)
	}
}
