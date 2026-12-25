// The modules configure themselves through the conventions in build-logic (prime.library and friends); the root
// only lints. Nothing here reaches into a module, which is what lets Gradle configure and run them in parallel and
// cache the configuration.
plugins {
	id("prime.ktlint")
}
