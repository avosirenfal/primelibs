// A text of any length as a value: a rope read by line and by character, the changes made to it, and where its words
// and characters begin and end. No Compose, no window.
plugins {
	id("prime.library")
	id("prime.values")
}

dependencies {
	// What is said of a type the Compose compiler cannot see into: a text is a value.
	api(project(":values"))
	api(libs.kotlinx.coroutines.core)

	testImplementation(libs.kotlinx.coroutines.test)
}
