// Light arriving at every visible surface: sun or moon, one block light, one bounce. The surface's
// own colour is left out, so low resolution and filtering never touch textures.

uniform usampler3D uLightCells;  // eight light indices plus one per 8x8x8 cell, in two layers
uniform sampler2D uLights;       // two texels per light: position and reach, colour and intensity
uniform vec3 uLightOffset;       // from window blocks to the blocks the light list was built in
uniform sampler2D uHistoryLight, uHistorySurface;
uniform mat4 uPreviousProject;
uniform vec3 uCameraStep;        // camera movement since the previous frame
uniform ivec2 uLowSize;
uniform int uFrame;
uniform bool uBounce, uReset;
uniform vec3 uAmbient;
uniform sampler2D uLightMap;     // what Minecraft would have lit surfaces with, by block and sky light
uniform int uEntityCount;
uniform vec4 uEntities[48];      // centre and half width, then half height and whether it moves, of nearby entities

out vec4 oLight;    // light, number of frames gathered
out vec4 oSurface;  // normal, distance; distance 0 is sky

const float MAX_HISTORY = 40.0;
const float SHADE = 0.62;        // how much of Minecraft's brightness the deepest shade keeps

uint gSeed;
float random() { // PCG
    gSeed = gSeed * 747796405u + 2891336453u;
    uint w = ((gSeed >> ((gSeed >> 28) + 4u)) ^ gSeed) * 277803737u;
    return float(((w >> 22) ^ w) >> 8) / 16777216.0;
}
vec3 random3() { return vec3(random(), random(), random()) - 0.5; }

vec3 cosineDirection(vec3 n) {
    float z = random() * 2.0 - 1.0, a = random() * 6.2831853, r = sqrt(max(0.0, 1.0 - z * z));
    return normalize(n * 1.0001 + vec3(r * cos(a), r * sin(a), z));
}

float gHistory = MAX_HISTORY;

// Entities are not voxels; each casts the shadow of a box a little slimmer than its own.
bool entityShadow(vec3 p, vec3 d) {
    bool shadowed = false;
    vec3 inv = 1.0 / mix(d, vec3(1e-6), lessThan(abs(d), vec3(1e-6)));
    for (int i = 0; i < uEntityCount; i++) {
        vec4 a = uEntities[i * 2], b = uEntities[i * 2 + 1];
        vec3 size = vec3(a.w, b.x, a.w), o = a.xyz - p;
        vec3 reach = size * vec3(0.8, 0.95, 0.8) * abs(inv), middle = o * inv;
        vec3 lo = middle - reach, hi = middle + reach;
        float enter = max(lo.x, max(lo.y, lo.z)), leave = min(hi.x, min(hi.y, hi.z));
        // A moving shadow must not drag old light behind it.
        if (b.y > 0.0 && leave > 0.0 && enter < leave + 1.0) gHistory = 10.0;
        // Not on the entity itself, whose surface is inside its own box.
        if (leave > 0.0 && enter < leave && any(greaterThan(abs(o), size * 1.02))) shadowed = true;
    }
    return shadowed;
}

vec3 blockLight(vec3 p, vec3 n) {
    // The jitter blurs the step between cells whose eight lights differ.
    vec3 q = p + uLightOffset + random3() * 5.0;
    ivec3 cell = ivec3(floor(q / 8.0));
    if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, ivec3(SIZE / 8)))) return vec3(0);
    uvec4 slots[2] = uvec4[2](texelFetch(uLightCells, cell, 0), texelFetch(uLightCells, cell + ivec3(0, 0, SIZE / 8), 0));
    float sum = 0.0;
    vec3 target = vec3(0), color = vec3(0);
    for (int i = 0; i < 8; i++) {
        int light = int(slots[i >> 2][i & 3]) - 1;
        if (light < 0) break;
        vec4 place = texelFetch(uLights, ivec2((light & 63) * 2, light >> 6), 0);
        vec3 d = place.xyz - uLightOffset - p;
        float d2 = dot(d, d), len = sqrt(d2), fade = max(1.0 - len / place.w, 0.0);
        if (fade <= 0.0) continue;
        vec4 look = texelFetch(uLights, ivec2((light & 63) * 2 + 1, light >> 6), 0);
        float w = look.a * fade * fade / (1.0 + 0.22 * d2) * clamp((dot(n, d) / max(len, 0.01) + 0.3) / 1.3, 0.0, 1.0);
        sum += w;
        if (w > 0.0 && random() * sum < w) { target = place.xyz - uLightOffset; color = look.rgb; }
    }
    if (sum < 0.002) return vec3(0);
    vec3 d = target + random3() * 0.3 - p;
    float len = length(d);
    Hit h;
    gIgnore = ivec3(floor(target));
    bool blocked = trace(p, d / len, len, h);
    gIgnore = ivec3(-9);
    return blocked ? vec3(0) : color * sum * gTint * exp(-WATER_ABSORPTION * gWater);
}

