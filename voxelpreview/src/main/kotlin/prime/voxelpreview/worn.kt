package prime.voxelpreview

/*
 * What the blocks wear, as the preview is given it: pictures, the rule each layer of them is placed on the blocks
 * by, and how much of something is in each of a picture's texels. They are the preview's own, and plain: whatever
 * makes the pictures (a texture's editor, a game's files) gives them as these.
 *
 * The rules are a voxel engine's, and the engine and the preview must agree on them, so they are here once for both
 * ([WorldPosition]): an engine that places a layer another way draws something else than this shows.
 */

/** A picture: a row of 0xAARRGGBB pixels after another, alpha not multiplied in. */
class Picture(
	val width: Int,
	val height: Int,
	val argb: IntArray,
) {
	init {
		require(width > 0 && height > 0 && argb.size == width * height) {
			"no picture: $width by $height of ${argb.size} pixels"
		}
	}

	fun at(x: Int, y: Int): Int = argb[y * width + x]
}

/** Where the engine draws a layer. */
sealed interface Placement {
	/** Over a wrapping area of blocks, each block showing the part that matches where it is in the world. */
	data class Repeating(
		val blocksWide: Int = 4,
		val blocksHigh: Int = 4,
	) : Placement

	/**
	 * On single blocks, picked by a hash of where each is: a block has it with [chance], and then one of
	 * [versions].
	 */
	data class ByWorldPosition(
		val chance: Float = 0.25f,
		val versions: Int = 4,
	) : Placement
}

/** How much of something is in each texel of a picture [width] by [height]: a share for each, a row after another. */
class Presence(
	val width: Int,
	val height: Int,
	private val shares: FloatArray,
) {
	init {
		require(width > 0 && height > 0 && shares.size == width * height) {
			"no presence: $width by $height of ${shares.size} shares"
		}
	}

	/** The share at ([x], [y]); none, outside the picture. */
	fun at(x: Int, y: Int): Float =
		if (x in 0 until width && y in 0 until height)
			shares[y * width + x]
		else
			0f
}

/**
 * How the engine picks what a block shows, from where the block is: the engine's own hash of a voxel's position
 * (its `blockTextureHash`), and what is read from it.
 */
object WorldPosition {
	/** The engine's hash of the block at ([x], [y], [z]). */
	fun hash(x: Int, y: Int, z: Int): Int {
		var h = (x * -0x61c8864f) xor (y * -0x7a143589) xor (z * -0x3d4d51c3)

		h = (h xor (h ushr 15)) * 0x2c1b3c6d
		h = (h xor (h ushr 12)) * 0x297a2d39

		return h xor (h ushr 15)
	}

	/**
	 * Which version of a layer placed by [placement] the block at ([x], [y], [z]) shows; null where it shows none.
	 * [layer] is the layer's place among the texture's, so that two layers do not fall on the same blocks.
	 */
	fun version(
		placement: Placement.ByWorldPosition,
		layer: Int,
		x: Int,
		y: Int,
		z: Int,
	): Int? {
		val drawn = mixed(hash(x, y, z).toLong() * 31 + layer)
		val chance = ((drawn ushr 40).toFloat() + 0.5f) / (1 shl 24)

		return if (chance < placement.chance)
			Math.floorMod(drawn, placement.versions.coerceAtLeast(1).toLong()).toInt()
		else
			null
	}

	/** [value] with every bit of it in every bit of what is given (SplitMix64's last step). */
	fun mixed(value: Long): Long {
		var z = value + -0x61c8864680b583ebL

		z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
		z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L

		return z xor (z ushr 31)
	}
}
