package prime.keys

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Bindings in layers: what a layer sets is over what it inherits, from one layer or from several in their order;
 * what is written of a layer is only what differs in it; and the keys as they are rebound say which are set there.
 */
class LayersTest {
	private val global = KeyLayer("global", "Global")
	private val pickers = KeyLayer("pickers", "Pickers", global)
	private val program = KeyLayer("program", "Program", global)
	private val picked =
		KeyLayer("picked", "Picker in program", persistentListOf(program, pickers))

	/** [layered]'s chords for [action] in [layer], as they are shown. */
	private fun chords(layered: Layered, layer: KeyLayer, action: Bindable): List<String> =
		layered
			.bindings(
				Act.entries,
				layer,
				Keyboard.Pc,
			).of(action)
			.map { it.said(Keyboard.Pc) }

	@Test
	fun aLayerInheritsFromItsParentsTheNearestFirst_AndOneReachedTwiceComesLast() {
		assertEquals(listOf(global), global.chain)
		assertEquals(emptyList<KeyLayer>(), global.inherited)
		assertEquals(listOf(pickers, global), pickers.chain)
		assertEquals(listOf(picked, program, pickers, global), picked.chain)
		assertEquals(listOf(program, pickers, global), picked.inherited)
	}

	@Test
	fun whatALayerSetsIsOverWhatItInherits_ToChordsOfItsOwnOrToNone() {
		val layered =
			Layered(
				persistentMapOf(
					"global" to persistentMapOf("Save" to persistentListOf("F2")),
					"pickers" to
						persistentMapOf(
							"Save" to persistentListOf("F3"),
							"Open" to persistentListOf(),
						),
					"program" to persistentMapOf("Save" to persistentListOf("F4")),
				),
			)

		// As they come, where nothing sets them.
		assertEquals(Act.DEFAULT, Layered().bindings(Act.entries, picked, Keyboard.Pc))
		assertEquals(listOf("F2"), chords(layered, global, Act.Save))
		assertEquals(listOf("F3"), chords(layered, pickers, Act.Save))
		assertEquals(emptyList<String>(), chords(layered, pickers, Act.Open))
		assertEquals(listOf("Ctrl+O"), chords(layered, program, Act.Open))
		// Of two it inherits from, the first outweighs the other, which still says what the first does not.
		assertEquals(listOf("F4"), chords(layered, picked, Act.Save))
		assertEquals(emptyList<String>(), chords(layered, picked, Act.Open))
		assertEquals(listOf("F5", "Ctrl+R"), chords(layered, picked, Act.Refresh))

		assertTrue(layered.sets(pickers, Act.Open))
		assertFalse(layered.sets(picked, Act.Save))
		// What a layer would have with nothing set in it; none, for one that inherits the defaults alone.
		assertNull(layered.inherited(Act.entries, global, Keyboard.Pc))
		assertEquals(
			layered.bindings(Act.entries, global, Keyboard.Pc),
			layered.inherited(Act.entries, pickers, Keyboard.Pc),
		)
	}

	@Test
	fun whatIsWrittenOfALayerIsWhatDiffersInItFromWhatItInherits() {
		val start =
			Layered(
				persistentMapOf("global" to persistentMapOf("Save" to persistentListOf("F2"))),
			)

		val inherited = start.bindings(Act.entries, pickers, Keyboard.Pc)

		// Bound as it inherits, nothing is written of it.
		assertEquals(start, start.bound(pickers, inherited))

		val made = start.bound(pickers, inherited.with(Act.Save, listOf(chord("F3"))))

		assertEquals(persistentMapOf("Save" to persistentListOf("F3")), made.of(pickers))
		assertEquals(start.of(global), made.of(global))

		// Set to what holds everywhere as it came, which is not what it inherits: written still.
		val back = made.bound(pickers, inherited.with(Act.Save, Act.Save.defaults))

		assertEquals(persistentMapOf("Save" to persistentListOf("Ctrl+S")), back.of(pickers))
		assertEquals(start, back.bound(pickers, inherited))
		assertEquals(start, made.with(pickers, persistentMapOf()))
	}

	@Test
	fun theKeysOfALayerAreChangedWhereTheyAreNotWhatItInherits_AndPutBackToThat() {
		val layered =
			Layered(
				persistentMapOf("global" to persistentMapOf("Save" to persistentListOf("F2"))),
			)

		val inherited = layered.inherited(Act.entries, pickers, Keyboard.Pc)
		val start =
			Rebinding(layered.bindings(Act.entries, pickers, Keyboard.Pc), inherited = inherited)

		// Not as it came, but as it is inherited: nothing is changed here.
		assertFalse(start.changed(Act.Save))
		assertEquals(0, start.changed)
		assertEquals(listOf(chord("F2")), start.base(Act.Save))

		val given =
			start
				.awaiting(Slot.Bound(Act.Save, chord("F2")))
				.pressed(chord("F9"))
				.awaiting(Slot.New(Act.Open))
				.pressed(chord("F10"))

		assertTrue(given.changed(Act.Save))
		assertEquals(2, given.changed)
		assertEquals(listOf(chord("F2")), given.reset(Act.Save).bindings.of(Act.Save))
		assertEquals(start.bindings, given.resetAll().bindings)
		// Only what is marked is shown, where that is what is looked for.
		assertTrue(Finding.Marked.shows(Act.Save, emptyList(), Keyboard.Pc, marked = true))
		assertFalse(Finding.Marked.shows(Act.Save, emptyList(), Keyboard.Pc))
	}
}
