package prime.voxelpreview

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.sdl.SDLInit.SDL_INIT_VIDEO
import org.lwjgl.sdl.SDLInit.SDL_Init
import org.lwjgl.sdl.SDLInit.SDL_Quit
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_MAJOR_VERSION
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_PROFILE_MASK
import org.lwjgl.sdl.SDLVideo.SDL_GL_GetAttribute
import org.lwjgl.sdl.SDLVideo.SDL_GL_GetCurrentContext
import org.lwjgl.system.MemoryStack

/**
 * What holds of the preview without a GPU (the faces' rules, the mesh, the camera, what is under a pixel), and, on a
 * display, of a picture it drew: `xvfb-run -a ./gradlew :voxelpreview:test -Pvoxelpreview.display -Pvoxelpreview.pictures=DIR`.
 */
class PreviewTest {
	private val block = 32

	/** A picture [blocksWide] by [blocksHigh] blocks, each texel a colour of its own. */
	private fun picture(blocksWide: Int = 1, blocksHigh: Int = 1): Picture =
		Picture(
			blocksWide * block,
			blocksHigh * block,
			IntArray(blocksWide * blocksHigh * block * block) { -0x1000000 or it },
		)

	private val scattered = Placement.ByWorldPosition(chance = 0.4f, versions = 3)
	private val skin =
		Skin(
			block,
			listOf(
				SkinLayer(Placement.Repeating(4, 2), listOf(picture(4, 2))),
				SkinLayer(scattered, List(3) { picture() }),
			),
		)

	/**
	 * A skin to tell a face's picture by: one pale picture three blocks by two, each block with an F in a colour of
	 * its own (upright and unmirrored only if the picture is), a dark line along its top and a darker left edge.
	 */
	private fun lettered(): Skin {
		val glyph = listOf("####", "#...", "###.", "#...", "#...")
		val colours = listOf(0xc0392b, 0x27ae60, 0x2980b9, 0x8e44ad, 0xd35400, 0x16a085)

		val picture =
			Picture(
				3 * block,
				2 * block,
				IntArray(6 * block * block) { texel ->
					val x = texel % (3 * block)
					val y = texel / (3 * block)
					val (u, v) = x % block to y % block
					val inGlyph =
						glyph.getOrNull((v - 6) / 4)?.getOrNull((u - 8) / 4) == '#' && v >= 6 && u >= 8

					-0x1000000 or
						when {
							inGlyph -> colours[y / block * 3 + x / block]
							v < 2 -> 0x404040
							u < 2 -> 0x707070
							else -> 0xe8e4da
						}
				},
			)

		return Skin(block, listOf(SkinLayer(Placement.Repeating(3, 2), listOf(picture))))
	}

	/** The six colours that have each channel all or not at all, and are neither black nor white. */
	private val pure = listOf(0xff0000, 0x00ff00, 0x0000ff, 0xffff00, 0x00ffff, 0xff00ff)

	/** Which channels a colour has: those more than half its strongest. Light dims a colour and does not change this. */
	private fun channels(colour: Int): Int =
		listOf(red(colour), green(colour), blue(colour)).let { all ->
			all.withIndex().filter { it.value * 2 > all.max() }.sumOf { 1 shl it.index }
		}

	/**
	 * A skin to tell a texel by: every quarter of every block of every picture in one of [pure], no two quarters of
	 * a block alike and no two blocks side by side alike. A repeating layer, and over it on some blocks an opaque
	 * one placed by position.
	 */
	private fun quartered(): Skin {
		fun picture(blocksWide: Int, blocksHigh: Int, salt: Int): Picture =
			Picture(
				blocksWide * block,
				blocksHigh * block,
				IntArray(blocksWide * blocksHigh * block * block) { texel ->
					val x = texel % (blocksWide * block)
					val y = texel / (blocksWide * block)
					val quarter = x % block / (block / 2) + 2 * (y % block / (block / 2))

					-0x1000000 or pure[(quarter + 3 * (x / block) + 5 * (y / block) + salt) % pure.size]
				},
			)

		return Skin(
			block,
			listOf(
				SkinLayer(Placement.Repeating(4, 2), listOf(picture(4, 2, 0))),
				SkinLayer(scattered, List(3) { picture(1, 1, it + 1) }),
			),
		)
	}

