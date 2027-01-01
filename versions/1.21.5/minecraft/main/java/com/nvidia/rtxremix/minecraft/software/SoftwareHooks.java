/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogParameters;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.Direction;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Turns this Minecraft version's world render into the software renderer's three steps. */
public final class SoftwareHooks {
    private static final SoftwareFrame FRAME = new SoftwareFrame();
    private static ClientLevel lastLevel;

    private SoftwareHooks() {
    }

    /** Before a terrain layer is drawn. */
    public static void beforeLayer(RenderType layer, Matrix4f view, Matrix4f projection) {
        if (!SoftwareMode.isActive()) {
            return;
        }
        if (layer == RenderType.solid()) {
            describe(view, projection);
            SoftwareMode.begin(FRAME);
        } else if (layer == RenderType.translucent()) {
            SoftwareMode.light(FRAME);
        }
    }

    /** After a terrain layer is drawn. Fabulous graphics keep water in a target of its own. */
    public static void afterLayer(RenderType layer) {
        if (layer == RenderType.translucent() && SoftwareMode.isActive() && !Minecraft.useShaderTransparency()) {
            SoftwareMode.reflect(FRAME);
        }
    }

    private static void describe(Matrix4f view, Matrix4f projection) {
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
        frame.lightMapTexture = glName(client.gameRenderer.lightTexture().getTarget());
        new Matrix4f(projection).mul(view).get(frame.viewProjection);

        Camera camera = client.gameRenderer.getMainCamera();
        Vec3 position = camera.getPosition();
        frame.cameraX = position.x;
        frame.cameraY = position.y;
        frame.cameraZ = position.z;
        frame.cameraInWater = camera.getFluidInCamera() == FogType.WATER;

        FogParameters fog = RenderSystem.getShaderFog();
        frame.fogColor[0] = fog.red();
        frame.fogColor[1] = fog.green();
        frame.fogColor[2] = fog.blue();
        frame.fogColor[3] = fog.alpha();
        int range = fog.shape() == FogShape.CYLINDER ? 2 : 0;
        frame.fogRange[range] = fog.start();
        frame.fogRange[range + 1] = fog.end();
        frame.fogRange[2 - range] = 1e9f;
        frame.fogRange[3 - range] = 2e9f;
        frame.faceShade[0] = level.getShade(Direction.DOWN, true);
        frame.faceShade[1] = level.getShade(Direction.UP, true);
        frame.faceShade[2] = level.getShade(Direction.NORTH, true);
        frame.faceShade[3] = level.getShade(Direction.WEST, true);

        frame.sunAngle = level.getSunAngle(partial);
        frame.moonBrightness = level.getMoonBrightness();
        frame.rain = level.getRainLevel(partial);
        frame.hasSkyLight = level.dimensionType().hasSkyLight();
        unpack(level.getSkyColor(position, partial), frame.skyColor);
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
