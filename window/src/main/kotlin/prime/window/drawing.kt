package prime.window

import androidx.compose.ui.unit.IntRect
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.GLAssembledInterface
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.jetbrains.skia.makeGLWithInterface
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL30
import org.lwjgl.opengl.GLCapabilities
import org.lwjgl.sdl.SDLPixels.SDL_PIXELFORMAT_ARGB8888
import org.lwjgl.sdl.SDLVideo.SDL_CreateWindow
import org.lwjgl.sdl.SDLVideo.SDL_DestroyWindow
import org.lwjgl.sdl.SDLVideo.SDL_GL_ALPHA_SIZE
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_FLAGS
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_MAJOR_VERSION
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_MINOR_VERSION
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_PROFILE_CORE
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_PROFILE_MASK
import org.lwjgl.sdl.SDLVideo.SDL_GL_CreateContext
import org.lwjgl.sdl.SDLVideo.SDL_GL_DestroyContext
import org.lwjgl.sdl.SDLVideo.SDL_GL_GetAttribute
import org.lwjgl.sdl.SDLVideo.SDL_GL_MakeCurrent
import org.lwjgl.sdl.SDLVideo.SDL_GL_STENCIL_SIZE
import org.lwjgl.sdl.SDLVideo.SDL_GL_SetAttribute
import org.lwjgl.sdl.SDLVideo.SDL_GL_SetSwapInterval
import org.lwjgl.sdl.SDLVideo.SDL_GL_SwapWindow
import org.lwjgl.sdl.SDLVideo.SDL_GetWindowSurface
import org.lwjgl.sdl.SDLVideo.SDL_UpdateWindowSurface
import org.lwjgl.sdl.SDLVideo.SDL_UpdateWindowSurfaceRects
import org.lwjgl.sdl.SDLVideo.SDL_WINDOW_HIDDEN
import org.lwjgl.sdl.SDLVideo.SDL_WINDOW_OPENGL
import org.lwjgl.sdl.SDLVideo.nSDL_GL_GetProcAddress
import org.lwjgl.sdl.SDL_Rect
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.MemoryUtil
import org.lwjgl.system.Platform
import prime.coroutines.attempted
import prime.coroutines.or

/*
 * How a window's pixels are made: by Skia, on the GPU through OpenGL where there is a GPU, and on the CPU where there
 * is none (or only a GPU emulated on the CPU, slower at Skia's work than Skia's own CPU drawing). Either way nothing
 * is copied: on the GPU Skia draws into the window's own framebuffer, which is swapped onto the screen; on the CPU it
 * draws into the very pixels SDL hands the platform (an X11 shared-memory image, a Wayland shared-memory buffer, a
 * GDI or Quartz bitmap), which are then presented as they are.
 */

/** How windows are drawn: on the GPU, on the CPU, or (the default) the GPU where a real one is there. */
enum class Drawing {
	Gpu,
	Cpu,
	Auto,
	;

	companion object {
		/** As `-Dprime.window.drawing=gpu|cpu|auto` or `$PRIME_DRAWING` says; [Auto] where neither does. */
		fun configured(): Drawing =
			(
				System.getProperty(
					"prime.window.drawing",
				) ?: System.getenv("PRIME_DRAWING")
			)?.let { wanted -> entries.firstOrNull { it.name.equals(wanted, ignoreCase = true) } }
				?: Auto
	}
}

/** An OpenGL implementation that runs on the CPU, by the names drivers give themselves. */
private val SOFTWARE_GL =
	listOf(
		"llvmpipe",
		"softpipe",
		"swrast",
		"SwiftShader",
		"GDI Generic",
		"Microsoft Basic Render",
		"Software Renderer",
	)

/** Whether [renderer], what OpenGL says it is, is OpenGL emulated on the CPU. */
internal fun isSoftware(renderer: String): Boolean =
	SOFTWARE_GL.any { renderer.contains(it, ignoreCase = true) }

/**
 * What OpenGL is here, for drawing as [wanted], its library [loaded] or not: what a window of OpenGL's own, never
 * shown, says it is, asked once before the first window (a window is made for one way of drawing or the other). Not
 * asked where the CPU is asked for, which may be because OpenGL is broken here.
 */
