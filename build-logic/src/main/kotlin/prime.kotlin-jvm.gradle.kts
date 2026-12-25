import prime.libs

// Every module: Kotlin on the one JDK the catalog names (libs.versions.toml: jdk), JUnit and kotlin.test for the
// tests, and the tests allowed to call native code through the FFM API (libc, SDL's): without the flag the JDK
// warns on the first downcall, and a later JDK refuses it.
//
// A test is told things from the command line by properties named for its module: `-Pui.screenshots=DIR` is the
// system property `ui.screenshots` in the tests of `ui`, and of no other module. No module's script says so again.
//
// It names no group and no version: those are a library's (prime.library) or a program's own.
plugins {
	id("org.jetbrains.kotlin.jvm")
}

kotlin {
	jvmToolchain(libs.version("jdk").toInt())
	// A warning is a mistake not yet made, or one made: none is let stand, in the modules or their tests.
	compilerOptions {
		allWarningsAsErrors.set(true)
	}
}

dependencies {
	testImplementation(platform(libs.library("junit-bom")))
	testImplementation(libs.library("junit-jupiter"))
	testImplementation(kotlin("test"))
	testRuntimeOnly(libs.library("junit-platform-launcher"))
}

tasks.withType<Test>().configureEach {
	useJUnitPlatform()
	jvmArgs("--enable-native-access=ALL-UNNAMED")
	// The JVM names files in the locale's encoding, so under a locale that is not UTF-8 (a bare container's POSIX one)
	// it cannot make a Path of a name like "Téléchargements". A desktop session's locale is UTF-8; the tests' is too.
	environment("LC_ALL", "C.UTF-8")
	for ((name, value) in providers.gradlePropertiesPrefixedBy("${project.name}.").get())
		systemProperty(name, value)
	testLogging {
		events("skipped", "failed")
		exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
	}
}
