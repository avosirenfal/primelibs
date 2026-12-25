// Where something drawn on a canvas is looked at from: a viewport as a value, with the arithmetic of panning and
// zooming it, and an area that is panned by dragging and zoomed by the wheel, which anything can be drawn in.
plugins {
	id("prime.library")
	id("prime.compose")
}

dependencies {
	// The palette the area is drawn on, and how far a notch of the wheel goes, as the user has set it.
	api(project(":ui"))
	// The chords a drag is begun with: a mouse button, as the user has bound them.
	api(project(":keys"))

	// Compose's own test harness: the area composed headless, and dragged and scrolled as a user would.
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
}
