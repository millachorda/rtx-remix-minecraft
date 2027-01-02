#version 150

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;

in vec3 Position;
in vec4 Color;
in vec2 UV0;
// The sprite's tile, and whether the sprite is animated; an icon has no overlay to put here.
in ivec2 UV1;
in vec3 Normal;

out vec4 tint;
out vec3 position;
out vec3 faceNormal;
out vec2 atlasUv;
flat out ivec2 tile;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    tint = Color * ColorModulator;
    // Minecraft flips the positions of GUI items but not their normals.
    position = Position * vec3(1.0, -1.0, 1.0);
    faceNormal = Normal;
    atlasUv = UV0;
    tile = UV1;
}
