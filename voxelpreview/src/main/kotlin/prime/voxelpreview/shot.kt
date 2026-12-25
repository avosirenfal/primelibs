package prime.voxelpreview

import kotlin.math.abs
import kotlin.math.floor

/*
 * A picture of the scene, and what is under each pixel of it. The GPU draws no buffer of names to read that from: a
 * ray is cast through the pixel here, block by block through the scene, from the same eye the picture was drawn
 * from, and the texel is found by the rules the picture's faces were given ([Face], [SkinLayer.tile]). It is exact,
 * and costs nothing until a pixel is asked about.
 */

/**
 * Where a ray first meets a scene: the block, the face of it the ray came in by, and the point met, in the block's
 * unit cube.
 */
internal class Hit(
	val voxel: Cell,
	val face: Face,
	val at: Point,
)

/**
 * Where the ray [from] a point [toward] a direction first comes on a block's face from the open: null where it
 * meets none. It is walked a block at a time, each step across the nearest of the three planes ahead.
 */
internal fun Scene.hit(from: Point, toward: Point): Hit? {
	val size = intArrayOf(width, height, depth)
	// The stretch of the ray inside the scene's box, and the axis whose plane it came in by (none if it began inside).
	var enter = 0f
	var leave = Float.POSITIVE_INFINITY
	var crossed = -1

	for (axis in 0..2)
		if (toward[axis] == 0f) {
			if (from[axis] < 0f || from[axis] > size[axis])
				return null
		} else {
			val low = (0f - from[axis]) / toward[axis]
			val high = (size[axis] - from[axis]) / toward[axis]

			if (minOf(low, high) > enter) {
				enter = minOf(low, high)
				crossed = axis
			}
			leave = minOf(leave, maxOf(low, high))
		}
	if (enter > leave)
		return null

	val start = from + toward * enter
	val cell = IntArray(3) { floor(start[it]).toInt().coerceIn(0, size[it] - 1) }
	val step = IntArray(3) { if (toward[it] > 0f) 1 else -1 }
	// How far along the ray the next plane across each axis is, and how far apart its planes are.
	val next =
		FloatArray(3) {
			if (toward[it] == 0f)
				Float.POSITIVE_INFINITY
			else
				(cell[it] + (if (step[it] > 0) 1 else 0) - from[it]) / toward[it]
		}

	val apart =
		FloatArray(3) {
			if (toward[it] == 0f)
				Float.POSITIVE_INFINITY
			else
				1f / abs(toward[it])
		}
	var along = enter
	// Whether the ray was in the open before the block it is now in: only then is there a face between the two.
	var open = crossed >= 0

	while (true) {
		val voxel = Cell(cell[0], cell[1], cell[2])
		val solid = solid(voxel)

		if (solid && open)
			// The face that looks back along the ray's way across the plane it last crossed.
			return Hit(
				voxel,
				Face.entries[crossed * 2 + (if (step[crossed] < 0) 1 else 0)],
				from + toward * along - voxel.point,
			)
		open = !solid
		crossed = (0..2).minBy { next[it] }
		along = next[crossed]
		next[crossed] += apart[crossed]
		cell[crossed] += step[crossed]
		if (cell[crossed] !in 0 until size[crossed])
			return null
	}
}

/**
 * A rendered picture of the scene: [width] by [height] pixels, [argb] a row of opaque 0xFFRRGGBB after another, the
 * top row first.
 */
class Shot internal constructor(
	private val look: Look,
	val argb: IntArray,
) {
	/** How many pixels the picture is across. */
	val width: Int get() = look.width

	/** How many rows of pixels the picture has. */
	val height: Int get() = look.height

	private val view = look.view

	/**
	 * The texels under the pixel ([x], [y]) of the picture: one for each layer drawn on the block's face there, the
	 * bottom layer's first; none where the pixel shows the sky, or is not of the picture.
	 */
	fun texels(x: Int, y: Int): List<Texel> =
		if (x !in 0 until width || y !in 0 until height)
			emptyList()
		else
			look.scene
				.hit(view.eye, view.through(x + 0.5f, y + 0.5f))
				?.let { hit ->
					val (across, down) = hit.face.uv(hit.at)

					look.skin.texels(hit.face, hit.voxel, across, down)
				}.orEmpty()
}
