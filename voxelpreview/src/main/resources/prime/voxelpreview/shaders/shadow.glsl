// The sun's shadows: rays walked from a point of a face toward the sun through the scene's blocks, a block at a time,
// so a shadow is cast by the blocks exactly as they are drawn. Several rays to places spread over the sun's disc,
// turned by a number of the pixel's own, make the shadow's edge as soft as the sun is wide and the farther from
// what cast it the softer. After hash.glsl.

// The scene's blocks, one texel each: more than a half where there is a block.
uniform sampler3D solids;
// The direction to the sun, one long, and the tangent of half the angle its disc is taken to be across.
uniform vec3 sun;
uniform float sunWidth;
// How many rays a pixel casts.
uniform int shadowRays;

const float GOLDEN_ANGLE = 2.3999632297286533;
const float TURN = 6.283185307179586;

// Whether a ray from `from`, a point in the block-sized cell `cell` of open air, toward `direction` leaves the scene
// without meeting a block. Each step crosses the nearest of the three planes ahead (a walk of the grid).
bool reachesSky(vec3 from, ivec3 cell, vec3 direction) {
    ivec3 size = textureSize(solids, 0);
    ivec3 way = ivec3(sign(direction));
    vec3 apart = 1.0 / max(abs(direction), vec3(1e-6));
    vec3 within = clamp(from - vec3(cell), 0.0, 1.0);
    // How far along the ray the next plane across each axis is; never, across an axis the ray does not move along.
    vec3 next = mix(within, 1.0 - within, greaterThan(way, ivec3(0))) * apart;
    next = mix(next, vec3(1e30), equal(way, ivec3(0)));
    for (int walked = size.x + size.y + size.z; walked > 0; walked--) {
        ivec3 axis = next.x <= min(next.y, next.z) ? ivec3(1, 0, 0) : (next.y <= next.z ? ivec3(0, 1, 0) : ivec3(0, 0, 1));
        cell += axis * way;
        next += vec3(axis) * apart;
        if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, size))) return true;
        if (texelFetch(solids, cell, 0).r > 0.5) return false;
    }
    return true;
}

// The share of the sun's disc seen from `point` on a face of the block `voxel` that looks along `normal`. The rays
// begin in the cell the face looks into, which is open or the face would not be drawn, so no ray is stopped by
// the face it leaves; one that heads back into the face is stopped by the face's own block, as it should be.
float sunShare(vec3 point, ivec3 voxel, vec3 normal, ivec2 pixel) {
    vec3 across = normalize(cross(sun, abs(sun.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0)));
    vec3 along = cross(sun, across);
    float turn = pixelHash(pixel, 1u) * TURN;
    float shift = pixelHash(pixel, 2u);
    ivec3 cell = voxel + ivec3(normal);
    int reached = 0;
    for (int ray = 0; ray < shadowRays; ray++) {
        // A place on the disc: a spiral's, evenly spread, the whole of it turned and drawn in or out by the pixel.
        float angle = float(ray) * GOLDEN_ANGLE + turn;
        float radius = sqrt((float(ray) + shift) / float(shadowRays)) * sunWidth;
        vec3 direction = normalize(sun + (cos(angle) * across + sin(angle) * along) * radius);
        if (reachesSky(point, cell, direction)) reached++;
    }
    return float(reached) / float(shadowRays);
}
