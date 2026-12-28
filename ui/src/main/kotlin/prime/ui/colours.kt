package prime.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.roundToInt
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import prime.colour.Rgb

/*
 * A colour that is kept ([Rgb]) as Compose draws it and back, pixels worked out as numbers as a picture Compose
 * draws, and the squares drawn under what can be seen through.
 */

/** This as Compose draws it, as much of it as [opacity] says: none at nought, all of it at one. */
fun Rgb.color(opacity: Float = 1f): Color =
	Color(red, green, blue).copy(alpha = opacity.coerceIn(0f, 1f))

/** The colour of this as it is kept, eight bits a channel of sRGB: how much can be seen through it is not kept. */
fun Color.rgb(): Rgb =
	convert(ColorSpaces.Srgb).let {
		Rgb(
			(it.red * 255f).roundToInt(),
			(it.green * 255f).roundToInt(),
			(it.blue * 255f).roundToInt(),
		)
	}

/** [argb], rows of 0xAARRGGBB with alpha not multiplied in, as Compose draws it. */
fun bitmapOf(width: Int, height: Int, argb: IntArray): ImageBitmap {
	// Skia's BGRA is the bytes of a little-endian 0xAARRGGBB, which is what these are.
	val bytes =
		ByteBuffer
			.allocate(argb.size * 4)
			.order(ByteOrder.LITTLE_ENDIAN)
			.also { it.asIntBuffer().put(argb) }
			.array()

	return Image
		.makeRaster(
			ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL),
			bytes,
			width * 4,
		).toComposeImageBitmap()
}

/**
 * Light and dark squares, each [square] a side, over [size] from its top left: what is drawn under a colour that
 * can be seen through, so that how much can is seen. The same in both palettes, as a paint program's are.
 */
fun DrawScope.checkered(size: Size = this.size, square: Dp = Checks.square) {
	val side = square.toPx()

	drawRect(Checks.light, size = size)
	for (row in 0 until ceil(size.height / side).toInt())
		for (column in row % 2 until ceil(size.width / side).toInt() step 2)
			drawRect(
				Checks.dark,
				Offset(column * side, row * side),
				Size(
					side.coerceAtMost(size.width - column * side),
					side.coerceAtMost(size.height - row * side),
				),
			)
}

/** What the squares under a colour that can be seen through are: their two grays, and how large each is. */
private object Checks {
	val light = Color(0xffffffff)
	val dark = Color(0xffc8c8c8)
	val square = 6.dp
}
