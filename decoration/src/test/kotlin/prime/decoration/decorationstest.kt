package prime.decoration

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import kotlin.random.Random
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import prime.text.Change
import prime.text.Rope

class DecorationsTest {
	private val red = Look(color = Color.Red)
	private val bold = Look(weight = FontWeight.Bold)

	@Test
	fun aLookOverAnotherSaysWhatEitherSays() {
		assertEquals(Look(color = Color.Red, weight = FontWeight.Bold), red.over(bold))
		assertEquals(red, red.over(Look(color = Color.Blue)))
		assertTrue(bold.shapes)
		assertTrue(!red.shapes)
	}

	@Test
	fun whatOverlapsAStretchIsFoundWhereverItBegins() {
		val random = Random(3)
		val all =
			List(2_000) {
				val from = random.nextLong(0, 100_000)

				Styled(from, from + random.nextInt(1, if (it % 50 == 0) 50_000 else 40), red)
			}
		val kept = decorations(styled = all)

		repeat(300) {
			val from = random.nextLong(0, 100_000)
			val until = from + random.nextInt(1, 500)

			assertEquals(
				all.filter { it.from < until && it.until > from }.sortedBy { it.from }.toSet(),
				kept.styled(from, until).toSet(),
			)
		}
		assertEquals(kept.styled(0, 200_000).sortedBy { it.from }, kept.styled(0, 200_000))
	}

	@Test
	fun hintsAndNotesAreFoundAtAPlace() {
		val kept =
			decorations(
				notes = listOf(Note(4, 9, "wrong"), Note(12, 12, "missing")),
				inlays = listOf(Inlay(9, ": Int"), Inlay(0, "x")),
				marks = listOf(LineMark(2, 5, Edit.Added), LineMark(7, 7, Edit.Removed)),
			)

		assertEquals(listOf("wrong"), kept.notes(6, 6).map { it.text })
		assertEquals(listOf("missing"), kept.notes(12, 12).map { it.text })
		assertEquals(listOf("missing"), kept.notes(10, 14).map { it.text })
		assertEquals(emptyList<Note>(), kept.notes(9, 11))
		assertEquals(listOf(0L, 9L), kept.inlays(0, 9).map { it.at })
		assertEquals(listOf(9L), kept.inlays(9, 9).map { it.at })
		assertEquals(emptyList<Inlay>(), kept.inlays(1, 8))
		assertEquals(listOf(Edit.Added), kept.marks(4, 6).map { it.edit })
		assertEquals(listOf(Edit.Removed), kept.marks(7, 8).map { it.edit })
		// Lines taken out before the line that ends what is asked about are marked at its edge.
		assertEquals(listOf(Edit.Removed), kept.marks(5, 7).map { it.edit })
		assertEquals(emptyList<LineMark>(), kept.marks(5, 6))
	}

	@Test
	fun layersAreDrawnOneOverTheOther_AndNothingAddsNothing() {
		val under = decorations(styled = listOf(Styled(0, 5, red)))
		val over = decorations(styled = listOf(Styled(2, 3, bold)))

		assertSame(under, under + Decorations.None)
		assertSame(over, Decorations.None + over)
		assertEquals(listOf(red, bold), (under + over).styled(0, 9).map { it.look })
		assertSame(Decorations.None, decorations())
	}