	private fun look(
		width: Int = 768,
		height: Int = 640,
		highlight: Highlight? = null,
		skin: Skin = this.skin,
		camera: Camera = Camera.Default,
	): Look = Look(Scenes.Diorama, camera, skin, highlight, width, height)

	private fun assertSame(expected: Point, actual: Point, what: String) =
		assertTrue(
			(0..2).all {
				abs(expected[it] - actual[it]) < 1e-6f
			},
			"$what: $actual is not $expected",
		)

	private fun single(): Scene = Scene("one", 1, 1, 1, booleanArrayOf(true))

	// ---- The engine's rules, written out as its shader has them, for the table to be held to

	private fun engineUv(axis: Int, positive: Boolean, at: Point): Pair<Float, Float> {
		val back = Point(1f, 1f, 1f) - at

		return when (axis) {
			1 -> at.x to (if (positive) at.z else back.z)
			0 -> (if (positive) back.z else at.z) to back.y
			else -> (if (positive) at.x else back.x) to back.y
		}
	}

	private fun engineNormal(axis: Int, positive: Boolean): Cell =
		(if (positive) 1 else -1).let {
			Cell(
				if (axis ==
					0
				) it else 0,
				if (axis == 1) it else 0,
				if (axis == 2) it else 0,
			)
		}

	private fun engineAcross(axis: Int, positive: Boolean): Cell =
		if (axis == 0)
			Cell(0, 0, if (positive) -1 else 1)
		else
			Cell(if (axis == 2 && !positive) -1 else 1, 0, 0)

	private fun engineDown(axis: Int, positive: Boolean): Cell =
		if (axis == 1)
			Cell(0, 0, if (positive) 1 else -1)
		else
			Cell(0, -1, 0)

	@Test
	fun `a face's picture lies as the engine lays it`() {
		val points =
			listOf(
				Point(0.1f, 0.2f, 0.7f),
				Point(0.9f, 0.5f, 0.3f),
				Point(0f, 0f, 0f),
				Point(1f, 1f, 1f),
			)

		for (face in Face.entries) {
			assertEquals(engineNormal(face.axis, face.positive), face.normal, "$face looks")
			assertEquals(engineAcross(face.axis, face.positive), face.across, "$face across")
			assertEquals(engineDown(face.axis, face.positive), face.down, "$face down")
			for (at in points) {
				val (u, v) = face.uv(at)
				val (eu, ev) = engineUv(face.axis, face.positive, at)

				assertEquals(eu, u, 1e-6f, "$face across at $at")
				assertEquals(ev, v, 1e-6f, "$face down at $at")
			}
		}
	}

	@Test
	fun `no face's picture is mirrored`() {
		// To an eye facing a face, the picture's right crossed with its down points away, into the face.
		for (face in Face.entries)
			assertSame(face.normal.point * -1f, face.across.point cross face.down.point, "$face")
	}

	@Test
	fun `a repeating picture's blocks are counted as the engine counts them`() {
		for (face in Face.entries)
			for (voxel in listOf(Cell(0, 0, 0), Cell(5, 3, 9), Cell(-3, 7, -8), Cell(13, -2, 4))) {
				val (column, row) = face.part(voxel, 4, 3)
				val index =
					Math.floorMod(voxel dot engineDown(face.axis, face.positive), 3) * 4 +
						Math.floorMod(voxel dot engineAcross(face.axis, face.positive), 4)

				assertEquals(index, row * 4 + column, "$face at $voxel")
			}
	}

	// ---- The mesh

	@Test
	fun `a block alone is six squares and two side by side are ten`() {
		val corners = 6 * Corner.floats

		assertEquals(6 * corners, mesh(single()).size)
		assertEquals(10 * corners, mesh(Scene("two", 2, 1, 1, booleanArrayOf(true, true))).size)
		assertEquals(0, mesh(Scene("none", 2, 2, 2, BooleanArray(8))).size)
	}

	@Test
	fun `every triangle faces the way its face looks`() {
		val corners = mesh(Scenes.Diorama).toList().chunked(Corner.floats)

		assertTrue(corners.isNotEmpty())
		for ((a, b, c) in corners.chunked(3)) {
			fun point(corner: List<Float>) = Point(corner[0], corner[1], corner[2])

			val face = Face.entries[a[Corner.POSITION + Corner.PICTURE + Corner.VOXEL].toInt()]

			// Counter-clockwise to an eye that faces it: its edges' cross is its normal.
			assertSame(
				face.normal.point,
				(point(b) - point(a)) cross (point(c) - point(a)),
				"$face",
			)
		}
	}

