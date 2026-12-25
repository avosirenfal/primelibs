package prime.window

/*
 * A part of a window drawn ahead of its frame.
 *
 * A frame is the whole window: its content composed again, laid out, drawn from corner to corner and put on the
 * screen, which is some milliseconds however little changed. A letter typed into a text changes one row of it, and
 * whoever types sees how long that row takes. So what knows that an event changed only what it draws in one place
 * says so as it is given the event ([NativeWindow.ahead]), and once the event has been handled that place alone is
 * drawn again, over the frame that is on the screen, and shown at once.
 *
 * It is the window's own content that is drawn, as a frame draws it, only kept to the place: what was said of its
 * state as the event was handled is told to what draws, and whatever draws there draws what it now would. Nothing is
 * composed and no guess is made of what the frame will hold, so that whatever else is in the place (a bar, a popup
 * over the text) is drawn as it is. What changes only once the content is composed again (what its owner makes of
 * the letter) is not in it; the frame follows as it always did, whole, and brings that.
 *
 * It needs the pixels of the frame on the screen to draw over, which not every way of drawing a window keeps
 * (drawing.kt): where they are not there nothing is drawn ahead, and the frame is all there is, as before.
 */

/** Whether a part of a window is drawn ahead of its frame, where its content asks for it. */
internal enum class Ahead {
	/** It is. */
	On,

	/** It is not: what is asked for is left to the frame. */
	Off,

	/**
	 * It is, and what the frame that follows draws in the same place is compared with it: said, where they differ,
	 * for whoever is looking for a part drawn ahead that the frame then takes back.
	 */
	Check,
	;

	companion object {
		/** As `-Dprime.window.ahead=on|off|check` or `$PRIME_AHEAD` says; [On] where neither does. */
		fun configured(): Ahead =
			(System.getProperty("prime.window.ahead") ?: System.getenv("PRIME_AHEAD"))
				?.let { wanted -> entries.firstOrNull { it.name.equals(wanted, ignoreCase = true) } }
				?: On
	}
}

/** How many of the pixels of [was] and [now], four bytes each, are not the same; all, where they are not as many. */
internal fun differing(was: ByteArray, now: ByteArray): Int =
	if (was.size != now.size)
		maxOf(was.size, now.size) / BYTES
	else
		(0 until was.size / BYTES).count { pixel ->
			(0 until BYTES).any { was[pixel * BYTES + it] != now[pixel * BYTES + it] }
		}

private const val BYTES = 4
