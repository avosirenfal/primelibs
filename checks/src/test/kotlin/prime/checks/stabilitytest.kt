package prime.checks

import kotlin.test.Test
import prime.values.Stability

/**
 * What the Compose compiler proved of every composable in these libraries, read from their compiled classes: none is
 * given anything it compares by which object it is, and what is said to be a value or a handle is one.
 */
class StabilityTest {
	private val stability = Stability(listOf("prime."))

	@Test
	fun everyComposableIsGivenValues() = stability.check()
}
