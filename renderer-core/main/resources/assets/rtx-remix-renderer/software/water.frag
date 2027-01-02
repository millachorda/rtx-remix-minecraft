// Mirrors the voxel world in water that Minecraft has already drawn and blended.

uniform sampler2D uColor;
uniform vec3 uAmbient;
uniform bool uBounce;

out vec4 oColor;

// Colour and light of something a ray met; the cheapest level asks Minecraft where the sun reaches.
vec3 surfaceLight(Hit h) {
    vec3 light = skyFill(h.p, h.n) * (0.38 + 0.12 * h.n.y) + uAmbient;
    vec2 level = gameLight(h.p + h.n * 0.5);
    float facing = dot(h.n, uSunDirection), glow = material(h.id, 7).x;
    light += vec3(1.0, .55, .25) * level.r * level.r * 0.5;
    if (facing > 0.0 && uSunColor.g > 0.0) {
        Hit s;
        float water = gWater;
        // Minecraft dims its sky light by one level per block of water; that much is given back.
        if (!uBounce) light += uSunColor * facing * smoothstep(0.75, 1.0, level.g + gWater / 15.0) * exp(-WATER_ABSORPTION * gWater);
        else if (!trace(h.p + h.n * 2e-3, uSunDirection, 1e4, s)) {
            light += uSunColor * facing * gTint * exp(-WATER_ABSORPTION * gWater);
        }
        gWater = water;
    }
    return faceColor(h.id, h.p - vec3(h.cell), h.n).rgb * max(light, vec3(glow * 2.5));
}

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    if (isSky(px)) discard;
    vec3 view = positionAt(px), p = view + uCamera;
    ivec3 cell = ivec3(floor(p - vec3(0.0, 0.03, 0.0)));
    uint v = voxelAt(cell);
    int id = int(v & 0x1fffu);
    if (id == 0 || (int(v >> 13) != WATER && (int(material(id, 6).a) & 64) == 0)) discard;
    if (facingAt(px, view).y < 0.7) discard; // sides of falls, and the surface seen from below

    // World coordinates modulo 256 keep the waves still while the window moves.
    vec2 w = p.xz + vec2(uWrap.xz);
    float calm = 1.0 / (1.0 + length(view) * 0.025);
    vec3 n = normalize(vec3(
        (0.045 * sin(w.x * 1.1 + w.y * 0.7 + uTime) + 0.028 * sin(w.x * 2.7 - w.y * 2.1 + uTime * 1.6)) * calm, 1.0,
        (0.045 * cos(w.y * 1.3 - w.x * 0.5 + uTime) + 0.028 * sin(w.y * 3.3 + w.x * 1.2 - uTime * 1.3)) * calm));
    vec3 eye = normalize(view), rd = reflect(eye, n);
    float fresnel = 0.02 + 0.98 * pow(1.0 - clamp(dot(-eye, n), 0.0, 1.0), 5.0);
    rd.y = max(rd.y, 0.003);
    rd = normalize(rd);
    Hit h;
    vec3 mirrored;
    if (trace(p + vec3(0.0, 0.004, 0.0), rd, uBounce ? 1e4 : 64.0, h)) {
        mirrored = surfaceLight(h);
    } else {
        mirrored = skyPicture(rd) + uSunColor * smoothstep(0.9975, 0.9995, dot(rd, uDisc)) * 5.0;
    }

    // The bottom, seen through as much water as there is, which takes the red first.
    float open = gameLight(p + vec3(0.0, 0.5, 0.0)).g;
    vec3 depths = (uZenith + uHorizon) * vec3(0.02, 0.13, 0.15) * open * open;
    bool floorHit = trace(p - vec3(0.0, 0.01, 0.0), refract(eye, n, 0.75), 16.0, h);
    vec3 through = exp(-WATER_ABSORPTION * 1.9 * gWater);
    vec3 below = depths * (1.0 - exp(-0.35 * gWater));
    if (floorHit) below += surfaceLight(h) * through * 0.6;

    // Plants and animals under water are only in Minecraft's picture, so part of it stays.
    vec4 color = texelFetch(uColor, px, 0);
    vec3 lit = mix(display(below), color.rgb * vec3(0.55, 0.85, 0.85), 0.3);
    lit = mix(lit, display(mirrored), fresnel);
    oColor = vec4(mix(lit, fogPicture(eye), fogAmount(view)), color.a);
}
