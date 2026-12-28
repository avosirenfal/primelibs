package prime.dbus

import kotlinx.serialization.Serializable
import kotlinx.serialization.serializer

/*
 * The two standard interfaces a service with many objects is read through: `org.freedesktop.DBus.ObjectManager`,
 * which says every object a service has and each one's properties in one reply, and tells of each that comes and
 * goes; and `org.freedesktop.DBus.Properties`, which tells of the properties that change. Declared here once, for any
 * service that has them (UDisks2, NetworkManager, BlueZ), since they are D-Bus's own and no one service's.
 *
 * A property is a variant, so an object's properties are text to [AnyVariant] ([Properties]): what each holds is read
 * as the type whoever reads it expects ([property]), and one that is missing, or is of another type, is no value,
 * never a wrong one.
 */

/** An interface's properties, by name. */
typealias Properties = Map<String, AnyVariant>

/** An object's interfaces, by name, each with its properties. */
typealias Interfaces = Map<String, Properties>

/** The property [name] of these, read as [T]; null where there is none, or it is not a [T]. */
inline fun <reified T> Properties.property(name: String): T? =
	this[name]?.decode(serializer<T>())?.orNull()

/** An object given interfaces: one that appeared, or one that has more than it had. */
@Serializable
data class InterfacesAdded(
	val path: ObjectPath,
	val interfaces: Interfaces,
)

/** An object's interfaces taken away: all of them, where the object is gone. */
@Serializable
data class InterfacesRemoved(
	val path: ObjectPath,
	val interfaces: List<String>,
)

/** Properties of one interface of an object that changed: the new values, and the names of those to be read again. */
@Serializable
data class PropertiesChanged(
	val interfaceName: String,
	val changed: Properties,
	val invalidated: List<String>,
)

/** `org.freedesktop.DBus.ObjectManager`, of the service [service], at its object [path]. */
class ObjectManager(
	service: String,
	path: String,
) {
	/** Every object the service has, each with its interfaces and their properties. */
	val managedObjects: Method<Unit, Map<ObjectPath, Interfaces>> =
		method(service, path, NAME, "GetManagedObjects")

	val interfacesAdded: Signal<InterfacesAdded> = signal(path, NAME, "InterfacesAdded")

	val interfacesRemoved: Signal<InterfacesRemoved> =
		signal(path, NAME, "InterfacesRemoved")

	companion object {
		const val NAME = "org.freedesktop.DBus.ObjectManager"
	}
}

/** `org.freedesktop.DBus.Properties`' signal, from any object: which one is the signal's path. */
val propertiesChanged: Signal<PropertiesChanged> =
	signal(null, "org.freedesktop.DBus.Properties", "PropertiesChanged")
