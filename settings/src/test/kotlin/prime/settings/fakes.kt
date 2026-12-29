@file:UseSerializers(PersistentListSerializer::class, PersistentMapSerializer::class)

package prime.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import prime.keys.Bindable
import prime.keys.Bindings
import prime.keys.Chord
import prime.keys.KeyGroup
import prime.keys.KeyLayer
import prime.keys.Keyboard
import prime.keys.Layered
import prime.keys.Scope
import prime.keys.defaultChords
import prime.keys.typedIn
import prime.ui.Card
import prime.ui.CardItem
import prime.ui.Changer
import prime.ui.Field
import prime.ui.Glyph
import prime.ui.Labelled
import prime.ui.Page
import prime.ui.Section
import prime.ui.SettingRow
import prime.ui.Switch
import prime.ui.TextPart
import prime.ui.rememberPart
import prime.values.PersistentListSerializer
import prime.values.PersistentMapSerializer

/*
 * An application as the tests have one: its actions, bound as an application's are; its preferences, which hold how
 * its windows look, what of its keys differs from their defaults, and a setting or two of its own; and the pages of
 * its preferences window, the last of them its own. Nothing in the module knows them; they are what an application
 * would say.
 */

/** The groups the actions are in, in the order they are listed. */
internal object Groups {
	val Places = KeyGroup("Navigation")
	val Completion = KeyGroup("Completion")
	val History = KeyGroup("History")
	val View = KeyGroup("View")
	val Project = KeyGroup("Project")
	val Palette = KeyGroup("Command palette", "Heard while the palette is open.")
}

/** The editor: the content, which types. */
internal val EDITOR = Scope.Content("editor", types = true)

/** The palette of commands, open over the window: its keyboard is always in its field. */
internal val PALETTE = Scope.Modal("command palette", types = true)

/** Everything the application does from the keyboard or a mouse button, with the chords that do it by default. */
internal enum class Act(
	override val label: String,
	override val scope: Scope,
	override val group: KeyGroup,
	private vararg val written: String,
) : Bindable {
	Back("Back", Scope.Window, Groups.Places, "Alt+Left", "Mouse Back"),
	Forward("Forward", Scope.Window, Groups.Places, "Alt+Right", "Mouse Forward"),
	Parent("Parent node", Scope.Window, Groups.Places, "Alt+Up", "Backspace"),
	Run("Run completion", EDITOR, Groups.Completion, "Ctrl+Enter"),
	Retry("Run again", EDITOR, Groups.Completion, "Ctrl+Shift+Enter"),
	Stop("Cancel completion", Scope.Leftover, Groups.Completion, "Escape"),
	Undo("Undo", Scope.Leftover, Groups.History, "Ctrl+Z"),
	Redo("Redo", Scope.Leftover, Groups.History, "Ctrl+Shift+Z", "Ctrl+Y"),
	Refresh("Refresh", Scope.Window, Groups.View, "F5", "Ctrl+R"),
	ZoomIn("Zoom in", Scope.Window, Groups.View, "Ctrl+Equals", "Ctrl+Plus"),
	ZoomOut("Zoom out", Scope.Window, Groups.View, "Ctrl+Minus"),
	ZoomReset("Reset zoom", Scope.Window, Groups.View, "Ctrl+0"),
	ToggleTree("Toggle tree", Scope.Window, Groups.View),
	Open("Open project", Scope.Window, Groups.Project, "Ctrl+O"),
	Save("Save project", Scope.Window, Groups.Project, "Ctrl+S"),
	Preferences("Preferences", Scope.Window, Groups.Project, "Ctrl+P"),
	Commands("Command palette", Scope.Window, Groups.Project, "Ctrl+Shift+P"),
	ShowActions("Show actions", PALETTE, Groups.Palette, "Right"),
	Choose("Run command", PALETTE, Groups.Palette, "Enter"),
	Close("Close palette", PALETTE, Groups.Palette, "Escape"),
	;

	override val key: String get() = name

	override val defaults: List<Chord> by lazy {
		defaultChords(name, written.toList(), Keyboard.Pc)
	}

	companion object {
		val ALL: PersistentList<Bindable> = entries.toPersistentList()

		/** The actions as they come, pressed on a PC's keyboard, whatever platform the tests run on. */
		val DEFAULT: Bindings by lazy { Bindings.of(ALL, Keyboard.Pc) }
	}
}

/** [text] as a chord, in a PC's names. */
internal fun chord(text: String): Chord =
	Chord.parse(text, Keyboard.Pc) ?: error("“$text” is not a chord")