internal fun openGlFor(wanted: Drawing, loaded: Boolean): OpenGl =
	when {
		wanted == Drawing.Cpu -> OpenGl.NotAsked
		!loaded ->
			OpenGl.Unavailable(
				"OpenGL's library could not be loaded: ${org.lwjgl.sdl.SDLError
					.SDL_GetError() ?: "SDL said nothing more"}",
			)
		else -> probe()
	}.also { Log.say { "OpenGL: $it" } }

/** What OpenGL says it is, or why it could not be started, as SDL says. */
private fun probe(): OpenGl {
	fun failed(what: String) =
		OpenGl.Unavailable(
			org.lwjgl.sdl.SDLError
				.SDL_GetError()
				?.takeIf { it.isNotBlank() } ?: what,
		)

	val window = SDL_CreateWindow("probe", 1, 1, SDL_WINDOW_OPENGL or SDL_WINDOW_HIDDEN)

	if (window == 0L)
		return failed("no window could be made for OpenGL")

	return try {
		val context = SDL_GL_CreateContext(window)

		if (context == 0L)
			return failed("no OpenGL context could be made")

		try {
			SDL_GL_MakeCurrent(window, context)
			GL.createCapabilities()
			OpenGl.Running(
				GL11.glGetString(GL11.GL_RENDERER).orEmpty(),
				GL11.glGetString(GL11.GL_VENDOR).orEmpty(),
				GL11.glGetString(GL11.GL_VERSION).orEmpty(),
			)
		} finally {
			SDL_GL_MakeCurrent(window, 0L)
			SDL_GL_DestroyContext(context)
		}
	} catch (unusable: IllegalStateException) {
		OpenGl.Unavailable(unusable.message ?: "OpenGL's functions could not be found")
	} finally {
		SDL_DestroyWindow(window)
	}
}

/** A window's pixels, made frame by frame. */
internal sealed interface Pixels : AutoCloseable {
	/** Whether the pixels have an alpha channel the platform is given: what a clear window's must (backdrop.kt). */
	val alpha: Boolean

	/** A frame of [width] by [height] pixels drawn by [draw] and put on the screen; false where it could not be. */
	fun frame(width: Int, height: Int, draw: (Canvas) -> Unit): Boolean

	/**
	 * [area] of the frame last put on the screen drawn again by [draw], which is kept to it, and put on the screen at
	 * once with the rest as it was (ahead.kt). False where that frame's pixels are not there to be drawn over (none
	 * was kept, or the platform has made others since), and then nothing is done.
	 */
	fun patch(area: IntRect, draw: (Canvas) -> Unit): Boolean

	/** The pixels of [area] of the frame last put on the screen, four bytes each; null where they are not kept. */
	fun held(area: IntRect): ByteArray?

	/** OpenGL and Skia for a window, made; or why they could not be. */
	sealed interface Made {
		data class Drawing(
			val gpu: Gpu,
		) : Made

		data class Failed(
			val why: String,
		) : Made
	}

