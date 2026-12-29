package prime.keys

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
import prime.values.Value

/*
 * Bindings in layers. An application whose keys are not the same everywhere it is used (in each of its ways of
 * editing, in a picker and in an explorer, for one program and for every other) names the places they can differ in
 * as layers, each inheriting from others: in a layer an action's chords are either those of what the layer inherits
 * from, or set there (to chords of its own, or to none). What a layer's bindings come to is worked out here and
 * nowhere else ([Layered.bindings]), and the page that rebinds keys edits any one layer, saying of each action
 * whether its chords are inherited or set there.
 *
 * A layer says nothing of where its actions act: that is still each action's [Scope]. Which layer is in force is
 * the application's to say, as it asks for that layer's bindings.
 */

/** What is written of a set of actions' chords: an action's key, and its chords as they are shown. */
typealias Written = PersistentMap<String, PersistentList<String>>

/**
 * A layer of bindings: what the preferences call it ([key]), what it is called where it is shown ([label]), and the
 * layers it inherits from ([parents]), the one that outweighs the others first. One with no parents inherits the
 * actions' defaults.
 */
@Value
data class KeyLayer(
	val key: String,
	val label: String,
	val parents: PersistentList<KeyLayer> = persistentListOf(),
) {
	/** A layer that inherits from [parent] alone. */
	constructor(key: String, label: String, parent: KeyLayer) :
		this(key, label, persistentListOf(parent))

	/**
	 * This and every layer it inherits from, the nearest first and each once: this, its parents in their order, and
	 * then theirs, a layer reached by two ways coming after everything that inherits from it.
	 */
	val chain: List<KeyLayer> by lazy {
		fun walked(layer: KeyLayer): List<KeyLayer> =
			listOf(layer) + layer.parents.flatMap(::walked)

		// Of a layer walked to more than once, the last time is after all that inherits from it.
		walked(this).asReversed().distinctBy { it.key }.asReversed()
	}

	/** The layers this inherits from, the nearest first: none, for one that inherits the defaults. */
	val inherited: List<KeyLayer> get() = chain.drop(1)
}

/**
 * What every layer says of its actions' chords, by the layer's key: each only what is set in it, so that what is
 * not set there is whatever the layers it inherits from come to.
 */
@Immutable
data class Layered(
	val written: PersistentMap<String, Written> = persistentMapOf(),
) {
	/** What is set in [layer] itself. */
	fun of(layer: KeyLayer): Written = written[layer.key] ?: persistentMapOf()

	/** Whether [action]'s chords are set in [layer] itself, and not inherited. */
	fun sets(layer: KeyLayer, action: Bindable): Boolean = action.key in of(layer)

	/** What [layers] come to together, the nearest first: what a nearer one sets is said again by none further. */
	private fun together(layers: List<KeyLayer>): Written =
		layers
			.asReversed()
			.fold(emptyMap<String, PersistentList<String>>()) { so, layer -> so + of(layer) }
			.toPersistentMap()

	/** The chords of [actions] in [layer], pressed on [keyboard]: what it sets, over what it inherits. */
	fun bindings(
		actions: List<Bindable>,
		layer: KeyLayer,
		keyboard: Keyboard = Keyboard.current,
	): Bindings = Bindings.of(actions, together(layer.chain), keyboard)

	/**
	 * The chords of [actions] as [layer] would have them with nothing set in it: what each of its actions inherits.
	 * None, for a layer that inherits from no other, whose actions inherit their defaults.
	 */
	fun inherited(
		actions: List<Bindable>,
		layer: KeyLayer,
		keyboard: Keyboard = Keyboard.current,
	): Bindings? =
		layer.inherited.takeIf { it.isNotEmpty() }?.let {
			Bindings.of(actions, together(it), keyboard)
		}

	/** These, with what is set in [layer] itself [written]: nothing kept of a layer that sets nothing. */
	fun with(layer: KeyLayer, written: Written): Layered =
		Layered(
			if (written.isEmpty())
				this.written.removing(layer.key)
			else
				this.written.putting(layer.key, written),
		)

	/**
	 * These, with [layer]'s chords [bindings]: what differs in them from what the layer inherits is what is set in
	 * it, and nothing else is.
	 */
	fun bound(layer: KeyLayer, bindings: Bindings): Layered =
		with(
			layer,
			bindings.differences(inherited(bindings.actions, layer, bindings.keyboard)),
		)
}
