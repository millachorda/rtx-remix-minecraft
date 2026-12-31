/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.nvidia.rtxremix.minecraft.light.BlockLightIntensityControls;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.TooltipAccessor;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.util.FormattedCharSequence;

/** Deferred exponential slider used by the block-light intensity table. */
class BlockLightMultiplierSlider extends AbstractSliderButton implements TooltipAccessor {

    static final double MIN_NONZERO_MULTIPLIER = 0.02;
    static final double ZERO_SENTINEL_END = 0.04;

    private final RtxSetting<Double> setting;
    private double pendingMultiplier;

    BlockLightMultiplierSlider(RtxSetting<Double> setting) {
        super(0, 0, 150, 20, new TextComponent(""), positionFromMultiplier(setting.get()));
        this.setting = setting;
        this.pendingMultiplier = setting.get();
        updateMessage();
    }

    @Override
    protected void updateMessage() {
        pendingMultiplier = multiplierFromPosition(value);
        setMessage(pendingMultiplier == 0.0
                ? new TranslatableComponent("rtxremix.settings.value.off")
                : new TranslatableComponent(
                        "rtxremix.settings.value.multiplier",
                        new TextComponent(String.format(Locale.ROOT, "%.2f", pendingMultiplier))));
    }

    @Override
    protected void applyValue() {
        pendingMultiplier = multiplierFromPosition(value);
    }

    @Override
    public List<FormattedCharSequence> getTooltip() {
        return Tooltips.split(new TranslatableComponent(setting.tooltipKey()));
    }

    boolean commit() {
        if (Float.compare(setting.get().floatValue(), (float) pendingMultiplier) == 0) {
            return false;
        }
        setting.apply(pendingMultiplier);
        return true;
    }

    static double multiplierFromPosition(double position) {
        if (position < ZERO_SENTINEL_END) {
            return 0.0;
        }
        double progress = (position - ZERO_SENTINEL_END) / (1.0 - ZERO_SENTINEL_END);
        double ratio =
                BlockLightIntensityControls.MAX_MULTIPLIER / MIN_NONZERO_MULTIPLIER;
        return MIN_NONZERO_MULTIPLIER * Math.pow(ratio, progress);
    }

    static double positionFromMultiplier(double multiplier) {
        if (multiplier <= 0.0) {
            return 0.0;
        }
        double clamped = Math.max(
                MIN_NONZERO_MULTIPLIER,
                Math.min(BlockLightIntensityControls.MAX_MULTIPLIER, multiplier));
        double ratio =
                BlockLightIntensityControls.MAX_MULTIPLIER / MIN_NONZERO_MULTIPLIER;
        double progress = Math.log(clamped / MIN_NONZERO_MULTIPLIER) / Math.log(ratio);
        return ZERO_SENTINEL_END + progress * (1.0 - ZERO_SENTINEL_END);
    }
}
