package prime.keys

import kotlinx.collections.immutable.toPersistentList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The bindings as the window that binds keys edits them: a chord pressed where one is awaited bound there, and taken
 * from whatever had it; one its action would be heard nowhere with refused; a shortcut found; and defaults put back.
 */
class RebindingTest {
	/** The place of the first of [action]'s chords as they come. */
	private fun first(action: Bindable) =
		Slot.Bound(action, action.defaultsOn(Keyboard.Pc).first())

	@Test
	fun aChordPressedWhereOneIsAwaitedIsBoundThereAndTakenFromWhateverHadIt() {
		val start = Rebinding(Act.DEFAULT)

		// Nothing awaited, nothing pressed is taken.
		assertEquals(start, start.pressed(chord("F5")))

		// Saving given F5, which reading again had.
		val given = start.awaiting(first(Act.Save)).pressed(chord("F5"))

		assertEquals(listOf(chord("F5")), given.bindings.of(Act.Save))
		assertEquals(listOf(chord("Ctrl+R")), given.bindings.of(Act.Refresh))
		assertEquals(
			Took(chord("F5"), listOf<Bindable>(Act.Refresh).toPersistentList()),
			given.took,
		)
		assertNull(given.awaited)

		// The place after the last adds a chord; a chord removed is gone.
		val added = given.awaiting(Slot.New(Act.Save)).pressed(chord("Mouse Middle"))

		assertEquals(
			listOf(chord("F5"), chord("Mouse Middle")),
			added.bindings.of(Act.Save),
		)
		assertNull(added.took)
		assertEquals(
			listOf(chord("Mouse Middle")),
			added
				.removed(Slot.Bound(Act.Save, chord("F5")))
				.bindings
				.of(Act.Save),
		)

		// A place is the chord in it: one that is there no longer is no place, and a chord pressed for it is not
		// bound anywhere, nor is anything removed.
		val gone = Slot.Bound(Act.Save, chord("F8"))

		assertEquals(added.bindings, added.awaiting(gone).pressed(chord("F6")).bindings)
		assertNull(added.awaiting(gone).pressed(chord("F6")).awaited)
		assertEquals(added.bindings, added.removed(gone).bindings)

		// A move is bound to its key alone, and takes the key, whatever is held with it, from what had it.
		val moved = start.awaiting(first(Act.MoveDown)).pressed(chord("Shift+J"))

		assertEquals(listOf(chord("J")), moved.bindings.of(Act.MoveDown))

		// What is heard only in the palette takes a chord from nothing behind it.
		val shown = start.awaiting(first(Act.ShowActions)).pressed(chord("F5"))

		assertNull(shown.took)
		assertEquals(listOf(chord("F5"), chord("Ctrl+R")), shown.bindings.of(Act.Refresh))

		// Escape stops waiting, and changes nothing.
		assertEquals(start, start.awaiting(first(Act.Rename)).cancelled())
	}

	@Test
	fun whatElseAChordWasTakenFromIsSaidWithWhatTheseTookItFrom_AndOnlyOnceNothingIsListenedFor() {
		val given = Rebinding(Act.DEFAULT).awaiting(first(Act.Save)).pressed(chord("F5"))
		// What the application found had the chord too, in another set of its keys.
		val more =
			Took(chord("F5"), listOf<Bindable>(Act.Refresh, Act.Bookmark).toPersistentList())

		assertEquals(more, given.taking(more).took)
		assertEquals(given.bindings, given.taking(more).bindings)
		// Said until the next change, as what these took it from is.
		assertNull(
			given
				.taking(more)
				.finding(Finding.Changed)
				.removed(first(Act.Open))
				.took,
		)

		// While a chord is awaited, or a shortcut looked for, nothing has been given to say it of.
		val awaiting = given.awaiting(first(Act.Open))

		assertEquals(awaiting, awaiting.taking(more))
		assertEquals(given.seeking(), given.seeking().taking(more))
	}

	@Test
	fun aChordItsActionWouldBeHeardNowhereWithIsRefusedAndThePlaceGoesOnWaiting() {
		val rebinding = Rebinding(Act.DEFAULT)

		// The palette's keyboard is always in its field: a key that types is the field's.
		val waiting = rebinding.awaiting(first(Act.Choose))

		for (typed in listOf("K", "Shift+K", "5", "Space", "Comma")) {
			val refused = waiting.pressed(chord(typed))

			assertEquals(chord(typed), refused.refused, typed)
			assertEquals(waiting.awaited, refused.awaited, typed)
			assertEquals(rebinding.bindings, refused.bindings, typed)
		}
		for (taken in listOf("Ctrl+K", "Alt+5", "F4", "Down", "Tab", "Mouse Middle")) {
			val bound = waiting.pressed(chord(taken))

			assertNull(bound.refused, taken)
			assertNull(bound.awaited, taken)
			assertEquals(listOf(chord(taken)), bound.bindings.of(Act.Choose), taken)
		}

		// One refused, the next pressed that can be given is taken.
		val after = waiting.pressed(chord("K")).pressed(chord("F4"))

		assertEquals(listOf(chord("F4")), after.bindings.of(Act.Choose))

		// The key that shows a result's actions is bound again as any other is, and the right arrow, which types
		// nothing, is taken back for it.
		val shows = first(Act.ShowActions)
		val other = rebinding.awaiting(shows).pressed(chord("Ctrl+O"))

		assertEquals(listOf(chord("Ctrl+O")), other.bindings.of(Act.ShowActions))

		val back =
			other
				.awaiting(Slot.Bound(Act.ShowActions, chord("Ctrl+O")))
				.pressed(chord("Right"))

		assertNull(back.refused)
		assertEquals(listOf(chord("Right")), back.bindings.of(Act.ShowActions))

		// The editor types too: what is done in it is given only what no text field types, Enter and Tab included.
		val running = rebinding.awaiting(first(Act.Run))

		for (typed in listOf("K", "Enter", "Tab", "Backspace", "Shift+Enter"))
			assertEquals(chord(typed), running.pressed(chord(typed)).refused, typed)
		assertEquals(
			listOf(chord("Shift+F9")),
			running.pressed(chord("Shift+F9")).bindings.of(Act.Run),
		)
		// The window's take any: a letter acts where nothing is typed.
		assertEquals(
			listOf(chord("K")),
			rebinding
				.awaiting(first(Act.Refresh))
				.pressed(chord("K"))
				.bindings
				.of(Act.Refresh)
				.take(1),
		)

		// How many are changed, and those alone found.
		val changed = waiting.pressed(chord("Ctrl+G"))

		assertEquals(1, changed.changed)
		assertTrue(
			Finding.Changed.shows(Act.Choose, changed.bindings.of(Act.Choose), Keyboard.Pc),
		)
		assertFalse(
			Finding.Changed.shows(Act.Close, changed.bindings.of(Act.Close), Keyboard.Pc),
		)
	}

