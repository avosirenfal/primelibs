package prime.concurrent

import java.util.PriorityQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * How many general threads the background work may run on at once, out of the machine's cores ([Workers]; its one
 * control thread besides). The frame thread and the presenter are not among them: the presenter spends its time
 * blocked in the driver, and the frame thread is the reason for the budget.
 */
sealed interface Budget {
	/** The threads for a machine of [cores] cores: at least one, whatever the machine. */
	fun threads(cores: Int): Int

	/** Every core: while nothing needs one sooner (a world's load, a loading screen, a command-line tool). */
	data object AllCores : Budget {
		override fun threads(cores: Int): Int = maxOf(1, cores)
	}

	/**
	 * Every core but [RESERVED] for the general threads: one for the frame thread, which must find a core free the
	 * moment it wakes, and one for the pool's control thread ([Workers]), which is idle when there is no control
	 * work and leaves the core then to what runs beside the game and must also run on time (the JVM's compiler and
	 * collector threads, the GPU driver's threads, the compositor that shows the frame). At least one on a machine
	 * of two cores or fewer, where the background work then shares a core and runs slower, and nothing else changes.
	 */
	data object BesideFrame : Budget {
		const val RESERVED = 2

		override fun threads(cores: Int): Int = maxOf(1, cores - RESERVED)
	}

	/** Exactly [count] threads, whatever the machine: tests, and tools that take a `--jobs`. */
	data class Exactly(
		val count: Int,
	) : Budget {
		init {
			require(count >= 1) { "work needs a thread: $count" }
		}

		override fun threads(cores: Int): Int = count
	}
}

/**
 * Which work runs first when there is more than threads, best first. Within a lane, the lower [Priority.rank] first,
 * and the earlier submitted among equals; one lane's jobs share one scale of rank, so each kind of work whose ranks
 * mean something of their own has its lane.
 */
enum class Lane {
	/** Small jobs that keep the rest flowing: the streamer's passes, its plans and probes. */
	Control,

	/** The terrain the streamer builds, ranked by the streamer's own order of what the eye needs. */
	Terrain,

	/** What else the eye is near, nearest first: the near plants, the liquids, the GPU uploads of the plants. */
	Near,

	/** What is far: the far plants, the canopy and its ground, and gathering their pieces into the sets the frames draw. */
	Far,

	/** Large one-off work nothing waits on frame by frame: shader compiles, a whole world's build. */
	Bulk,
}

/** Where a job stands in the queue: its [lane], then its [rank] within it, lower first. */
data class Priority(
	val lane: Lane,
	val rank: Long = 0L,
) : Comparable<Priority> {
	override fun compareTo(other: Priority): Int =
		compareValuesBy(this, other, { it.lane }, { it.rank })

	companion object {
		/** Nearest first: [distance] (or its square; anything not negative) as a rank, its order kept. */
		fun nearest(lane: Lane, distance: Float): Priority =
			Priority(lane, distance.coerceAtLeast(0f).toRawBits().toLong())
	}
}

/**
 * Work submitted to [Workers]: done or not, its result once done ([await]), and withdrawable before it starts.
 * Waiting never waits on the queue: [await] on a job no thread has started runs it on the waiting thread, so a job
 * may wait for another, and a pool of one thread never waits on itself.
 */
interface Job<out T> {
	/** Whether it ran (or failed, or was withdrawn). */
	fun isDone(): Boolean

	/** The result, waiting for it (or running it here, if it has not started); its failure thrown here. */
	fun await(): T

	/** Takes the job out of the queue if it has not started: whether it did. A withdrawn job never runs. */
	fun withdraw(): Boolean

	companion object {
		/** A job already done, with [value]: what work done on the spot hands back. */
		fun <T> done(value: T): Job<T> =
			object : Job<T> {
				override fun isDone(): Boolean = true

				override fun await(): T = value

				override fun withdraw(): Boolean = false
			}
	}
}

/**
 * The process's background threads: one pool that every piece of background work runs on (the streamer's builds,
 * plans and probes, the refineries, the GPU uploads, the shader compiles), in one order of importance ([Priority]).
 * Every module shares [machine], so the work never asks the machine for more threads than it has cores and the frame
 * thread always finds one free; a test makes its own.
 *
 * Its threads:
 * - as many general threads as the [budget] allows, which take the best job queued, of any lane;
 * - one control thread, which takes only [Lane.Control]'s jobs: the streamer's passes, plans and probes are small
 *   and keep the rest flowing, and must not wait behind a long job (a canopy's build
 *   across every thread, a plant library's two seconds) as they would if every thread were busy with one. It is idle
 *   when there is no control work, and the budget counts it ([Budget.BesideFrame]).
 *
 * Three ways in:
 * - [submit]: one job.
 * - [strand]: jobs that must run one at a time, in order (what a thread of its own looping on a queue was).
 * - [parallelFor] and [parallelMap]: a loop split across the threads, the caller taking its share, so it may be
 *   called from a job too.
 *
 * No job may wait on anything but other jobs ([Job.await]) and the locks it shares with the frame thread: a job that
 * sleeps or waits on a thread outside holds a thread from all the rest.
 */
