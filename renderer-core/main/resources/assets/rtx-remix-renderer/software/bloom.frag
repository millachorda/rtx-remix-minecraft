// The glow around lamps, lava and the sun, in a small picture of fixed height. First it gathers what
// shines, then it is blurred along one axis at a time.

uniform sampler2D uColor, uSource;
uniform ivec2 uGlowSize;
uniform vec2 uAxis;              // one blur step in texels; zero gathers

out vec4 oLight;

vec3 shining(ivec2 px) {
    vec4 color = texelFetch(uColor, px, 0);
    if (isSky(px)) {
        vec3 d = normalize(unproject((vec2(px) + 0.5) / vec2(uSize), 0.5));
        return uGlow * 1.5 * smoothstep(0.9975, 0.9990, dot(d, uDisc)) * uSkyShare;
    }
    vec3 p = positionAt(px);
    int id = int(voxelAt(ivec3(floor(p + uCamera + normalize(p) * 0.03))) & 0x1fffu);
    if (id == 0) return vec3(0.0);
    float glow = material(id, 7).x;
    if (glow <= 0.0) return vec3(0.0);
    float bright = smoothstep(0.35, 0.8, max(color.r, max(color.g, color.b)));
    float much = (int(material(id, 6).a) & 128) != 0 ? 0.9 : 3.0; // lava comes in large sheets
    return pow(color.rgb, vec3(2.2)) * bright * glow * glow * much * (1.0 - fogAmount(p));
}

void main() {
    vec2 at = gl_FragCoord.xy;
    vec3 sum = vec3(0.0);
    if (uAxis == vec2(0.0)) {
        // Nine places per texel, so that a far torch does not blink.
        for (int i = 0; i < 9; i++) {
            vec2 o = (vec2(i % 3, i / 3) - 1.0) / 3.0;
            sum += shining(clamp(ivec2((at + o) / vec2(uGlowSize) * vec2(uSize)), ivec2(0), uSize - 1)) / 9.0;
        }
    } else {
        float weights = 0.0;
        for (int i = -6; i <= 6; i++) {
            float w = exp(-float(i * i) / 12.0);
            sum += texture(uSource, (at + uAxis * float(i)) / vec2(uGlowSize)).rgb * w;
            weights += w;
        }
        sum /= weights;
    }
    oLight = vec4(sum, 1.0);
}
