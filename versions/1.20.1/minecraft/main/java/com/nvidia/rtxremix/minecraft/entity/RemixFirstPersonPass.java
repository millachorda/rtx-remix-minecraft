/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nvidia.rtxremix.InstanceCategoryBit;
import com.nvidia.rtxremix.Transform;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import com.nvidia.rtxremix.minecraft.texture.MinecraftBlockAtlasSource;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;

/**
 * Captures Minecraft's real first-person arm/item render and submits it as
 * Remix view-model geometry.
 *
 * <p>Minecraft remains responsible for hand selection, swing/equip/use
 * animations, maps, and item-specific transforms. The captured model is
 * attached to the camera in world space and submitted through Remix's
 * view-model camera for scene isolation. The hand-to-world FOV adjustment and
 * camera-relative view-model scale are folded into the captured rigid-part
 * transforms so Remix's view-model correction can remain an identity transform
 * and preserve precise motion history.
 *
 * <p>1.20.1 port: no EntityRenderContext exists in this version, so the capture
 * does not track eye position, bone transforms, or per-hand light anchors.
 * Held-light positions are not reported; getPendingHeldLightPosition returns
 * null and callers must treat a held beacon light as absent.
 */
public final class RemixFirstPersonPass implements AutoCloseable {

    private static final Logger LOGGER = LoggerFactory.getLogger(RemixFirstPersonPass.class);
    private static final String CAPTURE_TYPE_KEY = "rtx-remix:first_person_model";
    private static final float[] EMPTY_BONES = new float[0];

    /**
     * Camera-relative scale used to pull first-person geometry in front of
     * nearby world surfaces. This is baked into captured pivots instead of
     * {@code rtx.viewModel.scale}, keeping Remix's current/previous perspective
     * correction at identity for stable motion vectors.
     */
    public static final float VIEW_MODEL_SCALE = 0.1f;

    private final RemixVertexConsumerProvider provider = new RemixVertexConsumerProvider();
    private final CapturingImmediate immediate = new CapturingImmediate(provider);
    private final Transform cameraToWorld = new Transform();
    private final Matrix4f viewCorrection = new Matrix4f();

    private RemixEntityPass.EntityCaptureResult pendingResult;

    /**
     * Runs the supplied vanilla held-item renderer against a Remix-only
     * {@link MultiBufferSource.BufferSource}.
     */
    public void capture(ItemInHandRenderer heldItemRenderer,
                        float tickDelta,
                        PoseStack matrices,
                        LocalPlayer player,
                        int light) {
        pendingResult = null;

        Minecraft client = Minecraft.getInstance();
        if (client == null || client.gameRenderer == null || player == null) {
            return;
        }

        provider.beginEntity();

        try {
            heldItemRenderer.renderHandsWithItems(tickDelta, matrices, immediate, player, light);

            List<RemixVertexConsumerProvider.CapturedLayer> layers = provider.endEntity();
            if (layers.isEmpty()) {
                return;
            }

            Camera camera = client.gameRenderer.getMainCamera();
            float fovScale = calculateFovScale(client, camera, tickDelta);
            setViewCorrection(viewCorrection, matrices.last().pose(), fovScale);
            setCameraToWorld(camera, cameraToWorld);

            pendingResult = new RemixEntityPass.EntityCaptureResult(
                    player,
                    Vec3.ZERO,
                    0.0f,
                    layers,
                    EMPTY_BONES,
                    0,
                    CAPTURE_TYPE_KEY,
                    false);
        } catch (Exception e) {
            pendingResult = null;
            LOGGER.error("Error capturing first-person model", e);
        }
    }

    public boolean hasPendingCapture() {
        return pendingResult != null;
    }

    /** World-space emitter anchor used by the shaped held-beacon light path. */
    public Vec3 getPendingHeldLightPosition(EquipmentSlot slot) {
        return null;
    }

    /**
     * Submits the most recently captured first-person model. The result must be
     * consumed before the next {@link #capture} call because captured vertex
     * arrays are pooled by {@link RemixVertexConsumerProvider}.
     */
    public void submitPending(RemixEntitySubmitter submitter) {
        RemixEntityPass.EntityCaptureResult result = pendingResult;
        pendingResult = null;
        if (result == null) {
            return;
        }
        submitter.submitEntity(result, cameraToWorld, InstanceCategoryBit.VIEW_MODEL,
                RemixEntitySubmitter.NO_EXTRA_CATEGORIES);
    }

