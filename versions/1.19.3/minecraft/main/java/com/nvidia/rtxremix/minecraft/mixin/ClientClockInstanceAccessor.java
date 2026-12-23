/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import net.minecraft.client.ClientClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Lets camera playback and still shots set the client's copy of a world clock, as
 * {@code ClientLevel.setDayTime} did before Minecraft 26.3; see {@code WorldTimeOfDay}.
 */
@Mixin(ClientClockManager.ClientClockInstance.class)
public interface ClientClockInstanceAccessor {

    @Accessor("totalTicks")
    void rtxremix$setTotalTicks(long totalTicks);

    @Accessor("partialTick")
    void rtxremix$setPartialTick(float partialTick);
}
