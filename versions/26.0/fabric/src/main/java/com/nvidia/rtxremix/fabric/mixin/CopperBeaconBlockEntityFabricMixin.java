/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric.mixin;

import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlockEntity;
import org.spongepowered.asm.mixin.Mixin;

/** Adds Fabric's menu-opening payload contract to the shared block entity. */
@Mixin(CopperBeaconBlockEntity.class)
@SuppressWarnings("rawtypes")
abstract class CopperBeaconBlockEntityFabricMixin implements org.spongepowered.asm.mixin.injection.InjectionInfo {
    @Override
    public Object getScreenOpeningData(net.minecraft.server.level.ServerPlayer player) {
        return ((CopperBeaconBlockEntity) (Object) this).getScreenOpeningData(player);
    }
}