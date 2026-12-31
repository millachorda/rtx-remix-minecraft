/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts {@link TextureManager#registerProvider} to track dynamic textures
 * for pixel capture across every upload.
 *
 * <p>A texture the game fills itself is registered through an
 * {@link ExternalTextureProvider} over the GPU texture its owner keeps. Its pixels are
 * captured here when the owner uploaded them just before, as downloaded player skins are,
 * and it remains tracked for later mutable uploads such as maps. Textures loaded from
 * resources have providers of their own and are not tracked.
 *
 * <p>Font glyph pages are registered by {@code GlyphAtlasTextureMixin}, which holds their
 * mirror.
 */
@Mixin(TextureManager.class)
public class TextureManagerMixin {

    @Inject(method = "registerProvider(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/renderer/texture/TextureProvider;)V", at = @At("HEAD"))
    private void rtxremix$onRegisterTexture(Identifier id, TextureProvider<?, ?> provider, CallbackInfo ci) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        // An external provider's missing state is the handle it was built over.
        if (provider instanceof ExternalTextureProvider external
                && external.missingState().handle() instanceof TextureResources resources) {
            DynamicTextureCache.onRegisterTexture(id, resources.texture());
        }
    }
}
