// Shared by every software ray tracing pass. GLSL 1.50 only, so it runs on the OpenGL 3.2 context
// Minecraft asks for and on macOS: no compute, storage buffers or image access.
// Positions are blocks from the voxel window's corner; "world" below always means that frame.

uniform usampler3D uVoxels;      // kind << 13 | material; air keeps log2 of its empty cube in the kind
uniform sampler3D uGameLight;    // Minecraft's block and sky light, smoothed between blocks
uniform sampler2D uMaterials;    // eight texels per material, 64 materials per row
uniform sampler2D uAtlas;
uniform sampler2D uDepth;        // Minecraft's depth buffer
uniform ivec3 uWrap;             // window corner modulo 256
uniform vec3 uCamera;
uniform mat4 uUnproject;         // clip space to camera-relative world space
uniform vec3 uDepthMode;         // scale and bias from stored depth to clip z; stored value of the sky
uniform ivec2 uSize;             // full resolution
uniform vec3 uSunDirection, uSunColor, uZenith, uHorizon;
uniform float uTime;

const int SIZE = 256;
const int CUBE = 0, CUTOUT = 1, WATER = 2, BOX = 3, OCTANTS = 4, OPEN = 5;
const vec3 WATER_ABSORPTION = vec3(.30, .09, .06);

struct Hit { int id; int kind; float t; vec3 p; vec3 n; ivec3 cell; };

// ---- view ----

vec3 unproject(vec2 uv, float depth) {
    vec4 p = uUnproject * vec4(uv * 2.0 - 1.0, depth * uDepthMode.x + uDepthMode.y, 1.0);
    return p.xyz / p.w;
}

// Camera-relative position of a full resolution pixel.
vec3 positionAt(ivec2 px) {
    px = clamp(px, ivec2(0), uSize - 1);
    return unproject((vec2(px) + 0.5) / vec2(uSize), texelFetch(uDepth, px, 0).r);
}

bool isSky(ivec2 px) {
    return texelFetch(uDepth, px, 0).r == uDepthMode.z;
}

// ---- voxels ----

uint voxelAt(ivec3 cell) {
    if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, ivec3(SIZE)))) return 0x8000u;
    return texelFetch(uVoxels, (cell + uWrap) & (SIZE - 1), 0).r;
}

vec4 material(int id, int row) {
    return texelFetch(uMaterials, ivec2((id & 63) * 8 + row, id >> 6), 0);
}

vec3 unpackCorner(float corner) {
    int p = int(corner);
    return vec3(p & 31, p >> 5 & 31, p >> 10 & 31) / 16.0;
}

// Atlas colour of a block face at a point on it. Sprites are assumed upright on the face.
vec4 faceColor(int id, vec3 local, vec3 n) {
    int face;
    vec2 uv;
    if (abs(n.x) > 0.5) { face = n.x > 0.0 ? 1 : 0; uv = vec2(n.x > 0.0 ? 1.0 - local.z : local.z, 1.0 - local.y); }
    else if (abs(n.y) > 0.5) { face = n.y > 0.0 ? 3 : 2; uv = local.xz; }
    else { face = n.z > 0.0 ? 5 : 4; uv = vec2(n.z > 0.0 ? local.x : 1.0 - local.x, 1.0 - local.y); }
    vec4 sprite = material(id, face), tint = material(id, 6);
    vec2 size = vec2(textureSize(uAtlas, 0));
    vec4 c = texelFetch(uAtlas, ivec2(mix(sprite.xy, sprite.zw, clamp(uv, 0.002, 0.998)) * size), 0);
    if ((int(tint.a) >> face & 1) != 0) c.rgb *= tint.rgb;
    return vec4(pow(c.rgb, vec3(2.2)), c.a);
}

// Minecraft's own block and sky light at a place, 0 to 1 each.
vec2 gameLight(vec3 p) {
    if (any(lessThan(p, vec3(0.0))) || any(greaterThan(p, vec3(SIZE)))) return vec2(0.0, 1.0);
    return texture(uGameLight, (p + vec3(uWrap)) / float(SIZE)).rg;
}

