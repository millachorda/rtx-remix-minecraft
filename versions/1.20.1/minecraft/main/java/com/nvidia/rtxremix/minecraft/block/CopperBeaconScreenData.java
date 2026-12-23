/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.block;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

/** Additional data needed to bind the client-side handler to its block entity. */
public record CopperBeaconScreenData(BlockPos pos) {
    public static void encode(FriendlyByteBuf buffer, CopperBeaconScreenData data) {
        buffer.writeInt(data.pos.getX());
        buffer.writeInt(data.pos.getY());
        buffer.writeInt(data.pos.getZ());
    }

    public static CopperBeaconScreenData decode(FriendlyByteBuf buffer) {
        return new CopperBeaconScreenData(new BlockPos(buffer.readInt(), buffer.readInt(), buffer.readInt()));
    }
}
