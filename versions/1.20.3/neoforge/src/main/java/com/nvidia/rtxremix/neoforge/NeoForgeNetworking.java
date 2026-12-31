/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.minecraft.MinecraftNetworking;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconUpdatePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.NetworkRegistry;
import net.neoforged.neoforge.network.PlayNetworkDirection;
import net.neoforged.neoforge.network.simple.SimpleChannel;

/** NeoForge transport for shared gameplay payloads. */
public final class NeoForgeNetworking {
    private static final String PROTOCOL = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder.named(
                    new ResourceLocation(
                            MinecraftPlatform.RESOURCE_NAMESPACE, "main"))
            .networkProtocolVersion(() -> PROTOCOL)
            .clientAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL))
            .simpleChannel();

    private NeoForgeNetworking() {
    }

    public static void register() {
        CHANNEL.messageBuilder(
                        CopperBeaconUpdatePayload.class,
                        0,
                        PlayNetworkDirection.PLAY_TO_SERVER)
                .encoder(CopperBeaconUpdatePayload::write)
                .decoder(CopperBeaconUpdatePayload::read)
                .consumerMainThread((payload, context) ->
                        MinecraftNetworking.handleServerPayload(
                                context.getSender(), payload))
                .add();
    }

    public static void installClientSender() {
        MinecraftNetworking.installClientSender(payload -> {
            var listener = Minecraft.getInstance().getConnection();
            if (listener != null && CHANNEL.isRemotePresent(listener.getConnection())) {
                CHANNEL.sendToServer(payload);
            }
        });
    }
}
