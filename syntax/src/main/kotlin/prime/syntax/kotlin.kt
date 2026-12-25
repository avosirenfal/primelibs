package prime.syntax

import prime.syntax.Kotlin.Open
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/*
 * Kotlin, as far as its colours go: its words, names, numbers, strings and comments, told apart a character at a
 * time with no more known of a line than what it begins inside of. Nothing here knows what a name is the name of,
 * so a type is a name that begins with a capital and a function a name with a bracket after it; and the words Kotlin
 * keeps only in some places (`data`, `open`, `get`) are told from names by what is next to them, which is right
 * nearly always and wrong now and then.
 *
 * What a line can begin inside of is kept as what was opened and not yet closed, the outermost first: a comment
 * (in which comments nest), a string of several lines, and a template (`${…}`) in a string, whose code may open any
 * of these again. So a template that goes over lines is read as code on each, in a string of either kind.
 */

private const val UNCLOSED_STRING = "This string is not closed"
private const val UNCLOSED_CHARACTER = "This character is not closed"
private const val EMPTY_CHARACTER = "There is no character between these quotes"
private const val LONG_CHARACTER = "There is more than one character between these quotes"
private const val UNCLOSED_NAME = "This name is not closed"
private const val NO_ESCAPE = "There is no such escape"
private const val NO_NUMBER = "This is no number"
private const val NOTHING = "This is nothing in Kotlin"

private const val DECIMAL = "0123456789"
private const val HEX = "0123456789abcdefABCDEF"
private const val BINARY = "01"

/** What is an operator, the longer before the shorter that begin as they do. */
private val OPERATORS =
	"=== !== ..< == != <= >= && || ++ -- += -= *= /= %= -> ?: ?. !! :: .. + - * / % = < > ! ? &"
		.split(' ')

private const val PUNCTUATION = "()[]{},;.:"

private fun words(all: String): Set<String> = all.split(' ').toSet()

/** The words that say something of what is declared after them, and are names nowhere anyone writes them. */
private val MODIFIERS =
	words(
		"abstract companion crossinline infix inline internal lateinit noinline override " +
			"private protected public reified sealed suspend tailrec vararg",
	)

/** The words that are never names, and those that might be and never are. */
private val KEPT =
	MODIFIERS +
		words(
			"as break catch class constructor continue do else false finally for fun if " +
				"import in interface is null object package return super this throw true " +
				"try typealias typeof val var when while",
		)

/** The words that are kept only before what they say something of, and are names anywhere else. */
private val SOFT =
	words(
		"actual annotation const data enum expect external final inner open operator value",
	)

/** What a [SOFT] word is kept before: a word that declares, or another that says something of what is declared. */
private val DECLARING =
	MODIFIERS + SOFT +
		words("class constructor fun get interface object set typealias val var")

/** The words that are kept only before a name. */
private val LEADING = words("by out where")

/** The words that begin what gets or sets a property, where they begin a line or come after a modifier. */
private val ACCESSING = words("get set")

/** The words a label is written right after: where to jump to, or which `this` is meant. */
private val LABELLED = words("break continue return super this")

private fun Char.startsName(): Boolean = isLetter() || this == '_'

private fun Char.continuesName(): Boolean = isLetterOrDigit() || this == '_'

/** Kotlin. */
object Kotlin : Lexer<PersistentList<Open>> {
	/** Something opened and not closed where a line ends, which the next line begins inside of. */
	sealed interface Open {
		/** A block comment, with [depth] of them opened: one inside another closes with its own end. */
		data class Comment(
			val depth: Int,
		) : Open

		/** A string between three quotes, which goes on until the next three. */
		data object Raw : Open

		/** A string between two quotes: its line ends it, unless a template in it is open there. */
		data object Quoted : Open

		/** A `${…}` in the string under it, with [braces] opened in its code and not closed. */
		data class Template(
			val braces: Int,
		) : Open
	}

	/** Plain code, inside of nothing. */
	override val start: PersistentList<Open> = persistentListOf()

	override fun line(
		text: CharSequence,
		state: PersistentList<Open>,
	): Lexed<PersistentList<Open>> {
		val tokens = ArrayList<Token>()
		val end = Line(text, state, tokens).read()

		return Lexed(tokens.toImmutableList(), end)
	}

