package prime.voxelpreview

import java.util.IdentityHashMap
import kotlin.math.tan
import org.lwjgl.opengl.GL33C.GL_BACK
import org.lwjgl.opengl.GL33C.GL_BGRA
import org.lwjgl.opengl.GL33C.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL33C.GL_CULL_FACE
import org.lwjgl.opengl.GL33C.GL_DEPTH_BUFFER_BIT
import org.lwjgl.opengl.GL33C.GL_DEPTH_TEST
import org.lwjgl.opengl.GL33C.GL_FLOAT
import org.lwjgl.opengl.GL33C.GL_LEQUAL
import org.lwjgl.opengl.GL33C.GL_LESS
import org.lwjgl.opengl.GL33C.GL_MAX_3D_TEXTURE_SIZE
import org.lwjgl.opengl.GL33C.GL_MAX_ARRAY_TEXTURE_LAYERS
import org.lwjgl.opengl.GL33C.GL_PACK_ALIGNMENT
import org.lwjgl.opengl.GL33C.GL_R16UI
import org.lwjgl.opengl.GL33C.GL_R8
import org.lwjgl.opengl.GL33C.GL_RED
import org.lwjgl.opengl.GL33C.GL_RED_INTEGER
import org.lwjgl.opengl.GL33C.GL_RGBA
import org.lwjgl.opengl.GL33C.GL_RGBA16F
import org.lwjgl.opengl.GL33C.GL_RGBA16UI
import org.lwjgl.opengl.GL33C.GL_RGBA32F
import org.lwjgl.opengl.GL33C.GL_RGBA8
import org.lwjgl.opengl.GL33C.GL_RGBA_INTEGER
import org.lwjgl.opengl.GL33C.GL_UNPACK_ALIGNMENT
import org.lwjgl.opengl.GL33C.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL33C.GL_UNSIGNED_INT_8_8_8_8_REV
import org.lwjgl.opengl.GL33C.GL_UNSIGNED_SHORT
import org.lwjgl.opengl.GL33C.glClear
import org.lwjgl.opengl.GL33C.glClearColor
import org.lwjgl.opengl.GL33C.glCullFace
import org.lwjgl.opengl.GL33C.glDepthFunc
import org.lwjgl.opengl.GL33C.glDepthMask
import org.lwjgl.opengl.GL33C.glDisable
import org.lwjgl.opengl.GL33C.glEnable
import org.lwjgl.opengl.GL33C.glGetInteger
import org.lwjgl.opengl.GL33C.glPixelStorei
import org.lwjgl.opengl.GL33C.glReadPixels

/*
 * A look made into pixels: the passes that draw a picture of the scene, in order, and what is kept on the GPU from
 * one picture to the next. Called on the one thread OpenGL's context is current on ([Preview] owns it).
 *
 * A picture is drawn in five steps, the first four at [SCALE] times its size each way:
 *
 *  1. the scene's faces, for what each pixel shows: the way its surface looks and how far off it is;
 *  2. from those, the share of the sky's light the things drawn near each pixel leave it, and that filtered twice;
 *  3. the faces again, each pixel coloured: the texture's layers, lit by the sun through shadow rays, by the sky
 *     and by the ground, as the engine lights a face (`light.glsl`);
 *  4. the picture at its own size, each pixel the mean of those drawn for it, over the sky;
 *  5. and read back.
 *
 * What is kept: a scene's mesh and its blocks, for as long as this is open (scenes are few and written by hand);
 * the texture's pictures, each sent once and again only when it is another picture; what each face shows of each
 * layer, until the scene or the layers' placing changes; and the pictures drawn into, until another size is asked
 * for.
 */

/** How many times the picture's size, each way, the scene is drawn at before it is averaged down. */
private const val SCALE = 2

/** The light the scene stands in. It is the scene's and not the camera's: turn the camera and the shadows stay. */
internal object Daylight {
	/** The direction to the sun: fifty degrees up, to the left of the default camera and a little behind it. */
	val sun: Point = Point(-0.31f, 1.19f, 0.95f).unit

