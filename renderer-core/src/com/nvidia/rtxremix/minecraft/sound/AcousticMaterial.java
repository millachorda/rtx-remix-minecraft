/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/**
 * How a kind of block treats sound. Absorption is the share of energy lost per reflection;
 * loss is the attenuation, in nepers per block, of sound that crosses the block. High values
 * apply near EFX's 5 kHz reference frequency, and the high loss comes on top of the low one.
 */
public enum AcousticMaterial {
    STONE(0.10, 0.16, 0.35, 1.6),
    METAL(0.06, 0.07, 0.50, 2.0),
    WOOD(0.15, 0.22, 0.22, 1.1),
    GLASS(0.08, 0.08, 0.20, 0.7),
    EARTH(0.30, 0.45, 0.35, 1.8),
    SAND(0.30, 0.40, 0.30, 1.6),
    SNOW(0.50, 0.80, 0.20, 1.2),
    WOOL(0.55, 0.85, 0.35, 2.2),
    LEAVES(0.35, 0.60, 0.04, 0.2),
    /** The surface of a liquid. Crossing it is {@link SoundPath}'s business, not a loss here. */
    LIQUID(0.05, 0.08, 0.0, 0.0);

    // Matched in order against a block sound name, so the specific words come first.
    private static final Object[][] WORDS = {
        {STONE, "brick", "packed_mud"},
        {WOOL, "wool", "carpet", "straw_bed", "sponge", "cobweb"},
        {SNOW, "snow"},
        {LEAVES, "leaves", "azalea", "roots", "vine", "leaf", "lichen"},
        {GLASS, "glass", "ice", "amethyst", "crystal", "froglight", "lantern"},
        {WOOD, "wood", "ladder", "bamboo", "scaffolding", "shelf", "sign", "stem", "fungus", "creaking"},
        {SAND, "sand", "gravel", "soul_soil"},
        {EARTH, "grass", "dirt", "mud", "nylium", "crop", "moss", "wart", "slime", "honey", "sculk"},
        {METAL, "metal", "copper", "anvil", "iron", "netherite_block", "chain", "heavy_core", "vault", "spawner"},
    };

    final double absorbLow;
    final double absorbHigh;
    final double lossLow;
    final double lossHigh;

    AcousticMaterial(double absorbLow, double absorbHigh, double lossLow, double lossHigh) {
        this.absorbLow = absorbLow;
        this.absorbHigh = absorbHigh;
        this.lossLow = lossLow;
        this.lossHigh = lossHigh;
    }

    /**
     * The material behind a block's sound name, such as {@code block.wool.break} or, where
     * Minecraft names sound sets, {@code wool}. Anything unknown, modded blocks included, is stone.
     */
    public static AcousticMaterial ofSoundName(String name) {
        for (Object[] row : WORDS) {
            for (int i = 1; i < row.length; i++) {
                if (name.contains((String) row[i])) {
                    return (AcousticMaterial) row[0];
                }
            }
        }
        return STONE;
    }
}
