/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import com.mojang.blaze3d.vertex.PoseStack;

/** 1.21's options list, whose rows may hold any widget; this version's own takes options only. */
final class RtxOptionsList extends ContainerObjectSelectionList<RtxOptionsList.Entry> {
    private static final int ROW_HEIGHT = 25;
    private static final int ROW_WIDTH = 310;
    private static final int COLUMN_WIDTH = 150;
    private static final int COLUMN_OFFSET = 160;

    RtxOptionsList(Minecraft client, int width, int height, int top, int bottom) {
        super(client, width, height, top, bottom, ROW_HEIGHT);
        this.centerListVertically = false;
    }

    void addBig(OptionInstance<?> option) {
        addSmall(option.createButton(this.minecraft.options, 0, 0, ROW_WIDTH), null);
    }

    void addSmall(OptionInstance<?>[] options) {
        for (int i = 0; i < options.length; i += 2) {
            addSmall(small(options[i]), i + 1 < options.length ? small(options[i + 1]) : null);
        }
    }

    void addSmall(AbstractWidget left, AbstractWidget right) {
        addEntry(new Entry(right == null ? List.of(left) : List.of(left, right)));
    }

    private AbstractWidget small(OptionInstance<?> option) {
        return option.createButton(this.minecraft.options, 0, 0, COLUMN_WIDTH);
    }

    /** Applies the sliders whose value is still waiting for the player to stop dragging. */
    void applyUnsavedChanges() {
        for (Entry entry : children()) {
            for (AbstractWidget widget : entry.widgets) {
                if (widget instanceof DeferredOptionSlider<?> slider) {
                    slider.applyUnsavedValue();
                }
            }
        }
    }

    void resize(int width, int height, int top, int bottom) {
        updateSize(width, height, top, bottom);
        setScrollAmount(getScrollAmount());
    }

    @Override
    public int getRowWidth() {
        return 400;
    }

    @Override
    protected int getScrollbarPosition() {
        return super.getScrollbarPosition() + 32;
    }

    static final class Entry extends ContainerObjectSelectionList.Entry<Entry> {
        private final List<AbstractWidget> widgets;

        private Entry(List<AbstractWidget> widgets) {
            this.widgets = widgets;
        }

        @Override
        public void render(PoseStack matrices, int index, int top, int left, int width, int height,
                int mouseX, int mouseY, boolean hovered, float tickDelta) {
            int x = left + (width - ROW_WIDTH) / 2;
            for (AbstractWidget widget : widgets) {
                widget.setX(x);
                widget.setY(top);
                widget.render(matrices, mouseX, mouseY, tickDelta);
                x += COLUMN_OFFSET;
            }
        }

        @Override
        public List<? extends GuiEventListener> children() {
            return widgets;
        }

        @Override
        public List<? extends NarratableEntry> narratables() {
            return widgets;
        }
    }
}
