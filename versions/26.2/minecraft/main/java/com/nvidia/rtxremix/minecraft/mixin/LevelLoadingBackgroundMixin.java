/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.screen.LoadingScreenBackground;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.level.progress.ChunkLoadStatusView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A path-traced picture in place of vanilla's background; the progress is drawn on top of it. */
@Mixin(LevelLoadingScreen.class)
public abstract class LevelLoadingBackgroundMixin {
    @Inject(
            method = "extractBackground",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;extractPanorama(Lnet/minecraft/client/gui/GuiGraphicsExtractor;F)V"),
            cancellable = true,
            require = 0)
    private void rtxremix$drawPicture(
            GuiGraphicsExtractor context, int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
        Screen screen = (Screen) (Object) this;
        LoadingScreenBackground.draw(context, screen.width, screen.height);
        ci.cancel();
    }

    /** The map of chunks would cover the middle of the picture. */
    @Redirect(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;extractChunksForRendering(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIIILnet/minecraft/server/level/progress/ChunkLoadStatusView;)V"),
            require = 0)
    private void rtxremix$leaveOutChunkMap(
            GuiGraphicsExtractor context, int centerX, int centerY, int size, int gap, ChunkLoadStatusView status) {
    }
}
