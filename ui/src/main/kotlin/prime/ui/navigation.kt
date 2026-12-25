package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.testTag
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.PersistentList

/*
 * What every window of pages is: its pages listed down the left, the one chosen beside them, and, where the window
 * has one, a foot along the bottom of the page. A window of settings is one (its foot says whether anything is
 * changed, and has Apply and Close: [ApplyFoot]), and a workbench's parts another; each says what its pages are and
 * draws them, and this is the rest.
 */

/**
 * A window of pages: [pages], each listed by its [label] and [glyph], the one shown ([page]) drawn by [content],
 * another chosen through [onPage]. [footer] is what is along the bottom of the page, under a line, where there is
 * anything: a row, its content centred down it. [onKey] is given the keys nothing within used.
 */
@Composable
fun <P> NavigationFrame(
	pages: PersistentList<P>,
	page: P,
	label: (P) -> String,
	onPage: (P) -> Unit,
	modifier: Modifier = Modifier,
	glyph: (P) -> Glyph? = { null },
	onKey: (KeyEvent) -> Boolean = { false },
	footer: (@Composable RowScope.() -> Unit)? = null,
	content: @Composable (P) -> Unit,
) {
	val palette = LocalPalette.current

	Row(
		modifier
			.fillMaxSize()
			.background(palette.canvas)
			.onKeyEvent(onKey),
	) {
		Column(
			Modifier
				.width(Dims.navigation)
				.fillMaxHeight()
				.background(palette.pane)
				.padding(Space.s),
			verticalArrangement = Arrangement.spacedBy(Space.xxs),
		) {
			pages.forEach { each ->
				ListRow(
					label(each),
					Modifier.testTag("page:${label(each)}"),
					chosen = each == page,
					glyph = glyph(each),
				) { onPage(each) }
			}
		}
		Divider(vertical = true)
		Column(Modifier.weight(1f).fillMaxHeight()) {
			Box(Modifier.weight(1f).fillMaxWidth()) { content(page) }
			if (footer != null) {
				Divider()
				Row(
					Modifier
						.fillMaxWidth()
						.background(palette.window)
						.padding(horizontal = Space.xl, vertical = Space.m),
					verticalAlignment = Alignment.CenterVertically,
					content = footer,
				)
			}
		}
	}
}

/**
 * The foot of a window of settings ([NavigationFrame]'s `footer`): whether anything waits to be applied ([changed]),
 * which [onApply] does, and [onClose], which leaves the window. While something stops what is changed from being
 * applied (a value written wrong), [blocked] says what, and nothing is.
 */
@Composable
fun RowScope.ApplyFoot(
	changed: Boolean,
	onApply: () -> Unit,
	onClose: () -> Unit,
	blocked: String? = null,
) {
	val palette = LocalPalette.current
	val type = LocalType.current

	Text(
		when {
			blocked != null -> blocked
			changed -> "Unsaved changes"
			else -> ""
		},
		style =
			if (blocked != null)
				type.muted.copy(color = palette.dangerText)
			else
				type.muted,
		modifier = Modifier.weight(1f).testTag("settings-state"),
	)
	// Applied, the window stays: what was changed shows in every window, and more can be changed.
	ButtonRow(
		Act("Apply", "apply", changed && blocked == null, onClick = onApply),
		Modifier.width(IntrinsicSize.Max),
		secondary = persistentListOf(Act("Close", "close", onClick = onClose)),
	)
}
