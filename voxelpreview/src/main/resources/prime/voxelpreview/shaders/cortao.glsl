// Circular occluder ray-traced ambient occlusion: what of the sky's light the picture's own depths leave each pixel,
// which the blocks about a face do not say alone (they know a block from no block, and nothing of what stands
// farther off). Two passes over what surface.frag.glsl laid: the main pass (cortao.frag.glsl) reads a spiral of the
// depths about the pixel, each sample a disc standing in the way of some of the pixel's sixteen rays to the sky; and
// the filter (cortao_filter.frag.glsl) averages the result over a surface's pixels.
//
// This is the engine's (its `cortao.glsl`, `cortao.comp` and `cortao_filter.comp`), carried from its compute kernels
// to passes over the picture, and that is a port of the CORTAO reference implementation v1.0.3
// (https://github.com/theagentd/CORTAO), which is under the MIT licence:
//
//   Copyright (c) 2026 Daniel Isheden
//
//   Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
//   documentation files (the "Software"), to deal in the Software without restriction, including without limitation
//   the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and
//   to permit persons to whom the Software is furnished to do so, subject to the following conditions:
//
//   The above copyright notice and this permission notice shall be included in all copies or substantial portions
//   of the Software.
//
//   THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO
//   THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
//   AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF
//   CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
//   IN THE SOFTWARE.
//
// What differs from the engine's, and why. A surface is kept as it is, its normal and its depth four floats a pixel,
// where the engine packs the two into one word with the normal coarse and dithered: there is room for it here, and
// the filter then has no dither of the normals to see past. The engine lays coarser levels of the depths, each
// keeping one pixel of every four of the level below, for its far samples to read; here a far sample works out which
// pixel that would have been and reads it, which is the same number without the levels. And a picture stands
// alone, where the engine gathers frames and turns its pattern of samples from one to the next: every picture has
// the pattern of one frame (CORTAO_PICTURE_SEED), so the same look is the same picture.

// What surface.frag.glsl laid: the way each pixel's surface looks, in the view's space, and its depth along the
// view; nought for the sky.
uniform sampler2D surfaces;

const int CORTAO_RAYS = 16;
const int CORTAO_SAMPLES = 16;
const int CORTAO_LEVELS = 8;
const float CORTAO_TURN = 6.283185307179586;

// The most of the picture's height the radius about a point may span.
const float CORTAO_SCREEN_RADIUS = 0.2;
// The reference's own: the level of detail a sample reads by its distance on the screen, how far a surface seen
// at a slant is widened for it, and from what cosine an occluder is taken to be seen from behind.
const float CORTAO_MIP_BIAS = -4.0;
const float CORTAO_MAX_SLOPE_COMPENSATION = 4.0;
const float CORTAO_BACKFACE_THRESHOLD = 0.5;
const float CORTAO_BACKFACE_BOOST = 0.0;
const float CORTAO_FILTER_DEPTH_SENSITIVITY = 512.0;
const float CORTAO_FILTER_NORMAL_SENSITIVITY = 128.0;
// The levels a normal's two numbers are counted in by the filter: the engine's five bits an axis, about nought.
const float CORTAO_NORMAL_LEVELS = 32.0;
// One of the engine's frames' seeds, for every picture: what turns each pixel's rays and samples apart from its
// neighbours'.
const uint CORTAO_PICTURE_SEED = 0x7F4A7C15u;

uint cortaoSeed(uvec2 coords) {
    uvec2 q = coords * uvec2(1719413u * 929u, 140473u * 2467u * 11u);
    return q.x ^ q.y;
}

uvec2 cortaoHash(uvec2 n) { return n * (n ^ (n >> 15u)); }
