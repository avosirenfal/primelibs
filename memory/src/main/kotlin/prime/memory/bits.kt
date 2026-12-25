package prime.memory

/*
 * Words packed by declaration. A value class over an Int or a Long holds several small fields; written by hand,
 * each field is a shift and a mask said in two or three places, and nothing but care keeps two fields apart. Here
 * a layout hands its fields out one after another, so they cannot overlap or run past the word, and a field is the
 * only way to its bits: where it lies is said once.
 */

/**
 * The fields of a packed 32-bit word, handed out from the lowest bit up in the order they are declared. A layout
 * is an object:
 *
 * ```
 * object Cell : BitLayout() {
 *     val kind = enumeration<Kind>()
 *     val level = bits(4)
 *     val lit = flag()
 * }
 * ```
 *
 * A field that would not fit in the word is refused as the layout is made, which is as the class that holds it
 * loads.
 */
abstract class BitLayout {
	private var used = 0

	/** How many of the word's bits the fields declared so far take. */
	val width: Int get() = used

	/** The bits every field declared so far lies in. */
	val mask: Int get() =
		if (used == Int.SIZE_BITS)
			-1
		else
			(1 shl used) - 1

	/** A field [width] bits wide: a number in `0 until 2^width`. */
	protected fun bits(width: Int): BitField {
		require(width in 1..Int.SIZE_BITS - used) {
			"a field of $width bits does not fit after $used of ${Int.SIZE_BITS}"
		}

		return BitField(used, width).also { used += width }
	}

	/** A field of one bit. */
	protected fun flag(): BitFlag = BitFlag(bits(1))

	/** A field holding one of [E]'s entries, as wide as their count needs. */
	protected inline fun <reified E : Enum<E>> enumeration(): EnumField<E> =
		enumeration(enumValues<E>().asList())

	/** A field holding one of [entries], by its place among them. */
	protected fun <E : Enum<E>> enumeration(entries: List<E>): EnumField<E> {
		require(entries.isNotEmpty()) { "a field of no entries holds nothing" }

		return EnumField(bits(widthFor(entries.size)), entries)
	}

	/**
	 * Leaves the next [width] bits unused: room kept for a field not yet needed, so that adding it moves none of
	 * the fields after it.
	 */
	protected fun reserve(width: Int) {
		bits(width)
	}

	private companion object {
		/** The bits that tell [count] values apart. */
		fun widthFor(count: Int): Int =
			maxOf(
				1,
				Int.SIZE_BITS - (count - 1).countLeadingZeroBits(),
			)
	}
}

/** A run of [width] bits starting [shift] bits up a word: a small unsigned number. */
class BitField internal constructor(
	val shift: Int,
	val width: Int,
) {
	/** The field's bits, in place. */
	val mask: Int =
		(
			if (width == Int.SIZE_BITS)
				-1
			else
				(1 shl width) - 1
		) shl shift

	/** The most the field holds. */
	val max: Int get() = mask ushr shift

	/** The field's number in [word]. */
	operator fun get(word: Int): Int = (word and mask) ushr shift

	/** [word] with the field holding [value], which must fit. */
	fun set(word: Int, value: Int): Int {
		require(value in 0..max) { "$value does not fit in $width bits" }

		return (word and mask.inv()) or (value shl shift)
	}

	/** [value] in the field's place and nothing else: what [set] puts in, and what a match on the field compares to. */
	fun of(value: Int): Int = set(0, value)
}

/** A field of one bit. */
class BitFlag internal constructor(
	private val held: BitField,
) {
	/** The flag's bit, in place. */
	val mask: Int get() = held.mask

	operator fun get(word: Int): Boolean = word and mask != 0

	fun set(word: Int, value: Boolean): Int =
		if (value)
			word or mask
		else
			word and
				mask.inv()

	/** The flag in its place, set or not, and nothing else. */
	fun of(value: Boolean): Int = if (value) mask else 0
}

/** A field holding one of [entries]. A word whose bits name no entry was not made by this field. */
class EnumField<E : Enum<E>> internal constructor(
	private val held: BitField,
	private val entries: List<E>,
) {
	/** The field's bits, in place. */
	val mask: Int get() = held.mask

	operator fun get(word: Int): E = entries[held[word]]

	fun set(word: Int, value: E): Int = held.set(word, value.ordinal)

	/** [value] in the field's place and nothing else. */
	fun of(value: E): Int = held.of(value.ordinal)
}