	/**
	 * OpenGL, its framebuffer drawn into by Skia on the GPU. Skia is given OpenGL's functions as SDL finds them, so
	 * it draws with whichever of EGL, GLX, WGL or CGL made the context, which skiko's own lookup (GLX's alone, on
	 * Linux) would not.
	 */
	class Gpu private constructor(
		private val window: Long,
		private val gl: Long,
		/** LWJGL's table of the context's functions, which it keeps per thread and is told to use. */
		private val functions: GLCapabilities,
		private val skia: DirectContext,
		override val alpha: Boolean,
		/** How the window is swapped onto the screen: on the display's refresh (1), or that where it can be kept (-1). */
		private val interval: Int,
	) : Pixels {
		private var target: Pair<BackendRenderTarget, Surface>? = null
		private var size = 0 to 0

		/**
		 * The frame last drawn, in a texture of this one's own: what a part of it is drawn over ([patch]), since
		 * what is left in the window's framebuffer once it is swapped is nobody's to say. Kept only from when a part
		 * is first asked for: a window that never asks draws straight into its framebuffer, as before.
		 */
		private var kept: Surface? = null
		private var keeping = false

		/** Whether [kept] holds the frame that is on the screen. */
		private var whole = false

		/** Copied as it is, alpha and all, over whatever the framebuffer holds. */
		private val copied = Paint().apply { blendMode = BlendMode.SRC }

		override fun frame(width: Int, height: Int, draw: (Canvas) -> Unit): Boolean {
			if (width <= 0 || height <= 0)
				return false

			current()

			val surface = surfaceOf(width, height) ?: return false
			val held =
				if (keeping)
					keptOf(width, height)
				else
					null

			if (held == null) {
				draw(surface.canvas)
			} else {
				draw(held.canvas)
				held.draw(surface.canvas, 0, 0, copied)
			}
			whole = held != null
			skia.flushAndSubmit(surface)

			return SDL_GL_SwapWindow(window)
		}

		override fun patch(area: IntRect, draw: (Canvas) -> Unit): Boolean {
			val held = kept?.takeIf { whole }

			if (held == null) {
				// Kept from the next frame on.
				keeping = true

				return false
			}
			current()

			val surface = surfaceOf(size.first, size.second) ?: return false

			held.canvas.within(area, draw)
			held.draw(surface.canvas, 0, 0, copied)
			skia.flushAndSubmit(surface)
			// Shown now and not at the display's next refresh, which the frame that follows is swapped on: what
			// differs from the frame on the screen is a strip of it, so that nothing is seen to tear, and a swap
			// that waited would keep the frame behind it waiting a refresh more.
			SDL_GL_SetSwapInterval(0)

			return SDL_GL_SwapWindow(window).also { SDL_GL_SetSwapInterval(interval) }
		}

		override fun held(area: IntRect): ByteArray? {
			val held = kept?.takeIf { whole } ?: return null

			current()

			return held.read(area)
		}

		/** The texture the frame is kept in, of [width] by [height] pixels; null where none can be made. */
		private fun keptOf(width: Int, height: Int): Surface? {
			kept?.takeIf { it.width == width && it.height == height }?.let { return it }

			kept?.close()
			whole = false
			kept =
				Surface.makeRenderTarget(
					skia,
					false,
					ImageInfo(
						width,
						height,
						ColorType.RGBA_8888,
						ColorAlphaType.PREMUL,
						ColorSpace.sRGB,
					),
				)

			return kept
		}

		private fun surfaceOf(width: Int, height: Int): Surface? {
			target?.takeIf { size == width to height }?.let { return it.second }

			target?.let { (render, surface) ->
				surface.close()
				render.close()
			}
			target = null

			val framebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING)

			val render =
				BackendRenderTarget.makeGL(
					width,
					height,
					0,
					STENCIL_BITS,
					framebuffer,
					GL_RGBA8,
				)

			val surface =
				Surface.makeFromBackendRenderTarget(
					skia,
					render,
					SurfaceOrigin.BOTTOM_LEFT,
					SurfaceColorFormat.RGBA_8888,
					ColorSpace.sRGB,
				) ?: return null.also { render.close() }

			size = width to height
			target = render to surface

			return surface
		}

		private fun current() {
			SDL_GL_MakeCurrent(window, gl)
			GL.setCapabilities(functions)
		}

		override fun close() {
			current()
			target?.let { (render, surface) ->
				surface.close()
				render.close()
			}
			kept?.close()
			copied.close()
			skia.abandon()
			skia.close()
			SDL_GL_MakeCurrent(window, 0L)
			GL.setCapabilities(null)
			SDL_GL_DestroyContext(gl)
		}

