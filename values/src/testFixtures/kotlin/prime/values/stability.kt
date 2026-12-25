package prime.values

import java.io.File
import java.lang.classfile.ClassFile
import java.lang.classfile.ClassModel
import java.lang.classfile.MethodModel
import java.lang.classfile.instruction.InvokeInstruction
import java.lang.classfile.instruction.LoadInstruction
import java.lang.classfile.instruction.LocalVariable
import java.lang.invoke.MethodType
import java.lang.reflect.AccessFlag
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.TypeVariable
import java.lang.reflect.WildcardType
import java.util.zip.ZipFile
import kotlin.test.assertEquals

/**
 * What the Compose compiler proved of what a program's composables are given, read from its compiled classes, all of
 * them at once: no composable is given anything it compares by which object it is rather than by what it holds, and
 * what is said of a type the compiler cannot see into ([Value], [Handle]) is so.
 *
 * A composable is skipped where what it is given equals what it was given last. Where the compiler proved a
 * parameter's type a value, it compares it with `Composer.changed` (by `equals`); where it did not, the code it makes
 * can compare it with `Composer.changedInstance` (by `===`), and an equal value made afresh, another object, composes
 * it again every time. So the code is read for each parameter loaded to be compared so, and its type is let pass only
 * where it is a value all the same: one the compiler proves when the program runs (its `$stable`, which the compiler
 * gives every class it compiles, is then 0), or one said to be ([Value], [Handle]), as checked here too.
 *
 * The classes read are those of [packages] (`"prism."`, and `"prime."` for these libraries' own, which a program's
 * values are made of and its composables are given) among what the tests run with: each module's compiled classes,
 * and not its tests'. A program has one test that makes this over everything it is made of, and asks [check]:
 *
 * ```
 * class StabilityTest {
 *     @Test
 *     fun everyComposableIsGivenValues() = Stability(listOf("prism.", "prime.")).check()
 * }
 * ```
 *
 * [files] are what Compose was told of other libraries' types as the classes were compiled (compose-stability.conf):
 * by default the files the `prime.compose-stability` convention gave the compiler, which it names to the tests.
 */
