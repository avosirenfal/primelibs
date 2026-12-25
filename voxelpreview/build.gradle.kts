// A small scene of voxels wearing a texture, drawn by OpenGL into pixels nothing shows, lit as a voxel engine lights
// a face (sun and shadow rays, the voxels' and the frame's ambient occlusion, the ground's light). It draws into no
// window: what it gives back is a picture, which a program shows as it shows any other.
//
// `-Pvoxelpreview.display` runs the test that draws with OpenGL, on the display the shell has, and
// `-Pvoxelpreview.pictures=DIR` has that test write the pictures it drew there, to be looked at.
plugins {
	id("prime.library")
	id("prime.lwjgl")
}

tasks.test {
	providers.gradleProperty("voxelpreview.pictures").orNull?.let {
		systemProperty("voxelpreview.pictures", it)
	}
}

dependencies {
	api(libs.kotlinx.coroutines.core)
}
