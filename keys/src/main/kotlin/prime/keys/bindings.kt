package prime.keys

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import prime.values.Value
import java.awt.event.KeyEvent as AwtKeys

/*
 * What every key and mouse button does, as the user has bound them. Each thing an application does from the keyboard
 * is a [Bindable], with chords that do it by default; the user's preferences say which differ (by the action's key,
 * and the chords written as they are shown: `Ctrl+Shift+F`). A window looks a chord up rather than naming keys
 * itself, so every one can be bound again, in the application's bindings window.
 *
 * Where an action acts depends on what it acts on ([Scope]). Some act on the window (back, a search, a zoom); some on
 * what the application's content shows, and only from there, since elsewhere the same keys do something else; some
 * are left to whatever has the keyboard first (Escape, which a field uses to stop what it is doing, and undo, which a
 * field uses for its own typing); and some are a window's own that is open over the rest, and has the keyboard while
 * it is. A window's action acts from anywhere only for a chord no text field types (one with Ctrl, Alt or Meta, a
 * function key, Escape, or a mouse button); bound to a plain key, it acts only where no text is typed.
 */

/** Where an action acts. */
@Value
sealed interface Scope {
	/** Where that is, in a word or two, said beside an action that does not act from anywhere; null for one that does. */
	val said: String?

	/** The window: anywhere, for a chord no text field types; where no text is typed, for any. */
	data object Window : Scope {
		override val said: String? get() = null
	}

	/**
	 * What the application's window is of (a listing's rows, an editor's text), called [name]: only while it has the
	 * keyboard. One that [types] text (an editor) types with every key a text field does, so what is bound here is
	 * heard there, before the content sees it, only for a chord no text field types; one that types nothing (a
	 * listing, a tree) is heard for any chord. An application with several such parts has one of these for each: the
	 * keyboard is in one of them at a time, so a chord can be one thing in one and another in another. One that is a
	 * part of another ([within]: the tree of a project that is also its text) hears what is bound in that too.
	 */
	data class Content(
		val name: String = "main view",
		val types: Boolean = false,
		override val said: String? = "in the $name",
		val within: Content? = null,
	) : Scope {
		/** Whether this is [other], or a part of it. */
		fun isWithin(other: Content): Boolean =
			generateSequence(this) { it.within }.any { it == other }
	}

	/** Whatever has the keyboard first, and the window where it does not use the key. */
	data object Leftover : Scope {
		override val said: String get() = "unless a text field uses the key"
	}

	/**
	 * A window of the application's own that is open over the rest (a search's), called [name], which has the keyboard
	 * while it is open: what is bound here is heard nowhere else, and nothing bound elsewhere is heard here, so a chord
	 * can be one thing here and another in the window behind. It is heard before whatever has the keyboard in it;
	 * where that is always a field ([types]), not for a chord that types a character, which the field would have
	 * first.
	 */
	data class Modal(
		val name: String,
		val types: Boolean = false,
		override val said: String? = "in the $name",
	) : Scope

	/**
	 * Whether an action here can be given [chord]: whether there is anywhere it would be heard. Content that types
	 * hears only what no text field types, and a window whose keyboard is always in a field nothing that types a
	 * character; everything else hears any chord, a plain key where no text is typed.
	 */
	fun takes(chord: Chord): Boolean =
		when (this) {
			Window, Leftover -> true
			is Content -> !types || chord.typesNothing
			is Modal -> !types || !chord.typesText
		}

	/**
	 * Whether what is bound here is heard anywhere that what is bound in [other] is: where it is, the two share no
	 * chord. What is heard only in a window open over the rest shares none with what is heard outside it, nor what is
	 * heard in one part of the content with what is heard in another.
	 */
	fun meets(other: Scope): Boolean =
		when {
			this is Modal || other is Modal -> this == other
			this is Content && other is Content -> isWithin(other) || other.isWithin(this)
			else -> true
		}
}

/**
 * Where the keyboard is in a window, as a key arrives: what decides which of the actions bound to the key are heard
 * ([Bindings.before], [Bindings.after]).
 */
@Value
sealed interface KeyboardPlace {
	/** Whether text is typed where the keyboard is: a key that types is the text's there, whatever it is bound to. */
	val typing: Boolean

