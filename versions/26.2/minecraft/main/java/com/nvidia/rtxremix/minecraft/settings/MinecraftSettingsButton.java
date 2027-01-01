/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/** Adds the shared RTX settings entry to Minecraft's Options and Video Settings screens. */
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
        if (settings == null) {
            return;
        }
        Component label = Component.translatable("rtxremix.settings.button");
        if (screen instanceof VideoSettingsScreen) {
            // Video Settings keeps its scrolling option list and footer intact:
            // the RTX entry sits in the header's top-right corner instead.
            widgets.removeIf(widget -> widget.getMessage().equals(label));
            Button videoButton = Button.builder(
                            label,
                            ignored -> client.gui.setScreen(
                                    new RtxSettingsScreen(screen, settings, save)))
                    .build();
            int buttonWidth = Math.min(120, Math.max(60, width / 5));
            videoButton.setRectangle(buttonWidth, 20, width - buttonWidth - 6, 6);
            widgets.add(videoButton);
            return;
        }
        if (!(screen instanceof OptionsScreen)) {
            return;
        }
        widgets.removeIf(widget -> widget.getMessage().equals(label));
        AbstractWidget done = null;
        for (AbstractWidget widget : widgets) {
            if (widget.getMessage().equals(CommonComponents.GUI_DONE)) {
                done = widget;
                break;
            }
        }
        Button button = Button.builder(
                        label,
                        ignored -> client.gui.setScreen(
                                new RtxSettingsScreen(screen, settings, save)))
                .build();
        if (done != null) {
            int lastBodyY = Integer.MIN_VALUE;
            for (AbstractWidget widget : widgets) {
                if (widget != done && widget.getY() < done.getY()) {
                    lastBodyY = Math.max(lastBodyY, widget.getY());
                }
            }
            if (lastBodyY == Integer.MIN_VALUE) {
                lastBodyY = done.getY() - 24;
            }
            int buttonY = lastBodyY + 24;
            int overflow = buttonY + 24 - done.getY();
            if (overflow > 0) {
                int firstBodyY = lastBodyY - 96;
                for (AbstractWidget widget : widgets) {
                    if (widget != done
                            && widget.getY() >= firstBodyY
                            && widget.getY() <= lastBodyY) {
                        widget.setY(widget.getY() - overflow);
                    }
                }
                buttonY -= overflow;
            }
            button.setRectangle(308, 20, width / 2 - 154, buttonY);
        } else {
            button.setRectangle(200, 20, width / 2 - 100, height - 27);
        }
        widgets.add(button);
    }

    /** A small button in the title screen's corner; Minecraft asks before it opens the browser. */
    private static void addSupport(Minecraft client, Screen screen, int width, List<AbstractWidget> widgets) {
        if (SupportLink.PATREON.isEmpty()) {
            return;
        }
        Component label = Component.translatable("rtxremix.support.patreon");
        int buttonWidth = client.font.width(label) + 12;
        widgets.add(Button.builder(label,
                ignored -> client.gui.setScreen(new ConfirmLinkScreen(confirmed -> {
                    if (confirmed) {
                        Util.getPlatform().openUri(SupportLink.PATREON);
                    }
                    client.gui.setScreen(screen);
                }, SupportLink.PATREON, true)))
                .bounds(width - buttonWidth - 4, 4, buttonWidth, 20).build());
    }
}
