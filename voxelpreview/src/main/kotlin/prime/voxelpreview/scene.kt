package prime.voxelpreview

/*
 * The scenes a texture is tried on: small boxes of blocks, written here by hand. A scene is only which blocks are
 * there; every block wears the same texture, and how it is lit and seen is not the scene's to say.
 *
 * A scene is small on purpose (sixteen blocks a side at the most): the preview sends all of it to the GPU as it is,
 * its blocks as one small texture the shadow rays walk and its faces as one mesh, and nothing is culled or streamed.
 */

/** A small box of blocks, each there or not: [width] along x (east), [height] along y (up), [depth] along z (south). */
class Scene(
	val name: String,
	val width: Int,
	val height: Int,
	val depth: Int,
	cells: BooleanArray,
) {
	private val cells = cells.copyOf()

	init {
		require(width in 1..MAX_SIDE && height in 1..MAX_SIDE && depth in 1..MAX_SIDE) {
			"a scene is 1 to $MAX_SIDE blocks a side, not $width by $height by $depth"
		}
		require(cells.size == width * height * depth) {
			"a scene has a cell for each of its blocks"
		}
	}

	/** Whether there is a block at ([x], [y], [z]); there is none outside the box. */
	fun solid(x: Int, y: Int, z: Int): Boolean =
		x in 0 until width && y in 0 until height && z in 0 until depth &&
			cells[index(width, depth, x, y, z)]

	internal fun solid(at: Cell): Boolean = solid(at.x, at.y, at.z)

	/** The middle of the box: what a camera turns about. */
	internal val centre: Point get() = Point(width / 2f, height / 2f, depth / 2f)

	/** Every block there is, row by row from the lowest layer up. */
	internal val blocks: List<Cell>
		get() =
			(0 until height)
				.flatMap { y ->
					(0 until depth).flatMap { z -> (0 until width).map { x -> Cell(x, y, z) } }
				}.filter(::solid)

	companion object {
		/** The most blocks a scene has along a side. */
		const val MAX_SIDE = 16

		private fun index(
			width: Int,
			depth: Int,
			x: Int,
			y: Int,
			z: Int,
		): Int = (y * depth + z) * width + x

		/** A scene [width] by [height] by [depth], empty but for what [build] puts in it. */
		internal fun built(
			name: String,
			width: Int,
			height: Int,
			depth: Int,
			build: Blocks.() -> Unit,
		): Scene {
			val cells = BooleanArray(width * height * depth)
			val blocks =
				Blocks { x, y, z, solid ->
					for (cy in y)
						for (cz in z)
							for (cx in x)
								cells[index(width, depth, cx, cy, cz)] = solid
				}

			blocks.build()

			return Scene(name, width, height, depth, cells)
		}
	}
}

/** What a scene is written with: boxes of blocks put in and taken out, in order. */
internal class Blocks(
	private val put: (x: IntRange, y: IntRange, z: IntRange, solid: Boolean) -> Unit,
) {
	/** Blocks everywhere in the box of [x], [y] and [z]. */
	fun fill(x: IntRange, y: IntRange, z: IntRange) = put(x, y, z, true)

	/** No blocks anywhere in the box of [x], [y] and [z]. */
	fun clear(x: IntRange, y: IntRange, z: IntRange) = put(x, y, z, false)
}

private fun at(value: Int): IntRange = value..value

/** The scenes there are. */
object Scenes {
	/**
	 * A corner of a courtyard, seen from its open side: a floor with a sunken square in it, two walls that meet at
	 * the back, a window in one and a canopy standing out from it, stairs up along the other, a pillar standing
	 * free and a few loose blocks. So a texture is seen on tops and on sides, in the sun and out of it, with shadows
	 * cast across it and corners for the ambient light to be shut out of.
	 */
	val Diorama: Scene =
		Scene.built("Diorama", width = 14, height = 7, depth = 14) {
			val ground = 2
			val wallTop = 6

			// The floor, two blocks deep, and a square let into it.
			fill(0..13, 0 until ground, 0..13)
			clear(8..10, at(ground - 1), 8..10)

			// The wall at the back on the left, lower toward the front, and the one at the back on the right, lower
			// toward its end, with a window through it.
			fill(at(0), ground..wallTop, 0..8)
			fill(at(0), ground..ground + 1, 9..12)
			fill(0..10, ground..wallTop, at(0))
			fill(11..13, ground..ground + 1, at(0))
			clear(3..4, 4..5, at(0))

			// A canopy standing out from the right wall, near its top.
			fill(6..9, at(wallTop - 1), 1..2)

			// Stairs up along the left wall, toward the corner.
			for (step in 0..3)
				fill(1..2, ground..ground + step, at(7 - step))
			fill(1..2, ground..ground + 3, 1..3)

			// A pillar standing free, and loose blocks.
			fill(at(10), ground..wallTop, at(5))
			fill(at(5), at(ground), at(10))
			fill(at(6), ground..ground + 1, at(11))
			fill(at(12), at(ground), at(11))
		}

	/** Every scene, in the order they are offered. */
	val all: List<Scene> = listOf(Diorama)
}
