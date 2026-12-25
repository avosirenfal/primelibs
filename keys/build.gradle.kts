// Chords, and what they are bound to: every key and mouse button an application's actions are done by, as the user
// has bound them, and how a window hears them, from the moment it opens. Nothing here is any one application's: its
// actions are whatever it says can be bound.
plugins {
	id("prime.library")
	id("prime.compose")
}

dependencies {
	// Which platform's keyboard this is: what its shortcuts are made with.
	api(project(":platform"))
	// What is said of a type the Compose compiler cannot see into, and the immutable collections the bindings are
	// kept in and written to the preferences as.
	api(project(":values"))

	// Compose's own test harness: a window composed headless, and pressed and typed at as a user would.
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
}
