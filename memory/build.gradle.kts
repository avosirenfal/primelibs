// Allocation, said in types: packed words whose fields cannot overlap (BitLayout), columns built once and then never
// changed (IntRows and its builder), and workspaces lent to a block and taken back (Scratch), so a hot loop makes
// nothing and what it borrows cannot be kept. No dependencies: any library can use it.
plugins {
	id("prime.library")
}
