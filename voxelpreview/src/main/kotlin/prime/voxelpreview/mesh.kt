package prime.voxelpreview

/*
 * A scene as triangles: a square for every face of a block that has no block in front of it, and nothing cleverer.
 * A scene is a few hundred blocks, so neighbouring squares are not joined into larger ones, and each corner says
 * everything about its square that the shaders ask, at the cost of saying it six times.
 *
 * A corner also carries what the engine works out at each pixel from the blocks about a face (its
 * `voxel_occlusion.glsl`): how much of the sky's light the three blocks that meet each of the face's corners leave
 * it. It depends on the scene alone, so it is worked out here, once, and the shader blends a face's four corners by
 * where on the face a pixel is, as the engine does.
 */

/** How a corner of the mesh is laid out, in floats: the shaders' inputs, in this order (see `block.vert.glsl`). */
internal object Corner {
	/** Where the corner is in the world. */
	const val POSITION = 3

	/** Where it is on its face's picture: 0 or 1 across, 0 or 1 down. */
	const val PICTURE = 2

	/** The block the face is of. */
	const val VOXEL = 3

	/** Which face of the block: [Face.ordinal]. */
	const val FACE = 1

	/** The sky's share at the face's four corners: top left, top right, bottom left, bottom right of its picture. */
	const val SKY = 4

	/** The sizes of a corner's parts, in order. */
	val parts: List<Int> = listOf(POSITION, PICTURE, VOXEL, FACE, SKY)

	/** How many floats a corner is. */
	val floats: Int = parts.sum()
}

/** What a block standing at a face's corner takes of the sky's light there (the engine's `VOXEL_OCCLUSION_DEPTH`). */
private const val OCCLUSION_DEPTH = 0.2f

/** A face's corners, as places on its picture (across, down), in the order a corner of the mesh lists their sky. */
private val CORNERS = listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1)

/** The two triangles of a face, as places on its picture: counter-clockwise to an eye that faces the face. */
private val TRIANGLES = listOf(0 to 0, 0 to 1, 1 to 1, 0 to 0, 1 to 1, 1 to 0)

/**
 * The share of the sky's light left to a face's corner by the three blocks that meet it in the layer the face looks
 * into: the two beside the face along its edges, there or not ([sideA], [sideB]), and the one off the corner
 * ([diagonal]). Two sides shut the corner in, whatever is off it. The engine's `voxelCornerSky`.
 */
internal fun cornerSky(sideA: Boolean, sideB: Boolean, diagonal: Boolean): Float {
	val standing =
		if (sideA && sideB)
			3
		else
			listOf(sideA, sideB, diagonal).count { it }

	return 1f - OCCLUSION_DEPTH * standing
}

/**
 * The sky's share at a corner of the [face] of the block at [voxel]: the corner [right] across the face's picture
 * and [below] down it.
 */
internal fun Scene.cornerSky(voxel: Cell, face: Face, right: Int, below: Int): Float {
	val front = voxel + face.normal
	val beside = face.across * (2 * right - 1)
	val under = face.down * (2 * below - 1)

	return cornerSky(
		solid(front + beside),
		solid(front + under),
		solid(front + beside + under),
	)
}

/** The faces of the block at [voxel] that are seen: those with no block in front of them. */
internal fun Scene.shown(voxel: Cell): List<Face> =
	Face.entries.filter {
		!solid(voxel + it.normal)
	}

/** [scene] as triangles: six corners for each face that is seen, each corner [Corner.floats] floats. */
internal fun mesh(scene: Scene): FloatArray =
	scene.blocks
		.flatMap { voxel ->
			scene.shown(voxel).flatMap { face ->
				val skies =
					CORNERS.map { (right, below) ->
						scene.cornerSky(voxel, face, right, below)
					}

				TRIANGLES.flatMap { (right, below) ->
					val corner = voxel + face.corner(right, below)

					listOf(
						corner.x,
						corner.y,
						corner.z,
						right,
						below,
						voxel.x,
						voxel.y,
						voxel.z,
						face.ordinal,
					).map(Int::toFloat) + skies
				}
			}
		}.toFloatArray()
