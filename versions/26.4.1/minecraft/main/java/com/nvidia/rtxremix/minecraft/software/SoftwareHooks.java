/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Turns this Minecraft version's world render into the software renderer's three steps. */
public final class SoftwareHooks {
    private static final SoftwareFrame FRAME = new SoftwareFrame();
    /** The world's projection with view bobbing, which only {@code GameRenderer.renderLevel} knows. */
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static ClientLevel lastLevel;

    private SoftwareHooks() {
    }

    public static void setProjection(Matrix4f projection) {
        PROJECTION.set(projection);
    }

    public static void beforeSolid() {
        if (SoftwareMode.isActive()) {
            describe();
            SoftwareMode.begin(FRAME);
        }
    }

    public static void afterSolid() {
        if (SoftwareMode.isActive()) {
            SoftwareMode.light(FRAME);
        }
    }

    /** Not reached with improved transparency, which blends water later, in targets of its own. */
    public static void afterWater() {
        if (SoftwareMode.isActive()) {
            SoftwareMode.reflect(FRAME);
        }
    }

    private static int glName(GpuTexture texture) {
        return ((GlTexture) texture).glId();
    }

    private static void describe() {
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level != lastLevel) {
            lastLevel = level;
            SoftwareMode.reset(false);
        }
        GameRenderState state = client.gameRenderer.gameRenderState();
        CameraRenderState camera = state.levelRenderState.cameraRenderState;
        SoftwareFrame frame = FRAME;
        RenderTarget target = client.gameRenderer.mainRenderTarget();
        frame.colorTexture = glName(target.getColorTexture());
        frame.depthTexture = glName(target.getDepthTexture());
        frame.width = target.width;
        frame.height = target.height;
        frame.atlasTexture = glName(client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).textureView().texture());
        frame.lightMapTexture = glName(client.gameRenderer.lightmap().texture());
        new Matrix4f(PROJECTION).mul(camera.viewRotationMatrix).get(frame.viewProjection);
        // Minecraft 26 clears depth to 0 and draws nearer as greater.
        frame.clearDepth = 0;
        frame.zeroToOneDepth = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne();

        frame.cameraX = camera.pos.x;
        frame.cameraY = camera.pos.y;
        frame.cameraZ = camera.pos.z;
        frame.cameraInWater = camera.fogType == FogType.WATER;

        FogData fog = camera.fogData;
        copy(fog.color, frame.fogColor);
        frame.fogRange[0] = fog.environmentalStart;
        frame.fogRange[1] = fog.environmentalEnd;
        frame.fogRange[2] = fog.renderDistanceStart;
        frame.fogRange[3] = fog.renderDistanceEnd;
        CardinalLighting shade = level.cardinalLighting();
        frame.faceShade[0] = shade.down();
        frame.faceShade[1] = shade.up();
        frame.faceShade[2] = shade.north();
        frame.faceShade[3] = shade.west();

        SkyRenderState sky = state.levelRenderState.skyRenderState;
        frame.hasSkyLight = level.dimensionType().hasSkyLight() && sky.skybox == DimensionType.Skybox.OVERWORLD;
        frame.sunAngle = sky.sunAngle;
        frame.moonBrightness = Math.abs(sky.moonPhase.index() - 4) / 4f;
        frame.rain = 1 - sky.rainBrightness;
        for (int i = 0; i < 3; i++) {
            frame.skyColor[i] = sky.skyColor == null ? frame.fogColor[i] : sky.skyColor.get(i);
        }
        frame.nightVision = state.lightmapRenderState.nightVisionEffectIntensity;
        frame.brightness = state.lightmapRenderState.brightness;
        collectEntities(client, level, frame, state.levelRenderState.worldPartialTicks);
        frame.focused = client.isWindowActive();
        frame.timeSeconds = (state.levelRenderState.gameTime % 24000L + state.levelRenderState.worldPartialTicks) / 20;
    }

    private static void copy(Vector4f from, float[] to) {
        to[0] = from.x;
        to[1] = from.y;
        to[2] = from.z;
        to[3] = from.w;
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
}
