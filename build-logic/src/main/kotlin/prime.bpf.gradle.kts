// A module whose tests compile BPF programs: they are told which clang to run. `clang` on the PATH unless
// `-Pprime.clang=PATH` or `$PRIME_CLANG` names another (a Nix shell's unwrapped one, which does not add the
// hardening flags the BPF target refuses). A module that compiles BPF objects as it is built registers the tasks for
// it itself (prime.EmitBpfSources, prime.CompileBpf), and names the same clang.
plugins {
	id("prime.kotlin-jvm")
}

val clang =
	providers
		.gradleProperty("prime.clang")
		.orElse(providers.environmentVariable("PRIME_CLANG"))
		.orElse("clang")

tasks.withType<Test>().configureEach {
	systemProperty("prime.clang", clang.get())
}