/**
 * The application's preferences: how its windows [look], what of its keys differs from their defaults ([bindings]),
 * what differs again where a file is picked ([picker]),
 * where it asks for completions ([endpoint]), and whether its window shows its tree, which the window sets by itself
 * and the preferences window never does ([tree]).
 */
@Serializable
internal data class Prefs(
	val look: Look = Look(),
	val bindings: PersistentMap<String, PersistentList<String>> = persistentMapOf(),
	val picker: PersistentMap<String, PersistentList<String>> = persistentMapOf(),
	val endpoint: String = "http://localhost:8080/v1",
	val streams: Boolean = true,
	val tree: Boolean = true,
) : Editable<Prefs> {
	override fun over(base: Prefs, current: Prefs): Prefs =
		current.copy(
			look = look.over(base.look, current.look),
			bindings = kept(base.bindings, bindings, current.bindings),
			picker = kept(base.picker, picker, current.picker),
			endpoint = kept(base.endpoint, endpoint, current.endpoint),
			streams = kept(base.streams, streams, current.streams),
		)

	/** The actions' chords as these have them. */
	val keys: Bindings get() = Bindings.of(Act.ALL, bindings, Keyboard.Pc)

	/** The keys in their layers: those that hold everywhere, and those of a picker over them. */
	val layered: Layered get() =
		Layered(persistentMapOf(EVERYWHERE.key to bindings, PICKER.key to picker))

	/** These, with their keys as [made] has them in their layers. */
	fun layered(made: Layered): Prefs =
		copy(bindings = made.of(EVERYWHERE), picker = made.of(PICKER))
}

/** The keys that hold wherever the application's windows are. */
internal val EVERYWHERE = KeyLayer("everywhere", "Everywhere")

/** The keys where a file is picked: those that hold everywhere, but for what is set here. */
internal val PICKER = KeyLayer("picker", "Picker", EVERYWHERE)

/** The application's own page: where completions are asked for, typed into a field, and whether they stream. */
@Composable
internal fun InferencePage(endpoint: String, streams: Boolean, change: Changer<Prefs>) {
	val typed = change.rememberPart(Prefs::endpoint) { copy(endpoint = it) }

	Page("Inference") {
		Section("API") {
			Card {
				CardItem {
					Labelled("Endpoint", help = "An OpenAI-compatible completions API.") {
						Field(
							endpoint,
							{ text -> typed { text } },
							Modifier.fillMaxWidth().typedIn().testTag("endpoint"),
							hint = "https://api.example.com/v1",
						)
					}
				}
				SettingRow("Stream", description = "Show a completion as it is written.") {
					Switch(streams, Modifier.testTag("streams")) {
						change { current -> current.copy(streams = it) }
					}
				}
			}
		}
	}
}

/**
 * The pages of the application's preferences window: the three every application has, and its own. Made when first
 * asked for, the actions being made by then.
 */
internal val PAGES: PersistentList<SettingsPage<Prefs>> by lazy {
	persistentListOf(
		displayPage(Prefs::look, describe = {
			if (it == TextPart.Content)
				"The editor and the tree"
			else
				descriptionOf(it)
		}) { copy(look = it) },
		inputPage(Prefs::look) { copy(look = it) },
		bindingsPage(Act.ALL, Prefs::bindings, keyboard = Keyboard.Pc) { copy(bindings = it) },
		settingsPage("inference", "Inference", Glyph.Network) { preferences, change ->
			InferencePage(preferences.endpoint, preferences.streams, change)
		},
	)
}

/** The keys of the application's preferences, as its bindings page binds them. */
internal val KEYS: BoundKeys<Prefs> by lazy { PAGES.firstNotNullOf { it.keys } }

/** The text field tagged [tag], or within what is. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.field(tag: String): SemanticsNodeInteraction =
	onNode(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))))

/** [key] pressed on whatever has the keyboard. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.press(key: Key) {
	onNode(isFocused()).performKeyInput { pressKey(key) }
	waitForIdle()
}

/** [key] pressed with Ctrl held, and Shift too where [shift], on whatever has the keyboard. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.ctrl(key: Key, shift: Boolean = false) {
	onNode(isFocused()).performKeyInput {
		withKeyDown(Key.CtrlLeft) {
			if (shift)
				withKeyDown(Key.ShiftLeft) { pressKey(key) }
			else
				pressKey(key)
		}
	}
	waitForIdle()
}
