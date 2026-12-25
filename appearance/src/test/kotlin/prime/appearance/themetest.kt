package prime.appearance

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import prime.dbus.Answer
import prime.dbus.PrivateBus
import prime.dbus.Variant
import prime.dbus.orThrow
import prime.platform.Os

/**
 * The tone a window is drawn in, from the theme and the desktop's colour scheme: the rule, and the whole way from a
 * portal on a bus to the tone a window follows. The portal is one of the test's own, on a private bus. Self-skips
 * without dbus-daemon.
 */
class ThemeTest {
	@Test
	fun darkOnlyWherePreferredAndANamedThemeIsThatTheme() {
		assertEquals(Tone.Dark, toneOf(Theme.Auto, ColorScheme.PreferDark))
		assertEquals(Tone.Light, toneOf(Theme.Auto, ColorScheme.PreferLight))
		assertEquals(Tone.Light, toneOf(Theme.Auto, ColorScheme.NoPreference))
		assertEquals(Tone.Dark, toneOf(Theme.Dark, ColorScheme.PreferLight))
		assertEquals(Tone.Light, toneOf(Theme.Light, ColorScheme.PreferDark))
	}

	@Test
	fun withNoBusAWindowOpensLight() {
		Appearance.follow(flowOf(Theme.Auto), environment = emptyMap()).use { appearance ->
			assertEquals(Tone.Light, appearance.first)
		}
	}

	@Test
	fun theThemeIsFollowedAsItChanges() {
		val themes = MutableStateFlow(Theme.Dark)

		Appearance.follow(themes, emptyMap()).use { appearance ->
			assertEquals(Tone.Dark, appearance.first)

			runBlocking {
				withTimeout(30.seconds) {
					themes.value = Theme.Light
					appearance.tones.first { it == Tone.Light }
					// Following a desktop that says nothing is light, and so no change; dark again is one.
					themes.value = Theme.Auto
					themes.value = Theme.Dark
					appearance.tones.first { it == Tone.Dark }
				}
			}
		}
	}

	@Test
	fun followingTheDesktopIsOfferedOnlyWhereItCanBeAsked() {
		assertEquals(Theme.entries, Theme.offeredOn(Os.Linux))
		assertEquals(Theme.entries, Theme.offeredOn(Os.MacOS))
		assertEquals(listOf(Theme.Light, Theme.Dark), Theme.offeredOn(Os.Windows))
		assertEquals(Theme.Light, Theme.Auto.on(Os.Windows))
		assertEquals(Theme.Dark, Theme.Dark.on(Os.Windows))
		assertEquals(Theme.Auto, Theme.Auto.on(Os.Linux))
	}

	@Test
	fun aWindowOpensInTheDesktopsSchemeAndFollowsItsChanges() {
		PrivateBus.start().use { bus ->
			runBlocking {
				withTimeout(30.seconds) {
					bus.connect().use { portal ->
						assertEquals(
							1u,
							portal.call(requestName, NameRequest(Settings.DESKTOP, 0u)).orThrow(),
						)
						portal.serve(Settings.readColorScheme) {
							Answer.Returned(Variant(ColorScheme.PreferDark))
						}

						Appearance
							.follow(
								flowOf(Theme.Auto),
								mapOf("DBUS_SESSION_BUS_ADDRESS" to bus.address),
							).use { appearance ->
								assertEquals(Tone.Dark, appearance.first)

								// The user changes their preference; the window follows. (The changes replay the latest, so
								// the light scheme is waited for as such: it may arrive before the waiting starts.)
								portal
									.emit(
										Settings.colorSchemeChanged,
										SettingChanged(
											Settings.APPEARANCE,
											Settings.COLOR_SCHEME,
											Variant(ColorScheme.PreferLight),
										),
									).orThrow()
								appearance.tones.first { it == Tone.Light }
							}
					}
				}
			}
		}
	}
}
