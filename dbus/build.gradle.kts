// D-Bus: a connection over the bus's Unix socket (the handshake and the bus's Hello made as it opens), messages as
// immutable data, and bodies encoded and decoded by kotlinx.serialization, their signatures worked out from the
// Kotlin types so none is written by hand. It declares no messages of its own beyond the bus's plumbing: what to
// call and what to listen for is the user's to declare. Its test fixtures start a private bus for a test.
plugins {
	id("prime.library")
	id("org.jetbrains.kotlin.plugin.serialization")
	`java-test-fixtures`
}

dependencies {
	api(libs.kotlinx.serialization.core)
	api(libs.kotlinx.coroutines.core)
	// State shared between threads, each kind as the type that says what it guarantees (Guarded, Published).
	implementation(project(":concurrent"))
	// The threads served methods and writes run on, which are the process's one pool's, and what a handler threw
	// made a value.
	implementation(project(":coroutines"))

	testImplementation(libs.kotlinx.coroutines.test)
	testFixturesImplementation(platform(libs.junit.bom))
	testFixturesImplementation(libs.junit.jupiter)
}
