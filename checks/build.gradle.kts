// What is held of all the libraries at once, which no one of them can hold of itself: that no composable anywhere in
// them is given something it compares by which object it is (a value made afresh would compose it again every time),
// and that what is said of a type the Compose compiler cannot see into is so. It is no library: nothing is published
// from here, and a program makes the same check over itself and these with the `values` library's fixture.
plugins {
	id("prime.kotlin-jvm")
	id("prime.compose")
}

dependencies {
	// Every library with a composable or a value in it.
	testImplementation(project(":values"))
	testImplementation(project(":stored"))
	testImplementation(project(":platform"))
	testImplementation(project(":colour"))
	testImplementation(project(":window"))
	testImplementation(project(":appearance"))
	testImplementation(project(":ui"))
	testImplementation(project(":keys"))
	testImplementation(project(":settings"))
	testImplementation(project(":text"))
	testImplementation(project(":decoration"))
	testImplementation(project(":syntax"))
	testImplementation(project(":editor"))
	testImplementation(project(":viewport"))
	testImplementation(project(":treeview"))
	testImplementation(project(":gpu"))
	testImplementation(testFixtures(project(":values")))
}
