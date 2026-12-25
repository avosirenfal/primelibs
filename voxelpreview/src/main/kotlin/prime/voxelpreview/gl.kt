package prime.voxelpreview

import java.nio.ByteBuffer
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL33C.GL_ARRAY_BUFFER
import org.lwjgl.opengl.GL33C.GL_CLAMP_TO_EDGE
import org.lwjgl.opengl.GL33C.GL_COLOR_ATTACHMENT0
import org.lwjgl.opengl.GL33C.GL_COMPILE_STATUS
import org.lwjgl.opengl.GL33C.GL_DEPTH_ATTACHMENT
import org.lwjgl.opengl.GL33C.GL_DEPTH_COMPONENT24
import org.lwjgl.opengl.GL33C.GL_FLOAT
import org.lwjgl.opengl.GL33C.GL_FRAGMENT_SHADER
import org.lwjgl.opengl.GL33C.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL33C.GL_FRAMEBUFFER_COMPLETE
import org.lwjgl.opengl.GL33C.GL_LINK_STATUS
import org.lwjgl.opengl.GL33C.GL_NEAREST
import org.lwjgl.opengl.GL33C.GL_RENDERBUFFER
import org.lwjgl.opengl.GL33C.GL_STATIC_DRAW
import org.lwjgl.opengl.GL33C.GL_TEXTURE0
import org.lwjgl.opengl.GL33C.GL_TEXTURE_2D
import org.lwjgl.opengl.GL33C.GL_TEXTURE_2D_ARRAY
import org.lwjgl.opengl.GL33C.GL_TEXTURE_3D
import org.lwjgl.opengl.GL33C.GL_TEXTURE_MAG_FILTER
import org.lwjgl.opengl.GL33C.GL_TEXTURE_MIN_FILTER
import org.lwjgl.opengl.GL33C.GL_TEXTURE_WRAP_R
import org.lwjgl.opengl.GL33C.GL_TEXTURE_WRAP_S
import org.lwjgl.opengl.GL33C.GL_TEXTURE_WRAP_T
import org.lwjgl.opengl.GL33C.GL_TRIANGLES
import org.lwjgl.opengl.GL33C.GL_VERTEX_SHADER
import org.lwjgl.opengl.GL33C.glActiveTexture
import org.lwjgl.opengl.GL33C.glAttachShader
import org.lwjgl.opengl.GL33C.glBindBuffer
import org.lwjgl.opengl.GL33C.glBindFramebuffer
import org.lwjgl.opengl.GL33C.glBindRenderbuffer
import org.lwjgl.opengl.GL33C.glBindTexture
import org.lwjgl.opengl.GL33C.glBindVertexArray
import org.lwjgl.opengl.GL33C.glBufferData
import org.lwjgl.opengl.GL33C.glCheckFramebufferStatus
import org.lwjgl.opengl.GL33C.glCompileShader
import org.lwjgl.opengl.GL33C.glCreateProgram
import org.lwjgl.opengl.GL33C.glCreateShader
import org.lwjgl.opengl.GL33C.glDeleteBuffers
import org.lwjgl.opengl.GL33C.glDeleteFramebuffers
import org.lwjgl.opengl.GL33C.glDeleteProgram
import org.lwjgl.opengl.GL33C.glDeleteRenderbuffers
import org.lwjgl.opengl.GL33C.glDeleteShader
import org.lwjgl.opengl.GL33C.glDeleteTextures
import org.lwjgl.opengl.GL33C.glDeleteVertexArrays
import org.lwjgl.opengl.GL33C.glDrawArrays
import org.lwjgl.opengl.GL33C.glEnableVertexAttribArray
import org.lwjgl.opengl.GL33C.glFramebufferRenderbuffer
import org.lwjgl.opengl.GL33C.glFramebufferTexture2D
import org.lwjgl.opengl.GL33C.glGenBuffers
import org.lwjgl.opengl.GL33C.glGenFramebuffers
import org.lwjgl.opengl.GL33C.glGenRenderbuffers
import org.lwjgl.opengl.GL33C.glGenTextures
import org.lwjgl.opengl.GL33C.glGenVertexArrays
import org.lwjgl.opengl.GL33C.glGetProgramInfoLog
import org.lwjgl.opengl.GL33C.glGetProgrami
import org.lwjgl.opengl.GL33C.glGetShaderInfoLog
import org.lwjgl.opengl.GL33C.glGetShaderi
import org.lwjgl.opengl.GL33C.glGetUniformLocation
import org.lwjgl.opengl.GL33C.glLinkProgram
import org.lwjgl.opengl.GL33C.glRenderbufferStorage
import org.lwjgl.opengl.GL33C.glShaderSource
import org.lwjgl.opengl.GL33C.glTexImage2D
import org.lwjgl.opengl.GL33C.glTexImage3D
import org.lwjgl.opengl.GL33C.glTexParameteri
import org.lwjgl.opengl.GL33C.glTexSubImage3D
import org.lwjgl.opengl.GL33C.glUniform1f
import org.lwjgl.opengl.GL33C.glUniform1i
import org.lwjgl.opengl.GL33C.glUniform2f
import org.lwjgl.opengl.GL33C.glUniform2fv
import org.lwjgl.opengl.GL33C.glUniform3f
import org.lwjgl.opengl.GL33C.glUniform4fv
import org.lwjgl.opengl.GL33C.glUseProgram
import org.lwjgl.opengl.GL33C.glVertexAttribPointer
import org.lwjgl.opengl.GL33C.glViewport

