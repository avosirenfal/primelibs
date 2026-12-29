package prime.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList
import prime.keys.Bindable
import prime.keys.Chord
import prime.keys.Finding
import prime.keys.Hearing
import prime.keys.KeyLayer
import prime.keys.Keyboard
import prime.keys.ModifierKey
import prime.keys.Rebinding
import prime.keys.Scope
import prime.keys.Slot
import prime.keys.mouseChords
import prime.ui.Act
import prime.ui.ButtonRow
import prime.ui.Changer
import prime.ui.Chip
import prime.ui.ChipLook
import prime.ui.LocalPalette
import prime.ui.LocalType
import prime.ui.Page
import prime.ui.Radius
import prime.ui.Space
import prime.ui.Tip

/*
 * The page that rebinds keys, of whatever window has keys to rebind. Its actions are listed in the groups they
 * belong to (what gets around, what acts on what is shown, what moves the cursor), each with its chords on caps; one
 * whose chords are not as they came is marked, and can be put back.
 *
 * A cap clicked waits for a chord: whatever is pressed next, a key with what modifiers are held, or a mouse button
 * (middle, back or forward), is taken; Escape stops waiting instead. The actions shown are narrowed by words typed
 * (an action's name, its group's, or a chord's), by a chord pressed in the window that finds one, to those that
 * are changed, or to those the application marks; a group none of whose actions is shown is not listed.
 *
 * The keys are an application's one set, or one layer of several ([KeyLayer]): of a layer that inherits from
 * another, an action's chords are as they came while they are what it inherits, which the row says, and what puts
 * them back makes them that again. What the application knows of an action's keys that the bindings cannot (that
 * something of its own has a chord first, and it never reaches the action) it says as [BindingMarks], which the page
 * draws and knows nothing more of.
 */

/** What an application says of one chord of an action: [says], when the pointer rests on it, the chord drawn in red. */
@Immutable
data class ChordMark(
	val says: String,
)

/**
 * What an application says of one action on the page that rebinds keys: which of its [chords] are marked, a [note]
 * under its name (in red where it is [grave]), and what puts right what the note says, in one click ([remedy]).
 */
@Immutable
data class BindingMark(
	val chords: PersistentMap<Chord, ChordMark> = persistentMapOf(),
	val note: String? = null,
	val grave: Boolean = true,
	val remedy: Act? = null,
)

/**
 * What an application says of the actions on the page that rebinds keys, by action ([of]). Where [label] says what
 * the grave ones are ("taken by the terminal"), the page counts them and shows only those when asked to.
 */
@Immutable
data class BindingMarks(
	val label: String? = null,
	val of: PersistentMap<Bindable, BindingMark> = persistentMapOf(),
) {
	/** How many actions are gravely marked. */
	val grave: Int get() = of.values.count { it.grave }

	companion object {
		/** Nothing said of any action. */
		val NONE = BindingMarks()
	}
}

/**
 * The words the page says of its rows, which differ where the keys are a layer's: what a row not as it came is
 * ([changed]: "3 changed"), what puts it back ([reset]) and puts all back ([resetAll]), and what a row as it came
 * says in that place ([idle], with [idleTip] when the pointer rests on it): nothing, for keys that inherit from
 * nothing.
 */
@Immutable
data class BindingWords(
	val changed: String = "changed",
	val reset: String = "Reset",
	val resetAll: String = "Reset all",
	val idle: String? = null,
	val idleTip: String? = null,
	val none: String = "No shortcuts have been changed.",
) {
	companion object {
		/** The words for the keys of [layer]: those of a set of its own, for one that inherits from no other. */
		fun of(layer: KeyLayer?): BindingWords {
			val from = layer?.inherited?.firstOrNull() ?: return BindingWords()

			return BindingWords(
				changed = "set for ${layer.label}",
				reset = "Inherit",
				resetAll = "Inherit all",
				idle = from.label,
				idleTip =
					"Inherited from ${from.label}. Changed here, it is set for ${layer.label} only.",
				none = "Every shortcut is inherited from ${from.label}.",
			)
		}
	}
}

/**
 * Every action of [rebinding], in its groups, each with its chords, clicked to be bound anew, removed, or added to;
 * the changes made through [change]. [filter] is the field Ctrl+F goes to. [above] is drawn over the list (whose
 * keys these are, where a window has more than one set). The keys are those of [layer], where the application has
 * them in layers, and [marks] is what it says of them besides.
 *
 * A chord is awaited by whatever holds the page: every key pressed while [Rebinding.listening] is to be given to
 * [Rebinding.pressed], and none left for anything else, as [SettingsFrame] does.
 */
