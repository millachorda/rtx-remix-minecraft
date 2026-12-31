/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import com.llamalad7.mixinextras.MixinExtrasBootstrap;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Installs process-wide policy at Mixin configuration time, before Minecraft
 * can initialize the classes governed by that policy.
 *
 * <p>It also makes {@link RemixSupport}'s pre-launch decision. When that disables
 * RTX Remix, no mixin outside {@link #KEPT_WHEN_DISABLED} applies, so the game
 * is vanilla's.
 */
public final class RemixMixinPlugin implements IMixinConfigPlugin {
    /**
     * Mixins that stay when Remix is disabled: the copper beacon's wall placement
     * and Fabric menu opening are gameplay shared with servers.
     */
    static final Set<String> KEPT_WHEN_DISABLED = Set.of(
            "ChannelAccessor",
            "LibraryMixin",
            "SoundEngineMixin",
            "WallBlockMixin",
            "CopperBeaconBlockEntityFabricMixin");

    private boolean remixDisabled;

    @Override
    public void onLoad(String mixinPackage) {
        // This version's Forge loads no nested JARs, so MixinExtras is part of the mod there and
        // is started by hand; on Fabric the loader already did and this does nothing.
        MixinExtrasBootstrap.init();
        remixDisabled = RemixSupport.decideBeforeLaunch();
        if (!remixDisabled) {
            WorkerPoolPolicy.applyDefault();
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (!remixDisabled) {
            return true;
        }
        String simpleName = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        return KEPT_WHEN_DISABLED.contains(simpleName);
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {
    }
}