	/**
	 * The tangent of half the angle the sun's disc is taken to be across: wider than the real sun, so that a shadow's
	 * edge is seen to soften over the few blocks there are for it to fall across.
	 */
	val sunWidth: Float = tan(Math.toRadians(1.6)).toFloat()

	/**
	 * How many rays a pixel casts toward the sun, each to another place on its disc: a shadow's edge has that many
	 * steps of grey a pixel drawn, and four times as many once the picture is averaged down.
	 */
	const val SHADOW_RAYS = 16

	/** How far from a point, in blocks, what is drawn near it stands in the sky's light: the engine's `cortao.radius`. */
	const val OCCLUSION_RADIUS = 2f
}

/** How texels are kept and handed over, by what they are. */
private object Kept {
	/** A picture's, as [Picture] has them: 0xAARRGGBB, which is blue first in memory. */
	val colours = Texels(GL_RGBA8, GL_BGRA, GL_UNSIGNED_INT_8_8_8_8_REV)

	/** A share, nought to one, in a byte. */
	val shares = Texels(GL_R8, GL_RED, GL_UNSIGNED_BYTE)

	/** Light, which may be more than one. */
	val light = Texels(GL_RGBA16F, GL_RGBA, GL_FLOAT)

	/** A surface: a direction and a depth, exactly. */
	val surfaces = Texels(GL_RGBA32F, GL_RGBA, GL_FLOAT)

	/** Sixteen bits, as they are. */
	val bits = Texels(GL_R16UI, GL_RED_INTEGER, GL_UNSIGNED_SHORT)

	/** Four whole numbers. */
	val numbers = Texels(GL_RGBA16UI, GL_RGBA_INTEGER, GL_UNSIGNED_SHORT)
}

/** A scene on the GPU: its faces, and its blocks as the shadow rays walk them. */
private class Model(
	scene: Scene,
) : AutoCloseable {
	val faces = GlMesh(mesh(scene), Corner.parts)
	val solids =
		GlTexture.solid(
			scene.width,
			scene.height,
			scene.depth,
			Kept.shares,
			memory(scene.width * scene.height * scene.depth).also { cells ->
				for (z in 0 until scene.depth)
					for (y in 0 until scene.height)
						for (x in 0 until scene.width)
							cells.put(if (scene.solid(x, y, z)) -1 else 0)
				cells.flip()
			},
		)

	override fun close() {
		faces.close()
		solids.close()
	}
}

/** The pictures a picture [width] by [height] is drawn through. */
private class Targets(
	val width: Int,
	val height: Int,
) : AutoCloseable {
	private val large = width * SCALE to height * SCALE
	private val depths = GlDepths(large.first, large.second)

	private fun large(texels: Texels, depths: GlDepths? = null): GlTarget =
		GlTarget(
			large.first,
			large.second,
			GlTexture.flat(large.first, large.second, texels),
			depths,
		)

	/** What each pixel shows. */
	val surfaces = large(Kept.surfaces, depths)

	/** The sky's share at each pixel: two, each filtered into the other. */
	val open = List(2) { large(Kept.shares) }

	/** The scene, lit. */
	val lit = large(Kept.light, depths)

	/** The picture. */
	val shown = GlTarget(width, height, GlTexture.flat(width, height, Kept.colours))

	override fun close() {
		(open + surfaces + lit + shown).forEach(GlTarget::close)
		depths.close()
	}
}

/** What decides which part of which picture each face shows: while it is the same, so is what the GPU was sent. */
private data class Worn(
	val scene: Scene,
	val blockPixels: Int,
	val layers: List<Laid>,
)

/** What of a layer decides it: the rule it is placed by, how large its pictures are and how many it has. */
private data class Laid(
	val placement: Placement,
	val width: Int,
	val height: Int,
	val pictures: Int,
)

/** What draws a [Look]. */
internal class Painter : AutoCloseable {
	init {
		// Pixels are handed over and taken back row after row with nothing between, whatever a row's length.
		glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
		glPixelStorei(GL_PACK_ALIGNMENT, 1)
	}

