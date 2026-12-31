/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.util.ARGB;
import org.junit.jupiter.api.Test;

/** Baked vertex colours, which only NeoForge adds to a quad, reach the capture. */
class BakedQuadColorTest {
    /** A baked colour sits in the vertex data as ABGR, red in the lowest byte. */
    private static BakedQuad bakedQuad(int bakedArgb) {
        int[] vertices = new int[32];
        for (int v = 0; v < 4; v++) {
            vertices[v * 8 + 3] = ARGB.toABGR(bakedArgb);
            vertices[v * 8 + 7] = 0x007F0000; // +Z face normal
        }
        return new BakedQuad(vertices, -1, Direction.UP, null, true, 0);
    }

    @Test
    void bakedQuadColorizeMultipliesMatchingChannels() {
        EntityRenderContext.get().begin(true);
        RemixCapturingConsumer consumer = new RemixCapturingConsumer(null, true);

        // Base vertex colour r=0x80 g=0x40 b=0x20, tinted with blue at half strength.
        consumer.putBulkData(new PoseStack().last(), bakedQuad(0xFF804020),
                1.0f, 1.0f, 0x80 / 255.0f, 1.0f, 0, OverlayTexture.NO_OVERLAY);

        assertEquals(0xFF804010, consumer.getColors()[0]);
    }
}
