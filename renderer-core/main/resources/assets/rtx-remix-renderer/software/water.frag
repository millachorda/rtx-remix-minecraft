// Mirrors the voxel world in water that Minecraft has already drawn and blended.

uniform sampler2D uColor;
uniform vec3 uAmbient;

out vec4 oColor;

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
    float calm = 1.0 / (1.0 + length(view) * 0.03);
    vec3 n = normalize(vec3(
        (0.020 * sin(w.x * 2.1 + w.y * 1.3 + uTime) + 0.012 * sin(w.x * 4.7 - w.y * 3.1 + uTime * 1.7)) * calm, 1.0,
        (0.020 * cos(w.y * 2.4 - w.x * 0.9 + uTime) + 0.012 * sin(w.y * 5.3 + w.x * 2.2 - uTime * 1.3)) * calm));
    vec3 rd = normalize(view);
    float fresnel = 0.02 + 0.98 * pow(1.0 - clamp(dot(-rd, n), 0.0, 1.0), 5.0);
    rd = reflect(rd, n);
    rd.y = max(rd.y, 0.003);
    rd = normalize(rd);
    vec3 from = p + vec3(0.0, 0.004, 0.0), mirrored;
    Hit h;
    if (trace(from, rd, 1e4, h)) {
        vec3 light = skyFill(h.p, h.n) * (0.38 + 0.12 * h.n.y) + uAmbient;
        float facing = dot(h.n, uSunDirection);
        vec4 glow = material(h.id, 7);
        vec3 albedo = faceColor(h.id, h.p - vec3(h.cell), h.n).rgb;
        Hit s;
        if (facing > 0.0 && uSunColor.g > 0.0 && !trace(h.p + h.n * 2e-3, uSunDirection, 1e4, s)) light += uSunColor * facing;
        mirrored = albedo * max(light, vec3(glow.x * 1.6));
    } else {
        mirrored = skyLight(rd) * 1.7 + uSunColor * smoothstep(0.9985, 0.9995, dot(rd, uSunDirection)) * 4.0;
    }
    mirrored = pow(min(mirrored, vec3(1.0)), vec3(1.0 / 2.2));
    vec4 color = texelFetch(uColor, px, 0);
    oColor = vec4(mix(color.rgb, mirrored, fresnel), color.a);
}
