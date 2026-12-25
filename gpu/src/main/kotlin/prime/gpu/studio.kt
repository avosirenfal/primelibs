package prime.gpu

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL33C.GL_BGRA
import org.lwjgl.opengl.GL33C.GL_COLOR_ATTACHMENT0
import org.lwjgl.opengl.GL33C.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL33C.GL_DEPTH24_STENCIL8
import org.lwjgl.opengl.GL33C.GL_DEPTH_STENCIL_ATTACHMENT
import org.lwjgl.opengl.GL33C.GL_DRAW_FRAMEBUFFER
import org.lwjgl.opengl.GL33C.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL33C.GL_FRAMEBUFFER_COMPLETE
import org.lwjgl.opengl.GL33C.GL_MAX_SAMPLES
import org.lwjgl.opengl.GL33C.GL_NEAREST
import org.lwjgl.opengl.GL33C.GL_PACK_ALIGNMENT
import org.lwjgl.opengl.GL33C.GL_READ_FRAMEBUFFER
import org.lwjgl.opengl.GL33C.GL_RENDERBUFFER
import org.lwjgl.opengl.GL33C.GL_RGBA8
import org.lwjgl.opengl.GL33C.GL_UNSIGNED_INT_8_8_8_8_REV
import org.lwjgl.opengl.GL33C.glBindFramebuffer
import org.lwjgl.opengl.GL33C.glBindRenderbuffer
import org.lwjgl.opengl.GL33C.glBlitFramebuffer
import org.lwjgl.opengl.GL33C.glCheckFramebufferStatus
import org.lwjgl.opengl.GL33C.glDeleteFramebuffers
import org.lwjgl.opengl.GL33C.glDeleteRenderbuffers
import org.lwjgl.opengl.GL33C.glFramebufferRenderbuffer
import org.lwjgl.opengl.GL33C.glGenFramebuffers
import org.lwjgl.opengl.GL33C.glGenRenderbuffers
import org.lwjgl.opengl.GL33C.glGetInteger
import org.lwjgl.opengl.GL33C.glPixelStorei
import org.lwjgl.opengl.GL33C.glReadPixels
import org.lwjgl.opengl.GL33C.glRenderbufferStorage
import org.lwjgl.opengl.GL33C.glRenderbufferStorageMultisample
import org.lwjgl.opengl.GL33C.glViewport

/*
 * Where a drawing draws, and how what it drew is read back. All of it is called on the one thread the context is
 * current on ([Gpu.Ready] owns it): the only state kept here is what is drawn into, which is made again when a
 * picture of another size is asked for.
 */

/** Pixels to draw into, [width] by [height] of them: their colours and, where [depths], a depth and a stencil each. */
private class Canvas(
	val width: Int,
	val height: Int,
	samples: Int,
	depths: Boolean,
) : AutoCloseable {
	private val id = glGenFramebuffers()
	private val buffers =
		listOfNotNull(
			GL_COLOR_ATTACHMENT0 to GL_RGBA8,
			(GL_DEPTH_STENCIL_ATTACHMENT to GL_DEPTH24_STENCIL8).takeIf { depths },
		).map { (attachment, format) ->
			glGenRenderbuffers().also { buffer ->
				glBindRenderbuffer(GL_RENDERBUFFER, buffer)
				if (samples > 1)
					glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, format, width, height)
				else
					glRenderbufferStorage(GL_RENDERBUFFER, format, width, height)
				glBindFramebuffer(GL_FRAMEBUFFER, id)
				glFramebufferRenderbuffer(GL_FRAMEBUFFER, attachment, GL_RENDERBUFFER, buffer)
			}
		}

	init {
		check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
			"OpenGL cannot draw into pixels of this kind ($width by $height, $samples samples)"
		}
	}

	/** Has what is drawn next go into this, all of it. */
	fun drawnInto() {
		glBindFramebuffer(GL_FRAMEBUFFER, id)
		glViewport(0, 0, width, height)
	}

	/** Has what is read next be read from this. */
	fun readFrom() = glBindFramebuffer(GL_READ_FRAMEBUFFER, id)

	/** This copied into [other], which is as large: each pixel there the mean of its samples here. */
	fun copiedInto(other: Canvas) {
		glBindFramebuffer(GL_READ_FRAMEBUFFER, id)
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, other.id)
		glBlitFramebuffer(
			0,
			0,
			width,
			height,
			0,
			0,
			width,
			height,
			GL_COLOR_BUFFER_BIT,
			GL_NEAREST,
		)
	}

	override fun close() {
		glDeleteFramebuffers(id)
		buffers.forEach(::glDeleteRenderbuffers)
	}
}

/**
 * What a picture is drawn into, and what it is read from: the same pixels where each has one sample, and otherwise
 * pixels of many samples drawn into, and pixels of one that those are copied into to be read.
 */
private class Easel(
	width: Int,
	height: Int,
	samples: Int,
) : AutoCloseable {
	val drawn = Canvas(width, height, samples, depths = true)
	val read =
		if (samples > 1)
			Canvas(width, height, 1, depths = false)
		else
			drawn
	val width: Int get() = drawn.width
	val height: Int get() = drawn.height

	override fun close() {
		if (read !== drawn)
			read.close()
		drawn.close()
	}
}

/**
 * A drawing and what it draws into: asked for a picture, it has the drawing draw and reads back what it drew. The
 * pixels drawn into are kept from one picture to the next, and made again only for a picture of another size.
 */
internal class Studio<L>(
	private val drawing: GpuDrawing<L>,
	samples: Int,
) : AutoCloseable {
	/** As many samples to a pixel as were asked for, or as many as the driver has. */
	private val samples = samples.coerceAtMost(glGetInteger(GL_MAX_SAMPLES).coerceAtLeast(1))
	private var easel: Easel? = null

	/** What [look] is drawn as, [width] by [height] pixels. */
	fun drawn(look: L, width: Int, height: Int): Frame {
		val on =
			easel?.takeIf { it.width == width && it.height == height }
				?: Easel(width, height, samples).also {
					easel?.close()
					easel = it
				}

		on.drawn.drawnInto()
		drawing.draw(look, width, height)
		if (on.read !== on.drawn)
			on.drawn.copiedInto(on.read)
		on.read.readFrom()

		return Frame(width, height, read(width, height))
	}

	/**
	 * The pixels of what is now read from, [width] by [height], as a frame has them: OpenGL's rows run from the
	 * bottom, a frame's from the top. Read as BGRA bytes, which are the bytes of a 0xAARRGGBB as this machine keeps
	 * a number.
	 */
	private fun read(width: Int, height: Int): IntArray {
		val pixels = BufferUtils.createIntBuffer(width * height)

		glPixelStorei(GL_PACK_ALIGNMENT, 1)
		glReadPixels(0, 0, width, height, GL_BGRA, GL_UNSIGNED_INT_8_8_8_8_REV, pixels)

		return IntArray(width * height).also { argb ->
			for (row in 0 until height)
				pixels.get((height - 1 - row) * width, argb, row * width, width)
		}
	}

	override fun close() {
		easel?.close()
		drawing.close()
	}
}
