/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.TooltipAccessor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/** A button placed after construction, with an optional tooltip. */
final class TipButton extends Button implements TooltipAccessor {
    private final List<FormattedCharSequence> tooltip;

    TipButton(int width, Component label, @Nullable Component tip, OnPress onPress) {
        super(0, 0, width, 20, label, onPress);
        this.tooltip = tip == null ? List.of() : Tooltips.split(tip);
    }

    TipButton at(int x, int y) {
        this.x = x;
        this.y = y;
        return this;
    }

    @Override
    public List<FormattedCharSequence> getTooltip() {
        return tooltip;
    }
}
