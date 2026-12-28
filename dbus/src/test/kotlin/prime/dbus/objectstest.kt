package prime.dbus

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DISKS = "dev.prime.Disks"
private const val ROOT = "/dev/prime/Disks"

private val disks = ObjectManager(DISKS, ROOT)
private val mayAsk = method<Unit, Boolean>(DISKS, ROOT, "dev.prime.Disks", "MayAsk")
private val own =
	method<NameRequest, UInt>(
		"org.freedesktop.DBus",
		"/org/freedesktop/DBus",
		"org.freedesktop.DBus",
		"RequestName",
	)

/**
 * A service's objects read through the standard interfaces, and a call said to be one the user may be asked about,
 * each against a real bus: a dbus-daemon of the tests' own. Self-skips without dbus-daemon.
 */
class ObjectsTest {
	private lateinit var bus: PrivateBus

	@BeforeEach
	fun startBus() {
		bus = PrivateBus.start()
	}

	@AfterEach
	fun stopBus() {
		if (::bus.isInitialized)
			bus.close()
	}

	private fun live(test: suspend CoroutineScope.() -> Unit) =
		runBlocking {
			withTimeout(30.seconds) { test() }
		}

	private val stick =
		mapOf(
			"dev.prime.Disks.Block" to
				mapOf(
					"Size" to AnyVariant.of(32_000_000_000uL),
					"Label" to AnyVariant.of("STICK"),
					"Device" to AnyVariant.of("/dev/sdb1\u0000".encodeToByteArray()),
					"Drive" to AnyVariant.of(ObjectPath("$ROOT/drives/stick")),
				),
		)

	private suspend fun service(): Connection {
		val service = bus.connect()

		assertEquals(1u, service.call(own, NameRequest(DISKS, 0u)).orThrow())
		service.serve(disks.managedObjects) {
			Answer.Returned(mapOf(ObjectPath("$ROOT/block/sdb1") to stick))
		}
		service.serve(mayAsk) { called -> Answer.Returned(called.interactive) }

		return service
	}

	@Test
	fun aServicesObjectsAreReadWithTheirProperties_EachAsTheTypeItIsAskedFor() =
		live {
			service().use {
				bus.connect().use { client ->
					val objects = client.call(disks.managedObjects).orThrow()

					val block =
						objects
							.getValue(
								ObjectPath("$ROOT/block/sdb1"),
							).getValue("dev.prime.Disks.Block")

					assertEquals(32_000_000_000uL, block.property<ULong>("Size"))
					assertEquals("STICK", block.property<String>("Label"))
					assertEquals(ObjectPath("$ROOT/drives/stick"), block.property<ObjectPath>("Drive"))
					assertEquals(
						"/dev/sdb1\u0000",
						block.property<ByteArray>("Device")?.decodeToString(),
					)
					// One of another type is no value, and neither is one that is not there: never a wrong read.
					assertNull(block.property<String>("Size"))
					assertNull(block.property<Boolean>("Removable"))
				}
			}
		}

	@Test
	fun anObjectThatComesAndGoes_AndAPropertyThatChanges_AreTold() =
		live {
			service().use { service ->
				bus.connect().use { client ->
					val path = ObjectPath("$ROOT/block/sdc1")

					client.subscribe(disks.interfacesAdded).orThrow().use { added ->
						client.subscribe(disks.interfacesRemoved).orThrow().use { removed ->
							client.subscribe(propertiesChanged).orThrow().use { changed ->
								service.emit(disks.interfacesAdded, InterfacesAdded(path, stick)).orThrow()
								service
									.emit(
										propertiesChanged,
										PropertiesChanged(
											"dev.prime.Disks.Block",
											mapOf("Label" to AnyVariant.of("BACKUP")),
											listOf("Size"),
										),
										path,
									).orThrow()
								service
									.emit(
										disks.interfacesRemoved,
										InterfacesRemoved(path, listOf("dev.prime.Disks.Block")),
									).orThrow()

								assertEquals(
									path,
									added.received
										.first()
										.arguments.path,
								)
								changed.received.first().let {
									assertEquals(path, it.path)
									assertEquals("BACKUP", it.arguments.changed.property<String>("Label"))
									assertEquals(listOf("Size"), it.arguments.invalidated)
								}
								assertEquals(
									listOf("dev.prime.Disks.Block"),
									removed.received
										.first()
										.arguments.interfaces,
								)
							}
						}
					}
				}
			}
		}

	@Test
	fun aCallSaysWhetherTheUserMayBeAskedToAuthoriseIt_AndWhoAnswersIsTold() =
		live {
			service().use {
				bus.connect().use { client ->
					assertFalse(client.call(mayAsk).orThrow(), "a call as most are")
					assertTrue(client.call(mayAsk, how = Calling.INTERACTIVE).orThrow())
					assertFalse(client.call(mayAsk, how = Calling(starting = false)).orThrow())
				}
			}
		}
}