	@Test
	fun `a corner is darkened by the blocks that meet it`() {
		assertEquals(1f, cornerSky(sideA = false, sideB = false, diagonal = false))
		assertEquals(0.8f, cornerSky(sideA = true, sideB = false, diagonal = false))
		assertEquals(0.8f, cornerSky(sideA = false, sideB = false, diagonal = true))
		assertEquals(0.6f, cornerSky(sideA = false, sideB = true, diagonal = true), 1e-6f)
		assertEquals(0.4f, cornerSky(sideA = true, sideB = true, diagonal = false), 1e-6f)
		assertEquals(0.4f, cornerSky(sideA = true, sideB = true, diagonal = true), 1e-6f)

		// A floor block at the foot of a wall to its east: dark along the wall, open a block out.
		val scene =
			Scene.built("foot", 2, 2, 1) {
				fill(0..1, 0..0, 0..0)
				fill(1..1, 1..1, 0..0)
			}

		val floor = Cell(0, 0, 0)

		assertEquals(0.8f, scene.cornerSky(floor, Face.Top, right = 1, below = 0))
		assertEquals(1f, scene.cornerSky(floor, Face.Top, right = 0, below = 0))
	}

	// ---- The camera

	@Test
	fun `the default camera has the whole diorama in a picture of any shape`() {
		val scene = Scenes.Diorama
		val corners =
			scene.blocks
				.flatMap { voxel ->
					(0..7).map { corner -> voxel + Cell(corner and 1, corner shr 1 and 1, corner shr 2) }
				}.distinct()

		for ((width, height) in listOf(
			768 to 640,
			750 to 773,
			600 to 800,
			1200 to 500,
			320 to 320,
		)) {
			val view = look(width, height).view
			val seen = corners.map { assertNotNull(view.seen(it.point)) }
			val margin = minOf(width, height) / 64f

			assertTrue(
				seen.all { (x, y) ->
					x in margin..(width - margin) && y in margin..(height - margin)
				},
				"it is cut off in a picture $width by $height",
			)
			// And it fills the picture one way or the other: little is left empty at both sides, or above and below.
			assertTrue(
				seen.maxOf { it.first } - seen.minOf { it.first } > width * 0.8f ||
					seen.maxOf { it.second } - seen.minOf { it.second } > height * 0.8f,
				"it is too far off in a picture $width by $height",
			)
		}

		// In the shape the field of view is said for, it is the angle up the picture; in a narrower one, the same
		// angle across as that shape has.
		assertEquals(look(768, 640).view.tangentUp, look(1200, 500).view.tangentUp)
		assertEquals(look(768, 640).view.tangentAcross, look(600, 800).view.tangentAcross)
	}

	@Test
	fun `a ray through a pixel is seen at that pixel, and the middle one meets the scene`() {
		val view = look().view

		for ((x, y) in listOf(0.5f to 0.5f, 384f to 320f, 700.5f to 17.5f)) {
			val (sx, sy) = assertNotNull(view.seen(view.eye + view.through(x, y) * 20f))

			assertEquals(x, sx, 1e-2f)
			assertEquals(y, sy, 1e-2f)
		}

		val hit = assertNotNull(Scenes.Diorama.hit(view.eye, view.through(384f, 320f)))

		assertTrue(Scenes.Diorama.solid(hit.voxel))
		assertTrue(
			!Scenes.Diorama.solid(hit.voxel + hit.face.normal),
			"the face met has a block in front of it",
		)
		// The camera looks down from the south-east: it sees tops, east sides and south sides, and no others.
		assertTrue(hit.face in listOf(Face.Top, Face.East, Face.South))
	}

	@Test
	fun `a ray from inside a block meets the next face it comes on from the open`() {
		val scene = Scene("row", 4, 1, 1, booleanArrayOf(true, false, true, true))
		val hit = assertNotNull(scene.hit(Point(0.5f, 0.5f, 0.5f), Point(1f, 0f, 0f)))

		assertEquals(Cell(2, 0, 0), hit.voxel)
		assertEquals(Face.West, hit.face)
		assertNull(scene.hit(Point(3.5f, 0.5f, 0.5f), Point(1f, 0f, 0f)))
		assertNull(scene.hit(Point(-1f, 5f, 0.5f), Point(1f, 0f, 0f)))
	}

