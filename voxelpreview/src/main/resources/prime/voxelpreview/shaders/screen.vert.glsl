#version 330 core

// One triangle over the whole picture, for a pass that works on pixels and has no geometry of its own: three
// corners, made from their numbers.

void main() {
    gl_Position = vec4(vec2(gl_VertexID & 1, gl_VertexID >> 1) * 4.0 - 1.0, 0.0, 1.0);
}
