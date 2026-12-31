/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Generates entity textures away from the render thread, so a mob seen for the first time draws with its plain
 * texture for a few frames instead of holding one up.
 *
 * <p>Every method runs on the render thread; the workers only turn bytes into bytes.
 *
 * @param <K> texture identity
 */
public final class DetailQueue<K> {
    private static final Logger LOGGER = LoggerFactory.getLogger(DetailQueue.class);
    private static final int THREADS = 2;
    private static final AtomicInteger THREAD_ID = new AtomicInteger();

    private static final class Finished<K> {
        final K key;
        final int generation;
        /** Null when the work failed. */
        final DetailSynthesizer.Result result;

        Finished(K key, int generation, DetailSynthesizer.Result result) {
            this.key = key;
            this.generation = generation;
            this.result = result;
        }
    }

    private final long budget;
    private final Queue<Finished<K>> finished = new ConcurrentLinkedQueue<>();
    private final Map<K, DetailSynthesizer.Result> ready = new HashMap<>();
    /** Factor chosen for each texture this world, 0 for none, kept so a reload chooses the same again. */
    private final Map<K, Integer> scales = new HashMap<>();
    private long reserved;
    private volatile int generation;
    private ExecutorService workers;
    private DetailCache cache;

    public DetailQueue(long budget) {
        this.budget = budget;
    }

    /**
     * Reserves video memory for a texture and returns its upscale factor: {@code wanted}, or less once the budget
     * runs low, or 0 when nothing more fits. One texture takes at most {@code 1 / share} of what is left, so the
     * budget thins out instead of running out.
     */
    public int reserve(K key, int width, int height, int wanted, boolean metallic, int share) {
        Integer known = scales.get(key);
        if (known != null) {
            return known;
        }
        int scale = wanted;
        while (scale > 0 && TextureDetail.videoBytes(width * scale, height * scale, metallic)
                > (budget - reserved) / share) {
            scale /= 2;
        }
        if (scale > 0) {
            reserved += TextureDetail.videoBytes(width * scale, height * scale, metallic);
        }
        scales.put(key, scale);
        return scale;
    }

    public long reservedBytes() {
        return reserved;
    }

    /** Starts work on a texture; {@link #nextReady()} names it when done. {@code rgba} must not change after this. */
    public void request(K key, byte[] rgba, int width, int height, int scale, List<AtlasDetail.Region> regions) {
        if (workers == null) {
            workers = Executors.newFixedThreadPool(THREADS, task -> {
                Thread thread = new Thread(task, "RTX Texture Detail " + THREAD_ID.incrementAndGet());
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            });
            Path folder = TextureDetail.cacheFolder();
            cache = folder == null ? null : new DetailCache(folder);
            if (cache != null) {
                workers.execute(cache::trim);
            }
        }
        int started = generation;
        DetailCache store = cache;
        workers.execute(() -> {
            if (started != generation) {
                return;
            }
            DetailSynthesizer.Result result = null;
            try {
                result = make(store, rgba, width, height, scale, regions);
            } catch (RuntimeException | OutOfMemoryError e) {
                LOGGER.warn("Could not add detail to {}: {}", key, e.toString());
            }
            finished.add(new Finished<>(key, started, result));
        });
    }

    private static DetailSynthesizer.Result make(DetailCache cache, byte[] rgba, int width, int height, int scale,
                                                 List<AtlasDetail.Region> regions) {
        UUID id = cache == null ? null : cacheKey(rgba, width, height, scale, regions);
        DetailSynthesizer.Result result = id == null ? null : cache.read(id);
        if (result == null) {
            result = single(rgba, width, height, scale, regions);
            if (id != null) {
                cache.write(id, result);
            }
        }
        return result;
    }

    private static DetailSynthesizer.Result single(byte[] rgba, int width, int height, int scale,
                                                   List<AtlasDetail.Region> regions) {
        AtlasDetail.Region first = regions.get(0);
        if (regions.size() == 1 && first.width == width && first.height == height) {
            return DetailSynthesizer.synthesize(
                    rgba, width, height, scale, first.density, first.rule, first.path.hashCode());
        }
        return AtlasDetail.synthesize(rgba, width, height, scale, regions);
    }

    /** Hash of everything the result depends on. */
    static UUID cacheKey(byte[] rgba, int width, int height, int scale, List<AtlasDetail.Region> regions) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(rgba);
            digest.update(ByteBuffer.allocate(20).putInt(DetailSynthesizer.VERSION)
                    .putInt(TextureDetail.tableFingerprint()).putInt(width).putInt(height).putInt(scale).array());
            for (AtlasDetail.Region region : regions) {
                digest.update(region.path.getBytes(StandardCharsets.UTF_8));
                digest.update(ByteBuffer.allocate(8).putInt(region.x).putInt(region.y).array());
            }
            ByteBuffer hash = ByteBuffer.wrap(digest.digest());
            return new UUID(hash.getLong(), hash.getLong());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java runtime has SHA-256", e);
        }
    }

    /** The next texture whose pixels are done, or null; its pixels wait for {@link #take}. */
    public K nextReady() {
        for (Finished<K> done = finished.poll(); done != null; done = finished.poll()) {
            if (done.generation == generation && done.result != null) {
                ready.put(done.key, done.result);
                return done.key;
            }
        }
        return null;
    }

    /** Removes and returns the finished pixels of a texture, or null. */
    public DetailSynthesizer.Result take(K key) {
        return ready.remove(key);
    }

    /** Drops work in progress, whose source pixels a reload has replaced. */
    public void cancel() {
        generation++;
        ready.clear();
        finished.clear();
    }

    /** {@link #cancel}, and gives back every reservation: the textures are gone. */
    public void clear() {
        cancel();
        scales.clear();
        reserved = 0;
    }

    public void close() {
        clear();
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
    }
}
