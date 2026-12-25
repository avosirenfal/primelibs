// The text editor: a text of any length shown, wrapped and decorated, and what the user does to it said.
plugins {
	id("prime.library")
	id("prime.compose")
}

tasks.test {
	// `-Peditor.screenshots=DIR` has the screenshot tests write their renders there.
	providers.gradleProperty("editor.screenshots").orNull?.let {
		systemProperty("editor.screenshots", it)
	}
}

dependencies {
	// The palette, the type and the scrollbars the editor is drawn with.
	api(project(":ui"))
	// The text it shows, and the changes it says were made to it.
	api(project(":text"))
	// What is drawn onto the text: its colours, its notes, its hints, the marks beside its lines.
	api(project(":decoration"))
	// Which platform this is: which keys step over words, and which make shortcuts.
	implementation(project(":platform"))

	// A real highlighter's decorations, for a picture of a program as an application colours one.
	testImplementation(project(":syntax"))
	// Compose's own test harness: the editor composed headless, and typed at as a user would.
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
}
