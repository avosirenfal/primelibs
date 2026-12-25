package prime.syntax

import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Kotlin read a line at a time: what each stretch of it is told to be, and what a line is left inside of. */
class KotlinTest {
	private val keyword = Kind.Keyword
	private val name = Kind.Name
	private val type = Kind.Type
	private val function = Kind.Function
	private val number = Kind.Number
	private val string = Kind.String
	private val escape = Kind.Escape
	private val comment = Kind.Comment
	private val operator = Kind.Operator
	private val mark = Kind.Punctuation
	private val annotation = Kind.Annotation
	private val label = Kind.Label
	private val invalid = Kind.Invalid

	/** The lines of [code] read one after another: each with its tokens, and the state the last ended in. */
	private fun lexed(code: String): Pair<List<Pair<String, Token>>, List<Kotlin.Open>> {
		var state = Kotlin.start
		val tokens =
			code.split('\n').flatMap { line ->
				val lexed = Kotlin.line(line, state)

				state = lexed.state
				lexed.tokens.map { line.substring(it.from, it.until) to it }
			}

		return tokens to state
	}

	/** Each token of [code]: its text, and what kind it is. */
	private fun read(code: String): List<Pair<String, Kind>> =
		lexed(code).first.map { (text, token) -> text to token.kind }

	/** Each token of [code] that is wrong: its text, and what is said of it. */
	private fun wrong(code: String): List<Pair<String, String?>> =
		lexed(code).first.filter { it.second.message != null }.map { (text, token) ->
			text to token.message
		}

	/** What [code] ends inside of. */
	private fun left(code: String): List<Kotlin.Open> = lexed(code).second

	@Test
	fun wordsNamesTypesAndFunctionsAreToldApart() {
		assertEquals(
			listOf(
				"fun" to keyword,
				"main" to function,
				"(" to mark,
				"args" to name,
				":" to mark,
				"Array" to type,
				"<" to operator,
				"String" to type,
				">" to operator,
				")" to mark,
				"{" to mark,
			),
			read("fun main(args: Array<String>) {"),
		)
		assertEquals(
			listOf(
				"val" to keyword,
				"list" to name,
				"=" to operator,
				"listOf" to function,
				"(" to mark,
				"Foo" to type,
				"(" to mark,
				"1" to number,
				")" to mark,
				"," to mark,
				"Bar" to type,
				"." to mark,
				"baz" to function,
				"(" to mark,
				")" to mark,
				")" to mark,
			),
			read("val list = listOf(Foo(1), Bar.baz())"),
		)
		assertEquals(
			listOf(
				"fun" to keyword,
				"`a b`" to function,
				"(" to mark,
				")" to mark,
				"=" to operator,
				"`c`" to name,
				"?:" to operator,
				"x" to name,
				"!!" to operator,
			),
			read("fun `a b`() = `c` ?: x!!"),
		)
	}

	@Test
	fun aWordKeptOnlyInSomePlacesIsANameInOthers() {
		assertEquals(
			listOf("data", "class", "val", "private", "val").map { it to keyword },
			read("data class Point(val x: Int, private val value: Long = 0L)").filter {
				it.second == keyword
			},
		)
		assertEquals(
			listOf(
				"val" to keyword,
				"data" to name,
				"=" to operator,
				"open" to function,
				"(" to mark,
				"value" to name,
				")" to mark,
			),
			read("val data = open(value)"),
		)
		assertEquals(
			listOf("var", "private", "set", "get").map { it to keyword },
			read("var size: Int = 0\n\tprivate set\n\tget() = field").filter {
				it.second == keyword
			},
		)
		assertEquals(
			listOf("list" to name, "." to mark, "get" to function),
			read("list.get(0)").take(3),
		)
		assertEquals(
			listOf("val", "by").map { it to keyword },
			read("val x by lazy { 1 }").filter { it.second == keyword },
		)
		assertEquals(
			listOf("class" to keyword, "out" to keyword),
			read("class Box<out T : Any>").filter { it.second == keyword },
		)
		assertEquals(
			listOf("init" to keyword, "{" to mark),
			read("\tinit {"),
		)
		assertEquals(listOf("init" to function), read("init()").take(1))
	}

	@Test
	fun numbersAreNumbersInEveryWayTheyAreWritten() {
		val written = "1 42L 0xFF_FFu 0b1010 1_000_000 3.14 2.5e-3f .5 1e10 7uL 1F 0XabL"

		assertEquals(written.split(' ').map { it to number }, read(written))
		assertEquals(emptyList<Pair<String, String?>>(), wrong(written))
		assertEquals(
			listOf("1" to number, ".." to operator, "5" to number, "..<" to operator),
			read("1..5..<").take(4),
		)
		assertEquals(
			listOf("1" to number, "." to mark, "plus" to function),
			read("1.plus(2)").take(3),
		)

		for (no in listOf("0x", "1_", "12abc", "0b12", "1.5L", "0x_1"))
			assertEquals(listOf(no to "This is no number"), wrong(no))
	}

