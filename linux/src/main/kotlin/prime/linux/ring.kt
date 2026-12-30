package prime.linux

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG
import java.lang.invoke.VarHandle
import prime.ffi.KeepsErrno
import prime.ffi.Variadic
import prime.platform.Stat

/*
 * io_uring: system calls asked for many at a time, through two rings of memory shared with the kernel, with one
 * call into it for the lot. What is bound here is what a program that reads a disk asks in bulk (statx); the rings
 * are read and written in place, so a batch costs one downcall however many calls it holds.
 *
 * A call asked through a ring waits in the kernel as it would have waited in a thread: a file system whose server
 * has gone holds a ring's batch as it holds a thread, so a ring is no way round one.
 */

internal fun interface RingSetup {
	@KeepsErrno
	@Variadic(from = 1)
	operator fun invoke(number: Long, entries: Int, params: MemorySegment): Long
}

internal fun interface RingEnter {
	@KeepsErrno
	@Variadic(from = 1)
	operator fun invoke(
		number: Long,
		fd: Int,
		submit: Int,
		complete: Int,
		flags: Int,
		signals: MemorySegment,
		size: Long,
	): Long
}

internal fun interface MmapPopulated {
	@KeepsErrno
	operator fun invoke(
		address: MemorySegment,
		length: Long,
		protection: Int,
		flags: Int,
		fd: Int,
		offset: Long,
	): MemorySegment
}

private val setupCall: RingSetup = Libc.bind("syscall")
private val enterCall: RingEnter = Libc.bind("syscall")

/** The numbers of the calls, which libc has no names for: the same on every architecture Linux gave them on. */
private const val SYS_SETUP = 425L
private const val SYS_ENTER = 426L

private const val PARAMS_SIZE = 120L
private const val FEAT_SINGLE_MMAP = 1
private const val OFF_SQ_RING = 0L
private const val OFF_SQES = 0x10000000L
private const val ENTER_GETEVENTS = 1
private const val OP_STATX = 21.toByte()
private const val SQE_SIZE = 64L
private const val CQE_SIZE = 16L

private val INT: VarHandle = JAVA_INT.varHandle()

/**
 * A ring: at most [entries] calls asked at once. One thread's, as the buffers it fills are. Closed, its memory and
 * its descriptor are given back.
 */
