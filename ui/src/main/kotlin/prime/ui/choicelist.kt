package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList

/**
 * What a page arranges, down its side, in [groups] under their headings: a field over them narrows them as it is
 * typed into, so that whatever there is is found. The one [chosen] is lit; one [marked] (given anything of its own)
 * has a dot. Each choice is told from the others by what it is written as (`toString`), within the whole list.
 */
@Composable
fun <T> ChoiceList(
	groups: PersistentList<Pair<String, PersistentList<T>>>,
	chosen: T,
	label: (T) -> String,
	glyph: (T) -> Glyph? = { null },
	marked: (T) -> Boolean = { false },
	tag: String = "choices",
	hint: String = "Filter",
	modifier: Modifier = Modifier,
	onChoose: (T) -> Unit,
) {
	val palette = LocalPalette.current
	var typed by remember { mutableStateOf("") }

	val shown =
		groups.map { (heading, group) ->
			heading to
				group.filter {
					typed.isBlank() ||
						label(
							it,
						).contains(typed.trim(), ignoreCase = true)
				}
		}

	Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s)) {
		Field(
			typed,
			{
				typed = it
			},
			Modifier.fillMaxWidth().testTag("$tag-filter"),
			hint = hint,
			leading = Glyph.Search,
		)
		Card(Modifier.weight(1f)) {
			LazyScrollArea(Modifier.fillMaxSize(), padding = PaddingValues(Space.xs)) {
				for ((heading, group) in shown) {
					if (group.isNotEmpty())
						item(key = heading) { ListHeading(heading) }
					items(group, key = { it.toString() }) { choice ->
						ListRow(
							label(choice),
							Modifier.testTag("$tag:${label(choice)}"),
							chosen = choice == chosen,
							glyph = glyph(choice),
							trailing =
								if (marked(choice)) {
									{ Box(Modifier.size(6.dp).background(palette.accentText, CircleShape)) }
								} else {
									null
								},
						) { onChoose(choice) }
					}
				}
				if (shown.all { it.second.isEmpty() })
					item(key = "none") { ListHeading("No matches") }
			}
		}
	}
}