	/** In the application's content: the part of it that is [scope]. */
	data class Content(
		val scope: Scope.Content,
	) : KeyboardPlace {
		override val typing: Boolean get() = scope.types
	}

	/** In a text field that is not the content. */
	data object TextField : KeyboardPlace {
		override val typing: Boolean get() = true
	}

	/** Anywhere else: on a button, a list, or nothing. */
	data object Elsewhere : KeyboardPlace {
		override val typing: Boolean get() = false
	}

	/** Whether the keyboard is in the part of the content that is [scope], or in a part of that. */
	fun isIn(scope: Scope): Boolean =
		this is Content && scope is Scope.Content && this.scope.isWithin(scope)
}

/**
 * Actions that belong together, as the window that binds keys lists them: under [label], with a line under that where
 * something is true of every one of them ([note]).
 */
@Immutable
data class KeyGroup(
	val label: String,
	val note: String? = null,
)

/**
 * Something a chord can be bound to: one of an application's actions. The bindings, and the window they are rebound
 * in, know them alike, whatever application's they are.
 */
@Value
interface Bindable {
	/** What the preferences call it, where its chords are not its defaults. */
	val key: String
	val label: String

	/** The actions it is listed among. */
	val group: KeyGroup

	/** Where it acts. */
	val scope: Scope

	/** The chords that do it until the user says otherwise. */
	val defaults: List<Chord>

	/** The chords that do it until the user says otherwise, on [keyboard]: a Mac's own, where it has others. */
	fun defaultsOn(keyboard: Keyboard): List<Chord> = defaults

	/**
	 * Whether it moves a cursor, and so claims its key with Shift and Ctrl held too, which say how moving chooses: no
	 * other action can have that key with either.
	 */
	val moves: Boolean get() = false

	/**
	 * Whether it is done for as long as its chord is held, and not once as it is pressed: a drag (a box drawn, a
	 * view panned), which is whatever is under the pointer's to do ([Bindings.holding]). Nothing that hears chords
	 * pressed is told of one, and it alone can be given the two buttons every click is.
	 */
	val held: Boolean get() = false

	/** Where it acts, said beside it, where that is not everywhere. */
	val where: String? get() = scope.said
}

/**
 * [written] as chords, in [keyboard]'s names (`Primary` its primary modifier), as [owner]'s defaults: a default that
 * reads as no chord is a mistake made here, and said at once.
 */
fun defaultChords(owner: String, written: List<String>, keyboard: Keyboard): List<Chord> =
	written.map {
		Chord.parse(it, keyboard) ?: error("$owner's default “$it” is not a chord")
	}

/**
 * A mouse button a chord can be made of. Those a person presses on purpose can do anything; the two every click is
 * ([everyClick]) only what is done while they are held ([Bindable.held]), a click being what they are for otherwise.
 */
enum class MouseButton(
	val label: String,
	val everyClick: Boolean = false,
) {
	Middle("Mouse Middle"),
	Back("Mouse Back"),
	Forward("Mouse Forward"),
	Left("Mouse Left", everyClick = true),
	Right("Mouse Right", everyClick = true),
}

/** What a chord is pressed on: a key, by AWT's code for it (which Compose's keys carry too), or a mouse button. */
@Immutable
sealed interface Trigger {
	data class Key(
		val code: Int,
	) : Trigger

	data class Mouse(
		val button: MouseButton,
	) : Trigger
}

