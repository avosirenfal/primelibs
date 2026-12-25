package prime

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/**
 * Writes what these libraries tell Compose of other libraries' types (compose-stability.conf, kept with these
 * conventions) to a file the Compose compiler is given: a build that applies the conventions has it without a copy
 * of its own, and has the one these libraries were compiled with.
 */
@CacheableTask
abstract class StabilityConf : DefaultTask() {
	@get:OutputFile
	abstract val output: RegularFileProperty

	/** What is written: an input, so that a change to it writes the file again. */
	@get:Input
	val told: String get() = text

	@TaskAction
	fun write() {
		output.get().asFile.run {
			parentFile.mkdirs()
			writeText(text)
		}
	}

	companion object {
		/** The file's text, as it goes with the conventions. */
		val text: String by lazy {
			checkNotNull(StabilityConf::class.java.getResource("/prime/compose-stability.conf")) {
				"compose-stability.conf is not among the conventions' resources"
			}.readText()
		}
	}
}
