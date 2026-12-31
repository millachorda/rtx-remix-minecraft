/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.nvidia.rtxremix.minecraft.mixin.SpriteAtlasAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.Identifier;

/**
 * Reads a Minecraft sprite atlas for the canonical particle material manager.
 *
 * <p>The particle atlas is the usual source. Minecraft 26.1.2 also stitches item sprites
 * into their own atlas, and the particles an item breaks into (snowballs, eggs, slime
 * balls, food being eaten) sample it, so {@link #items()} mirrors that atlas the same way.
 */
public final class MinecraftParticleAtlasSource
        implements ParticleAtlasManager.ParticleAtlasSource {
    private final Identifier atlasId;
    /**
     * What a sprite id lacks of its texture path under {@code textures/}: the particle
     * atlas strips its {@code particle/} directory from sprite ids, the item atlas keeps
     * its {@code item/} prefix.
     */
    private final String texturePathPrefix;
    private LabPBRVariants variants;

    /** The particle atlas. */
    public MinecraftParticleAtlasSource() {
        this(TextureAtlas.LOCATION_PARTICLES, "particle/");
    }

    private MinecraftParticleAtlasSource(Identifier atlasId, String texturePathPrefix) {
        this.atlasId = atlasId;
        this.texturePathPrefix = texturePathPrefix;
    }

    /** The item atlas, whose sprites item-break particles draw. */
    public static MinecraftParticleAtlasSource items() {
        return new MinecraftParticleAtlasSource(TextureAtlas.LOCATION_ITEMS, "");
    }

    @Override
    public ParticleAtlasManager.ParticleAtlasData load() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getTextureManager() == null) {
            return null;
        }
        AbstractTexture texture = client.getTextureManager()
                .getTexture(atlasId);
        if (!(texture instanceof TextureAtlas atlas)) {
            return null;
        }

        SpriteAtlasAccessor access = (SpriteAtlasAccessor) atlas;
        List<ParticleAtlasManager.ParticleSpriteData> sprites =
                new ArrayList<>(access.getSprites().size());
        for (Map.Entry<Identifier, TextureAtlasSprite> entry : access.getSprites().entrySet()) {
            TextureAtlasSprite sprite = entry.getValue();
            sprites.add(new ParticleAtlasManager.ParticleSpriteData(
                    entry.getKey(),
                    MinecraftBlockAtlasSource.contentX(sprite),
                    MinecraftBlockAtlasSource.contentY(sprite),
                    sprite.contents().width(),
                    sprite.contents().height()));
        }
        return new ParticleAtlasManager.ParticleAtlasData(
                access.getWidth(),
                access.getHeight(),
                MinecraftBlockAtlasSource.stitchAtlasRgba(atlas),
                sprites);
    }

    @Override
    public void scanVariants() {
        variants = LabPBRVariants.scan(
                Minecraft.getInstance().getResourceManager());
    }

    @Override
    public BlockTextureManager.ImageResource loadVariant(
            Object spriteId,
            String suffix) {
        if (variants == null || !(spriteId instanceof Identifier id)) {
            return null;
        }
        Identifier textureId = Identifier.fromNamespaceAndPath(
                id.getNamespace(), texturePathPrefix + id.getPath());
        NativeImage image = variants.loadVariant(textureId, suffix);
        return image == null ? null : NativeImagePixels.of(image);
    }
}