/** A key or a mouse button, with the modifiers held as it is pressed. */
@Immutable
data class Chord(
	val trigger: Trigger,
	val ctrl: Boolean = false,
	val shift: Boolean = false,
	val alt: Boolean = false,
	val meta: Boolean = false,
) {
	/** Whether no text field types it: it has Ctrl, Alt or Meta, or is a function key, Escape, or a mouse button. */
	val typesNothing: Boolean
		get() =
			ctrl || alt || meta ||
				when (trigger) {
					is Trigger.Mouse -> true
					is Trigger.Key -> trigger.code in Keys.untyped
				}

	/**
	 * Whether it types a character where text is typed: a letter, a digit, a mark or a space, with nothing but Shift
	 * held. A window whose keyboard is always in a field can do nothing else with such a chord.
	 */
	val typesText: Boolean
		get() =
			!ctrl && !alt && !meta && (trigger as? Trigger.Key)?.code in Keys.printing

	/** Whether [modifier] is held. */
	fun has(modifier: ModifierKey): Boolean =
		when (modifier) {
			ModifierKey.Ctrl -> ctrl
			ModifierKey.Alt -> alt
			ModifierKey.Shift -> shift
			ModifierKey.Meta -> meta
		}

	/**
	 * The chord without Shift and what moves the cursor without choosing on [keyboard] (Ctrl, or Option on a Mac):
	 * what moving the cursor is matched by.
	 */
	fun bare(keyboard: Keyboard = Keyboard.current): Chord =
		without(ModifierKey.Shift, keyboard.aside)

	private fun without(vararg modifiers: ModifierKey): Chord =
		of(trigger, ModifierKey.entries.filter { has(it) && it !in modifiers }.toSet())

	/**
	 * As it is shown, and written in the preferences, in [keyboard]'s names: `Ctrl+Shift+F`, `Alt+Left`, `Mouse Back`;
	 * on a Mac, `Cmd+Shift+F`, `Option+Left`.
	 */
	fun said(keyboard: Keyboard = Keyboard.current): String =
		(
			ModifierKey.entries.filter(::has).map(keyboard::nameOf) +
				when (trigger) {
					is Trigger.Key -> Keys.nameOf(trigger.code)
					is Trigger.Mouse -> trigger.button.label
				}
		).joinToString("+")

	override fun toString(): String = said()

	companion object {
		/** [trigger] with [modifiers] held. */
		fun of(trigger: Trigger, modifiers: Set<ModifierKey>): Chord =
			Chord(
				trigger,
				ctrl = ModifierKey.Ctrl in modifiers,
				shift = ModifierKey.Shift in modifiers,
				alt = ModifierKey.Alt in modifiers,
				meta = ModifierKey.Meta in modifiers,
			)

		/**
		 * A chord from how it is written, in any platform's names for its modifiers, `Primary` being [keyboard]'s
		 * primary one (Ctrl, or Command on a Mac); null for text that is not one.
		 */
		fun parse(text: String, keyboard: Keyboard = Keyboard.current): Chord? {
			val parts = text.split('+').map { it.trim() }
			val last = parts.lastOrNull() ?: return null
			val trigger =
				MouseButton.entries
					.firstOrNull {
						it.label.equals(last, ignoreCase = true)
					}?.let(Trigger::Mouse)
					?: Keys.codeOf(last)?.let(Trigger::Key)
					?: return null
			val modifiers = parts.dropLast(1).map { keyboard.modifierNamed(it) ?: return null }

			return of(trigger, modifiers.toSet())
		}

		/** The chord [event] is: null for a modifier pressed alone, which is no chord yet. */
		fun of(event: KeyEvent): Chord? {
			val code = event.key.nativeKeyCode

			if (code in Keys.modifiers)
				return null

			return Chord(
				Trigger.Key(code),
				event.isCtrlPressed,
				event.isShiftPressed,
				event.isAltPressed,
				event.isMetaPressed,
			)
		}
	}
}

/** The names of keys, from AWT's: `VK_PAGE_UP` is `PageUp`, `VK_F5` is `F5`, `VK_A` is `A`. */
object Keys {
	private val named: Map<Int, String> by lazy {
		val renamed = mapOf("BACK_SPACE" to "Backspace", "NUMPAD" to "NumPad")

		AwtKeys::class.java.fields
			.filter { it.name.startsWith("VK_") && it.type == Int::class.javaPrimitiveType }
			.map { field ->
				val raw = field.name.removePrefix("VK_")

				val name =
					renamed[raw]
						?: raw.split('_').joinToString("") { word ->
							renamed.entries.firstOrNull { word.startsWith(it.key) }?.let {
								it.value +
									word.removePrefix(it.key)
							}
								?: (word.take(1) + word.drop(1).lowercase())
						}

				field.getInt(null) to name
			}.distinctBy { it.first }
			.toMap()
	}

