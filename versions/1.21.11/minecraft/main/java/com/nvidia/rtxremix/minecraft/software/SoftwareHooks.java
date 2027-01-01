/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.state.SkyRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.Direction;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector4f;

/** Turns this Minecraft version's world render into the software renderer's three steps. */
public final class SoftwareHooks {
    private static final SoftwareFrame FRAME = new SoftwareFrame();
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static final float[] FOG = new float[8];
    private static ClientLevel lastLevel;

    private SoftwareHooks() {
    }

    /** Keeps the world's projection with view bobbing, which only {@code GameRenderer} knows. */
    public static void setProjection(Matrix4f projection) {
        PROJECTION.set(projection);
    }

    /** Keeps the fog last sent to the shaders, which Minecraft does not store. */
    public static void setFog(Vector4f color, float start, float end, float farStart, float farEnd) {
        FOG[0] = color.x;
        FOG[1] = color.y;
        FOG[2] = color.z;
        FOG[3] = color.w;
        FOG[4] = start;
        FOG[5] = end;
        FOG[6] = farStart;
        FOG[7] = farEnd;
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
        if (group == ChunkSectionLayerGroup.TRANSLUCENT && SoftwareMode.isActive() && !Minecraft.useShaderTransparency()) {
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
        RenderTarget target = client.getMainRenderTarget();
        frame.colorTexture = glName(target.getColorTexture());
        frame.depthTexture = glName(target.getDepthTexture());
        frame.width = target.width;
        frame.height = target.height;
        frame.atlasTexture = glName(client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTexture());
        frame.lightMapTexture = glName(client.gameRenderer.lightTexture().getTextureView().texture());
        Camera camera = client.gameRenderer.getMainCamera();
        new Matrix4f(PROJECTION).rotate(camera.rotation().conjugate(new Quaternionf())).get(frame.viewProjection);
        Vec3 position = camera.position();
        frame.cameraX = position.x;
        frame.cameraY = position.y;
        frame.cameraZ = position.z;
        frame.cameraInWater = camera.getFluidInCamera() == FogType.WATER;

        System.arraycopy(FOG, 0, frame.fogColor, 0, 4);
        System.arraycopy(FOG, 4, frame.fogRange, 0, 4);
        frame.faceShade[0] = level.getShade(Direction.DOWN, true);
        frame.faceShade[1] = level.getShade(Direction.UP, true);
        frame.faceShade[2] = level.getShade(Direction.NORTH, true);
        frame.faceShade[3] = level.getShade(Direction.WEST, true);

        SkyRenderState sky = client.gameRenderer.getLevelRenderState().skyRenderState;
        frame.sunAngle = sky.sunAngle;
        frame.moonBrightness = Math.abs(sky.moonPhase.index() - 4) / 4f;
        frame.rain = level.getRainLevel(partial);
        frame.hasSkyLight = level.dimensionType().hasSkyLight() && sky.skybox == DimensionType.Skybox.OVERWORLD;
        unpack(sky.skyColor, frame.skyColor);
        frame.nightVision = client.player != null && client.player.hasEffect(MobEffects.NIGHT_VISION)
                ? GameRenderer.getNightVisionScale(client.player, partial) : 0;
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
}
