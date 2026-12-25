// macOS through the FFM API, as the linux library is Linux: libSystem's calls (the volumes mounted, a volume's own
// id), the frameworks' C functions, and the Objective-C runtime with AppKit's classes made at run time (a panel
// over other applications, the Dock, a hot key, file drags, the appearance the user chose). Every handle is made
// the first time it is called, so the library loads on any platform and reaches macOS only where it runs there; its
// tests that ask the system run on a Mac alone.
plugins {
	id("prime.library")
}

dependencies {
	// What its calls answer with: a mount, a device.
	api(project(":platform"))
	// Native functions as typed Kotlin functions.
	api(project(":ffi"))
}
