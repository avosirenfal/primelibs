package prime.appearance

import prime.macos.prefersDark
import prime.platform.Os
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

/*
 * Whether windows are drawn light or dark: as the user's theme names, which is light, dark, or the desktop's. The
 * desktop's is the one its colour scheme asks for, as the portal reports it and each time it changes: dark where the
 * user prefers dark, light otherwise, and light where there is no session bus or no portal to ask. On a Mac, the
 * appearance the user has chosen in System Settings, asked each second (it is one preference read, and the system
 * says nothing of a change to a process that is not an application of its own).
 */

/**
 * Which tone every window is drawn in: light, dark, or whichever the desktop's colour scheme asks for, followed as it
 * changes ([Auto]). [label] is how the preferences say it.
 */
@Serializable
enum class Theme(
	val label: String,
) {
	Auto("Auto"),
	Light("Light"),
	Dark("Dark"),
	;

	/** This, as it is on [os]: itself where [os] offers it, and light where it does not. */
	fun on(os: Os = Os.current): Theme = takeIf { it in offeredOn(os) } ?: Light

	companion object {
		/**
		 * The themes there are to choose from on [os]: [Auto] only where the desktop can be asked what it prefers,
		 * which is Linux (the portal's colour scheme) and a Mac (the appearance chosen in System Settings).
		 */
		fun offeredOn(os: Os = Os.current): List<Theme> =
			when (os) {
				Os.Linux, Os.MacOS -> entries
				Os.Windows -> entries - Auto
			}
	}
}

/** What a window is drawn in, once a theme has been followed to it. */
enum class Tone {
	Light,
	Dark,
}

/** The tone [theme] gives where the desktop prefers [scheme]. */
fun toneOf(theme: Theme, scheme: ColorScheme): Tone =
	when (theme.on()) {
		Theme.Light -> Tone.Light
		Theme.Dark -> Tone.Dark
		Theme.Auto ->
			if (scheme == ColorScheme.PreferDark)
				Tone.Dark
			else
				Tone.Light
	}

/**
 * The tone [theme] gives, as it changes: its own alone where it names one, and the desktop's scheme's, asked of the
 * session bus [environment] names, where it follows the desktop.
 */
fun tonesOf(
	theme: Theme,
	environment: Map<String, String> = System.getenv(),
): Flow<Tone> =
	when (theme.on()) {
		Theme.Light, Theme.Dark -> flowOf(toneOf(theme, ColorScheme.NoPreference))
		Theme.Auto -> desktopColorScheme(environment).map { toneOf(theme, it) }
	}

/**
 * The tone a window is drawn in, as it follows it: [first], what it is as the window opens, and [tones], each one
 * after. The desktop is asked only while the theme follows it, on one connection, open until this is closed.
 */
class Appearance private constructor(
	val first: Tone,
	val tones: Flow<Tone>,
	private val scope: CoroutineScope,
) : AutoCloseable {
	override fun close() {
		scope.cancel()
	}

	companion object {
		/**
		 * How long a window waits for the portal's first answer before it opens light. The portal answers in
		 * milliseconds; this is for a session whose portal is slow to start, so the window is never held up long.
		 */
		private val FIRST_ANSWER = 500.milliseconds

		/**
		 * The tone of [themes], each as it is the theme: the desktop's scheme asked of the session bus [environment]
		 * names. A theme that follows the desktop keeps the tone there was until the desktop has answered.
		 */
		@OptIn(ExperimentalCoroutinesApi::class)
		fun follow(
			themes: Flow<Theme>,
			environment: Map<String, String> = System.getenv(),
		): Appearance {
			val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
			val tones =
				themes
					.distinctUntilChanged()
					.flatMapLatest { tonesOf(it, environment) }
					.distinctUntilChanged()
					.shareIn(scope, SharingStarted.Eagerly, replay = 1)

			val first =
				runBlocking { withTimeoutOrNull(FIRST_ANSWER) { tones.first() } }
					?: Tone.Light

			return Appearance(first, tones, scope)
		}
	}
}

/** The desktop's colour scheme, as it changes: the portal's on Linux, the appearance chosen on a Mac. */
fun desktopColorScheme(
	environment: Map<String, String> = System.getenv(),
): Flow<ColorScheme> =
	when (Os.current) {
		Os.MacOS -> macColorScheme()
		Os.Linux, Os.Windows -> sessionColorScheme(environment)
	}

/** A Mac's appearance, asked every [every]: dark or light, as it is first and each time it changes. */
fun macColorScheme(every: Duration = 1.seconds): Flow<ColorScheme> =
	flow {
		while (true) {
			emit(
				if (prefersDark())
					ColorScheme.PreferDark
				else
					ColorScheme.PreferLight,
			)
			delay(every)
		}
	}.distinctUntilChanged().flowOn(Dispatchers.IO)
