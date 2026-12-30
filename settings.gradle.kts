pluginManagement {
	// The build's conventions and the plugins they bring (see build-logic/build.gradle.kts).
	includeBuild("build-logic")
	repositories {
		// Google's mirror of Maven Central first: the same artifacts, served from its CDN. Then Google's own
		// repository, and Maven Central itself last, for anything the mirror has not caught up with: Maven Central
		// limits how often it is asked, and refuses (429) a build that asks it for everything. Keep in step with
		// dependencyResolutionManagement below and build-logic/settings.gradle.kts: a settings script cannot share a
		// repository list with its pluginManagement block.
		maven("https://maven-central.storage-download.googleapis.com/maven2/") {
			name = "GoogleMavenCentralMirror"
		}
		gradlePluginPortal()
		google()
		mavenCentral()
	}
}

plugins {
	// Provisions the JDK the modules compile for (libs.versions.toml: jdk) when none is installed. A settings
	// plugin cannot take its version from the catalog, so it is the one version that lives here.
	id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
	// Every module resolves from these and only these: a repositories block in a module script fails the build.
	repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
	repositories {
		maven("https://maven-central.storage-download.googleapis.com/maven2/") {
			name = "GoogleMavenCentralMirror"
		}
		google()
		mavenCentral()
	}
}

rootProject.name = "primelibs"

// Each of these is a library of its own (README.md says what each is, and what it stands on). They are listed
// from what depends on nothing to what depends on most.
include(
	// The JVM and the machine: nothing here knows of a window.
	":ffi",
	":concurrent",
	":coroutines",
	":memory",
	":values",
	":stored",
	":platform",
	":parsing",
	":colour",
	":cli",
	// The platforms, each through the FFM API, and what speaks to a desktop without a window.
	":linux",
	":macos",
	":dbus",
	":ebpf",
	":ebpf-loader",
	// Windows, and what a window needs of its desktop.
	":window",
	":appearance",
	// What is drawn in a window.
	":ui",
	":keys",
	":settings",
	// Text, and the editor it is written in.
	":text",
	":decoration",
	":syntax",
	":editor",
	// Other parts drawn on a canvas of their own.
	":viewport",
	":treeview",
	":gpu",
	// What is checked of all of them together, and the rules of the lint: neither is a library.
	":checks",
	":ktlint-rules",
)
