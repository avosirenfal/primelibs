package prime.settings

import prime.appearance.Theme
import prime.keys.Finding
import prime.keys.Hearing
import prime.keys.Keyboard
import prime.keys.Slot
import prime.window.ScrollDirection
import prime.ui.Edits
import prime.ui.FontChoice
import prime.ui.ScrollSpeed
import prime.ui.TextPart
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The preferences window's edits: only what was changed saved, over what the preferences are by then; what was
 * changed elsewhere taken up meanwhile; each change a step to undo, and a move about the window none; and the keys
 * bound there written as what differs from their defaults.
 */
class SettingsTest {
	/** The place of the first of [action]'s chords as they come. */
	private fun first(action: Act) = Slot.Bound(action, action.defaults.first())

	@Test
	fun onlyWhatWasChangedHereIsSavedOverThePreferencesAsTheyAreByThen() {
		val base = Prefs()
		// The tree folded away from the window, and the window zoomed, while the preferences were open.
		val elsewhere = base.copy(tree = false, look = base.look.copy(scale = 1.25f))

		val darkened =
			Settings(base).edited {
				it.copy(look = it.look.copy(theme = Theme.Dark), endpoint = "http://box:1234/v1")
			}

		assertTrue(darkened.changed)

		val saved = darkened.over(elsewhere)

		assertEquals(Theme.Dark, saved.look.theme)
		assertEquals("http://box:1234/v1", saved.endpoint)
		assertEquals(1.25f, saved.look.scale)
		assertFalse(saved.tree)
		// And left as it is where the window changed nothing.
		assertEquals(saved, Settings(base).over(saved))

		// Applied, the window edits from what is applied: nothing changed, the page where it was.
		val applied = darkened.at(Pages.INPUT).applied(saved)

		assertFalse(applied.changed)
		assertEquals(Pages.INPUT, applied.page)
		assertEquals(saved, applied.base)
	}

	@Test
	fun eachPartOfHowWindowsLookIsKeptAsAppliedOverWhatChangedElsewhere() {
		val base = Look()
		val faster = ScrollSpeed.nearest(2f)
		val elsewhere = base.copy(theme = Theme.Light, scale = 1.5f)

		val edited =
			base.copy(
				scrolling = ScrollDirection.Reversed,
				scrollSpeed = faster,
				titlebar = false,
				typography = base.typography.stepped(TextPart.Content, 2),
			)

		val saved = edited.over(base, elsewhere)

		assertEquals(ScrollDirection.Reversed, saved.scrolling)
		assertEquals(faster, saved.scrollSpeed)
		assertFalse(saved.titlebar)
		assertEquals(12f, saved.typography.pointsOf(TextPart.Content))
		assertEquals(Theme.Light, saved.theme)
		assertEquals(1.5f, saved.scale)
		// The theme, changed here too, is as it was changed here.
		assertEquals(
			Theme.Dark,
			edited.copy(theme = Theme.Dark).over(base, elsewhere).theme,
		)
		assertEquals(elsewhere, base.over(base, elsewhere))
	}

	@Test
	fun preferencesChangedElsewhereAreTakenUpWithWhatWasChangedHereStillChanged() {
		val base = Prefs()
		val untouched = Settings(base, page = Pages.DISPLAY)
		val zoomed = base.copy(look = base.look.copy(scale = 1.25f))

		// Nothing changed here: the window edits from what there now is, and nothing waits to be applied.
		assertSame(untouched, untouched.rebased(base))
		assertEquals(Settings(zoomed, page = Pages.DISPLAY), untouched.rebased(zoomed))

		// The theme changed here: still changed, over the zoom from elsewhere, which the page now shows.
		val darkened = untouched.edited { it.copy(look = it.look.copy(theme = Theme.Dark)) }
		val rebased = darkened.rebased(zoomed)

		assertEquals(zoomed, rebased.base)
		assertEquals(1.25f, rebased.edited.look.scale)
		assertEquals(Theme.Dark, rebased.edited.look.theme)
		assertTrue(rebased.changed)
		assertEquals(rebased.edited, rebased.over(zoomed))

		// Changed elsewhere to what it was changed to here, nothing waits to be applied.
		assertFalse(rebased.rebased(rebased.edited).changed)
	}

	@Test
	fun aChangeIsAStepToUndoAndAMoveAboutTheWindowIsNone() {
		val opened = Settings(Prefs(), page = Pages.DISPLAY)
		val moved = opened.at(Pages.BINDINGS)
		val found = moved.copy(hearing = Hearing.Idle(Finding.Words("zoom")))

		// Another page, and what the keys are found by: nothing to undo.
		val none = Edits<Settings<Prefs>>().changed(opened, moved).changed(moved, found)

		assertEquals(Edits<Settings<Prefs>>(), none)
		assertNull(none.undo(found))

		// A chord given where one was awaited: undone, the window is where the change was made, awaiting nothing.
		val awaiting = KEYS.rebound(found, KEYS.rebinding(found).awaiting(first(Act.Save)))
		val bound = KEYS.rebound(awaiting, KEYS.rebinding(awaiting).pressed(chord("F8")))
		val edits = none.changed(found, awaiting).changed(awaiting, bound)
		val undone = edits.undo(bound)!!

		assertEquals(found, undone.to)
		assertEquals(Prefs().bindings, undone.to.edited.bindings)
		// And done again.
		assertEquals(bound, undone.edits.redo(undone.to)!!.to)
		// A change after an undo forgets what was undone.
		assertNull(
			undone.edits
				.changed(undone.to, undone.to.edited { it.copy(streams = false) })
				.redo(undone.to),
		)
	}

