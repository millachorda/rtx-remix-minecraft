/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.RemixException;
import com.nvidia.rtxremix.TextureBatchEntry;
import com.nvidia.rtxremix.TexturePatch;
import com.nvidia.rtxremix.TexturePatchInfo;
import com.nvidia.rtxremix.TexturePurpose;
import com.nvidia.rtxremix.minecraft.asset.MipmappedTextureFiles;
import com.nvidia.rtxremix.minecraft.asset.RemixTexture;
import com.nvidia.rtxremix.minecraft.asset.RemixTextureStore;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Named Remix textures that outlive a resource reload.
 *
 * <p>Once a material has used a texture, the runtime keeps that texture's image for as long as it runs, even after
 * the texture is destroyed. A reload that destroyed and recreated its textures would therefore add all of them to
 * GPU memory every time. An owner instead uploads each texture here under a stable name: a texture whose size,
 * format, and purpose are unchanged is overwritten in place, and only one that changed shape, or that a whole reload
 * went by without uploading, is destroyed.
 *
 * <p>The runtime converts a DirectX or OpenGL normal map to its own encoding and refuses to overwrite it. Such a
 * texture is kept while a reload uploads the same pixels, and recreated only when they changed. So is one that went
 * through {@link MipmappedTextureFiles}, whose smaller mips an overwrite would leave as they were.
 *
 * <p>Render thread only.
 */
public final class PersistentTextures {
    private static final Logger LOGGER = LoggerFactory.getLogger(PersistentTextures.class);

    /** The runtime calls behind a texture. */
    public interface Uploader {
        /** Creates a texture, or returns null when the runtime refuses. */
        RemixTexture create(String name, byte[] pixels, int width, int height, int format, int purpose);

        /** {@link #create} for a texture that is rewritten while in use. */
        default RemixTexture createLive(
                String name, byte[] pixels, int width, int height, int format, int purpose) {
            return create(name, pixels, width, height, format, purpose);
        }

        /** Replaces every pixel of a texture of the same size and format; throws when the runtime refuses. */
        void overwrite(RemixTexture texture, byte[] pixels, int width, int height, int format);
    }

    private static final class Slot {
        RemixTexture texture;
        int width;
        int height;
        int format;
        int purpose;
        /** Digest of the pixels of a texture that cannot be overwritten; null for one that can. */
        UUID fixedPixels;
        boolean claimed;
    }

    private final Uploader uploader;
    private final Map<String, Slot> slots = new HashMap<>();
    private boolean uploadedSinceRelease;

    public PersistentTextures(Uploader uploader) {
        this.uploader = uploader;
    }

    /** Textures created and overwritten through the Remix API. */
    public static PersistentTextures forRuntime(RemixAPI api) {
        return new PersistentTextures(new RuntimeUploader(api));
    }

    /**
     * Uploads one named texture and claims it for the reload in progress.
     *
     * @return the texture now holding the pixels, or null when the runtime refused to create one
     */
    public RemixTexture upload(String name, byte[] pixels, int width, int height, int format, int purpose) {
        return upload(name, pixels, width, height, format, purpose, false);
    }

    /** {@link #upload}, with {@code live} for a texture that is rewritten while in use. */
    public RemixTexture upload(
            String name, byte[] pixels, int width, int height, int format, int purpose, boolean live) {
        uploadedSinceRelease = true;
        UUID fixedPixels = purpose == TexturePurpose.NORMAL_DX || purpose == TexturePurpose.NORMAL_OGL
                || !live && MipmappedTextureFiles.handles(width, height, format, purpose)
                ? UUID.nameUUIDFromBytes(pixels) : null;
        Slot slot = slots.get(name);
        if (slot != null && sameShape(slot, width, height, format, purpose)
                && Objects.equals(slot.fixedPixels, fixedPixels)) {
            if (fixedPixels != null) {
                slot.claimed = true;
                return slot.texture;
            }
            try {
                uploader.overwrite(slot.texture, pixels, width, height, format);
                slot.claimed = true;
                return slot.texture;
            } catch (RuntimeException e) {
                LOGGER.warn("Could not overwrite texture {}; recreating it: {}", name, e.getMessage());
            }
        }
        if (slot != null) {
            destroy(slot);
            slots.remove(name);
        }
        RemixTexture texture = live
                ? uploader.createLive(name, pixels, width, height, format, purpose)
                : uploader.create(name, pixels, width, height, format, purpose);
        if (texture == null) {
            return null;
        }
        Slot created = new Slot();
        created.texture = texture;
        created.width = width;
        created.height = height;
        created.format = format;
        created.purpose = purpose;
        created.fixedPixels = fixedPixels;
        created.claimed = true;
        slots.put(name, created);
        return texture;
    }

