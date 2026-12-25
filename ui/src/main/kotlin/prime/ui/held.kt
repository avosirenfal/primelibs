package prime.ui

import kotlinx.serialization.Serializable

/** A key held as a context menu opens, which an entry can be shown only with. */
@Serializable
enum class Held(
	val label: String,
) {
	Shift("Shift"),
	Ctrl("Ctrl"),
	Alt("Alt"),
}
