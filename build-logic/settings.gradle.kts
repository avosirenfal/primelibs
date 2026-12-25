// The build's own conventions (see build.gradle.kts here). It shares the version catalog with the main build.
// Both repository lists are the main build's (settings.gradle.kts there): Google's mirror of Maven Central, then
// Google's own repository, and Maven Central itself last. Without its own pluginManagement this build would fetch
// its plugins (kotlin-dsl and the Kotlin compiler it brings) from the plugin portal alone.
//
// A program that depends on these libraries may include this build too (`pluginManagement { includeBuild(
// "../primelibs/build-logic") }`) and apply the same conventions, in place of a copy of them: its name is its own,
// so that it does not collide with a build-logic the program still has.
pluginManagement {
	repositories {
		maven("https://maven-central.storage-download.googleapis.com/maven2/") {
			name = "GoogleMavenCentralMirror"
		}
		gradlePluginPortal()
		google()
		mavenCentral()
	}
}

dependencyResolutionManagement {
	repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
	repositories {
		maven("https://maven-central.storage-download.googleapis.com/maven2/") {
			name = "GoogleMavenCentralMirror"
		}
		gradlePluginPortal()
		google()
		mavenCentral()
	}
	versionCatalogs {
		create("libs") {
			from(files("../gradle/libs.versions.toml"))
		}
	}
}

rootProject.name = "prime-build-logic"
