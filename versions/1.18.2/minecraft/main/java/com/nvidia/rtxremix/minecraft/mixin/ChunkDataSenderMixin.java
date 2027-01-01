/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.PlayerChunkBacklog;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.terrain.LocalChunkBatchPacing;
import com.nvidia.rtxremix.minecraft.terrain.PacedUnloadQueue;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Makes the integrated server deliver chunks to the local client in paced,
 * nearest-first batches instead of the moment each is ready, and its chunk
 * unloads a budgeted few per tick instead of a whole trailing row.
 *
 * <p>This version has no per-player chunk sender: {@code playerLoadedChunk} writes the
 * data and starts tracking the column's entities on the spot. For the local connection
 * that whole step is put off, so the payload carries every change up to the send, and
 * block updates written meanwhile reach a client that does not hold the column and drops
 * them. Remote connections keep vanilla's immediate send. The batch is sized by
 * {@link LocalChunkBatchPacing} from the render thread's measured apply cost.
 *
 * <p>Unloads vanilla would write the moment a column leaves the player's view are queued
 * instead and drained ahead of each tick's chunk batch. Re-adding a column cancels its
 * queued unload: the data about to follow reloads the client's copy in place. Until that
 * data is written the copy is remembered as held, and an unload is queued again if the
 * column leaves the view first. A queued column whose chebyshev distance from the player
 * has reached the client ring's radius is sent that tick whatever the budget: the client
 * ignores an unload for a column beyond its ring and would keep the stale column until
 * its slot is reused. A player leaving the level takes vanilla's path for every column,
 * and the queues are dropped.
 *
 * <p>The gate is {@code MinecraftRuntime.isRtxEnabled()} alone, the same master flag
 * {@code SectionBuilderMixin} and {@code ClientLightSnapshotPolicy} use, read here
 * from the integrated-server thread (the field is volatile for that). It does not
 * consult the renderer: chunk deserialization is render-thread work whether or not
 * Remix came up. Toggling RTX off mid-backlog sends everything still queued on the next
 * server tick, alongside the world-renderer reload the toggle already schedules.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkDataSenderMixin {
    @Shadow
    protected abstract ChunkHolder getVisibleChunkIfPresent(long pos);

    @Shadow
    protected abstract void playerLoadedChunk(
            ServerPlayer player, MutableObject<ClientboundLevelChunkWithLightPacket> packet, LevelChunk chunk);

    private final Map<ServerPlayer, PlayerChunkBacklog> rtxremix$backlogs = new HashMap<>();
    /** The player vanilla is taking out of this level; its columns bypass the queues. */
    private ServerPlayer rtxremix$leaving;
    private boolean rtxremix$sending;

    @Inject(method = "playerLoadedChunk", at = @At("HEAD"), cancellable = true)
    private void rtxremix$queueLocalChunk(
            ServerPlayer player,
            MutableObject<ClientboundLevelChunkWithLightPacket> packet,
            LevelChunk chunk,
            CallbackInfo ci) {
        if (rtxremix$sending || !player.connection.connection.isMemoryConnection()) {
            return;
        }
        long key = chunk.getPos().toLong();
        if (!LocalChunkBatchPacing.ENABLED || !MinecraftRuntime.isRtxEnabled()) {
            PlayerChunkBacklog backlog = rtxremix$backlogs.get(player);
            if (backlog != null) {
                backlog.unloads.cancelForResend(key);
                backlog.unloads.markSent(key);
                backlog.pending.remove(key);
            }
            return;
        }
        PlayerChunkBacklog backlog = rtxremix$backlogs.computeIfAbsent(player, ignored -> new PlayerChunkBacklog());
        backlog.unloads.cancelForResend(key);
        backlog.pending.add(key);
        ci.cancel();
    }

    /** Drops a column the client never got, and queues the unload of one it holds. */
    @WrapOperation(
            method = "updateChunkTracking",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;untrackChunk(Lnet/minecraft/world/level/ChunkPos;)V"))
    private void rtxremix$queueLocalUnload(ServerPlayer player, ChunkPos pos, Operation<Void> original) {
        if (player == rtxremix$leaving || !player.connection.connection.isMemoryConnection()) {
            original.call(player, pos);
            return;
        }
        long key = pos.toLong();
        PlayerChunkBacklog backlog = rtxremix$backlogs.get(player);
        if (backlog != null) {
            boolean pending = backlog.pending.remove(key);
            backlog.unloads.dropPending(key, pending && player.isAlive());
            if (pending) {
                return;
            }
        }
        if (!LocalChunkBatchPacing.UNLOAD_ENABLED || !MinecraftRuntime.isRtxEnabled()) {
            original.call(player, pos);
        } else if (player.isAlive()) {
            rtxremix$backlogs.computeIfAbsent(player, ignored -> new PlayerChunkBacklog()).unloads.enqueue(key);
        }
    }

    @Inject(method = "updatePlayerStatus", at = @At("HEAD"))
    private void rtxremix$beforeStatusChange(ServerPlayer player, boolean added, CallbackInfo ci) {
        rtxremix$backlogs.remove(player);
        rtxremix$leaving = added ? null : player;
    }

    @Inject(method = "updatePlayerStatus", at = @At("RETURN"))
    private void rtxremix$afterStatusChange(ServerPlayer player, boolean added, CallbackInfo ci) {
        rtxremix$leaving = null;
    }

    @Inject(method = "tick()V", at = @At("RETURN"))
    private void rtxremix$drainBacklogs(CallbackInfo ci) {
        rtxremix$backlogs.forEach((player, backlog) -> {
            rtxremix$drainUnloads(player, backlog.unloads);
            rtxremix$sendBatch(player, backlog.pending, backlog.unloads);
        });
    }

    /** Unloads go ahead of the chunk batch, so neither waits for the other's budget. */
    private void rtxremix$drainUnloads(ServerPlayer player, PacedUnloadQueue unloads) {
        if (unloads.size() == 0) {
            // The gauge must follow cancellations that emptied the queue since the last drain.
            LocalChunkBatchPacing.recordUnloadBatch(0, 0);
            return;
        }
        LongConsumer send = key -> player.connection.send(
                new ClientboundForgetLevelChunkPacket(ChunkPos.getX(key), ChunkPos.getZ(key)));
        if (!MinecraftRuntime.isRtxEnabled()) {
            // Counted so the totals stay right; the terrain counters that read them are
            // off with capture, so the flush shows in the first frame after it returns.
            LocalChunkBatchPacing.recordUnloadBatch(unloads.drainAll(send), 0);
            return;
        }
        ChunkPos centre = player.chunkPosition();
        int ringRadius = LocalChunkBatchPacing.clientRingRadius(player.server.getPlayerList().getViewDistance());
        int sent = unloads.drain(
                LocalChunkBatchPacing.unloadBatchSize(unloads.size()),
                key -> centre.getChessboardDistance(new ChunkPos(key)) >= ringRadius,
                send);
        LocalChunkBatchPacing.recordUnloadBatch(sent, unloads.size());
    }

    private void rtxremix$sendBatch(ServerPlayer player, LongSet pending, PacedUnloadQueue unloads) {
        if (pending.isEmpty()) {
            LocalChunkBatchPacing.recordBatch(0, 0);
            return;
        }
        ChunkPos centre = player.chunkPosition();
        int batch = MinecraftRuntime.isRtxEnabled()
                ? LocalChunkBatchPacing.batchSize(pending.size()) : pending.size();
        List<LevelChunk> selected = LocalChunkBatchPacing.takeNearest(pending, batch,
                key -> {
                    ChunkHolder holder = getVisibleChunkIfPresent(key);
                    // Vanilla sends a column the moment it starts ticking. One that stopped ticking while it
                    // waited here must still go out: a hole beside the camera hides all terrain behind it.
                    return holder == null ? null : holder.getFullChunkFuture()
                            .getNow(ChunkHolder.UNLOADED_LEVEL_CHUNK).left().orElse(null);
                },
                chunk -> chunk.getPos().toLong(),
                chunk -> {
                    int dx = chunk.getPos().x - centre.x;
                    int dz = chunk.getPos().z - centre.z;
                    return dx * dx + dz * dz;
                });
        rtxremix$sending = true;
        try {
            for (LevelChunk chunk : selected) {
                unloads.markSent(chunk.getPos().toLong());
                playerLoadedChunk(player, new MutableObject<>(), chunk);
            }
        } finally {
            rtxremix$sending = false;
        }
        LocalChunkBatchPacing.recordBatch(selected.size(), pending.size());
    }
}
