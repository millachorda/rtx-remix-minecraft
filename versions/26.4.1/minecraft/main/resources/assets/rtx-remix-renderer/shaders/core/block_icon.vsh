#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
// The sprite's tile, and whether the sprite is animated; an icon has no overlay to put here.
layout(location = 3) in ivec2 UV1;
layout(location = 6) in vec3 Normal;

layout(location = 0) out vec4 tint;
layout(location = 1) out vec3 position;
layout(location = 2) out vec3 faceNormal;
layout(location = 3) out vec2 atlasUv;
layout(location = 4) flat out ivec2 tile;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    tint = Color * ColorModulator;
    position = Position;
    faceNormal = Normal;
    atlasUv = UV0;
    tile = UV1;
}
