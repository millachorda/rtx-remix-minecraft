/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;

/**
 * The particle atlas manager, plus a mirror of Minecraft 26.1.1's item atlas.
 *
 * <p>Items no longer share the block atlas: they are stitched into
 * {@code textures/atlas/items.png}, and the particles an item breaks into (a thrown
 * snowball or egg, a slime ball, food being eaten, a tool breaking) name that atlas
 * through their layer. Their UVs are item-atlas UVs, so they need a material over a
 * copy of that atlas. The copy is built exactly like the particle atlas's, with the
 * same alpha-tested material and LabPBR sidecars, and shares its lifecycle: it is
 * created on the render thread when the particle atlas is, and released with it on
 * resource reload and teardown, so the scene's ordering for the particle atlas
 * covers it too.
 *
 * <p>The item atlas is mirrored once per stitch. Vanilla item sprites do not animate;
 * like the particle atlas, an animated item sprite from a resource pack keeps the
 * frame it was stitched with.
 */
public final class MinecraftParticleAtlasManager extends ParticleAtlasManager {

    private final ParticleAtlasManager itemAtlas;

    public MinecraftParticleAtlasManager(RemixAPI api) {
        super(api, new MinecraftParticleAtlasSource());
        itemAtlas = new ParticleAtlasManager(api, MinecraftParticleAtlasSource.items());
    }

    /**
     * Initializes the particle atlas and then the item atlas. Each defers on its own
     * until its atlas has stitched and gives up on its own after a failure, so a
     * missing item atlas never holds particles back. Cheap once both are done.
     */
    @Override
    public void initialize() {
        if (!super.isInitialized()) {
            super.initialize();
        }
        if (super.isInitialized() && !itemAtlas.isInitialized()) {
            itemAtlas.initialize();
        }
    }

    /** The item atlas material, or null until it is built. */
    public RemixMaterial getItemAtlasMaterial() {
        return itemAtlas.getMaterial();
    }

    @Override
    public void cleanup() {
        itemAtlas.cleanup();
        super.cleanup();
    }
}
