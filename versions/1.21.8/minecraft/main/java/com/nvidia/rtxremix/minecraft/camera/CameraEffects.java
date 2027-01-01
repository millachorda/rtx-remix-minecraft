/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.camera;

import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.minecraft.light.LavaGlow;
import com.nvidia.rtxremix.minecraft.logic.ConfLayerDriver;
import com.nvidia.rtxremix.minecraft.logic.SunGlare;
import com.nvidia.rtxremix.minecraft.sky.SkyLightState;
import com.nvidia.rtxremix.minecraft.terrain.ChunkManager;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Reads what the camera is in and looks at: lava, the sun's glare, and the weather's wind. */
public final class CameraEffects {
    /** How far a glare ray looks for a block between the camera and the sun. */
    private static final double SUN_RAY_BLOCKS = 128.0;

    private final SunGlare sunGlare = new SunGlare();
    private final LavaGlow lavaGlow = new LavaGlow();
    private final BurningView burningView = new BurningView();
    private final float[] right = new float[3];
    private final float[] up = new float[3];
    private final float[] forward = new float[3];
    private long lastNanos = System.nanoTime();

    /** Once per rendered frame, before the conf layers update. */
    public void update(
            RemixAPI api,
            Minecraft client,
            ClientLevel world,
            Camera camera,
            Vec3 cameraPos,
            float tickDelta,
            SkyLightState sky,
            ConfLayerDriver layers,
            ChunkManager chunks) {
        long now = System.nanoTime();
        float delta = client.isPaused() ? 0f : (now - lastNanos) / 1.0e9f;
        lastNanos = now;
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        aim((float) Math.toRadians(-camera.getYRot()), (float) Math.toRadians(camera.getXRot()));
        boolean inLava = camera.getFluidInCamera() == FogType.LAVA;
        // Inside lava the medium is the fire.
        burningView.draw(api, player.isOnFire() && !inLava && !player.isSpectator()
                        && client.options.getCameraType().isFirstPerson(),
                cameraPos.x, cameraPos.y, cameraPos.z, right, up, forward);
        lavaGlow.draw(api, inLava, cameraPos.x, cameraPos.y, cameraPos.z);
        float rain = world.getRainLevel(tickDelta);
        if (chunks != null) {
            chunks.advanceWind(delta, rain, world.getThunderLevel(tickDelta));
        }
        if (layers == null) {
            return;
        }
        float glare = sunGlare.advance(
                delta,
                forward[0],
                forward[1],
                forward[2],
                sky.sunPosition(),
                Level.OVERWORLD.equals(world.dimension()),
                rain,
                (x, y, z) -> world.clip(new ClipContext(
                        cameraPos,
                        cameraPos.add(x * SUN_RAY_BLOCKS, y * SUN_RAY_BLOCKS, z * SUN_RAY_BLOCKS),
                        ClipContext.Block.VISUAL,
                        ClipContext.Fluid.ANY,
                        player)).getType() == HitResult.Type.MISS);
        layers.setCameraEffects(
                inLava,
                player.isSpectator() || player.isCreative() || player.hasEffect(MobEffects.FIRE_RESISTANCE),
                glare);
    }

    /** The camera's axes, as the Remix camera is set up with. */
    private void aim(float yaw, float pitch) {
        forward[0] = (float) (Math.sin(yaw) * Math.cos(pitch));
        forward[1] = (float) -Math.sin(pitch);
        forward[2] = (float) (Math.cos(yaw) * Math.cos(pitch));
        right[0] = (float) -Math.cos(yaw);
        right[1] = 0f;
        right[2] = (float) Math.sin(yaw);
        up[0] = right[1] * forward[2] - right[2] * forward[1];
        up[1] = right[2] * forward[0] - right[0] * forward[2];
        up[2] = right[0] * forward[1] - right[1] * forward[0];
    }
}
