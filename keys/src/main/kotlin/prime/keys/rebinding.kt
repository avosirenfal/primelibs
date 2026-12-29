package prime.keys

import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import prime.values.Value

/*
 * The bindings as the window that binds keys edits them, as one immutable value: what is bound, and what the window
 * listens for (a chord for a place among an action's, or a shortcut to find what it does). The window itself, which
 * draws this and says what was pressed, is not here.
 */

/**
 * A chord's place in the bindings table: one of [action]'s chords, to be given another ([Bound]), or the place after
 * its last, for one more ([New]). A place is named by the chord that is in it, so there is none past an action's last
 * to name.
 */
@Value
sealed interface Slot {
	val action: Bindable

	/** Whether its action can be given [chord]: whether there is anywhere it would be heard ([Scope.takes]). */
	fun takes(chord: Chord): Boolean = action.scope.takes(chord)

	/** The place [chord] is in, among [action]'s. */
	data class Bound(
		override val action: Bindable,
		val chord: Chord,
	) : Slot

	/** The place for one more of [action]'s. */
	data class New(
		override val action: Bindable,
	) : Slot
}

/**
 * That [chord] was given to one action, and taken from [from], which had it: the actions of the same bindings, and
 * whatever else the application says lost it ([Rebinding.taking]: what another set of its keys had bound to it).
 */
data class Took(
	val chord: Chord,
	val from: PersistentList<Bindable>,
)

/**
 * Which of the bindings page's actions are shown: those whose names or chords have [Words] in them (every one, for
 * none); those bound to a [Shortcut], pressed in the window that finds one, as JetBrains' "Find Shortcut" does;
 * those whose chords are not what they come as ([Changed]); or those the application has something to say of
 * ([Marked]).
 */
@Value
sealed interface Finding {
	data class Words(
		val text: String,
	) : Finding

	/** Those bound to [chord]. */
	data class Shortcut(
		val chord: Chord,
	) : Finding

	/** Those the user has bound otherwise than they come. */
	data object Changed : Finding

	/** Those the application marks on the page: whose keys something of its own outweighs, say. */
	data object Marked : Finding

	/**
	 * Whether [action], bound to [chords] on [keyboard], is shown: [base] is its chords as they come (its defaults,
	 * or what it inherits), and [marked] whether the application marks it.
	 */
	fun shows(
		action: Bindable,
		chords: List<Chord>,
		keyboard: Keyboard = Keyboard.current,
		base: List<Chord> = action.defaultsOn(keyboard),
		marked: Boolean = false,
	): Boolean =
		when (this) {
			// By its name, as shown or as the preferences file writes it ("ZoomIn" is "Zoom in"), by the group it is
			// listed in ("view" shows the view's), or by its chords.
			is Words ->
				text.isBlank() ||
					action.label.contains(text.trim(), ignoreCase = true) ||
					action.key.contains(text.trim().replace(" ", ""), ignoreCase = true) ||
					action.group.label.contains(text.trim(), ignoreCase = true) ||
					chords.any { it.said(keyboard).contains(text.trim(), ignoreCase = true) }
			is Shortcut -> chord in chords
			Changed -> chords != base
			Marked -> marked
		}

	companion object {
		val ALL: Finding = Words("")
	}
}

/**
 * What the bindings page does with a chord pressed, and with it which actions it shows ([finding]): one of these,
 * and so never a chord awaited and a shortcut looked for at once, nor a chord refused with no place waiting for one.
 */
@Value
sealed interface Hearing {
	val finding: Finding

	/** Nothing: the keys are the page's own. [took] is what the last chord given was taken from, where it was. */
	data class Idle(
		override val finding: Finding = Finding.ALL,
		val took: Took? = null,
	) : Hearing

	/**
	 * A chord, for [slot]. One its action cannot be given ([Slot.takes]) is [refused], the last pressed that was, and
	 * the slot goes on waiting.
	 */
	data class Awaiting(
		val slot: Slot,
		override val finding: Finding,
		val refused: Chord? = null,
	) : Hearing

	/**
	 * A shortcut, in the window that finds one: what is shown is what the one pressed last does ([found]), and every
	 * action until one is.
	 */
	data class Seeking(
		val found: Chord? = null,
	) : Hearing {
		override val finding: Finding get() = found?.let(Finding::Shortcut) ?: Finding.ALL
	}
}

/**
 * The bindings as the bindings page edits them: [bindings], and what the page listens for and shows ([hearing]). A
 * chord pressed while one is awaited is put there and taken from any other action that had it, since a chord does one
 * thing; pressed while the window that finds a shortcut is open, it is found.
 *
 * Where the bindings are a layer's ([Layered]), [inherited] is what its actions' chords are with nothing set in it:
 * what an action is changed from, and put back to, in place of its defaults.
 */
