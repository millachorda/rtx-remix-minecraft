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
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;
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

    /**
     * Captures particles on the particle worker, relative to the render origin the render
     * thread read before dispatching the work.
     */
    public RemixParticleRenderer.PreparedFrame prepare(
            float tickDelta, double originX, double originY, double originZ) {
        long frame = particles.beginPreparation(originX, originY, originZ);
        Minecraft client = Minecraft.getInstance();
        if (client.particleEngine == null) {
            return particles.finishPreparation(frame);
        }

        ParticleManagerAccessor manager =
                (ParticleManagerAccessor) client.particleEngine;
        Map<ParticleRenderType, ParticleGroup<?>> particleMap =
                manager.getParticles();
        if (particleMap == null || particleMap.isEmpty()) {
            return particles.finishPreparation(frame);
        }

        BlockTextureManager blockTextures = renderer.getTextureManager();
        var cameraRotation = client.gameRenderer.getMainCamera().rotation();
        ParticleQuadWriter.Basis billboardBasis =
                ParticleQuadWriter.basisFromCamera(
                        cameraRotation.x,
                        cameraRotation.y,
                        cameraRotation.z,
                        cameraRotation.w);

        // Quad particles no longer sit in one queue per texture sheet: a group
        // holds them all and each particle names its atlas through its layer.
        // Block-atlas particles take the cutout terrain material the terrain
        // sheet used; particle-atlas particles take the particle atlas; item-atlas
        // particles, the crumbs an item breaks into, take the item atlas mirror
        // and shade like block crumbs. Each bucket is resolved at most once per frame.
        RemixParticleRenderer.CaptureBucket terrainBucket = null;
        RemixParticleRenderer.CaptureBucket particleBucket = null;
        RemixParticleRenderer.CaptureBucket itemBucket = null;
        boolean terrainResolved = false;
        boolean particleResolved = false;
        boolean itemResolved = false;

        for (Map.Entry<ParticleRenderType, ParticleGroup<?>> entry
                : particleMap.entrySet()) {
            ParticleRenderType groupType = entry.getKey();
            ParticleGroup<?> group = entry.getValue();
            if (group == null || group.isEmpty()) continue;
            // Item pickup and elder guardian groups draw their own geometry,
            // as the custom sheet did, and no-render particles draw nothing.
            if (groupType == ParticleRenderType.NO_RENDER
                    || groupType == ParticleRenderType.ITEM_PICKUP
                    || groupType == ParticleRenderType.ELDER_GUARDIANS) {
                continue;
            }

            Queue<? extends Particle> queue =
                    ((ParticleGroupAccessor) group).getParticles();
            for (Particle particle : queue) {
                if (!(particle instanceof SingleQuadParticle)) continue;
                ParticleAccessor state = (ParticleAccessor) particle;
                if (state.getDead()) continue;

                BillboardParticleAccessor billboard =
                        (BillboardParticleAccessor) particle;
                SingleQuadParticle.Layer layer = billboard.invokeGetLayer();
                if (layer == null) continue;
                Identifier atlas = layer.textureAtlasLocation();
                RemixParticleRenderer.CaptureBucket captureBucket;
                if (TextureAtlas.LOCATION_BLOCKS.equals(atlas)) {
                    if (!terrainResolved) {
                        terrainResolved = true;
                        RemixMaterial material = blockTextures != null
                                ? blockTextures.getAtlasMaterial(
                                        BlockTextureManager.L_CUTOUT)
                                : null;
                        terrainBucket = material != null && material.isAlive()
                                ? particles.captureBucket(material, true)
                                : null;
                    }
                    captureBucket = terrainBucket;
                } else if (TextureAtlas.LOCATION_PARTICLES.equals(atlas)) {
                    if (!particleResolved) {
                        particleResolved = true;
                        RemixMaterial material = atlasManager.getMaterial();
                        particleBucket = material != null && material.isAlive()
                                ? particles.captureBucket(material, false)
                                : null;
                    }
                    captureBucket = particleBucket;
                } else if (TextureAtlas.LOCATION_ITEMS.equals(atlas)) {
                    if (!itemResolved) {
                        itemResolved = true;
                        RemixMaterial material = atlasManager.getItemAtlasMaterial();
                        itemBucket = material != null && material.isAlive()
                                ? particles.captureBucket(material, true)
                                : null;
                    }
                    captureBucket = itemBucket;
                } else {
                    // No Remix material mirrors any other atlas, so these UVs
                    // would have nothing to sample.
                    continue;
                }
                if (captureBucket == null) continue;

                TextureAtlasSprite sprite =
                        ((SpriteBillboardParticleAccessor) particle).getSprite();
                if (sprite == null) continue;
                float spriteMinU = sprite.getU0();
                float spriteMinV = sprite.getV0();
                float spriteMaxU = sprite.getU1();
                float spriteMaxV = sprite.getV1();
                int boundsMin = HardcodedVertex.packHalf2x16(
                        Math.min(spriteMinU, spriteMaxU),
                        Math.min(spriteMinV, spriteMaxV));
                int boundsMax = HardcodedVertex.packHalf2x16(
                        Math.max(spriteMinU, spriteMaxU),
                        Math.max(spriteMinV, spriteMaxV));

                int color = ParticleTint.isSoot(particle)
                        ? ParticleQuadWriter.packColor(
                                ParticleTint.SOOT_GREY,
                                ParticleTint.SOOT_GREY,
                                ParticleTint.SOOT_GREY,
                                billboard.getAlpha())
                        : ParticleQuadWriter.packColor(
                                billboard.getRed(),
                                billboard.getGreen(),
                                billboard.getBlue(),
                                billboard.getAlpha());
                particles.capture(
                        frame,
                        captureBucket,
                        (RemixParticleStateAccess) particle,
                        state.getPrevPosX(),
                        state.getPrevPosY(),
                        state.getPrevPosZ(),
                        state.getX(),
                        state.getY(),
                        state.getZ(),
                        billboard.getPrevAngle(),
                        billboard.getAngle(),
                        billboard.getScale(),
                        tickDelta,
                        billboardBasis,
                        billboard.invokeGetMinU(),
                        billboard.invokeGetMinV(),
                        billboard.invokeGetMaxU(),
                        billboard.invokeGetMaxV(),
                        color,
                        boundsMin,
                        boundsMax);
            }
        }
        return particles.finishPreparation(frame);
    }
}