	override fun end(text: CharSequence, state: PersistentList<Open>): PersistentList<Open> =
		Line(text, state, null).read()
}

/**
 * A line being read: where in [text] it has been read to, and what is open there. Every choice of how far to read is
 * made from the text alone, so the line ends in the same state whether or not its tokens are kept.
 */
private class Line(
	private val text: CharSequence,
	private val begun: PersistentList<Open>,
	/** Where its tokens are put: nowhere, where it is read for the state at its end alone. */
	private val tokens: MutableList<Token>?,
) {
	/** What is open where it has been read to, the outermost first. */
	private var open = begun

	/** Where it has been read to. */
	private var at = 0

	fun read(): PersistentList<Open> {
		while (at < text.length)
			when (val top = open.lastOrNull()) {
				is Open.Comment -> comment(top, at)
				Open.Raw -> string(raw = true, from = at)
				Open.Quoted -> string(raw = false, from = at)
				is Open.Template, null -> code(top)
			}

		if (open.lastOrNull() == Open.Quoted) {
			closed()
			wrong(UNCLOSED_STRING)
		}

		// The state it began in itself, where it ends as it began: lines that end alike then share one value.
		return if (open == begun)
			begun
		else
			open
	}

	/** What was read from [from] to here is a [kind]. */
	private fun put(from: Int, kind: Kind, message: String? = null) {
		if (at > from)
			tokens?.add(Token(from, at, kind, message))
	}

	/** The last token read is wrong, as [message] says. */
	private fun wrong(message: String) {
		tokens?.run {
			if (isNotEmpty())
				set(lastIndex, last().copy(message = message))
		}
	}

	private fun opened(what: Open) {
		open = open.adding(what)
	}

	private fun closed() {
		open = open.removingAt(open.size - 1)
	}

	/** What is open innermost is [what] instead. */
	private fun become(what: Open) {
		open = open.replacingAt(open.size - 1, what)
	}

	private fun has(char: Char, at: Int): Boolean = at < text.length && text[at] == char

	private fun among(chars: String, at: Int): Boolean =
		at < text.length && text[at] in chars

	private fun named(at: Int): Boolean = at < text.length && text[at].startsName()

	/** Past the character here: both halves of one that is two code units, so no token ends inside one. */
	private fun step() {
		at +=
			if (text[at].isHighSurrogate() && at + 1 < text.length)
				2
			else
				1
	}

	/** Past the rest of a name. */
	private fun name() {
		while (at < text.length && text[at].continuesName())
			at++
	}

	/** How many quotes there are here, one after another. */
	private fun quotes(): Int {
		var until = at

		while (has('"', until))
			until++

		return until - at
	}

	/** The comment [inside] of, which began at [from] on this line, to where it closes or the line ends. */
	private fun comment(inside: Open.Comment, from: Int) {
		var depth = inside.depth

		while (at < text.length && depth > 0)
			when {
				text[at] == '/' && has('*', at + 1) -> {
					depth++
					at += 2
				}
				text[at] == '*' && has('/', at + 1) -> {
					depth--
					at += 2
				}
				else -> at++
			}

		put(from, Kind.Comment)
		when (depth) {
			inside.depth -> Unit
			0 -> closed()
			else -> become(Open.Comment(depth))
		}
	}

	/**
	 * The string open here, whose text not yet told begins at [from], to where it closes, a template opens in it, or
	 * the line ends.
	 */
	private fun string(raw: Boolean, from: Int) {
		var piece = from

		while (at < text.length) {
			val char = text[at]

			when {
				char == '"' && !raw -> {
					at++
					put(piece, Kind.String)
					closed()

					return
				}
				// Three quotes or more close it: all but the last three are its text.
				char == '"' -> {
					val quotes = quotes()

					at += quotes
					if (quotes >= 3) {
						put(piece, Kind.String)
						closed()

						return
					}
				}
				char == '\\' && !raw -> {
					put(piece, Kind.String)
					escape()
					piece = at
				}
				char == '$' && has('{', at + 1) -> {
					put(piece, Kind.String)
					piece = at
					at += 2
					put(piece, Kind.Escape)
					opened(Open.Template(0))

					return
				}
				char == '$' && named(at + 1) -> {
					put(piece, Kind.String)
					piece = at
					at++
					put(piece, Kind.Escape)
					word(template = true)
					piece = at
				}
				else -> at++
			}
		}

		put(piece, Kind.String)
	}

	/** A backslash and what it escapes. */
	private fun escape() {
		val from = at
		var known = false

		at++
		when {
			at == text.length -> Unit
			text[at] == 'u' -> {
				at++
				while (at - from < 6 && among(HEX, at))
					at++
				known = at - from == 6
			}
			else -> {
				known = text[at] in "tbnr'\"\\$"
				step()
			}
		}
		put(from, Kind.Escape, NO_ESCAPE.takeUnless { known })
	}

	/** A character between single quotes: one character, or one escape. */
	private fun character() {
		val from = at

		at++
		when {
			at == text.length -> put(from, Kind.String, UNCLOSED_CHARACTER)
			text[at] == '\\' -> {
				put(from, Kind.String)
				escape()

				val closing = at

				if (has('\'', at)) {
					at++
					put(closing, Kind.String)
				} else {
					wrong(UNCLOSED_CHARACTER)
				}
			}
			text[at] == '\'' -> {
				at++
				put(from, Kind.String, EMPTY_CHARACTER)
			}
			else -> {
				step()

				val closing = text.indexOf('\'', at)

				when {
					closing == at -> {
						at++
						put(from, Kind.String)
					}
					// No quote after it on the line: the quote alone is wrong, and what follows is read as code.
					closing < 0 -> {
						at = from + 1
						put(from, Kind.String, UNCLOSED_CHARACTER)
					}
					else -> {
						at = closing + 1
						put(from, Kind.String, LONG_CHARACTER)
					}
				}
			}
		}
	}

	/** Digits here, and the underscores between them: whether there are any, with no underscore at either end. */
	private fun digits(among: String): Boolean {
		val from = at

		while (among(among, at) || has('_', at))
			at++

		return at > from && text[from] != '_' && text[at - 1] != '_'
	}

	private fun number() {
		val from = at
		val based = text[at] == '0' && among("xXbB", at + 1)
		var real = text[at] == '.'
		var sound = true

		if (based) {
			val digits = if (text[at + 1] in "xX") HEX else BINARY

			at += 2
			sound = digits(digits)
		} else {
			if (!real)
				sound = digits(DECIMAL)
			if (has('.', at) && among(DECIMAL, at + 1)) {
				at++
				sound = digits(DECIMAL) && sound
				real = true
			}

			val exponent = at + if (among("+-", at + 1)) 2 else 1

			if (among("eE", at) && among(DECIMAL, exponent)) {
				at = exponent
				sound = digits(DECIMAL) && sound
				real = true
			}
		}

		val counted = at

		// What says how it is kept: unsigned and long for a whole number, a float for any that is not hex or binary.
		if (!real) {
			if (among("uU", at))
				at++
			if (has('L', at))
				at++
		}
		if (at == counted && !based && among("fF", at))
			at++

		val ended = at

		// Whatever is written right against a number is part of what is wrong with it.
		name()
		put(from, Kind.Number, NO_NUMBER.takeUnless { sound && at == ended })
	}

	/** The word after the blanks here: none, where there are no blanks or no word after them. */
	private fun following(): String? {
		var from = at

		while (from < text.length && text[from].isWhitespace())
			from++

		var until = from

		while (until < text.length && text[until].continuesName())
			until++

		return if (from > at && until > from)
			text.substring(from, until)
		else
			null
	}

	/** Whether nothing but blanks is before [until] on the line. */
	private fun leads(until: Int): Boolean = (0 until until).all { text[it].isWhitespace() }

	/** The first character after the blanks here: none, where the line ends with them. */
	private fun ahead(): Char? =
		(at until text.length).firstOrNull { !text[it].isWhitespace() }?.let { text[it] }

	/** Whether the word from [from] to here, `get` or `set`, begins what gets or sets a property. */
	private fun accesses(from: Int): Boolean {
		val modified =
			tokens?.lastOrNull()?.let {
				it.kind == Kind.Keyword && text.substring(it.from, it.until) in MODIFIERS
			} == true

		return (modified || leads(from)) && (has('(', at) || ahead() == null)
	}

	/** What kind of word [word] is, which is from [from] to here. */
	private fun kind(word: String, from: Int): Kind =
		when {
			word in KEPT -> Kind.Keyword
			word in SOFT && following() in DECLARING -> Kind.Keyword
			word in LEADING && following()?.first()?.startsName() == true -> Kind.Keyword
			word in ACCESSING && accesses(from) -> Kind.Keyword
			word == "init" && leads(from) && ahead() == '{' -> Kind.Keyword
			word.first().isUpperCase() -> Kind.Type
			has('(', at) -> Kind.Function
			else -> Kind.Name
		}

	/** A name or a word of the language; after the `$` of a [template], a name or `this`. */
	private fun word(template: Boolean = false) {
		val from = at

		if (text[at] == '`') {
			// Between backticks anything is a name.
			val closing = text.indexOf('`', at + 1)

			if (closing < 0) {
				at++
				put(from, Kind.Invalid, UNCLOSED_NAME)

				return
			}
			at = closing + 1
		} else {
			name()
		}

		when {
			template ->
				put(
					from,
					if (at - from == 4 && text.startsWith("this", from))
						Kind.Keyword
					else
						Kind.Name,
				)
			// A name with an `@` right after it names a place to jump to.
			has('@', at) && text.substring(from, at) !in KEPT -> {
				at++
				put(from, Kind.Label)
			}
			tokens != null -> put(from, kind(text.substring(from, at), from))
		}
	}

	/** An `@` and the name after it: an annotation, or a label where it says where to jump to. */
	private fun marked() {
		val from = at
		var before = from

		while (before > 0 && text[before - 1].continuesName())
			before--

		at++
		when {
			// Before the bracket around several annotations.
			has('[', at) -> put(from, Kind.Annotation)
			!named(at) -> put(from, Kind.Invalid, NOTHING)
			text.substring(before, from) in LABELLED -> {
				name()
				put(from, Kind.Label)
			}
			else -> {
				name()
				// What it is an annotation of (`@get:`), and the packages its name is in.
				if (has(':', at) && named(at + 1)) {
					at++
					name()
				}
				while (has('.', at) && named(at + 1)) {
					at++
					name()
				}
				put(from, Kind.Annotation)
			}
		}
	}

	/** An operator, a mark of punctuation, or something that is neither and nothing else. */
	private fun symbol() {
		val from = at
		val operator = OPERATORS.firstOrNull { text.startsWith(it, at) }

		when {
			operator != null -> {
				at += operator.length
				put(from, Kind.Operator)
			}
			text[at] in PUNCTUATION -> {
				at++
				put(from, Kind.Punctuation)
			}
			else -> {
				step()
				put(from, Kind.Invalid, NOTHING)
			}
		}
	}

	/** Code, in the template it is [inside] of if it is in one, until something opens or closes or the line ends. */
	private fun code(inside: Open.Template?) {
		val entered = open

		while (at < text.length && open === entered) {
			val char = text[at]
			val from = at

			when {
				char.isWhitespace() -> at++
				char == '/' && has('/', at + 1) -> {
					at = text.length
					put(from, Kind.Comment)
				}
				char == '/' && has('*', at + 1) ->
					Open.Comment(1).let {
						at += 2
						opened(it)
						comment(it, from)
					}
				char == '"' ->
					(quotes() >= 3).let { raw ->
						at += if (raw) 3 else 1
						opened(if (raw) Open.Raw else Open.Quoted)
						string(raw, from)
					}
				char == '\'' -> character()
				char in DECIMAL || (char == '.' && among(DECIMAL, at + 1)) -> number()
				char.startsName() || char == '`' -> word()
				char == '@' -> marked()
				char == '{' -> {
					at++
					put(from, Kind.Punctuation)
					if (inside != null)
						become(Open.Template(inside.braces + 1))
				}
				// The brace that closes a template is part of the template, as the `${` that opened it is.
				char == '}' && inside != null -> {
					at++
					if (inside.braces == 0) {
						put(from, Kind.Escape)
						closed()
					} else {
						put(from, Kind.Punctuation)
						become(Open.Template(inside.braces - 1))
					}
				}
				// Nothing else opens or closes anything: it is told apart only where it is to be coloured.
				tokens == null -> at++
				else -> symbol()
			}
		}
	}
}
