/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.light;

import com.nvidia.rtxremix.LightInfo;
import com.nvidia.rtxremix.LightInfoSphereEXT;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.RemixException;

/**
 * The glow of the lava around a submerged camera: one light travelling with it.
 *
 * <p>Lava's own emission is on its surface, so inside it there is nothing for the
 * medium of {@code confs/lava.conf} to scatter and the view is black. The
 * volumetric grid keeps some of the previous frame's radiance, which is why other
 * lights near the camera stay out of it; here the medium ends the light within a
 * couple of blocks, so there is no distance for it to smear across.
 */
public final class LavaGlow {
    public static float[] TMP = {90f, 26f, 3f, 0.12f}; //TMP
    private static final float RADIUS = 0.12f;
    private static final float RED = 90f;
    private static final float GREEN = 26f;
    private static final float BLUE = 3f;

    private final RetainedLightSlot light = new RetainedLightSlot();

    /** Lights the frame when {@code inLava}; the light is dropped the moment the camera is out. */
    public void draw(RemixAPI api, boolean inLava, double x, double y, double z) throws RemixException {
        if (!inLava) {
            if (light.isPresent()) light.clear();
            return;
        }
        light.update(LightInfo.builder()
                .radiance(TMP[0], TMP[1], TMP[2])
                .sphereExt(LightInfoSphereEXT.builder()
                        .position((float) x, (float) y, (float) z)
                        .radius(TMP[3])
                        .build())
                .build());
        light.draw(api);
    }
}
