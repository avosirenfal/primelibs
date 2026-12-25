// The camera, as every pass is given it (prime.voxelpreview.View): the eye, the directions to the picture's right,
// up it and into it, each one long and square to the others, and the tangents of half the angles seen across and
// up. The view's space is x right, y up, and the eye looking down -z.

uniform vec3 eye;
uniform vec3 right;
uniform vec3 up;
uniform vec3 forward;
uniform vec2 tangent;
// The nearest and the farthest that is drawn, along `forward`.
uniform vec2 range;

// A direction of the world in the view's space.
vec3 viewOfDirection(vec3 world) {
    return vec3(dot(world, right), dot(world, up), -dot(world, forward));
}

// A point of the world in the view's space.
vec3 viewOf(vec3 world) {
    return viewOfDirection(world - eye);
}

// A point of the view's space as the rasteriser takes it.
vec4 clipOf(vec3 view) {
    float near = range.x;
    float far = range.y;
    return vec4(view.xy / tangent, (-(far + near) * view.z - 2.0 * far * near) / (far - near), -view.z);
}
