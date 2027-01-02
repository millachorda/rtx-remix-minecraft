/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.screen;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.ResourceLocation;

/** Draws the picture of {@link LoadingScreenImage} over the whole window. */
public final class LoadingScreenBackground {
    private static final int BAR_WIDTH = 200;

    private LoadingScreenBackground() {
    }

    public static void draw(GuiGraphics context, int width, int height) {
        int[] crop = LoadingScreenImage.crop(width, height);
        ResourceLocation image = ResourceLocation.fromNamespaceAndPath("rtx-remix-renderer", LoadingScreenImage.path());
        context.blit(RenderPipelines.GUI_TEXTURED, image, 0, 0, crop[0], crop[1], width, height, crop[2], crop[3],
                LoadingScreenImage.WIDTH, LoadingScreenImage.HEIGHT);
    }

    /** A bar under vanilla's percentage, like the one newer versions draw themselves. */
    public static void drawBar(GuiGraphics context, int centerX, int y, int percent) {
        int left = centerX - BAR_WIDTH / 2;
        int filled = Math.max(0, Math.min(100, percent)) * BAR_WIDTH / 100;
        context.fill(left, y, left + BAR_WIDTH, y + 2, 0xFF000000);
        context.fill(left, y, left + filled, y + 2, 0xFF00FF00);
    }
}
