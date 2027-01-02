/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.nvidia.rtxremix.TextureFormat;
import com.nvidia.rtxremix.TexturePurpose;
import com.nvidia.rtxremix.minecraft.asset.RemixTexture;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager.AtlasSource;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager.ImageResource;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager.SpriteEntry;
import com.nvidia.rtxremix.minecraft.texture.detail.DetailSynthesizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The block atlas's Remix textures: the albedo with LabPBR ambient occlusion baked in, and the atlas-sized
 * normal, height, roughness, metallic, emissive, and subsurface textures built from each sprite's sidecars.
 *
 * <p>The textures are built in stages, and each stage uploads its arrays and drops them before the next
 * allocates. An 8192x8192 atlas makes one RGBA array 256 MB, and all of them together are about 1.5 GB, which
 * does not fit the game's default 2 GB heap beside the world. The largest stage holds 10 bytes a texel: the albedo
 * with roughness, metallic, and emissive. A texture no sprite contributes to is never allocated.
 *
 * <p>With generated detail, the albedo, normal, and roughness textures are a whole number of times the atlas's size
 * each way and the rest keep it: every texture is sampled by the same normalised coordinates.
 *
 * <p>Render thread only.
 */
final class BlockAtlasTextures {
    RemixTexture albedo;
    RemixTexture normal;
    RemixTexture height;
    RemixTexture roughness;
    RemixTexture metallic;
    RemixTexture emissive;
    RemixTexture sssThickness;
    RemixTexture sssAlbedo;
    /** Whether any sprite has subsurface data. */
    boolean hasSss;
    /** Sprites with subsurface data. */
    int sssSpriteCount;
    /** One line per subsurface sprite with its largest thickness value, for the log. */
    String sssSpriteSummary = "";

    private final PersistentTextures textures;
    private final AtlasSource source;
    private final byte[] albedoRgba;
    private final int atlasW;
    private final int atlasH;
    private final int pixels;
    private final List<SpriteEntry> sprites;
    /** Sprites whose {@code _s} sidecar carries subsurface thickness, found by the surface stage. */
    private final List<SpriteEntry> thicknessSprites = new ArrayList<>();
    /** Generated detail still to upload; each stage drops the arrays it used. Null without detail. */
    private byte[] detailAlbedo;
    private byte[] detailNormal;
    private byte[] detailRoughness;
    private byte[] detailMetallic;
    private int detailScale = 1;
    private int albedoScale = 1;
    /** The GUI's reduced copy, or null when block icons stay as Minecraft draws them. */
    private final BlockIconTiles icons;

    private BlockAtlasTextures(PersistentTextures textures, AtlasSource source, byte[] albedoRgba,
                               int atlasW, int atlasH, List<SpriteEntry> sprites) {
        this.textures = textures;
        this.source = source;
        this.albedoRgba = albedoRgba;
        this.atlasW = atlasW;
        this.atlasH = atlasH;
        this.pixels = atlasW * atlasH;
        this.sprites = sprites;
        this.icons = source.usesIconTiles() && BlockIconTiles.isEnabled() ? new BlockIconTiles(sprites) : null;
    }

    /**
     * Builds and uploads every atlas texture. Bakes ambient occlusion into {@code albedoRgba} in place and marks
     * each sprite that has subsurface data.
     *
     * @param defaultSssThickness thickness, 0 to 255, for texels with no subsurface data
     */
    static BlockAtlasTextures build(PersistentTextures textures, AtlasSource source, byte[] albedoRgba,
                                    int atlasW, int atlasH, List<SpriteEntry> sprites,
                                    int defaultSssThickness) {
        return build(textures, source, albedoRgba, atlasW, atlasH, sprites, defaultSssThickness, null, null, 1);
    }

    /**
     * @param detail       generated detail for the sprites without a {@code _n} sidecar, or null
     * @param detailAlbedo the detail's albedo at its own scale, or null
     */
    static BlockAtlasTextures build(PersistentTextures textures, AtlasSource source, byte[] albedoRgba,
                                    int atlasW, int atlasH, List<SpriteEntry> sprites,
                                    int defaultSssThickness, DetailSynthesizer.Result detail,
                                    byte[] detailAlbedo, int albedoScale) {
        BlockAtlasTextures built = new BlockAtlasTextures(textures, source, albedoRgba, atlasW, atlasH, sprites);
        if (detail != null) {
            built.detailScale = detail.width / atlasW;
            built.detailAlbedo = detailAlbedo;
            built.albedoScale = albedoScale;
            built.detailNormal = detail.normal;
            built.detailRoughness = detail.roughness;
            built.detailMetallic = detail.metallic;
        }
        // Occlusion comes first: the albedo, the emissive, and the single-scattering albedo all read it.
        built.buildNormalAndHeight();
        built.albedo = built.upload("atlas_albedo", detail != null ? built.detailAlbedo : albedoRgba,
                built.albedoScale, TextureFormat.RGBA8_UNORM, TexturePurpose.COLOR);
        built.detailAlbedo = null;
        built.buildSurface();
        built.buildSingleScatteringAlbedo();
        built.buildSssThickness(defaultSssThickness);
        textures.releaseUnclaimed();
        BlockIconTiles.publish(built.icons);
        return built;
    }

