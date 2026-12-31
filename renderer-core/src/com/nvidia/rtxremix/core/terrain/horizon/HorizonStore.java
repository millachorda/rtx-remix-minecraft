/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The horizon's data side: one low-priority loader thread that answers column
 * requests from the {@link HorizonCache} first and from the {@link HorizonSource}'s
 * saved chunks after, writes what it reads and what the client samples back to
 * the cache, and hands results to the render thread through a queue.
 *
 * <p>A cache hit is answered at once; if the source's stamp says the saved
 * chunk changed since, the column is read again and answered a second time.
 * A request the render thread cancels before it is served is skipped. Nothing
 * here touches a Remix handle.
 */
public final class HorizonStore {
    private static final long FLUSH_INTERVAL_NANOS = 10_000_000_000L;
    private static final long CLOSE_WAIT_MILLIS = 5_000L;

    /** One answered request: the column, or null when nothing is known for it. */
    public static final class Result {
        public final int cx;
        public final int cz;
        public final HorizonColumn column;

        Result(int cx, int cz, HorizonColumn column) {
            this.cx = cx;
            this.cz = cz;
            this.column = column;
        }
    }

    private final HorizonSource source;
    private final HorizonCache cache;
    private final Consumer<Throwable> errors;
    private final LinkedBlockingQueue<Long> requests = new LinkedBlockingQueue<>();
    private final Set<Long> requested = ConcurrentHashMap.newKeySet();
    private final ConcurrentLinkedQueue<HorizonColumn> samples = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Result> results = new ConcurrentLinkedQueue<>();
    private final AtomicLong cacheHits = new AtomicLong();
    private final AtomicLong storageReads = new AtomicLong();
    private final Thread thread;
    private volatile boolean opened;
    private volatile boolean closing;

    public HorizonStore(HorizonSource source, Consumer<Throwable> errors) {
        this.source = source;
        this.cache = new HorizonCache(source.cacheDirectory());
        this.errors = errors == null ? failure -> { } : errors;
        this.thread = new Thread(this::run, "RTX Remix horizon loader");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    public HorizonSource source() {
        return source;
    }

    /** Whether the palettes are loaded, so the render thread may sample against them. */
    public boolean isOpen() {
        return opened;
    }

    public HorizonPalette states() {
        return cache.states();
    }

    public HorizonPalette biomes() {
        return cache.biomes();
    }

    /** Asks for a column; answered once through {@link #poll}, or twice on a stale hit. */
    public void request(int cx, int cz) {
        long key = key(cx, cz);
        if (requested.add(key)) requests.add(key);
    }

    /** Drops a request that has not been served yet. */
    public void cancel(int cx, int cz) {
        requested.remove(key(cx, cz));
    }

    /** Requests waiting or being served. */
    public int outstanding() {
        return requested.size();
    }

    /** Persists a column the client sampled; it replaces whatever the cache held. */
    public void persist(HorizonColumn column) {
        samples.add(column);
    }

    public Result poll() {
        return results.poll();
    }

    public long cacheHits() {
        return cacheHits.get();
    }

    public long storageReads() {
        return storageReads.get();
    }

    /** Stops the loader after it writes everything back; waits briefly for it. */
    public void close() {
        closing = true;
        thread.interrupt();
        try {
            thread.join(CLOSE_WAIT_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void run() {
        try {
            cache.open();
            opened = true;
            long lastFlush = System.nanoTime();
            while (!closing) {
                drainSamples();
                Long key;
                try {
                    key = requests.poll(1, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    if (closing) break;
                    continue;
                }
                if (key != null) serve(key);
                long now = System.nanoTime();
                if (now - lastFlush >= FLUSH_INTERVAL_NANOS && cache.hasUnsavedChanges()) {
                    cache.flush();
                    lastFlush = now;
                }
            }
        } catch (Throwable failure) {
            errors.accept(failure);
        } finally {
            try {
                drainSamples();
                cache.close();
            } catch (Throwable failure) {
                errors.accept(failure);
            }
        }
    }

    private void drainSamples() {
        HorizonColumn sample;
        while ((sample = samples.poll()) != null) {
            cache.put(sample);
        }
    }

    private void serve(long key) {
        if (!requested.contains(key)) return;
        int cx = (int) (key >> 32);
        int cz = (int) key;
        // A sample persisted while the loader waited for this request is newer
        // than anything stored; without this the request missed it and the
        // column stayed a hole.
        drainSamples();
        try {
            HorizonColumn cached = cache.get(cx, cz);
            if (cached != null) {
                cacheHits.incrementAndGet();
                results.add(new Result(cx, cz, cached));
                if (source.canReadStorage()
                        && HorizonCachePolicy.isStale(cached.stamp, source.storageStamp(cx, cz))) {
                    HorizonColumn fresh = readStorage(cx, cz);
                    if (fresh != null) {
                        cache.put(fresh);
                        if (!fresh.sameSurface(cached)) results.add(new Result(cx, cz, fresh));
                    }
                }
                return;
            }
            HorizonColumn fresh = source.canReadStorage() ? readStorage(cx, cz) : null;
            if (fresh != null) cache.put(fresh);
            results.add(new Result(cx, cz, fresh));
        } catch (Throwable failure) {
            if (closing) return;
            errors.accept(failure);
            results.add(new Result(cx, cz, null));
        } finally {
            requested.remove(key);
        }
    }

    private HorizonColumn readStorage(int cx, int cz) throws Exception {
        storageReads.incrementAndGet();
        return source.readStorage(cx, cz, cache.states(), cache.biomes());
    }

    static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }
}