	@Test
	fun thePageListensForAChordToBindOrAShortcutToFindAndNeverBoth() {
		val start = Rebinding(Act.DEFAULT)

		assertFalse(start.listening)

		// The window that finds a shortcut, opened: every action shown, until a chord is pressed, which is found.
		val seeking = start.finding(Finding.Changed).seeking()

		assertTrue(seeking.listening)
		assertEquals(Finding.ALL, seeking.finding)
		assertEquals(Finding.Shortcut(chord("F5")), seeking.pressed(chord("F5")).finding)
		assertEquals(start.bindings, seeking.pressed(chord("F5")).bindings)

		// Closed, what it found is still what is shown; every action, where it found nothing.
		assertEquals(
			Hearing.Idle(Finding.Shortcut(chord("F5"))),
			seeking.pressed(chord("F5")).cancelled().hearing,
		)
		assertEquals(Hearing.Idle(), seeking.cancelled().hearing)

		// A chord awaited is what is listened for instead: the next pressed is bound, and found by nothing.
		val awaiting = seeking.pressed(chord("F5")).awaiting(first(Act.Rename))

		assertEquals(
			Hearing.Awaiting(first(Act.Rename), Finding.Shortcut(chord("F5"))),
			awaiting.hearing,
		)
		assertEquals(
			Hearing.Idle(Finding.Shortcut(chord("F5"))),
			awaiting.pressed(chord("F8")).hearing,
		)
		assertEquals(
			listOf(chord("F8")),
			awaiting.pressed(chord("F8")).bindings.of(Act.Rename),
		)

		// Finding otherwise stops whatever was listened for.
		assertEquals(Hearing.Idle(Finding.Changed), awaiting.finding(Finding.Changed).hearing)
		assertEquals(Hearing.Idle(Finding.Changed), seeking.finding(Finding.Changed).hearing)
	}

	@Test
	fun actionsAreFoundByTheirNamesTheirGroupsAndTheirChords() {
		val bindings = Act.DEFAULT

		fun found(finding: Finding): List<Bindable> =
			bindings.actions.filter { finding.shows(it, bindings.of(it), Keyboard.Pc) }

		assertEquals(Act.entries, found(Finding.ALL))
		assertEquals(
			listOf(Act.ZoomIn, Act.ZoomOut, Act.ZoomReset),
			found(Finding.Words("zoom")),
		)
		// As the preferences write it, and as it is shown.
		assertEquals(listOf(Act.ZoomIn), found(Finding.Words("zoomin")))
		assertEquals(listOf(Act.ZoomIn), found(Finding.Words(" Zoom in ")))
		assertEquals(
			listOf(Act.ShowActions, Act.Choose, Act.Close),
			found(Finding.Words("palette")),
		)
		assertEquals(listOf(Act.Back, Act.Forward), found(Finding.Words("mouse")))
		assertEquals(listOf(Act.Refresh), found(Finding.Shortcut(chord("F5"))))
		assertEquals(emptyList<Bindable>(), found(Finding.Changed))
	}

	@Test
	fun anActionResetHasItsDefaultsBackTakenFromWhateverHasThemMeanwhile() {
		val swapped = Rebinding(Act.DEFAULT).awaiting(first(Act.Save)).pressed(chord("F5"))

		val reset = swapped.reset(Act.Refresh)

		assertEquals(Act.Refresh.defaultsOn(Keyboard.Pc), reset.bindings.of(Act.Refresh))
		assertEquals(emptyList<Chord>(), reset.bindings.of(Act.Save))
		assertEquals(Act.DEFAULT, reset.reset(Act.Save).bindings)
		assertEquals(Act.DEFAULT, swapped.resetAll().bindings)
		// Bound elsewhere meanwhile, the page has what was bound there, and listens for nothing.
		assertEquals(
			Rebinding(Act.DEFAULT),
			swapped.awaiting(first(Act.Back)).rebound(Act.DEFAULT),
		)
		assertEquals(swapped, swapped.rebound(swapped.bindings))
	}
}
