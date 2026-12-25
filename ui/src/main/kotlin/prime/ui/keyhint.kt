package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.PersistentList

/*
 * A key said beside what it does, as a status bar or a page of help says it: the words, then each part of the chord
 * on a cap of its own. What the caps of a chord are, whoever knows the chords says (the settings library's `capsOf`).
 */

/** What a key does, and the key, as the [caps] it is pressed on. */
@Composable
fun KeyHint(label: String, caps: PersistentList<String>) {
	val type = LocalType.current

	Row(
		horizontalArrangement = Arrangement.spacedBy(Space.xs),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Text(label, style = type.muted, maxLines = 1)
		Spacer(Modifier.width(Space.xxs))
		for (cap in caps)
			KeyCap(cap)
	}
}

/** A key, as the cap it is pressed on. */
@Composable
fun KeyCap(cap: String) {
	val palette = LocalPalette.current
	val shape = RoundedCornerShape(Radius.small)

	Box(
		Modifier
			.clip(shape)
			.background(palette.sunken)
			.border(1.dp, palette.border, shape)
			.padding(horizontal = Space.xs + Space.xxs, vertical = 1.dp),
	) {
		Text(cap, style = LocalType.current.heading.copy(color = palette.text), maxLines = 1)
	}
}
