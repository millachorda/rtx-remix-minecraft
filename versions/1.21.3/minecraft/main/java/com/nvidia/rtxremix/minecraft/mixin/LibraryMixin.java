/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.audio.Library;
import com.nvidia.rtxremix.minecraft.sound.MinecraftSoundscape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Frees the sound effects with the device: on reload, on a device change and on exit. */
@Mixin(Library.class)
public abstract class LibraryMixin {
    /** Vanilla has deleted its sources by now, so nothing uses the effect slot any more. */
    @Inject(
            method = "cleanup()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lorg/lwjgl/openal/ALC10;alcDestroyContext(J)V",
                    remap = false))
    private void rtxremix$releaseAcoustics(CallbackInfo ci) {
        MinecraftSoundscape.release();
    }
}