	@Test
	fun whatWasDrawnIsCarriedOverWhatIsTyped() {
		val before = Rope.of("val name = 12\nnext line\nlast")

		val kept =
			decorations(
				of = before,
				styled = listOf(Styled(0, 3, bold), Styled(4, 8, red), Styled(11, 13, red)),
				notes = listOf(Note(4, 8, "unused")),
				inlays = listOf(Inlay(8, ": Int"), Inlay(14, "hint")),
				marks = listOf(LineMark(1, 2, Edit.Modified), LineMark(2, 2, Edit.Removed)),
			)

		// Typed inside a word: the word is longer, and all after it is further on.
		val typed = Change(6, 6, "XY")
		val after = before.changed(typed)
		val moved = kept.moved(typed, before, after)

		assertSame(after, moved.of)
		assertEquals(
			listOf(Styled(0, 3, bold), Styled(4, 10, red), Styled(13, 15, red)),
			moved.styled(0, after.length),
		)
		assertEquals(listOf(Styled(4, 10, red)), moved.styled(6, 8))
		assertEquals(listOf(Note(4, 10, "unused")), moved.notes(7, 7))
		assertEquals(listOf(10L, 16L), moved.inlays(0, after.length).map { it.at })
		assertEquals(
			listOf(LineMark(1, 2, Edit.Modified), LineMark(2, 2, Edit.Removed)),
			moved.marks(1, 2),
		)

		// A line's end typed: the lines after are a line further down.
		val broken = Change(13, 13, "\n")
		val down = kept.moved(broken, before, before.changed(broken))

		assertEquals(
			listOf(LineMark(2, 3, Edit.Modified), LineMark(3, 3, Edit.Removed)),
			down.marks(0, 9),
		)
		assertEquals(listOf(8L, 15L), down.inlays(0, 99).map { it.at })

		// A word and more taken out: what was all inside is gone, what was partly inside is what is left of it.
		val cut = Change(2, 12, "")
		val less = kept.moved(cut, before, before.changed(cut))

		assertEquals(listOf(Styled(0, 2, bold), Styled(2, 3, red)), less.styled(0, 99))
		assertEquals(emptyList<Note>(), less.notes(0, 1))
		assertEquals(listOf(4L), less.inlays(0, 99).map { it.at })
	}

	@Test
	fun layersAreCarriedEachFromTheTextItWasMadeFor() {
		val first = Rope.of("xx one two")
		val second = first.replaced(1, 1, "a ")
		val third = second.replaced(1, 1, "b ")

		val steps =
			listOf(
				Step(first, Change(1, 1, "a "), second),
				Step(second, Change(1, 1, "b "), third),
			)

		val look = Look(color = Color.Red)
		// One made for the first text, one for the second, one for the last, and one for whatever it is asked of.
		val behind = decorations(first, styled = listOf(Styled(3, 6, look)))
		val nearer = decorations(second, styled = listOf(Styled(9, 12, look)))
		val current = decorations(third, styled = listOf(Styled(0, 1, look)))
		val any = decorations(styled = listOf(Styled(1, 2, look)))
		val carried = (behind + nearer + current + any).through(steps)

		assertEquals(
			listOf(
				Styled(7, 10, look),
				Styled(11, 14, look),
				Styled(0, 1, look),
				Styled(1, 2, look),
			),
			carried.styled(0, third.length),
		)

		// What is of a text the steps never were is left as it is.
		val stranger = decorations(Rope.of("else"), styled = listOf(Styled(0, 4, look)))

		assertSame(stranger, stranger.through(steps))
		assertSame(current, current.through(steps))
		assertSame(any, any.through(emptyList()))
	}

	@Test
	fun whatIsOfTheLastTextIsCarriedNowhere_ThoughAnEarlierTextWasTheSame() {
		val whole = Rope.of("one two")
		val none = whole.replaced(0, whole.length, "")
		// All of it cut, and put back: the text is what it was at first, and is another text.
		val back = none.replaced(0, 0, "one two")

		val steps =
			listOf(
				Step(whole, Change(0, whole.length, ""), none),
				Step(none, Change(0, 0, "one two"), back),
			)

		val look = Look(color = Color.Red)
		// Made for what was put back, by whoever read it: of a text that is the same and not the very one.
		val current = decorations(Rope.of("one two"), styled = listOf(Styled(0, 3, look)))

		assertSame(current, current.through(steps))
		assertEquals(
			listOf(Styled(0, 3, look)),
			(current + current).through(steps).styled(0, 3).distinct(),
		)
		// What was made for the first text, before it was cut, has nothing left to be of.
		assertEquals(
			emptyList<Styled>(),
			decorations(
				whole,
				styled = listOf(Styled(0, 3, look)),
			).through(steps.take(1)).styled(0, 7),
		)
	}
}