	private val codes: Map<String, Int> by lazy {
		named.entries.associate { (code, name) ->
			name.lowercase() to
				code
		}
	}

	fun nameOf(code: Int): String = named[code] ?: "Key$code"

	fun codeOf(name: String): Int? =
		codes[name.lowercase()] ?: name.removePrefix("Key").toIntOrNull()

	/** The keys that are modifiers, and make no chord alone. */
	val modifiers: Set<Int> =
		setOf(
			AwtKeys.VK_SHIFT,
			AwtKeys.VK_CONTROL,
			AwtKeys.VK_ALT,
			AwtKeys.VK_META,
			AwtKeys.VK_ALT_GRAPH,
			AwtKeys.VK_WINDOWS,
		)

	/** The keys that type a character: the letters, the digits, the numeric pad's, the marks, and the space bar. */
	val printing: Set<Int> =
		(AwtKeys.VK_A..AwtKeys.VK_Z).toSet() + (AwtKeys.VK_0..AwtKeys.VK_9) +
			(AwtKeys.VK_NUMPAD0..AwtKeys.VK_DIVIDE) +
			setOf(
				AwtKeys.VK_SPACE,
				AwtKeys.VK_COMMA,
				AwtKeys.VK_MINUS,
				AwtKeys.VK_PERIOD,
				AwtKeys.VK_SLASH,
				AwtKeys.VK_SEMICOLON,
				AwtKeys.VK_EQUALS,
				AwtKeys.VK_OPEN_BRACKET,
				AwtKeys.VK_BACK_SLASH,
				AwtKeys.VK_CLOSE_BRACKET,
				AwtKeys.VK_BACK_QUOTE,
				AwtKeys.VK_QUOTE,
				AwtKeys.VK_PLUS,
			)

	/** The keys no text field types: the function keys, Escape, and the menu key. */
	val untyped: Set<Int> =
		(AwtKeys.VK_F1..AwtKeys.VK_F12).toSet() + (AwtKeys.VK_F13..AwtKeys.VK_F24) +
			AwtKeys.VK_ESCAPE +
			AwtKeys.VK_CONTEXT_MENU
}

/**
 * Every action's chords, as the user has them: the defaults, but where the preferences say otherwise. One set of
 * actions' own: an application's, or those of one of its windows that hears keys of its own.
 */