    /** {@code _n}: normal and height, and ambient occlusion multiplied into the albedo. */
    private void buildNormalAndHeight() {
        byte[] normalAtlas = detailNormal;
        detailNormal = null;
        byte[] heightAtlas = null;
        int scale = detailScale;
        for (SpriteEntry se : sprites) {
            try (ImageResource nI = source.loadVariant(se.id, "_n")) {
                if (nI == null) {
                    continue;
                }
                if (normalAtlas == null) {
                    normalAtlas = filledRgba(128, 128, 255, 255);
                }
                if (heightAtlas == null) {
                    heightAtlas = new byte[pixels];
                    Arrays.fill(heightAtlas, (byte) 255);
                }
                LabPBRConverter.PixelImage enlarged = LabPBRConverter.enlarged(nI, scale);
                LabPBRConverter.blitNormal(normalAtlas, atlasW * scale, enlarged,
                        se.pixX * scale, se.pixY * scale, se.pixW * scale, se.pixH * scale);
                LabPBRConverter.blitHeight(heightAtlas, atlasW, nI, se.pixX, se.pixY, se.pixW, se.pixH);
                LabPBRConverter.applyAO(albedoRgba, atlasW, nI, se.pixX, se.pixY, se.pixW, se.pixH);
                if (detailAlbedo != null) {
                    int s = albedoScale;
                    LabPBRConverter.applyAO(detailAlbedo, atlasW * s, LabPBRConverter.enlarged(nI, s),
                            se.pixX * s, se.pixY * s, se.pixW * s, se.pixH * s);
                }
            }
        }
        if (normalAtlas == null) {
            return;
        }
        if (heightAtlas != null) {
            height = upload("atlas_height", heightAtlas, TextureFormat.R8_UNORM, TexturePurpose.HEIGHTMAP);
        }
        // Dropped before the normal upload, which copies its array into a direct buffer.
        heightAtlas = null;
        normal = upload("atlas_normal", normalAtlas, scale, TextureFormat.RGBA8_UNORM, TexturePurpose.NORMAL_DX);
    }

    /** {@code _s}: roughness, metallic, and emission, which also comes from the built-in emission masks. */
    private void buildSurface() {
        int scale = detailScale;
        byte[] roughnessAtlas = detailRoughness;
        byte[] metallicAtlas = new byte[pixels];
        byte[] emissiveAtlas = null;
        if (roughnessAtlas == null) {
            roughnessAtlas = new byte[pixels];
            Arrays.fill(roughnessAtlas, (byte) 180);
        }
        if (detailMetallic != null) {
            for (int i = 0; i < pixels; i++) {
                metallicAtlas[i] = detailMetallic[(i / atlasW * atlasW * scale + i % atlasW) * scale];
            }
        }
        detailRoughness = null;
        detailMetallic = null;
        for (SpriteEntry se : sprites) {
            try (ImageResource sI = source.loadVariant(se.id, "_s")) {
                if (sI != null) {
                    LabPBRConverter.blitRoughness(roughnessAtlas, atlasW * scale,
                            LabPBRConverter.enlarged(sI, scale),
                            se.pixX * scale, se.pixY * scale, se.pixW * scale, se.pixH * scale);
                    LabPBRConverter.blitMetallic(metallicAtlas, atlasW, sI, se.pixX, se.pixY, se.pixW, se.pixH);
                    if (LabPBRConverter.hasSSSData(sI)) {
                        se.hasSSS = true;
                        thicknessSprites.add(se);
                    }
                }
                if (sI != null && LabPBRConverter.hasEmissiveData(sI)) {
                    if (emissiveAtlas == null) {
                        emissiveAtlas = new byte[pixels * 4];
                    }
                    LabPBRConverter.blitEmissive(
                            emissiveAtlas, atlasW, albedoRgba, sI,
                            se.pixX, se.pixY, se.pixW, se.pixH, 0f,
                            BuiltinEmissionPolicy.gain(se.name));
                } else if (BuiltinEmissionPolicy.mask(se.name) != null) {
                    if (emissiveAtlas == null) {
                        emissiveAtlas = new byte[pixels * 4];
                    }
                    LabPBRConverter.blitEmissiveMask(emissiveAtlas, atlasW, albedoRgba,
                            se.pixX, se.pixY, se.pixW, se.pixH,
                            BuiltinEmissionPolicy.mask(se.name));
                }
            }
        }
        roughness = upload("atlas_roughness", roughnessAtlas, scale, TextureFormat.R8_UNORM, TexturePurpose.DATA);
        metallic = upload("atlas_metallic", metallicAtlas, TextureFormat.R8_UNORM, TexturePurpose.DATA);
        if (emissiveAtlas != null) {
            emissive = upload("atlas_emissive", emissiveAtlas, TextureFormat.RGBA8_UNORM, TexturePurpose.COLOR);
        }
    }