class Stability(
	private val packages: List<String>,
	files: List<File> =
		System
			.getProperty("prime.stability.told")
			?.split(File.pathSeparator)
			?.filter { it.isNotEmpty() }
			?.map(::File)
			?: error(
				"no `prime.stability.told`: the module is not built with prime.compose or " +
					"prime.values, and no stability files were given",
			),
) {
	init {
		require(packages.isNotEmpty() && packages.all { it.endsWith(".") }) {
			"each package is named with the dot after it (\"prism.\"), so that it is no other's beginning: $packages"
		}
	}

	private companion object {
		/** What Compose takes for a value by itself: text, and a number or a truth as an object. */
		val TAKEN =
			setOf(
				"java.lang.String",
				"java.lang.Boolean",
				"java.lang.Byte",
				"java.lang.Short",
				"java.lang.Integer",
				"java.lang.Long",
				"java.lang.Float",
				"java.lang.Double",
				"java.lang.Character",
				"kotlin.Unit",
			)
	}

	/** Whether [name], a class's with dots, is one of the classes looked at. */
	private fun ours(name: String): Boolean = packages.any(name::startsWith)

	/** Each class looked at, by its name, with what it was compiled to: the modules' own, not their tests'. */
	private val classes: Map<String, ClassModel> by lazy {
		System
			.getProperty("java.class.path")
			.split(File.pathSeparator)
			.map(::File)
			.filter { it.path.contains("/build/") && !it.path.contains("test") }
			.flatMap(::compiled)
			.associateBy { it.thisClass().asInternalName().replace('/', '.') }
			.filterKeys(::ours)
	}

	/** Each class in [entry], a folder of classes or a jar. */
	private fun compiled(entry: File): List<ClassModel> =
		when {
			entry.isDirectory ->
				entry
					.walk()
					.filter { it.name.endsWith(".class") }
					.map { ClassFile.of().parse(it.readBytes()) }
					.toList()
			entry.name.endsWith(".jar") ->
				ZipFile(entry).use { jar ->
					jar
						.entries()
						.toList()
						.filter { it.name.endsWith(".class") && ours(it.name.replace('/', '.')) }
						.map { ClassFile.of().parse(jar.getInputStream(it).readBytes()) }
				}
			else -> emptyList()
		}

	private fun load(name: String, initialized: Boolean = false): Class<*> =
		Class.forName(name, initialized, javaClass.classLoader)

	/** What the compiler proved of [type] when the program runs: its `$stable`, 0 for a value; none where it has none. */
	private fun stability(type: Class<*>): Int? =
		runCatching {
			load(type.name, initialized = true).getField("\$stable").getInt(null)
		}.getOrNull()

	/**
	 * What Compose is told of other libraries' types (compose-stability.conf): each by its name, with, where it has
	 * them, what is said of its type parameters (`_`, it is as much a value as what it is of; `*`, whatever that is).
	 */
	private val told: Map<String, List<String>> =
		files
			.flatMap(File::readLines)
			.map { it.substringBefore("//").trim() }
			.filter { it.isNotEmpty() }
			.associate { line ->
				line.substringBefore('<') to
					line
						.substringAfter('<', "")
						.removeSuffix(">")
						.split(',')
						.filter { it.isNotBlank() }
			}

	/** Whether what is of [type] is compared by what it holds, or as [Handle] says, wherever Compose is given one. */
	private fun compared(type: Class<*>): Boolean =
		// An enum's entries are all there are of it, made once: Compose takes one for a value, as it is.
		type.isEnum ||
			type.name in told ||
			type.isAnnotationPresent(Value::class.java) ||
			type.isAnnotationPresent(Handle::class.java) ||
			stability(type) == 0

	/**
	 * Whether what is of [type], as it is written with what it is of, is compared by what it holds. A collection of
	 * kotlinx's immutable ones is, where what it holds is; a function is compared by which one it is, and only so,
	 * since none says what equals it; what is of a type variable is checked where the type it stands for is declared.
	 */
	private fun compared(type: Type): Boolean =
		when (type) {
			is TypeVariable<*> -> true
			is WildcardType -> type.upperBounds.all(::compared)
			is ParameterizedType -> {
				val raw = type.rawType as Class<*>

				when {
					raw.name.startsWith("kotlin.jvm.functions.") -> true
					raw.name.startsWith(
						"kotlinx.collections.immutable.",
					) -> type.actualTypeArguments.all(::compared)
					raw.isAnnotationPresent(Handle::class.java) -> true
					raw.name in told ->
						told.getValue(raw.name).zip(type.actualTypeArguments).all { (said, of) ->
							said !=
								"_" ||
								compared(of)
						}
					else ->
						compared(raw) ||
							(type.actualTypeArguments.all(::compared) && stability(raw) != null)
				}
			}
			is Class<*> ->
				type == Any::class.java ||
					type.isPrimitive ||
					type.name in TAKEN ||
					type.name.startsWith("kotlin.jvm.functions.") ||
					compared(type)
			else -> false
		}

	/** A parameter of a composable that its code compares by which object it is, of the [type] it is written with. */
	private data class Compared(
		val composable: String,
		val parameter: String,
		val type: Type,
	) {
		override fun toString(): String = "$composable($parameter: ${type.typeName})"
	}

	/**
	 * The parameters of [method] (of the class [owner]) that its code compares by which object each is: each loaded,
	 * from where the method was given it, to be handed straight to `Composer.changedInstance`.
	 */
	private fun comparedByIdentity(owner: String, method: MethodModel): List<Compared> {
		val code = method.code().orElse(null) ?: return emptyList()
		val types = method.methodTypeSymbol().parameterList()
		val static = method.flags().has(AccessFlag.STATIC)

		// The slot each parameter is given in: after `this`, where there is one, and two for a long or a double.
		val slots =
			types
				.runningFold(if (static) 0 else 1) { slot, type ->
					slot +
						if (type.descriptorString() in setOf("J", "D"))
							2
						else
							1
				}.dropLast(1)

		val names =
			code.elementList().filterIsInstance<LocalVariable>().associate {
				it.slot() to
					it.name().stringValue()
			}

		val instructions =
			code.elementList().filter {
				it is LoadInstruction ||
					it is InvokeInstruction
			}

		// The parameters as they are written, with what each is of: read from the method itself.
		val written by lazy {
			load(owner)
				.declaredMethods
				.single {
					it.name == method.methodName().stringValue() &&
						MethodType
							.methodType(
								it.returnType,
								it.parameterTypes,
							).toMethodDescriptorString() ==
						method.methodTypeSymbol().descriptorString()
				}.genericParameterTypes
		}

		return instructions
			.zipWithNext()
			.mapNotNull { (load, invoke) ->
				(load as? LoadInstruction)?.slot()?.takeIf {
					invoke is InvokeInstruction &&
						invoke.owner().asInternalName() == "androidx/compose/runtime/Composer" &&
						invoke.name().stringValue() == "changedInstance"
				}
			}.distinct()
			.mapNotNull { slot -> slots.indexOf(slot).takeIf { it >= 0 } }
			.map { at ->
				Compared(
					"$owner.${method.methodName().stringValue()}",
					names[slots[at]] ?: "#$at",
					written[at],
				)
			}
	}

	/**
	 * The parameters of composables that are compared by which object each is, and are of a type that is no value:
	 * each composes its composable again whenever it is given an equal value made afresh. None, where all is well.
	 */
	fun comparedByIdentity(): List<String> {
		val composer = "Landroidx/compose/runtime/Composer;"

		val compared =
			classes.flatMap { (name, model) ->
				model
					.methods()
					// The composables, as they are written: not the bodies of the lambdas within them, whose
					// parameters are what they capture.
					.filter {
						composer in it.methodTypeSymbol().descriptorString() &&
							'$' !in it.methodName().stringValue()
					}.flatMap { comparedByIdentity(name, it) }
			}

		return compared
			.filterNot {
				compared(it.type)
			}.map(Compared::toString)
			.distinct()
			.sorted()
	}

	/**
	 * What of [value], a class said to be a [Value], is not one: each field that can be set again, or is of what is
	 * not compared by what it holds. What the compiler cannot prove for itself is a class that holds one of its own
	 * kind (a condition that is, or is not, another): such a one is checked here, field by field, what is of its own
	 * kind taken for a value, as it is where every field of it is.
	 */
	private fun notValue(value: Class<*>): List<String> =
		value.declaredFields
			.filterNot { Modifier.isStatic(it.modifiers) }
			.mapNotNull { field ->
				when {
					!Modifier.isFinal(field.modifiers) -> "${value.name}.${field.name} can be set again"
					!compared(
						field.genericType,
					) -> "${value.name}.${field.name}: ${field.genericType.typeName}"
					else -> null
				}
			}

	/**
	 * What is said to be a [Value] and is not, each with why; none, where all is well. Of a class, each of its fields is ([notValue]). Of a sealed type or an
	 * interface, each class looked at that is one, whatever module it is in, is a value the compiler proved, an enum,
	 * or a class said to be one; the classes looked at are all there are of the program, so none is left out. One
	 * made from a lambda (a fun interface's) has no class of its own here, so a fun interface is no [Value].
	 */
	fun notValues(): List<String> {
		val all = classes.keys.map(::load)

		return all.filter { it.isAnnotationPresent(Value::class.java) }.flatMap { value ->
			when {
				!value.isInterface && !Modifier.isAbstract(value.modifiers) -> notValue(value)
				value.isInterface &&
					!value.isSealed &&
					value.declaredMethods.count { Modifier.isAbstract(it.modifiers) } == 1 ->
					listOf("${value.name} may be made from a lambda, which is no value")
				else ->
					all
						.filter {
							value.isAssignableFrom(it) && !it.isInterface &&
								!Modifier.isAbstract(it.modifiers)
						}.filterNot {
							it.isEnum || it.isAnnotationPresent(Value::class.java) ||
								stability(it) == 0
						}.map { "${value.name}: ${it.name} is not a value (\$stable ${stability(it)})" }
			}
		}
	}

	/**
	 * What says what equals it though it is, or is a kind of, a [Handle]: a handle is compared by which one it is,
	 * and one that says otherwise is no handle. None, where all is well.
	 */
	fun handlesThatSayWhatEqualsThem(): List<String> {
		val all = classes.keys.map(::load)
		val handles = all.filter { it.isAnnotationPresent(Handle::class.java) }

		// Each class that is one, and each above it but Any: none of them is to say what equals it.
		return handles
			.flatMap { handle ->
				all
					.filter {
						handle.isAssignableFrom(it) && !it.isInterface &&
							!Modifier.isAbstract(it.modifiers)
					}.flatMap {
						generateSequence(it) { type -> type.superclass }.takeWhile { type ->
							type !=
								Any::class.java
						}
					}.filter { type ->
						type.declaredMethods.any {
							it.name == "equals" &&
								it.parameterCount == 1
						}
					}.map { "${handle.name}: ${it.name} says what equals it" }
			}.distinct()
	}

	/** Fails, saying each thing that is wrong, unless nothing is: all three of the above. */
	fun check() {
		check(classes.isNotEmpty()) {
			"no compiled classes of $packages are among what the tests run with: nothing was checked"
		}

		val wrong = comparedByIdentity() + notValues() + handlesThatSayWhatEqualsThem()

		assertEquals(emptyList(), wrong, wrong.joinToString("\n"))
	}
}
