// A module that is a library of its own: one of these, each used apart from the others though they are built
// together. It has the libraries' group and version, so that a program that includes this build
// (`includeBuild(primelibs)`, README.md) and asks for `dev.primelibs:window` is given the module as it is in that
// checkout, built from source with the program. Nothing is published anywhere: a program pins the revision of the
// libraries it is built with as an input of its flake.
plugins {
	id("prime.kotlin-jvm")
}

group = "dev.primelibs"
version = "0.1.0"
