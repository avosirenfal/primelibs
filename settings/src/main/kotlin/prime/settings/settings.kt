package prime.settings

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.PersistentList
import prime.keys.Bindable
import prime.keys.Bindings
import prime.keys.Hearing
import prime.keys.KeyLayer
import prime.keys.Keyboard
import prime.keys.Layered
import prime.keys.Rebinding
import prime.keys.Written
import prime.ui.Edits

/*
 * The preferences as their window edits them, as one immutable value: the preferences as the user has made them
 * there, beside what they were when the window opened. Nothing is written until the user applies; then only what they
 * changed is written, over the preferences as they are by then, so what was changed meanwhile elsewhere (a window
 * zoomed, a panel folded away) is kept unless it was changed here too.
 *
 * What the preferences are is the application's to say: the window knows only that they are a value, and that one
 * of them can be written over another ([Editable]).
 */

/** [edited] where it is not as it was ([base]), and [current] where it is: what was changed, over what there is now. */
fun <T> kept(base: T, edited: T, current: T): T =
	if (edited != base)
		edited
	else
		current

/**
 * Preferences a window of settings edits: a value that says what of it was changed, part by part, so that a window
 * writes only what was changed in it.
 */
interface Editable<P> {
	/**
	 * [current], with each part of these that is not as it was in [base] ([kept]): what a window that opened on
	 * [base] and made these of it writes over the preferences as they are by then.
	 */
	fun over(base: P, current: P): P
}

/**
 * The preferences window's edits: [base], the preferences as they were when it opened, or were last applied;
 * [edited], as the window has made them; the [page] shown, by its key (the first, where none is named or none has
 * the key); and what the page that rebinds keys listens for and shows ([hearing]).
 */
data class Settings<P>(
	val base: P,
	val edited: P = base,
	val page: String? = null,
	val hearing: Hearing = Hearing.Idle(),
) {
	/** Whether anything is changed from what the window opened on, or last applied. */
	val changed: Boolean get() = edited != base

	/** These, listening for no chord: what the page that rebinds keys finds, still found. */
	fun settled(): Settings<P> = copy(hearing = Hearing.Idle(hearing.finding))

	/** These, at the page whose key is [page]: no chord is awaited on a page that is not shown. */
	fun at(page: String): Settings<P> = settled().copy(page = page)

	/** These, with the preferences made what [change] makes of them. */
	fun edited(change: (P) -> P): Settings<P> = copy(edited = change(edited))

	/**
	 * These, applied: the preferences as they now are ([now]) what the window edits from, the page kept, and what
	 * the page that rebinds keys shows.
	 */
	fun applied(now: P): Settings<P> =
		Settings(now, page = page, hearing = settled().hearing)
}

/** What the window would write over [current], the preferences as they are now: what was changed here, and no more. */
fun <P : Editable<P>> Settings<P>.over(current: P): P = edited.over(base, current)

/**
 * These, the preferences changed elsewhere meanwhile to [now]: what the window edits from, with what was changed here
 * still changed, and the rest as it now is. So a row shows what is so, whatever set it.
 */
fun <P : Editable<P>> Settings<P>.rebased(now: P): Settings<P> =
	if (now == base)
		this
	else
		copy(base = now, edited = over(now))

/**
 * [edits] with the window's settings changed [from] one [to] another: a step to undo where the preferences changed;
 * none where only where the window is did (its page, what its keys are found by). What is gone back to listens for
 * no chord, whatever was awaited as the change was made.
 */
fun <P> Edits<Settings<P>>.changed(
	from: Settings<P>,
	to: Settings<P>,
): Edits<Settings<P>> =
	if (to.edited != from.edited)
		edited(from.settled())
	else
		this

/**
 * The keys a page rebinds: those of [actions], pressed on [keyboard], in [layer] of the layers the preferences keep
 * ([layered], put back by [write]): what is set in the layer is what differs from what it inherits, or from the
 * actions' defaults where it inherits from nothing. The same layers are what the application's windows are bound
 * from ([Layered.bindings]).
 */
@Immutable
class BoundKeys<P>(
	val actions: PersistentList<Bindable>,
	val keyboard: Keyboard = Keyboard.current,
	val layer: KeyLayer,
	private val layered: (P) -> Layered,
	private val write: (P, Layered) -> P,
) {
	/**
	 * The keys of an application that has one set of them, which its preferences keep as what differs from the
	 * actions' defaults (`Bindings.differences`: an action's key, and its chords as they are shown), [read] from them
	 * and put back by [write].
	 */
	constructor(
		actions: PersistentList<Bindable>,
		keyboard: Keyboard = Keyboard.current,
		read: (P) -> Written,
		write: (P, Written) -> P,
	) : this(
		actions,
		keyboard,
		ONLY,
		{ Layered().with(ONLY, read(it)) },
		{ preferences, layered -> write(preferences, layered.of(ONLY)) },
	)

	/** The actions' chords as [preferences] have them. */
	fun bindings(preferences: P): Bindings =
		layered(preferences).bindings(actions, layer, keyboard)

	/** The bindings as [settings] have them edited, what their page listens for, and what they inherit. */
	fun rebinding(settings: Settings<P>): Rebinding =
		Rebinding(
			bindings(settings.edited),
			settings.hearing,
			layered(settings.edited).inherited(actions, layer, keyboard),
		)

	/**
	 * [settings], with their keys as [rebinding] has them. Keys bound as they were when the window opened are written
	 * as they were written then, so that a chord given and taken back is no change.
	 */
	fun rebound(settings: Settings<P>, rebinding: Rebinding): Settings<P> {
		val bound = rebinding.bindings
		val now = layered(settings.edited)

		val edited =
			when (bound) {
				bindings(settings.edited) -> settings.edited
				bindings(settings.base) ->
					write(settings.edited, now.with(layer, layered(settings.base).of(layer)))
				else -> write(settings.edited, now.bound(layer, bound))
			}

		return settings.copy(edited = edited, hearing = rebinding.hearing)
	}

	private companion object {
		/** The one layer of an application whose keys are in none. */
		val ONLY = KeyLayer("", "Key bindings")
	}
}
