/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AcousticMaterialTest {
    private static void is(AcousticMaterial material, String... names) {
        for (String name : names) {
            assertEquals(material, AcousticMaterial.ofSoundName("block." + name + ".break"), name);
            assertEquals(material, AcousticMaterial.ofSoundName(name), name);
        }
    }

    @Test
    void vanillaSoundNamesFindTheirMaterial() {
        is(AcousticMaterial.STONE, "stone", "deepslate_tiles", "mud_bricks", "packed_mud", "nether_bricks",
                "netherrack", "basalt", "tuff", "calcite", "ancient_debris");
        is(AcousticMaterial.WOOD, "wood", "nether_wood", "cherry_wood", "bamboo", "ladder", "chiseled_bookshelf");
        is(AcousticMaterial.WOOL, "wool", "moss_carpet", "sponge", "straw_bed");
        is(AcousticMaterial.SNOW, "snow", "powder_snow");
        is(AcousticMaterial.LEAVES, "azalea_leaves", "cherry_leaves", "mangrove_roots", "vine");
        is(AcousticMaterial.GLASS, "glass", "packed_ice", "amethyst_block", "froglight");
        is(AcousticMaterial.SAND, "sand", "gravel", "soul_sand", "suspicious_gravel");
        is(AcousticMaterial.EARTH, "grass", "rooted_dirt", "mud", "nylium", "slime_block");
        is(AcousticMaterial.METAL, "metal", "copper_grate", "anvil", "netherite_block", "chain");
    }

    @Test
    void anUnknownBlockIsStone() {
        is(AcousticMaterial.STONE, "some_modded_thing", "");
    }

    @Test
    void hardSurfacesReflectAndSoftOnesAbsorb() {
        for (AcousticMaterial hard : new AcousticMaterial[] {AcousticMaterial.STONE, AcousticMaterial.METAL}) {
            for (AcousticMaterial soft : new AcousticMaterial[] {
                AcousticMaterial.WOOL, AcousticMaterial.LEAVES, AcousticMaterial.SNOW}) {
                assertTrue(hard.absorbLow * 3.0 < soft.absorbLow);
                assertTrue(hard.absorbHigh * 3.0 < soft.absorbHigh);
            }
        }
    }

    @Test
    void aPackedCellKeepsItsMaterialAndLiquid() {
        for (AcousticMaterial material : AcousticMaterial.values()) {
            int cell = AcousticWorld.solid(material, false) | AcousticWorld.WATER;
            assertEquals(material, AcousticWorld.material(cell));
            assertEquals(AcousticWorld.WATER, cell & AcousticWorld.LIQUID_MASK);
            assertEquals(AcousticWorld.PARTIAL, cell & AcousticWorld.SOLID_MASK);
        }
    }
}
