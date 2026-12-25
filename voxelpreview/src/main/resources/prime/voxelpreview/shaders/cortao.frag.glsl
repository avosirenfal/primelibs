#version 330 core

// The ambient occlusion's main pass (cortao.glsl says what the passes are, and whose work they port). Sixteen rays
// leave the pixel's point over the hemisphere about its normal, a bit each. A spiral of sixteen samples of the
// depths about the pixel is read, nearer the middle the more of them; a sample that lies within the radius and over
// the surface is a disc standing in the way, as wide as the share of the spiral it stands for, and the rays it
// stops are read from a table by its direction and its width. The stopped rays of all the samples are or-ed
// together, so two discs behind one another darken once and not twice. The pixel's share of the sky's light is the
// share of its rays nothing stopped.

#include "view.glsl"
#include "cortao.glsl"

// Which rays a disc stops (prime.voxelpreview.CortaoOccluders): by its direction, a sphere map across and down, and
// its width.
uniform usampler3D occluders;
// The samples' places (prime.voxelpreview.CortaoSpiral): the inner end of each one's stretch of the spiral and
// the way to its outer end; and the radius it stands for with the level of the depths it reads.
uniform vec4 spiral[CORTAO_SAMPLES];
uniform vec2 spiralShare[CORTAO_SAMPLES];
// How far from a point, in blocks, what stands near it is in the way.
uniform float radius;

out float open;

// The surface at a point of the picture, as the level of detail nearest `mip` has it: at each level one pixel of
// every two by two of the level below stands for the four, so a coarse texel is still a real surface and no
// average of several. Nought past the picture's edge.
vec4 cortaoSurface(vec2 at, float mip) {
    ivec2 size = textureSize(surfaces, 0);
    ivec2 pixel = ivec2(floor(at * vec2(size)));
    if (any(lessThan(pixel, ivec2(0))) || any(greaterThanEqual(pixel, size))) return vec4(0.0);
    int level = clamp(int(ceil(mip + 0.5)) - 1, 0, CORTAO_LEVELS - 1);
    ivec2 texel = pixel >> level;
    if (any(greaterThanEqual(texel, max(size >> level, ivec2(1))))) return vec4(0.0);
    // Down the levels to the pixel that stands for the texel.
    for (; level > 0; level--) texel = ivec2(2 * texel.x + (texel.y & 1), 2 * texel.y + (texel.x & 1));
    return texelFetch(surfaces, min(texel, size - 1), 0);
}

// The rays a disc stops, a bit each: the table's nearest entry.
uint cortaoOccluded(vec3 lookup) {
    ivec3 table = textureSize(occluders, 0);
    return texelFetch(occluders, clamp(ivec3(floor(lookup * vec3(table))), ivec3(0), table - 1), 0).r;
}

int cortaoCount(uint bits) {
    bits = bits - ((bits >> 1u) & 0x5555u);
    bits = (bits & 0x3333u) + ((bits >> 2u) & 0x3333u);
    bits = (bits + (bits >> 4u)) & 0x0F0Fu;
    return int((bits + (bits >> 8u)) & 0x1Fu);
}

// Frisvad's orthonormal basis about a unit vector.
void cortaoBasis(vec3 normal, out vec3 tangent, out vec3 bitangent) {
    float a = 1.0 / max(1.0 + normal.z, 1e-4);
    float b = normal.x * normal.y * a;
    tangent = vec3(normal.x * normal.x * a - 1.0, b, normal.x);
    bitangent = vec3(b, normal.y * normal.y * a - 1.0, normal.y);
}

// The view-space direction through the picture's point `t` (nought to one across and up it) is (t * xy + zw, -1).
vec3 cortaoUnprojected(vec4 unproject, vec2 at, float depth, vec3 offset) {
    return vec3(at * unproject.xy + unproject.zw, -1.0) * depth + offset;
}

uint cortaoRayOcclusion(float offsetDither, mat3 offsetTransform, mat3 tangentSpaceTransform, float mipBias,
    vec4 unproject, vec3 viewPosition, vec3 normal, vec3 viewDirection, float maxRadius) {
    uint rayBits = 0u;
    for (int i = 0; i < CORTAO_SAMPLES; i++) {
        vec2 sampleOffset = spiral[i].zw * offsetDither + spiral[i].xy;
        float sampleWeight = spiralShare[i].x;
        vec3 projected = offsetTransform * vec3(sampleOffset, 1.0);
        vec2 sampleCoords = projected.xy / projected.z;
        vec4 surface = cortaoSurface(sampleCoords, mipBias + spiralShare[i].y);
        // The sample's place from the pixel's point. The sky and what lies off the picture have a depth of nought,
        // which is never within the hemisphere.
        vec3 dPos = cortaoUnprojected(unproject, sampleCoords, surface.w, -viewPosition);
        float lengthSqrd = dot(dPos, dPos);
        if (lengthSqrd < maxRadius * maxRadius && dot(dPos, normal) > 0.0) {
            float inverseLength = inversesqrt(lengthSqrd);
            vec3 direction = dPos * inverseLength;
            vec3 sampleNormal = surface.xyz;
            // A surface seen at a slant is more of a disc than its pixel shows.
            float slopeCompensation = inversesqrt(max(dot(sampleNormal, viewDirection), 1.0 / CORTAO_MAX_SLOPE_COMPENSATION));
            float occluderRadius = (maxRadius * sampleWeight) * (slopeCompensation * inverseLength);
            float sampleDot = dot(sampleNormal, direction);
            if (sampleDot < CORTAO_BACKFACE_THRESHOLD) {
                // Seen from its front: the disc is moved its own radius into its surface, so a surface does not
                // stand in its own way.
                float adjustedOffset = -occluderRadius / max(1.0 - occluderRadius * occluderRadius * 0.5, 0.000001);
                direction = normalize(sampleNormal * adjustedOffset + direction);
            } else {
                occluderRadius *= mix(1.0, slopeCompensation, CORTAO_BACKFACE_BOOST);
            }
            vec3 hemisphereDirection = direction * tangentSpaceTransform;
            float mul = inversesqrt(hemisphereDirection.z * 8.0 + 8.0);
            vec2 sphereMapCoordinates = hemisphereDirection.xy * mul + 0.5;
            vec3 lookup = vec3(sphereMapCoordinates, occluderRadius * sqrt(0.5));
            // (The sphere map has no place for the direction straight down.)
            if (hemisphereDirection.z > -0.99) rayBits |= cortaoOccluded(lookup);
        }
    }
    return rayBits;
}

