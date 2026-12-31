/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

/** One Minecraft version's blocks, read in two steps so the slow one leaves the render thread. */
public interface SectionSource {
    /**
     * Copies a section on the render thread.
     *
     * @return the copy for {@link #read}, or null when the section is missing: open air, fully lit
     */
    Object copy(int sectionX, int sectionY, int sectionZ);

    /**
     * Writes each block's material, 0 for air, and Minecraft's light, {@code sky | block << 4}, at
     * {@link Voxels#index}. Both arrive zeroed. On the encoding thread.
     */
    void read(Object copy, int[] materials, byte[] light, MaterialTable table);
}
