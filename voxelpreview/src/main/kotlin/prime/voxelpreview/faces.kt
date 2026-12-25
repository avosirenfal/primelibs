package prime.voxelpreview

import kotlin.math.sqrt

/*
 * The six faces of a block and how a picture lies on each, said once: the mesh is built from this table, the texel
 * under a pixel is found with it, and the shader is given what was worked out from it and has no rule of its own.
 *
 * The rules are the engine's (its `block_textures.glsl`: `blockFaceUv`, `blockFaceAcross`, `blockFaceDown`). A side's
 * picture stands upright and reads left to right to an eye facing the side; a top's left edge is toward -x and its
 * upper edge toward -z, north up as a map lies; a bottom is the top seen from below. A face is told here by three
 * steps, and everything else follows from them: where the picture's top left corner is, where a point of the face is
 * on the picture, and which block of a picture that repeats a block shows.
 */

/** A whole step or place in the world, in blocks: x toward the east, y up, z toward the south. */
internal data class Cell(
	val x: Int,
	val y: Int,
	val z: Int,
) {
	operator fun plus(other: Cell): Cell = Cell(x + other.x, y + other.y, z + other.z)

	operator fun minus(other: Cell): Cell = Cell(x - other.x, y - other.y, z - other.z)

	operator fun times(by: Int): Cell = Cell(x * by, y * by, z * by)

	infix fun dot(other: Cell): Int = x * other.x + y * other.y + z * other.z

	/** This as a point: a block's low corner. */
	val point: Point get() = Point(x.toFloat(), y.toFloat(), z.toFloat())
}

/** A point or a direction in the world, in blocks. */
internal data class Point(
	val x: Float,
	val y: Float,
	val z: Float,
) {
	operator fun plus(other: Point): Point = Point(x + other.x, y + other.y, z + other.z)

	operator fun minus(other: Point): Point = Point(x - other.x, y - other.y, z - other.z)

	operator fun times(by: Float): Point = Point(x * by, y * by, z * by)

	infix fun dot(other: Point): Float = x * other.x + y * other.y + z * other.z

	infix fun cross(other: Point): Point =
		Point(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x)

	/** This direction, one long. */
	val unit: Point get() = this * (1f / sqrt(this dot this))

	/** The component along the axis [axis]: 0 for x, 1 for y, 2 for z. */
	operator fun get(axis: Int): Float =
		when (axis) {
			0 -> x
			1 -> y
			else -> z
		}
}

/**
 * One of a block's faces, in the engine's order (the axis twice, and one more for the side that looks along it).
 * [normal] is the way it looks; [across] is the step to the block on the right as the face's picture lies, and
 * [down] the step to the one below.
 */
internal enum class Face(
	val normal: Cell,
	val across: Cell,
	val down: Cell,
) {
	West(Cell(-1, 0, 0), across = Cell(0, 0, 1), down = Cell(0, -1, 0)),
	East(Cell(1, 0, 0), across = Cell(0, 0, -1), down = Cell(0, -1, 0)),
	Bottom(Cell(0, -1, 0), across = Cell(1, 0, 0), down = Cell(0, 0, -1)),
	Top(Cell(0, 1, 0), across = Cell(1, 0, 0), down = Cell(0, 0, 1)),
	North(Cell(0, 0, -1), across = Cell(-1, 0, 0), down = Cell(0, -1, 0)),
	South(Cell(0, 0, 1), across = Cell(1, 0, 0), down = Cell(0, -1, 0)),
	;

	/** The axis the face looks along: 0 for x, 1 for y, 2 for z. */
	val axis: Int get() = ordinal / 2

	/** Whether it looks toward the greater end of its axis. */
	val positive: Boolean get() = ordinal % 2 == 1

	/** The corner of a block (of its unit cube) the picture's top left lies on. */
	val origin: Cell =
		Cell(
			farEnd(normal.x, across.x, down.x),
			farEnd(normal.y, across.y, down.y),
			farEnd(normal.z, across.z, down.z),
		)

	/**
	 * The corner of a block that is [right] across the face's picture and [below] down it: (0, 0) the picture's top
	 * left, (1, 1) its bottom right.
	 */
	fun corner(right: Int, below: Int): Cell = origin + across * right + down * below

	/** Where on the face's picture the point [at] of a block's unit cube is: across and down it, each 0 to 1. */
	fun uv(at: Point): Pair<Float, Float> =
		(at - origin.point).let {
			(it dot across.point) to
				(it dot down.point)
		}

	/**
	 * The block of a picture [columns] by [rows] blocks, repeated over the world, that the block at [voxel] shows:
	 * its column and its row, counted from the picture's top left.
	 */
	fun part(voxel: Cell, columns: Int, rows: Int): Pair<Int, Int> =
		Math.floorMod(voxel dot across, columns) to Math.floorMod(voxel dot down, rows)
}

/**
 * Along one axis, the end of the unit cube a face's picture has its top left at: the far end where the face looks
 * that way, or where the picture runs back along the axis.
 */
private fun farEnd(normal: Int, across: Int, down: Int): Int =
	if (normal > 0 || across < 0 || down < 0)
		1
	else
		0