	@Test
	fun aStringIsItsTextItsEscapesAndItsTemplates() {
		assertEquals(
			listOf(
				"\"a" to string,
				"\\n" to escape,
				"$" to escape,
				"name" to name,
				" " to string,
				"\${" to escape,
				"x" to name,
				"." to mark,
				"y" to name,
				"}" to escape,
				" b" to string,
				"\\u00e9" to escape,
				"\"" to string,
			),
			read("\"a\\n\$name \${x.y} b\\u00e9\""),
		)
		assertEquals(
			listOf("\"" to string, "$" to escape, "this" to keyword, " $ 5\"" to string),
			read("\"\$this $ 5\""),
		)
		assertEquals(
			listOf("\\q" to "There is no such escape", "\\u12" to "There is no such escape"),
			wrong("\"\\q \\u12 \""),
		)
	}

	@Test
	fun aTemplateHoldsCodeWithBracesAndStringsOfItsOwn() {
		val code = "\"\${ if (a) { \"in \${b}\" } else \"}\" }!\""

		assertEquals(
			listOf(
				"\"" to string,
				"\${" to escape,
				"if" to keyword,
				"(" to mark,
				"a" to name,
				")" to mark,
				"{" to mark,
				"\"in " to string,
				"\${" to escape,
				"b" to name,
				"}" to escape,
				"\"" to string,
				"}" to mark,
				"else" to keyword,
				"\"}\"" to string,
				"}" to escape,
				"!\"" to string,
			),
			read(code),
		)
		assertEquals(Kotlin.start, left(code))
		assertEquals(emptyList<Pair<String, String?>>(), wrong(code))
	}

	@Test
	fun aTemplateGoesOverLinesInAStringOfEitherKind() {
		val code = "val s = \"\${\n\tx + 1\n}\" + 2"

		assertEquals(
			listOf("\"" to string, "\${" to escape, "x" to name, "+" to operator) +
				listOf("1" to number, "}" to escape, "\"" to string, "+" to operator) +
				listOf("2" to number),
			read(code).drop(3),
		)
		assertEquals(
			listOf(Kotlin.Open.Quoted, Kotlin.Open.Template(0)),
			left("val s = \"\${"),
		)
		assertEquals(
			listOf(Kotlin.Open.Raw, Kotlin.Open.Template(1), Kotlin.Open.Comment(2)),
			left("\"\"\"a \${ f { /* /* "),
		)
		assertEquals(Kotlin.start, left("\"\"\"a \${ f { /* /* \n*/ */ } }\"\"\""))
	}

	@Test
	fun charactersAreOneCharacterOrOneEscape() {
		assertEquals(
			listOf("'a'" to string, "'" to string, "\\n" to escape, "'" to string) +
				listOf("'" to string, "\\u0041" to escape, "'" to string, "'\"'" to string),
			read("'a' '\\n' '\\u0041' '\"'"),
		)
		assertEquals(emptyList<Pair<String, String?>>(), wrong("'a' '\\n' '\\u0041' '\"'"))
		assertEquals(
			listOf("''" to "There is no character between these quotes"),
			wrong("''"),
		)
		assertEquals(
			listOf("'ab'" to "There is more than one character between these quotes"),
			wrong("'ab'"),
		)
		assertEquals(listOf("'" to "This character is not closed"), wrong("val c = 'a"))
		assertEquals(listOf("'" to string, "a" to name), read("'a"))
		assertEquals(listOf("\\n" to "This character is not closed"), wrong("'\\n"))
	}

	@Test
	fun aStringBetweenThreeQuotesGoesOverLines() {
		val code = "val s = \"\"\"one \"quoted\" \\n\n\ttwo \$x \${y}\nthree\"\"\"\" + 1"

		assertEquals(
			listOf(
				"val" to keyword,
				"s" to name,
				"=" to operator,
				"\"\"\"one \"quoted\" \\n" to string,
				"\ttwo " to string,
				"$" to escape,
				"x" to name,
				" " to string,
				"\${" to escape,
				"y" to name,
				"}" to escape,
				"three\"\"\"\"" to string,
				"+" to operator,
				"1" to number,
			),
			read(code),
		)
		assertEquals(listOf(Kotlin.Open.Raw), left("val s = \"\"\"one"))
		assertEquals(Kotlin.start, left(code))
		assertEquals(Kotlin.start, left("\"\"\"\"\"\""))
		assertEquals(listOf(Kotlin.Open.Raw), left("\"\"\"\"\""))
	}

