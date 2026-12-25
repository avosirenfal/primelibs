// The sky: what is seen behind the scene.

const vec3 SKY = vec3(152.0, 189.0, 205.0) / 255.0;   // #98bdcd

// The sky at a height up the picture, nought at its bottom edge and one at its top: a little paler toward the
// horizon and a little deeper overhead.
vec3 skyAt(float height) {
    return SKY * mix(1.05, 0.93, clamp(height, 0.0, 1.0));
}
