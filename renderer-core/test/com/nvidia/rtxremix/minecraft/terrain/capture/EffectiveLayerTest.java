/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.nvidia.rtxremix.core.terrain.TerrainTexturePolicy;
import org.junit.jupiter.api.Test;

class EffectiveLayerTest {
    private static TerrainTexturePolicy.SpriteFacts sprite(boolean nearlyCutout) {
        return new TerrainTexturePolicy.SpriteFacts() {
            @Override
            public boolean hasTransparency() {
                return true;
            }

            @Override
            public boolean hasSss() {
                return false;
            }

            @Override
            public boolean hasTransparency(float minU, float minV, float maxU, float maxV) {
                return true;
            }

            @Override
            public boolean isNearlyCutout() {
                return nearlyCutout;
            }
        };
    }

    @Test
    void aFlowerWithStrayHalfTransparentTexelsIsCutOut() {
        assertEquals("cutout", DirectQuadWriter.effectiveLayer("translucent", sprite(true)));
    }

    @Test
    void glassAndUnknownTexturesStayAsTheyAre() {
        assertEquals("translucent", DirectQuadWriter.effectiveLayer("translucent", sprite(false)));
        assertEquals("translucent", DirectQuadWriter.effectiveLayer("translucent", null));
        assertEquals("glass", DirectQuadWriter.effectiveLayer("glass", sprite(true)));
        assertEquals("solid", DirectQuadWriter.effectiveLayer("solid", sprite(true)));
    }
}
