/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.mixin.ChannelAccessor;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Connects {@link RealisticSound} to this Minecraft version. Client thread, except {@link #release}. */
public final class MinecraftSoundscape implements AcousticWorld {
    private static final Logger LOGGER = LoggerFactory.getLogger(MinecraftSoundscape.class);
    private static final MinecraftSoundscape WORLD = new MinecraftSoundscape();
    private static final RealisticSound SOUND = new RealisticSound(new OpenAlEfx());
    private static boolean prepared;
    private static boolean blocked;

    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final Reference2IntOpenHashMap<BlockState> cells = new Reference2IntOpenHashMap<>();
    private ClientLevel level;
    /** The chunk of the last cell read, kept for one tick: a ray stays in a chunk for many cells. */
    private LevelChunk chunk;
    private int chunkX;
    private int chunkZ;

    private MinecraftSoundscape() {
        cells.defaultReturnValue(-1);
    }

    private static void prepare() {
        prepared = true;
        SoundSettings.loadSaved(MinecraftPlatform.services().configDirectory().resolve("rtxremix.json"));
        String other = OtherSoundMods.find();
        if (other != null) {
            blocked = true;
            LOGGER.info("Realistic sound is off: the mod {} already does it", other);
        }
    }

    public static void tick(Map<SoundInstance, ChannelAccess.ChannelHandle> playing, Executor soundThread) {
        if (!prepared) {
            prepare();
        }
        if (blocked) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        Camera camera = client.gameRenderer.mainCamera();
        WORLD.chunk = null;
        if (client.level != WORLD.level) {
            WORLD.level = client.level;
            SOUND.leaveWorld();
        }
        if (client.level == null || !camera.isInitialized()) {
            return;
        }
        Vec3 ear = camera.position();
        if (!SOUND.beginTick(WORLD, ear.x, ear.y, ear.z)) {
            return;
        }
        for (Map.Entry<SoundInstance, ChannelAccess.ChannelHandle> entry : playing.entrySet()) {
            SoundInstance sound = entry.getKey();
            ChannelAccess.ChannelHandle handle = entry.getValue();
            if (isPositional(sound) && !handle.isStopped()) {
                SOUND.voice(handle, sound.getX(), sound.getY(), sound.getZ(), runner(handle));
            }
        }
        SOUND.endTick(soundThread);
        WORLD.chunk = null;
    }

    public static void started(SoundInstance sound, ChannelAccess.ChannelHandle handle) {
        if (handle != null && isPositional(sound) && Minecraft.getInstance().isSameThread()) {
            SOUND.started(handle, sound.getX(), sound.getY(), sound.getZ(), runner(handle));
        }
    }

    /** Called when Minecraft closes the sound device. */
    public static void release() {
        SOUND.release();
    }

    private static boolean isPositional(SoundInstance sound) {
        return RealisticSound.isPositional(sound.getSource().name(), sound.isRelative(),
                sound.getAttenuation() != SoundInstance.Attenuation.NONE);
    }

    private static RealisticSound.SourceRunner runner(ChannelAccess.ChannelHandle handle) {
        return task -> handle.execute(channel -> task.accept(((ChannelAccessor) channel).rtxremix$source()));
    }

    @Override
    public int sample(int x, int y, int z) {
        if (chunk == null || chunkX != x >> 4 || chunkZ != z >> 4) {
            chunkX = x >> 4;
            chunkZ = z >> 4;
            chunk = level.getChunk(chunkX, chunkZ);
        }
        // An unloaded chunk reads as air.
        BlockState state = chunk.getBlockState(cursor.set(x, y, z));
        int cell = cells.getInt(state);
        if (cell < 0) {
            cell = classify(state);
            cells.put(state, cell);
        }
        return cell;
    }

    private int classify(BlockState state) {
        if (state.isAir()) {
            return EMPTY;
        }
        FluidState fluid = state.getFluidState();
        int liquid = fluid.is(FluidTags.WATER) ? WATER : fluid.is(FluidTags.LAVA) ? LAVA : EMPTY;
        // A shape that depends on where the block stands is measured again for each ray.
        boolean dynamic = state.getBlock().hasDynamicShape();
        if (!dynamic && state.getCollisionShape(level, cursor).isEmpty()) {
            return liquid;
        }
        AcousticMaterial material = state.getBlock() instanceof LeavesBlock
                ? AcousticMaterial.LEAVES
                : AcousticMaterial.ofSoundName(soundName(state));
        return liquid | AcousticWorld.solid(material,
                !dynamic && state.isCollisionShapeFullBlock(level, cursor));
    }

    private static String soundName(BlockState state) {
        return state.getSounds().map(sounds -> sounds.identifier().getPath()).orElse("stone");
    }

    @Override
    public double partialLength(int x, int y, int z,
            double ax, double ay, double az, double bx, double by, double bz) {
        cursor.set(x, y, z);
        VoxelShape shape = level.getBlockState(cursor).getCollisionShape(level, cursor);
        Vec3 from = new Vec3(ax, ay, az);
        Vec3 to = new Vec3(bx, by, bz);
        HitResult in = shape.clip(from, to, cursor);
        HitResult out = in == null ? null : shape.clip(to, from, cursor);
        return out == null ? 0.0 : in.getLocation().distanceTo(out.getLocation());
    }
}
