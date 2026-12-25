package prime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.persistentListOf

/*
 * What is shown in place of a window that failed. A window is on its own (a `Window`'s `onFailure`): when something
 * goes wrong in one, it is closed, and this says so, in a window that depends on as little as a window can: what it
 * was, what went wrong in a line, and where, in full, to read or to copy into a report. Everything else was left as it
 * was, and the window says that too, since a person who has just lost a window wants to know what else they lost.
 */

/** What the window says under its title, where its caller says nothing else: that one window was closed. */
const val FAILED_DESCRIPTION =
	"The window was closed. Other windows and your work are not affected."

/** Something that went wrong, as it is shown and copied: in a line ([summary]), and in full ([trace]). */
data class Failure(
	val summary: String,
	val trace: String,
) {
	companion object {
		fun of(failure: Throwable): Failure =
			Failure(
				// What kind of thing went wrong, and what it says of itself, where it says anything.
				listOfNotNull(
					failure.javaClass.simpleName.ifEmpty {
						failure.javaClass.name
					},
					failure.message,
				).joinToString(": "),
				failure.stackTraceToString().trimEnd(),
			)
	}
}

/**
 * [what] failed ("Dictionary", "Preferences"): the [failure] in a line and in full, and its buttons: Copy, Close, and,
 * where what failed can be opened where it was, Open again ([onAgain]). [description] is what is said under the title,
 * and [detail] under the failure's line, where there is more to say of it (where else it was written down).
 */
@Composable
fun FailedView(
	what: String,
	failure: Failure,
	onAgain: (() -> Unit)?,
	onCopy: (String) -> Unit,
	onClose: () -> Unit,
	description: String = FAILED_DESCRIPTION,
	detail: String? = null,
) {
	val type = LocalType.current
	val close = Act("Close", "failed-close", onClick = onClose)

	Column(Modifier.fillMaxSize()) {
		Page(
			"$what ran into a problem",
			description,
			Modifier.weight(1f),
			scrolls = false,
		) {
			Card {
				Notice(
					failure.summary,
					Tone.Bad,
					Modifier.testTag("failed-summary"),
					detail = detail,
				)
			}
			Card(Modifier.weight(1f)) {
				ScrollArea(Modifier.fillMaxSize(), padding = CardInsets, tag = "failed-trace") {
					SelectionContainer { Text(failure.trace, style = type.mono) }
				}
			}
		}
		DialogFoot {
			ButtonRow(
				primary = onAgain?.let { Act("Open again", "failed-again", onClick = it) } ?: close,
				secondary = listOfNotNull(close.takeIf { onAgain != null }).toPersistentList(),
				aside =
					persistentListOf(
						Act("Copy", "failed-copy") {
							onCopy("$what: ${failure.summary}\n\n${failure.trace}")
						},
					),
			)
		}
	}
}

/** The foot of a window: its buttons ([content]), on the window's own colour, a line above them. */
@Composable
fun DialogFoot(content: @Composable () -> Unit) {
	Divider()
	Box(
		Modifier
			.fillMaxWidth()
			.background(LocalPalette.current.window)
			.padding(horizontal = Space.xl, vertical = Space.m),
	) { content() }
}
