// Whether the desktop asks for light or dark, now and as it changes: the portal's colour scheme on Linux, asked over
// D-Bus, and the appearance chosen in System Settings on a Mac. And the theme a user sets over it: light, dark, or
// whichever the desktop prefers. It knows nothing of palettes: what is drawn light or dark is its user's.
plugins {
	id("prime.library")
	id("prime.values")
	id("org.jetbrains.kotlin.plugin.serialization")
}

dependencies {
	api(project(":dbus"))
	api(project(":platform"))
	// The threads its flows run on, which are the process's one pool's.
	implementation(project(":coroutines"))
	// The appearance a Mac's user has chosen (CFPreferences).
	implementation(project(":macos"))

	testImplementation(libs.kotlinx.coroutines.test)
	testImplementation(testFixtures(project(":dbus")))
}
