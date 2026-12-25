// A module that is a library of its own: one of these, each used apart from the others though they are built
// together. It has the libraries' group and version, and is published under its own name (`dev.primelibs:window`),
// with its sources, and with its test fixtures where it has them. A program that includes this build
// (`includeBuild("../primelibs")`) and asks for those coordinates is given the module as it is in the checkout;
// `./gradlew publishToMavenLocal` puts them where a build that includes nothing finds them.
plugins {
	id("prime.kotlin-jvm")
	`maven-publish`
}

group = "dev.primelibs"
version = "0.1.0"

java {
	withSourcesJar()
}

publishing {
	publications {
		create<MavenPublication>("library") {
			from(components["java"])
		}
	}
}
