/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.TooltipAccessor;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Widget tooltips, which a screen of this version must draw itself. */
public final class Tooltips {
    private static final int WIDTH = 200;

    private Tooltips() {
    }

    public static List<FormattedCharSequence> split(Component text) {
        return Minecraft.getInstance().font.split(text, WIDTH);
    }

    /** Draws the tooltip of the widget under the mouse; call it after everything else. */
    public static void render(Screen screen, PoseStack matrices, int mouseX, int mouseY) {
        List<FormattedCharSequence> tooltip = at(screen.children(), mouseX, mouseY);
        if (!tooltip.isEmpty()) {
            screen.renderTooltip(matrices, tooltip, mouseX, mouseY);
        }
    }

    private static List<FormattedCharSequence> at(
            List<? extends GuiEventListener> listeners, int mouseX, int mouseY) {
        for (GuiEventListener listener : listeners) {
            if (!listener.isMouseOver(mouseX, mouseY)) {
                continue;
            }
            List<FormattedCharSequence> tooltip = List.of();
            if (listener instanceof TooltipAccessor accessor) {
                tooltip = accessor.getTooltip();
            } else if (listener instanceof ContainerEventHandler container) {
                tooltip = at(container.children(), mouseX, mouseY);
            }
            if (!tooltip.isEmpty()) {
                return tooltip;
            }
        }
        return List.of();
    }
}