	// ---- What is under a pixel

	@Test
	fun `the texels under a pixel are those of the face there, by the layers' own rules`() {
		val look = look()
		val shot = Shot(look, IntArray(look.width * look.height))
		val view = look.view

		assertEquals(emptyList(), shot.texels(0, 0), "the sky has no texels")
		assertEquals(emptyList(), shot.texels(-1, 5))
		assertEquals(emptyList(), shot.texels(5, look.height))
		assertTrue(
			shot.texels(384, 320).isNotEmpty(),
			"the middle of the picture shows a block",
		)

		var withBoth = 0
		var withOne = 0

		for (y in 0 until look.height step 7)
			for (x in 0 until look.width step 7) {
				val texels = shot.texels(x, y)
				val hit = look.scene.hit(view.eye, view.through(x + 0.5f, y + 0.5f))

				if (hit == null) {
					assertEquals(emptyList(), texels)
				} else {
					val version =
						WorldPosition.version(
							scattered,
							1,
							hit.voxel.x,
							hit.voxel.y,
							hit.voxel.z,
						)

					val (column, row) = hit.face.part(hit.voxel, 4, 2)
					val below = texels.first()

					// Every block has the repeating layer: the block of the picture its place falls on.
					assertEquals(0, below.layer)
					assertEquals(0, below.version)
					assertEquals(column, below.x / block)
					assertEquals(row, below.y / block)
					// And the scattered one where the engine's hash puts it, in the version it picks, at the same
					// place within the block.
					assertEquals(if (version == null) 1 else 2, texels.size)
					if (version == null) {
						withOne++
					} else {
						withBoth++
						assertEquals(Texel(1, version, below.x % block, below.y % block), texels[1])
					}
				}
			}
		assertTrue(
			withOne > 100 && withBoth > 100,
			"the picture shows blocks with the scattered layer and without",
		)
	}

	@Test
	fun `the GPU is told of each face what is found under a pixel of it`() {
		val scene = Scenes.Diorama
		val tiles = skin.tiles(scene)
		val across = scene.width * 6

		fun numbers(layer: Int, face: Face, voxel: Cell): List<Int> =
			(
				((voxel.z + layer * scene.depth) * scene.height + voxel.y) * across + voxel.x +
					face.ordinal * scene.width
			).let { place -> List(TILE_NUMBERS) { tiles[place * TILE_NUMBERS + it].toInt() } }

		assertEquals(across * scene.height * scene.depth * 2 * TILE_NUMBERS, tiles.size)
		for (voxel in scene.blocks)
			for (face in scene.shown(voxel)) {
				val texels = skin.texels(face, voxel, 0.5f, 0.5f).associateBy { it.layer }

				for (layer in skin.layers.indices) {
					val (column, row, sheet, version) = numbers(layer, face, voxel)
					val texel = texels[layer]

					if (texel == null) {
						assertEquals(listOf(0, 0, 0, 0), listOf(column, row, sheet, version))
					} else {
						assertEquals(texel.x / block, column)
						assertEquals(texel.y / block, row)
						assertEquals(texel.version + 1, version)
						// The pictures of every layer, in order: the repeating layer's one, then the three versions.
						assertEquals(
							skin.layers.take(layer).sumOf { it.pictures.size } + texel.version,
							sheet,
						)
					}
				}
			}
	}

	@Test
	fun `a skin's pictures are whole blocks`() {
		val odd = Picture(40, 32, IntArray(40 * 32))

		assertTrue(
			runCatching {
				Skin(block, listOf(SkinLayer(Placement.Repeating(1, 1), listOf(odd))))
			}.isFailure,
		)
		assertTrue(runCatching { SkinLayer(Placement.Repeating(1, 1), emptyList()) }.isFailure)
	}

	@Test
	fun `every shader is found, with what it includes`() {
		val shaders =
			listOf(
				"block.vert",
				"screen.vert",
				"surface.frag",
				"block.frag",
				"cortao.frag",
				"cortao_filter.frag",
				"resolve.frag",
			)

		for (name in shaders.map { "$it.glsl" }) {
			val source = Shaders.source(name)

			assertTrue(source.startsWith("#version 330 core"), name)
			assertTrue("#include" !in source, name)
			assertEquals(1, Regex("void main\\(").findAll(source).count(), name)
		}
	}

