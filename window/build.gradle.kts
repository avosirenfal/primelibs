import prime.Host

// Compose in windows of SDL3's: native on Wayland, X11, Windows and macOS, drawn by Skia on the GPU through OpenGL
// where there is one, and on the CPU into the window's own pixels where there is not. With what a window needs of
// its desktop: the clipboard (Wayland's own selection where SDL's is not enough), files dragged in and out, the
// platform's own dialog for a file or a folder, and a window drawn over other applications' (a Wayland layer, a
// Mac's panel), for a launcher.
plugins {
	id("prime.library")
	id("prime.compose")
	id("prime.lwjgl")
}

dependencies {
	// A window is SDL's, and says so to what opens one.
	api(libs.lwjgl.core)
	api(libs.lwjgl.sdl)
	api(libs.kotlinx.coroutines.core)
	// What is said of a window's types that Compose cannot see into, and the immutable collections its values are
	// made of (what the clipboard offers, what was dropped).
	api(project(":values"))
	// State shared between threads, each kind as the type that says what it guarantees (Guarded, Published).
	implementation(project(":concurrent"))
	// What something threw made a value, a cancellation never among it.
	implementation(project(":coroutines"))
	// Native functions as typed Kotlin functions: libwayland-client's, libX11's and libc's.
	implementation(project(":ffi"))
	// A Mac's panel, made as AppKit makes one, for an overlay there.
	implementation(project(":macos"))

	// Compose's own test harness, for what is read of a window's layout without a window.
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
	// Which platform a test runs on.
	testImplementation(project(":platform"))
}

// A window to look at by hand, on whatever display the shell has: `./gradlew :window:demo`.
tasks.register<JavaExec>("demo") {
	classpath = sourceSets.test.get().runtimeClasspath
	mainClass = providers.gradleProperty("demo.main").orNull ?: "prime.window.DemoKt"
	jvmArgs("--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=true")
	// Cocoa's windows and events are the process's first thread's alone, which SDL's must then be.
	if (Host.current == Host.MacOS)
		jvmArgs("-XstartOnFirstThread")
	providers.gradleProperty("demo.millis").orNull?.let { systemProperty("demo.millis", it) }
	for (name in listOf(
		"DISPLAY",
		"WAYLAND_DISPLAY",
		"XDG_RUNTIME_DIR",
		"SDL_VIDEO_DRIVER",
		"PRIME_DRAWING",
	))
		providers.environmentVariable(name).orNull?.let { environment(name, it) }
}

// `-Pwindow.display` runs the tests that open real windows, on the display the shell has (X11's or Wayland's).
tasks.test {
	// How the windows are to be drawn (by the GPU, or without it), where the shell says.
	providers.environmentVariable("PRIME_DRAWING").orNull?.let {
		environment("PRIME_DRAWING", it)
	}
}
