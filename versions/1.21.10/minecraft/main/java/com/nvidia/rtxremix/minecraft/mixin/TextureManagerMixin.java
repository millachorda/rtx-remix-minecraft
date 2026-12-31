/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache;
import com.nvidia.rtxremix.minecraft.texture.GlyphPageMirror;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts {@link TextureManager#register} to track dynamic textures
 * for pixel capture across every upload.
 *
 * <p>Handles two texture types:
 * <ul>
 *   <li>{@link DynamicTexture}: if the image is already available at
 *       registration time, pixels are captured immediately; the texture remains
 *       tracked for later mutable uploads such as maps. Downloaded player skins are
 *       {@code DynamicTexture}s in Minecraft 26.1.2: {@code SkinTextureDownloader}
 *       builds and uploads the texture from the finished download, then registers it,
 *       so the skin is captured here.</li>
 *   <li>Font glyph pages, which {@code GlyphAtlasTextureMixin} gives a
 *       {@link GlyphPageMirror}: the mirror is registered under the page's id so the
 *       submitter reads it like any other dynamic texture. {@code GlyphStitcher}
 *       registers a page before uploading its first glyph.</li>
 * </ul>
 */
@Mixin(TextureManager.class)
public class TextureManagerMixin {

    @Inject(method = "register(Lnet/minecraft/resources/ResourceLocation;Lnet/minecraft/client/renderer/texture/AbstractTexture;)V", at = @At("HEAD"))
    private void rtxremix$onRegisterTexture(ResourceLocation id, AbstractTexture texture, CallbackInfo ci) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        if (texture instanceof DynamicTexture nib) {
            DynamicTextureCache.onRegisterTexture(id, texture, nib.getPixels());
        } else if (texture instanceof GlyphPageMirror.Owner page) {
            DynamicTextureCache.onRegisterGlyphPage(id, page);
        }
    }
}