	@Test
	fun `the occluders' table covers every direction and width and stops every ray`() {
		val entries = CortaoOccluders.entries

		assertEquals(
			CortaoOccluders.DIRECTIONS * CortaoOccluders.DIRECTIONS * CortaoOccluders.RADII,
			entries.size,
		)

		// The narrowest discs between them stop every ray, each from the place nearest it; the widest disc
		// overhead stops most of them at once.
		val narrowest = entries.take(CortaoOccluders.DIRECTIONS * CortaoOccluders.DIRECTIONS)

		assertEquals(
			0xffff,
			narrowest.fold(0) { all, entry -> all or (entry.toInt() and 0xffff) },
		)
		assertTrue(narrowest.all { (it.toInt() and 0xffff).countOneBits() <= 2 })
		assertTrue(
			entries.takeLast(narrowest.size).maxOf {
				(it.toInt() and 0xffff).countOneBits()
			} >= 12,
		)
		assertEquals(CortaoSpiral.SAMPLES, CortaoSpiral.samples.size)
		assertEquals(
			1f,
			CortaoSpiral.samples
				.sumOf {
					(it.weight * it.weight).toDouble()
				}.toFloat(),
			1e-4f,
		)
	}

	// ---- A picture, drawn

	private fun red(colour: Int) = colour shr 16 and 0xff

	private fun green(colour: Int) = colour shr 8 and 0xff

	private fun blue(colour: Int) = colour and 0xff

	private fun brightness(colour: Int): Double =
		0.2126 * red(colour) + 0.7152 * green(colour) + 0.0722 * blue(colour)

	private fun attribute(name: Int): Int? =
		MemoryStack.stackPush().use { stack ->
			val value = stack.mallocInt(1)

			if (SDL_GL_GetAttribute(name, value))
				value[0]
			else
				null
		}

	private fun Shot.at(x: Int, y: Int): Int = argb[y * width + x]

	/** The pixels of a picture that are looked at: every third, each way, clear of its edge. */
	private fun Shot.tried(): List<Pair<Int, Int>> =
		(2 until height - 2 step 3).flatMap { y ->
			(2 until width - 2 step 3).map { x -> x to y }
		}

	/**
	 * A pixel and the eight about it, two pixels off. Where what is found under all nine is one thing, the pixel is
	 * well inside it, and shows that and nothing averaged in from beside it.
	 */
	private val about =
		listOf(0, -2, 2).flatMap { dy ->
			listOf(0, -2, 2).map { dx ->
				dx to
					dy
			}
		}

	/**
	 * The sky is where no block is found, in the sky's colour; and a top the sun's beam does not reach is darker
	 * than one it does.
	 */
	private fun assertSkyAndShadows(look: Look, shot: Shot) {
		val view = look.view
		val sunlit = ArrayList<Double>()
		val shadowed = ArrayList<Double>()

		assertEquals(emptyList(), shot.texels(2, 2))
		assertTrue(shot.texels(shot.width / 2, shot.height / 2).isNotEmpty())
		for ((x, y) in shot.tried()) {
			val colour = shot.at(x, y)

			val hits =
				about.map { (dx, dy) ->
					look.scene.hit(
						view.eye,
						view.through(
							x + dx + 0.5f,
							y + dy + 0.5f,
						),
					)
				}

			val hit = hits[0]

			if (hits.all { it == null }) {
				// The sky's colour, paler or deeper by where up the picture it is.
				val off = listOf(red(colour) - 0x98, green(colour) - 0xbd, blue(colour) - 0xcd)

				assertTrue(off.all { abs(it) < 18 }, "the sky at $x, $y is ${"%08x".format(colour)}")
			} else if (hit != null &&
				hits.all { it?.face == Face.Top && it.voxel.y == hit.voxel.y }
			) {
				// A top: in the sun's beam or out of it, by a ray toward the sun.
				val point = hit.voxel.point + hit.at + Point(0f, 1e-3f, 0f)

				val inBeam = look.scene.hit(point, Daylight.sun) == null

				(if (inBeam) sunlit else shadowed) += brightness(colour)
			}
		}
		assertTrue(
			sunlit.size > 500 && shadowed.size > 500,
			"the picture shows tops in the sun (${sunlit.size}) and out of it (${shadowed.size})",
		)
		assertTrue(
			shadowed.average() < 0.7 * sunlit.average(),
			"tops in shadow (${shadowed.average()}) are darker than tops in the sun (${sunlit.average()})",
		)
	}

