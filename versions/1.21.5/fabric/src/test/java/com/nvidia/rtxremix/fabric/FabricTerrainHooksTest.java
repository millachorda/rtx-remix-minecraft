/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.WeightedVariants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Only a model that draws through its own {@code emitQuads} leaves the vanilla part path. */
class FabricTerrainHooksTest {
    private final FabricTerrainHooks hooks = new FabricTerrainHooks();

    @Test
    void aModelWithoutItsOwnEmitterUsesVanillaParts() {
        assertFalse(hooks.isCustomBlockModel(new PartModel()));
        assertFalse(hooks.isCustomBlockModel(
                new WeightedVariants(WeightedList.of(new PartModel()))));
    }

    @Test
    void aModelWithItsOwnEmitterIsFoundInsideVanillaContainers() {
        assertTrue(hooks.isCustomBlockModel(new EmitterModel()));
        assertTrue(hooks.isCustomBlockModel(
                new WeightedVariants(WeightedList.of(new EmitterModel()))));
    }

    private static class PartModel implements BlockStateModel {
        @Override
        public void collectParts(RandomSource random, List<BlockModelPart> output) {
        }

        @Override
        public TextureAtlasSprite particleIcon() {
            return null;
        }
    }

    private static final class EmitterModel extends PartModel {
        @Override
        public void emitQuads(
                QuadEmitter emitter,
                BlockAndTintGetter world,
                BlockPos pos,
                BlockState state,
                RandomSource random,
                Predicate<Direction> cullTest) {
        }
    }
}
