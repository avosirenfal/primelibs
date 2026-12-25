// The way a face looks, by its number (prime.voxelpreview.Face: the axis twice, and one more for the side that looks
// toward the axis's greater end).

vec3 faceNormal(int face) {
    vec3 normal = vec3(0.0);
    normal[face >> 1] = (face & 1) == 1 ? 1.0 : -1.0;
    return normal;
}
