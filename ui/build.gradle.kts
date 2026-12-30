// The controls and layouts every window is made of, the theme they are drawn in, and the parts a window is composed
// by so that only what changed is composed again (Changer: changer.kt).
plugins {
	id("prime.library")
	id("prime.compose")
	id("org.jetbrains.kotlin.plugin.serialization")
	`java-test-fixtures`
}

// `-Pui.screenshots=DIR` has the screenshot tests write their renders there.

dependencies {
	// The windows the controls are drawn in, and their clipboard, which a popup's content is given again.
	api(project(":window"))
	// The immutable collections every value here is made of, and what is said of a type Compose cannot see into.
	api(project(":values"))
	// The colours a chooser chooses, and the ways it says one in numbers.
	api(project(":colour"))
	// Which platform this is: what its shortcuts are made with (Ctrl, or Command on a Mac).
	implementation(project(":platform"))
	// Native functions as typed Kotlin functions: libX11's.
	implementation(project(":ffi"))
	// The threads X11 is spoken to on, which are the process's one pool's, and what reading a font threw made a value.
	implementation(project(":coroutines"))
	// The values a window is told how to draw by (its fonts, how far the wheel scrolls) are written as they are kept.
	api(libs.kotlinx.serialization.core)
	api(libs.kotlinx.coroutines.core)

	// Compose's own test harness: the controls composed headless, and pressed and typed at as a user would.
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
	// What a value is written as, read back.
	testImplementation(libs.kotlinx.serialization.json)
	// What counts the composables a change composes again (composedDuring), for these tests and a program's own.
	testFixturesImplementation(compose.runtime)
}
