// Coroutines, and what work shares through them: one pool sized to leave the frame thread a core (Pool), work that is
// stopped from outside and still answers with what it did (Stop), the one place an exception becomes a value
// (attempted), and work that may never come back from the system kept from taking the rest with it (Lanes). Nothing
// here is prime.concurrent's, which is for programs that share threads without coroutines; a program uses one.
plugins {
	id("prime.library")
}

dependencies {
	api(libs.kotlinx.coroutines.core)
	api(libs.kotlinx.collections.immutable)

	testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
	testLogging {
		events("failed")
		showStandardStreams = false
	}
}
