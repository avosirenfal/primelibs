#version 330 core

// The second pass over the scene's faces: the colour each pixel shows. The texture's layers at the pixel's place on
// its face, laid one over another from the bottom, then lit as the engine lights a face (light.glsl), then, where an
// item of the texture is lit up, tinted to show where the item is.
//
// Which part of which picture a face shows is not worked out here: `tiles` says it for every face of every block
// and every layer (prime.voxelpreview.SkinLayer.tile), so the picture and what is found under a pixel of it cannot
// disagree. A texel is read as it is, the nearest one, and never blended with its neighbours: the texture is
// pixels, and should look like them.

#include "view.glsl"
#include "faces.glsl"
#include "hash.glsl"
#include "light.glsl"
#include "shadow.glsl"

// For the face `f` of the block at (x, y, z) and the layer `l`, at (x + f * the scene's width, y, z + l * the
// scene's depth): the column and the row of the block of the picture it shows, the picture's place among
// `pictures`, and one more than its place among its layer's; all nought where the block has none of the layer.
uniform usampler3D tiles;
// Every picture of every layer, each in the top left of a sheet of its own.
uniform sampler2DArray pictures;
// How much of the item lit up is in each texel of each picture of its layer.
uniform sampler2DArray presences;
// The share of the sky's light the picture's depths leave each pixel (cortao.frag.glsl), filtered.
uniform sampler2D occlusion;

uniform int layers;
uniform int blockPixels;
// The layer an item is lit up in, and how many of its pictures there is a presence for; no layer (-1) for none.
uniform int litLayer;
uniform int litPictures;

in vec3 point;
in vec2 uv;
flat in ivec3 voxel;
flat in int face;
flat in vec4 cornerSky;

out vec4 colour;

// What a block shows where no layer covers it.
const vec3 BARE = vec3(0.5);
// The colour an item that is lit up is tinted toward, how far, and what is left of the light on everything else.
const vec3 LIT = vec3(143.0, 193.0, 255.0) / 255.0;   // #8fc1ff
const float LIT_SHARE = 0.55;
const float UNLIT = 0.72;

void main() {
    ivec3 scene = textureSize(solids, 0);
    ivec2 within = min(ivec2(uv * float(blockPixels)), ivec2(blockPixels - 1));

    // The layers, bottom first, and with them how much of the item lit up is left showing.
    vec3 base = BARE;
    float present = 0.0;
    for (int layer = 0; layer < layers; layer++) {
        uvec4 tile = texelFetch(tiles, voxel + ivec3(face * scene.x, 0, layer * scene.z), 0);
        if (tile.a == 0u) continue;
        ivec2 texel = ivec2(tile.xy) * blockPixels + within;
        vec4 laid = texelFetch(pictures, ivec3(texel, int(tile.z)), 0);
        base = mix(base, laid.rgb, laid.a);
        present *= 1.0 - laid.a;
        int version = int(tile.a) - 1;
        if (layer == litLayer && version < litPictures) present = texelFetch(presences, ivec3(texel, version), 0).r;
    }

    // The sky's share: what the blocks about the face leave it, blended between the face's corners, and what the
    // picture's depths do; the darker of the two, both being guesses at the same missing sky.
    float voxelSky = mix(mix(cornerSky.x, cornerSky.y, uv.x), mix(cornerSky.z, cornerSky.w, uv.x), uv.y);
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    float open = min(voxelSky, texelFetch(occlusion, pixel, 0).r);

    vec3 normal = faceNormal(face);
    // (A face turned from the sun has none of its beam, and its shadow says nothing: no ray is cast for it.)
    float shadow = dot(normal, sun) > 0.0 ? sunShare(point, voxel, normal, pixel) : 0.0;
    vec3 lit = base * lightOf(normal, sun, shadow, open);

    if (litLayer >= 0) {
        float shown = min(1.0, present * 4.0);
        lit = mix(lit * mix(UNLIT, 1.0, shown), LIT, LIT_SHARE * shown);
    }
    colour = vec4(lit, 1.0);
}
