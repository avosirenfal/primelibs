package prime.voxelpreview

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * The numbers the screen's ambient occlusion is given (`cortao.frag.glsl` says what its passes are): the table that
 * says which of a point's sixteen rays to the sky a disc standing near it stops, and where about a pixel its
 * sixteen samples of the picture's depths are taken. Both are the same for every picture, so they are worked out
 * here, once, and not by every pixel.
 *
 * This is the engine's (its `raymarch.frame.CortaoOccluders` and `cortao.comp`), which is itself a port of the CORTAO
 * reference implementation (https://github.com/theagentd/CORTAO), under the MIT licence:
 *
 *   Copyright (c) 2026 Daniel Isheden
 *
 *   Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
 *   documentation files (the "Software"), to deal in the Software without restriction, including without limitation
 *   the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and
 *   to permit persons to whom the Software is furnished to do so, subject to the following conditions:
 *
 *   The above copyright notice and this permission notice shall be included in all copies or substantial portions
 *   of the Software.
 *
 *   THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO
 *   THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 *   AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF
 *   CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 *   IN THE SOFTWARE.
 */

/** The golden angle, in radians: what a spiral turns by from one of its points to the next to cover a disc evenly. */
private val GOLDEN_ANGLE = PI * (3.0 - sqrt(5.0))

/**
 * Which rays a disc stops: for a disc's direction from a point, as a sphere map of [DIRECTIONS] by [DIRECTIONS], and
 * its width, one of [RADII], which of the point's [RAYS] rays over its hemisphere the disc stands in the way of, a
 * bit a ray. The rays are a golden-angle spiral over the hemisphere, the same wherever the table is read.
 */
internal object CortaoOccluders {
	const val DIRECTIONS = 24
	const val RADII = 16
	const val RAYS = 16

	/** The widest disc the table knows: one that stops a right angle about its direction. */
	private val WIDEST = sqrt(2.0)

	private class Direction(
		val x: Double,
		val y: Double,
		val z: Double,
	) {
		infix fun dot(other: Direction): Double = x * other.x + y * other.y + z * other.z
	}

	private val rays: List<Direction> =
		List(RAYS) { ray ->
			val angle = ray * GOLDEN_ANGLE
			val radius = sqrt((ray + 0.5) / RAYS)
			val x = cos(angle) * radius
			val y = sin(angle) * radius

			Direction(x, y, sqrt(1.0 - x * x - y * y))
		}

	/** The direction a place of the sphere map stands for; null for a place off the map, which stands for none. */
	private fun sphereMap(x: Double, y: Double): Direction? {
		val ex = x * 2.0 - 1.0
		val ey = y * 2.0 - 1.0
		val z = max(1.0 - ex * ex - ey * ey, 0.0)
		val scale = 2.0 * sqrt(z)

		return Direction(ex * scale, ey * scale, z * 2.0 - 1.0).takeIf { it.z != -1.0 }
	}

	/** The map's directions, row by row. */
	private val directions: List<Direction?> =
		List(DIRECTIONS * DIRECTIONS) { place ->
			sphereMap(
				(place % DIRECTIONS + 0.5) / DIRECTIONS,
				(place / DIRECTIONS + 0.5) / DIRECTIONS,
			)
		}

	/**
	 * For each ray, the place of the map nearest it: a disc there stops the ray however narrow it is, so no ray is
	 * left that no disc can stop.
	 */
	private val nearest: List<Int> =
		rays.map { ray ->
			directions.indices.maxBy {
				directions[it]?.dot(ray)
					?: Double.NEGATIVE_INFINITY
			}
		}

	/** One width's slice of the table: the rays each place's disc stops. */
	private fun slice(radius: Int): List<Int> {
		val width = WIDEST * (radius + 0.5) / RADII
		val cosine = 1.0 - width * width * 0.5

		return directions.mapIndexed { place, direction ->
			rays.indices.sumOf { ray ->
				val stopped = direction != null && direction dot rays[ray] > cosine

				if (stopped || nearest[ray] == place)
					1 shl ray
				else
					0
			}
		}
	}

	/** The table, sixteen bits an entry: width by width, each a sphere map row by row. */
	val entries: ShortArray by lazy {
		(0 until RADII).flatMap(::slice).map(Int::toShort).toShortArray()
	}
}

/**
 * Where a pixel's samples of the depths about it are taken: a golden-angle spiral over a disc one across, drawn in
 * toward its middle, where what stands nearest a point counts for most. Each of the [SAMPLES] is somewhere on a
 * short stretch of the spiral, by the pixel's own dither.
 */
internal object CortaoSpiral {
	const val SAMPLES = 16

	/** How far the spiral is drawn in: a sample's distance is its share of the samples to half this power. */
	private const val SKEW = 3.5

	/** One sample: its stretch of the spiral, from ([innerX], [innerY]) to ([outerX], [outerY]). */
	class Sample(
		val innerX: Float,
		val innerY: Float,
		val outerX: Float,
		val outerY: Float,
		/** The share of the disc's area the sample stands for, as a radius. */
		val weight: Float,
		/** How much coarser a level of the depths it reads than the pixel's own, as a power of two (nought or less). */
		val level: Float,
	)

	val samples: List<Sample> =
		List(SAMPLES) { sample ->
			val angle = sample * GOLDEN_ANGLE
			val inner = (sample.toDouble() / SAMPLES).pow(SKEW / 2)
			val outer = ((sample + 1.0) / SAMPLES).pow(SKEW / 2)

			Sample(
				innerX = (cos(angle) * inner).toFloat(),
				innerY = (sin(angle) * inner).toFloat(),
				outerX = (cos(angle) * outer).toFloat(),
				outerY = (sin(angle) * outer).toFloat(),
				weight = sqrt(outer * outer - inner * inner).toFloat(),
				level = log2(outer).toFloat(),
			)
		}
}
