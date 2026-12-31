/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractOptionSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.TooltipAccessor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/**
 * The parts of 1.19's {@code OptionInstance} the settings screens use. This version's own
 * {@code Option} can only edit a field of {@link Options}.
 */
final class OptionInstance<T> {
    static final ValueSet<Boolean> BOOLEAN_VALUES = new BooleanValues();

    private final Component caption;
    private final TooltipSupplierFactory<T> tooltip;
    private final Function<T, Component> toString;
    private final ValueSet<T> values;
    private final T initialValue;
    private final Consumer<T> onValueUpdate;
    private T value;

    OptionInstance(String captionKey, TooltipSupplierFactory<T> tooltip,
            CaptionBasedToString<T> toString, ValueSet<T> values, T initialValue,
            Consumer<T> onValueUpdate) {
        this.caption = new TranslatableComponent(captionKey);
        this.tooltip = tooltip;
        this.toString = shown -> toString.toString(caption, shown);
        this.values = values;
        this.initialValue = initialValue;
        this.onValueUpdate = onValueUpdate;
        this.value = initialValue;
    }

    AbstractWidget createButton(Options options, int x, int y, int width) {
        return values.createButton(
                tooltip.apply(Minecraft.getInstance()), options, x, y, width).apply(this);
    }

    T get() {
        return value;
    }

    void set(T changed) {
        T valid = values.validateValue(changed).orElse(initialValue);
        if (!Minecraft.getInstance().isRunning()) {
            value = valid;
        } else if (!Objects.equals(value, valid)) {
            value = valid;
            onValueUpdate.accept(value);
        }
    }

    interface CaptionBasedToString<T> {
        Component toString(Component caption, T value);
    }

    interface TooltipSupplier<T> extends Function<T, List<FormattedCharSequence>> {
    }

    interface TooltipSupplierFactory<T> extends Function<Minecraft, TooltipSupplier<T>> {
    }

    interface ValueSet<T> {
        Function<OptionInstance<T>, AbstractWidget> createButton(
                TooltipSupplier<T> tooltip, Options options, int x, int y, int width);

        Optional<T> validateValue(T value);
    }

    private record BooleanValues() implements ValueSet<Boolean> {
        @Override
        public Function<OptionInstance<Boolean>, AbstractWidget> createButton(
                TooltipSupplier<Boolean> tooltip, Options options, int x, int y, int width) {
            return option -> CycleButton.builder(option.toString)
                    .withValues(List.of(Boolean.TRUE, Boolean.FALSE))
                    .withTooltip(tooltip::apply)
                    .withInitialValue(option.value)
                    .create(x, y, width, 20, option.caption, (button, value) -> {
                        option.set(value);
                        options.save();
                    });
        }

        @Override
        public Optional<Boolean> validateValue(Boolean value) {
            return Optional.of(value);
        }
    }

    interface SliderableValueSet<T> extends ValueSet<T> {
        double toSliderValue(T value);

        T fromSliderValue(double progress);

        @Override
        default Function<OptionInstance<T>, AbstractWidget> createButton(
                TooltipSupplier<T> tooltip, Options options, int x, int y, int width) {
            return option -> new SliderButton<>(options, x, y, width, option, this, tooltip);
        }
    }

    record IntRange(int minInclusive, int maxInclusive) {
        <R> SliderableValueSet<R> xmap(
                IntFunction<? extends R> to, ToIntFunction<? super R> from) {
            return new SliderableValueSet<>() {
                @Override
                public double toSliderValue(R value) {
                    return Mth.map(from.applyAsInt(value), minInclusive, maxInclusive, 0.0F, 1.0F);
                }

                @Override
                public R fromSliderValue(double progress) {
                    return to.apply(Mth.floor(
                            Mth.map(progress, 0.0, 1.0, minInclusive, maxInclusive)));
                }

                @Override
                public Optional<R> validateValue(R value) {
                    int position = from.applyAsInt(value);
                    return position >= minInclusive && position <= maxInclusive
                            ? Optional.of(to.apply(position)) : Optional.empty();
                }
            };
        }
    }

    enum UnitDouble implements SliderableValueSet<Double> {
        INSTANCE;

        @Override
        public double toSliderValue(Double value) {
            return value;
        }

        @Override
        public Double fromSliderValue(double progress) {
            return progress;
        }

        @Override
        public Optional<Double> validateValue(Double value) {
            return value >= 0.0 && value <= 1.0 ? Optional.of(value) : Optional.empty();
        }

        <R> SliderableValueSet<R> xmap(
                DoubleFunction<? extends R> to, ToDoubleFunction<? super R> from) {
            return new SliderableValueSet<>() {
                @Override
                public double toSliderValue(R value) {
                    return from.applyAsDouble(value);
                }

                @Override
                public R fromSliderValue(double progress) {
                    return to.apply(progress);
                }

                @Override
                public Optional<R> validateValue(R value) {
                    double position = from.applyAsDouble(value);
                    return position >= 0.0 && position <= 1.0
                            ? Optional.of(to.apply(position)) : Optional.empty();
                }
            };
        }
    }

    private static final class SliderButton<T> extends AbstractOptionSliderButton
            implements TooltipAccessor {
        private final OptionInstance<T> option;
        private final SliderableValueSet<T> values;
        private final TooltipSupplier<T> tooltip;

        private SliderButton(Options options, int x, int y, int width, OptionInstance<T> option,
                SliderableValueSet<T> values, TooltipSupplier<T> tooltip) {
            super(options, x, y, width, 20, values.toSliderValue(option.get()));
            this.option = option;
            this.values = values;
            this.tooltip = tooltip;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(option.toString.apply(option.get()));
        }

        @Override
        protected void applyValue() {
            option.set(values.fromSliderValue(value));
            options.save();
        }

        @Override
        public List<FormattedCharSequence> getTooltip() {
            return tooltip.apply(values.fromSliderValue(value));
        }
    }
}
