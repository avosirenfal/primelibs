// Whatever a program draws with OpenGL, shown in a Compose window: an OpenGL context of the program's own, on a
// thread of its own, drawn into pixels nothing shows, which a composable then shows as it shows any picture. What is
// drawn is the program's: LWJGL's OpenGL calls, with nothing said here of cameras, scenes or shaders.
//
// `-Pgpu.display` runs the tests that draw with OpenGL, on the display the shell has (`xvfb-run -a` gives one).
plugins {
	id("prime.library")
	id("prime.compose")
	id("prime.lwjgl")
}

dependencies {
	// OpenGL as a drawing calls it, which is LWJGL's.
	api(libs.lwjgl.core)
	api(libs.lwjgl.opengl)
	api(libs.kotlinx.coroutines.core)
	// What is said of a context: it is the same thing for as long as a window has it.
	api(project(":values"))
	// The threads a picture is made on, which are the process's one pool's, and what a drawing threw made a value.
	implementation(project(":coroutines"))

	// Compose's own test harness: the view composed headless around a context that really draws.
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
}
