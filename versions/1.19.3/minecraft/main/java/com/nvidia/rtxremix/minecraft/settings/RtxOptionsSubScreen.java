/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.OptionsSubScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The options-list page 1.21's own {@code OptionsSubScreen} provides. */
abstract class RtxOptionsSubScreen extends OptionsSubScreen {
    private static final int BAR_HEIGHT = 33;

    protected RtxOptionsList list;
    private Button footerLeft;
    private Button footerRight;

    RtxOptionsSubScreen(Screen parent, Options options, Component title) {
        super(parent, options, title);
    }

    @Override
    protected void init() {
        this.list = this.addRenderableWidget(new RtxOptionsList(
                this.minecraft, this.width, this.height, BAR_HEIGHT, this.height - BAR_HEIGHT));
        this.addOptions();
        this.addFooter();
        this.repositionElements();
    }

    protected abstract void addOptions();

    protected abstract void addFooter();

    /** Adds the footer's two 98-wide buttons; {@link #repositionElements} places them. */
    protected final void addFooterButtons(Button left, Button right) {
        this.footerLeft = this.addRenderableWidget(left);
        this.footerRight = this.addRenderableWidget(right);
    }

    /** Moves the widgets instead of rebuilding them, which would drop pending slider values. */
    @Override
    public void resize(Minecraft client, int width, int height) {
        this.width = width;
        this.height = height;
        this.repositionElements();
    }

    private void repositionElements() {
        this.list.resize(this.width, this.height, BAR_HEIGHT, this.height - BAR_HEIGHT);
        this.footerLeft.setX(this.width / 2 - 102);
        this.footerRight.setX(this.width / 2 + 4);
        this.footerLeft.setY(this.height - 27);
        this.footerRight.setY(this.height - 27);
    }

    @Override
    public void render(PoseStack matrices, int mouseX, int mouseY, float tickDelta) {
        this.renderDirtBackground(0);
        super.render(matrices, mouseX, mouseY, tickDelta);
        drawCenteredString(matrices, this.font, this.title, this.width / 2, 12, 0xFFFFFF);
    }
}
