/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.particle;

import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;
import com.nvidia.rtxremix.minecraft.mixin.BillboardParticleAccessor;
import com.nvidia.rtxremix.minecraft.mixin.ParticleAccessor;
import com.nvidia.rtxremix.minecraft.mixin.ParticleGroupAccessor;
import com.nvidia.rtxremix.minecraft.mixin.ParticleManagerAccessor;
import com.nvidia.rtxremix.minecraft.mixin.SpriteBillboardParticleAccessor;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import com.nvidia.rtxremix.minecraft.texture.MinecraftParticleAtlasManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import java.util.Map;
import java.util.Queue;

/** Reads Minecraft particle state into the canonical particle pipeline. */
public final class MinecraftParticleCapture {
    private final RemixRenderer renderer;
    private final MinecraftParticleAtlasManager atlasManager;
    private final RemixParticleRenderer particles;

    public MinecraftParticleCapture(
            RemixRenderer renderer,
            MinecraftParticleAtlasManager atlasManager,
            RemixParticleRenderer particles) {
        this.renderer = renderer;
        this.atlasManager = atlasManager;
        this.particles = particles;
    }

    public RemixParticleRenderer.PreparedFrame prepare(float tickDelta) {
        // ParticleGroup and TextureAtlas.Location don't exist in NeoForge 21.1.265 / MC 26.3;
        // particle capture is stubbed out until the API surface is confirmed.
        long frame = particles.beginPreparation();
        return particles.finishPreparation(frame);
    }
}