/*
 * OpenGL's objects as values that are closed: a program, a texture, something to draw into, a mesh. OpenGL itself is
 * one large piece of state that every call reads and changes, and this is where that is kept: what is above this
 * file says which program draws what into which target, and never binds anything.
 *
 * Everything here is called on the one thread OpenGL's context is current on ([Preview] owns it).
 */

/** Shaders' sources, read from the program's own files (`shaders/` beside this package's classes). */
internal object Shaders {
	private val include = Regex("""^\s*#include\s+"([^"]+)"\s*$""")

	/**
	 * The source of the shader [name], with every `#include "file"` line replaced by that file's source, each file
	 * once however many ask for it.
	 */
	fun source(name: String): String {
		val included = HashSet<String>()

		fun read(file: String): String =
			checkNotNull(Shaders::class.java.getResourceAsStream("shaders/$file")) {
				"there is no shader $file"
			}.use { it.readBytes().decodeToString() }
				.lineSequence()
				.joinToString("\n") { line ->
					val asked = include.matchEntire(line)?.groupValues?.get(1)

					when {
						asked == null -> line
						included.add(asked) -> read(asked)
						else -> ""
					}
				}

		return read(name)
	}
}

/** A vertex shader and a fragment shader, made into a program: what draws. */
internal class GlProgram(
	vertex: String,
	fragment: String,
) : AutoCloseable {
	private val id = glCreateProgram()
	private val places = HashMap<String, Int>()
	private var units = 0

	init {
		val shaders =
			listOf(compiled(GL_VERTEX_SHADER, vertex), compiled(GL_FRAGMENT_SHADER, fragment))

		shaders.forEach { glAttachShader(id, it) }
		glLinkProgram(id)
		shaders.forEach(::glDeleteShader)
		check(glGetProgrami(id, GL_LINK_STATUS) != 0) {
			"$vertex with $fragment: ${glGetProgramInfoLog(id)}"
		}
	}

	private fun compiled(kind: Int, name: String): Int =
		glCreateShader(kind).also { shader ->
			glShaderSource(shader, Shaders.source(name))
			glCompileShader(shader)
			check(glGetShaderi(shader, GL_COMPILE_STATUS) != 0) {
				"$name: ${glGetShaderInfoLog(shader)}"
			}
		}

	private fun place(name: String): Int =
		places.getOrPut(name) {
			glGetUniformLocation(id, name)
		}

	/** Makes this the program that draws, and has [set] give it what it draws with. */
	fun use(set: GlProgram.() -> Unit) {
		glUseProgram(id)
		units = 0
		set()
	}

	operator fun set(name: String, value: Int) = glUniform1i(place(name), value)

	operator fun set(name: String, value: Float) = glUniform1f(place(name), value)

	operator fun set(name: String, value: Pair<Float, Float>) =
		glUniform2f(place(name), value.first, value.second)

	operator fun set(name: String, value: Point) =
		glUniform3f(place(name), value.x, value.y, value.z)

	/** A sampler, given [value] to read. */
	operator fun set(name: String, value: GlTexture) {
		glActiveTexture(GL_TEXTURE0 + units)
		glBindTexture(value.kind, value.id)
		glUniform1i(place(name), units++)
	}

	/** An array of vectors of two ([of] 2) or four floats, [values] end to end. */
	fun vectors(name: String, of: Int, values: FloatArray) =
		if (of == 2)
			glUniform2fv(place(name), values)
		else
			glUniform4fv(place(name), values)

	override fun close() = glDeleteProgram(id)
}

