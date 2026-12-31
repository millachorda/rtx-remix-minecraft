/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.terrain.VanillaSectionBuilds;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Canonical section-capture behavior invoked by each loader's compatible
 * {@code SectionCompiler} mixin.
 */
public final class SectionBuildCapture {
    private static final ThreadLocal<ProfileScope> TRACY_OUTER = new ThreadLocal<>();
    private static final ThreadLocal<ProfileScope> TRACY_BLOCK_LOOP = new ThreadLocal<>();
    private static final ThreadLocal<BlockDataQueue.CaptureToken> CAPTURE_TOKEN =
            new ThreadLocal<>();

    /**
     * Whether this compile is capturing for Remix, latched once at HEAD.
     *
     * <p>{@code rtxEnabled} is volatile so worker threads see a toggle promptly.
     * Latching keeps a section wholly in either the Remix or vanilla path.
     */
    private static final ThreadLocal<Boolean> CAPTURE_FOR_BUILD =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    /**
     * Whether the last compile on this thread captured geometry for Remix while
     * suppressing vanilla's; read by the compile task right after the compile
     * returns, see {@link #takeCapturedGeometry}.
     */
    private static final ThreadLocal<Boolean> CAPTURED_GEOMETRY =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    private SectionBuildCapture() {
    }

    /** Begins one section compilation on the current worker thread. */
    public static void begin(
            SectionPos sectionPos,
            RenderSectionRegion renderRegion,
            BlockStateModelSet blockModels,
            BlockColors blockColors,
            boolean cutoutLeaves) {
        CAPTURED_GEOMETRY.set(Boolean.FALSE);
        boolean capturing = VanillaSectionBuilds.beginBuild(MinecraftRuntime::isRtxEnabled);
        CAPTURE_FOR_BUILD.set(capturing);
        if (!capturing) {
            return;
        }

        CAPTURE_TOKEN.set(BlockDataQueue.beginCapture(sectionPos.getX(), sectionPos.getZ()));
        TRACY_OUTER.set(ProfileScope.begin("SectionBuilder"));
        TRACY_BLOCK_LOOP.set(null);

        if (renderRegion == null) {
            return;
        }

        BlockTextureManager textures = null;
        RemixRenderer renderer = MinecraftRuntime.renderer();
        if (renderer != null) {
            textures = renderer.getTextureManager();
        }

        BlockQuadEmitter.threadLocal().beginSection(
                sectionPos, textures, blockModels, blockColors, cutoutLeaves);
        TRACY_BLOCK_LOOP.set(ProfileScope.begin("block loop"));
    }

    /** Returns the capture decision latched for this section compilation. */
    public static boolean isCapturing() {
        return CAPTURE_FOR_BUILD.get();
    }

    /**
     * Reads one block of the section loop and captures it. Vanilla's loop
     * reads every position, air included, exactly once through the region, so
     * this sees the same blocks 1.21.1's opacity call did; the returned state
     * is vanilla's, unchanged.
     */
    public static BlockState captureBlock(RenderSectionRegion region, BlockPos pos) {
        BlockState state = region.getBlockState(pos);
        BlockQuadEmitter emitter = BlockQuadEmitter.current();
        if (emitter != null && emitter.isActive()) {
            emitter.processBlock(state, region, pos, state.isSolidRender());
            if (BlockQuadEmitter.getRenderTypeCached(state) == RenderShape.MODEL) {
                emitter.emitBlock(state, pos, region);
            }
        }
        return state;
    }

    /** Suppresses vanilla block geometry only for a Remix capture build. */
    public static RenderShape renderShapeForVanilla(BlockState state) {
        return isCapturing()
                ? RenderShape.INVISIBLE
                : BlockQuadEmitter.getRenderTypeCached(state);
    }

    /**
     * Whether a loader's custom fluid renderer may run. A capture build emits
     * every fluid through {@link #renderFluid}, as 1.21.1 bypassed the
     * loader's fluid hook together with vanilla's liquid renderer.
     */
    public static boolean allowCustomFluidRenderer() {
        return !isCapturing();
    }

    /** Captures a fluid or delegates to vanilla when capture is disabled. */
    public static void renderFluid(
            FluidRenderer fluidRenderer,
            BlockAndTintGetter world,
            BlockPos pos,
            FluidRenderer.Output output,
            BlockState blockState,
            FluidState fluidState) {
        if (isCapturing()) {
            BlockQuadEmitter emitter = BlockQuadEmitter.threadLocal();
            if (emitter.isActive()) {
                emitter.emitFluid(pos, world, fluidState);
            }
        } else {
            fluidRenderer.tesselate(world, pos, output, blockState, fluidState);
        }
    }

    /** Completes one section compilation and publishes its captured data. */
    public static void end(SectionPos sectionPos) {
        try {
            BlockQuadEmitter emitter = BlockQuadEmitter.threadLocal();
            if (!emitter.isActive()) {
                return;
            }

            ProfileScope blockScope = TRACY_BLOCK_LOOP.get();
            if (blockScope != null) {
                blockScope.close();
            }

            SectionBlockData blockData = emitter.finishSection(sectionPos);
            CAPTURED_GEOMETRY.set(blockData.meshData() != null && !blockData.meshData().isEmpty());
            BlockDataQueue.enqueue(blockData, CAPTURE_TOKEN.get());
        } finally {
            ProfileScope outerScope = TRACY_OUTER.get();
            if (outerScope != null) {
                outerScope.close();
            }
            TRACY_OUTER.remove();
            TRACY_BLOCK_LOOP.remove();
            CAPTURE_TOKEN.remove();
            VanillaSectionBuilds.endBuild(isCapturing());
            CAPTURE_FOR_BUILD.remove();
        }
    }

    /**
     * Returns, and clears, whether the compile that just returned on this
     * thread captured geometry vanilla never meshed. Vanilla's compile task
     * stores a section with no meshed layers and no block entities as
     * {@code CompiledSectionMesh.EMPTY}, which sees through every face; a
     * capture build has no meshed layers by construction, so the task keeps
     * the compiled mesh, and with it the section's real visibility, when this
     * is true, as vanilla would have for the layers it was denied.
     */
    public static boolean takeCapturedGeometry() {
        boolean captured = CAPTURED_GEOMETRY.get();
        CAPTURED_GEOMETRY.set(Boolean.FALSE);
        return captured;
    }
}
