/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.ParticleResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(ParticleEngine.class)
public interface ParticleManagerAccessor {
    /**
     * Live particles, one group per particle group type. Read each group's
     * particles through {@link ParticleGroupAccessor}.
     */
    @Accessor("particles")
    Map<ParticleRenderType, ParticleGroup<?>> getParticles();

    /**
     * The particle resources own the providers and sprite sets; read the sprite
     * sets through {@link ParticleResourcesAccessor}.
     */
    @Accessor("resourceManager")
    ParticleResources getParticleResources();
}
