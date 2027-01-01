// One pass of an edge-aware blur; run with a growing step it covers a wide area cheaply.

uniform sampler2D uLight, uSurface;
uniform ivec2 uLowSize;
uniform int uStep;

out vec4 oLight;

vec3 surfacePosition(ivec2 low, float distance) {
    vec2 px = floor((vec2(low) + 0.5) / vec2(uLowSize) * vec2(uSize)) + 0.5;
    return normalize(unproject(px / vec2(uSize), 0.5)) * distance;
}

void main() {
    ivec2 low = ivec2(gl_FragCoord.xy);
    vec4 center = texelFetch(uLight, low, 0), surface = texelFetch(uSurface, low, 0);
    if (surface.a <= 0.0) { oLight = center; return; }
    vec3 p = surfacePosition(low, surface.a);
    float brightness = dot(center.rgb, vec3(.3, .6, .1));
    // Trust differences more as frames gather, so shadows sharpen once the noise is gone.
    float tolerance = 0.03 + 1.5 * sqrt(brightness + 0.01) / sqrt(center.a);
    vec4 sum = vec4(center.rgb, 1.0);
    for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
        if (x == 0 && y == 0) continue;
        ivec2 q = low + ivec2(x, y) * uStep;
        if (any(lessThan(q, ivec2(0))) || any(greaterThanEqual(q, uLowSize))) continue;
        vec4 s = texelFetch(uSurface, q, 0);
        if (s.a <= 0.0) continue;
        vec3 c = texelFetch(uLight, q, 0).rgb;
        float plane = abs(dot(surface.xyz, surfacePosition(q, s.a) - p));
        float w = (x == 0 || y == 0 ? 0.6 : 0.36) * pow(max(dot(surface.xyz, s.xyz), 0.0), 16.0)
                * exp(-plane / (0.03 + 0.004 * surface.a))
                * exp(-abs(dot(c, vec3(.3, .6, .1)) - brightness) / tolerance);
        sum += vec4(c, 1.0) * w;
    }
    oLight = vec4(sum.rgb / sum.a, center.a);
}
