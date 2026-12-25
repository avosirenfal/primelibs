package prime.memory

/*
 * Arrays of numbers that grow: what a column is built in before it is handed over, whole, to whatever keeps it and
 * never changes it, and what a loop writes its results to when it cannot say beforehand how many there will be. A
 * list of boxed numbers would cost several times the memory and an object for each; these cost the array.
 */

/** Ints, one after another, in an array that doubles. Cleared, it keeps its array: a builder is made to be reused. */
class IntBuilder(
	capacity: Int = 16,
) {
	private var array = IntArray(maxOf(1, capacity))

	/** How many have been added. */
	var size: Int = 0
		private set

	val isEmpty: Boolean get() = size == 0

	operator fun get(index: Int): Int {
		checkIndex(index)

		return array[index]
	}

	operator fun set(index: Int, value: Int) {
		checkIndex(index)
		array[index] = value
	}

	fun add(value: Int) {
		room(1)
		array[size++] = value
	}

	/** Adds [values] from [from] up to [to]. */
	fun add(values: IntArray, from: Int = 0, to: Int = values.size) {
		val count = to - from

		require(from in 0..to && to <= values.size) { "$from until $to of ${values.size}" }
		room(count)
		System.arraycopy(values, from, array, size, count)
		size += count
	}

	/** Adds what [other] holds from [from] up to [to]. */
	fun add(other: IntBuilder, from: Int = 0, to: Int = other.size) {
		require(to <= other.size) { "$to of ${other.size}" }
		add(other.array, from, to)
	}

	/** Forgets everything after the first [size], which it must already hold. */
	fun truncate(size: Int) {
		require(size in 0..this.size) { "$size of ${this.size}" }
		this.size = size
	}

	/** Forgets everything; the array is kept for what comes next. */
	fun clear() {
		size = 0
	}

	/** What has been added, in an array of exactly its length. */
	fun toArray(): IntArray = array.copyOf(size)

	/** What has been added from [from] up to [to], in an array of exactly its length. */
	fun toArray(from: Int, to: Int): IntArray {
		require(from in 0..to && to <= size) { "$from until $to of $size" }

		return array.copyOfRange(from, to)
	}

	/** Whether this holds exactly what [values] holds from [from] up to [to]. */
	fun holds(values: IntArray, from: Int = 0, to: Int = values.size): Boolean =
		java.util.Arrays.equals(array, 0, size, values, from, to)

	/** Each value in turn. */
	inline fun forEach(visit: (Int) -> Unit) {
		for (index in 0 until size)
			visit(this[index])
	}

	private fun room(more: Int) {
		if (size + more > array.size)
			array = array.copyOf(maxOf(array.size * 2, size + more))
	}

	private fun checkIndex(index: Int) {
		if (index !in 0 until size)
			throw IndexOutOfBoundsException("$index of $size")
	}
}