// Light from the open sky after many bounces, which are not traced: as open as Minecraft thinks a
// place is, on its own curve, and close to grey, as light that has bounced around is.
vec3 skyFill(vec3 p, vec3 n) {
    float level = gameLight(p + n * 0.5).g;
    vec3 sky = uZenith + uHorizon;
    return mix(vec3(dot(sky, vec3(.3, .6, .1))), sky, 0.4) * level / (4.0 - 3.0 * level);
}

// Enters an axis-aligned box from outside; false when it is missed or already behind.
bool hitBox(vec3 ro, vec3 inv, vec3 lo, vec3 hi, inout float t, inout vec3 n) {
    vec3 a = (lo - ro) * inv, b = (hi - ro) * inv, near3 = min(a, b), far3 = max(a, b);
    float tn = max(near3.x, max(near3.y, near3.z)), tf = min(far3.x, min(far3.y, far3.z));
    if (tn >= tf || tn < 0.0) return false;
    t = tn;
    n = -sign(inv) * vec3(equal(near3, vec3(tn)));
    if (n.x != 0.0) n.yz = vec2(0.0); else if (n.y != 0.0) n.z = 0.0;
    return true;
}

float gWater;                    // blocks of water the last ray crossed
ivec3 gIgnore = ivec3(-9);       // a cell the next ray passes through

// Walks the window. Open space is crossed in the largest empty aligned cube around each cell.
bool trace(vec3 ro, vec3 rd, float tmax, out Hit h) {
    rd = mix(rd, vec3(1e-6), lessThan(abs(rd), vec3(1e-6)));
    vec3 inv = 1.0 / rd, up = step(0.0, rd);
    vec3 a = -ro * inv, b = (vec3(SIZE) - ro) * inv, lo = min(a, b), hi = max(a, b);
    float t = max(max(lo.x, lo.y), max(lo.z, 0.0)), end = min(min(hi.x, min(hi.y, hi.z)), tmax);
    h = Hit(0, OPEN, tmax, vec3(0), vec3(0), ivec3(0));
    gWater = 0.0;
    if (t >= end) return false;
    vec3 n = t > 0.0 ? -sign(rd) * vec3(equal(lo, vec3(t))) : vec3(0.0, 1.0, 0.0);
    ivec3 c = clamp(ivec3(floor(ro + rd * t)), ivec3(0), ivec3(SIZE - 1)), first = c;
    for (int i = 0; i < 320; i++) {
        uint v = texelFetch(uVoxels, (c + uWrap) & (SIZE - 1), 0).r;
        int id = int(v & 0x1fffu), kind = int(v >> 13), size = 1;
        if (id == 0) {
            size = 1 << kind;
        } else if (kind != OPEN && kind != WATER && c != gIgnore) {
            if (kind == CUBE) { h = Hit(id, kind, t, ro + rd * t, n, c); return true; }
            vec3 base = vec3(c);
            if (kind == CUTOUT) {
                vec3 p = ro + rd * t;
                if (c != first && faceColor(id, p - base, n).a > 0.5) { h = Hit(id, kind, t, p, n, c); return true; }
            } else if (kind == OCTANTS) {
                int mask = int(material(id, 7).z);
                float best = end; vec3 bn = n, tn; float tt;
                for (int o = 0; o < 8; o++) {
                    if ((mask >> o & 1) == 0) continue;
                    vec3 corner = base + vec3(o & 1, o >> 1 & 1, o >> 2 & 1) * 0.5;
                    if (hitBox(ro, inv, corner, corner + 0.5, tt, tn) && tt < best) { best = tt; bn = tn; }
                }
                if (best < end) { h = Hit(id, kind, best, ro + rd * best, bn, c); return true; }
            } else if (c != first) {
                // The box is only an outline, so a ray leaving the block itself must not meet it.
                vec4 m = material(id, 7);
                float tt; vec3 tn;
                if (hitBox(ro, inv, base + unpackCorner(m.z), base + unpackCorner(m.w), tt, tn) && tt < end) {
                    h = Hit(id, kind, tt, ro + rd * tt, tn, c);
                    return true;
                }
            }
        }
        // The empty cube is aligned to its section, and the window's corner is a section corner.
        ivec3 cMin = c & ~(size - 1), cMax = cMin + size - 1;
        vec3 tt = (mix(vec3(cMin), vec3(cMax + 1), up) - ro) * inv;
        float next = min(tt.x, min(tt.y, tt.z));
        if (kind == WATER && id != 0) gWater += min(next, end) - t;
        t = max(next, t);
        if (t >= end) return false;
        c = clamp(ivec3(floor(ro + rd * t)), cMin, cMax);
        // The crossed axis is set exactly, so rounding can never stall the walk.
        if (next == tt.x)      { c.x = rd.x > 0.0 ? cMax.x + 1 : cMin.x - 1; n = vec3(-sign(rd.x), 0.0, 0.0); }
        else if (next == tt.y) { c.y = rd.y > 0.0 ? cMax.y + 1 : cMin.y - 1; n = vec3(0.0, -sign(rd.y), 0.0); }
        else                   { c.z = rd.z > 0.0 ? cMax.z + 1 : cMin.z - 1; n = vec3(0.0, 0.0, -sign(rd.z)); }
        if (any(lessThan(c, ivec3(0))) || any(greaterThanEqual(c, ivec3(SIZE)))) return false;
    }
    return false;
}

