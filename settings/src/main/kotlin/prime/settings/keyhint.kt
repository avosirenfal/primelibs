package prime.settings

import androidx.compose.runtime.Composable
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList
import prime.keys.Chord
import prime.ui.KeyHint

/*
 * A chord said beside what it does: the component library's hint ([prime.ui.KeyHint]), which knows of no chord,
 * given the caps a chord is pressed on.
 */

/** What a key does, and the key: each part of [chord] on a cap of its own. */
@Composable
fun KeyHint(label: String, chord: Chord) = KeyHint(label, capsOf(chord))

/** [chord] as the caps it is pressed on: `Ctrl`, `↵`. */
fun capsOf(chord: Chord): PersistentList<String> =
	chord
		.toString()
		.split('+')
		.map {
			when (it) {
				"Enter" -> "↵"
				"Escape" -> "Esc"
				"Comma" -> ","
				"Up" -> "↑"
				"Down" -> "↓"
				"Left" -> "←"
				"Right" -> "→"
				else -> it
			}
		}.toPersistentList()