@Composable
fun BindingsPage(
	rebinding: Rebinding,
	filter: FocusRequester,
	change: Changer<Rebinding>,
	title: String = "Key bindings",
	layer: KeyLayer? = null,
	marks: BindingMarks = BindingMarks.NONE,
	above: @Composable ColumnScope.() -> Unit = {},
) {
	Page(
		title,
		"Click a shortcut, then press a key or mouse button. Escape cancels.",
		scrolls = false,
	) {
		above()
		BindingsList(rebinding, filter, change, marks, BindingWords.of(layer))
	}
}

/**
 * The page's list, for a page that holds more than it (one of several tabs): the bar that narrows it, what the last
 * chord was taken from or why it was refused, the groups of actions, and what puts all back. It fills what room is
 * left in the column it is put in.
 */
@Composable
fun ColumnScope.BindingsList(
	rebinding: Rebinding,
	filter: FocusRequester,
	change: Changer<Rebinding>,
	marks: BindingMarks = BindingMarks.NONE,
	words: BindingWords = BindingWords(),
) {
	val palette = LocalPalette.current
	val type = LocalType.current
	val bindings = rebinding.bindings
	val keyboard = bindings.keyboard
	val finding = rebinding.finding
	val seeking = rebinding.hearing as? Hearing.Seeking

	// What a row changes is made from the bindings as they are when it is clicked: given this, and no more of the
	// bindings than its own chords and whether one of its places is waiting for a key, a row is composed again only
	// when those change, and not for every letter typed into the filter.

	// Those shown, in their groups, in the order the actions are in: a group with none shown is not there.
	val groups =
		bindings.actions
			.filter {
				finding.shows(
					it,
					bindings.of(it),
					keyboard,
					rebinding.base(it),
					marks.of[it]?.grave == true,
				)
			}.groupBy { it.group }

	/** What is shown made [to], or everything, where it is that already. */
	fun toggled(to: Finding) =
		change {
			it.finding(
				if (finding == to)
					Finding.ALL
				else
					to,
			)
		}

	KeysBar(
		(finding as? Finding.Words)?.text.orEmpty(),
		{ change { current -> current.finding(Finding.Words(it)) } },
		"Search actions, groups and keys (${keyboard.primaryName}+F)",
		filter,
		finding = seeking != null || finding is Finding.Shortcut,
		// Opened afresh, every action is shown until a shortcut is pressed; pressed again, it closes.
		onFind = {
			change {
				if (it.hearing is Hearing.Seeking)
					it.finding(Finding.ALL)
				else
					it.seeking()
			}
		},
		chips = {
			// What the window that finds a shortcut found, while it is what is shown: let go of by its ×.
			(finding as? Finding.Shortcut)?.let { found ->
				Chip(
					found.chord.said(keyboard),
					removeTag = "found:remove",
					onRemove = { change { it.finding(Finding.ALL) } },
				) { change { it.seeking() } }
			}
			// How many the application marks, where it counts them: clicked, only those are shown.
			marks.label?.let { label ->
				if (marks.grave > 0 || finding == Finding.Marked)
					FilterChip(
						"${marks.grave} $label",
						"bindings-marked",
						finding == Finding.Marked,
					) { toggled(Finding.Marked) }
			}
			// How many are not as they came, where any is: clicked, only those are shown; clicked again, all.
			if (rebinding.changed > 0 || finding == Finding.Changed)
				FilterChip(
					"${rebinding.changed} ${words.changed}",
					"bindings-changed",
					finding == Finding.Changed,
				) { toggled(Finding.Changed) }
		},
	) {
		if (seeking != null)
			KeyFinder(
				"Find by shortcut",
				seeking.found?.said(keyboard),
				"Press a shortcut",
				onKey = { key ->
					if (key.type == KeyEventType.KeyDown)
						Chord.of(key)?.let { chord -> change { it.pressed(chord) } }
				},
				onClose = { change { it.cancelled() } },
			) {
				Row(
					Modifier
						.fillMaxWidth()
						.background(
							palette.sunken,
							RoundedCornerShape(bottomStart = Radius.large, bottomEnd = Radius.large),
						).mouseChords { chord -> change { it.pressed(chord) } }
						.padding(horizontal = Space.l, vertical = Space.m)
						.testTag("mouse-shortcut"),
					verticalAlignment = Alignment.CenterVertically,
				) {
					Text(
						"For a mouse shortcut, press the middle, back or forward button here.",
						style = type.muted,
					)
				}
			}
	}
	rebinding.took?.let { took ->
		val from = namesOf(took.from.map { it.label })

		Text(
			"${took.chord.said(keyboard)} was removed from $from.",
			style = type.body.copy(color = palette.accentText),
			modifier = Modifier.testTag("bindings-took"),
		)
	}
	rebinding.refused?.let { chord ->
		Text(
			refusalOf(rebinding.awaited?.action?.scope, chord, keyboard),
			style = type.body.copy(color = palette.dangerText),
			modifier = Modifier.testTag("bindings-refused"),
		)
	}
	KeyList(
		empty =
			if (groups.isNotEmpty())
				null
			else
				when (finding) {
					is Finding.Shortcut ->
						"${finding.chord.said(keyboard)} isn't assigned to anything."
					Finding.Changed -> words.none
					Finding.Marked, is Finding.Words -> "No matching actions."
				},
	) {
		groups.entries.forEachIndexed { at, (group, actions) ->
			item(key = "group:${group.label}") {
				KeyGroupHeading(group.label, group.note, first = at == 0)
			}
			items(actions, key = { it.key }) { action ->
				BindingRow(
					action,
					bindings.of(action).toPersistentList(),
					rebinding.changed(action),
					rebinding.awaited?.takeIf { it.action == action },
					keyboard,
					marks.of[action],
					words,
					change,
				)
			}
		}
	}
	ButtonRow(
		null,
		aside =
			listOf(
				Act(words.resetAll, "reset-all", rebinding.changed > 0) {
					change { it.resetAll() }
				},
			).toPersistentList(),
	)
}

