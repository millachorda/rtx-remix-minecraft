/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.screen.LoadingScreenBackground;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.level.progress.StoringChunkProgressListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A path-traced picture over vanilla's background; the progress is drawn on top of it. */
@Mixin(LevelLoadingScreen.class)
public abstract class LevelLoadingBackgroundMixin {
    @Inject(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;renderBackground(Lnet/minecraft/client/gui/GuiGraphics;)V", shift = At.Shift.AFTER),
            require = 0)
    private void rtxremix$drawPicture(
            GuiGraphics context, int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
        Screen screen = (Screen) (Object) this;
        LoadingScreenBackground.draw(context, screen.width, screen.height);
    }

    /** The map of chunks would cover the middle of the picture. */
    @Redirect(
            method = "render",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;renderChunks(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/server/level/progress/StoringChunkProgressListener;IIII)V"),
            require = 0)
    private void rtxremix$leaveOutChunkMap(
            GuiGraphics context, StoringChunkProgressListener progress, int centerX, int centerY, int size, int gap) {
        LoadingScreenBackground.drawBar(
                context, centerX, ((Screen) (Object) this).height / 2 - 20, progress.getProgress());
    }
}
