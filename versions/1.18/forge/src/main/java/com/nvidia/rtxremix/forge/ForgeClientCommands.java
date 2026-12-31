/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.nvidia.rtxremix.minecraft.RtxClientCommands;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraftforge.client.event.ClientChatEvent;

/** The /rtx command on a Forge that has no client-command event. */
public final class ForgeClientCommands {
    private ForgeClientCommands() {
    }

    /** Adds the command to a dispatcher, unless this session has no renderer to drive. */
    public static void addTo(CommandDispatcher<SharedSuggestionProvider> commands) {
        if (ForgeClientBootstrap.RUNTIME.isRemixDisabled()) {
            return;
        }
        new RtxClientCommands<>(
                ForgeClientBootstrap.RUNTIME,
                new RtxClientCommands.SourceAdapter<SharedSuggestionProvider>() {
                    @Override
                    public void feedback(SharedSuggestionProvider source, Component message) {
                        show(message);
                    }

                    @Override
                    public LocalPlayer player(SharedSuggestionProvider source) {
                        return Minecraft.getInstance().player;
                    }
                }).register(commands);
    }

    static void onChat(ClientChatEvent event) {
        String message = event.getMessage();
        Minecraft client = Minecraft.getInstance();
        if (client.getConnection() == null || ForgeClientBootstrap.RUNTIME.isRemixDisabled()
                || !(message.equals("/rtx") || message.startsWith("/rtx "))) {
            return;
        }
        event.setCanceled(true);
        client.gui.getChat().addRecentChat(message);
        CommandDispatcher<SharedSuggestionProvider> commands = new CommandDispatcher<>();
        addTo(commands);
        try {
            commands.execute(message.substring(1), client.getConnection().getSuggestionsProvider());
        } catch (CommandSyntaxException e) {
            show(new TextComponent(e.getMessage()).withStyle(ChatFormatting.RED));
        }
    }

    private static void show(Component message) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(message, false);
        }
    }
}
