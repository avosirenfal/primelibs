package prime.gpu

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/*
 * What a program draws with the GPU, in a window of Compose's: a part of the window as large as it is laid out,
 * showing the drawing's picture of the look it is given. The look is a value, and the picture a function of it and
 * of the part's size; so what is here asks for a picture whenever either is another, and shows the last one it has
 * until the next is drawn. Nothing is drawn on the windows' thread, and nothing is drawn that is no longer wanted:
 * while a picture is being drawn, of the looks asked for meanwhile only the last is drawn after it.
 *
 * ```
 * // What is drawn: OpenGL, as LWJGL has it, and nothing of Compose's.
 * class Spinning : GpuDrawing<Float> {
 *     private val program = …                       // made on the context's thread
 *     override fun draw(look: Float, width: Int, height: Int) {
 *         glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
 *         glUseProgram(program); glUniform1f(angle, look); glDrawArrays(GL_TRIANGLES, 0, 3)
 *     }
 *     override fun close() = glDeleteProgram(program)
 * }
 *
 * // Where it is shown.
 * val gpu = rememberGpu { Spinning() }
 * GpuView(gpu, look = angle, Modifier.fillMaxSize()) { why -> Text("No picture: $why") }
 * ```
 */

/**
 * A context of OpenGL's, with the drawing [make] makes with it, for as long as what calls this is composed: opened
 * as it is first composed and closed as it leaves. Called where a window's content is composed, which in a window
 * of the window library's is the thread SDL's windows live on, as opening needs ([Gpu.open], which says what
 * [name] and [samples] are).
 */
@Composable
fun <L> rememberGpu(
	name: String = "gpu",
	samples: Int = 1,
	make: () -> GpuDrawing<L>,
): Gpu<L> {
	val gpu = remember { Gpu.open(name, samples, make) }

	DisposableEffect(gpu) { onDispose { gpu.close() } }

	return gpu
}

/** What a view shows: nothing yet, the last picture drawn, or why there is none. */
private sealed interface Shown {
	data object Nothing : Shown

	class Picture(
		val image: ImageBitmap,
	) : Shown

	data class Failed(
		val why: String,
	) : Shown
}

/** What a picture is of: the look, and how many pixels. */
private data class Asked<L>(
	val look: L,
	val size: IntSize,
)

/**
 * [gpu]'s picture of [look], as large as this is laid out, a pixel of the picture to a pixel of the window: drawn
 * again whenever [look] is another value or the size is another, off the windows' thread, with the picture before
 * shown meanwhile (stretched to the new size, where that changed). [L] is compared by `equals`: a look that equals
 * the last is not drawn again.
 *
 * Where there is no picture, [unavailable] is shown in its place and told why: OpenGL could not be had
 * ([Gpu.Unavailable]), or the drawing threw as it drew. [onFrame] is told each picture as it is shown, with the look
 * it is of, for a program that reads its pixels (what is under the pointer) or keeps it.
 */
@Composable
fun <L> GpuView(
	gpu: Gpu<L>,
	look: L,
	modifier: Modifier = Modifier,
	onFrame: (look: L, frame: Frame) -> Unit = { _, _ -> },
	unavailable: @Composable (why: String) -> Unit = {},
) {
	var size by remember { mutableStateOf(IntSize.Zero) }
	var shown by remember(gpu) { mutableStateOf<Shown>(Shown.Nothing) }
	val wanted by rememberUpdatedState(look)
	val told by rememberUpdatedState(onFrame)

	LaunchedEffect(gpu) {
		when (gpu) {
			is Gpu.Unavailable -> shown = Shown.Failed(gpu.why)
			is Gpu.Ready ->
				snapshotFlow { Asked(wanted, size) }
					// While one is drawn, only the last asked for since is kept to draw next.
					.conflate()
					.collect { asked ->
						if (asked.size.width > 0 && asked.size.height > 0)
							shown =
								try {
									val frame = gpu.render(asked.look, asked.size.width, asked.size.height)
									val image = withContext(Dispatchers.Default) { frame.image() }

									told(asked.look, frame)
									Shown.Picture(image)
								} catch (cancelled: CancellationException) {
									throw cancelled
								} catch (failed: RuntimeException) {
									Shown.Failed(failed.message ?: failed.toString())
								}
					}
		}
	}

	Box(modifier.onSizeChanged { size = it }) {
		when (val now = shown) {
			Shown.Nothing -> Unit
			is Shown.Picture ->
				Canvas(Modifier.fillMaxSize()) {
					drawImage(
						now.image,
						dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()),
					)
				}
			is Shown.Failed -> unavailable(now.why)
		}
	}
}

/** This frame as Compose draws it. */
fun Frame.image(): ImageBitmap {
	// Skia's BGRA is the bytes of a little-endian 0xAARRGGBB, which is what these are.
	val bytes =
		ByteBuffer
			.allocate(argb.size * Int.SIZE_BYTES)
			.order(ByteOrder.LITTLE_ENDIAN)
			.also { it.asIntBuffer().put(argb) }
			.array()

	return Image
		.makeRaster(
			ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL),
			bytes,
			width * Int.SIZE_BYTES,
		).toComposeImageBitmap()
}
