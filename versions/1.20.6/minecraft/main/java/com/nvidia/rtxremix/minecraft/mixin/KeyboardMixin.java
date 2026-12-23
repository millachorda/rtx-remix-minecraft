/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.mojang.blaze3d.platform.InputConstants;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.input.RemixInputGate;
import com.nvidia.rtxremix.minecraft.input.RemixKeyboardAccess;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.PreeditEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Routes keyboard input through the Remix overlay gate and intercepts the mod's raw shortcuts:
 * Alt+X without Control toggles the overlay, and while its capture session is open every key
 * and character is withheld from Minecraft. Plain R toggles camera recording once an in-game
 * command has armed it, and = and - scrub time of day while recording. Injecting into
 * {@code KeyboardHandler.keyPress} reads the modifier mask SDL reported with the key event,
 * so the modifiers are those held the instant the key was pressed. Keys are matched by
 * scancode, the physical key, as GLFW key codes were. Matched shortcuts cancel the event so
 * vanilla does not also handle it.
 */
@Mixin(KeyboardHandler.class)
public class KeyboardMixin implements RemixKeyboardAccess {
    @Shadow
    private long debugCrashKeyTime;

    @Shadow
    private long debugCrashKeyReportedTime;

    @Shadow
    private long debugCrashKeyReportedCount;

    @Shadow
    private boolean usedDebugKeyAsModifier;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void rtxremix$onKey(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        int key = event.key();
        int mods = event.modifiers();
        boolean altDown = action == InputConstants.PRESS
                && key == InputConstants.KEY_X
                && ((mods & InputConstants.MOD_ALT) != 0 || client.hasAltDown());
        boolean controlDown = action == InputConstants.PRESS
                && key == InputConstants.KEY_X
                && ((mods & InputConstants.MOD_CONTROL) != 0 || client.hasControlDown());
        RemixInputGate.KeyDecision decision = MinecraftRuntime.inputGate().onKey(
                key == InputConstants.KEY_X,
                action == InputConstants.PRESS,
                altDown,
                controlDown);

        if (decision == RemixInputGate.KeyDecision.BLOCK) {
            ci.cancel();
            return;
        }
        if (decision == RemixInputGate.KeyDecision.TOGGLE_MENU) {
            ci.cancel();
            MinecraftRuntime.toggleRemixMenu();
            return;
        }
        if (client.gui.screen() != null
                || (action != InputConstants.PRESS && action != InputConstants.REPEAT)) {
            return;
        }

        if (action == InputConstants.PRESS
                && key == InputConstants.KEY_R
                && MinecraftRuntime.shouldHandlePlainPathRecordingShortcut()) {
            ci.cancel();
            MinecraftRuntime.togglePathRecording();
        } else if (MinecraftRuntime.handleCameraTimeShortcut(key, action, mods)) {
            ci.cancel();
        }
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void rtxremix$onChar(long window, CharacterEvent event, CallbackInfo ci) {
        if (MinecraftRuntime.inputGate().isCaptureSessionOpen()) {
            ci.cancel();
        }
    }

    /** SDL delivers IME composition separately from committed characters; it is withheld too. */
    @Inject(method = "textEditing", at = @At("HEAD"), cancellable = true)
    private void rtxremix$onTextEditing(long window, PreeditEvent event, CallbackInfo ci) {
        if (MinecraftRuntime.inputGate().isCaptureSessionOpen()) {
            ci.cancel();
        }
    }

    @Override
    public void rtxremix$resetDebugKeyState() {
        debugCrashKeyTime = -1L;
        debugCrashKeyReportedTime = -1L;
        debugCrashKeyReportedCount = -1L;
        usedDebugKeyAsModifier = false;
    }
}
