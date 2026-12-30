// Native functions as typed Kotlin functions, through the FFM API: a C function is declared once, as an interface
// whose one method is its signature, and both what the linker is told of it and what a call may pass and expect come
// from that declaration, so the two cannot disagree. What the linux, macos and window libraries' bindings are
// written with. Depends on nothing.
plugins {
	id("prime.library")
}

// The same tests where a binding is a proxy, as it is in a program compiled ahead of time (Library.bind).
val aheadTest = tasks.register<Test>("aheadTest") {
	description =
		"The tests, with functions bound as a program compiled ahead of time binds them."
	group = "verification"
	testClassesDirs =
		sourceSets.test
			.get()
			.output.classesDirs
	classpath = sourceSets.test.get().runtimeClasspath
	systemProperty("prime.ffi.ahead", "true")
}

tasks.check { dependsOn(aheadTest) }
