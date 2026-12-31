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
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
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
    private Minecraft minecraft;

    @Redirect(
            method = "renderItemInHand",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderHandsWithItems(FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/player/LocalPlayer;I)V"
            ))
    private void rtxremix$captureFirstPersonModel(
            ItemInHandRenderer heldItemRenderer,
            float tickDelta,
            PoseStack matrices,
            SubmitNodeCollector submitNodeCollector,
            LocalPlayer player,
            int light) {
        RemixRenderer renderer = MinecraftRuntime.renderer();
        if (!MinecraftRuntime.shouldCaptureFirstPersonModel()) {
            heldItemRenderer.renderHandsWithItems(tickDelta, matrices, submitNodeCollector, player, light);
            return;
        }

        renderer.captureFirstPersonModel(heldItemRenderer, tickDelta, matrices, player, light);
    }

    /**
     * After the first-person model and before the screen overlays (fire, water,
     * portal, and so on), which draw over the composited Remix image.
     */
    @Inject(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;renderScreenEffect(ZZFLnet/minecraft/client/renderer/SubmitNodeCollector;Z)V",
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
                    target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"
            ))
    private void rtxremix$beginGuiScope(DeltaTracker tickCounter, boolean advanceGameTime, CallbackInfo ci) {
        rtxremix$closeGuiScope();
        // Vanilla's own condition for rendering the level this frame.
        boolean rendersLevel = minecraft.isGameLoadFinished() && advanceGameTime && minecraft.level != null;
        if (rendersLevel && ProfileScope.isJavaScopeEnabled()) {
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
     * Opens the world-render frame before the level is updated and its render
     * state extracted: pending world and resource invalidation is applied before
     * sections are compiled, and the entity capture window opens, because entities
     * are captured where vanilla extracts them. Vanilla updates the level exactly on
     * the frames it then renders, so every opened frame reaches
     * {@code LevelRenderer.renderLevel}.
     */
    @Inject(
            method = "update",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;update(Lnet/minecraft/client/Camera;)V"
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
