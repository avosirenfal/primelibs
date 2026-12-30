package house

import com.pinterest.ktlint.rule.engine.core.api.AutocorrectDecision
import com.pinterest.ktlint.rule.engine.core.api.ElementType
import com.pinterest.ktlint.rule.engine.core.api.Rule
import com.pinterest.ktlint.rule.engine.core.api.RuleAutocorrectApproveHandler
import org.jetbrains.kotlin.com.intellij.lang.ASTNode

private typealias Saying = (
	offset: Int,
	errorMessage: String,
	canBeAutoCorrected: Boolean,
) -> AutocorrectDecision

/** A rule that only says what is wrong where it finds it: nothing here is put right by a formatter. */
abstract class SayingRule(
	name: String,
) : Rule(
		ruleId = HouseRuleSetProvider.ruleId(name),
		about = HouseRuleSetProvider.ABOUT,
	),
	RuleAutocorrectApproveHandler {
	/** What is wrong with [node], where something is. */
	protected abstract fun wrong(node: ASTNode): String?

	override fun beforeVisitChildNodes(node: ASTNode, emit: Saying) {
		wrong(node)?.let { emit(node.startOffset, it, false) }
	}
}

private fun ASTNode.descendants(): Sequence<ASTNode> =
	generateSequence(firstChildNode) { it.treeNext }.flatMap {
		sequenceOf(it) +
			it.descendants()
	}

/** The type a `catch` catches, by its last name: `java.io.IOException` is `IOException`. */
private fun ASTNode.caught(): String? =
	descendants()
		.firstOrNull { it.elementType == ElementType.TYPE_REFERENCE }
		?.text
		?.substringAfterLast('.')

/** The name of what a call calls: `runCatching { }` is `runCatching`; null for what is no plain call. */
private fun ASTNode.called(): String? =
	takeIf { elementType == ElementType.CALL_EXPRESSION }
		?.firstChildNode
		?.takeIf { it.elementType == ElementType.REFERENCE_EXPRESSION }
		?.text

/**
 * An exception of any kind is caught in one place (`prime.coroutines.attempted`), which knows what must be thrown
 * on: being cancelled, above all. A `catch (e: Exception)` anywhere else takes a cancellation for a failure, and the
 * work that was told to stop goes on.
 */
class NoBroadCatchRule : SayingRule("no-broad-catch") {
	override fun wrong(node: ASTNode): String? =
		node
			.takeIf { it.elementType == ElementType.CATCH }
			?.caught()
			?.takeIf { it in BROAD }
			?.let {
				"catch ($it) takes being cancelled for a failure: use attempted { } " +
					"(prime.coroutines), or catch the exceptions meant"
			}

	private companion object {
		val BROAD = setOf("Exception", "Throwable", "RuntimeException")
	}
}

/** A cancellation caught is thrown on: what catches one to tidy up, and then goes on, was told to stop and did not. */
class NoSwallowedCancellationRule : SayingRule("no-swallowed-cancellation") {
	override fun wrong(node: ASTNode): String? =
		node
			.takeIf {
				it.elementType == ElementType.CATCH && it.caught() == "CancellationException"
			}?.takeIf { catch -> catch.descendants().none { it.elementType == ElementType.THROW } }
			?.let { "a CancellationException caught is thrown again" }
}

/** `runCatching` catches everything, a cancellation with it. */
class NoRunCatchingRule : SayingRule("no-run-catching") {
	override fun wrong(node: ASTNode): String? =
		"runCatching takes being cancelled for a failure: use attempted { } (prime.coroutines)"
			.takeIf { node.called() == "runCatching" }
}

/**
 * `withTimeout` says it ran out of time by cancelling, so whatever throws a cancellation on, as it must, takes a
 * timeout for having been told to stop. `withTimeoutOrNull` says it with a value.
 */
class NoWithTimeoutRule : SayingRule("no-with-timeout") {
	override fun wrong(node: ASTNode): String? =
		"withTimeout ends in a cancellation, which reads as being told to stop: use withTimeoutOrNull"
			.takeIf { node.called() == "withTimeout" }
}

/**
 * The threads coroutines run on are one pool's (`prime.coroutines.Pool`), sized to leave the frame thread a core.
 * `Dispatchers.Default` and `Dispatchers.IO` are others, which know nothing of it.
 */
class NoGlobalDispatchersRule : SayingRule("no-global-dispatchers") {
	override fun wrong(node: ASTNode): String? =
		node
			.takeIf { it.elementType == ElementType.DOT_QUALIFIED_EXPRESSION }
			?.text
			?.takeIf { it == "Dispatchers.Default" || it == "Dispatchers.IO" }
			?.let {
				"$it is not the pool's: use Pool.compute, or Pool.waiting for what waits in the system"
			}
}
