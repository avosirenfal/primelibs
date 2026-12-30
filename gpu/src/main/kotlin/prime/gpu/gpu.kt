package prime.gpu

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.lwjgl.opengl.GL
import org.lwjgl.sdl.SDLError.SDL_GetError
import org.lwjgl.sdl.SDLVideo.SDL_CreateWindow
import org.lwjgl.sdl.SDLVideo.SDL_DestroyWindow
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_FLAGS
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_MAJOR_VERSION
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_MINOR_VERSION
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_PROFILE_CORE
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_PROFILE_MASK
import org.lwjgl.sdl.SDLVideo.SDL_GL_CreateContext
import org.lwjgl.sdl.SDLVideo.SDL_GL_DestroyContext
import org.lwjgl.sdl.SDLVideo.SDL_GL_GetAttribute
import org.lwjgl.sdl.SDLVideo.SDL_GL_GetCurrentContext
import org.lwjgl.sdl.SDLVideo.SDL_GL_GetCurrentWindow
import org.lwjgl.sdl.SDLVideo.SDL_GL_MakeCurrent
import org.lwjgl.sdl.SDLVideo.SDL_GL_SetAttribute
import org.lwjgl.sdl.SDLVideo.SDL_WINDOW_HIDDEN
import org.lwjgl.sdl.SDLVideo.SDL_WINDOW_OPENGL
import org.lwjgl.system.MemoryStack
import prime.coroutines.attempted
import prime.coroutines.or
import prime.values.Handle

/*
 * A program's own drawing with the GPU: something that is opened once, asked for pictures, and closed. Behind it is
 * an OpenGL context of its own, on a window of SDL's that is never shown, and a thread of its own that the context
 * is current on from the first picture to the last: OpenGL's context belongs to one thread at a time, and the
 * program's windows draw with contexts of their own on theirs.
 *
 * What is drawn is the program's ([GpuDrawing]): it is made on that thread once the context is current, called there
 * for each picture with what to draw into already bound ([GpuTarget]), and closed there. So everything it does with OpenGL is
 * on the one thread, and nothing it writes has to know there is a thread.
 *
 * Opening is the one delicate moment. SDL makes a context on the thread its windows live on, by attributes that are
 * SDL's for every window made after; so what is asked for here is asked, used and put back as it was, and whatever
 * context was current on that thread is current on it again before [Gpu.open] returns.
 */

/**
 * What a program draws with OpenGL, for each look it is asked for: [L] is everything a picture depends on (a camera
 * and a scene, a time, a document), as a value, so that the same look is the same picture.
 *
 * One is made by the function given to [Gpu.open], on the thread the context is current on, and that is where it
 * makes what it keeps (programs, textures, buffers); [draw] and [close] are called on that thread and no other.
 */
interface GpuDrawing<in L> : AutoCloseable {
	/**
	 * Draws [look] into [into], which is what is drawn into as this is called, the viewport all of it. Whatever else
	 * of OpenGL's state it needs it sets: nothing is put back between one picture and the next. A drawing that
	 * draws through pictures of its own on the way binds [into] again for its last pass ([GpuTarget.bind]).
	 */
	fun draw(look: L, into: GpuTarget)

	/** Gives back what it keeps of OpenGL's. */
	override fun close()
}

/**
 * What a picture is drawn into: [width] by [height] pixels, each with a colour, a depth and a stencil of its own.
 * What is in it once the drawing returns is the picture.
 */
interface GpuTarget {
	val width: Int
	val height: Int

	/**
	 * Has what is drawn next go into this, all of it: for a drawing that drew into something of its own meanwhile.
	 */
	fun bind()
}

/**
 * A picture that was drawn: [width] by [height] pixels, a row of 0xAARRGGBB after another from the top, alpha not
 * multiplied in.
 */
class Frame(
	val width: Int,
	val height: Int,
	val argb: IntArray,
) {
	init {
		require(width > 0 && height > 0 && argb.size == width * height) {
			"no frame: $width by $height of ${argb.size} pixels"
		}
	}

	/** The pixel at ([x], [y]) from the top left. */
	fun at(x: Int, y: Int): Int = argb[y * width + x]
}

/**
 * What draws looks of [L] with the GPU, or says why it cannot: there is no asking a GPU that could not be had for a
 * picture. It is the same one for as long as a window has it, and is told from another by which it is.
 */
@Handle
sealed interface Gpu<in L> : AutoCloseable {
	/**
	 * OpenGL could not be had, or the drawing could not be made with it, and [why]: SDL can make no window for
	 * OpenGL (its video is not started, or there is no display or no OpenGL at all), it can make no context of
	 * 3.3's core (the driver has only something older), or the drawing failed as it was made (a shader that does not
	 * compile).
	 */
	class Unavailable(
		val why: String,
	) : Gpu<Any?> {
		override fun close() = Unit
	}