	private val surface = GlProgram("block.vert.glsl", "surface.frag.glsl")
	private val block = GlProgram("block.vert.glsl", "block.frag.glsl")
	private val occlusion = GlProgram("screen.vert.glsl", "cortao.frag.glsl")
	private val filter = GlProgram("screen.vert.glsl", "cortao_filter.frag.glsl")
	private val resolve = GlProgram("screen.vert.glsl", "resolve.frag.glsl")

	/** The whole picture, for a pass over its pixels: one triangle, which `screen.vert.glsl` makes. */
	private val screen = GlMesh(FloatArray(0), emptyList())
	private val occluders =
		GlTexture.solid(
			CortaoOccluders.DIRECTIONS,
			CortaoOccluders.DIRECTIONS,
			CortaoOccluders.RADII,
			Kept.bits,
			memory(CortaoOccluders.entries.size * Short.SIZE_BYTES)
				.also { it.asShortBuffer().put(CortaoOccluders.entries) },
		)
	private val spiral =
		CortaoSpiral.samples
			.flatMap { listOf(it.innerX, it.innerY, it.outerX - it.innerX, it.outerY - it.innerY) }
			.toFloatArray()
	private val spiralShare =
		CortaoSpiral.samples
			.flatMap {
				listOf(it.weight, it.level)
			}.toFloatArray()

	private val models = IdentityHashMap<Scene, Model>()
	private val pictures = GlSheets(Kept.colours)
	private val presences = GlSheets(Kept.shares)
	private var sent: Pair<Worn, GlTexture>? = null
	private var targets: Targets? = null

	/** The most layers of a skin that are drawn on [scene]: as many as OpenGL here has room to be told about. */
	private fun room(scene: Scene, skin: Skin): Int {
		val sheets = glGetInteger(GL_MAX_ARRAY_TEXTURE_LAYERS)

		val before =
			skin.layers
				.runningFold(
					0,
				) { count, layer -> count + layer.pictures.size }
				.drop(1)

		return minOf(
			before.count { it <= sheets },
			glGetInteger(GL_MAX_3D_TEXTURE_SIZE) / scene.depth,
		)
	}

	private fun targets(width: Int, height: Int): Targets =
		targets?.takeIf { it.width == width && it.height == height }
			?: Targets(width, height).also {
				targets?.close()
				targets = it
			}

	/** What every face of [scene] shows of every layer of [skin], on the GPU. */
	private fun tiles(scene: Scene, skin: Skin): GlTexture {
		val worn =
			Worn(
				scene,
				skin.blockPixels,
				skin.layers.map {
					Laid(it.placement, it.pictures[0].width, it.pictures[0].height, it.pictures.size)
				},
			)

		val across = scene.width * Face.entries.size
		val deep = scene.depth * skin.layers.size.coerceAtLeast(1)

		return sent?.takeIf { it.first == worn }?.second
			?: GlTexture
				.solid(
					across,
					scene.height,
					deep,
					Kept.numbers,
					memory(across * scene.height * deep * TILE_NUMBERS * Short.SIZE_BYTES)
						.also { it.asShortBuffer().put(skin.tiles(scene)) },
				).also {
					sent?.second?.close()
					sent = worn to it
				}
	}

	private fun sheet(picture: Picture): Sheet =
		Sheet(picture, picture.width, picture.height) {
			memory(picture.argb.size * Int.SIZE_BYTES).also { it.asIntBuffer().put(picture.argb) }
		}

