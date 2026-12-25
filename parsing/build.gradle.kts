// Parser combinators: grammars made of small parsers, each a function from a text and a position to a value and the
// position after it, or to where and why it did not match. It knows nothing of what is parsed with it.
plugins {
	id("prime.library")
	id("prime.values")
}