	@Test
	fun theKeysBoundAreWrittenAsWhatDiffersFromTheirDefaults() {
		val opened = Settings(Prefs(), page = Pages.BINDINGS)

		assertEquals(Act.DEFAULT, KEYS.bindings(opened.edited))
		assertEquals(Keyboard.Pc, KEYS.keyboard)

		// Saving given F5, which refreshing had: both are written, and nothing else.
		val waiting = KEYS.rebinding(opened).awaiting(first(Act.Save))
		val awaiting = KEYS.rebound(opened, waiting)

		assertFalse(awaiting.changed)
		assertEquals(waiting.hearing, awaiting.hearing)

		val given = KEYS.rebound(awaiting, KEYS.rebinding(awaiting).pressed(chord("F5")))

		assertEquals(
			persistentMapOf(
				"Save" to persistentListOf("F5"),
				"Refresh" to persistentListOf("Ctrl+R"),
			),
			given.edited.bindings,
		)
		assertEquals(listOf(Act.Refresh), KEYS.rebinding(given).took?.from)
		// What the application's windows are bound from is the same map.
		assertEquals(KEYS.rebinding(given).bindings, given.edited.keys)
		assertEquals(listOf(chord("F5")), given.edited.keys.of(Act.Save))

		// Every default back: nothing is written, and nothing waits to be applied.
		val reset = KEYS.rebound(given, KEYS.rebinding(given).resetAll())

		assertEquals(Prefs().bindings, reset.edited.bindings)
		assertFalse(reset.changed)
	}

	@Test
	fun keysBoundAsTheyWereWhenTheWindowOpenedAreWrittenAsTheyWereWrittenThen() {
		// A file written by hand that says a default, and a chord that is none.
		val written =
			persistentMapOf(
				"Refresh" to persistentListOf("F5", "Ctrl+R"),
				"Save" to persistentListOf("Ctrl+S", "Ctrl+Hyper+S"),
			)

		val opened = Settings(Prefs(bindings = written))
		val slot = Slot.New(Act.Open)
		val added =
			KEYS.rebound(opened, KEYS.rebinding(opened).awaiting(slot).pressed(chord("F9")))

		assertTrue(added.changed)
		assertEquals(
			persistentMapOf("Open" to persistentListOf("Ctrl+O", "F9")),
			added.edited.bindings,
		)

		// Taken back, the keys are as they were, and so is what is written of them.
		val back =
			KEYS.rebound(
				added,
				KEYS.rebinding(added).removed(Slot.Bound(Act.Open, chord("F9"))),
			)

		assertEquals(written, back.edited.bindings)
		assertFalse(back.changed)
		// Only what the page shows changed, the preferences are the very ones.
		assertSame(
			opened.edited,
			KEYS.rebound(opened, KEYS.rebinding(opened).finding(Finding.Changed)).edited,
		)
	}

	@Test
	fun aPageGoneToAwaitsNoChordAndWhatIsAppliedKeepsWhatWasFound() {
		val seeking =
			Settings(
				Prefs(),
				page = Pages.BINDINGS,
				hearing = Hearing.Awaiting(first(Act.Back), Finding.Words("back")),
			)

		assertEquals(
			Settings(Prefs(), page = Pages.INPUT, hearing = Hearing.Idle(Finding.Words("back"))),
			seeking.at(Pages.INPUT),
		)
		assertEquals(
			Hearing.Idle(Finding.Words("back")),
			seeking.applied(Prefs(streams = false)).hearing,
		)
		assertEquals(Hearing.Idle(), Settings(Prefs()).settled().hearing)
	}

	@Test
	fun aWindowIsZoomedThroughItsStepsFromTheNearestToWhatItIs() {
		assertEquals(1.1f, Look().zoomed(1).scale)
		assertEquals(0.9f, Look().zoomed(-1).scale)
		assertEquals(1f, Look().zoomed(0).scale)
		// From a size that is no step, the nearest; and no further than there are steps.
		assertEquals(1.25f, Look(scale = 1.07f).zoomed(1).scale)
		assertEquals(Look.LARGEST, Look(scale = 4f).zoomed(5).scale)
		assertEquals(Look.SMALLEST, Look(scale = 0.01f).zoomed(-1).scale)
		assertEquals(1f, Look(scale = Float.NaN).zoom)
		assertEquals(Look.LARGEST, Look(scale = 40f).zoom)
		assertEquals(1.25f, Zooming(1.1f) {}.stepped(1))
	}

	@Test
	fun eachPartsFontIsItsOwn() {
		val look = Look()

		val typed =
			look.copy(
				typography =
					look.typography
						.with(TextPart.Menus, FontChoice("Inter", 13f))
						.stepped(TextPart.General, -2),
			)

		assertEquals("Inter", typed.typography.familyOf(TextPart.Menus))
		assertEquals(13f, typed.typography.pointsOf(TextPart.Menus))
		assertEquals(10f, typed.typography.pointsOf(TextPart.General))
		assertEquals(TextPart.Content.points, typed.typography.pointsOf(TextPart.Content))
		assertEquals(typed, typed.over(look, look))
	}
}