class Ring private constructor(
	private val fd: Fd,
	val entries: Int,
	private val rings: Mapping,
	private val sqes: Mapping,
	params: MemorySegment,
) : AutoCloseable {
	private val ring = rings.segment
	private val sqTail = params.get(JAVA_INT, 44).toLong()
	private val sqMask = ring.get(JAVA_INT, params.get(JAVA_INT, 48).toLong())
	private val sqArray = params.get(JAVA_INT, 64).toLong()
	private val cqHead = params.get(JAVA_INT, 80).toLong()
	private val cqTail = params.get(JAVA_INT, 84).toLong()
	private val cqMask = ring.get(JAVA_INT, params.get(JAVA_INT, 88).toLong())
	private val cqes = params.get(JAVA_INT, 100).toLong()

	/**
	 * [count] calls asked together and waited for, [count] being no more than [entries]: [fill] writes each (the
	 * `struct io_uring_sqe` at the start of what it is given, already zeroed, its `user_data` already the call's
	 * number), and [result] is told what each came to, in whatever order they finished: 0 or more, or less than 0,
	 * the errno negated.
	 */
	inline fun asked(
		count: Int,
		fill: (index: Int, sqe: MemorySegment) -> Unit,
		result: (index: Int, came: Int) -> Unit,
	): Sys<Unit> {
		require(count in 0..entries) { "a ring of $entries asked $count" }
		repeat(count) { index -> fill(index, slot(index)) }

		return when (val entered = entered(count)) {
			is Sys.Failed -> entered
			is Sys.Ok -> {
				repeat(count) { at -> result(doneIndex(at), doneResult(at)) }
				reaped(count)
				Sys.Ok(Unit)
			}
		}
	}

	/** The place of the next call but [index] to write, zeroed and numbered, and queued in that order. */
	@PublishedApi
	internal fun slot(index: Int): MemorySegment {
		val tail = INT.get(ring, sqTail) as Int
		val place = (tail + index) and sqMask
		val sqe = sqes.segment.asSlice(place * SQE_SIZE, SQE_SIZE)

		sqe.fill(0)
		sqe.set(JAVA_LONG, 32, index.toLong())
		ring.set(JAVA_INT, sqArray + place * 4L, place)

		return sqe
	}

	/** The [count] calls written handed to the kernel, and all of them waited for. */
	@PublishedApi
	internal fun entered(count: Int): Sys<Unit> {
		INT.setRelease(ring, sqTail, (INT.get(ring, sqTail) as Int) + count)

		// Interrupted by a signal, it is asked again for what is still owed: what was handed over stays handed over.
		tailrec fun wait(submit: Int): Sys<Unit> {
			val done = (INT.getAcquire(ring, cqTail) as Int) - (INT.get(ring, cqHead) as Int)

			if (submit == 0 && done >= count)
				return Sys.Ok(Unit)

			val took =
				enterCall(SYS_ENTER, fd.number, submit, count, ENTER_GETEVENTS, MemorySegment.NULL, 0)

			return when {
				took >= 0 -> wait(submit - took.toInt())
				CallState.errno() == Errno.EINTR -> wait(submit)
				else -> Sys.Failed("io_uring_enter", CallState.errno())
			}
		}

		return wait(count)
	}

	private fun done(at: Int): Long =
		cqes + (((INT.get(ring, cqHead) as Int) + at) and cqMask) * CQE_SIZE

	@PublishedApi
	internal fun doneIndex(at: Int): Int = ring.get(JAVA_LONG, done(at)).toInt()

	@PublishedApi
	internal fun doneResult(at: Int): Int = ring.get(JAVA_INT, done(at) + 8)

	@PublishedApi
	internal fun reaped(count: Int) {
		INT.setRelease(ring, cqHead, (INT.get(ring, cqHead) as Int) + count)
	}

	override fun close() {
		unmap(sqes)
		unmap(rings)
		close(fd)
	}

	companion object {
		/** A ring of [entries] calls (a power of two), or why the kernel gives none: ENOSYS or EPERM where it may not. */
		fun open(entries: Int): Sys<Ring> =
			Arena.ofConfined().use { arena ->
				val params = arena.allocate(PARAMS_SIZE, 8)
				val made = setupCall(SYS_SETUP, entries, params)

				if (made < 0)
					return Sys.Failed("io_uring_setup", CallState.errno())

				val fd = Fd(made.toInt())
				val sq = params.get(JAVA_INT, 0)
				val cq = params.get(JAVA_INT, 4)

				// One mapping for both rings: every kernel since 5.4 says so, and one older has no statx to ask.
				if (params.get(JAVA_INT, 20) and FEAT_SINGLE_MMAP == 0) {
					close(fd)

					return Sys.Failed("io_uring_setup", Errno.ENOSYS)
				}

				val length =
					maxOf(
						params.get(JAVA_INT, 64) + sq * 4L,
						params.get(JAVA_INT, 100) + cq * CQE_SIZE,
					)

				val both = Protection.READ or Protection.WRITE

				map(fd, length, OFF_SQ_RING, both)
					.then { rings ->
						map(fd, sq * SQE_SIZE, OFF_SQES, both)
							.also {
								if (it is Sys.Failed)
									unmap(rings)
							}.map { sqes ->
								// The offsets are read once, here: the arena they are in goes with this call.
								Ring(fd, sq, rings, sqes, params)
							}
					}.also {
						if (it is Sys.Failed)
							close(fd)
					}
			}

		/**
		 * Whether this kernel, as this process is confined, answers a statx asked through a ring: found by asking
		 * one. Not so on a kernel before 5.6, where it is switched off (`kernel.io_uring_disabled`), and in most
		 * containers.
		 */
		val supported: Boolean by lazy {
			when (val ring = open(4)) {
				is Sys.Failed -> false
				is Sys.Ok ->
					ring.value.use {
						it
							.statx(
								Fd.CWD,
								listOf("/"),
								AtFlags.NONE,
							).firstOrNull() is Sys.Ok
					}
			}
		}
	}
}

/**
 * A `statx` of [path] (a C string that stays where it is until the call is done) relative to [dir], into [into]
 * (256 bytes, likewise), written as the call [sqe] asks.
 */
fun statxInto(
	sqe: MemorySegment,
	dir: Fd,
	path: MemorySegment,
	flags: AtFlags,
	into: MemorySegment,
) {
	sqe.set(JAVA_BYTE, 0, OP_STATX)
	sqe.set(JAVA_INT, 4, dir.number)
	sqe.set(JAVA_LONG, 8, into.address())
	sqe.set(JAVA_LONG, 16, path.address())
	sqe.set(JAVA_INT, 24, STATX_MASK)
	sqe.set(JAVA_INT, 28, flags.bits)
}

/**
 * `statx(2)` of each of [paths] relative to [dir], asked [Ring.entries] at a time: what each is, in the order
 * given. For a caller that has its names as text; one that has them in a buffer already asks with [Ring.asked]
 * and [statxInto], and copies nothing.
 */
fun Ring.statx(dir: Fd, paths: List<String>, flags: AtFlags): List<Sys<Stat>> =
	paths.chunked(entries).flatMap { some ->
		Arena.ofConfined().use { arena ->
			val names = some.map { arena.allocateFrom(it) }
			val stats = arena.allocate(STATX_SIZE * some.size, 8)
			val came = IntArray(some.size)

			val asked =
				asked(
					some.size,
					{ index, sqe ->
						statxInto(
							sqe,
							dir,
							names[index],
							flags,
							stats.asSlice(index * STATX_SIZE, STATX_SIZE),
						)
					},
				) { index, result -> came[index] = result }

			some.indices.map { index ->
				when {
					asked is Sys.Failed -> asked
					came[index] < 0 -> Sys.Failed("statx", Errno(-came[index]))
					else -> Sys.Ok(statOf(stats.asSlice(index * STATX_SIZE, STATX_SIZE)))
				}
			}
		}
	}
