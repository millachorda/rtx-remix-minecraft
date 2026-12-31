// SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
// SPDX-License-Identifier: Apache-2.0

#version 150

uniform sampler2D RemixDepth;

in vec2 texCoord;

void main() {
    gl_FragDepth = texture(RemixDepth, vec2(texCoord.x, 1.0 - texCoord.y)).r;
}
