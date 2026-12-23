/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkStorageSectionAccess;
import com.nvidia.rtxremix.minecraft.terrain.capture.RegionBuilderRelease;
import com.nvidia.rtxremix.minecraft.terrain.WorldRendererTerrainAccess;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.oit.OitRenderPassProvider;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.state.level.BlockBreakingRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.Vec3;

/**
 * Reroutes vanilla's world render into the Remix capture while a Remix world is
 * active.
 *
 * <p>Minecraft extracts the frame's render state on the client thread and
 * renders it afterwards from {@code LevelRenderer.render}, which first
 * submits features (entities, block entities, the block-breaking crack,
 * particles) and then executes a frame graph of GPU passes. This mixin hooks
 * the render half.
 *
 * <ul>
 *   <li>Entities and the block-breaking crack are captured where vanilla
 *       submits them, so each model is evaluated once rather than once per
 *       renderer.</li>
 *   <li>Vanilla's terrain groups, particle submit and cloud draws are
 *       skipped, because Remix owns that geometry. None of them leaves state
 *       behind: each draws into a render pass it is handed or opens itself.
 *       Weather is handed over in {@code WeatherEffectRendererMixin}.</li>
 *   <li>Remix terrain recapture is queued onto the section storage that
 *       vanilla's deferred terrain reload creates.</li>
 *   <li>Every vanilla render phase, the section occlusion update and section
 *       compilation are labelled for Tracy and JFR.</li>
 * </ul>
 *
 * <p>Section dirtying, the visible block-entity walk and the per-frame region
 * cache moved to {@code LevelExtractor}; their hooks live with it.
 */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin implements WorldRendererTerrainAccess {
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$renderScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$setupTerrainScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$updateChunksScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$uploadScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$syncRebuildScope = new ThreadLocal<>();
    private static final Direction[] rtxremix$DIRECTIONS = Direction.values();

    @Shadow
    private @Nullable SectionRenderDispatcher sectionRenderDispatcher;

    @Shadow
    private @Nullable ViewArea viewArea;

    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

    @Shadow
    @Final
    LevelRenderState levelRenderState;

    private ProfileScope rtxremix$profilerPhaseScope;
    private String rtxremix$profilerPhaseName;
    private int rtxremix$renderLayerCalls;
    private int rtxremix$renderLayerSkips;
    private int rtxremix$phaseRenderLayerCallsStart;
    private int rtxremix$phaseRenderLayerSkipsStart;
    private int rtxremix$frameEntityCount = -1;
    private int rtxremix$frameBlockEntityCount = -1;
    private int rtxremix$frameBlockBreakingCount = -1;
    private LongSet rtxremix$pendingRemixRecapture = LongSets.emptySet();
    private final QuadInstance rtxremix$damageQuad = new QuadInstance();

    @Override
    public void rtxremix$onNeighbourColumnInvalidated(int cx, int cz) {
        if (viewArea != null) {
            ((BuiltChunkStorageSectionAccess) viewArea).rtxremix$clearNeighbourSnapshotBits(cx, cz);
        }
    }

    @Override
    public LongSet rtxremix$builtSectionPositions() {
        LongOpenHashSet built = new LongOpenHashSet();
        if (viewArea == null) {
            return built;
        }
        for (SectionRenderDispatcher.RenderSection builtChunk : viewArea.sections) {
            if (builtChunk.getSectionMesh() == CompiledSectionMesh.UNCOMPILED) {
                continue;
            }
            built.add(builtChunk.getSectionNode());
        }
        return built;
    }

    /**
     * Vanilla's terrain reload is deferred: {@code LevelExtractor.allChanged}
     * only marks it, and the next extraction replaces the section storage
     * through {@link LevelRenderer#invalidateCompiledGeometry}. Sections queued
     * before that would be built into storage about to be discarded, so the
     * request is held and queued as soon as the new storage exists. The
     * returned set is filtered now, against the same gates.
     */
    @Override
    public LongSet rtxremix$queueSectionsForRemix(LongSet sections) {
        ClientLevel level = Minecraft.getInstance().level;
        if (viewArea == null || sectionRenderDispatcher == null || level == null || sections.isEmpty()) {
            return LongSets.emptySet();
        }
        LongOpenHashSet queued = new LongOpenHashSet(sections.size());
        for (long section : sections) {
            if (rtxremix$isLoadedLitSection(level, section)) {
                queued.add(section);
            }
        }
        rtxremix$pendingRemixRecapture = queued;
        return new LongOpenHashSet(queued);
    }

    @Inject(method = "invalidateCompiledGeometry", at = @At("RETURN"))
    private void rtxremix$queuePendingRemixRecapture(
            ClientLevel level, Options options, Camera camera, BlockColors blockColors, CallbackInfo ci) {
        LongSet sections = rtxremix$pendingRemixRecapture;
        if (sections.isEmpty()) {
            return;
        }
        rtxremix$pendingRemixRecapture = LongSets.emptySet();
        if (viewArea == null || sectionRenderDispatcher == null || !MinecraftRuntime.isWorldActive()) {
            return;
        }

        ArrayList<SectionRenderDispatcher.RenderSection> loadedSections = new ArrayList<>();
        for (SectionRenderDispatcher.RenderSection builtChunk : viewArea.sections) {
            long node = builtChunk.getSectionNode();
            // Same gate as vanilla's section updates: a section built before its
            // light is ready would bake bad light, and marking it clean below
            // means nothing re-flags it afterwards.
            if (sections.contains(node) && rtxremix$isLoadedLitSection(level, node)) {
                loadedSections.add(builtChunk);
            }
        }

        // The section compile queue is FIFO. Queue nearby sections first so
        // visible holes close promptly while the Remix scene repopulates.
        Vec3 cameraPos = camera.position();
        double cameraX = cameraPos.x;
        double cameraY = cameraPos.y;
        double cameraZ = cameraPos.z;
        loadedSections.sort(Comparator.comparingDouble(builtChunk -> {
            BlockPos origin = builtChunk.getRenderOrigin();
            double dx = origin.getX() + 8.0 - cameraX;
            double dy = origin.getY() + 8.0 - cameraY;
            double dz = origin.getZ() + 8.0 - cameraZ;
            return dx * dx + dy * dy + dz * dz;
        }));

        RenderRegionCache regionBuilder = new RenderRegionCache();
        var updateTracker = Minecraft.getInstance().levelExtractor.sectionUpdateTracker;
        try {
            for (SectionRenderDispatcher.RenderSection builtChunk : loadedSections) {
                long node = builtChunk.getSectionNode();
                MinecraftTerrainHooks.compileSectionAsync(
                        builtChunk, regionBuilder.createRegion(level, node), level);
                // Prevent the next extraction from queueing this same slot a
                // second time when it walks vanilla's visible section list.
                if (updateTracker != null) {
                    var dirtyState = updateTracker.getDirtyState(node);
                    if (dirtyState != null) {
                        dirtyState.setNotDirty();
                    }
                }
            }
        } finally {
            ((RegionBuilderRelease) regionBuilder).rtxremix$releaseSnapshots();
        }
    }

    private static boolean rtxremix$isLoadedLitSection(ClientLevel level, long section) {
        int cx = SectionPos.x(section);
        int sy = SectionPos.y(section);
        int cz = SectionPos.z(section);
        LevelChunk worldChunk = level.getChunkSource().getChunk(cx, cz, false);
        if (worldChunk == null) {
            return false;
        }
        int sectionIndex = worldChunk.getSectionIndexFromSectionY(sy);
        if (sectionIndex < 0
                || sectionIndex >= worldChunk.getSectionsCount()
                || worldChunk.getSection(sectionIndex).hasOnlyAir()) {
            return false;
        }
        LevelLightEngine lightingProvider = level.getLightEngine();
        return lightingProvider.lightOnInColumn(SectionPos.getZeroNode(section));
    }

    @Override
    public void rtxremix$scheduleResidentSectionRebuild(int cx, int sy, int cz) {
        ((BuiltChunkStorageSectionAccess) viewArea).rtxremix$scheduleRebuildIfResident(cx, sy, cz);
    }

    /**
     * Skips vanilla's submit of entities Remix captured in place.
     *
     * <p>Vanilla evaluates an entity's model when its extracted render state is
     * submitted. Entities Remix draws were captured from that same state where
     * vanilla extracted them, so vanilla's submit is skipped and each model is
     * evaluated once rather than once per renderer. Minecraft stays in charge of
     * extraction, animation, feature layers and modded entity support.
     *
     * <p>Extraction is frustum culled, so entities the camera cannot see are
     * picked up afterwards by the Remix pass, which needs them for shadows and
     * reflections.
     */
    @WrapOperation(
            method = "submitEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/level/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"
            ))
    private void rtxremix$skipEntitiesCapturedInPlace(
            EntityRenderDispatcher dispatcher,
            EntityRenderState state,
            CameraRenderState camera,
            double x,
            double y,
            double z,
            PoseStack matrices,
            SubmitNodeCollector collector,
            Operation<Void> original,
            @Local(argsOnly = true) LevelRenderState levelState) {
        RemixRenderer renderer = MinecraftRuntime.renderer();
        boolean captured = renderer != null && renderer.isEntityCapturedInPlace(state);
        if (!captured) {
            // Remix is not drawing this entity, so vanilla's frame is what the user
            // sees and it keeps its blob shadow.
            original.call(dispatcher, state, camera, x, y, z, matrices, collector);
            return;
        }
        if (!levelState.shouldShowEntityOutlines || state.outlineColor == EntityRenderState.NO_OUTLINE) {
            return;
        }
        // Vanilla keeps an entity's outline submits only while the outline
        // post-processor is in use and the entity is outlined (glowing, or a
        // player under the spectator outlines key). That pass writes the target
        // the outline shader reads, which capturing for Remix does not feed, so
        // vanilla still has to submit it. Its blob shadow must not be: the GL
        // frame is composited wholesale over the traced scene, and Remix already
        // traces the real shadow, so the blob would double it.
        List<EntityRenderState.ShadowPiece> shadow = new ArrayList<>(state.shadowPieces);
        state.shadowPieces.clear();
        try {
            original.call(dispatcher, state, camera, x, y, z, matrices, collector);
        } finally {
            state.shadowPieces.addAll(shadow);
        }
    }

    /**
     * Captures the block-breaking crack where vanilla submits it, instead of letting
     * it fall into the OpenGL frame that Remix's image replaces.
     *
     * <p>Vanilla's matrix stack and collector are deliberately not forwarded: the
     * stack is camera-relative and the collector feeds the GL breaking overlay,
     * while the capture supplies an identity stack and its own crack projection so
     * the geometry stays block-local. The capture call emits the same model parts
     * vanilla submits, with the block's model offset, in vanilla's quad order.
     * When Remix declines, vanilla submits as usual.
     */
    @WrapOperation(
            method = "submitBlockDestroyAnimation",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitBreakingBlockModel(Lcom/mojang/blaze3d/vertex/PoseStack;Ljava/util/List;IZ)V"
            ))
    private void rtxremix$captureBlockDamageInPlace(
            SubmitNodeCollector collector,
            PoseStack matrices,
            List<BlockStateModelPart> parts,
            int progress,
            boolean isBlockTranslucent,
            Operation<Void> original,
            @Local BlockBreakingRenderState breaking) {
        BlockPos pos = breaking.blockPos();
        Vec3 offset = breaking.blockState().getOffset(pos);
        boolean captured = MinecraftRuntime.captureBlockDamageInPlace(
                pos,
                progress,
                (captureMatrices, captureConsumer) -> {
                    captureMatrices.pushPose();
                    captureMatrices.translate(offset.x, offset.y, offset.z);
                    rtxremix$emitBreakingParts(parts, captureMatrices.last(), captureConsumer);
                    captureMatrices.popPose();
                });
        if (!captured) {
            original.call(collector, matrices, parts, progress, isBlockTranslucent);
        }
    }

    private void rtxremix$emitBreakingParts(
            List<BlockStateModelPart> parts, PoseStack.Pose pose, VertexConsumer consumer) {
        QuadInstance instance = rtxremix$damageQuad;
        instance.setColor(-1);
        instance.setLightCoords(15728880);
        instance.setOverlayCoords(OverlayTexture.NO_OVERLAY);
        for (BlockStateModelPart part : parts) {
            for (Direction direction : rtxremix$DIRECTIONS) {
                for (BakedQuad quad : part.getQuads(direction)) {
                    consumer.putBakedQuad(pose, quad, instance);
                }
            }
            for (BakedQuad quad : part.getQuads(null)) {
                consumer.putBakedQuad(pose, quad, instance);
            }
        }
    }

    /**
     * The world-render frame and its entity capture window open before the
     * frame's render state is extracted ({@code GameRendererMixin}), because
     * entities are captured where vanilla extracts them.
     */
    @Inject(method = "render", at = @At("HEAD"))
    private void rtxremix$renderHead(CallbackInfo ci) {
        rtxremix$openJfrOnly(
                rtxremix$renderScope,
                "WorldRenderer.render",
                "Java.WorldRenderer.render.ms");
        rtxremix$renderLayerCalls = 0;
        rtxremix$renderLayerSkips = 0;
        // Submitting features consumes these lists, so the counts the phase
        // annotations report are taken before it.
        rtxremix$frameEntityCount = levelRenderState.entityRenderStates.size();
        rtxremix$frameBlockEntityCount = levelRenderState.blockEntityRenderStates.size();
        rtxremix$frameBlockBreakingCount = levelRenderState.blockBreakingRenderStates.size();
        rtxremix$transitionProfilerPhase("preamble");
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void rtxremix$renderReturn(CallbackInfo ci) {
        rtxremix$closeProfilerPhase();
        rtxremix$close(rtxremix$renderScope);
        ProfileScope.markWorldRenderEnd();
        MinecraftRuntime.markFrameReady();
    }

    @WrapOperation(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V"
            ))
    private void rtxremix$mirrorVanillaProfilerPhase(
            ProfilerFiller profiler,
            String name,
            Operation<Void> original) {
        original.call(profiler, name);
        rtxremix$transitionProfilerPhase(name);
    }

    @WrapOperation(
            method = {"executeSolid", "executeClassicTransparency"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Z)V"
            ))
    private void rtxremix$skipVanillaTerrainGroup(
            ChunkSectionsToRender sections,
            ChunkSectionLayerGroup group,
            RenderPass renderPass,
            GpuSampler sampler,
            GpuTextureView atlas,
            boolean renderWireframeTerrain,
            Operation<Void> original) {
        rtxremix$renderLayerCalls++;
        if (MinecraftRuntime.isRemixWorldRendering()) {
            rtxremix$renderLayerSkips++;
            return;
        }
        original.call(sections, group, renderPass, sampler, atlas, renderWireframeTerrain);
    }

    @WrapOperation(
            method = "executeOit",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderOit(Lcom/mojang/renderpearl/api/textures/GpuSampler;Lnet/minecraft/client/renderer/oit/OitStage;Lnet/minecraft/client/renderer/oit/OitRenderPassProvider$Parameters;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V"
            ))
    private void rtxremix$skipVanillaOitTerrain(
            ChunkSectionsToRender sections,
            GpuSampler sampler,
            OitStage stage,
            OitRenderPassProvider.Parameters params,
            GpuTextureView atlas,
            GpuTextureView lightmap,
            Operation<Void> original) {
        rtxremix$renderLayerCalls++;
        if (MinecraftRuntime.isRemixWorldRendering()) {
            rtxremix$renderLayerSkips++;
            return;
        }
        original.call(sections, sampler, stage, params, atlas, lightmap);
    }

    @WrapOperation(
            method = "submitFeatures",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/state/level/ParticlesRenderState;submit(Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V"
            ))
    private void rtxremix$skipVanillaParticleDraw(
            ParticlesRenderState particles,
            SubmitNodeCollector collector,
            CameraRenderState camera,
            Operation<Void> original) {
        if (MinecraftRuntime.shouldDrawVanillaParticles()) {
            original.call(particles, collector, camera);
        }
    }

    @WrapOperation(
            method = "executeClassicTransparency",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/CloudRenderer;render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"
            ))
    private void rtxremix$skipVanillaCloudDraw(
            CloudRenderer clouds,
            CloudStatus status,
            RenderPass renderPass,
            Operation<Void> original) {
        if (!rtxremix$shouldSuppressVanillaClouds()) {
            original.call(clouds, status, renderPass);
        }
    }

    @WrapOperation(
            method = "executeOit",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/CloudRenderer;renderOit(Lnet/minecraft/client/CloudStatus;Lnet/minecraft/client/renderer/oit/OitStage;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lnet/minecraft/client/renderer/oit/OitRenderPassProvider$Parameters;)V"
            ))
    private void rtxremix$skipVanillaOitCloudDraw(
            CloudRenderer clouds,
            CloudStatus status,
            OitStage stage,
            GpuTextureView mainDepth,
            OitRenderPassProvider.Parameters params,
            Operation<Void> original) {
        if (!rtxremix$shouldSuppressVanillaClouds()) {
            original.call(clouds, status, stage, mainDepth, params);
        }
    }

    private static boolean rtxremix$shouldSuppressVanillaClouds() {
        return MinecraftRuntime.isRemixWorldRendering()
                && MinecraftRuntime.renderer()
                        .getCloudRenderer()
                        .shouldSuppressVanillaClouds();
    }

    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;update(Lnet/minecraft/client/renderer/state/level/CameraRenderState;ILnet/minecraft/client/renderer/state/level/ChunkLoadingRenderState;)V"
            ))
    private void rtxremix$setupTerrainHead(CallbackInfo ci) {
        rtxremix$openJfrOnly(
                rtxremix$setupTerrainScope,
                "WorldRenderer.setupTerrain",
                "Java.WorldRenderer.setupTerrain.ms");
    }

    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;update(Lnet/minecraft/client/renderer/state/level/CameraRenderState;ILnet/minecraft/client/renderer/state/level/ChunkLoadingRenderState;)V",
                    shift = At.Shift.AFTER
            ))
    private void rtxremix$setupTerrainReturn(CallbackInfo ci) {
        rtxremix$close(rtxremix$setupTerrainScope);
    }

    @Inject(method = "compileSections", at = @At("HEAD"))
    private void rtxremix$updateChunksHead(CameraRenderState camera, CallbackInfo ci) {
        int dirtyLeaves = rtxremix$chunksToBatch();
        if (dirtyLeaves >= 0) {
            ProfileScope.plot("Java.Chunk.toBatchCount", dirtyLeaves);
        }
        rtxremix$open(
                rtxremix$updateChunksScope,
                "WorldRenderer.updateChunks",
                -1,
                dirtyLeaves);
    }

    @Inject(method = "compileSections", at = @At("RETURN"))
    private void rtxremix$updateChunksReturn(CameraRenderState camera, CallbackInfo ci) {
        rtxremix$close(rtxremix$updateChunksScope);
    }

    @Inject(
            method = "compileSections",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;compileSync(Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Ljava/util/List;)V"
            ),
            require = 0)
    private void rtxremix$beforeSyncRebuild(CameraRenderState camera, CallbackInfo ci) {
        rtxremix$open(
                rtxremix$syncRebuildScope,
                "WorldRenderer.updateChunks.build_near_sync",
                -1,
                rtxremix$chunksToBatch());
    }

    @Inject(
            method = "compileSections",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;compileSync(Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Ljava/util/List;)V",
                    shift = At.Shift.AFTER
            ),
            require = 0)
    private void rtxremix$afterSyncRebuild(CameraRenderState camera, CallbackInfo ci) {
        rtxremix$close(rtxremix$syncRebuildScope);
    }

    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadTerrainBuffersToGpu()V"
            ))
    private void rtxremix$beforeChunkUpload(CallbackInfo ci) {
        rtxremix$open(
                rtxremix$uploadScope,
                "WorldRenderer.updateChunks.upload",
                -1,
                -1);
    }

    @Inject(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadTerrainBuffersToGpu()V",
                    shift = At.Shift.AFTER
            ))
    private void rtxremix$afterChunkUpload(CallbackInfo ci) {
        rtxremix$close(rtxremix$uploadScope);
    }

    private int rtxremix$chunksToBatch() {
        return sectionRenderDispatcher == null ? -1 : sectionRenderDispatcher.getCompileQueueSize();
    }

    private void rtxremix$transitionProfilerPhase(String vanillaPhaseName) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            rtxremix$closeProfilerPhase();
            return;
        }
        rtxremix$closeProfilerPhase();
        rtxremix$profilerPhaseName = "WorldRenderer.phase." + rtxremix$sanitizePhase(vanillaPhaseName);
        rtxremix$phaseRenderLayerCallsStart = rtxremix$renderLayerCalls;
        rtxremix$phaseRenderLayerSkipsStart = rtxremix$renderLayerSkips;
        rtxremix$profilerPhaseScope = ProfileScope.begin(rtxremix$profilerPhaseName)
                .plotOnClose("Java." + rtxremix$profilerPhaseName + ".ms");
    }

    private void rtxremix$closeProfilerPhase() {
        ProfileScope scope = rtxremix$profilerPhaseScope;
        if (scope == null) {
            return;
        }
        rtxremix$profilerPhaseScope = null;
        rtxremix$annotateProfilerPhase(scope);
        scope.close();
    }

    private void rtxremix$annotateProfilerPhase(ProfileScope scope) {
        if (visibleSections != null) {
            int visibleChunks = visibleSections.size();
            scope.visibleChunkCount(visibleChunks);
            scope.captureCount(visibleChunks);
        }
        scope.entityCount(rtxremix$frameEntityCount);
        scope.blockEntityCount(rtxremix$frameBlockEntityCount);
        scope.blockCount(rtxremix$frameBlockEntityCount);
        scope.noCullBlockEntityCount(rtxremix$noCullBlockEntityCount());
        scope.blockBreakingCount(rtxremix$frameBlockBreakingCount);
        scope.renderLayerCalls(rtxremix$renderLayerCalls - rtxremix$phaseRenderLayerCallsStart);
        scope.renderLayerSkips(rtxremix$renderLayerSkips - rtxremix$phaseRenderLayerSkipsStart);
    }

    private static int rtxremix$noCullBlockEntityCount() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? -1 : level.getGloballyRenderedBlockEntities().size();
    }

    private static String rtxremix$sanitizePhase(String phase) {
        if (phase == null || phase.isBlank()) {
            return "unknown";
        }
        return phase.replace(' ', '_');
    }

    private static void rtxremix$openJfrOnly(
            ThreadLocal<ArrayDeque<ProfileScope>> holder,
            String phaseName,
            String plotName) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            return;
        }
        rtxremix$push(holder, ProfileScope.beginJfrOnly(phaseName).plotOnClose(plotName));
    }

    private static void rtxremix$open(
            ThreadLocal<ArrayDeque<ProfileScope>> holder,
            String phaseName,
            int installCount,
            int dirtyLeaves) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            return;
        }
        ProfileScope scope = ProfileScope.begin(phaseName);
        if (installCount >= 0) {
            scope.installCount(installCount);
        }
        if (dirtyLeaves >= 0) {
            scope.dirtyLeaves(dirtyLeaves);
        }
        rtxremix$push(holder, scope);
    }

    private static void rtxremix$push(
            ThreadLocal<ArrayDeque<ProfileScope>> holder,
            ProfileScope scope) {
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            holder.set(stack);
        }
        stack.push(scope);
    }

    private static void rtxremix$close(ThreadLocal<ArrayDeque<ProfileScope>> holder) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            return;
        }
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack != null && !stack.isEmpty()) {
            ProfileScope scope = stack.pop();
            if (stack.isEmpty()) {
                holder.remove();
            }
            scope.close();
        } else if (stack != null) {
            holder.remove();
        }
    }

}
