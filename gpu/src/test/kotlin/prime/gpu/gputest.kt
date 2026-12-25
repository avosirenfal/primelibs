package prime.gpu

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.lwjgl.opengl.GL33C.GL_ARRAY_BUFFER
import org.lwjgl.opengl.GL33C.GL_COLOR_BUFFER_BIT
import org.lwjgl.opengl.GL33C.GL_COMPILE_STATUS
import org.lwjgl.opengl.GL33C.GL_DEPTH_BUFFER_BIT
import org.lwjgl.opengl.GL33C.GL_DEPTH_TEST
import org.lwjgl.opengl.GL33C.GL_FLOAT
import org.lwjgl.opengl.GL33C.GL_FRAGMENT_SHADER
import org.lwjgl.opengl.GL33C.GL_FRAMEBUFFER
import org.lwjgl.opengl.GL33C.GL_LINK_STATUS
import org.lwjgl.opengl.GL33C.GL_STATIC_DRAW
import org.lwjgl.opengl.GL33C.GL_TRIANGLES
import org.lwjgl.opengl.GL33C.GL_VERTEX_SHADER
import org.lwjgl.opengl.GL33C.glAttachShader
import org.lwjgl.opengl.GL33C.glBindBuffer
import org.lwjgl.opengl.GL33C.glBindFramebuffer
import org.lwjgl.opengl.GL33C.glBindVertexArray
import org.lwjgl.opengl.GL33C.glBufferData
import org.lwjgl.opengl.GL33C.glBufferSubData
import org.lwjgl.opengl.GL33C.glClear
import org.lwjgl.opengl.GL33C.glClearColor
import org.lwjgl.opengl.GL33C.glCompileShader
import org.lwjgl.opengl.GL33C.glCreateProgram
import org.lwjgl.opengl.GL33C.glCreateShader
import org.lwjgl.opengl.GL33C.glDeleteBuffers
import org.lwjgl.opengl.GL33C.glDeleteProgram
import org.lwjgl.opengl.GL33C.glDeleteShader
import org.lwjgl.opengl.GL33C.glDeleteVertexArrays
import org.lwjgl.opengl.GL33C.glDrawArrays
import org.lwjgl.opengl.GL33C.glEnable
import org.lwjgl.opengl.GL33C.glEnableVertexAttribArray
import org.lwjgl.opengl.GL33C.glGenBuffers
import org.lwjgl.opengl.GL33C.glGenVertexArrays
import org.lwjgl.opengl.GL33C.glGetProgramInfoLog
import org.lwjgl.opengl.GL33C.glGetProgrami
import org.lwjgl.opengl.GL33C.glGetShaderInfoLog
import org.lwjgl.opengl.GL33C.glGetShaderi
import org.lwjgl.opengl.GL33C.glGetUniformLocation
import org.lwjgl.opengl.GL33C.glLinkProgram
import org.lwjgl.opengl.GL33C.glShaderSource
import org.lwjgl.opengl.GL33C.glUniform4f
import org.lwjgl.opengl.GL33C.glUseProgram
import org.lwjgl.opengl.GL33C.glVertexAttribPointer
import org.lwjgl.sdl.SDLInit.SDL_INIT_VIDEO
import org.lwjgl.sdl.SDLInit.SDL_Init
import org.lwjgl.sdl.SDLInit.SDL_Quit
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_MAJOR_VERSION
import org.lwjgl.sdl.SDLVideo.SDL_GL_CONTEXT_PROFILE_MASK
import org.lwjgl.sdl.SDLVideo.SDL_GL_GetAttribute
import org.lwjgl.sdl.SDLVideo.SDL_GL_GetCurrentContext
import org.lwjgl.system.MemoryStack

/**
 * A drawing as a program writes one, drawn by a real context and read back, and the view that shows it, composed
 * headless around that context: `xvfb-run -a ./gradlew :gpu:test -Pgpu.display`. With no display, what holds of a
 * frame alone is checked, and that a context that cannot be had says so.
 */
@OptIn(ExperimentalTestApi::class)
class GpuTest {
	/** What the drawing below is asked to draw: a triangle of one colour, and whether it is nearer than the ground. */
	private data class Look(
		val triangle: Int,
		val near: Boolean = true,
	)

	/** What was done with OpenGL, and on which thread, in order. */
	private val done = CopyOnWriteArrayList<String>()

