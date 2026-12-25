// libc through the FFM API: the system calls a program makes itself (directories read with getdents64, statx,
// inotify, the memory maps and epoll a BPF ring buffer is read through, mounts), each with its errno, and nothing
// else.
plugins {
	id("prime.library")
}

dependencies {
	// What its calls answer with (an entry's kind, a device, an inode's facts, a mount), which every platform's are.
	api(project(":platform"))
	// Native functions as typed Kotlin functions: what each call here is bound with.
	api(project(":ffi"))
}
