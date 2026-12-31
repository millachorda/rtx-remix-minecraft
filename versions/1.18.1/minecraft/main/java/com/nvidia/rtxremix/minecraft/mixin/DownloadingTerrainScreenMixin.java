/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.core.JoinBurstHold;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.terrain.TerrainScreenHold;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps the "Loading terrain..." screen up through Remix's join burst.
 *
 * <p>Before 1.18.2 the first position packet closes this screen, which is while Remix pays
 * its first-sight costs behind the screen. {@link ClientPacketListenerMixin} asks first; a
 * held close is retried here every frame and happens on the first one after the hold ends.
 */
@Mixin(ReceivingLevelScreen.class)
public abstract class DownloadingTerrainScreenMixin extends Screen implements TerrainScreenHold {

    private boolean rtxremix$closePending;

    protected DownloadingTerrainScreenMixin(Component title) {
        super(title);
    }

    @Override
    public boolean rtxremix$holdClose() {
        JoinBurstHold hold = RemixRenderer.activeJoinBurstHold();
        if (hold == null) {
            return false;
        }
        long now = System.nanoTime();
        hold.begin(now);
        rtxremix$closePending = hold.keepScreen(now);
        return rtxremix$closePending;
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void rtxremix$closeOnceSettled(
            PoseStack matrices, int mouseX, int mouseY, float tickDelta, CallbackInfo ci) {
        if (!rtxremix$closePending) {
            return;
        }
        JoinBurstHold hold = RemixRenderer.activeJoinBurstHold();
        if (hold == null || !hold.keepScreen(System.nanoTime())) {
            rtxremix$closePending = false;
            onClose();
        }
    }
}
