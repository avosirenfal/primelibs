// Threads, and the typed primitives state is shared between them through: the one pool of background workers
// (prime.concurrent.Workers) sized to the machine's cores, its strands, and the values that replace hand-written
// locks, `synchronized` and `@Volatile` (Guarded, Monitor, Published, Once, DrainLatch). No dependencies, so every
// library can use it. Its test fixtures give a pool to a test.
plugins {
	id("prime.library")
	`java-test-fixtures`
}

tasks.test {
	testLogging {
		events("failed")
		showStandardStreams = false
	}
}
