#version 330 core

// The first pass over the scene's faces: what each pixel shows, as the screen's ambient occlusion reads it. The way
// the surface looks, in the view's space, and how far along the view it is; a pixel left at nought shows the sky.
// It also lays the depths the second pass over the faces is drawn against, so that pass lights each pixel once.

#include "view.glsl"
#include "faces.glsl"

in vec3 point;
flat in int face;

out vec4 surface;

void main() {
    surface = vec4(viewOfDirection(faceNormal(face)), -viewOf(point).z);
}