	/** The presences of [highlight], each as large as the picture of [layer] it is of. */
	private fun sheets(highlight: Highlight, layer: SkinLayer): List<Sheet> =
		highlight.presences.zip(layer.pictures) { presence, picture ->
			Sheet(presence, picture.width, picture.height) {
				memory(picture.width * picture.height).also { shares ->
					for (y in 0 until picture.height)
						for (x in 0 until picture.width)
							shares.put((presence.at(x, y).coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte())
					shares.flip()
				}
			}
		}

	/** Gives a program the camera (`view.glsl`). */
	private fun GlProgram.see(view: View) {
		this["eye"] = view.eye
		this["right"] = view.right
		this["up"] = view.up
		this["forward"] = view.forward
		this["tangent"] = view.tangentAcross to view.tangentUp
		this["range"] = view.near to view.far
	}

	/** The picture of [look]: its pixels as 0xFFRRGGBB, a row after another from the top. */
	fun paint(look: Look): IntArray {
		val view = look.view
		val skin =
			Skin(look.skin.blockPixels, look.skin.layers.take(room(look.scene, look.skin)))
		val highlight = look.highlight?.takeIf { it.layer in skin.layers.indices }
		val model = models.getOrPut(look.scene) { Model(look.scene) }
		val targets = targets(look.width, look.height)
		val tiles = tiles(look.scene, skin)
		val sheets = pictures.holding(skin.layers.flatMap { it.pictures }.map(::sheet))
		val lit = highlight?.let { sheets(it, skin.layers[it.layer]) }.orEmpty()
		val shares = presences.holding(lit)

		// What each pixel shows.
		glEnable(GL_CULL_FACE)
		glCullFace(GL_BACK)
		glEnable(GL_DEPTH_TEST)
		glDepthFunc(GL_LESS)
		glDepthMask(true)
		glClearColor(0f, 0f, 0f, 0f)
		targets.surfaces.use()
		glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
		surface.use { see(view) }
		model.faces.draw()

		// The sky's share at each pixel, by what is drawn near it; then filtered, wide and narrow.
		glDisable(GL_DEPTH_TEST)

		val (first, second) = targets.open

		first.use()
		occlusion.use {
			see(view)
			this["surfaces"] = targets.surfaces.picture
			this["occluders"] = occluders
			this["radius"] = Daylight.OCCLUSION_RADIUS
			vectors("spiral", 4, spiral)
			vectors("spiralShare", 2, spiralShare)
		}
		screen.draw(3)
		for ((spacing, from, into) in listOf(
			Triple(3, first, second),
			Triple(1, second, first),
		)) {
			into.use()
			filter.use {
				this["surfaces"] = targets.surfaces.picture
				this["occlusion"] = from.picture
				this["spacing"] = spacing
			}
			screen.draw(3)
		}

		// The faces again, coloured: against the depths already laid, so each pixel is lit once.
		glEnable(GL_DEPTH_TEST)
		glDepthFunc(GL_LEQUAL)
		glDepthMask(false)
		targets.lit.use()
		glClear(GL_COLOR_BUFFER_BIT)
		block.use {
			see(view)
			this["tiles"] = tiles
			this["pictures"] = sheets
			this["presences"] = shares
			this["occlusion"] = first.picture
			this["solids"] = model.solids
			this["layers"] = skin.layers.size
			this["blockPixels"] = skin.blockPixels
			this["litLayer"] = highlight?.layer ?: -1
			this["litPictures"] = lit.size
			this["sun"] = Daylight.sun
			this["sunWidth"] = Daylight.sunWidth
			this["shadowRays"] = Daylight.SHADOW_RAYS
		}
		model.faces.draw()

		// The picture at its own size, and back.
		glDisable(GL_DEPTH_TEST)
		targets.shown.use()
		resolve.use {
			this["drawn"] = targets.lit.picture
			this["scale"] = SCALE
		}
		screen.draw(3)

		return read(look.width, look.height)
	}

	/**
	 * The pixels of the target now drawn into, [width] by [height], as a picture has them: OpenGL's rows run from the
	 * bottom, a picture's from the top.
	 */
	private fun read(width: Int, height: Int): IntArray {
		val bytes = memory(width * height * Int.SIZE_BYTES)

		glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, bytes)

		return IntArray(width * height) { pixel ->
			val at = ((height - 1 - pixel / width) * width + pixel % width) * Int.SIZE_BYTES

			fun channel(offset: Int, shift: Int): Int =
				(bytes[at + offset].toInt() and 0xff) shl shift

			(0xff shl 24) or channel(0, 16) or channel(1, 8) or channel(2, 0)
		}
	}

	override fun close() {
		listOf(
			surface,
			block,
			occlusion,
			filter,
			resolve,
			screen,
			occluders,
			pictures,
			presences,
		).forEach(AutoCloseable::close)
		models.values.forEach(Model::close)
		models.clear()
		sent?.second?.close()
		sent = null
		targets?.close()
		targets = null
	}
}
