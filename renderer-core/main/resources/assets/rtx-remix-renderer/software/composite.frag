// Lights Minecraft's picture, which was drawn with a white light map, at full resolution.

uniform sampler2D uColor, uLight, uSurface;
uniform ivec2 uLowSize;
uniform vec4 uFogColor, uFogRange;  // sphere start and end, cylinder start and end
uniform vec4 uFaceShade;            // Minecraft's own darkening of down, up, z and x faces

out vec4 oColor;

float fogAmount(vec3 p) {
    float sphere = length(p), cylinder = max(length(p.xz), abs(p.y));
    float a = clamp((sphere - uFogRange.x) / max(uFogRange.y - uFogRange.x, 1e-3), 0.0, 1.0);
    float b = clamp((cylinder - uFogRange.z) / max(uFogRange.w - uFogRange.z, 1e-3), 0.0, 1.0);
    return max(a, b) * uFogColor.a;
}

vec3 lightAt(ivec2 px, vec3 p, vec3 n) {
    vec2 at = (vec2(px) + 0.5) / vec2(uSize) * vec2(uLowSize) - 0.5;
    ivec2 base = ivec2(floor(at));
    vec2 f = at - vec2(base);
    vec4 sum = vec4(0);
    float distance = length(p);
    for (int i = 0; i < 4; i++) {
        ivec2 o = ivec2(i & 1, i >> 1), q = clamp(base + o, ivec2(0), uLowSize - 1);
        vec4 s = texelFetch(uSurface, q, 0);
        if (s.a <= 0.0) continue;
        vec2 center = (floor((vec2(q) + 0.5) / vec2(uLowSize) * vec2(uSize)) + 0.5) / vec2(uSize);
        float plane = abs(dot(n, normalize(unproject(center, 0.5)) * s.a - p));
        float w = (o.x == 0 ? 1.0 - f.x : f.x) * (o.y == 0 ? 1.0 - f.y : f.y) + 0.02;
        w *= exp(-plane / (0.02 + 0.003 * distance)) * pow(max(dot(n, s.xyz), 0.0), 8.0) + 1e-4;
        sum += vec4(texelFetch(uLight, q, 0).rgb, 1.0) * w;
    }
    return sum.a > 0.0 ? sum.rgb / sum.a : uHorizon;
}

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    if (isSky(px)) discard;
    vec4 color = texelFetch(uColor, px, 0);
    vec3 p = positionAt(px), n = normalAt(px, p);
    float fog = fogAmount(p);
    // Fog was mixed in while drawing; take it out, light the surface and put it back.
    vec3 surface = clamp((color.rgb - uFogColor.rgb * fog) / max(1.0 - fog, 0.05), 0.0, 1.0);
    uint v = voxelAt(ivec3(floor(p + uCamera - n * 0.02)));
    int id = int(v & 0x1fffu);
    vec3 light = lightAt(px, p, n);
    if (id != 0) {
        vec3 a = abs(n);
        if (int(v >> 13) != OPEN && max(a.x, max(a.y, a.z)) > 0.99)
            surface = min(surface / (a.y > 0.5 ? (n.y > 0.0 ? uFaceShade.y : uFaceShade.x) : a.z > 0.5 ? uFaceShade.z : uFaceShade.w), 1.0);
        float glow = material(id, 7).x;
        // Only the bright part of a lamp's or torch's texture shines.
        if (glow > 0.0) light = max(light, vec3(1.25 * glow * smoothstep(0.2, 0.6, max(surface.r, max(surface.g, surface.b)))));
    }
    vec3 lit = pow(surface, vec3(2.2)) * light;
    float peak = max(lit.r, max(lit.g, lit.b));
    if (peak > 0.7) lit *= (0.7 + 0.3 * (1.0 - exp((0.7 - peak) / 0.6))) / peak; // soft shoulder, same hue
    lit = pow(lit, vec3(1.0 / 2.2));
    float grain = fract(52.9829189 * fract(dot(vec2(px), vec2(0.06711056, 0.00583715)))) - 0.5;
    oColor = vec4(mix(lit, uFogColor.rgb, fog) + grain / 255.0, color.a);
}