	/**
	 * What a pixel shows is the texel found under it: its picture, the block of it, and the right way round. [shot]
	 * is of [skin], whose every texel is one of [pure] and whose topmost layer hides those under it.
	 */
	private fun assertTexelsShown(skin: Skin, shot: Shot) {
		fun found(x: Int, y: Int): Int? =
			shot.texels(x, y).lastOrNull()?.let {
				skin.layers[it.layer].pictures[it.version].at(it.x, it.y)
			}

		val compared =
			shot.tried().count { (x, y) ->
				val expected = found(x, y)

				(
					expected != null &&
						about.all { (dx, dy) ->
							found(
								x + dx,
								y + dy,
							) == expected
						}
				).also { inside ->
					if (inside)
						assertEquals(channels(expected!!), channels(shot.at(x, y)), "the texel at $x, $y")
				}
			}

		assertTrue(
			compared > 5000,
			"only $compared pixels were well inside a quarter of a face",
		)
	}

	/**
	 * With an item of [layer] lit up ([lit], by [presences]), the picture is tinted toward a pale blue where the
	 * item is and dimmed everywhere else, against the picture with nothing lit up ([plain]).
	 */
	private fun assertLitUp(plain: Shot, lit: Shot, layer: Int, presences: List<Presence>) {
		/** How much of the item is under a pixel; null at the sky. */
		fun present(x: Int, y: Int): Float? =
			plain.texels(x, y).takeIf { it.isNotEmpty() }?.let { texels ->
				texels.find { it.layer == layer }?.let { presences[it.version].at(it.x, it.y) } ?: 0f
			}

		val tinted = ArrayList<Int>()
		val dimmed = ArrayList<Double>()

		for ((x, y) in plain.tried()) {
			val present = about.map { (dx, dy) -> present(x + dx, y + dy) }
			val before = plain.at(x, y)
			val after = lit.at(x, y)

			if (present.all { it != null && it > 0.5f })
				tinted += blue(after) - blue(before)
			else if (present.all { it == 0f } && brightness(before) > 24)
				dimmed += brightness(after) / brightness(before)
		}
		assertTrue(
			tinted.size > 50 && tinted.all { it > 0 },
			"${tinted.size} pixels of the item, the least tinted by ${tinted.minOrNull()}",
		)
		assertTrue(
			dimmed.size > 5000 && dimmed.all { it < 0.9 },
			"${dimmed.size} pixels of the rest, the least dimmed to ${dimmed.maxOrNull()}",
		)
	}

	/** Whether the texel ([x], [y]) of a block is in the patch of gold its [version] has, each a little larger. */
	private fun golden(version: Int, x: Int, y: Int): Boolean =
		(x - block / 2).let { dx -> (y - block / 2).let { dy -> dx * dx + dy * dy } } <=
			(7 + 2 * version) * (7 + 2 * version)

	/** Whether the texel ([x], [y]) of the stone is one of its paler squares, eight texels a side. */
	private fun pale(x: Int, y: Int): Boolean = (x / 8 + y / 8) % 2 == 0

	/**
	 * A texture as a game has one: grey stone over four blocks by four, no two texels quite alike, with paler
	 * squares; and over it on some blocks, by where they are, gold: the whole block, with a brighter patch in it. A
	 * block is gold or it is not, so that a pixel well inside a face is all one or all the other, however the face
	 * is turned.
	 */
	private fun stoneWithGold(): Skin {
		val side = 4 * block

		val stone =
			Picture(
				side,
				side,
				IntArray(side * side) { texel ->
					val x = texel % side
					val y = texel / side
					val grain = (WorldPosition.mixed(texel.toLong()) ushr 59).toInt()
					val grey = (if (pale(x, y)) 100 else 70) + grain

					-0x1000000 or (grey shl 16) or (grey shl 8) or (grey - 12)
				},
			)

		val gold =
			List(3) { version ->
				Picture(
					block,
					block,
					IntArray(block * block) { texel ->
						if (golden(version, texel % block, texel / block))
							-0x1000000 or 0xd9a520
						else
							-0x1000000 or 0x8a6a1c
					},
				)
			}

		return Skin(
			block,
			listOf(SkinLayer(Placement.Repeating(4, 4), listOf(stone)), SkinLayer(scattered, gold)),
		)
	}

