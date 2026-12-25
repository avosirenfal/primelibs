// The preferences window: its frame, the pages every application has (how its windows look, how they scroll, its
// keys), the values those pages set, and the file they are kept in. An application's own pages are its own: the
// frame is given them, and knows neither what they are nor what preferences they edit.
plugins {
	id("prime.library")
	id("prime.compose")
	id("org.jetbrains.kotlin.plugin.serialization")
}

// `-Psettings.screenshots=DIR` has the screenshot tests write their renders there.

dependencies {
	// The controls and layouts the pages are made of, and the windows they are shown in.
	api(project(":ui"))
	// The chords the bindings page binds, and the edits it makes to them.
	api(project(":keys"))
	// The theme a user sets over the desktop's light or dark.
	api(project(":appearance"))
	// The preferences are a value kept in a file, written as JSON, in the folder for what the user sets.
	api(project(":stored"))
	api(project(":platform"))
	api(libs.kotlinx.serialization.json)

	// Compose's own test harness: the window composed headless, and pressed and typed at as a user would.
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
}
