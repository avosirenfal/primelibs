import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import prime.StabilityConf

// The Compose compiler over a module's sources, told what of other libraries' types are values: what these
// libraries say of them (compose-stability.conf, among these conventions' resources), and what the build applying
// this says besides, in a compose-stability.conf of its own at its root, where it has one. What the compiler then
// proves of each composable's parameters is checked in the compiled classes (the values library's test fixtures:
// Stability), which is told the same files by the system property `prime.stability.told`.
plugins {
	id("org.jetbrains.kotlin.plugin.compose")
}

val libraries =
	tasks.register<StabilityConf>("composeStabilityConf") {
		output = layout.buildDirectory.file("prime/compose-stability.conf")
	}

/** The program's own, beside the libraries': none where it has none. */
val own =
	rootProject.layout.projectDirectory
		.file("compose-stability.conf")
		.takeIf { it.asFile.isFile }

/** The files Compose is told by. */
val told =
	objects.fileCollection().from(
		libraries.flatMap {
			it.output
		},
		listOfNotNull(own),
	)

composeCompiler {
	stabilityConfigurationFiles.add(libraries.flatMap { it.output })
	own?.let { stabilityConfigurationFiles.add(it) }
}

tasks.withType<KotlinCompilationTask<*>>().configureEach {
	dependsOn(libraries)
}

tasks.withType<Test>().configureEach {
	inputs
		.files(told)
		.withPropertyName("stabilityTold")
		.withPathSensitivity(PathSensitivity.NONE)
	systemProperty("prime.stability.told", told.files.joinToString(File.pathSeparator))
}
