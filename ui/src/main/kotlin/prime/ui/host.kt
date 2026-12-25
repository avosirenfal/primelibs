package prime.ui

import androidx.compose.runtime.Composable
import prime.window.NativeWindow

/**
 * [content] in its [window], as every window of the program hosts what it shows: the title bar, where the platform's
 * window manager draws one from what it is told (X11), asked for in [palette]'s tone; and [palette] itself.
 */
@Composable
fun HostedWindow(
	window: NativeWindow,
	palette: Palette,
	typography: Typography = Typography(),
	content: @Composable () -> Unit,
) {
	TitleBarTone(window, palette.isDark)
	PrimeTheme(palette, typography, content)
}
