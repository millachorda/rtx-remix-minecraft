/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.screens.OptionsSubScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The options-list page 1.21's own {@code OptionsSubScreen} provides. */
abstract class RtxOptionsSubScreen extends OptionsSubScreen {
    private static final int BAR_HEIGHT = 33;

    protected final HeaderAndFooterLayout layout =
            new HeaderAndFooterLayout(this, BAR_HEIGHT, BAR_HEIGHT);
    protected RtxOptionsList list;

    RtxOptionsSubScreen(Screen parent, Options options, Component title) {
        super(parent, options, title);
    }

    @Override
    protected void init() {
        this.layout.addToHeader(new StringWidget(this.title, this.font));
        this.list = this.addRenderableWidget(new RtxOptionsList(
                this.minecraft, this.width, this.height, BAR_HEIGHT, this.height - BAR_HEIGHT));
        this.addOptions();
        this.addFooter();
        this.layout.visitWidgets(this::addRenderableWidget);
        this.repositionElements();
    }

    protected abstract void addOptions();

    protected abstract void addFooter();

    @Override
    protected void repositionElements() {
        this.layout.arrangeElements();
        this.list.resize(this.width, this.height, BAR_HEIGHT, this.height - BAR_HEIGHT);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float tickDelta) {
        this.renderDirtBackground(graphics);
    }
}
