// What is drawn onto a text: its colours, its notes, its hints, and the marks beside its lines, as values kept in
// step with the text as it changes.
plugins {
	id("prime.library")
	id("prime.compose")
}

dependencies {
	// The text the decorations are on, and the changes they follow.
	api(project(":text"))
}