@Immutable
class Bindings(
	chords: Map<Bindable, List<Chord>>,
	/** The keyboard they are pressed on, which says what moving the cursor is matched by (Shift and Ctrl, or Option). */
	val keyboard: Keyboard = Keyboard.current,
) {
	/**
	 * Each action's chords, none of them twice, however they were given: a chord is one of an action's places, and a
	 * file written by hand may say one twice.
	 */
	val chords: PersistentMap<Bindable, PersistentList<Chord>> =
		chords.mapValues { (_, its) -> its.distinct().toPersistentList() }.toPersistentMap()

	fun of(action: Bindable): List<Chord> = chords[action].orEmpty()

	/** Everything that can be bound here, in the order it is listed. */
	val actions: List<Bindable> get() = chords.keys.toList()

	private val byChord: Map<Chord, List<Bindable>> by lazy {
		this.chords.entries
			.flatMap { (action, its) ->
				its.map { it to action }
			}.groupBy({ it.first }, { it.second })
	}

	/** What [chord] does, where everything bound acts in one place: the first thing bound to it. */
	fun action(chord: Chord): Bindable? = byChord[chord]?.firstOrNull()

	/**
	 * Everything [chord], as it is pressed, is a chord of, each with its chord as it is bound: what is bound to the
	 * chord itself, and then the moves of the cursor bound to its key, Shift and Ctrl aside, which say how moving
	 * chooses. So an action's own Shift chord comes before the move it would otherwise be.
	 */
	private fun pressed(chord: Chord): List<Pair<Bindable, Chord>> {
		val bare = chord.bare(keyboard)

		return byChord[chord].orEmpty().filter { !it.held }.map { it to chord } +
			byChord[bare]
				.orEmpty()
				.filter { it.moves && !it.held && bare != chord }
				.map { it to bare }
	}

	/**
	 * What is done while [chord] is held ([Bindable.held]): what is bound to the chord itself, and else what is bound
	 * to its key or button with nothing held, so that the modifiers are left to say how it is done (Shift, that a box
	 * chooses besides what is chosen).
	 */
	fun holding(chord: Chord): List<Bindable> =
		byChord[chord].orEmpty().filter { it.held }.ifEmpty {
			byChord[Chord(chord.trigger)].orEmpty().filter { it.held }
		}

	/**
	 * What [chord] does before whatever has the keyboard sees it, the keyboard being in [place], what is tried first
	 * first: the action of the content the keyboard is in, then the window's, each for a chord no text field types;
	 * and, while a window is open over the rest ([modal]), its own and nothing else, for any chord but one that types
	 * a character where text is typed. A move of the cursor is heard as its key is, whatever is held with it.
	 *
	 * A chord does one thing wherever it is pressed, but which thing can depend on what it is pressed on: each is
	 * tried in turn until one has something to do.
	 */
	fun before(
		chord: Chord,
		place: KeyboardPlace,
		modal: Scope.Modal? = null,
	): List<Bindable> {
		val bound = pressed(chord)

		if (modal != null)
			return bound
				.filter { (action, its) ->
					action.scope == modal && !(its.typesText && (modal.types || place.typing))
				}.map { it.first }

		val unheld = bound.filter { (_, its) -> its.typesNothing }

		return unheld.filter { (action, _) -> place.isIn(action.scope) }.map { it.first } +
			unheld.filter { (action, _) -> action.scope == Scope.Window }.map { it.first }
	}

	/**
	 * What [chord] does where whatever has the keyboard did not use it, the keyboard being in [place], what is tried
	 * first first: bound to a key a text field types, the action of the content the keyboard is in, then the window's,
	 * each only where no text is typed; then what is left to whatever has the keyboard, but not, where text is typed,
	 * for a chord that types a character, which is the text's. Nothing, while a window is open over the rest
	 * ([modal]): its own are heard first, and nothing else.
	 */
	fun after(
		chord: Chord,
		place: KeyboardPlace,
		modal: Scope.Modal? = null,
	): List<Bindable> {
		if (modal != null)
			return emptyList()

		val bound = pressed(chord)
		val held = bound.filter { (_, its) -> !its.typesNothing && !place.typing }

		return held.filter { (action, _) -> place.isIn(action.scope) }.map { it.first } +
			held.filter { (action, _) -> action.scope == Scope.Window }.map { it.first } +
			bound
				.filter { (action, its) ->
					action.scope == Scope.Leftover && !(its.typesText && place.typing)
				}.map { it.first }
	}

	/**
	 * Everything [chord] does, the keyboard being in [place]: what is heard [before] whatever has the keyboard, and
	 * then what is heard [after] it. What a mouse button does, which nothing that has the keyboard uses first.
	 */
	fun heard(
		chord: Chord,
		place: KeyboardPlace,
		modal: Scope.Modal? = null,
	): List<Bindable> = before(chord, place, modal) + after(chord, place, modal)

	/** These, with [action]'s chords [chords]. */
	fun with(action: Bindable, chords: List<Chord>): Bindings =
		Bindings(this.chords.putting(action, chords.toPersistentList()), keyboard)

	/**
	 * The actions other than [action] that [chord] would also do: a chord does one thing. A move of the cursor claims its
	 * key with Shift and Ctrl too, since those say how it chooses as it moves.
	 */
	fun clashes(action: Bindable, chord: Chord): List<Bindable> =
		chords.entries
			.filter { (other, its) ->
				other != action && its.any { same(action, chord, other, it) }
			}.map { it.key }

	/**
	 * These, with [chord] as [action]'s chord at [index] (or after its last, for an index past them), and taken from
	 * every action it [clashes] with. A move of the cursor is bound to its key alone, Shift and Ctrl aside.
	 */
	fun bound(action: Bindable, index: Int, chord: Chord): Bindings {
		val given =
			if (action.moves)
				chord.bare(keyboard)
			else
				chord

		val freed =
			chords.mapValues { (other, its) ->
				if (other == action)
					its
				else
					its.filterNot { same(action, given, other, it) }
			}
		val mine = freed[action].orEmpty()
		val placed =
			if (index < mine.size)
				mine.mapIndexed { at, it -> if (at == index) given else it }
			else
				mine.plusElement(given)

		return Bindings(freed + (action to placed), keyboard)
	}

	/** These, without [action]'s chord at [index]. */
	fun unbound(action: Bindable, index: Int): Bindings =
		with(action, of(action).filterIndexed { at, _ -> at != index })

	/** These, with [action]'s chords its defaults again. */
	fun reset(action: Bindable): Bindings = with(action, action.defaultsOn(keyboard))

	/** These, with every action's chords its defaults again. */
	fun defaults(): Bindings =
		Bindings(
			chords.keys.associateWith {
				it.defaultsOn(keyboard)
			},
			keyboard,
		)

	/**
	 * Whether [its], one of [other]'s chords, is [chord] of [action]'s: the same, or, for a move, the same key; and
	 * heard where [action]'s is ([Scope.meets]). What is heard only in a window open over the rest shares no chord
	 * with what is heard outside it. Asked too by an application whose windows hear sets of their own, of an action in
	 * one set and one in another, to say what a key bound in one would be taken from in the other.
	 */
	fun same(action: Bindable, chord: Chord, other: Bindable, its: Chord): Boolean =
		action.scope.meets(other.scope) &&
			(
				its == chord ||
					(
						(other.moves || action.moves) &&
							its.bare(keyboard) == chord.bare(keyboard)
					)
			)

	/** Whether [action]'s chords are not its defaults: whether the preferences say anything of it. */
	fun changed(action: Bindable): Boolean = of(action) != action.defaultsOn(keyboard)

	/**
	 * What the preferences say of these: each action whose chords are not what it has in [from] (its defaults, where
	 * that is nothing), as the preferences keep it.
	 */
	fun differences(from: Bindings? = null): PersistentMap<String, PersistentList<String>> =
		chords.keys
			.filter { of(it) != (from?.of(it) ?: it.defaultsOn(keyboard)) }
			.associate { action ->
				action.key to
					of(action).map { it.said(keyboard) }.toPersistentList()
			}.toPersistentMap()

	override fun equals(other: Any?): Boolean = other is Bindings && chords == other.chords

	override fun hashCode(): Int = chords.hashCode()

	override fun toString(): String = "Bindings($chords)"

	companion object {
		/** No bindings: of no actions. */
		val NONE = Bindings(emptyMap())

		/**
		 * The bindings of [actions], pressed on [keyboard]: each as [written] has it (the preferences: an action's
		 * key, and its chords as they are shown), where it is named there, with the chords written that read as
		 * chords; and its defaults where not. A chord does one thing, and what the user wrote is what it does: a chord
		 * written for one action is not also the default of another heard where it is, which keeps only the defaults
		 * nothing written has (a default the application gave an action after the user had given its chord to
		 * another).
		 */
		fun of(
			actions: List<Bindable>,
			written: Map<String, List<String>>,
			keyboard: Keyboard = Keyboard.current,
		): Bindings {
			val said =
				actions
					.mapNotNull { action ->
						written[action.key]?.let { its ->
							action to its.mapNotNull { Chord.parse(it, keyboard) }
						}
					}.toMap()
			// Of nothing, for what they say of two chords: whether one is the other, on this keyboard.
			val rules = Bindings(emptyMap(), keyboard)

			return Bindings(
				actions.associateWith { action ->
					said[action]
						?: action.defaultsOn(keyboard).filter { chord ->
							said.none { (other, theirs) ->
								theirs.any { rules.same(action, chord, other, it) }
							}
						}
				},
				keyboard,
			)
		}

		/** The bindings of [actions] as they come, pressed on [keyboard]: each with its defaults. */
		fun of(actions: List<Bindable>, keyboard: Keyboard = Keyboard.current): Bindings =
			of(actions, emptyMap(), keyboard)
	}
}

/** The bindings a window looks chords up in: the user's, given by whoever runs the application. */
val LocalBindings = staticCompositionLocalOf { Bindings.NONE }