// ---- surfaces ----

float depthAt(ivec2 px) {
    return texelFetch(uDepth, clamp(px, ivec2(0), uSize - 1), 0).r;
}

// Step to the neighbour, of the two along an axis, that is on the same surface. Stored depth is
// linear across a flat surface on screen, so the side that continues it straightest is the one.
vec3 slopeAt(ivec2 px, ivec2 axis, int last, vec3 p) {
    float d = depthAt(px), a1 = depthAt(px + axis), b1 = depthAt(px - axis);
    float a = abs(2.0 * a1 - depthAt(px + 2 * axis) - d), b = abs(2.0 * b1 - depthAt(px - 2 * axis) - d);
    int at = axis.x * px.x + axis.y * px.y;
    bool forward = at < 2 || (at < last - 1 && (a < b || (a == b && abs(a1 - d) < abs(b1 - d))));
    return forward ? positionAt(px + axis) - p : p - positionAt(px - axis);
}

// Which way a pixel's surface faces, from its depth neighbours.
vec3 facingAt(ivec2 px, vec3 p) {
    vec3 n = cross(slopeAt(px, ivec2(1, 0), uSize.x - 1, p), slopeAt(px, ivec2(0, 1), uSize.y - 1, p));
    float len = length(n);
    n = len > 0.0 ? n / len : vec3(0.0, 1.0, 0.0);
    return dot(n, p) > 0.0 ? -n : n;
}

// The same, made exact on block faces.
vec3 normalAt(ivec2 px, vec3 p) {
    vec3 n = facingAt(px, p);
    vec3 a = abs(n);
    float m = max(a.x, max(a.y, a.z));
    uint v = voxelAt(ivec3(floor(p + uCamera - n * 0.02)));
    if ((v & 0x1fffu) != 0u && int(v >> 13) == OPEN) return vec3(0.0, 1.0, 0.0); // plants and torches
    if (m > 0.985 || (m > 0.8 && (v & 0x1fffu) != 0u)) n = sign(n) * step(vec3(m), a);
    return normalize(n);
}

vec3 skyLight(vec3 d) {
    if (d.y > 0.0) return mix(uHorizon, uZenith, sqrt(d.y));
    return (uHorizon + uSunColor * max(uSunDirection.y, 0.0)) * 0.3; // unseen ground, lit like the rest
}