// The share of the sky's light the picture's depths leave the pixel: one for the sky itself.
float cortaoAt(ivec2 pixel, ivec2 size) {
    vec4 centre = texelFetch(surfaces, pixel, 0);
    float linearDepth = centre.w;
    if (linearDepth == 0.0) return 1.0;
    vec2 texCoords = (vec2(pixel) + 0.5) / vec2(size);
    vec4 unproject = vec4(2.0 * tangent, -tangent);
    vec3 viewPosition = cortaoUnprojected(unproject, texCoords, linearDepth, vec3(0.0));
    vec3 viewDirection = -normalize(viewPosition);

    // The radius, no wider on the screen than its share of the picture's height; as the eye nears the sphere, the
    // circle that shows all of it widens.
    float maxApparentCircleRadius = tangent.y * CORTAO_SCREEN_RADIUS * 2.0;
    float clampedRadius = min(radius, linearDepth * (maxApparentCircleRadius / sqrt(maxApparentCircleRadius * maxApparentCircleRadius + 1.0)));
    float inverseCircleDistance = inversesqrt(linearDepth * linearDepth - clampedRadius * clampedRadius);
    float apparentCircleRadius = clampedRadius * inverseCircleDistance;
    float circleRadius = apparentCircleRadius * linearDepth;
    // The picture's pixels to a tangent of one, up the screen.
    float pixelsPerTangent = float(size.y) / abs(unproject.y);
    // (The engine's, not the reference's: a radius under a pixel wide holds no pixel but the point's own.)
    if (apparentCircleRadius * pixelsPerTangent < 1.0) return 1.0;

    vec3 normal = centre.xyz;

    uint seed = CORTAO_PICTURE_SEED;
    uvec2 random = cortaoHash(uvec2(cortaoSeed(uvec2(pixel))) + uvec2(seed & 0xFFFFu, seed >> 16u));
    float randomSampleRotation = float(random.x) * (CORTAO_TURN / 4294967295.0);
    float offsetDither = float(random.y) * (1.0 / 4294967295.0);
    float randomTangentRotation = float(random.x ^ random.y ^ seed) * (CORTAO_TURN / 4294967295.0);
    vec2 sampleRotation = vec2(sin(randomSampleRotation), cos(randomSampleRotation));

    // The samples stretch toward the screen's edge: a coarser level there.
    float stretchMultiplier = inversesqrt(viewDirection.z);
    float baseMipBias = log2(apparentCircleRadius * stretchMultiplier) + log2(pixelsPerTangent) + CORTAO_MIP_BIAS;

    // The point pushed off its surface by about a pixel, so the surface does not stand in its own way.
    float pixelSize = abs(unproject.x) / float(size.x) * 0.7071067811865476 * linearDepth;
    viewPosition = normal * pixelSize + viewPosition;

    // A sample of the spiral to a point of the picture: turned and scaled, onto the circle that faces the eye, then
    // projected. The spiral runs either way round by the pixel, which cancels some of its error.
    vec2 scaledRotation = sampleRotation * circleRadius;
    mat3 rotationScaleMatrix = mat3(
        scaledRotation.x, -scaledRotation.y, 0.0,
        scaledRotation.y, scaledRotation.x, 0.0,
        0.0, 0.0, 1.0
    );
    vec3 circleRight;
    vec3 circleUp;
    cortaoBasis(viewDirection, circleRight, circleUp);
    if ((random.x & 1u) == 0u) circleRight = -circleRight;
    mat3 circleMatrix = mat3(circleRight, circleUp, viewPosition);
    mat3 projectionMatrix = mat3(
        1.0 / unproject.x, 0.0, 0.0,
        0.0, 1.0 / unproject.y, 0.0,
        unproject.z / unproject.x, unproject.w / unproject.y, -1.0
    );
    mat3 offsetTransform = projectionMatrix * (circleMatrix * rotationScaleMatrix);

    // The rays' own basis about the normal, turned by the pixel.
    vec3 t;
    vec3 bt;
    cortaoBasis(normal, t, bt);
    float s = sin(randomTangentRotation);
    float c = cos(randomTangentRotation);
    mat3 tangentSpaceTransform = mat3(c * t + s * bt, c * bt - s * t, normal);

    uint rayBits = cortaoRayOcclusion(offsetDither, offsetTransform, tangentSpaceTransform, baseMipBias, unproject,
        viewPosition, normal, viewDirection, clampedRadius);
    return 1.0 - float(cortaoCount(rayBits)) / float(CORTAO_RAYS);
}

void main() {
    open = cortaoAt(ivec2(gl_FragCoord.xy), textureSize(surfaces, 0));
}
