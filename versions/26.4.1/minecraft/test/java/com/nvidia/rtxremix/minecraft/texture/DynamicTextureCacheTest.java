/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.common.BaseGpuTexture;

/**
 * Pins how glyph pages are served beside the snapshot cache and which snapshots survive
 * the world clear. A page has no snapshot to capture: it is read live from its mirror,
 * and it belongs to the font rather than to a world. A snapshot follows its texture: it
 * survives while the texture is registered and goes when the texture does.
 */
class DynamicTextureCacheTest {

    @Test
    void aGlyphPageIsReadLiveAndOutlivesClear() {
        Identifier id = Identifier.fromNamespaceAndPath("minecraft", "default/0");
        GlyphPageMirror page = new GlyphPageMirror(false);
        DynamicTextureCache.onRegisterGlyphPage(id, page);

        assertTrue(DynamicTextureCache.isGlyphPage(id));
        DynamicTextureCache.Pixels empty = DynamicTextureCache.get(id);
        assertSame(page.data(), empty.data());
        assertEquals(GlyphPageMirror.PAGE_SIZE, empty.width());
        assertEquals(GlyphPageMirror.PAGE_SIZE, empty.height());
        assertEquals(0L, empty.version());

        page.blit(0, 0, 1, 1, 4, ByteBuffer.wrap(new byte[] {1, 2, 3, 4}), 4);
        DynamicTextureCache.Pixels written = DynamicTextureCache.get(id);
        assertSame(page.data(), written.data(), "the mirror is read through, not copied");
        assertEquals(page.version(), written.version());

        DynamicTextureCache.clear();
        assertTrue(DynamicTextureCache.isGlyphPage(id));
        assertSame(page.data(), DynamicTextureCache.get(id).data());
    }

    @Test
    void aPageReRegisteredUnderItsIdReplacesItsPredecessor() {
        Identifier id = Identifier.fromNamespaceAndPath("minecraft", "default/1");
        GlyphPageMirror replaced = new GlyphPageMirror(false);
        GlyphPageMirror fresh = new GlyphPageMirror(true);
        DynamicTextureCache.onRegisterGlyphPage(id, replaced);

        DynamicTextureCache.onRegisterGlyphPage(id, fresh);

        assertSame(fresh.data(), DynamicTextureCache.get(id).data());
    }

    @Test
    void clearKeepsTheSnapshotAndRegistrationOfALiveTexture() {
        Identifier id = Identifier.fromNamespaceAndPath("minecraft", "skins/live");
        GpuTexture texture = newTexture();
        DynamicTextureCache.onRegisterTexture(id, texture);
        try (NativeImage image = new NativeImage(1, 1, true)) {
            assertTrue(DynamicTextureCache.captureFromUpload(texture, image));
        }
        DynamicTextureCache.Pixels captured = DynamicTextureCache.get(id);
        assertNotNull(captured);

        DynamicTextureCache.clear();

        DynamicTextureCache.Pixels kept = DynamicTextureCache.get(id);
        assertNotNull(kept, "a skin is uploaded once per session and cannot be re-captured");
        assertSame(captured.data(), kept.data());
        assertEquals(captured.version(), kept.version());
        try (NativeImage image = new NativeImage(1, 1, true)) {
            assertTrue(DynamicTextureCache.captureFromUpload(texture, image),
                    "a registration belongs to the live texture, not to the cleared snapshots");
        }
    }

    @Test
    void clearDropsAClosedTextureEvenWhileTheManagerKeepsItRegistered() {
        Identifier id = Identifier.fromNamespaceAndPath("minecraft", "dynamic/closed-map");
        // Stands in for the texture manager's registry: TextureManager's constructor uploads
        // the missing texture, which needs a GPU device this headless test does not have.
        Map<Identifier, GpuTexture> manager = new HashMap<>();
        GpuTexture texture = newTexture();
        manager.put(id, texture);
        uploadThenRegister(id, texture);
        assertNotNull(DynamicTextureCache.get(id));

        texture.close();
        assertTrue(texture.isClosed());
        assertSame(texture, manager.get(id));
        DynamicTextureCache.clear();

        assertNull(DynamicTextureCache.get(id));
    }

    @Test
    void clearKeepsALiveTextureWhenAClosedTextureSharesItsId() {
        Identifier id = Identifier.fromNamespaceAndPath("minecraft", "dynamic/replaced-map");
        GpuTexture closed = newTexture();
        uploadThenRegister(id, closed);
        closed.close();
        try (GpuTexture live = newTexture()) {
            uploadThenRegister(id, live);
            DynamicTextureCache.Pixels captured = DynamicTextureCache.get(id);

            DynamicTextureCache.clear();

            assertSame(captured, DynamicTextureCache.get(id));
        }
    }

