// Which platform a program is running on, and where it keeps what is its own there, by its name: what the user sets,
// what can be made again, what it keeps of its own doing, and where a session's program listens. Each kind is where
// its platform keeps that kind (the XDG folders, a Mac's Library, Windows' application data). And files as every
// Unix kernel describes them, which the linux and macos libraries answer with. Depends on nothing.
plugins {
	id("prime.library")
}
