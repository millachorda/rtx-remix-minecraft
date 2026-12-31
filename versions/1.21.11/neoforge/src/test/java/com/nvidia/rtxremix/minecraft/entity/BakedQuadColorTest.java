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
import net.neoforged.neoforge.client.model.quad.BakedColors;
import net.neoforged.neoforge.client.model.quad.BakedNormals;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/** Baked vertex colours, which only NeoForge adds to a quad, reach the capture. */
class BakedQuadColorTest {
    /** NeoForge stores a baked colour as ARGB and converts it only when buffering. */
    private static BakedQuad bakedQuad(int bakedArgb) {
        Vector3f origin = new Vector3f();
        return new BakedQuad(origin, origin, origin, origin, 0L, 0L, 0L, 0L, -1, Direction.UP,
                null, true, 0,
                BakedNormals.of(0x007F0000), // +Z face normal
                BakedColors.of(bakedArgb), true);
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
