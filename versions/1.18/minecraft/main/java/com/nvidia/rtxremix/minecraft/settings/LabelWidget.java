/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.TooltipAccessor;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import java.util.List;

/** The centred text widget 1.19.4 adds as {@code StringWidget}. */
final class LabelWidget extends AbstractWidget implements TooltipAccessor {
    private final Font font;
    private List<FormattedCharSequence> tooltip = List.of();

    LabelWidget(int width, int height, Component text, Font font) {
        super(0, 0, width, height, text);
        this.font = font;
        this.active = false;
    }

    void setTooltip(Component text) {
        tooltip = Tooltips.split(text);
    }

    @Override
    public List<FormattedCharSequence> getTooltip() {
        return tooltip;
    }

    /** An inactive widget never reports the mouse, which would hide the tooltip. */
    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    @Override
    public void renderButton(PoseStack matrices, int mouseX, int mouseY, float tickDelta) {
        drawString(matrices, font, getMessage(),
                x + Math.round((getWidth() - font.width(getMessage())) / 2.0f),
                y + (getHeight() - 9) / 2, 0xFFFFFF);
    }

    @Override
    public void updateNarration(NarrationElementOutput output) {
    }
}