	@Test
	fun commentsNestAndGoOverLines() {
		val code = "a /* one /* two\nstill */ in\nout */ b // rest /*"

		assertEquals(
			listOf(
				"a" to name,
				"/* one /* two" to comment,
				"still */ in" to comment,
				"out */" to comment,
				"b" to name,
				"// rest /*" to comment,
			),
			read(code),
		)
		assertEquals(listOf(Kotlin.Open.Comment(2)), left("a /* one /* two"))
		assertEquals(listOf(Kotlin.Open.Comment(1)), left("a /* one /* two\nstill */ in"))
		assertEquals(Kotlin.start, left(code))
		assertEquals(Kotlin.start, left("// not /* opened"))
		assertEquals(Kotlin.start, left("\"not /* opened\""))
	}

	@Test
	fun annotationsAndLabelsAreToldApart() {
		assertEquals(
			listOf(
				"@Suppress" to annotation,
				"(" to mark,
				"\"x\"" to string,
				")" to mark,
				"@file:JvmName" to annotation,
				"(" to mark,
				"\"A\"" to string,
				")" to mark,
				"@kotlin.jvm.JvmStatic" to annotation,
				"loop@" to label,
				"for" to keyword,
				"(" to mark,
				"i" to name,
				"in" to keyword,
				"1" to number,
				".." to operator,
				"2" to number,
				")" to mark,
				"break" to keyword,
				"@loop" to label,
			),
			read(
				"@Suppress(\"x\") @file:JvmName(\"A\") @kotlin.jvm.JvmStatic " +
					"loop@ for (i in 1..2) break@loop",
			),
		)
		assertEquals(
			listOf(
				"return" to keyword,
				"@forEach" to label,
				"this" to keyword,
				"@Outer" to label,
				"." to mark,
				"x" to name,
			),
			read("return@forEach this@Outer.x"),
		)
	}

	@Test
	fun whatIsWrongIsSaidOfTheTokenItIsWrongWith() {
		assertEquals(
			listOf("val" to keyword, "s" to name, "=" to operator, "\"abc" to string),
			read("val s = \"abc"),
		)
		assertEquals(listOf("\"abc" to "This string is not closed"), wrong("val s = \"abc"))
		assertEquals(listOf(" def" to "This string is not closed"), wrong("\"abc \${x} def"))
		// The line ends the string: the next begins in plain code.
		assertEquals(Kotlin.start, left("val s = \"abc"))
		assertEquals(listOf("val" to keyword), read("val s = \"abc\nval t").drop(4).take(1))

		assertEquals(
			listOf("val", "x", "=", "a", "#", "b").zip(
				listOf(keyword, name, operator, name, invalid, name),
			),
			read("val x = a # b"),
		)
		assertEquals(
			listOf("#", "|", "$", "@", "\uD83D\uDE00").map { it to "This is nothing in Kotlin" },
			wrong("a # b | $ @ \uD83D\uDE00"),
		)
		assertEquals(listOf("`" to "This name is not closed"), wrong("val `x = 1"))
	}

	@Test
	fun aLineEndsInTheSameStateWhetherOrNotItsTokensAreKept() {
		val random = Random(11)
		val pieces =
			listOf("/*", "*/", "\"\"\"", "\"", "'", "\${", "{", "}", "$", "\\", "//", "`", "@") +
				listOf(" ", "a", "x1", "Foo", "1.5e3", "0x", ".", "(", "\uD83D\uDE00", "return", "é")
		var state = Kotlin.start

		repeat(20_000) {
			val line = (0 until random.nextInt(0, 12)).joinToString("") { pieces.random(random) }
			val lexed = Kotlin.line(line, state)

			assertEquals(lexed.state, Kotlin.end(line, state)) { "of $line in $state" }
			// Its tokens are in order, none empty, none over another, none past its end or inside a character.
			assertTrue(
				(listOf(0) + lexed.tokens.flatMap { listOf(it.from, it.until) } + line.length)
					.zipWithNext()
					.withIndex()
					.all { (index, pair) ->
						if (index % 2 == 1)
							pair.first < pair.second
						else
							pair.first <= pair.second
					},
			) { "of $line in $state: ${lexed.tokens}" }
			assertTrue(
				lexed.tokens.none { it.until < line.length && line[it.until].isLowSurrogate() },
			) { "of $line in $state: ${lexed.tokens}" }
			// A text is not left deeper and deeper inside of things by lines that open and close at random.
			state =
				if (lexed.state.size > 6)
					Kotlin.start
				else
					lexed.state
		}
	}
}
