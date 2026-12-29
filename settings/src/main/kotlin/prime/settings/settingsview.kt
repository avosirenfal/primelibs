package prime.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import prime.keys.Bindable
import prime.keys.Chord
import prime.keys.KeyLayer
import prime.keys.Keyboard
import prime.keys.Layered
import prime.ui.Changer
import prime.ui.Glyph
import prime.ui.LocalPalette
import prime.ui.Radius
import prime.ui.Space
import prime.ui.TextPart
import prime.ui.rememberChanger
import prime.ui.rememberPart
import prime.window.WindowLocals

/*
 * The preferences window. Its edits are one value ([Settings]) that the window replaces with each change and applies
 * when the user does; the window only draws it and says what was done to it. What its pages are is its
 * application's to say: each is a [SettingsPage], made of the layouts every window of the program is (layout.kt), a
 * page of sections, each a card of rows, each row a setting and its control. The pages every application has are
 * made here ([displayPage], [inputPage], [bindingsPage]); its own, by [settingsPage].
 *
 * On a page that rebinds keys, a binding clicked waits for a chord: whatever is pressed next, a key with what
 * modifiers are held, or a mouse button (middle, back or forward), is taken; Escape stops waiting instead.
 */

/** The keys of the pages every application has, by which a window is opened at one ([Settings.page]). */
object Pages {
	const val DISPLAY = "display"
	const val INPUT = "input"
	const val BINDINGS = "bindings"
}

/**
 * A page of the preferences window: what it is known by ([key]), its [label] and [glyph] in the list of pages, and
 * what draws it ([content]), given the window's edits, what changes them, and the field of its own that Ctrl+F goes
 * to, where it [finds]. A page that rebinds keys says which ([keys]): a chord awaited there is every key pressed in
 * the window.
 */
@Immutable
class SettingsPage<P>(
	val key: String,
	val label: String,
	val glyph: Glyph,
	val keys: BoundKeys<P>? = null,
	val finds: Boolean = keys != null,
	val content: @Composable (
		settings: Settings<P>,
		change: Changer<Settings<P>>,
		filter: FocusRequester,
	) -> Unit,
)

/**
 * A page that shows the preferences as they are edited, and changes them: what most pages are. [content] is given
 * them, and what changes them, and makes each of its parts one for its own part of them (`rememberPart`).
 */
fun <P> settingsPage(
	key: String,
	label: String,
	glyph: Glyph,
	content: @Composable (preferences: P, change: Changer<P>) -> Unit,
): SettingsPage<P> =
	SettingsPage(key, label, glyph) { settings, change, _ ->
		content(settings.edited, change.rememberPart(Settings<P>::edited) { copy(edited = it) })
	}

/**
 * The Display page ([DisplayPage]) of preferences that keep how windows look as their [look], put back [into] them
 * (`displayPage(Preferences::look) { copy(look = it) }`): a property of theirs, or whatever reads it from them, where
 * it is kept further in. [more] is the application's own sections, under the page's.
 */
fun <P> displayPage(
	look: (P) -> Look,
	label: String = "Display",
	describe: (TextPart) -> String = ::descriptionOf,
	more: @Composable ColumnScope.(preferences: P, change: Changer<P>) -> Unit = { _, _ -> },
	into: P.(Look) -> P,
): SettingsPage<P> =
	settingsPage(Pages.DISPLAY, label, Glyph.Desktop) { preferences, change ->
		DisplayPage(
			look(preferences),
			change.rememberPart(look) { value, made -> value.into(made) },
			label,
			describe,
		) { more(preferences, change) }
	}

/** The Input page ([InputPage]) of preferences that keep how windows are scrolled in their [look]. */
fun <P> inputPage(
	look: (P) -> Look,
	label: String = "Input",
	more: @Composable ColumnScope.(preferences: P, change: Changer<P>) -> Unit = { _, _ -> },
	into: P.(Look) -> P,
): SettingsPage<P> =
	settingsPage(Pages.INPUT, label, Glyph.Mouse) { preferences, change ->
		InputPage(
			look(preferences),
			change.rememberPart(look) { value, made -> value.into(made) },
			label,
		) { more(preferences, change) }
	}

/**
 * The page that rebinds the keys of [actions] ([BindingsPage]), of preferences that keep what differs from the
 * actions' defaults as [written] (an action's key, and its chords as they are shown: `Bindings.differences`), put
 * back [into] them (`bindingsPage(actions, Preferences::bindings) { copy(bindings = it) }`).
 */
fun <P> bindingsPage(
	actions: PersistentList<Bindable>,
	written: (P) -> PersistentMap<String, PersistentList<String>>,
	label: String = "Key bindings",
	key: String = Pages.BINDINGS,
	keyboard: Keyboard = Keyboard.current,
	into: P.(PersistentMap<String, PersistentList<String>>) -> P,
): SettingsPage<P> {
	val keys =
		BoundKeys(actions, keyboard, written) { preferences: P, differences ->
			preferences.into(differences)
		}

	return bindingsPage(keys, label, key)
}

