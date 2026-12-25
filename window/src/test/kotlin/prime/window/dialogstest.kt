package prime.window

import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.collections.immutable.persistentListOf
import org.junit.jupiter.api.Test

/** What a platform's dialog is asked with, and what its answer says: read without a dialog. */
class DialogsTest {
	@Test
	fun aKindOfFileIsItsExtensions_AndEveryFileWhereItHasNone() {
		assertEquals("png;jpg", FileKind("Pictures", persistentListOf("png", "jpg")).pattern)
		assertEquals("tar.gz", FileKind("Archives", persistentListOf("tar.gz")).pattern)
		assertEquals("*", FileKind.every().pattern)
	}

	@Test
	fun whatWouldPartTheListOrIsNoExtensionIsRefused() {
		for (wrong in listOf(".png", "", "a;b", "*", "p ng"))
			assertFailsWith<IllegalArgumentException>(wrong) {
				FileKind("Pictures", persistentListOf(wrong))
			}
		assertFailsWith<IllegalArgumentException> { FileKind(" ") }
	}

	@Test
	fun anAnswerIsWhatWasChosen_OrThatNothingWas_OrWhyNoDialogWasShown() {
		assertEquals(
			Choice.Chose(persistentListOf(Path.of("/a/b.png"), Path.of("/a/c.png"))),
			choiceOf(listOf("/a/b.png", "/a/c.png"), null),
		)
		assertEquals(Choice.Cancelled, choiceOf(emptyList(), null))
		assertEquals(Choice.Unavailable("no portal"), choiceOf(null, "no portal"))
		assertEquals(Choice.Unavailable("No dialog could be shown"), choiceOf(null, ""))
		assertIs<Choice.Unavailable>(choiceOf(listOf("a\u0000b"), null))
	}
}
