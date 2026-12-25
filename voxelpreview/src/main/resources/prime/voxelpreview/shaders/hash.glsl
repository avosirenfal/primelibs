// A number of a pixel's own, evenly spread from nought to one, the same in every picture: what a pixel dithers by.
// The engine's (its `display.comp`: a hash of the pixel's place). `salt` gives a pixel more than one such number.

float pixelHash(ivec2 pixel, uint salt) {
    uint h = uint(pixel.x) * 0x9E3779B1u ^ uint(pixel.y) * 0x85EBCA77u ^ salt * 0xC2B2AE3Du;
    h ^= h >> 15;
    h *= 0x2C1B3C6Du;
    h ^= h >> 13;
    h *= 0x297A2D39u;
    h ^= h >> 15;
    return float(h >> 8) * (1.0 / 16777216.0);
}
