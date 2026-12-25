package prime.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The menus, as values: what a menu built offers, and what each kind of item does to its menu. */
class MenuTest {
	/** A menu as a line of words: a submenu with an arrow, a separator as a dash. */
	private fun Menu<*>.labels(): List<String> =
		entries.map {
			when (it) {
				is MenuEntry.Item -> it.label
				is MenuEntry.Submenu -> "${it.label} ▸"
				MenuEntry.Separator -> "—"
			}
		}

	private fun <A> Menu<A>.item(label: String): MenuEntry.Item<A> =
		entries.filterIsInstance<MenuEntry.Item<A>>().single { it.label == label }

	private fun <A> Menu<A>.submenu(label: String): Menu<A> =
		entries.filterIsInstance<MenuEntry.Submenu<A>>().single { it.label == label }.menu

	/** A menu of things to set, under what clears them, and a ring of choices a level down. */
	private val filters =
		menu<String> {
			button("Clear filters", "clear", enabled = false)
			separator()
			check("Images", on = false, "images", alternate = "only images")
			check("Show hidden folders", on = true, "hidden")
			separator()
			submenu("Sort by") {
				radio("Name", on = true, "name")
				radio("Size", on = false, "size")
			}
			item("Refresh", "refresh", keys = "F5", id = "builtin.refresh")
		}

	@Test
	fun separatorsAreKeptOnlyBetweenGroups() {
		val built =
			menu<Int> {
				separator()
				item("a", 1)
				separator()
				separator()
				submenu("nothing") {}
				separator()
				item("b", 2)
				separator()
			}

		assertEquals(listOf("a", "—", "b"), built.labels())
	}

	@Test
	fun aBoxLeavesItsMenuOpenAndNothingElseDoes() {
		val sort = filters.submenu("Sort by")

		assertTrue(filters.item("Images").mark.stays)
		assertTrue(filters.item("Show hidden folders").mark.stays)
		assertFalse(filters.item("Clear filters").mark.stays)
		assertFalse(sort.item("Name").mark.stays)
		assertFalse(Mark.None.stays)
	}

	@Test
	fun anItemSaysWhatItIs_WhetherItIsOn_AndWhatCtrlDoesInstead() {
		assertEquals(Mark.Button, filters.item("Clear filters").mark)
		assertFalse(filters.item("Clear filters").enabled)
		assertEquals(false, filters.item("Images").mark.on)
		assertEquals(true, filters.item("Show hidden folders").mark.on)
		assertEquals("only images", filters.item("Images").alternate)
		assertEquals(null, filters.item("Show hidden folders").alternate)
		assertEquals(
			true,
			filters
				.submenu("Sort by")
				.item("Name")
				.mark.on,
		)
		assertEquals(null, filters.item("Refresh").mark.on)
		assertEquals("F5", filters.item("Refresh").keys)
		// A menu with a box or a ring in it keeps room before every label; one of things done alone keeps none.
		assertTrue(filters.marked)
		assertFalse(menu<Int> { item("a", 1) }.marked)
	}

	@Test
	fun aMenuWithoutWhatIsHiddenHasNeitherItNorASubmenuLeftEmpty() {
		val built =
			menu<Int> {
				item("a", 1, id = "a")
				separator()
				item("b", 2, id = "b")
				submenu("More") {
					item("c", 3, id = "c")
				}
			}

		assertEquals(built, built.without(emptySet()))
		assertEquals(listOf("a", "—", "More ▸"), built.without(setOf("b")).labels())
		// A group left out leaves no stray line, and a submenu with nothing left in it goes too.
		assertEquals(listOf("a"), built.without(setOf("b", "c")).labels())
	}
}
