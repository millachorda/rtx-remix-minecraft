/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.minecraft.MinecraftNetworking;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconUpdatePayload;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/** NeoForge transport for shared gameplay payloads. */
public final class NeoForgeNetworking {
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MinecraftPlatform.RESOURCE_NAMESPACE, "main"),
            () -> PROTOCOL,
            NetworkRegistry.acceptMissingOr(PROTOCOL),
            NetworkRegistry.acceptMissingOr(PROTOCOL));

    private NeoForgeNetworking() {
    }

    public static void register() {
        CHANNEL.messageBuilder(
                        CopperBeaconUpdatePayload.class,
                        0,
                        NetworkDirection.PLAY_TO_SERVER)
                .encoder(CopperBeaconUpdatePayload::write)
                .decoder(CopperBeaconUpdatePayload::read)
                .consumerMainThread((payload, context) ->
                        MinecraftNetworking.handleServerPayload(
                                context.get().getSender(), payload))
                .add();
    }

    public static void installClientSender(
            java.util.function.Supplier<Connection> connection) {
        MinecraftNetworking.installClientSender(payload -> {
            Connection remote = connection.get();
            if (remote != null && CHANNEL.isRemotePresent(remote)) {
                CHANNEL.sendToServer(payload);
            }
        });
    }
}
