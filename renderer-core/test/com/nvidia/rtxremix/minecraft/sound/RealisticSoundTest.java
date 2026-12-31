/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.minecraft.settings.RtxSettings;
import com.nvidia.rtxremix.minecraft.settings.RtxSettingsStore;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RealisticSoundTest {
    /** Keeps copies where OpenAL does, and refuses to delete a slot that a source still uses. */
    private static final class FakeEfx implements Efx {
        boolean supported = true;
        int failWith;
        int next = 1;
        int pending;
        final Set<Integer> alive = new HashSet<>();
        final Map<Integer, Integer> slotOfSource = new HashMap<>();
        final Map<Integer, SourceParams> sources = new HashMap<>();
        final List<SourceParams> history = new ArrayList<>();
        final List<ReverbParams> reverbs = new ArrayList<>();
        double slotGain;

        private int create() {
            alive.add(next);
            return next++;
        }

        private void delete(int id) {
            if (slotOfSource.containsValue(id)) {
                pending = 0xA004;
            } else if (!alive.remove(id)) {
                pending = 0xA001;
            }
        }

        @Override public boolean supported() { return supported; }
        @Override public int createSlot() { return create(); }
        @Override public int createReverb() { return create(); }
        @Override public int createFilter() { return create(); }
        @Override public void deleteSlot(int slot) { delete(slot); }
        @Override public void deleteReverb(int reverb) { delete(reverb); }
        @Override public void deleteFilter(int filter) { delete(filter); }

        @Override
        public void applyReverb(int slot, int reverb, ReverbParams params, double echo) {
            use(slot, reverb);
            reverbs.add(params);
            slotGain = params.level() * echo;
        }

        @Override
        public void applySource(int source, int slot, int filter, SourceParams params) {
            use(slot, filter);
            slotOfSource.put(source, slot);
            sources.put(source, params);
            history.add(params);
            if (failWith != 0) {
                pending = failWith;
            }
        }

        private void use(int... ids) {
            for (int id : ids) {
                if (!alive.contains(id)) {
                    pending = 0xA001;
                }
            }
        }

        @Override
        public int error() {
            int error = pending;
            pending = 0;
            return error;
        }
    }

    private final FakeEfx efx = new FakeEfx();
    private final RealisticSound sound = new RealisticSound(efx);
    private final Queue<Runnable> soundThread = new ArrayDeque<>();
    private final Object bell = new Object();

    @BeforeEach
    @AfterEach
    void defaults() {
        SoundSettings.setLevel(SoundSettings.HIGH);
        SoundSettings.setEcho(SoundSettings.DEFAULT_ECHO);
    }

    private RealisticSound.SourceRunner source(int id) {
        return task -> soundThread.add(() -> task.accept(id));
    }

    private void drain() {
        while (!soundThread.isEmpty()) {
            soundThread.remove().run();
        }
    }

    private void tick(AcousticWorld world, int times) {
        for (int i = 0; i < times; i++) {
            if (sound.beginTick(world, 0.5, 0.5, 0.5)) {
                sound.voice(bell, 8.5, 0.5, 0.5, source(7));
                sound.endTick(soundThread::add);
            }
            drain();
        }
    }

    @Test
    void theClientThreadNeverCallsOpenAl() {
        assertTrue(sound.beginTick(TestWorld.field(), 0.5, 0.5, 0.5));
        sound.voice(bell, 8.5, 0.5, 0.5, source(7));
        sound.endTick(soundThread::add);
        assertTrue(efx.alive.isEmpty());
        assertFalse(soundThread.isEmpty());
        drain();
        assertEquals(3, efx.alive.size());
    }

    @Test
    void aSoundStartsWithItsFinalFilter() {
        TestWorld walled = TestWorld.wall(TestWorld.STONE, 2);
        assertTrue(sound.beginTick(walled, 0.5, 0.5, 0.5));
        sound.endTick(soundThread::add);
        sound.started(bell, 8.5, 0.5, 0.5, source(7));
        assertEquals(1, soundThread.size());
        drain();
        assertTrue(efx.sources.get(7).gainHf() < 0.1);
        tick(walled, 10);
        assertEquals(1, efx.history.size(), "nothing changed, so nothing more is sent");
    }

    @Test
    void aWallAppearsSmoothly() {
        TestWorld world = new TestWorld((x, y, z) -> 0);
        tick(world, 8);
        efx.history.clear();
        world.cells = TestWorld.wall(TestWorld.STONE, 3).cells;
        SourceParams before = efx.sources.get(7);
        tick(world, 40);
        assertTrue(efx.history.size() > 4);
        double previous = before.gain();
        for (SourceParams step : efx.history) {
            assertTrue(step.gain() <= previous && previous - step.gain() < 0.3, "no jump");
            previous = step.gain();
        }
        SourceParams target = new SoundPath().trace(world, 0.5, 0.5, 0.5, 8.5, 0.5, 0.5, true);
        assertTrue(efx.sources.get(7).near(target, 0.005));
    }

    @Test
    void theRoomChangesSmoothly() {
        TestWorld world = TestWorld.room(12, 8, TestWorld.STONE);
        tick(world, 1);
        double cave = efx.reverbs.get(0).level();
        world.cells = TestWorld.field().cells;
        tick(world, 200);
        double previous = cave;
        for (ReverbParams step : efx.reverbs) {
            assertTrue(Math.abs(step.level() - previous) < 0.35);
            previous = step.level();
        }
        assertTrue(previous < 0.06);
        assertTrue(efx.reverbs.size() < 50, "a slow change needs few updates: " + efx.reverbs.size());
    }

    @Test
    void echoStrengthScalesTheSlot() {
        TestWorld cave = TestWorld.room(12, 8, TestWorld.STONE);
        SoundSettings.setEcho(100);
        tick(cave, 8);
        double full = efx.slotGain;
        SoundSettings.setEcho(50);
        tick(cave, 8);
        assertEquals(full / 2.0, efx.slotGain, 0.01);
        SoundSettings.setEcho(0);
        tick(cave, 8);
        assertEquals(0.0, efx.slotGain);
    }

    @Test
    void turningItOffGivesTheSoundsBack() {
        TestWorld walled = TestWorld.wall(TestWorld.STONE, 2);
        tick(walled, 2);
        SoundSettings.setLevel(SoundSettings.OFF);
        tick(walled, 1);
        assertEquals(SourceParams.NEUTRAL, efx.sources.get(7));
        walled.samples = 0;
        tick(walled, 5);
        assertEquals(0, walled.samples, "off costs nothing");
        SoundSettings.setLevel(SoundSettings.LOW);
        tick(walled, 1);
        assertTrue(efx.sources.get(7).gainHf() < 0.1);
    }

    @Test
    void musicInterfaceAndSpeechAreNeverTouched() {
        for (String category : List.of("MUSIC", "UI", "VOICE")) {
            assertFalse(RealisticSound.isPositional(category, false, true), category);
        }
        for (String category : List.of("RECORDS", "MASTER", "AMBIENT", "BLOCKS")) {
            assertFalse(RealisticSound.isPositional(category, true, true), category + " relative");
            assertFalse(RealisticSound.isPositional(category, false, false), category + " without attenuation");
            assertTrue(RealisticSound.isPositional(category, false, true), category + " in the world");
        }
    }

    @Test
    void everyObjectIsReleasedAndANewDeviceStartsClean() {
        for (int reload = 0; reload < 3; reload++) {
            tick(TestWorld.room(4, 2, TestWorld.STONE), 6);
            assertEquals(3, efx.alive.size());
            efx.slotOfSource.clear(); // Minecraft deletes its sources before the device closes
            sound.release();
            assertTrue(efx.alive.isEmpty());
            assertEquals(0, efx.error());
        }
    }

    @Test
    void aTaskLeftOverFromAClosedDeviceDoesNothing() {
        assertTrue(sound.beginTick(TestWorld.field(), 0.5, 0.5, 0.5));
        sound.voice(bell, 8.5, 0.5, 0.5, source(7));
        sound.endTick(soundThread::add);
        sound.release();
        drain();
        assertTrue(efx.alive.isEmpty() && efx.sources.isEmpty());
    }

    @Test
    void withoutEfxItTurnsItselfOffUntilTheNextDevice() {
        efx.supported = false;
        TestWorld world = TestWorld.field();
        tick(world, 2);
        world.samples = 0;
        tick(world, 5);
        assertTrue(efx.alive.isEmpty() && efx.sources.isEmpty());
        assertEquals(0, world.samples);
        efx.supported = true;
        sound.release();
        tick(world, 2);
        assertNotNull(efx.sources.get(7));
    }

    @Test
    void aDeviceThatKeepsFailingIsGivenUp() {
        efx.failWith = 0xA003;
        TestWorld world = new TestWorld((x, y, z) -> 0);
        for (int i = 0; i < 80; i++) {
            Object key = new Object();
            if (sound.beginTick(world, 0.5, 0.5, 0.5)) {
                sound.voice(key, 8.5, 0.5, 0.5, source(i));
                sound.endTick(soundThread::add);
            }
            drain();
        }
        assertTrue(efx.sources.size() <= 51, "gave up after " + efx.sources.size());
    }

    @Test
    void aCrowdStaysInsideTheBudget() {
        TestWorld world = TestWorld.room(12, 8, TestWorld.STONE);
        Object[] keys = new Object[200];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = new Object();
        }
        for (int t = 0; t < 60; t++) {
            world.samples = 0;
            assertTrue(sound.beginTick(world, 0.5, 0.5, 0.5));
            for (int i = 0; i < keys.length; i++) {
                sound.voice(keys[i], i % 20 - 10, 0.5, 5.5, source(i));
            }
            sound.endTick(soundThread::add);
            drain();
            if (t > 0) {
                assertTrue(world.samples < 2500, "samples " + world.samples);
            }
        }
        assertEquals(200, efx.sources.size());
    }

    @Test
    void aStillSceneIsRarelyReadAgain() {
        // Behind the wall only the way to the source is read, never the room.
        int[] behind = new int[1];
        TestWorld world = new TestWorld((x, y, z) -> {
            behind[0] += x > 3 ? 1 : 0;
            return x == 3 ? TestWorld.STONE : 0;
        });
        tick(world, 1);
        int once = behind[0];
        assertTrue(once > 0);
        tick(world, 19);
        assertEquals(once, behind[0]);
        tick(world, 4);
        assertEquals(2 * once, behind[0], "a changed block is noticed within about a second");
    }

    @Test
    void leavingTheWorldForgetsIt() {
        tick(TestWorld.field(), 2);
        sound.leaveWorld();
        sound.started(new Object(), 1.0, 1.0, 1.0, source(9));
        drain();
        assertNull(efx.sources.get(9));
    }

    @Test
    void settingsSurviveARestartWithAndWithoutTheRegistry(@TempDir Path dir) {
        Path file = dir.resolve("rtxremix.json");
        SoundSettings.setLevel(SoundSettings.LOW);
        SoundSettings.setEcho(80);
        new RtxSettingsStore(file).save(new RtxSettings(SoundSettings.settings()));
        defaults();
        SoundSettings.loadSaved(file);
        assertEquals(SoundSettings.LOW, SoundSettings.level());
        assertEquals(80, SoundSettings.echo());
        defaults();
        new RtxSettingsStore(file).load(new RtxSettings(SoundSettings.settings()));
        assertEquals(SoundSettings.LOW, SoundSettings.level());
        assertEquals("rtxremix.settings.value.off", SoundSettings.valueKey(SoundSettings.LEVEL_ID, 0));
        assertNull(SoundSettings.valueKey(SoundSettings.ECHO_ID, 0));
    }

    @Test
    void noOtherSoundModIsFoundWithoutALoader() {
        assertNull(OtherSoundMods.find());
    }
}