		companion object {
			private const val STENCIL_BITS = 8
			private const val GL_RGBA8 = 0x8058

			private const val ALPHA_BITS = 8

			/**
			 * OpenGL's attributes, set before a window of OpenGL's is made: a stencil, which Skia clips with, and, for
			 * a window that is to be clear, an [alpha] channel in its framebuffer. They are SDL's for every window made
			 * after, so a window that asks for alpha says so as it is made and takes it back once it is.
			 *
			 * macOS gives the OpenGL of 2006 (2.1) unless a core profile is asked for, and then its last (4.1), which
			 * Skia draws with as it does with any other: so on macOS a core profile of 3.2 or later is asked for, as
			 * Apple says to. Elsewhere the driver's default is what Skia is given, as before.
			 */
			fun configure(alpha: Boolean = false) {
				SDL_GL_SetAttribute(SDL_GL_STENCIL_SIZE, STENCIL_BITS)
				SDL_GL_SetAttribute(SDL_GL_ALPHA_SIZE, if (alpha) ALPHA_BITS else 0)
				if (Platform.get() == Platform.MACOSX) {
					SDL_GL_SetAttribute(SDL_GL_CONTEXT_PROFILE_MASK, SDL_GL_CONTEXT_PROFILE_CORE)
					SDL_GL_SetAttribute(SDL_GL_CONTEXT_MAJOR_VERSION, 3)
					SDL_GL_SetAttribute(SDL_GL_CONTEXT_MINOR_VERSION, 2)
					SDL_GL_SetAttribute(SDL_GL_CONTEXT_FLAGS, SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG)
				}
			}

			/** How many bits of alpha the framebuffer of the context now current has, as OpenGL was configured. */
			private fun alphaBits(): Int =
				MemoryStack.stackPush().use { stack ->
					val bits = stack.mallocInt(1)

					if (SDL_GL_GetAttribute(SDL_GL_ALPHA_SIZE, bits))
						bits[0]
					else
						0
				}

			/** OpenGL for [window] (made for OpenGL), and Skia over it; or why either cannot be had. */
			fun of(window: Long, video: Video): Made {
				val gl = SDL_GL_CreateContext(window)

				if (gl == 0L)
					return Made.Failed("no OpenGL context could be made for it: ${sdlError()}")

				fun failed(why: String): Made {
					SDL_GL_MakeCurrent(window, 0L)
					SDL_GL_DestroyContext(gl)

					return Made.Failed(why)
				}

				if (!SDL_GL_MakeCurrent(window, gl))
					return failed("its OpenGL context could not be made current: ${sdlError()}")

				val functions =
					try {
						GL.createCapabilities()
					} catch (unusable: IllegalStateException) {
						return failed("OpenGL's functions could not be found: ${unusable.message}")
					}

				// Swapped on the display's refresh, where the platform lets it be; adaptively where it can.
				val interval =
					if (SDL_GL_SetSwapInterval(-1))
						-1
					else
						1.also(::SDL_GL_SetSwapInterval)

				val skia =
					attempted {
						GlLookup.egl = video == Video.Wayland
						DirectContext.makeGLWithInterface(
							GLAssembledInterface.createFromNativePointers(0L, GlLookup.stub.address()),
						)
					}.or { unusable ->
						return failed(
							"Skia could not draw with its OpenGL: ${unusable.message ?: unusable.javaClass.simpleName}",
						)
					}

				return Made.Drawing(Gpu(window, gl, functions, skia, alphaBits() > 0, interval))
			}

			private fun sdlError(): String =
				org.lwjgl.sdl.SDLError
					.SDL_GetError()
					?.takeIf { it.isNotBlank() } ?: "SDL said nothing more"
		}
	}

	/** The CPU: Skia drawing straight into the pixels of the surface SDL gives the window, then presented. */
	class Cpu(
		private val window: Long,
	) : Pixels {
		/**
		 * Whether SDL's pixels for the window have an alpha channel: those of a window made transparent whose visual
		 * has one (X11's of 32 bits), as SDL names their format.
		 */
		override val alpha: Boolean =
			SDL_GetWindowSurface(window)?.format() == SDL_PIXELFORMAT_ARGB8888

		/** Skia's surface over SDL's pixels, and where those pixels were: the same until SDL makes new ones. */
		private var surface: Pair<Long, Surface>? = null

		/** Whether a frame has been drawn into the pixels there are now: what a part is drawn over ([patch]). */
		private var whole = false

		/** Skia's surface over the pixels SDL has for the window now: another, with no frame in it, where they are new. */
		private fun surface(): Surface? {
			val pixels = SDL_GetWindowSurface(window) ?: return null
			val buffer = pixels.pixels() ?: return null
			val address = MemoryUtil.memAddress(buffer)
			val key =
				address xor (pixels.w().toLong() shl 32) xor pixels.h().toLong() xor
					(pixels.pitch().toLong() shl 48)

			surface?.takeIf { it.first == key }?.let { return it.second }

			surface?.second?.close()
			whole = false

			return Surface
				.makeRasterDirect(
					// SDL's window pixels are XRGB8888: B, G, R and a byte unused, in memory order; or, for
					// a window with an alpha channel, ARGB8888, its fourth byte the alpha the colours are
					// already multiplied by, as what composites it expects.
					ImageInfo(
						pixels.w(),
						pixels.h(),
						ColorType.BGRA_8888,
						if (alpha)
							ColorAlphaType.PREMUL
						else
							ColorAlphaType.OPAQUE,
					),
					address,
					pixels.pitch(),
				).also { surface = key to it }
		}

		override fun frame(width: Int, height: Int, draw: (Canvas) -> Unit): Boolean {
			val skia = surface() ?: return false

			draw(skia.canvas)
			whole = true

			return SDL_UpdateWindowSurface(window)
		}

		override fun patch(area: IntRect, draw: (Canvas) -> Unit): Boolean {
			val skia = surface()?.takeIf { whole } ?: return false

			skia.canvas.within(area, draw)

			// Only what was drawn again is given to the platform: the rest of what it shows is as it was.
			return MemoryStack.stackPush().use { stack ->
				val changed = SDL_Rect.calloc(1, stack)

				changed[0].set(area.left, area.top, area.width, area.height)
				SDL_UpdateWindowSurfaceRects(window, changed)
			}
		}

		override fun held(area: IntRect): ByteArray? = surface()?.takeIf { whole }?.read(area)

		override fun close() {
			surface?.second?.close()
			surface = null
		}
	}
}