    public void clearPending() {
        pendingResult = null;
    }

    static boolean isBlockAtlasTexture(EntityTextureKey textureId) {
        return BLOCK_ATLAS_TEXTURE.equals(textureId);
    }

    static Vec3 transformPoint(Transform transform, float x, float y, float z) {
        float[] m = transform.matrix;
        return new Vec3(
                m[0] * x + m[1] * y + m[2] * z + m[3],
                m[4] * x + m[5] * y + m[6] * z + m[7],
                m[8] * x + m[9] * y + m[10] * z + m[11]);
    }

    private static float calculateFovScale(Minecraft client, Camera camera, float tickDelta) {
        double worldFov = client.gameRenderer.getFov(camera, tickDelta, true);
        double handFov = client.gameRenderer.getFov(camera, tickDelta, false);
        double worldTangent = Math.tan(Math.toRadians(worldFov) * 0.5);
        double handTangent = Math.tan(Math.toRadians(handFov) * 0.5);
        if (!Double.isFinite(worldTangent) || !Double.isFinite(handTangent)
                || Math.abs(handTangent) < 1.0e-6) {
            return 1.0f;
        }
        return (float) (worldTangent / handTangent);
    }

    static void setViewCorrection(Matrix4f destination, Matrix4f modelView, float fovScale) {
        destination.identity()
                .scale(
                        fovScale * VIEW_MODEL_SCALE,
                        fovScale * VIEW_MODEL_SCALE,
                        VIEW_MODEL_SCALE)
                .mul(modelView);
    }

    /**
     * Builds an object-to-world transform whose local axes match Minecraft's
     * camera space: +X right, +Y up, and -Z forward.
     */
    private static void setCameraToWorld(Camera camera, Transform transform) {
        Vec3 pos = camera.getPosition();
        float yawRad = (float) Math.toRadians(-camera.getYRot());
        float pitchRad = (float) Math.toRadians(camera.getXRot());

        float forwardX = (float) (Math.sin(yawRad) * Math.cos(pitchRad));
        float forwardY = (float) (-Math.sin(pitchRad));
        float forwardZ = (float) (Math.cos(yawRad) * Math.cos(pitchRad));

        float rightX = (float) (-Math.cos(yawRad));
        float rightY = 0.0f;
        float rightZ = (float) Math.sin(yawRad);

        float upX = rightY * forwardZ - rightZ * forwardY;
        float upY = rightZ * forwardX - rightX * forwardZ;
        float upZ = rightX * forwardY - rightY * forwardX;

        transform.set(0, 0, rightX);
        transform.set(0, 1, upX);
        transform.set(0, 2, -forwardX);
        transform.set(0, 3, (float) pos.x);
        transform.set(1, 0, rightY);
        transform.set(1, 1, upY);
        transform.set(1, 2, -forwardY);
        transform.set(1, 3, (float) pos.y);
        transform.set(2, 0, rightZ);
        transform.set(2, 1, upZ);
        transform.set(2, 2, -forwardZ);
        transform.set(2, 3, (float) pos.z);
    }

    @Override
    public void close() {
        clearPending();
        immediate.close();
    }

    /**
     * HeldItemRenderer requires an Immediate provider because it flushes it at
     * the end of the hand render. This adapter exposes the Remix capture
     * provider while making those raster flushes no-ops.
     */
    private static final class CapturingImmediate extends MultiBufferSource.BufferSource
            implements AutoCloseable {
        private final BufferBuilder ownedAllocator;
        private final RemixVertexConsumerProvider captureProvider;

        private CapturingImmediate(RemixVertexConsumerProvider captureProvider) {
            this(new BufferBuilder(256), captureProvider);
        }

        private CapturingImmediate(BufferBuilder allocator,
                                   RemixVertexConsumerProvider captureProvider) {
            super(allocator, new LinkedHashMap<>());
            this.ownedAllocator = allocator;
            this.captureProvider = captureProvider;
        }

        @Override
        public VertexConsumer getBuffer(RenderType layer) {
            return captureProvider.getBuffer(layer);
        }

        @Override
        public void endLastBatch() {
        }

        @Override
        public void endBatch() {
        }

        @Override
        public void endBatch(RenderType layer) {
        }

        @Override
        public void close() {
            ownedAllocator.close();
        }
    }
}