/**
 * The page that rebinds the keys of [actions] in one [layer] of the layers the preferences keep as [layered], put
 * back [into] them: listed by the layer's name, and known by its key, unless it is said otherwise. [marks] is what
 * the application says of the actions there, as the preferences are edited.
 */
fun <P> layerPage(
	actions: PersistentList<Bindable>,
	layer: KeyLayer,
	layered: (P) -> Layered,
	label: String = layer.label,
	key: String = "${Pages.BINDINGS}:${layer.key}",
	keyboard: Keyboard = Keyboard.current,
	marks: (P) -> BindingMarks = { BindingMarks.NONE },
	into: P.(Layered) -> P,
): SettingsPage<P> =
	bindingsPage(
		BoundKeys(actions, keyboard, layer, layered) { preferences: P, made ->
			preferences.into(made)
		},
		label,
		key,
		marks,
	)

/** The page that rebinds [keys] ([BindingsPage]), listed as [label] and known by [key]. */
fun <P> bindingsPage(
	keys: BoundKeys<P>,
	label: String,
	key: String,
	marks: (P) -> BindingMarks = { BindingMarks.NONE },
): SettingsPage<P> =
	SettingsPage(key, label, Glyph.Keyboard, keys) { settings, change, filter ->
		BindingsPage(
			remember(settings.edited, settings.hearing) { keys.rebinding(settings) },
			filter,
			// Each change is made to the keys as the preferences have them when it is made.
			change.rememberPart(keys::rebinding, keys::rebound),
			label,
			keys.layer.takeIf { it.inherited.isNotEmpty() },
			remember(settings.edited) { marks(settings.edited) },
		)
	}

/**
 * The preferences window over [settings], with [pages], the first shown where the settings name none: each change
 * reported to [onChange], applied by [onApply], and left by [onClose], or by Escape where nothing uses the key. The
 * chords for undo and redo ([undo], [redo]: the application's own, where it binds them), wherever nothing that has
 * the keyboard takes them (a field's own typing), are [onUndo] and [onRedo]. While something stops what is changed
 * from being applied, [blocked] says what.
 */
@Composable
fun <P> SettingsView(
	settings: Settings<P>,
	pages: PersistentList<SettingsPage<P>>,
	onChange: (Settings<P>) -> Unit,
	onApply: () -> Unit,
	onClose: () -> Unit,
	modifier: Modifier = Modifier,
	undo: PersistentList<Chord> = SettingsKeys.UNDO,
	redo: PersistentList<Chord> = SettingsKeys.REDO,
	onUndo: () -> Unit = {},
	onRedo: () -> Unit = {},
	blocked: String? = null,
) {
	val filter = remember { FocusRequester() }
	// What every page changes the settings by, made to them as they are when each change is: the same one for as long
	// as the window is open, so a page is not composed again for every change to settings it does not show.
	val change = rememberChanger(settings, onChange)
	val shown = pages.firstOrNull { it.key == settings.page } ?: pages.first()
	val keys = shown.keys
	val rebinding =
		remember(keys, settings.edited, settings.hearing) { keys?.rebinding(settings) }

	SettingsFrame(
		pages,
		shown,
		SettingsPage<P>::label,
		SettingsPage<P>::glyph,
		onPage = { page -> change { it.at(page.key) } },
		rebinding = rebinding,
		onRebinding = { rebinding ->
			change { current -> keys?.rebound(current, rebinding) ?: current }
		},
		changed = settings.changed,
		onApply = onApply,
		onClose = onClose,
		modifier = modifier,
		undo = undo,
		redo = redo,
		onUndo = onUndo,
		onRedo = onRedo,
		filter = filter,
		blocked = blocked,
		finds = shown.finds,
	) { page ->
		// A page's own state (a list scrolled, a row unfolded) is that page's, and gone with it.
		key(page.key) { page.content(settings, change, filter) }
	}
}

/**
 * [content], a window of settings, as a layer over the window it is opened in: for an application that shows its
 * preferences in its own window, and not in one apart. Nothing behind it can be reached while it is there, by the
 * pointer or by the keyboard: a key pressed is the layer's, so a chord awaited in it is not also something the
 * window behind does. It is as large as a window of settings is, where the window behind has that much room, and is
 * left by what [content] is left by ([SettingsView]'s Close, and Escape).
 */
@Composable
fun SettingsLayer(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
	val shape = RoundedCornerShape(Radius.large)

	Popup(
		alignment = Alignment.Center,
		properties =
			PopupProperties(
				focusable = true,
				dismissOnBackPress = false,
				dismissOnClickOutside = false,
			),
	) {
		WindowLocals {
			val palette = LocalPalette.current

			Box(
				Modifier.fillMaxSize().background(palette.scrim).padding(Space.xl),
				contentAlignment = Alignment.Center,
			) {
				Box(
					modifier
						.widthIn(max = SETTINGS_SIZE.width)
						.heightIn(max = SETTINGS_SIZE.height)
						.shadow(24.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
						.border(1.dp, palette.border, shape)
						.clip(shape)
						.testTag("settings-layer"),
				) { content() }
			}
		}
	}
}
