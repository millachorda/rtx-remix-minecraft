/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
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
        return new BakedQuad(origin, origin, origin, origin, 0L, 0L, 0L, 0L, Direction.UP,
                new BakedQuad.MaterialInfo(null, null, null, null, null, -1, null, 0),
                BakedNormals.of(0x007F0000), // +Z face normal
                BakedColors.of(bakedArgb));
    }

    private static QuadInstance tint(int argb) {
        QuadInstance instance = new QuadInstance();
        instance.setColor(argb);
        instance.setLightCoords(0);
        instance.setOverlayCoords(OverlayTexture.NO_OVERLAY);
        return instance;
    }

    @Test
    void bakedQuadColorizeMultipliesMatchingChannels() {
        EntityRenderContext.get().begin(true);
        RemixCapturingConsumer consumer = new RemixCapturingConsumer(null, true);

        // Base vertex colour r=0x80 g=0x40 b=0x20, tinted with blue at half strength.
        consumer.putBakedQuad(new PoseStack().last(), bakedQuad(0xFF804020), tint(0xFFFFFF80));

        assertEquals(0xFF804010, consumer.getColors()[0]);
    }
}
