package prime.memory

/*
 * Many short sequences as one column. A thousand words of half a dozen sounds each are a thousand small arrays
 * if each is kept apart: a header and a pointer for every one, and a pass over them all is a walk across the heap.
 * Kept back to back in one array, with where each begins in another, they are two arrays however many there are,
 * a pass over them is a pass over memory in order, and a new column is made from an old one without an object made
 * for any row. This is how an index keeps its names.
 */

/**
 * Rows of ints, back to back: row `r` is the values from `start(r)` up to `end(r)`. Never changed once made; a
 * changed table is another table ([IntRowsBuilder]). How the rows are held is the table's own business: what reads
 * one goes through [get] or [forEach], or copies a row out.
 */
class IntRows internal constructor(
	/** Where each row begins among [values], and after the last, where it ends: one more than there are rows. */
	private val starts: IntArray,
	private val values: IntArray,
) {
	/** How many rows there are. */
	val size: Int get() = starts.size - 1

	/** How many values all the rows hold together. */
	val total: Int get() = starts[size]

	/** How many values row [row] holds. */
	fun length(row: Int): Int = starts[row + 1] - starts[row]

	/** The value [index] places along row [row]. */
	operator fun get(row: Int, index: Int): Int {
		val at = starts[row] + index

		if (index < 0 || at >= starts[row + 1])
			throw IndexOutOfBoundsException("$index of ${length(row)} in row $row")

		return values[at]
	}

	/** Each value of row [row] in turn. */
	inline fun forEach(row: Int, visit: (Int) -> Unit) {
		for (index in 0 until length(row))
			visit(this[row, index])
	}

	/** Row [row], copied out. */
	fun row(row: Int): IntArray = values.copyOfRange(starts[row], starts[row + 1])

	/** Adds row [row] to [into], after whatever it holds. */
	fun copyRow(row: Int, into: IntBuilder) {
		into.add(values, starts[row], starts[row + 1])
	}

	/** Whether row [row] holds exactly what [other] holds from [from] up to [to]. */
	fun rowIs(row: Int, other: IntArray, from: Int = 0, to: Int = other.size): Boolean =
		java.util.Arrays.equals(values, starts[row], starts[row + 1], other, from, to)

	/** Whether row [row] here and row [otherRow] of [other] hold the same. */
	fun rowIs(row: Int, other: IntRows, otherRow: Int): Boolean =
		other.rowIs(otherRow, values, starts[row], starts[row + 1])

	/**
	 * A table of a row for each of these, made by [change]: it is given a row's number and its values in a
	 * builder that is its to read, and writes the new row to the other. Nothing is made for a row but what the
	 * new table keeps of it.
	 */
	inline fun mapped(
		change: (row: Int, from: IntBuilder, into: IntBuilder) -> Unit,
	): IntRows {
		val made = IntRowsBuilder(size, total)
		val from = IntBuilder()
		val into = IntBuilder()

		for (row in 0 until size) {
			from.clear()
			into.clear()
			copyRow(row, from)
			change(row, from, into)
			made.add(into)
		}

		return made.built()
	}

	override fun equals(other: Any?): Boolean =
		other is IntRows && starts.contentEquals(other.starts) &&
			java.util.Arrays.equals(values, 0, total, other.values, 0, other.total)

	override fun hashCode(): Int {
		var hash = starts.contentHashCode()

		for (index in 0 until total)
			hash = hash * 31 + values[index]

		return hash
	}

	override fun toString(): String = "IntRows($size rows, $total values)"

	companion object {
		/** A table of no rows. */
		val EMPTY = IntRows(intArrayOf(0), IntArray(0))

		/** A table of [rows], in their order. */
		fun of(rows: List<IntArray>): IntRows {
			val made = IntRowsBuilder(rows.size, rows.sumOf { it.size })

			for (row in rows)
				made.add(row)

			return made.built()
		}
	}
}

/** Rows as they are added, one after another, until [built] hands them over as a table. */
class IntRowsBuilder(
	rows: Int = 16,
	values: Int = 64,
) {
	private val starts = IntBuilder(rows + 1).also { it.add(0) }
	private val values = IntBuilder(values)

	/** How many rows have been added. */
	val size: Int get() = starts.size - 1

	/** Adds a row holding [row] from [from] up to [to], and says which row it is. */
	fun add(row: IntArray, from: Int = 0, to: Int = row.size): Int {
		values.add(row, from, to)
		starts.add(values.size)

		return size - 1
	}

	/** Adds a row holding what [row] holds, and says which row it is. */
	fun add(row: IntBuilder): Int {
		values.add(row)
		starts.add(values.size)

		return size - 1
	}

	/** Adds row [row] of [from], and says which row it is here. */
	fun add(from: IntRows, row: Int): Int {
		from.copyRow(row, values)
		starts.add(values.size)

		return size - 1
	}

	/** The rows added, as a table. The builder may go on to build another that begins with the same rows. */
	fun built(): IntRows = IntRows(starts.toArray(), values.toArray())
}