class Workers(
	budget: Budget,
	/** The machine's cores. */
	private val cores: Int = Runtime.getRuntime().availableProcessors(),
	private val name: String = "worker",
) : AutoCloseable {
	private val sequence = AtomicLong()

	/**
	 * The queues and the threads that serve them, under [lock]: [Lane.Control]'s jobs, every other lane's, how many
	 * general threads there should be and which are alive. The pool's own lock, with the condition its threads wait
	 * on; nothing outside reaches it.
	 */
	private class Pool(
		var budget: Budget,
		var target: Int,
	) {
		val control = PriorityQueue<Task<*>>()
		val rest = PriorityQueue<Task<*>>()
		val alive = HashMap<Int, Thread>()
		var controller: Thread? = null
		var closed = false

		fun remove(task: Task<*>): Boolean = control.remove(task) || rest.remove(task)
	}

	private val lock = ReentrantLock()
	private val available = lock.newCondition()
	private val pool = Pool(budget, budget.threads(cores))

	/** Delayed posts ([schedule]): one thread that only ever hands work to the pool, so it needs no core. */
	private val timerThread =
		lazy {
			ScheduledThreadPoolExecutor(
				1,
			) { r -> Thread(r, "$name-timer").apply { isDaemon = true } }
		}

	/**
	 * Which general thread this is, on one; null on any other thread (the control thread, a caller). Made before the
	 * threads are started: a property is made in the order it is written, and a thread started first would find none.
	 */
	private val generalIndex = ThreadLocal<Int?>()

	init {
		lock.withLock {
			pool.controller = start("$name-control") { controlLoop() }
			staff()
		}
	}

	/** How many general threads the work may use; lowered, the threads past it end once their jobs do. */
	var budget: Budget
		get() = lock.withLock { pool.budget }
		set(value) =
			lock.withLock {
				pool.budget = value
				pool.target = value.threads(cores)
				staff()
				// Threads past the new target are waiting or will look again when their job ends.
				available.signalAll()
			}

	/**
	 * [block] run with the pool held to [budget], and the budget before restored after it: the game's frames run
	 * [Budget.BesideFrame] inside a process that loads with [Budget.AllCores], and a loading screen inside the frames
	 * would run [Budget.AllCores] again.
	 */
	fun <T> during(budget: Budget, block: () -> T): T {
		val before = this.budget

		this.budget = budget
		try {
			return block()
		} finally {
			this.budget = before
		}
	}

	/** The general threads the budget allows now. */
	val threads: Int get() = lock.withLock { pool.target }

	/** Jobs queued and not started: how far behind the work is. */
	val queued: Int get() = lock.withLock { pool.control.size + pool.rest.size }

	/** One job: [body] run at [priority] on a worker. */
	fun <T> submit(priority: Priority, body: () -> T): Job<T> {
		val task = Task(priority, sequence.getAndIncrement(), body)

		lock.withLock {
			check(!pool.closed) { "the pool is closed" }
			if (priority.lane == Lane.Control)
				pool.control.add(task)
			else
				pool.rest.add(task)
			available.signalAll()
		}

		return task
	}

	/** Jobs of their own order on the pool, one at a time ([Strand]); [name] says whose in a failure's report. */
	fun strand(name: String, lane: Lane): Strand = Strand(this, name, lane)

	/** [action] run after [delayNanos] on the timer's thread: it should only hand work to the pool, as [Strand.postAfter]. */
	fun schedule(delayNanos: Long, action: () -> Unit) {
		timerThread.value.schedule(action, delayNanos, TimeUnit.NANOSECONDS)
	}

	/**
	 * [body] for every index of [count], split across up to [parallelism] threads, the calling thread among them, and
	 * returned once all are done; the first failure thrown here, the indices not yet begun then skipped. The caller
	 * takes indices as the helpers do, so the loop finishes even when no helper ever starts (every worker busy, or
	 * the caller is the only one): it may be called from a job.
	 */
	fun parallelFor(
		count: Int,
		priority: Priority,
		parallelism: Int = Int.MAX_VALUE,
		body: (Int) -> Unit,
	) {
		if (count <= 0)
			return

		val loop = SharedLoop(count, body)
		val helpers = (minOf(threads, parallelism, count) - 1).coerceAtLeast(0)
		// A helper whose thread a lowered budget no longer has room for stops taking indices, so the budget applies
		// within a long loop (a canopy's build across every thread when the frames begin): the caller takes the rest.
		val started = List(helpers) { submit(priority) { loop.work(stop = ::overBudget) } }

		loop.work()
		loop.awaitAll()
		// Helpers that never started would only find nothing left.
		for (helper in started)
			helper.withdraw()
		loop.failure.get()?.let { throw it }
	}

	/** [body] of every index of [count], in order, made as [parallelFor] makes them. */
	fun <T> parallelMap(
		count: Int,
		priority: Priority,
		parallelism: Int = Int.MAX_VALUE,
		body: (Int) -> T,
	): List<T> {
		val results = arrayOfNulls<Any?>(count)

		parallelFor(count, priority, parallelism) { i -> results[i] = body(i) }

		@Suppress("UNCHECKED_CAST")
		return results.asList() as List<T>
	}

	/** Stops the threads, interrupting the jobs they run; jobs not started never run. */
	override fun close() {
		val threads =
			lock.withLock {
				pool.closed = true
				pool.control.clear()
				pool.rest.clear()
				available.signalAll()
				pool.alive.values + listOfNotNull(pool.controller)
			}

		threads.forEach(Thread::interrupt)
		if (timerThread.isInitialized())
			timerThread.value.shutdownNow()
	}

	/** Whether this thread is a general thread the budget no longer has room for: it ends once its job does. */
	private fun overBudget(): Boolean =
		generalIndex.get()?.let { index -> lock.withLock { index >= pool.target } } ?: false

	/** Starts a general thread for every index under the target that has none; under [lock]. */
	private fun staff() {
		for (index in 0 until pool.target)
			if (index !in pool.alive)
				pool.alive[index] = start("$name-${index + 1}") { generalLoop(index) }
	}

	private fun start(threadName: String, loop: () -> Unit): Thread =
		Thread(loop, threadName).apply {
			isDaemon = true
			// A hint only, where the platform takes it (Windows does): the budget is what keeps a core free.
			priority = Thread.NORM_PRIORITY - 1
			start()
		}

	/** A general thread: the best job of any lane, until the pool closes or the budget no longer has room for it. */
	private fun generalLoop(index: Int) {
		generalIndex.set(index)
		while (true) {
			val task = lock.withLock { nextGeneral(index) } ?: return

			task.run()
			// A close's interrupt is for the job it stopped, not for the thread's next wait.
			Thread.interrupted()
		}
	}

	/** The best job of any lane, waiting for one; null, and the thread let go, once it should end. Under [lock]. */
	private fun nextGeneral(index: Int): Task<*>? {
		while (true) {
			if (pool.closed || index >= pool.target) {
				pool.alive.remove(index)

				return null
			}
			(pool.control.poll() ?: pool.rest.poll())?.let { return it }
			available.awaitUninterruptibly()
		}
	}

	/** The control thread: [Lane.Control]'s jobs only, until the pool closes. */
	private fun controlLoop() {
		while (true) {
			val task = lock.withLock { nextControl() } ?: return

			task.run()
			Thread.interrupted()
		}
	}

	/** The best control job, waiting for one; null once the pool closes. Under [lock]. */
	private fun nextControl(): Task<*>? {
		while (true) {
			if (pool.closed)
				return null
			pool.control.poll()?.let { return it }
			available.awaitUninterruptibly()
		}
	}

	/** A loop's indices handed out one at a time to whichever thread asks, the caller among them. */
	private class SharedLoop(
		private val count: Int,
		private val body: (Int) -> Unit,
	) {
		private val next = AtomicInteger()
		private val left = CountDownLatch(count)
		val failure = AtomicReference<Throwable?>(null)

		/**
		 * Indices taken and run until none are left, or until [stop] says so before the next is taken: an index is
		 * only ever left untaken, never taken and dropped, so the caller's own [work], which never stops, runs it.
		 */
		@Suppress("ktlint:house:no-broad-catch")
		fun work(stop: () -> Boolean = { false }) {
			while (!stop()) {
				val i = next.getAndIncrement()

				if (i >= count)
					return
				// A worker thread's loop outlives whatever one index throws, which is kept for the caller; nothing
				// here is a coroutine to be cancelled.
				try {
					if (failure.get() == null)
						body(i)
				} catch (t: Throwable) {
					failure.compareAndSet(null, t)
				} finally {
					left.countDown()
				}
			}
		}

		/** Every index done: those taken by a running thread, which all finish, the rest by the caller's own [work]. */
		fun awaitAll() = left.await()
	}

	/** A job as the queue orders it: by [priority], then by submission. */
	private inner class Task<T>(
		val priority: Priority,
		val seq: Long,
		body: () -> T,
	) : FutureTask<T>(body),
		Job<T>,
		Comparable<Task<*>> {
		override fun compareTo(other: Task<*>): Int {
			val byPriority = priority.compareTo(other.priority)

			return if (byPriority != 0)
				byPriority
			else
				seq.compareTo(other.seq)
		}

		/** Out of the queue: whether it was there, so no thread will begin it. */
		private fun dequeue(): Boolean = lock.withLock { pool.remove(this) }

		override fun await(): T {
			// Not started: run it here rather than wait for a thread, which may be this one.
			if (dequeue())
				run()
			try {
				return get()
			} catch (e: ExecutionException) {
				throw e.cause ?: e
			}
		}

		override fun withdraw(): Boolean {
			if (!dequeue())
				return false
			cancel(false)

			return true
		}
	}

	companion object {
		/**
		 * The process's one pool: every core until the game says otherwise ([budget]), so a load and a command-line
		 * tool have the whole machine.
		 */
		val machine: Workers by lazy { Workers(Budget.AllCores, name = "worker") }
	}
}