	/** What is lit up of each layer of [stoneWithGold]: the stone's paler squares, and the gold, all of it. */
	private fun lights(): List<Highlight> {
		val side = 4 * block

		return listOf(
			Highlight(
				0,
				listOf(
					Presence(
						side,
						side,
						FloatArray(side * side) { if (pale(it % side, it / side)) 1f else 0f },
					),
				),
			),
			Highlight(
				1,
				List(3) {
					Presence(
						block,
						block,
						FloatArray(block * block) { 1f },
					)
				},
			),
		)
	}

	/** [shot] as a PNG file's bytes. */
	private fun png(shot: Shot): ByteArray =
		BufferedImage(shot.width, shot.height, BufferedImage.TYPE_INT_ARGB)
			.also { it.setRGB(0, 0, shot.width, shot.height, shot.argb, 0, shot.width) }
			.let { image -> ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray() }

	/** Draws the diorama in a texture with [preview], and holds the pictures to what they show. */
	private fun assertDrawn(preview: Preview) {
		val worn = stoneWithGold()

		val timings = ArrayList<String>()
		val pictures = LinkedHashMap<String, Shot>()

		fun drawn(name: String, what: String, look: Look): Shot {
			val began = System.nanoTime()
			val shot = runBlocking { preview.render(look) }

			timings += "$what: ${(System.nanoTime() - began) / 1_000_000} ms"
			pictures[name] = shot

			return shot
		}

		val look = look(skin = worn)
		val shot = drawn("preview", "the first picture", look)
		val again = drawn("preview", "the same again", look)

		val lit =
			lights().map { highlight ->
				highlight to
					drawn(
						"preview-highlight${highlight.layer}",
						"with an item of layer ${highlight.layer} lit up",
						look(skin = worn, highlight = highlight),
					)
			}

		val turned = look(skin = worn, camera = Camera.Default.copy(yaw = -40f, pitch = 20f))
		val small = drawn("preview-small", "small", look(300, 200, skin = worn))
		val tall = drawn("preview-tall", "tall", look(600, 800, skin = worn))
		val quartered = quartered()

		drawn("preview-turned", "from another side", turned)
		drawn("preview-letters", "lettered", look(skin = lettered()))
		System.getProperty("voxelpreview.pictures")?.let { folder ->
			val kept = Files.createDirectories(Path.of(folder))

			for ((name, picture) in pictures)
				Files.write(kept.resolve("$name.png"), png(picture))
			Files.write(kept.resolve("timings.txt"), timings)
		}

		assertEquals(768 to 640, shot.width to shot.height)
		assertEquals(768 * 640, shot.argb.size)
		assertEquals(300 * 200, small.argb.size)
		assertEquals(600 * 800, tall.argb.size)
		assertTrue(shot.argb.all { it ushr 24 == 0xff }, "every pixel is opaque")
		assertTrue(shot.argb.contentEquals(again.argb), "the same look is the same picture")
		assertTrue(shot.argb.distinct().size > 2000, "the picture is flat")
		assertSkyAndShadows(look, shot)
		assertTexelsShown(quartered, runBlocking { preview.render(look(skin = quartered)) })
		for ((_, picture) in lit)
			assertTrue(
				!picture.argb.contentEquals(shot.argb),
				"lighting an item up changes the picture",
			)
		// The gold of the second layer: on some blocks and not on others, by where they are.
		assertLitUp(shot, lit[1].second, lit[1].first.layer, lit[1].first.presences)
	}

	@Test
	fun `the diorama is drawn in the texture, lit and shadowed`() {
		assumeTrue(
			System.getProperty("voxelpreview.display") != null,
			"needs a display: -Pvoxelpreview.display",
		)
		assertTrue(SDL_Init(SDL_INIT_VIDEO), "SDL's video could not be started")

		try {
			val asked = listOf(SDL_GL_CONTEXT_MAJOR_VERSION, SDL_GL_CONTEXT_PROFILE_MASK)
			val before = asked.map(::attribute)

			assertNotNull(Preview.open(), "OpenGL 3.3 could not be had").use { preview ->
				// Opening leaves SDL's attributes and this thread's context as they were.
				assertEquals(before, asked.map(::attribute))
				assertEquals(0L, SDL_GL_GetCurrentContext())
				assertDrawn(preview)
			}
		} finally {
			SDL_Quit()
		}
	}
}
