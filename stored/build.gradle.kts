// A value kept in a file, and how the file stays whole: it is only ever read, changed and written as one step, under
// a lock among threads and among processes, by a rename over the old file, so that no reader finds half of one and
// no writer undoes another's change (Stored, OnDisk, Snapshot). What the bytes say is a Format's to know: text,
// lines, or JSON as kotlinx.serialization writes a type. And a folder that names are found in and never out of
// (Within), for a file named by a script or at a console.
plugins {
	id("prime.library")
	id("prime.values")
	id("org.jetbrains.kotlin.plugin.serialization")
}

dependencies {
	// The state a stored value is handed to its readers as.
	api(libs.kotlinx.coroutines.core)
	// JSON, for a file that is a serializable type's.
	api(libs.kotlinx.serialization.json)
	// What is said of a held value, for a window that is given one (@Handle).
	api(project(":values"))
	// A file's lock among this process's threads, and what a held value publishes.
	implementation(project(":concurrent"))

	testImplementation(libs.kotlinx.coroutines.test)
}
