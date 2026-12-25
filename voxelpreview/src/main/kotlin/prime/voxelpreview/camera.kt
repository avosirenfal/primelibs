package prime.voxelpreview

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * Where a scene is seen from, and the one piece of arithmetic that says what that means: a [View] is a camera
 * looking at a scene in a picture of some shape, worked out to an eye, three directions and two tangents. The
 * shaders are given exactly those and project with them, and the ray under a pixel is cast from them here, so a
 * pixel of the picture and the block found under it cannot disagree about where the camera is.
 */

/**
 * Where the scene is seen from: an eye [distance] blocks from the scene's middle, turned [yaw] degrees about the
 * vertical (at nought it stands to the south and looks north; more turns it toward the east) and raised [pitch]
 * degrees above the horizon.
 *
 * [fieldOfView] is the angle, in degrees, seen from the bottom edge to the top of a picture six wide to five high.
 * A wider picture sees that much up and down and more to the sides; a narrower one sees as far to the sides as the
 * six to five picture does and more up and down. So what fits the one shape fits every shape.
 */
data class Camera(
	val yaw: Float,
	val pitch: Float,
	val distance: Float,
	val fieldOfView: Float,
) {
	companion object {
		/** From above and to the south-east, far enough off that all of the diorama is in the picture. */
		val Default: Camera = Camera(yaw = 35f, pitch = 30f, distance = 45f, fieldOfView = 25f)
	}
}

/**
 * A camera looking at a scene, in a picture [width] by [height] pixels: the [eye], the directions to the picture's
 * [right], [up] it and [forward] into it (each one long, and square to the others), and the tangents of half the
 * angles seen across and up. Nothing nearer than [near] or farther than [far] along [forward] is drawn.
 */
internal class View(
	val eye: Point,
	val right: Point,
	val up: Point,
	val forward: Point,
	val tangentAcross: Float,
	val tangentUp: Float,
	val near: Float,
	val far: Float,
	val width: Int,
	val height: Int,
) {
	/** The direction from the eye through the point ([x], [y]) of the picture, in pixels from its top left corner. */
	fun through(x: Float, y: Float): Point =
		forward +
			right * ((2f * x / width - 1f) * tangentAcross) +
			up * ((1f - 2f * y / height) * tangentUp)

	/** Where in the picture the point [world] is seen, in pixels from its top left; null for a point behind the eye. */
	fun seen(world: Point): Pair<Float, Float>? {
		val from = world - eye
		val along = from dot forward

		return if (along <= 0f)
			null
		else
			(((from dot right) / (along * tangentAcross) + 1f) * width / 2f) to
				((1f - (from dot up) / (along * tangentUp)) * height / 2f)
	}

	companion object {
		/** The most a camera is taken to be raised or lowered: straight up and straight down have no "up" in them. */
		private const val STEEPEST = 89.5f

		/** The shape of the picture a camera's field of view is said for: its width over its height. */
		private const val REFERENCE_SHAPE = 6f / 5f

		/** The nearest anything is drawn, whatever the camera: an eye among the blocks still sees those before it. */
		private const val NEAREST = 0.1f

		/** [camera] looking at [scene], in a picture [width] by [height]. */
		fun of(camera: Camera, scene: Scene, width: Int, height: Int): View {
			val yaw = Math.toRadians(camera.yaw.toDouble())
			val pitch = Math.toRadians(camera.pitch.coerceIn(-STEEPEST, STEEPEST).toDouble())

			val back =
				Point(
					(sin(yaw) * cos(pitch)).toFloat(),
					sin(pitch).toFloat(),
					(cos(yaw) * cos(pitch)).toFloat(),
				)

			val forward = back * -1f
			val right = (forward cross Point(0f, 1f, 0f)).unit
			val tangent = tan(Math.toRadians(camera.fieldOfView.toDouble() / 2)).toFloat()
			val shape = width.toFloat() / height
			// As wide a view as the reference shape's, at the least; and as high, where the picture is wider.
			val tangentAcross = tangent * maxOf(shape, REFERENCE_SHAPE)
			val centre = scene.centre
			// The sphere about the scene's middle that holds all of it.
			val reach = sqrt(centre dot centre)

			return View(
				eye = centre + back * camera.distance,
				right = right,
				up = right cross forward,
				forward = forward,
				tangentAcross = tangentAcross,
				tangentUp = tangentAcross / shape,
				near = (camera.distance - reach).coerceAtLeast(NEAREST),
				far = camera.distance + reach,
				width = width,
				height = height,
			)
		}
	}
}
