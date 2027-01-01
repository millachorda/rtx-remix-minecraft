/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.sound.MinecraftSoundscape;
import java.util.Map;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundEngineExecutor;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Hands the playing sounds to the acoustics, once per tick and as each one starts. */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Shadow @Final private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;
    @Shadow @Final private SoundEngineExecutor executor;

    @Inject(method = "tick(Z)V", at = @At("RETURN"))
    private void rtxremix$tickAcoustics(boolean paused, CallbackInfo ci) {
        if (!paused) {
            MinecraftSoundscape.tick(instanceToChannel, executor);
        }
    }

    /** Before the sound's own settings and its play call are queued, so it starts filtered. */
    @Dynamic("NeoForge moves the body of play to playWithoutEvent")
    @Inject(
            method = {
                "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
                "playWithoutEvent(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;"
            },
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/ChannelAccess$ChannelHandle;execute(Ljava/util/function/Consumer;)V"))
    private void rtxremix$startAcoustics(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> ci) {
        MinecraftSoundscape.started(sound, instanceToChannel.get(sound));
    }
}
