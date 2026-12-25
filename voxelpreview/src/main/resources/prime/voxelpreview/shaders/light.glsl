// How a face is lit: the engine's one formula (its `shading.glsl` lightOf and `light.glsl` ambientLight, with the
// numbers the game gives them by day). A colour is multiplied by the light on it, by channel, and that is all: no
// curve is laid over the result, a texture's colours being the ones it is meant to show in full light.
//
// Two lights are added. The sun's own, on a face turned toward it, as much of it as the shadow rays found. And what
// comes from all about: the sky's, more of it the farther up the face turns, and the ground's, which is taken to be
// level, open and lit as a top is, and to give some of that back, warm, to a face by how much of its view the
// ground fills (none for a top, half for a wall, all for an underside). Both of those by `open`, the share that what
// stands near the face leaves it.

const float LEVEL_SKY = 0.4;       // the sky's share of the ambient on level ground
const float BOUNCE_FACING = 0.2;   // the sun's cosine on a face over which its shadow comes to count for its ground
const float BOUNCE_SHADOW = 0.5;   // how far a sunward face's shadow dims the sun on the ground it looks on

// The sky's light on a surface: white, as bright as the day (one). (The game gives it the sky's own hue, blue at
// noon; here a texture's colours in shade are its own, only darker.)
const vec3 AMBIENT = vec3(1.0);
// The sun's, through clear air at midday.
const vec3 SUNLIGHT = vec3(1.0);
// What the ground gives back of the light on it: three tenths, a little warm, as earth is. The colour counts for
// its hue alone: it is taken at a brightness of one (Rec. 709's).
const vec3 BOUNCE_COLOUR = vec3(1.0, 0.92, 0.78);
const vec3 BOUNCE = BOUNCE_COLOUR * (0.3 / dot(BOUNCE_COLOUR, vec3(0.2126, 0.7152, 0.0722)));

// The light about a face that is not the sun's own beam. `towards` is the sun's cosine on the face.
vec3 ambientLight(float faceUp, float sunUp, float towards, float shadow, float open) {
    vec3 sky = AMBIENT * (0.28 + 0.12 * faceUp);
    float facing = smoothstep(0.0, BOUNCE_FACING, towards);
    vec3 ground = AMBIENT * LEVEL_SKY
        + (0.8 * max(sunUp, 0.0) * (1.0 + (shadow - 1.0) * BOUNCE_SHADOW * facing)) * SUNLIGHT;
    return (sky + BOUNCE * ground * (0.5 - 0.5 * clamp(faceUp, -1.0, 1.0))) * open;
}

// What a colour on a face looking along `normal` is multiplied by: `sun` the direction to the sun, `shadow` the
// share of the sun's disc the face sees, `open` the share of the sky and of the ground left to it.
vec3 lightOf(vec3 normal, vec3 sun, float shadow, float open) {
    float towards = dot(normal, sun);
    return ambientLight(normal.y, sun.y, towards, shadow, open) + 0.8 * max(towards, 0.0) * shadow * SUNLIGHT;
}
