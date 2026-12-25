#version 330 core

// A corner of a block's face (prime.voxelpreview.Corner, in its order): the one vertex shader of both passes that
// draw the scene's faces, so the two put every face in the same place to the last bit.

#include "view.glsl"

layout(location = 0) in vec3 position;
layout(location = 1) in vec2 picture;
layout(location = 2) in vec3 block;
layout(location = 3) in float side;
layout(location = 4) in vec4 sky;

// Where the pixel is in the world, and on its face's picture: across and down, each nought to one.
out vec3 point;
out vec2 uv;
// The block the face is of, which face of the six, and the sky's share at the face's four corners.
flat out ivec3 voxel;
flat out int face;
flat out vec4 cornerSky;

invariant gl_Position;

void main() {
    point = position;
    uv = picture;
    voxel = ivec3(block);
    face = int(side);
    cornerSky = sky;
    gl_Position = clipOf(viewOf(position));
}
