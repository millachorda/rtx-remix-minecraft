/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.Util;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractOptionSliderButton;
import net.minecraft.network.chat.Component;

/**
 * An option slider that applies its value once the player has stopped moving it, as 1.20.5's
 * own does for a value set that asks for it: applying some settings rebuilds the terrain.
 */
final class DeferredOptionSlider<T> extends AbstractOptionSliderButton {
    private static final long APPLY_DELAY_MILLIS = 600L;

    private final OptionInstance<T> option;
    private final OptionInstance.SliderableValueSet<T> values;
    private final OptionInstance.TooltipSupplier<T> tooltip;
    private final Function<T, Component> text;
    private final Consumer<T> onApplied;
    private long applyAt;

    DeferredOptionSlider(Options options, int x, int y, int width, OptionInstance<T> option,
            OptionInstance.SliderableValueSet<T> values, OptionInstance.TooltipSupplier<T> tooltip,
            Function<T, Component> text, Consumer<T> onApplied) {
        super(options, x, y, width, 20, values.toSliderValue(option.get()));
        this.option = option;
        this.values = values;
        this.tooltip = tooltip;
        this.text = text;
        this.onApplied = onApplied;
        updateMessage();
    }

    @Override
    protected void updateMessage() {
        T shown = values.fromSliderValue(value);
        setMessage(text.apply(shown));
        setTooltip(tooltip.apply(shown));
    }

    @Override
    protected void applyValue() {
        applyAt = Util.getMillis() + APPLY_DELAY_MILLIS;
    }

    void applyUnsavedValue() {
        applyAt = 0L;
        T shown = values.fromSliderValue(value);
        if (!Objects.equals(shown, option.get())) {
            option.set(shown);
            onApplied.accept(option.get());
        }
    }

    @Override
    public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float tickDelta) {
        super.renderWidget(graphics, mouseX, mouseY, tickDelta);
        if (applyAt != 0L && Util.getMillis() >= applyAt) {
            applyUnsavedValue();
        }
    }
}
