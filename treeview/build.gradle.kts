// A tree drawn on a canvas: a forest laid out across or down, looked at through a viewport that is panned and zoomed.
// The viewport is its own part: anything drawn on a canvas can be looked at through it.
plugins {
	id("prime.library")
	id("prime.compose")
}

tasks.test {
	// `-Ptreeview.screenshots=DIR` has the drawn tests write their renders there.
	providers.gradleProperty("treeview.screenshots").orNull?.let {
		systemProperty("treeview.screenshots", it)
	}
}

dependencies {
	// The palette, the type and the spacing the tree is drawn with, the ring that shows where the keyboard is, and
	// through it the immutable collections a forest is given in.
	api(project(":ui"))
	// The chords a drag is begun with: a mouse button or a key, as the user has bound them.
	api(project(":keys"))
	// Where the tree is looked at from, which is its owner's to keep.
	api(project(":viewport"))

	// Compose's own test harness: the tree composed headless, and clicked, dragged and typed at as a user would.
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
}
