import prime.Host
import prime.libs

// A module that calls SDL3 and OpenGL through LWJGL: the three libraries at the catalog's one version, and their
// natives for every platform the program runs on, so that a jar built anywhere runs everywhere. A module that
// gives LWJGL's types to those that use it says so itself, with `api`.
plugins {
	id("prime.kotlin-jvm")
}

/** LWJGL's libraries, by their names in the catalog. */
val libraries = listOf("lwjgl-core", "lwjgl-sdl", "lwjgl-opengl").map(libs::library)

/** The platforms SDL3's and LWJGL's natives are shipped for. */
val natives =
	listOf("linux", "linux-arm64", "windows", "windows-arm64", "macos", "macos-arm64")

dependencies {
	"api"(platform(libs.library("lwjgl-bom")))
	for (library in libraries) {
		"implementation"(library)
		for (platform in natives)
			"runtimeOnly"(variantOf(library) { classifier("natives-$platform") })
	}
}

tasks.withType<Test>().configureEach {
	// `-P<module>.display` runs the tests that open real windows or contexts, on the display the shell has.
	if (providers.gradleProperty("${project.name}.display").isPresent) {
		// What a test that needs the display asks, to know it has one.
		systemProperty("${project.name}.display", "true")
		// Cocoa's windows are the process's first thread's alone, which SDL's must then be.
		if (Host.current == Host.MacOS)
			jvmArgs("-XstartOnFirstThread")
		for (name in listOf("DISPLAY", "XAUTHORITY", "WAYLAND_DISPLAY", "XDG_RUNTIME_DIR"))
			providers.environmentVariable(name).orNull?.let { environment(name, it) }
	}
}
