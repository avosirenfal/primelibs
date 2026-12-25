// What a value is, to Compose: the two things a program says of a type the Compose compiler cannot work out for
// itself (@Value, @Handle), the immutable collections values are made of with how kotlinx.serialization writes each,
// and, as test fixtures, the check that what is said is so and that no composable is given anything it compares by
// which object it is (Stability). A library whose values a window shows applies `prime.values`, and a program's
// tests run the check over all of its classes at once.
plugins {
	id("prime.library")
	id("prime.values")
	`java-test-fixtures`
}

dependencies {
	api(libs.kotlinx.collections.immutable)
	api(libs.kotlinx.serialization.core)

	testFixturesImplementation(kotlin("test"))
}
