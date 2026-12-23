/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

import java.util.Collections;
import java.util.List;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedEntry;
import net.minecraft.world.level.block.state.BlockState;

/** Picks a weighted variant without per-call iterator or Optional allocation. */
public final class WeightedModelSelector {
    private WeightedModelSelector() {
    }

    public static BakedModel select(
            int totalWeight,
            List<WeightedEntry.Wrapper<BakedModel>> list,
            RandomSource random) {
        if (totalWeight <= 0) {
            return null;
        }
        int pick = random.nextInt(totalWeight);
        for (int i = 0, n = list.size(); i < n; i++) {
            WeightedEntry.Wrapper<BakedModel> entry = list.get(i);
            pick -= entry.getWeight();
            if (pick < 0) {
                return entry.value();
            }
        }
        return null;
    }
}