	/**
	 * Blue all over, a green ground across the lower half at the middle depth, and over the left half a triangle of
	 * the look's colour, nearer than the ground or further: plain OpenGL, as a program would write it.
	 */
	private inner class Flags(
		private val broken: Boolean = false,
	) : GpuDrawing<Look> {
		private val program = glCreateProgram()
		private val corners = glGenVertexArrays()
		private val buffer = glGenBuffers()
		private val colour: Int

		init {
			done += "made on ${Thread.currentThread().name}"

			val shaders =
				listOf(
					GL_VERTEX_SHADER to
						"""
						#version 330 core
						layout(location = 0) in vec3 corner;
						void main() { gl_Position = vec4(corner, 1.0); }
						""",
					GL_FRAGMENT_SHADER to
						"""
						#version 330 core
						uniform vec4 colour;
						out vec4 pixel;
						void main() { pixel = ${if (broken) "nothing" else "colour"}; }
						""",
				).map { (kind, source) ->
					glCreateShader(kind).also { shader ->
						glShaderSource(shader, source.trimIndent())
						glCompileShader(shader)
						check(glGetShaderi(shader, GL_COMPILE_STATUS) != 0) {
							"the shader does not compile: ${glGetShaderInfoLog(shader)}"
						}
						glAttachShader(program, shader)
					}
				}

			glLinkProgram(program)
			shaders.forEach(::glDeleteShader)
			check(glGetProgrami(program, GL_LINK_STATUS) != 0) { glGetProgramInfoLog(program) }
			colour = glGetUniformLocation(program, "colour")
			glBindVertexArray(corners)
			glBindBuffer(GL_ARRAY_BUFFER, buffer)
			glBufferData(
				GL_ARRAY_BUFFER,
				floatArrayOf(
					// The ground: the lower half, at the middle depth.
					-1f,
					-1f,
					0f,
					1f,
					-1f,
					0f,
					1f,
					0f,
					0f,
					-1f,
					-1f,
					0f,
					1f,
					0f,
					0f,
					-1f,
					0f,
					0f,
					// The triangle: the left half, top to bottom, at a depth of its own (the third number of each
					// corner is written over as it is drawn).
					-1f,
					-1f,
					0f,
					0f,
					-1f,
					0f,
					-1f,
					1f,
					0f,
					0f,
					-1f,
					0f,
					0f,
					1f,
					0f,
					-1f,
					1f,
					0f,
				),
				GL_STATIC_DRAW,
			)
			glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0L)
			glEnableVertexAttribArray(0)
		}

		override fun draw(look: Look, into: GpuTarget) {
			done +=
				"drew $look at ${into.width} by ${into.height} on ${Thread.currentThread().name}"
			check(look.triangle != FAILS) { "this look cannot be drawn" }
			glEnable(GL_DEPTH_TEST)
			glClearColor(0f, 0f, 1f, 1f)
			glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
			glUseProgram(program)
			glBindVertexArray(corners)
			glUniform4f(colour, 0f, 1f, 0f, 1f)
			glDrawArrays(GL_TRIANGLES, 0, 6)
			// The triangle's depth: the same corners moved nearer or further, by the buffer's third numbers.
			glBindBuffer(GL_ARRAY_BUFFER, buffer)
			glBufferSubData(
				GL_ARRAY_BUFFER,
				18L * Float.SIZE_BYTES,
				(if (look.near) -0.5f else 0.5f).let { depth ->
					floatArrayOf(
						-1f,
						-1f,
						depth,
						0f,
						-1f,
						depth,
						-1f,
						1f,
						depth,
						0f,
						-1f,
						depth,
						0f,
						1f,
						depth,
						-1f,
						1f,
						depth,
					)
				},
			)
			glUniform4f(
				colour,
				(look.triangle shr 16 and 0xff) / 255f,
				(look.triangle shr 8 and 0xff) / 255f,
				(look.triangle and 0xff) / 255f,
				1f,
			)
			glDrawArrays(GL_TRIANGLES, 6, 6)
		}

