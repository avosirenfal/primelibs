#version 330 core

// The ambient occlusion's filter (cortao.glsl says what the passes are, and whose work they port): sixteen rays
// alone are sixteen levels of grey, so the main pass's result is averaged over thirteen pixels about each, a tap
// counting by how nearly it lies on the pixel's own surface: its depth against the surface's slope carried out to
// it, and its normal against the pixel's. A tap and the one across the middle from it count alike, by the lesser.
// It runs twice, its taps three pixels apart and then one.

#include "cortao.glsl"

// The share of the sky's light to be filtered: the main pass's, or this pass's own the first time round.
uniform sampler2D occlusion;
// How many pixels apart the taps are.
uniform int spacing;

out float open;

// A surface, or nought past the picture's edge.
vec4 surfaceAt(ivec2 pixel) {
    ivec2 size = textureSize(surfaces, 0);
    if (any(lessThan(pixel, ivec2(0))) || any(greaterThanEqual(pixel, size))) return vec4(0.0);
    return texelFetch(surfaces, pixel, 0);
}

// A normal as the two numbers the filter compares: a sphere map, in the steps the engine packs one in.
vec2 normalSteps(vec3 normal) {
    return normal.xy * inversesqrt(max(normal.z * 2.0 + 2.0, 1e-4)) * (CORTAO_NORMAL_LEVELS * 0.5 - 1.0);
}

// The taps to one side of the middle, in steps of the spacing; each is taken with the one across from it.
const int TAPS = 6;
const ivec2 TAP[TAPS] = ivec2[TAPS](ivec2(1, 0), ivec2(2, 0), ivec2(1, 1), ivec2(0, 1), ivec2(0, 2), ivec2(1, -1));

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 centre = texelFetch(surfaces, pixel, 0);
    if (centre.w == 0.0) {
        open = 1.0;
        return;
    }
    // The surface's slope a pixel across and a pixel up, as a share of its depth: from the pixel beside it and the
    // one above or below in its own square of four, as the engine's filter, which works a square at a time, has it.
    ivec2 odd = pixel & 1;
    ivec2 partner = 1 - 2 * odd;
    vec2 beside = vec2(surfaceAt(pixel + ivec2(partner.x, 0)).w, surfaceAt(pixel + ivec2(0, partner.y)).w);
    vec2 slope = (centre.w - beside) * vec2(partner) / centre.w;
    vec2 centreNormal = normalSteps(centre.xyz);
    float normalErrorMul = CORTAO_FILTER_NORMAL_SENSITIVITY / CORTAO_NORMAL_LEVELS;

    float sum = texelFetch(occlusion, pixel, 0).r;
    float weightSum = 1.0;
    for (int i = 0; i < TAPS; i++) {
        float weight = 1.0;
        float pair = 0.0;
        for (int side = -1; side <= 1; side += 2) {
            ivec2 offset = TAP[i] * (spacing * side);
            vec4 tap = surfaceAt(pixel + offset);
            float error = abs(dot(slope, vec2(offset)) + tap.w / centre.w - 1.0) * CORTAO_FILTER_DEPTH_SENSITIVITY;
            // (The engine's, not the reference's: a step of the normal counts for nothing.)
            vec2 normalError = max(abs(normalSteps(tap.xyz) - centreNormal) - 1.0, 0.0);
            weight = min(weight, exp2(-(dot(normalError, normalError) * normalErrorMul + error)));
            pair += tap.w == 0.0 ? 0.0 : texelFetch(occlusion, pixel + offset, 0).r;
        }
        weightSum += 2.0 * weight;
        sum += pair * weight;
    }
    open = sum / weightSum;
}