vec3 directLight(vec3 p, vec3 n, bool entities) {
    vec3 light = blockLight(p, n);
    float facing = dot(n, uSunDirection);
    if (facing > 0.0 && uSunColor.g > 0.0) {
        Hit h;
        vec3 d = normalize(uSunDirection + random3() * 0.045);
        if (!(entities && entityShadow(p, d)) && !trace(p, d, 1e4, h))
            light += uSunColor * facing * gTint * exp(-WATER_ABSORPTION * gWater);
    }
    return light;
}

float gOpen = 1.0;               // how far the way out was clear, for the corners of things

vec3 bounceLight(vec3 p, vec3 n) {
    vec3 d = cosineDirection(n);
    Hit h;
    // The cheapest level looks only as far as corners and nearby walls matter.
    bool hit = trace(p, d, uBounce ? 1e4 : 6.0, h);
    gOpen = hit ? smoothstep(0.0, 5.0, h.t) : 1.0;
    vec3 through = gTint * exp(-WATER_ABSORPTION * gWater);
    if (!hit) return uBounce ? skyLight(d) * through : skyFill(p, n) * (0.38 + 0.12 * n.y);
    vec3 albedo = faceColor(h.id, h.p - vec3(h.cell), h.n).rgb;
    albedo = mix(vec3(dot(albedo, vec3(.3, .6, .1))), albedo, 0.5); // full colour bleeding looks like paint
    vec4 light = material(h.id, 7);
    // Sources in the light list were already sampled directly; lava is only ever found here.
    if ((int(material(h.id, 6).a) & 128) != 0) return albedo * light.x * 5.0 * through;
    if (!uBounce) {
        // No second ray: what Minecraft knows of the light there stands in for it.
        vec2 level = gameLight(h.p + h.n * 0.5);
        float sun = max(dot(h.n, uSunDirection), 0.0) * smoothstep(0.9, 1.0, level.g);
        return albedo * (uSunColor * sun * 0.7 + skyFill(h.p, h.n) * 0.4 + vec3(1.0, .55, .25) * level.r * level.r + uAmbient);
    }
    return albedo * (directLight(h.p + h.n * 2e-3, h.n, false) + uAmbient + skyFill(h.p, h.n) * 0.25) * through;
}

void main() {
    ivec2 low = ivec2(gl_FragCoord.xy), px = ivec2((vec2(low) + 0.5) / vec2(uLowSize) * vec2(uSize));
    if (isSky(px)) { oLight = vec4(0); oSurface = vec4(0); return; }
    gSeed = uint(low.x) * 1973u + uint(low.y) * 9277u + uint(uFrame) * 26699u;
    random(); gSeed ^= uint(low.y) << 16; random();

    vec3 view = positionAt(px), n = normalAt(px, view);
    float distance = length(view);
    vec3 p = view + uCamera + n * (2e-3 + 3e-4 * distance);
    vec3 light = directLight(p, n, true) + uAmbient;
    light += bounceLight(p, n);
    if (uBounce) light += skyFill(p, n) * 0.12;
    // Shade stays readable: at least a set share of Minecraft's own light, blended in smoothly.
    vec2 level = gameLight(p + n * 0.5);
    // Less of its lamp light, which knows no shadows; and shade under the sky is cool.
    vec3 least = pow(texture(uLightMap, (level * vec2(13.0, 15.0) + 0.5) / 16.0).rgb * SHADE, vec3(2.2));
    least *= mix(vec3(1.0), vec3(0.82, 0.98, 1.28), level.g) * (0.55 + 0.45 * gOpen);
    light = sqrt(light * light + least * least);
    if (any(isnan(light)) || any(isinf(light))) light = vec3(0);
    light = min(light, vec3(6.0)); // one lucky ray must not leave a firefly

    // Where was this surface last frame? Keep only the history texels that saw the same one.
    vec4 old = vec4(0);
    float weight = 0.0;
    vec3 before = view + uCameraStep;
    vec4 clip = uPreviousProject * vec4(before, 1.0);
    if (!uReset && clip.w > 0.0) {
        vec2 at = (clip.xy / clip.w * 0.5 + 0.5) * vec2(uLowSize) - 0.5;
        ivec2 base = ivec2(floor(at + 1e-3));
        vec2 f = clamp(at - vec2(base), 0.0, 1.0);
        float expected = length(before);
        for (int i = 0; i < 4; i++) {
            ivec2 o = ivec2(i & 1, i >> 1), q = base + o;
            if (any(lessThan(q, ivec2(0))) || any(greaterThanEqual(q, uLowSize))) continue;
            vec4 s = texelFetch(uHistorySurface, q, 0);
            float w = (o.x == 0 ? 1.0 - f.x : f.x) * (o.y == 0 ? 1.0 - f.y : f.y);
            if (s.a <= 0.0 || abs(s.a - expected) > 0.05 + 0.02 * expected || dot(s.xyz, n) < 0.8) continue;
            old += w * texelFetch(uHistoryLight, q, 0);
            weight += w;
        }
    }
    float frames = 0.0;
    if (weight > 0.01) { old /= weight; frames = old.a; }
    frames = min(frames + 1.0, gHistory);
    oLight = vec4(mix(old.rgb, light, 1.0 / frames), frames);
    oSurface = vec4(n, distance);
}
