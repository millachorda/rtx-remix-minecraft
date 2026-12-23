/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.visibility;

import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import java.util.NoSuchElementException;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;

/**
 * Reusable iterator for a compact render-thread BuiltChunk buffer.
 */
public final class BuiltChunkArrayIterator implements ObjectListIterator<ChunkRenderDispatcher.RenderChunk> {
    private ChunkRenderDispatcher.RenderChunk[] chunks;
    private int size;
    private int index;

    public BuiltChunkArrayIterator reset(ChunkRenderDispatcher.RenderChunk[] chunks, int size) {
        this.chunks = chunks;
        this.size = size;
        this.index = 0;
        return this;
    }

    @Override
    public boolean hasNext() {
        return index < size;
    }

    @Override
    public ChunkRenderDispatcher.RenderChunk next() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        return chunks[index++];
    }

    @Override
    public boolean hasPrevious() {
        return index > 0;
    }

    @Override
    public ChunkRenderDispatcher.RenderChunk previous() {
        if (!hasPrevious()) {
            throw new NoSuchElementException();
        }
        return chunks[--index];
    }

    @Override
    public int nextIndex() {
        return index;
    }

    @Override
    public int previousIndex() {
        return index - 1;
    }
}


