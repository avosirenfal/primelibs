// Colour as it is chosen: a colour of eight bits a channel as it is written and kept (Rgb), a colour as light
// (LinearColour), and the ways of saying one in three numbers (ColourModel: red, green and blue; hue, saturation and
// value; OKLab; OKLCH), with the pictures a chooser shows of each. Nothing here draws: the chooser itself is `ui`'s.
plugins {
	id("prime.library")
	id("prime.values")
	id("org.jetbrains.kotlin.plugin.serialization")
}

dependencies {
	// A model's channels are a value: an immutable list of them.
	api(libs.kotlinx.collections.immutable)
	// A colour is written `#rrggbb` wherever a value that has one is written.
	api(libs.kotlinx.serialization.core)

	// A colour written as JSON, and read back.
	testImplementation(libs.kotlinx.serialization.json)
}
