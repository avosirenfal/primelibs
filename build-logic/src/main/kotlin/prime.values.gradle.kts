import org.gradle.api.artifacts.ExternalModuleDependency
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import prime.libs

// A module of values that windows show, and that draws nothing itself: a program's preferences, what it keeps in
// files, what it is told by the desktop. The Compose compiler is run over it all the same, so that what it proves of
// each class (a value, of vals that are values) is known to the windows that show one, and is not taken on trust. Its
// runtime is needed only to compile: what the compiler adds to the classes is annotations and fields of its own, and
// nothing is called, so a daemon and a command line run without it.
plugins {
	id("prime.kotlin-jvm")
	id("prime.compose-stability")
}

// The runtime's classes alone, and none of what it depends on: the compiler needs them to run, and nothing here uses
// the runtime itself. Taking what it depends on would take the versions it asks for (an older kotlinx-coroutines), not
// the ones the build names, which a module of no dependencies of its own would then be built against. Every source
// set is compiled by it (the tests, and test fixtures where there are any), and each needs the same.
sourceSets.configureEach {
	for (runtime in listOf("compose-runtime", "compose-runtime-annotation"))
		dependencies.addProvider<MinimalExternalModuleDependency, ExternalModuleDependency>(
			compileOnlyConfigurationName,
			libs.library(runtime),
		) {
			isTransitive = false
		}
}
