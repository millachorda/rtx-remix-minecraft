/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.screen;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;

/** Draws the picture of {@link LoadingScreenImage} over the whole window. */
public final class LoadingScreenBackground {
    private static final int BAR_WIDTH = 200;

    private LoadingScreenBackground() {
    }

    public static void draw(PoseStack context, int width, int height) {
        int[] crop = LoadingScreenImage.crop(width, height);
        ResourceLocation image = new ResourceLocation("rtx-remix-renderer", LoadingScreenImage.path());
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.setShaderTexture(0, image);
        GuiComponent.blit(context, 0, 0, width, height, crop[0], crop[1], crop[2], crop[3],
                LoadingScreenImage.WIDTH, LoadingScreenImage.HEIGHT);
    }

    /** A bar under vanilla's percentage, like the one newer versions draw themselves. */
    public static void drawBar(PoseStack context, int centerX, int y, int percent) {
        int left = centerX - BAR_WIDTH / 2;
        int filled = Math.max(0, Math.min(100, percent)) * BAR_WIDTH / 100;
        GuiComponent.fill(context, left, y, left + BAR_WIDTH, y + 2, 0xFF000000);
        GuiComponent.fill(context, left, y, left + filled, y + 2, 0xFF00FF00);
    }
}