		override fun close() {
			done += "closed on ${Thread.currentThread().name}"
			glDeleteProgram(program)
			glDeleteBuffers(buffer)
			glDeleteVertexArrays(corners)
		}
	}

	/** [test] with SDL's video started, where the tests were given a display. */
	private fun displayed(test: () -> Unit) {
		assumeTrue(System.getProperty("gpu.display") != null, "needs a display: -Pgpu.display")
		assertTrue(SDL_Init(SDL_INIT_VIDEO), "SDL's video could not be started")
		try {
			test()
		} finally {
			SDL_Quit()
		}
	}

	private fun attribute(name: Int): Int? =
		MemoryStack.stackPush().use { stack ->
			val value = stack.mallocInt(1)

			if (SDL_GL_GetAttribute(name, value))
				value[0]
			else
				null
		}

	@Test
	fun aFrameIsItsPixelsFromTheTopLeft() {
		val frame = Frame(2, 2, intArrayOf(1, 2, 3, 4))

		assertEquals(
			listOf(1, 2, 3, 4),
			listOf(frame.at(0, 0), frame.at(1, 0), frame.at(0, 1), frame.at(1, 1)),
		)
		assertFailsWith<IllegalArgumentException> { Frame(2, 2, intArrayOf(1, 2, 3)) }
		assertFailsWith<IllegalArgumentException> { Frame(0, 2, intArrayOf()) }
	}

	@Test
	fun aDrawingIsDrawnOnTheContextsOwnThread_AndReadBackTheRightWayUp() =
		displayed {
			val asked = listOf(SDL_GL_CONTEXT_MAJOR_VERSION, SDL_GL_CONTEXT_PROFILE_MASK)
			val before = asked.map(::attribute)
			val gpu = assertIs<Gpu.Ready<Look>>(Gpu.open("flags") { Flags() })

			// Opening leaves SDL's attributes and this thread's context as they were.
			assertEquals(before, asked.map(::attribute))
			assertEquals(0L, SDL_GL_GetCurrentContext())

			val frame = runBlocking { gpu.render(Look(RED), 64, 48) }

			assertEquals(64 to 48, frame.width to frame.height)
			// The top: the triangle on the left, the sky on the right. The bottom: the triangle, and the ground.
			assertEquals(OPAQUE or RED, frame.at(8, 8))
			assertEquals(OPAQUE or BLUE, frame.at(56, 8))
			assertEquals(OPAQUE or RED, frame.at(8, 40))
			assertEquals(OPAQUE or GREEN, frame.at(56, 40))

			// Further than the ground, the triangle is behind it: there are depths to draw against.
			val behind = runBlocking { gpu.render(Look(RED, near = false), 64, 48) }

			assertEquals(OPAQUE or RED, behind.at(8, 8))
			assertEquals(OPAQUE or GREEN, behind.at(8, 40))

			// Another size is another picture's worth of pixels, and the same look the same picture.
			val large = runBlocking { gpu.render(Look(RED), 200, 100) }

			assertEquals(200 * 100, large.argb.size)
			assertEquals(OPAQUE or GREEN, large.at(150, 75))
			assertTrue(
				frame.argb.contentEquals(runBlocking { gpu.render(Look(RED), 64, 48) }.argb),
			)

			// What the drawing throws is thrown where the picture was asked for, and the next is drawn all the same.
			assertFailsWith<IllegalStateException> {
				runBlocking {
					gpu.render(
						Look(FAILS),
						64,
						48,
					)
				}
			}
			assertEquals(
				OPAQUE or YELLOW,
				runBlocking { gpu.render(Look(YELLOW), 64, 48) }.at(8, 8),
			)

			gpu.close()
			gpu.close()
			assertEquals(1, done.count { it.startsWith("closed") })
			// (A thread is named with the coroutine it runs, where coroutines are being debugged.)
			assertTrue(done.all { " on flags" in it }, "$done")
			// Closed, it draws nothing more: asking cancels.
			assertFailsWith<CancellationException> {
				runBlocking {
					gpu.render(
						Look(RED),
						64,
						48,
					)
				}
			}
		}

	@Test
	fun aDrawingThatDrewSomewhereOfItsOwnBindsItsTargetAgain() =
		displayed {
			val gpu =
				assertIs<Gpu.Ready<Int>>(
					Gpu.open("passes") {
						object : GpuDrawing<Int> {
							override fun draw(look: Int, into: GpuTarget) {
								// A pass into something else first: the hidden window's own pixels, which nothing reads.
								glBindFramebuffer(GL_FRAMEBUFFER, 0)
								glClearColor(1f, 0f, 0f, 1f)
								glClear(GL_COLOR_BUFFER_BIT)
								into.bind()
								glClearColor(0f, 1f, 0f, 1f)
								glClear(GL_COLOR_BUFFER_BIT)
							}

							override fun close() = Unit
						}
					},
				)

			val frame = runBlocking { gpu.render(0, 8, 6) }

			assertEquals(8 to 6, frame.width to frame.height)
			assertTrue(
				frame.argb.all {
					it == (OPAQUE or GREEN)
				},
				"what was drawn into the target is the picture",
			)
			gpu.close()
		}

	@Test
	fun withManySamplesToAPixelAnEdgeIsBlended() =
		displayed {
			val gpu = assertIs<Gpu.Ready<Look>>(Gpu.open("flags", samples = 4) { Flags() })

			// Two pixels across: the triangle's edge runs down the middle of neither, so both are whole.
			val frame = runBlocking { gpu.render(Look(RED), 63, 9) }

			assertEquals(OPAQUE or RED, frame.at(8, 2))
			assertEquals(OPAQUE or BLUE, frame.at(56, 2))

			// The pixel the edge runs through is some of each.
			val edge = frame.at(31, 2)

			assertTrue(
				(edge shr 16 and 0xff) in 1..254 && (edge and 0xff) in 1..254,
				"%08x".format(edge),
			)
			gpu.close()
		}

	@Test
	fun aDrawingThatCannotBeMadeLeavesNoGpu_AndSaysWhy() =
		displayed {
			val gpu = assertIs<Gpu.Unavailable>(Gpu.open<Look>("flags") { Flags(broken = true) })

			assertTrue("the shader does not compile" in gpu.why, gpu.why)
			assertEquals(0L, SDL_GL_GetCurrentContext())
		}

	@Test
	fun theViewShowsThePictureOfTheLookItIsGiven_AndOfTheNextOne() =
		displayed {
			val frames = CopyOnWriteArrayList<Pair<Look, Frame>>()
			var look by mutableStateOf(Look(RED))

			runComposeUiTest {
				setContent {
					GpuView(
						rememberGpu("flags") { Flags() },
						look,
						Modifier.size(80.dp, 60.dp).testTag("view"),
						onFrame = { of, frame -> frames += of to frame },
					) { why -> Text("No picture: $why") }
				}

				fun shows(colour: Color): Boolean =
					onNodeWithTag("view").captureToImage().toPixelMap().let { pixels ->
						pixels.width == 80 && pixels[10, 10] == colour && pixels[70, 10] == Color.Blue &&
							pixels[70, 50] == Color.Green
					}

				waitUntil(timeoutMillis = 5_000) { shows(Color.Red) }
				assertEquals(listOf(Look(RED)), frames.map { it.first })
				assertEquals(80 to 60, frames.single().second.let { it.width to it.height })

				look = Look(YELLOW)
				waitUntil(timeoutMillis = 5_000) { shows(Color.Yellow) }
				assertEquals(Look(YELLOW), frames.last().first)

				// The same look again is the same picture, and is not drawn again.
				val drawn = frames.size

				look = Look(YELLOW)
				waitForIdle()
				assertEquals(drawn, frames.size)

				// A look that cannot be drawn says so in the picture's place.
				look = Look(FAILS)
				waitUntil(timeoutMillis = 5_000) {
					onNodeWithText("No picture: this look cannot be drawn").isDisplayedSafely()
				}
			}

			// The context went with what was composed.
			assertEquals(1, done.count { it.startsWith("closed") })
		}

	@Test
	fun whereThereIsNoGpuTheViewSaysWhy() =
		runComposeUiTest {
			setContent {
				GpuView(
					Gpu.Unavailable("no display"),
					Look(RED),
					Modifier.size(80.dp, 60.dp),
				) { why ->
					Text("No picture: $why")
				}
			}

			onNodeWithText("No picture: no display").assertExists()
		}

	private companion object {
		const val OPAQUE = 0xff shl 24
		const val RED = 0xff0000
		const val GREEN = 0x00ff00
		const val BLUE = 0x0000ff
		const val YELLOW = 0xffff00

		/** A colour the drawing refuses. */
		const val FAILS = 0x123456
	}
}

/** Whether this is there to be seen, without failing where it is not. */
private fun androidx.compose.ui.test.SemanticsNodeInteraction.isDisplayedSafely(): Boolean =
	runCatching { assertExists() }.isSuccess