    /**
     * {@code _sss}: the single-scattering albedo, which is the occluded albedo wherever a sprite has no sidecar.
     * Uploaded only when some sprite has subsurface data, in either sidecar.
     */
    private void buildSingleScatteringAlbedo() {
        byte[] sssAlbedoAtlas = null;
        for (SpriteEntry se : sprites) {
            try (ImageResource sssI = source.loadVariant(se.id, "_sss")) {
                if (sssI == null) {
                    continue;
                }
                if (sssAlbedoAtlas == null) {
                    sssAlbedoAtlas = albedoRgba.clone();
                }
                LabPBRConverter.blitSingleScatteringAlbedo(
                        sssAlbedoAtlas, atlasW, sssI,
                        se.pixX, se.pixY, se.pixW, se.pixH);
                se.hasSSS = true;
            }
        }
        hasSss = sssAlbedoAtlas != null || !thicknessSprites.isEmpty();
        if (!hasSss) {
            return;
        }
        if (sssAlbedoAtlas == null) {
            sssAlbedoAtlas = albedoRgba.clone();
        }
        sssAlbedo = upload("atlas_sss_albedo", sssAlbedoAtlas, TextureFormat.RGBA8_UNORM, TexturePurpose.DATA);
    }

    /** {@code _s} again, for the sprites the surface stage found: subsurface thickness. */
    private void buildSssThickness(int defaultThickness) {
        if (!hasSss) {
            return;
        }
        byte[] thicknessAtlas = filledRgba(defaultThickness, defaultThickness, defaultThickness, 255);
        for (SpriteEntry se : thicknessSprites) {
            try (ImageResource sI = source.loadVariant(se.id, "_s")) {
                if (sI != null) {
                    LabPBRConverter.blitSSS(thicknessAtlas, atlasW, sI, se.pixX, se.pixY, se.pixW, se.pixH);
                }
            }
        }
        StringBuilder summary = new StringBuilder();
        for (SpriteEntry se : sprites) {
            if (!se.hasSSS) {
                continue;
            }
            sssSpriteCount++;
            int maxThickness = 0;
            for (int y = 0; y < se.pixH; y++) {
                for (int x = 0; x < se.pixW; x++) {
                    int idx = ((se.pixY + y) * atlasW + (se.pixX + x)) * 4;
                    maxThickness = Math.max(maxThickness, thicknessAtlas[idx] & 0xFF);
                }
            }
            if (summary.length() < 1000) {
                summary.append("\n  ").append(se.id).append(" (maxSSS=").append(maxThickness).append(')');
            }
        }
        sssSpriteSummary = summary.toString();
        sssThickness = upload("atlas_sss", thicknessAtlas, TextureFormat.RGBA8_UNORM, TexturePurpose.DATA);
    }

    private RemixTexture upload(String name, byte[] atlas, int format, int purpose) {
        return upload(name, atlas, 1, format, purpose);
    }

    private RemixTexture upload(String name, byte[] atlas, int scale, int format, int purpose) {
        if (icons != null) {
            icons.read(name, atlas, atlasW * scale, scale);
        }
        return textures.upload(name, atlas, atlasW * scale, atlasH * scale, format, purpose);
    }

    private byte[] filledRgba(int r, int g, int b, int a) {
        byte[] atlas = new byte[pixels * 4];
        for (int i = 0; i < atlas.length; i += 4) {
            atlas[i]     = (byte) r;
            atlas[i + 1] = (byte) g;
            atlas[i + 2] = (byte) b;
            atlas[i + 3] = (byte) a;
        }
        return atlas;
    }
}
