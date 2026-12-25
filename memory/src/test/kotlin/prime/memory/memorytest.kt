package prime.memory

import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MemoryTest {
	private enum class Kind { Stone, Water, Air }

	private object Cell : BitLayout() {
		val kind = enumeration<Kind>()
		val level = bits(4)
		val lit = flag()
	}

	@Test
	fun `a layout's fields lie one after another and none reads another's bits`() {
		assertEquals(7, Cell.width)
		assertEquals(0b111_1111, Cell.mask)

		var word = 0

		word = Cell.kind.set(word, Kind.Air)
		word = Cell.level.set(word, 13)
		word = Cell.lit.set(word, true)

		assertEquals(Kind.Air, Cell.kind[word])
		assertEquals(13, Cell.level[word])
		assertTrue(Cell.lit[word])

		word = Cell.level.set(word, 2)

		assertEquals(Kind.Air, Cell.kind[word])
		assertEquals(2, Cell.level[word])
		assertTrue(Cell.lit[word])
		assertEquals(Cell.kind.of(Kind.Air) or Cell.level.of(2) or Cell.lit.of(true), word)
	}

	@Test
	fun `a value that does not fit its field is refused, and so is a field that does not fit the word`() {
		assertThrows(IllegalArgumentException::class.java) { Cell.level.set(0, 16) }
		assertThrows(IllegalArgumentException::class.java) {
			object : BitLayout() {
				val low = bits(20)
				val high = bits(13)
			}
		}
	}

	@Test
	fun `a builder holds what was added, and cleared holds nothing`() {
		val builder = IntBuilder(2)

		for (value in 0 until 100)
			builder.add(value)
		builder.add(intArrayOf(7, 8, 9), 1, 3)

		assertEquals(102, builder.size)
		assertEquals(99, builder[99])
		assertEquals(listOf(8, 9), builder.toArray(100, 102).toList())
		assertTrue(
			IntBuilder()
				.also {
					it.add(intArrayOf(1, 2))
				}.holds(intArrayOf(0, 1, 2), 1, 3),
		)
		assertThrows(IndexOutOfBoundsException::class.java) { builder[102] }

		builder.clear()

		assertTrue(builder.isEmpty)
	}

	@Test
	fun `rows are read back as they were added, the empty ones too`() {
		val rows = IntRows.of(listOf(intArrayOf(1, 2, 3), intArrayOf(), intArrayOf(4)))

		assertEquals(3, rows.size)
		assertEquals(4, rows.total)
		assertEquals(listOf(3, 0, 1), (0 until 3).map(rows::length))
		assertEquals(listOf(1, 2, 3), rows.row(0).toList())
		assertEquals(4, rows[2, 0])
		assertTrue(rows.rowIs(0, intArrayOf(9, 1, 2, 3), 1, 4))
		assertFalse(rows.rowIs(1, intArrayOf(4)))
		assertThrows(IndexOutOfBoundsException::class.java) { rows[1, 0] }
		assertThrows(IndexOutOfBoundsException::class.java) { rows[0, 3] }
		assertEquals(0, IntRows.EMPTY.size)
	}

	@Test
	fun `a table mapped is a table of as many rows, and tables of the same rows are equal`() {
		val rows = IntRows.of(listOf(intArrayOf(1, 2), intArrayOf(3)))

		val doubled =
			rows.mapped { _, from, into ->
				from.forEach {
					into.add(it)
					into.add(it)
				}
			}

		assertEquals(listOf(1, 1, 2, 2), doubled.row(0).toList())
		assertEquals(listOf(3, 3), doubled.row(1).toList())
		assertEquals(rows, rows.mapped { _, from, into -> into.add(from) })
		assertEquals(
			rows.hashCode(),
			rows
				.mapped {
					_,
					from,
					into,
					->
					into.add(from)
				}.hashCode(),
		)
		assertFalse(rows == doubled)
	}

	@Test
	fun `a workspace is lent ready, lent again once given back, and never to two at once`() {
		val scratch = Scratch.ints

		val first = scratch.use { it.also { lent -> lent.add(1) } }

		scratch.use { again ->
			assertSame(first, again)
			assertTrue(again.isEmpty)
			scratch.use { inner -> assertNotSame(again, inner) }
		}
		scratch.use2 { one, other -> assertNotSame(one, other) }

		val elsewhere = arrayOfNulls<IntBuilder>(1)
		val done = CountDownLatch(1)

		thread {
			elsewhere[0] = scratch.use { it }
			done.countDown()
		}
		done.await()

		assertNotSame(first, elsewhere[0])
	}
}