data class Rebinding(
	val bindings: Bindings,
	val hearing: Hearing = Hearing.Idle(),
	val inherited: Bindings? = null,
) {
	/** Which actions are shown. */
	val finding: Finding get() = hearing.finding

	/** Whether a chord pressed is taken, for a binding or for finding what has it: nothing else sees it then. */
	val listening: Boolean get() = hearing !is Hearing.Idle

	/** The slot a chord is awaited for, where one is. */
	val awaited: Slot? get() = (hearing as? Hearing.Awaiting)?.slot

	/** The chord pressed for the slot awaited that its action cannot be given, where the last one was. */
	val refused: Chord? get() = (hearing as? Hearing.Awaiting)?.refused

	/** What the last chord given was taken from, where it was taken from anything. */
	val took: Took? get() = (hearing as? Hearing.Idle)?.took

	/** [action]'s chords as they come: what it inherits, or its defaults where these inherit from nothing. */
	fun base(action: Bindable): List<Chord> =
		inherited?.of(action) ?: action.defaultsOn(bindings.keyboard)

	/** Whether [action]'s chords are not as they come: whether they are set here. */
	fun changed(action: Bindable): Boolean = bindings.of(action) != base(action)

	/** How many actions are bound otherwise than they come. */
	val changed: Int get() = bindings.actions.count(::changed)

	/** These, with [bindings] and nothing listened for: what a change to the bindings leaves. */
	private fun bound(bindings: Bindings, took: Took? = null): Rebinding =
		copy(bindings = bindings, hearing = Hearing.Idle(finding, took))

	/** These, awaiting a chord for [slot]. */
	fun awaiting(slot: Slot): Rebinding = copy(hearing = Hearing.Awaiting(slot, finding))

	/** These, with the window that finds a shortcut open: every action shown, until one is pressed. */
	fun seeking(): Rebinding = copy(hearing = Hearing.Seeking())

	/**
	 * These, no longer awaiting a chord; the window that finds one closed, what it found still found (every action, where
	 * it found nothing).
	 */
	fun cancelled(): Rebinding =
		when (hearing) {
			is Hearing.Idle -> this
			is Hearing.Awaiting, is Hearing.Seeking -> copy(hearing = Hearing.Idle(finding))
		}

	/** These, finding as [finding] says, and listening for nothing. */
	fun finding(finding: Finding): Rebinding = copy(hearing = Hearing.Idle(finding, took))

	/**
	 * These, with [chord] in the slot awaited, if one is; or found, while the window that finds one is open. A chord
	 * the slot's action would be heard nowhere with (a key that types, for what is done where text is typed) is
	 * refused, and the slot goes on waiting.
	 */
	fun pressed(chord: Chord): Rebinding =
		when (val hearing = hearing) {
			is Hearing.Idle -> this
			is Hearing.Seeking -> copy(hearing = Hearing.Seeking(chord))
			is Hearing.Awaiting ->
				if (!hearing.slot.takes(chord))
					copy(hearing = hearing.copy(refused = chord))
				else
					given(hearing.slot, chord)
		}

	/** Where [slot] is among its action's chords: after the last, for one more, and nowhere, for a chord not there. */
	private fun indexOf(slot: Slot): Int? =
		when (slot) {
			is Slot.New -> bindings.of(slot.action).size
			is Slot.Bound -> bindings.of(slot.action).indexOf(slot.chord).takeIf { it >= 0 }
		}

	/** These, with [chord] in [slot], taken from whatever had it; as they are, for a slot that is no longer there. */
	private fun given(slot: Slot, chord: Chord): Rebinding {
		val index = indexOf(slot) ?: return cancelled()
		val from = bindings.clashes(slot.action, chord)

		return bound(
			bindings.bound(slot.action, index, chord),
			Took(chord, from.toPersistentList()).takeIf { from.isNotEmpty() },
		)
	}

	/** These, without the chord in [slot]. */
	fun removed(slot: Slot.Bound): Rebinding =
		bound(indexOf(slot)?.let { bindings.unbound(slot.action, it) } ?: bindings)

	/** These, with [action]'s chords as they come again, each taken from whatever has it meanwhile. */
	fun reset(action: Bindable): Rebinding =
		base(action)
			.fold(bound(bindings.with(action, emptyList()))) { rebinding, chord ->
				rebinding.given(Slot.New(action), chord)
			}.let { it.bound(it.bindings) }

	/** Every action's chords as they come again. */
	fun resetAll(): Rebinding = bound(inherited ?: bindings.defaults())

	/** These, with [bindings] as they were bound elsewhere, and nothing listened for. */
	fun rebound(bindings: Bindings): Rebinding =
		if (bindings == this.bindings)
			this
		else
			bound(bindings)

	/**
	 * These, saying [took] of the last chord given: for an application that takes the chord from more than these
	 * bindings hold (a key of another of its sets), and says so with what these took it from. As they are, while
	 * anything is listened for.
	 */
	fun taking(took: Took): Rebinding =
		when (val hearing = hearing) {
			is Hearing.Idle -> copy(hearing = hearing.copy(took = took))
			is Hearing.Awaiting, is Hearing.Seeking -> this
		}
}