/**
 * Why an action that acts in [scope] cannot be given [chord], as the page says it: the keyboard is in text wherever
 * the action would be heard, and the text has the key first.
 */
internal fun refusalOf(scope: Scope?, chord: Chord, keyboard: Keyboard): String {
	val key = chord.said(keyboard)
	val held = "${keyboard.primaryName} or ${keyboard.nameOf(ModifierKey.Alt)}"

	return when (scope) {
		is Scope.Content -> "$key edits text in the ${scope.name}, so it needs $held."
		else -> "$key types text, so it needs $held."
	}
}

/**
 * One action: a dot where its chords are not as they came ([changed]), its name, where it acts (where that is not
 * everywhere), what the application says of it ([mark]), its chords on caps, as [keyboard] names them, and, where
 * they are changed, what puts them back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BindingRow(
	action: Bindable,
	chords: PersistentList<Chord>,
	changed: Boolean,
	awaited: Slot?,
	keyboard: Keyboard,
	mark: BindingMark?,
	words: BindingWords,
	change: Changer<Rebinding>,
) {
	val palette = LocalPalette.current
	val type = LocalType.current

	KeyRow(
		"binding:${action.key}",
		action.label,
		changed,
		changedTag = "binding-changed:${action.key}",
		where = action.where,
		reset = words.reset,
		resetTag = "reset:${action.key}",
		onReset = { change { it.reset(action) } },
		idle = words.idle,
		idleTip = words.idleTip,
		under = {
			mark?.note?.let { note ->
				Text(
					note,
					style =
						type.muted.copy(
							color =
								if (mark.grave)
									palette.dangerText
								else
									palette.textFaint,
						),
					modifier = Modifier.testTag("binding-note:${action.key}"),
				)
			}
			mark?.remedy?.let { remedy ->
				Text(
					remedy.label,
					style = type.muted.copy(color = palette.accentText),
					modifier =
						Modifier
							.clickable(enabled = remedy.enabled, onClick = remedy.onClick)
							.testTag(remedy.tag),
				)
			}
		},
	) {
		FlowRow(
			horizontalArrangement = Arrangement.spacedBy(Space.xs),
			verticalArrangement = Arrangement.spacedBy(Space.xs),
		) {
			chords.forEach { chord ->
				val slot = Slot.Bound(action, chord)
				val pressing = awaited == slot
				val said = chord.said(keyboard)
				val marked = mark?.chords?.get(chord)

				val cap =
					@Composable {
						Chip(
							if (pressing)
								"Press a key…"
							else
								said,
							Modifier.testTag("chord:${if (pressing) "awaited" else said}"),
							strong = pressing,
							removeTag = "remove:$said",
							onRemove = { change { it.removed(slot) } }.takeIf { !pressing },
							look =
								if (marked != null)
									ChipLook.Danger
								else
									ChipLook.Plain,
						) { change { it.awaiting(slot) } }
					}

				marked?.let { Tip(it.says) { cap() } } ?: cap()
			}

			val added = Slot.New(action)
			val adding = awaited == added

			Chip(
				if (adding) "Press a key…" else "+",
				Modifier.testTag(if (adding) "chord:awaited" else "chord:+"),
				strong = adding,
			) { change { it.awaiting(added) } }
		}
	}
}

/** “Back” and “Forward”: what a key was taken from, named as the bindings page names it. */
private fun namesOf(names: List<String>): String = names.joinToString(" and ") { "“$it”" }
