package prime.syntax

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList

/*
 * A language as a highlighter reads it: a line at a time, each line cut into tokens, and no more carried from one line
 * to the next than what the next begins inside of (a comment not yet ended, a string of several lines). That is all
 * of a language a line's colours depend on, so a line is read again only when it changed or when what it begins
 * inside of did, and a text of any length is read as far as it has to be and no further ([Highlighted]).
 */

/** What a stretch of a text is, in its language. */
enum class Kind {
	/** A word the language keeps for itself. */
	Keyword,

	/** A name of anything that is none of the kinds below. */
	Name,

	/** The name of a type. */
	Type,

	/** The name of a function, where it is declared or called. */
	Function,
	Number,

	/** The text of a string, or of a character, and the quotes around it. */
	String,

	/** What is written in a string and is not its text: an escaped character, or what opens and closes a template. */
	Escape,
	Comment,
	Operator,

	/** What sets things apart and means nothing by itself: brackets, commas. */
	Punctuation,
	Annotation,

	/** The name of a place to jump to. */
	Label,

	/** What is nothing in the language at all. */
	Invalid,
}

/**
 * The text from [from] to [until] of a line, counted from the line's start, is a [kind]; and [message] says what is
 * wrong with it, where something is (a string never closed is a string all the same).
 */
@Immutable
data class Token(
	val from: Int,
	val until: Int,
	val kind: Kind,
	val message: String? = null,
)

/** A line as it was read: its tokens, in the order they are in it and none over another, and the state at its end. */
@Immutable
data class Lexed<S : Any>(
	val tokens: ImmutableList<Token>,
	val state: S,
)

/**
 * A language, read a line at a time. [S] is what is known where a line begins: a value, equal to another (and of the
 * same hash) whenever a line that began in either would be read the same. A lexer keeps nothing itself, so lines are
 * read in any order and on any thread.
 */
@Immutable
interface Lexer<S : Any> {
	/** What is known where a text begins. */
	val start: S

	/** The line [text] (without its line feed), which begins in [state]. */
	fun line(text: CharSequence, state: S): Lexed<S>

	/**
	 * The state at the end of the line [text] alone: always that of [line], and here to be found for less by a lexer
	 * that can, since most lines of a long text are read for nothing else.
	 */
	fun end(text: CharSequence, state: S): S = line(text, state).state
}
