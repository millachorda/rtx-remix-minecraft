/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Moves the first-person arm/item draw into Remix while preserving Minecraft's
 * own first-person hand animation and selection logic, brackets the GUI tail
 * of its render method with a profiling scope, and has input capture follow
 * the Remix menus at the start of each frame.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Shadow
    @Final
    private GameRenderState gameRenderState;

    @Redirect(
            method = "renderItemInHand",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer;submitHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/level/FirstPersonHandsAndItemsRenderState;)V"
            ))
    private void rtxremix$captureFirstPersonModel(
            FirstPersonHandsAndItemsRenderer handsRenderer,
            float tickDelta,
            PoseStack matrices,
            SubmitNodeCollector submitNodeCollector,
            PlayerRenderState playerState,
            FirstPersonHandsAndItemsRenderState handsState) {
        RemixRenderer renderer = MinecraftRuntime.renderer();
        if (!MinecraftRuntime.shouldCaptureFirstPersonModel()) {
            handsRenderer.submitHandsWithItems(tickDelta, matrices, submitNodeCollector, playerState, handsState);
            return;
        }

        renderer.captureFirstPersonModel(handsRenderer, tickDelta, matrices, playerState, handsState);
    }

    /**
     * After the first-person model and before the screen overlays (fire, water,
     * portal, and so on), which draw over the composited Remix image.
     */
    @Inject(
            method = "render3dHud",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;submit(FLnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;Z)V",
                    shift = At.Shift.BEFORE
            ))
    private void rtxremix$submitBeforeScreenOverlays(CallbackInfo ci) {
        MinecraftRuntime.submitRemixFrameIfReady();
    }

    /**
     * Covers any path where the screen-overlay submit above is not reached.
     */
    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void rtxremix$submitAtRenderWorldTail(CallbackInfo ci) {
        MinecraftRuntime.submitRemixFrameIfReady();
    }

    /**
     * The GUI tail of GameRenderer.render, from vanilla's GUI render to the
     * method's return: HUD, in-game screen or overlay, toasts, and the final
     * GUI flush. Like before the frame extraction split, a GUI zone is opened
     * only on frames that render the world, so menu-only frames have none.
     * WorldRender.END accounts for the world half of the frame.
     */
    private ProfileScope rtxremix$guiScope;

    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V"
            ))
    private void rtxremix$beginGuiScope(CallbackInfo ci) {
        rtxremix$closeGuiScope();
        if (gameRenderState.shouldRenderLevel && ProfileScope.isJavaScopeEnabled()) {
            rtxremix$guiScope = ProfileScope.begin("GameRenderer.render.gui")
                    .plotOnClose("Java.GameRenderer.render.gui.ms");
        }
    }

    /**
     * Before the frame's render state is extracted, which is where screens
     * resolve hover state from the cursor, so it already matches input capture.
     */
    @Inject(method = "extract", at = @At("HEAD"))
    private void rtxremix$followRemixMenuVisibility(
            DeltaTracker tickCounter,
            boolean advanceGameTime,
            CallbackInfo ci) {
        MinecraftRuntime.followRemixMenuVisibility();
    }

    /**
     * Opens the world-render frame before the level's render state is
     * extracted: pending world and resource invalidation is applied, and the
     * entity capture window opens, because entities are captured where vanilla
     * extracts them. Vanilla extracts the level exactly on the frames it then
     * renders, so every opened frame reaches {@code LevelRenderer.render}.
     */
    @Inject(
            method = "extract",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extract(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V"
            ))
    private void rtxremix$beginWorldRenderFrame(
            DeltaTracker tickCounter,
            boolean advanceGameTime,
            CallbackInfo ci) {
        MinecraftRuntime.beginWorldRenderFrame();
        RemixRenderer renderer = MinecraftRuntime.renderer();
        if (renderer != null) {
            renderer.beginEntityFrame();
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void rtxremix$endGuiScope(CallbackInfo ci) {
        rtxremix$closeGuiScope();
    }

    private void rtxremix$closeGuiScope() {
        ProfileScope scope = rtxremix$guiScope;
        if (scope != null) {
            rtxremix$guiScope = null;
            scope.close();
        }
    }
}
