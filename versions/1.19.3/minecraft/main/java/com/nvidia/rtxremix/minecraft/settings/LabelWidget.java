/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/** The centred text widget 1.19.4 adds as {@code StringWidget}. */
final class LabelWidget extends AbstractWidget {
    private final Font font;

    LabelWidget(int width, int height, Component text, Font font) {
        super(0, 0, width, height, text);
        this.font = font;
        this.active = false;
    }

    @Override
    public void renderButton(PoseStack matrices, int mouseX, int mouseY, float tickDelta) {
        drawString(matrices, font, getMessage(),
                getX() + Math.round((getWidth() - font.width(getMessage())) / 2.0f),
                getY() + (getHeight() - 9) / 2, 0xFFFFFF);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
    }
}