/** How a texture keeps a texel and how one is handed to it: OpenGL's names for the three. */
internal class Texels(
	val kept: Int,
	val layout: Int,
	val type: Int,
)

/** A texture: read at its nearest texel, never between two, and never past its edge. */
internal class GlTexture private constructor(
	val kind: Int,
) : AutoCloseable {
	val id = glGenTextures()

	init {
		glBindTexture(kind, id)
		for (filter in listOf(GL_TEXTURE_MIN_FILTER, GL_TEXTURE_MAG_FILTER))
			glTexParameteri(kind, filter, GL_NEAREST)
		for (wrap in listOf(GL_TEXTURE_WRAP_S, GL_TEXTURE_WRAP_T, GL_TEXTURE_WRAP_R))
			glTexParameteri(kind, wrap, GL_CLAMP_TO_EDGE)
	}

	/** Writes [pixels] over the sheet [sheet] of a pile, from its corner, [width] by [height]. */
	fun write(
		sheet: Int,
		width: Int,
		height: Int,
		texels: Texels,
		pixels: ByteBuffer,
	) {
		glBindTexture(kind, id)
		glTexSubImage3D(
			kind,
			0,
			0,
			0,
			sheet,
			width,
			height,
			1,
			texels.layout,
			texels.type,
			pixels,
		)
	}

	override fun close() = glDeleteTextures(id)

	companion object {
		/** A picture [width] by [height] with nothing in it yet: something to draw into. */
		fun flat(width: Int, height: Int, texels: Texels): GlTexture =
			GlTexture(GL_TEXTURE_2D).also {
				val nothing: ByteBuffer? = null

				glTexImage2D(
					GL_TEXTURE_2D,
					0,
					texels.kept,
					width,
					height,
					0,
					texels.layout,
					texels.type,
					nothing,
				)
			}

		/** A block of texels [width] by [height] by [depth], holding [pixels]. */
		fun solid(
			width: Int,
			height: Int,
			depth: Int,
			texels: Texels,
			pixels: ByteBuffer,
		): GlTexture =
			GlTexture(GL_TEXTURE_3D).also {
				glTexImage3D(
					GL_TEXTURE_3D,
					0,
					texels.kept,
					width,
					height,
					depth,
					0,
					texels.layout,
					texels.type,
					pixels,
				)
			}

		/** A pile of [sheets] pictures, each [width] by [height], with nothing in them yet. */
		fun pile(width: Int, height: Int, sheets: Int, texels: Texels): GlTexture =
			GlTexture(GL_TEXTURE_2D_ARRAY).also {
				val nothing: ByteBuffer? = null
				val kind = GL_TEXTURE_2D_ARRAY

				glTexImage3D(
					kind,
					0,
					texels.kept,
					width,
					height,
					sheets,
					0,
					texels.layout,
					texels.type,
					nothing,
				)
			}
	}
}

/** A picture to be kept in a pile: [of] is what it is a picture of, and is what tells it from another. */
internal class Sheet(
	val of: Any,
	val width: Int,
	val height: Int,
	val pixels: () -> ByteBuffer,
)

/**
 * A pile of pictures kept on the GPU from one drawing to the next, each a sheet of the one texture. Asked for a
 * list of pictures, it sends only those it does not already hold in the same place: an edit changes one picture of
 * a texture more often than all of them.
 */
