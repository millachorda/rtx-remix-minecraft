/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

import com.nvidia.rtxremix.minecraft.MinecraftNetworking;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconUpdatePayload;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/** Forge transport for shared gameplay payloads. */
public final class ForgeNetworking {
    private static final String PROTOCOL = "1";
    private static final Predicate<String> COMPATIBLE_REMOTE =
            NetworkRegistry.acceptMissingOr(PROTOCOL);
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(MinecraftPlatform.RESOURCE_NAMESPACE, "main"),
            () -> PROTOCOL,
            COMPATIBLE_REMOTE,
            COMPATIBLE_REMOTE);

    private ForgeNetworking() {
    }

    public static void register() {
        CHANNEL.registerMessage(
                0,
                CopperBeaconUpdatePayload.class,
                CopperBeaconUpdatePayload::write,
                CopperBeaconUpdatePayload::read,
                (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    context.enqueueWork(() -> MinecraftNetworking.handleServerPayload(
                            context.getSender(), payload));
                    context.setPacketHandled(true);
                },
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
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
