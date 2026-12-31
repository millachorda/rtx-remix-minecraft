/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.mojang.brigadier.CommandDispatcher;
import com.nvidia.rtxremix.forge.ForgeClientCommands;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the client's commands to the tree the server sends, which chat completes from. */
@Mixin(ClientPacketListener.class)
abstract class ClientPacketListenerForgeMixin {
    @Shadow private CommandDispatcher<SharedSuggestionProvider> commands;

    @Inject(method = "handleCommands", at = @At("TAIL"))
    private void rtxremix$addClientCommands(ClientboundCommandsPacket packet, CallbackInfo ci) {
        ForgeClientCommands.addTo(commands);
    }
}