/** [draw] drawing on this canvas, kept to [area] of it. */
internal inline fun Canvas.within(area: IntRect, draw: (Canvas) -> Unit) {
	save()
	try {
		clipRect(
			Rect.makeLTRB(
				area.left.toFloat(),
				area.top.toFloat(),
				area.right.toFloat(),
				area.bottom.toFloat(),
			),
		)
		draw(this)
	} finally {
		restore()
	}
}

/** The pixels of [area] of this surface, four bytes each; null where they cannot be read. */
internal fun Surface.read(area: IntRect): ByteArray? =
	Bitmap().use { bitmap ->
		if (bitmap.allocPixels(ImageInfo.makeN32Premul(area.width, area.height)) &&
			readPixels(bitmap, area.left, area.top)
		)
			bitmap.readPixels()
		else
			null
	}

/**
 * OpenGL's functions by name, as Skia asks for them: SDL's lookup, through an upcall Skia can call. EGL's own
 * functions are given only where the context is EGL's: GLX's lookup answers every name with something, and Skia,
 * given an `eglQueryString` that is not, would call it.
 */
private object GlLookup {
	// A flag or a number of one word, set by one thread and read by others: volatile is all it needs, unboxed.
	@Volatile
	var egl: Boolean = false

	@JvmStatic
	fun find(
		@Suppress("UNUSED_PARAMETER") context: MemorySegment,
		name: MemorySegment,
	): MemorySegment {
		if (!egl && isEgl(name.reinterpret(3)))
			return MemorySegment.NULL

		return MemorySegment.ofAddress(nSDL_GL_GetProcAddress(name.address()))
	}

	private fun isEgl(name: MemorySegment): Boolean =
		name.get(JAVA_BYTE, 0) == 'e'.code.toByte() &&
			name.get(JAVA_BYTE, 1) == 'g'.code.toByte() &&
			name.get(JAVA_BYTE, 2) == 'l'.code.toByte()

	val stub: MemorySegment by lazy {
		Linker.nativeLinker().upcallStub(
			MethodHandles.lookup().findStatic(
				GlLookup::class.java,
				"find",
				MethodType.methodType(
					MemorySegment::class.java,
					MemorySegment::class.java,
					MemorySegment::class.java,
				),
			),
			FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS),
			Arena.global(),
		)
	}
}
