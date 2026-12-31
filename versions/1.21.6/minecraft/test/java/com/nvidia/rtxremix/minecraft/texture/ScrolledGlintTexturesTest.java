/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScrolledGlintTexturesTest {

    @Test
    void eachGlintTextureHasOneSyntheticIdWithNoResourceBehindIt() {
        ResourceLocation glint = ResourceLocation.withDefaultNamespace("textures/misc/enchanted_glint_item.png");
        ResourceLocation scrolled = ScrolledGlintTextures.scrolledId(glint);
        assertSame(scrolled, ScrolledGlintTextures.scrolledId(glint));
        assertEquals("rtxremix", scrolled.getNamespace());
        assertTrue(ScrolledGlintTextures.isScrolledId(scrolled));
        assertFalse(ScrolledGlintTextures.isScrolledId(glint));
        assertNotEquals(scrolled, ScrolledGlintTextures.scrolledId(
                ResourceLocation.withDefaultNamespace("textures/misc/enchanted_glint_armor.png")));
    }

    @Test
    void aStillGlintKeepsItsKeySoNothingIsUploaded() {
        long key = ScrolledGlintTextures.quantisedKey(12.01f, -3.5f, 0.75f);
        assertEquals(key, ScrolledGlintTextures.quantisedKey(12.012f, -3.5f, 0.75f));
        assertNotEquals(key, ScrolledGlintTextures.quantisedKey(12.2f, -3.5f, 0.75f));
        assertNotEquals(key, ScrolledGlintTextures.quantisedKey(12.01f, -3.5f, 0.5f));
    }
}
