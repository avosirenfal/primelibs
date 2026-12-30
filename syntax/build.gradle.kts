// Highlighting: a text lexed as it changes, off the thread that draws, and its tokens made decorations. Kotlin's
// lexer is here; another language's is a lexer given to the same highlighter.
plugins {
	id("prime.library")
	id("prime.compose")
}

dependencies {
	api(project(":text"))
	api(project(":decoration"))
	// The threads a text is lexed on, which are the process's one pool's.
	implementation(project(":coroutines"))
	api(libs.kotlinx.coroutines.core)
	api(libs.kotlinx.collections.immutable)

	testImplementation(libs.kotlinx.coroutines.test)
	@OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
	testImplementation(compose.uiTest)
}
