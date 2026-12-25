package prime.voxelpreview


/*
 * What a picture of the scene is made from: the scene, the camera, what the blocks wear and what is lit up on them.
 * All of it values, so a picture is a function of its [Look] and the same look is the same picture.
 *
 * Which part of which picture a block's face shows is decided here, once ([SkinLayer.tile]): the GPU is sent the
 * answer for every face of every block, and the texel under a pixel is found from the same answer.
 */

/**
 * One of the texture's layers as the blocks wear it: the rule the engine places it by, and its pictures. A repeating
 * layer has one picture, as many blocks wide and high as it repeats over; a layer placed by position has one for
 * each of its versions, each a block.
 */
class SkinLayer(
	val placement: Placement,
	val pictures: List<Picture>,
) {
	init {
		require(pictures.isNotEmpty()) { "a layer the blocks wear has a picture" }
	}

	/**
	 * What the [face] of the block at [voxel] shows of this layer, the layer [index] of a texture whose blocks are
	 * [blockPixels] pixels a side; null where the block has none of it.
	 */
	internal fun tile(index: Int, blockPixels: Int, face: Face, voxel: Cell): Tile? =
		when (placement) {
			is Placement.Repeating ->
				pictures.first().let { picture ->
					val (column, row) =
						face.part(
							voxel,
							picture.width / blockPixels,
							picture.height / blockPixels,
						)

					Tile(0, column, row)
				}
			is Placement.ByWorldPosition ->
				WorldPosition
					.version(placement, index, voxel.x, voxel.y, voxel.z)
					?.let { Tile(it.coerceAtMost(pictures.lastIndex), 0, 0) }
		}
}

/** The part of a layer a block's face shows: which of the layer's pictures, and which block of that picture. */
internal data class Tile(
	val version: Int,
	val column: Int,
	val row: Int,
)

/**
 * What the blocks wear: every layer, the bottom one first, each laid over the ones before it where it is not
 * clear. [blockPixels] is how many pixels of a picture a block's face is across.
 */
class Skin(
	val blockPixels: Int,
	val layers: List<SkinLayer>,
) {
	init {
		require(blockPixels > 0) { "a block's face is at least a pixel across" }
		for (picture in layers.flatMap { it.pictures })
			require(
				picture.width >= blockPixels &&
					picture.height >= blockPixels &&
					picture.width % blockPixels == 0 &&
					picture.height % blockPixels == 0,
			) {
				"a ${picture.width} by ${picture.height} picture is not whole blocks of $blockPixels pixels"
			}
	}

	/**
	 * The texels at the point ([across], [down]) of the [face] of the block at [voxel], each 0 to 1 over the face
	 * as its picture lies: one for each layer the block has, the bottom layer's first.
	 */
	internal fun texels(face: Face, voxel: Cell, across: Float, down: Float): List<Texel> {
		fun within(share: Float): Int =
			(share * blockPixels).toInt().coerceIn(
				0,
				blockPixels - 1,
			)

		return layers.mapIndexedNotNull { index, layer ->
			layer.tile(index, blockPixels, face, voxel)?.let { tile ->
				Texel(
					index,
					tile.version,
					tile.column * blockPixels + within(across),
					tile.row * blockPixels + within(down),
				)
			}
		}
	}
}

/**
 * What every face of every block of [scene] shows of every layer, as the GPU is sent it: four numbers for the face
 * `f` of the block at (x, y, z) and the layer `l`, at the place (x + f * the scene's width, y, z + l * the scene's
 * depth) of a box of such places, x within y within z. They are the column and the row of the block of the picture
 * shown, the picture's place among all the skin's pictures (every layer's, in order), and one more than its place
 * among its own layer's; all nought where the block has none of the layer, or the face is not seen.
 */
internal fun Skin.tiles(scene: Scene): ShortArray {
	val across = scene.width * Face.entries.size
	val tiles = ShortArray(across * scene.height * scene.depth * layers.size * TILE_NUMBERS)
	val firsts = layers.runningFold(0) { before, layer -> before + layer.pictures.size }

	layers.forEachIndexed { index, layer ->
		for (voxel in scene.blocks)
			for (face in scene.shown(voxel))
				layer.tile(index, blockPixels, face, voxel)?.let { tile ->
					val place =
						((voxel.z + index * scene.depth) * scene.height + voxel.y) * across +
							voxel.x + face.ordinal * scene.width

					listOf(tile.column, tile.row, firsts[index] + tile.version, tile.version + 1)
						.forEachIndexed { number, value ->
							tiles[place * TILE_NUMBERS + number] =
								value.toShort()
						}
				}
	}

	return tiles
}

/** How many numbers say what a face shows of a layer ([tiles]). */
internal const val TILE_NUMBERS = 4

/**
 * A layer's texels to show lit up (an item highlighted everywhere it appears): for each of the layer's pictures, in
 * their order, how much of the item is in each texel. Where there are fewer [presences] than pictures, the pictures
 * past them have none of the item.
 */
class Highlight(
	val layer: Int,
	val presences: List<Presence>,
)

/** Everything one picture of the scene depends on; [width] and [height] are the picture's, in pixels. */
class Look(
	val scene: Scene,
	val camera: Camera,
	val skin: Skin,
	val highlight: Highlight?,
	val width: Int,
	val height: Int,
) {
	init {
		require(width > 0 && height > 0) { "a picture has pixels" }
	}

	internal val view: View get() = View.of(camera, scene, width, height)
}

/**
 * A texel of a layer's picture: which [layer], which of its pictures (the [version]; 0 for a repeating layer), and
 * where in it, from its top left.
 */
data class Texel(
	val layer: Int,
	val version: Int,
	val x: Int,
	val y: Int,
)
