#version 330 core

// The picture as it is given back: the scene was drawn `scale` times as large each way, so that a block's edge and
// a texel's are smooth, and each pixel here is the mean of the square of pixels drawn for it, over the sky where
// they covered none of it. Rounded to eight bits a channel once, here, with a dither (the engine's `display.comp`): a
// number of the pixel's own is added before rounding down, so a slow change of colour is a grain of one level and
// not a band.

#include "hash.glsl"
#include "sky.glsl"

// The scene as drawn: the colour, and one where a face was drawn.
uniform sampler2D drawn;
uniform int scale;

out vec4 shown;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec4 sum = vec4(0.0);
    for (int y = 0; y < scale; y++)
        for (int x = 0; x < scale; x++)
            sum += texelFetch(drawn, pixel * scale + ivec2(x, y), 0);
    vec4 mean = sum / float(scale * scale);
    float height = gl_FragCoord.y * float(scale) / float(textureSize(drawn, 0).y);
    vec3 colour = mean.rgb + skyAt(height) * (1.0 - mean.a);
    shown = vec4(min(floor(colour * 255.0 + pixelHash(pixel, 0u)), 255.0) / 255.0, 1.0);
}