    /**
     * Ends a reload: destroys every texture not uploaded since the previous call and keeps the rest for the next
     * reload to overwrite. A call with no upload since the previous one says nothing about which textures are still
     * wanted, so it destroys nothing.
     */
    public void releaseUnclaimed() {
        if (!uploadedSinceRelease) {
            return;
        }
        uploadedSinceRelease = false;
        Iterator<Slot> remaining = slots.values().iterator();
        while (remaining.hasNext()) {
            Slot slot = remaining.next();
            if (slot.claimed) {
                slot.claimed = false;
            } else {
                destroy(slot);
                remaining.remove();
            }
        }
    }

    public void destroyAll() {
        for (Slot slot : slots.values()) {
            destroy(slot);
        }
        slots.clear();
        uploadedSinceRelease = false;
    }

    private static boolean sameShape(Slot slot, int width, int height, int format, int purpose) {
        return !slot.texture.isDeleted()
                && slot.width == width
                && slot.height == height
                && slot.format == format
                && slot.purpose == purpose;
    }

    private static void destroy(Slot slot) {
        if (!slot.texture.isDeleted()) {
            slot.texture.destroy();
        }
    }

    private static final class RuntimeUploader implements Uploader {
        private final RemixAPI api;

        RuntimeUploader(RemixAPI api) {
            this.api = api;
        }

        @Override
        public RemixTexture create(String name, byte[] pixels, int width, int height, int format, int purpose) {
            return create(name, pixels, width, height, format, purpose, false);
        }

        @Override
        public RemixTexture createLive(
                String name, byte[] pixels, int width, int height, int format, int purpose) {
            return create(name, pixels, width, height, format, purpose, true);
        }

        private RemixTexture create(
                String name, byte[] pixels, int width, int height, int format, int purpose, boolean live) {
            ByteBuffer pixelData = DirectBufferPool.acquire(pixels.length);
            pixelData.put(pixels).flip();
            try {
                RemixTexture texture = new RemixTexture(width, height, format, purpose, pixelData);
                if (live) {
                    texture.keepInMemory();
                }
                return RemixTextureStore.get().create(texture);
            } catch (RemixException e) {
                LOGGER.error("Failed to upload texture {}: {}", name, e.getMessage());
                return null;
            }
        }

        @Override
        public void overwrite(RemixTexture texture, byte[] pixels, int width, int height, int format) {
            ByteBuffer pixelData = DirectBufferPool.acquire(pixels.length);
            try {
                pixelData.put(pixels).flip();

                TexturePatch patch = new TexturePatch();
                patch.dstX = 0;
                patch.dstY = 0;
                patch.width = width;
                patch.height = height;
                patch.pixelData = pixelData;
                patch.rowPitch = pixels.length / height;
                patch.format = format;

                TextureBatchEntry entry = new TextureBatchEntry();
                entry.handle = texture.getHandle();
                entry.patches = new TexturePatch[] { patch };

                TexturePatchInfo info = new TexturePatchInfo();
                info.entries = new TextureBatchEntry[] { entry };
                api.updateTextureFromMemory(info);
            } finally {
                DirectBufferPool.release(pixelData);
            }
        }
    }
}