internal class GlSheets(
	private val texels: Texels,
) : AutoCloseable {
	private var pile: GlTexture? = null
	private var held: List<Sheet> = emptyList()

	/** The pile, holding [sheets] in their order: each in the top left of its sheet, all as large as the largest. */
	fun holding(sheets: List<Sheet>): GlTexture {
		fun size(of: List<Sheet>) =
			Triple(of.maxOfOrNull { it.width } ?: 1, of.maxOfOrNull { it.height } ?: 1, of.size)

		val kept = pile?.takeIf { size(held) == size(sheets) }
		val (width, height, count) = size(sheets)
		val pile =
			kept
				?: GlTexture.pile(width, height, count.coerceAtLeast(1), texels).also {
					this.pile?.close()
				}

		sheets.forEachIndexed { place, sheet ->
			if (kept == null || held[place].of !== sheet.of)
				pile.write(place, sheet.width, sheet.height, texels, sheet.pixels())
		}
		this.pile = pile
		held = sheets

		return pile
	}

	override fun close() {
		pile?.close()
		pile = null
		held = emptyList()
	}
}

/** Something to draw into: a picture, and with [depths] the depths that say which face is in front. */
internal class GlTarget(
	val width: Int,
	val height: Int,
	val picture: GlTexture,
	depths: GlDepths? = null,
) : AutoCloseable {
	private val id = glGenFramebuffers()

	init {
		glBindFramebuffer(GL_FRAMEBUFFER, id)
		glFramebufferTexture2D(
			GL_FRAMEBUFFER,
			GL_COLOR_ATTACHMENT0,
			GL_TEXTURE_2D,
			picture.id,
			0,
		)
		if (depths != null)
			glFramebufferRenderbuffer(
				GL_FRAMEBUFFER,
				GL_DEPTH_ATTACHMENT,
				GL_RENDERBUFFER,
				depths.id,
			)
		check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
			"OpenGL cannot draw into a picture of this kind"
		}
	}

	/** Has what is drawn next go into this, all of it. */
	fun use() {
		glBindFramebuffer(GL_FRAMEBUFFER, id)
		glViewport(0, 0, width, height)
	}

	/** Closes this and its picture; the depths are whoever made them's to close. */
	override fun close() {
		glDeleteFramebuffers(id)
		picture.close()
	}
}

/** The depths of a picture [width] by [height]: shared by the targets that are drawn into against one another. */
internal class GlDepths(
	width: Int,
	height: Int,
) : AutoCloseable {
	val id = glGenRenderbuffers()

	init {
		glBindRenderbuffer(GL_RENDERBUFFER, id)
		glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, width, height)
	}

	override fun close() = glDeleteRenderbuffers(id)
}

/**
 * Triangles on the GPU: [corners], three to a triangle, each corner as many floats as [parts] add up to and given to
 * the vertex shader as its inputs 0, 1, 2 and so on, one for each of [parts], of that many floats. No corners and
 * no parts is nothing to send: what is drawn is then made by the vertex shader from the corners' numbers alone.
 */
internal class GlMesh(
	corners: FloatArray,
	parts: List<Int>,
) : AutoCloseable {
	private val id = glGenVertexArrays()
	private val buffer = glGenBuffers()
	private val count =
		if (parts.isEmpty())
			0
		else
			corners.size / parts.sum()

	init {
		glBindVertexArray(id)
		glBindBuffer(GL_ARRAY_BUFFER, buffer)
		glBufferData(GL_ARRAY_BUFFER, corners, GL_STATIC_DRAW)
		parts.foldIndexed(0L) { input, before, floats ->
			glEnableVertexAttribArray(input)
			glVertexAttribPointer(
				input,
				floats,
				GL_FLOAT,
				false,
				parts.sum() * Float.SIZE_BYTES,
				before,
			)
			before + floats * Float.SIZE_BYTES
		}
	}

	/** Draws the triangles; [corners] of them where the mesh holds none of its own. */
	fun draw(corners: Int = count) {
		glBindVertexArray(id)
		glDrawArrays(GL_TRIANGLES, 0, corners)
	}

	override fun close() {
		glDeleteVertexArrays(id)
		glDeleteBuffers(buffer)
	}
}

/** [bytes] bytes of memory OpenGL can be handed, in this machine's byte order. */
internal fun memory(bytes: Int): ByteBuffer = BufferUtils.createByteBuffer(bytes)
