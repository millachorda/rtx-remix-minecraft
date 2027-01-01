/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;

/** Adds the shared RTX settings entry to Minecraft's options screen. */
public final class MinecraftSettingsButton {
    private MinecraftSettingsButton() {
    }

    public static void add(
            Minecraft client,
            Screen screen,
            int width,
            int height,
            List<AbstractWidget> widgets,
            RtxSettings settings,
            Runnable save) {
        if (screen instanceof TitleScreen) {
            addSupport(client, screen, width, widgets);
            return;
        }
        if (!(screen instanceof OptionsScreen) || settings == null) {
            return;
        }
        Component label = new TranslatableComponent("rtxremix.settings.button");
        widgets.removeIf(widget -> widget.getMessage().equals(label));
        AbstractWidget done = null;
        for (AbstractWidget widget : widgets) {
            if (widget.getMessage().equals(CommonComponents.GUI_DONE)) {
                done = widget;
                break;
            }
        }
        int buttonX = width / 2 - 100;
        int buttonY = height - 27;
        int buttonWidth = 200;
        if (done != null) {
            int lastBodyY = Integer.MIN_VALUE;
            for (AbstractWidget widget : widgets) {
                if (widget != done && widget.y < done.y) {
                    lastBodyY = Math.max(lastBodyY, widget.y);
                }
            }
            if (lastBodyY == Integer.MIN_VALUE) {
                lastBodyY = done.y - 24;
            }
            buttonY = lastBodyY + 24;
            int overflow = buttonY + 24 - done.y;
            if (overflow > 0) {
                int firstBodyY = lastBodyY - 96;
                for (AbstractWidget widget : widgets) {
                    if (widget != done
                            && widget.y >= firstBodyY
                            && widget.y <= lastBodyY) {
                        widget.y -= overflow;
                    }
                }
                buttonY -= overflow;
            }
            buttonX = width / 2 - 154;
            buttonWidth = 308;
        }
        widgets.add(new Button(
                buttonX, buttonY, buttonWidth, 20, label,
                ignored -> client.setScreen(new RtxSettingsScreen(screen, settings, save))));
    }

    /** A small button in the title screen's corner; Minecraft asks before it opens the browser. */
    private static void addSupport(Minecraft client, Screen screen, int width, List<AbstractWidget> widgets) {
        if (SupportLink.PATREON.isEmpty()) {
            return;
        }
        Component label = new TranslatableComponent("rtxremix.support.patreon");
        int buttonWidth = client.font.width(label) + 12;
        widgets.add(new Button(width - buttonWidth - 4, 4, buttonWidth, 20, label,
                ignored -> client.setScreen(new ConfirmLinkScreen(confirmed -> {
                    if (confirmed) {
                        Util.getPlatform().openUri(SupportLink.PATREON);
                    }
                    client.setScreen(screen);
                }, SupportLink.PATREON, true))));
    }
}