    @Test
    void capacityPruningDropsClosedTexturesWithoutWaitingForCollection() {
        Identifier closedId = Identifier.fromNamespaceAndPath("minecraft", "dynamic/pruned-map");
        GpuTexture closed = newTexture();
        uploadThenRegister(closedId, closed);
        closed.close();
        List<GpuTexture> live = new ArrayList<>();
        for (int i = 0; i < DynamicTextureCache.capacity(); i++) {
            GpuTexture texture = newTexture();
            live.add(texture);
            Identifier id = Identifier.fromNamespaceAndPath("minecraft", "skins/closed-map-neighbour-" + i);
            uploadThenRegister(id, texture);
        }

        assertTrue(closed.isClosed());
        assertNull(DynamicTextureCache.get(closedId));
        assertEquals(DynamicTextureCache.capacity(), live.size());
    }

    /**
     * Relies on the JVM collecting an unreachable texture; the assumption below skips the
     * test rather than failing it when a bounded {@code System.gc()} loop does not.
     */
    @Test
    void clearDropsTheSnapshotOfATextureTheGameReleased() throws InterruptedException {
        Identifier id = Identifier.fromNamespaceAndPath("minecraft", "skins/released");
        GpuTexture texture = newTexture();
        DynamicTextureCache.onRegisterTexture(id, texture);
        try (NativeImage image = new NativeImage(1, 1, true)) {
            assertTrue(DynamicTextureCache.captureFromUpload(texture, image));
        }
        assertNotNull(DynamicTextureCache.get(id));

        WeakReference<GpuTexture> collected = new WeakReference<>(texture);
        texture = null;
        for (int attempt = 0; attempt < 20 && collected.get() != null; attempt++) {
            System.gc();
            Thread.sleep(10L);
        }
        assumeTrue(collected.get() == null, "the JVM did not collect the released texture");

        DynamicTextureCache.clear();

        assertNull(DynamicTextureCache.get(id),
                "a snapshot vanilla can no longer refresh has nothing to keep it alive");
    }

    @Test
    void unknownIdsHaveNoPixels() {
        Identifier id = Identifier.fromNamespaceAndPath("minecraft", "textures/entity/cow/cow.png");

        assertNull(DynamicTextureCache.get(id));
        assertFalse(DynamicTextureCache.isGlyphPage(id));
    }

    /**
     * A downloaded skin uploads once per session, so a snapshot the capacity
     * bound dropped would be gone until restart. Every texture here stays
     * strongly referenced, so none has been released and none may be pruned.
     */
    @Test
    void capacityPruningNeverDropsTheSnapshotOfALiveTexture() {
        int count = DynamicTextureCache.capacity() + 8;
        List<GpuTexture> live = new ArrayList<>(count);
        List<Identifier> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Identifier id = Identifier.fromNamespaceAndPath("minecraft", "skins/crowd-" + i);
            GpuTexture texture = newTexture();
            live.add(texture);
            ids.add(id);
            DynamicTextureCache.onRegisterTexture(id, texture);
            try (NativeImage image = new NativeImage(1, 1, true)) {
                assertTrue(DynamicTextureCache.captureFromUpload(texture, image));
            }
        }

        for (Identifier id : ids) {
            assertNotNull(DynamicTextureCache.get(id), id + " was pruned while its texture is live");
        }
        assertEquals(count, live.size());
    }

    @Test
    void anUploadIsOnlyCapturedByTheRegistrationOfItsOwnTextureWhileItsImageIsOpen() {
        Identifier other = Identifier.fromNamespaceAndPath("minecraft", "dynamic/other");
        Identifier late = Identifier.fromNamespaceAndPath("minecraft", "dynamic/late");
        GpuTexture uploaded = newTexture();
        GpuTexture unrelated = newTexture();
        try (NativeImage image = new NativeImage(1, 1, true)) {
            assertFalse(DynamicTextureCache.captureFromUpload(uploaded, image));
            DynamicTextureCache.onRegisterTexture(other, unrelated);
            assertFalse(DynamicTextureCache.captureFromUpload(uploaded, image));
        }
        DynamicTextureCache.onRegisterTexture(late, uploaded);

        assertNull(DynamicTextureCache.get(other));
        assertNull(DynamicTextureCache.get(late), "a closed image must not be read");
    }

    /** Uploads and registers as vanilla does for a skin: the image is open until both are done. */
    private static void uploadThenRegister(Identifier id, GpuTexture texture) {
        try (NativeImage image = new NativeImage(1, 1, true)) {
            DynamicTextureCache.captureFromUpload(texture, image);
            DynamicTextureCache.onRegisterTexture(id, texture);
        }
    }

    private static GpuTexture newTexture() {
        return new BaseGpuTexture(GpuTexture.USAGE_TEXTURE_BINDING, "test", GpuFormat.RGBA8_UNORM, 1, 1, 1, 1) {
            private boolean closed;

            @Override
            public void close() {
                closed = true;
            }

            @Override
            public boolean isClosed() {
                return closed;
            }
        };
    }
}
