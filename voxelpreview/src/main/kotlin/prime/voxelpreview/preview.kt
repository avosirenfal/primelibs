package prime.voxelpreview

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

/*
 * The preview as the editor has it: something that is opened once, asked for pictures, and closed. Behind it is an
 * OpenGL context of its own, on a window of SDL's that is never shown, and a thread of its own that the context is
 * current on from the first picture to the last: OpenGL's context belongs to one thread at a time, and the editor's
 * windows draw with contexts of their own on theirs.
 *
 * Opening is the one delicate moment. SDL makes a context on the thread its windows live on, by attributes that are
 * SDL's for every window made after; so what is asked for here is asked, used and put back as it was, and whatever
 * context was current on that thread is current on it again before [Preview.open] returns.
 */

/**
 * What draws pictures of a scene wearing a texture. One is opened for as long as the editor runs, and [close]d at
 * its end.
 */
class Preview private constructor(
	private val window: Long,
	private val context: Long,
	private val thread: ExecutorService,
	private val painter: Painter,
) : AutoCloseable {
	private val drawing = thread.asCoroutineDispatcher()
	private val closed = AtomicBoolean()

	/**
	 * Renders [look]. Suspends until the picture is done; safe to call from any coroutine, and pictures asked for at
	 * once are drawn one at a time, on the preview's own thread. A preview that is closed draws nothing more: asking
	 * it cancels the coroutine that asks.
	 */
	suspend fun render(look: Look): Shot =
		withContext(drawing) { Shot(look, painter.paint(look)) }

	/**
	 * Gives back what the preview holds of OpenGL's, once whatever is being drawn is done. Call it on the thread
	 * SDL's windows live on, as [open] was.
	 */
	override fun close() {
		if (closed.compareAndSet(false, true)) {
			thread
				.submit {
					painter.close()
					dropped(window, context)
				}.get()
			thread.shutdown()
			SDL_DestroyWindow(window)
		}
	}

	companion object {
		private val told = AtomicBoolean()

		/** What SDL is asked for while the context is made: the core of OpenGL 3.3, which every platform has. */
		private val ASKED =
			mapOf(
				SDL_GL_CONTEXT_PROFILE_MASK to SDL_GL_CONTEXT_PROFILE_CORE,
				SDL_GL_CONTEXT_MAJOR_VERSION to 3,
				SDL_GL_CONTEXT_MINOR_VERSION to 3,
				SDL_GL_CONTEXT_FLAGS to SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG,
			)

		/**
		 * Opens the preview: call on the thread SDL's windows live on, after SDL's video subsystem is initialised.
		 * Null where OpenGL 3.3 core cannot be had, with the reason said on stderr the first time: where SDL can
		 * make no window for OpenGL (its video is not started, or there is no display or no OpenGL at all), where
		 * it can make no context of 3.3's core for one (the driver has only something older), or where that
		 * context will not compile the preview's shaders.
		 */
		fun open(): Preview? =
			try {
				opened()
			} catch (unusable: IllegalStateException) {
				if (told.compareAndSet(false, true))
					System.err.println("The preview cannot be drawn: ${unusable.message}")
				null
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

		private fun opened(): Preview {
			val currentWindow = SDL_GL_GetCurrentWindow()
			val currentContext = SDL_GL_GetCurrentContext()

			val (window, context) =
				try {
					asking {
						val window =
							SDL_CreateWindow(
								"preview",
								1,
								1,
								SDL_WINDOW_OPENGL or SDL_WINDOW_HIDDEN,
							)

						check(window != 0L) { sdlSays("no window could be made for OpenGL") }

						val context = SDL_GL_CreateContext(window)

						if (context == 0L) {
							val why = sdlSays("no OpenGL 3.3 context could be made")

							SDL_DestroyWindow(window)
							error(why)
						}
						// SDL made the new context current here: it is given up, for the preview's own thread to take.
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
					Thread(work, "preview").apply {
						isDaemon =
							true
					}
				}

			val started =
				thread.submit(
					Callable {
						try {
							check(SDL_GL_MakeCurrent(window, context)) {
								sdlSays("the OpenGL context could not be made current")
							}
							check(GL.createCapabilities().OpenGL33) { "OpenGL here is older than 3.3" }
							Painter()
						} catch (unusable: RuntimeException) {
							dropped(window, context)
							throw unusable
						}
					},
				)

			return try {
				Preview(window, context, thread, started.get())
			} catch (failed: ExecutionException) {
				thread.shutdown()
				SDL_DestroyWindow(window)
				error(failed.cause?.message ?: "OpenGL could not be started")
			}
		}
	}
}
