/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Turns this Minecraft version's world render into the software renderer's three steps. */
public final class SoftwareHooks {
    private static final SoftwareFrame FRAME = new SoftwareFrame();
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static ClientLevel lastLevel;

    private SoftwareHooks() {
    }

    /** Keeps the world's projection with view bobbing, which only {@code GameRenderer} knows. */
    public static void setProjection(Matrix4f projection) {
        PROJECTION.set(projection);
    }

    /** Before a group of terrain layers is drawn. */
    public static void beforeGroup(ChunkSectionLayerGroup group) {
        if (!SoftwareMode.isActive()) {
            return;
        }
        if (group == ChunkSectionLayerGroup.OPAQUE) {
            describe();
            SoftwareMode.begin(FRAME);
        } else if (group == ChunkSectionLayerGroup.TRANSLUCENT) {
            SoftwareMode.light(FRAME);
        }
    }

    /** After a group of terrain layers is drawn. Fabulous graphics keep water in a target of its own. */
    public static void afterGroup(ChunkSectionLayerGroup group) {
        if (group == ChunkSectionLayerGroup.TRANSLUCENT && SoftwareMode.isActive() && !fabulous()) {
            SoftwareMode.reflect(FRAME);
        }
    }

    private static void describe() {
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level != lastLevel) {
            lastLevel = level;
            SoftwareMode.reset(false);
        }
        float partial = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        SoftwareFrame frame = FRAME;
        RenderTarget target = client.gameRenderer.mainRenderTarget();
        frame.colorTexture = glName(target.getColorTexture());
        frame.depthTexture = glName(target.getDepthTexture());
        frame.width = target.width;
        frame.height = target.height;
        frame.atlasTexture = glName(client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTexture());
        frame.lightMapTexture = glName(client.gameRenderer.lightmap().texture());
        LevelRenderState state = client.gameRenderer.gameRenderState().levelRenderState;
        new Matrix4f(PROJECTION).mul(state.cameraRenderState.viewRotationMatrix).get(frame.viewProjection);
        frame.zeroToOneDepth = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();
        // This version clears depth to 0 and draws nearer as greater.
        frame.clearDepth = 0;
        Vec3 position = state.cameraRenderState.pos;
        frame.cameraX = position.x;
        frame.cameraY = position.y;
        frame.cameraZ = position.z;
        frame.cameraInWater = state.cameraRenderState.fogType == FogType.WATER;

        FogData fog = state.cameraRenderState.fogData;
        frame.fogColor[0] = fog.color.x;
        frame.fogColor[1] = fog.color.y;
        frame.fogColor[2] = fog.color.z;
        frame.fogColor[3] = fog.color.w;
        frame.fogRange[0] = fog.environmentalStart;
        frame.fogRange[1] = fog.environmentalEnd;
        frame.fogRange[2] = fog.renderDistanceStart;
        frame.fogRange[3] = fog.renderDistanceEnd;
        CardinalLighting shade = level.cardinalLighting();
        frame.faceShade[0] = shade.down();
        frame.faceShade[1] = shade.up();
        frame.faceShade[2] = shade.north();
        frame.faceShade[3] = shade.west();

        SkyRenderState sky = state.skyRenderState;
        frame.sunAngle = sky.sunAngle;
        frame.moonBrightness = Math.abs(sky.moonPhase.index() - 4) / 4f;
        frame.rain = level.getRainLevel(partial);
        frame.hasSkyLight = level.dimensionType().hasSkyLight() && sky.skybox == DimensionType.Skybox.OVERWORLD;
        unpack(sky.skyColor, frame.skyColor);
        frame.nightVision = client.player != null && client.player.hasEffect(MobEffects.NIGHT_VISION)
                ? GameRenderer.nightVisionScale(client.player, partial) : 0;
        frame.brightness = client.options.gamma().get().floatValue();
        collectEntities(client, level, frame, partial);
        frame.focused = client.isWindowActive();
        frame.timeSeconds = (level.getGameTime() % 24000L + partial) / 20;
    }

    /** Entities near enough for their shadow to be noticed, the player's own included. */
    private static void collectEntities(Minecraft client, ClientLevel level, SoftwareFrame frame, float partial) {
        frame.entityCount = 0;
        for (Entity entity : level.entitiesForRendering()) {
            if (entity.isInvisible() || entity.isSpectator()) {
                continue;
            }
            Vec3 at = entity.getPosition(partial);
            double x = at.x - frame.cameraX;
            double y = at.y - frame.cameraY;
            double z = at.z - frame.cameraZ;
            if (x * x + y * y + z * z < 48 * 48) {
                boolean moving = entity.getPosition(0).distanceToSqr(entity.getPosition(1)) > 1e-6;
                frame.addEntity(at.x, at.y, at.z, entity.getBbWidth(), entity.getBbHeight(), moving);
            }
        }
    }

    private static void unpack(int argb, float[] rgb) {
        rgb[0] = (argb >> 16 & 255) / 255f;
        rgb[1] = (argb >> 8 & 255) / 255f;
        rgb[2] = (argb & 255) / 255f;
    }

    private static int glName(GpuTexture texture) {
        return ((GlTexture) texture).glId();
    }

    private static boolean fabulous() {
        return Minecraft.getInstance().gameRenderer.gameRenderState().useShaderTransparency();
    }
}
