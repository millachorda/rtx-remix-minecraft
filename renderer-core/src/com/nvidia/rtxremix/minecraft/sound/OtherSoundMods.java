/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import java.util.List;

/** Finds another mod that already drives OpenAL's effects; two at once would fight over each source. */
public final class OtherSoundMods {
    private static final List<String> IDS = List.of(
            "sound_physics_remastered", "soundphysics", "sound_physics_perfected", "resounding", "dsurround");
    /** Class, accessor and query of each loader's mod list. */
    private static final String[][] LOADERS = {
        {"net.fabricmc.loader.api.FabricLoader", "getInstance", "isModLoaded"},
        {"net.neoforged.fml.ModList", "get", "isLoaded"},
        {"net.minecraftforge.fml.ModList", "get", "isLoaded"},
    };

    private OtherSoundMods() {
    }

    /** The id of the installed mod, or null for none. */
    public static String find() {
        for (String[] loader : LOADERS) {
            try {
                Class<?> type = Class.forName(loader[0]);
                Object list = type.getMethod(loader[1]).invoke(null);
                for (String id : IDS) {
                    if (list != null && (Boolean) type.getMethod(loader[2], String.class).invoke(list, id)) {
                        return id;
                    }
                }
            } catch (ReflectiveOperationException | LinkageError e) {
                // Another loader, or one whose mod list answers differently: nothing to report.
            }
        }
        return null;
    }
}
