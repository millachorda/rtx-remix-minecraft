/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Room reverb, occlusion, liquids and air absorption for Minecraft's own sounds. World reads and
 * maths happen on the client thread, a bounded amount per tick; the sound thread only receives
 * finished numbers. Everything here except {@link #release} belongs to the client thread.
 */
public final class RealisticSound {
    /** Runs a task on the sound thread with the OpenAL source of one sound, if it still plays. */
    public interface SourceRunner {
        void run(IntConsumer task);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(RealisticSound.class);
    /** {@code -Drtxremix.sound.log=true} writes what is sent to OpenAL and its cost to the log. */
    private static final boolean LOG = Boolean.getBoolean("rtxremix.sound.log");
    private static final int LOG_TICKS = 40;

    private static final int RETRACE_TICKS = 4;
    /** While neither end moves, only a changed block can matter, and that can wait a second. */
    private static final int STILL_RETRACE_TICKS = 20;
    private static final double STILL_DISTANCE_SQUARED = 0.05 * 0.05;
    private static final int REVERB_TICKS = 4;
    private static final double SOURCE_SMOOTHING = 0.35;
    private static final double ROOM_SMOOTHING = 0.1;
    /** Changes too small to hear: while a value is moving, and once it has arrived. */
    private static final double SOURCE_TOLERANCE = 0.01;
    private static final double SETTLED_TOLERANCE = 0.002;
    /** New sounds traced at once in one tick; the rest start plain and are picked up by the next. */
    private static final int MAX_NEW_TRACES = 16;

    private static final class Voice {
        double x;
        double y;
        double z;
        SourceRunner runner;
        SourceParams current;
        SourceParams target;
        SourceParams sent;
        int seen;
        int traced;
        double tracedX;
        double tracedY;
        double tracedZ;
        double tracedLx;
        double tracedLy;
        double tracedLz;

        boolean still(double lx, double ly, double lz) {
            return squared(x - tracedX, y - tracedY, z - tracedZ)
                    + squared(lx - tracedLx, ly - tracedLy, lz - tracedLz) < STILL_DISTANCE_SQUARED;
        }

        private static double squared(double x, double y, double z) {
            return x * x + y * y + z * z;
        }
    }

    private final Efx efx;
    private final Map<Object, Voice> voices = new IdentityHashMap<>();
    private final SoundPath path = new SoundPath();
    private volatile EfxOutput output;
    private int level = SoundSettings.OFF;
    private RoomProbe probe;
    private ReverbParams room;
    private ReverbParams sentRoom;
    private int sentEcho;
    private int tick;
    private int tracesLeft;
    private AcousticWorld world;
    private double lx;
    private double ly;
    private double lz;

    private long tickNanos;
    private long logNanos;
    private long logMaxNanos;
    private int logTraces;

    RealisticSound(Efx efx) {
        this.efx = efx;
        this.output = new EfxOutput(efx);
    }

    /**
     * Whether a sound comes from a place in the world. Music, interface and speech never do;
     * any other category, records included, does when the sound itself has a position.
     */
    public static boolean isPositional(String category, boolean relative, boolean attenuated) {
        return attenuated && !relative && !category.equals("MUSIC") && !category.equals("UI")
                && !category.equals("VOICE");
    }

    /**
     * Starts a tick with the listener's position. Returns false when there is nothing to do, and
     * the caller then skips {@link #voice} and {@link #endTick}.
     */
    public boolean beginTick(AcousticWorld world, double x, double y, double z) {
        tick++;
        int wanted = output.failed() ? SoundSettings.OFF : SoundSettings.level();
        if (wanted != level) {
            level = wanted;
            probe = level == SoundSettings.OFF ? null
                    : level == SoundSettings.LOW ? new RoomProbe(24, 32.0) : new RoomProbe(48, 48.0);
            if (level == SoundSettings.OFF) {
                goQuiet();
            }
        }
        if (level == SoundSettings.OFF) {
            return false;
        }
        long start = System.nanoTime();
        this.world = world;
        lx = x;
        ly = y;
        lz = z;
        tracesLeft = MAX_NEW_TRACES;
        boolean first = !probe.ready();
        // The whole sphere at once the first time, so that a sound on joining has its room.
        probe.advance(world, x, y, z, first ? Integer.MAX_VALUE : level == SoundSettings.LOW ? 2 : 4);
        ReverbParams target = probe.reverb(AcousticWorld.liquidAt(world, x, y, z));
        room = room == null || first ? target : room.towards(target, ROOM_SMOOTHING);
        tickNanos += System.nanoTime() - start;
        return true;
    }

    /** Leaves every playing sound as Minecraft made it and forgets it. */
    private void goQuiet() {
        for (Voice voice : voices.values()) {
            send(voice, SourceParams.NEUTRAL);
        }
        leaveWorld();
    }

    /** Forgets the sounds and the room; for when there is no world. */
    public void leaveWorld() {
        voices.clear();
        world = null;
        room = null;
        if (probe != null) {
            probe = null;
            level = SoundSettings.OFF;
        }
    }

    /**
     * A sound about to start. Its filters are queued here, ahead of Minecraft's own play call, so
     * it never starts unfiltered.
     */
    public void started(Object key, double x, double y, double z, SourceRunner runner) {
        if (world == null || level == SoundSettings.OFF || tracesLeft <= 0 || output.failed()) {
            return;
        }
        tracesLeft--;
        long start = System.nanoTime();
        voice(key, x, y, z, runner);
        tickNanos += System.nanoTime() - start;
    }

    /**
     * Reports one playing positional sound; called for each of them between begin and end.
     *
     * @param key one object per play; a sound that plays again needs a new one
     */
    public void voice(Object key, double x, double y, double z, SourceRunner runner) {
        Voice voice = voices.get(key);
        if (voice == null) {
            voice = new Voice();
            voice.runner = runner;
            voice.x = x;
            voice.y = y;
            voice.z = z;
            voices.put(key, voice);
            trace(voice);
            voice.current = voice.target;
            send(voice, voice.current);
        }
        voice.x = x;
        voice.y = y;
        voice.z = z;
        voice.seen = tick;
    }

    private void trace(Voice voice) {
        voice.target = path.trace(world, lx, ly, lz, voice.x, voice.y, voice.z, level == SoundSettings.HIGH);
        voice.traced = tick;
        voice.tracedX = voice.x;
        voice.tracedY = voice.y;
        voice.tracedZ = voice.z;
        voice.tracedLx = lx;
        voice.tracedLy = ly;
        voice.tracedLz = lz;
        logTraces++;
    }

    private void send(Voice voice, SourceParams params) {
        voice.sent = params;
        EfxOutput out = output;
        voice.runner.run(source -> out.applySource(source, params));
    }

    /** Moves every sound towards its target and hands audible changes to the sound thread. */
    public void endTick(Executor soundThread) {
        long start = System.nanoTime();
        int budget = level == SoundSettings.LOW ? 4 : 8;
        // The voices traced longest ago go first, so a crowd shares the budget evenly.
        for (int age = 3 * RETRACE_TICKS; age >= RETRACE_TICKS && budget > 0; age -= RETRACE_TICKS) {
            for (Voice voice : voices.values()) {
                if (budget > 0 && voice.seen == tick && tick - voice.traced >= age
                        && (tick - voice.traced >= STILL_RETRACE_TICKS || !voice.still(lx, ly, lz))) {
                    trace(voice);
                    budget--;
                }
            }
        }
        for (Iterator<Voice> all = voices.values().iterator(); all.hasNext();) {
            Voice voice = all.next();
            if (voice.seen != tick) {
                all.remove();
                continue;
            }
            voice.current = voice.current.near(voice.target, SETTLED_TOLERANCE)
                    ? voice.target : voice.current.towards(voice.target, SOURCE_SMOOTHING);
            if (!voice.current.near(voice.sent,
                    voice.current == voice.target ? SETTLED_TOLERANCE : SOURCE_TOLERANCE)) {
                send(voice, voice.current);
            }
        }
        int echo = SoundSettings.echo();
        if (!voices.isEmpty() && (sentRoom == null || tick % REVERB_TICKS == 0)
                && (sentRoom == null || echo != sentEcho || !room.near(sentRoom))) {
            ReverbParams params = room;
            EfxOutput out = output;
            sentRoom = params;
            sentEcho = echo;
            soundThread.execute(() -> out.applyReverb(params, echo / 100.0));
        }
        tickNanos += System.nanoTime() - start;
        if (LOG) {
            log();
        }
        tickNanos = 0;
    }

    private void log() {
        logNanos += tickNanos;
        logMaxNanos = Math.max(logMaxNanos, tickNanos);
        if (tick % LOG_TICKS != 0) {
            return;
        }
        EfxOutput out = output;
        LOGGER.info(String.format(Locale.ROOT,
                "[sound] at %.0f %.0f %.0f liquid=%d mean=%.1f open=%.2f absorb=%.2f reverb=%s sent=%s "
                        + "voices=%d traces=%d avg=%.1fus max=%.1fus alErrors=%d last=%d",
                lx, ly, lz, AcousticWorld.liquidAt(world, lx, ly, lz), probe.meanDistance, probe.openness,
                probe.absorption, room, sentRoom, voices.size(), logTraces,
                logNanos / 1000.0 / LOG_TICKS, logMaxNanos / 1000.0, out.errors, out.lastError));
        voices.values().forEach(voice -> LOGGER.info("[sound]   source at {} {} {} {}",
                (int) Math.floor(voice.x), (int) Math.floor(voice.y), (int) Math.floor(voice.z), voice.sent));
        logNanos = 0;
        logMaxNanos = 0;
        logTraces = 0;
    }

    /**
     * Deletes the OpenAL objects. Called when Minecraft closes the device, after it deleted its
     * sources; the next sound on a new device creates them again.
     */
    public void release() {
        output.release();
        output = new EfxOutput(efx);
        voices.clear();
        sentRoom = null;
    }
}