	/** A context that is open, and the drawing made with it. */
	class Ready<L> internal constructor(
		private val window: Long,
		private val context: Long,
		private val thread: ExecutorService,
		private val studio: Studio<L>,
	) : Gpu<L> {
		private val drawing = thread.asCoroutineDispatcher()
		private val closed = AtomicBoolean()

		/**
		 * Draws [look], [width] by [height] pixels. Suspends until the picture is done; safe to call from any
		 * coroutine, and pictures asked for at once are drawn one at a time, on the context's own thread. What the
		 * drawing throws is thrown here. Once this is closed nothing more is drawn: asking cancels the coroutine
		 * that asks.
		 */
		suspend fun render(look: L, width: Int, height: Int): Frame {
			require(width > 0 && height > 0) { "a picture has pixels: $width by $height" }

			return withContext(drawing) { studio.drawn(look, width, height) }
		}

		/**
		 * Closes the drawing and gives back the context, once whatever is being drawn is done. Call it on the thread
		 * SDL's windows live on, as [open] was.
		 */
		override fun close() {
			if (closed.compareAndSet(false, true)) {
				thread
					.submit {
						studio.close()
						dropped(window, context)
					}.get()
				thread.shutdown()
				SDL_DestroyWindow(window)
			}
		}
	}

	companion object {
		/** What SDL is asked for while the context is made: the core of OpenGL 3.3, which every platform has. */
		private val ASKED =
			mapOf(
				SDL_GL_CONTEXT_PROFILE_MASK to SDL_GL_CONTEXT_PROFILE_CORE,
				SDL_GL_CONTEXT_MAJOR_VERSION to 3,
				SDL_GL_CONTEXT_MINOR_VERSION to 3,
				SDL_GL_CONTEXT_FLAGS to SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG,
			)

		/**
		 * Opens a context of OpenGL 3.3's core and has [make] make the drawing with it, on the thread the context is
		 * then current on for good, which is named [name]. Call it on the thread SDL's windows live on, after SDL's
		 * video is started: in a window of the window library's, that is where its content is composed
		 * (`rememberGpu`). Pictures are drawn with [samples] samples to a pixel, where the driver has that many:
		 * one, or more for edges that are not jagged.
		 */
		fun <L> open(
			name: String = "gpu",
			samples: Int = 1,
			make: () -> GpuDrawing<L>,
		): Gpu<L> {
			require(samples >= 1) { "a pixel has at least one sample: $samples" }

			return try {
				opened(name, samples, make)
			} catch (unusable: IllegalStateException) {
				Unavailable(unusable.message ?: "OpenGL could not be started")
			}
		}

		/** Why SDL says the last thing asked of it failed, or [otherwise] where it says nothing. */
		private fun sdlSays(otherwise: String): String {
			val said: String? = SDL_GetError()

			return if (said.isNullOrBlank()) otherwise else said
		}

		/** [make] done with SDL's OpenGL attributes as [ASKED], and those put back as they were after. */
		private fun <T> asking(make: () -> T): T =
			MemoryStack.stackPush().use { stack ->
				val value = stack.mallocInt(1)
				val before =
					ASKED.keys.mapNotNull { attribute ->
						if (SDL_GL_GetAttribute(attribute, value))
							attribute to value[0]
						else
							null
					}

				try {
					ASKED.forEach { (attribute, wanted) -> SDL_GL_SetAttribute(attribute, wanted) }
					make()
				} finally {
					before.forEach { (attribute, was) -> SDL_GL_SetAttribute(attribute, was) }
				}
			}

		/** The context no longer anyone's, and gone. On the thread it is current on. */
		private fun dropped(window: Long, context: Long) {
			GL.setCapabilities(null)
			SDL_GL_MakeCurrent(window, 0L)
			SDL_GL_DestroyContext(context)
		}

		private fun <L> opened(
			name: String,
			samples: Int,
			make: () -> GpuDrawing<L>,
		): Ready<L> {
			val currentWindow = SDL_GL_GetCurrentWindow()
			val currentContext = SDL_GL_GetCurrentContext()

			val (window, context) =
				try {
					asking {
						val window = SDL_CreateWindow(name, 1, 1, SDL_WINDOW_OPENGL or SDL_WINDOW_HIDDEN)

						check(window != 0L) { sdlSays("no window could be made for OpenGL") }

						val context = SDL_GL_CreateContext(window)

						if (context == 0L) {
							val why = sdlSays("no OpenGL 3.3 context could be made")

							SDL_DestroyWindow(window)
							error(why)
						}
						// SDL made the new context current here: it is given up, for the drawing's own thread to take.
						SDL_GL_MakeCurrent(window, 0L)
						window to context
					}
				} finally {
					// And what was current here is again, whether or not a context was made.
					if (currentWindow != 0L)
						SDL_GL_MakeCurrent(currentWindow, currentContext)
				}

			val thread =
				Executors.newSingleThreadExecutor { work ->
					Thread(work, name).apply { isDaemon = true }
				}

			val started =
				thread.submit(
					Callable {
						attempted {
							check(SDL_GL_MakeCurrent(window, context)) {
								sdlSays("the OpenGL context could not be made current")
							}
							check(GL.createCapabilities().OpenGL33) { "OpenGL here is older than 3.3" }
							Studio(make(), samples)
						}.or { unusable ->
							dropped(window, context)
							throw unusable
						}
					},
				)

			return try {
				Ready(window, context, thread, started.get())
			} catch (failed: ExecutionException) {
				thread.shutdown()
				SDL_DestroyWindow(window)
				error(failed.cause?.message ?: "OpenGL could not be started")
			}
		}
	}
}
