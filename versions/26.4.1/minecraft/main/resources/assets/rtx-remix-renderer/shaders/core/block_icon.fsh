#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:light.glsl>

// A block icon under Minecraft's own two icon lights, with the block's RTX material: relief bends the light,
// roughness and metal shape the shine, and glowing texels ignore the shade. A flat, rough, dark texel comes out
// as Minecraft draws it, and the outline always does: alpha is Minecraft's.

uniform sampler2D Sampler0;
uniform sampler2D IconColour;
uniform sampler2D IconSurface;
uniform sampler2D IconBounds;

layout(location = 0) in vec4 tint;
layout(location = 1) in vec3 position;
layout(location = 2) in vec3 faceNormal;
layout(location = 3) in vec2 atlasUv;
layout(location = 4) flat in ivec2 tile;

layout(location = 0) out vec4 fragColor;

const int CELL = 32;
const int SAMPLES = 4;
// A tile averages some of the world's fine relief away, and an icon is small; this gives it back.
const float RELIEF = 1.15;

float lit(vec3 n) {
    vec2 light = max(vec2(0.0), vec2(dot(Light0_Direction, n), dot(Light1_Direction, n)));
    return (light.x + light.y) * MINECRAFT_LIGHT_POWER + MINECRAFT_AMBIENT_LIGHT;
}

float shine(vec3 n, vec3 view, vec3 light, float power) {
    return pow(max(dot(n, normalize(view + light)), 0.0), power) * (power + 2.0) * 0.125 * max(dot(n, light), 0.0);
}

void main() {
    vec2 uvX = dFdx(atlasUv);
    vec2 uvY = dFdy(atlasUv);
    vec3 posX = dFdx(position);
    vec3 posY = dFdy(position);
    vec4 base = texture(Sampler0, atlasUv);
    if (base.a < ALPHA_CUTOUT) {
        discard;
    }

    vec3 n0 = normalize(faceNormal);
    float det = uvX.x * uvY.y - uvX.y * uvY.x;
    vec3 along = posX * uvY.y - posY * uvX.y;
    vec3 down = posY * uvX.x - posX * uvY.x;
    bool mapped = abs(det) > 1e-14;
    along = mapped ? normalize(along * sign(det)) : vec3(0.0);
    down = mapped ? normalize(down * sign(det)) : vec3(0.0);
    // The icon is seen straight on, so a visible face always has its normal towards the viewer.
    vec3 view = vec3(0.0, 0.0, n0.z < 0.0 ? -1.0 : 1.0);
    float flatLight = lit(n0);

    // Two bytes to a number: x and y, then width and height, in texels of the block atlas; then the tile, in cells.
    int columns = textureSize(IconBounds, 0).x / 3;
    ivec2 entry = ivec2(tile.x % columns * 3, tile.x / columns);
    vec4 low = texelFetch(IconBounds, entry, 0) * 255.0;
    vec4 high = texelFetch(IconBounds, entry + ivec2(1, 0), 0) * 255.0;
    ivec3 cells = ivec3(texelFetch(IconBounds, entry + ivec2(2, 0), 0).xyz * 255.0 + 0.5);
    ivec2 origin = cells.xy * CELL;
    int tileSize = cells.z * CELL;
    vec2 atlasSize = vec2(textureSize(Sampler0, 0));
    vec4 bounds;
    bounds.xy = floor(low.xz + low.yw * 256.0 + 0.5) / atlasSize;
    bounds.zw = bounds.xy + floor(high.xz + high.yw * 256.0 + 0.5) / atlasSize;

    vec3 sum = vec3(0.0);
    float weight = 0.0;
    for (int i = 0; i < SAMPLES * SAMPLES; i++) {
        vec2 offset = (vec2(i % SAMPLES, i / SAMPLES) + 0.5) / float(SAMPLES) - 0.5;
        vec2 uv = clamp(atlasUv + uvX * offset.x + uvY * offset.y, bounds.xy, bounds.zw);
        vec4 source = textureLod(Sampler0, uv, 0.0);
        if (source.a < ALPHA_CUTOUT) {
            continue;
        }
        vec2 local = (uv - bounds.xy) / (bounds.zw - bounds.xy);
        ivec2 texel = origin + min(ivec2(local * float(tileSize)), tileSize - 1);
        vec4 colour = texelFetch(IconColour, texel, 0);
        vec4 surface = texelFetch(IconSurface, texel, 0);
        vec3 albedo = (tile.y != 0 ? source.rgb : colour.rgb) * tint.rgb;

        vec2 slope = (surface.xy * 255.0 - 128.0) / 127.0 * RELIEF;
        vec3 n = normalize(n0 + along * slope.x + down * slope.y);
        float shade = min(1.0, flatLight) * clamp(lit(n) / flatLight, 0.45, 1.3);

        float rough = max(surface.z, 0.15);
        float metal = surface.w;
        float power = 2.0 / (rough * rough * rough * rough);
        float highlight = shine(n, view, Light0_Direction, power) + shine(n, view, Light1_Direction, power);
        // A bright softbox overhead and a dark floor; the bend across the face stands for the block's surroundings.
        vec3 mirror = reflect(-view, n) + (along * (local.x - 0.5) + down * (local.y - 0.5)) * 0.6;
        float room = mix(0.45, 1.0, smoothstep(-1.2, 1.2, -mirror.y));
        room = mix(room, 0.8, rough * rough);

        vec3 dielectric = albedo * shade + 0.04 * highlight + 0.12 * (1.0 - rough) * (1.0 - rough) * room;
        vec3 metallic = albedo * (mix(shade, room, 0.6) + 0.08 * min(highlight, 2.0));
        vec3 lightened = mix(dielectric, metallic, metal);
        sum += mix(lightened, albedo * 1.25, colour.a);
        weight += 1.0;
    }
    vec3 result = weight > 0.0 ? sum / weight : base.rgb * tint.rgb * min(1.0, flatLight);
    // Only the brightest tenth is compressed, so a shiny block keeps its texture instead of turning white.
    vec3 over = max(result - 0.9, 0.0);
    fragColor = vec4(min(result, vec3(0.9)) + over / (1.0 + over * 10.0), base.a * tint.a);
}
