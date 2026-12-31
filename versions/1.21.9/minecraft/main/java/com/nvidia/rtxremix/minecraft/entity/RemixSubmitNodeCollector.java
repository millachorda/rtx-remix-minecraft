/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import net.minecraft.client.model.geom.ModelPart;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.MatrixUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.HitboxesRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.jetbrains.annotations.Nullable;

/**
 * The {@link SubmitNodeCollector} every Remix capture pass hands to vanilla's renderers.
 *
 * <p>Vanilla renders in two phases: a renderer submits what it wants drawn to a
 * collector, and the feature renderers turn the collected submissions into vertices
 * later, once per frame, into a staged GPU buffer. A capture needs the vertices of one
 * owner, local to its own matrix stack, before the next owner renders over the pooled
 * consumers, so this collector writes each submission's vertices at once, into the
 * {@link RemixVertexConsumerProvider} it was built over, with the same per-submission
 * code vanilla's feature renderers run: the model, item, block, custom geometry, text,
 * flame and lead geometry reach the provider's capturing consumers exactly as they
 * would reach the staged buffer. Which of the resulting layers Remix draws stays the
 * provider's decision, by render type, as it was when renderers wrote to a buffer
 * source directly.
 *
 * <p>Some submissions are deliberately not written:
 * <ul>
 *   <li>shadows: Remix traces shadows from the scene's lights;</li>
 *   <li>entity outlines and outline render types: vanilla draws them into a separate
 *       glow target, never into the scene;</li>
 *   <li>crumbling overlays: vanilla draws them with their own
 *       decal projection over a separate consumer, and Remix's crack is the
 *       {@link RemixBlockDamagePass} decal;</li>
 *   <li>particles: a separate path, not entity geometry.</li>
 * </ul>
 *
 * <p>Every submission order maps onto this one collector: the order only sequences GPU
 * draws, and captured geometry is ordered by the submitter.
 *
 * <p>Render thread only, like the capture it feeds.
 */
public final class RemixSubmitNodeCollector implements SubmitNodeCollector {

    private final RemixVertexConsumerProvider provider;
    private final List<BlockModelPart> movingParts = new ArrayList<>();
    private final PoseStack scratchStack = new PoseStack();
    private final Matrix4f scratchPose = new Matrix4f();

    // The lit effect owed to the item being submitted; see setHeldItemEffect.
    private @Nullable ItemStack heldEffectStack;
    private float heldEffectDisplayScale;

    // The model submitted last, which a glint pass submitted next is drawn over.
    private @Nullable Model<?> glintSurfaceModel;
    private @Nullable TextureAtlasSprite glintSurfaceSprite;
    private @Nullable RenderType glintSurface;

    public RemixSubmitNodeCollector(RemixVertexConsumerProvider provider) {
        this.provider = provider;
    }

    /** The provider this collector writes into. */
    public RemixVertexConsumerProvider provider() {
        return provider;
    }

    @Override
    public OrderedSubmitNodeCollector order(int order) {
        return this;
    }

    // ---- Held item effects ----

    /**
     * Owes {@code stack}'s lit element to the next item quads submitted, which are the
     * stack's own: they arrive with the item's block-space pose on the stack, which is
     * where {@link HeldItemEffectsRenderer} places the flame. Set by
     * {@code ItemRendererMixin} for the duration of one item's submission.
     *
     * @param displayScale the scale of the item's display transform for its context
     */
    public void setHeldItemEffect(ItemStack stack, float displayScale) {
        heldEffectStack = stack;
        heldEffectDisplayScale = displayScale;
    }

    /** Drops an owed lit element; see {@link #setHeldItemEffect}. */
    public void clearHeldItemEffect() {
        heldEffectStack = null;
    }

    // ---- Entity furniture ----

    /** Remix traces shadows from the scene lights, so vanilla's blob shadow has no geometry. */
    @Override
    public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
    }

    /** Debug hitboxes are lines, which have no surface to trace. */
    @Override
    public void submitHitbox(PoseStack poseStack, EntityRenderState state, HitboxesRenderState hitboxes) {
    }

    @Override
    public void submitNameTag(
            PoseStack poseStack, @Nullable Vec3 nameTagAttachment, int offset, Component name,
            boolean seeThrough, int lightCoords, double distanceToCameraSq, CameraRenderState camera) {
        if (nameTagAttachment == null) {
            return;
        }
        // Vanilla's name tag, as SubmitNodeCollection lays it out: billboarded at the
        // attachment, a depth-tested copy, and for a visible entity a see-through copy
        // that the provider declines because it ignores depth.
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        poseStack.pushPose();
        poseStack.translate(nameTagAttachment.x, nameTagAttachment.y + 0.5, nameTagAttachment.z);
        poseStack.mulPose(camera.orientation);
        poseStack.scale(0.025F, -0.025F, 0.025F);
        Matrix4f pose = poseStack.last().pose();
        float x = -font.width(name) / 2.0F;
        float backgroundAlpha = minecraft.options.getBackgroundOpacity(0.25F);
        int backgroundColor = (int) (backgroundAlpha * 255.0F) << 24;
        int textColor = 0x80FFFFFF;
        FormattedCharSequence visualOrderName = name.getVisualOrderText();
        if (seeThrough) {
            renderText(font, pose, Font.DisplayMode.NORMAL, LightTexture.lightCoordsWithEmission(lightCoords, 2),
                    x, offset, visualOrderName, false, -1, 0, 0);
            renderText(font, pose, Font.DisplayMode.SEE_THROUGH, lightCoords,
                    x, offset, visualOrderName, false, textColor, backgroundColor, 0);
        } else {
            renderText(font, pose, Font.DisplayMode.NORMAL, lightCoords,
                    x, offset, visualOrderName, false, textColor, backgroundColor, 0);
        }
        poseStack.popPose();
    }

    @Override
    public void submitText(
            PoseStack poseStack, float x, float y, FormattedCharSequence string, boolean dropShadow,
            Font.DisplayMode displayMode, int lightCoords, int color, int backgroundColor, int outlineColor) {
        renderText(Minecraft.getInstance().font, poseStack.last().pose(), displayMode, lightCoords,
                x, y, string, dropShadow, color, backgroundColor, outlineColor);
    }

    /** {@code TextFeatureRenderer.renderTranslucent}, written at once. */
    private void renderText(Font font, Matrix4f pose, Font.DisplayMode displayMode, int lightCoords,
                            float x, float y, FormattedCharSequence string, boolean dropShadow,
                            int color, int backgroundColor, int outlineColor) {
        if (outlineColor == 0) {
            font.drawInBatch(string, x, y, color, dropShadow, pose, provider::getBuffer, displayMode,
                    backgroundColor, lightCoords);
        } else {
            font.drawInBatch8xOutline(string, x, y, color, outlineColor, pose, provider::getBuffer, lightCoords);
        }
    }

    /** {@code FlameFeatureRenderer.renderFlame}, written at once. */
    @Override
    public void submitFlame(PoseStack poseStack, EntityRenderState state, Quaternionf rotation) {
        VertexConsumer buffer = provider.getBuffer(Sheets.cutoutBlockSheet());
        TextureAtlasSprite fire1 = Minecraft.getInstance().getAtlasManager().get(ModelBakery.FIRE_0);
        TextureAtlasSprite fire2 = Minecraft.getInstance().getAtlasManager().get(ModelBakery.FIRE_1);
        // Vanilla poses a copy of the submitted entry.
        scratchStack.last().set(poseStack.last());
        PoseStack.Pose pose = scratchStack.last();
        float s = state.boundingBoxWidth * 1.4F;
        pose.scale(s, s, s);
        float r = 0.5F;
        float h = state.boundingBoxHeight / s;
        float yo = 0.0F;
        pose.rotate(rotation);
        pose.translate(0.0F, 0.0F, 0.3F - (int) h * 0.02F);
        float zo = 0.0F;
        int ss = 0;

        while (h > 0.0F) {
            TextureAtlasSprite tex = ss % 2 == 0 ? fire1 : fire2;
            float u0 = tex.getU0();
            float v0 = tex.getV0();
            float u1 = tex.getU1();
            float v1 = tex.getV1();
            if (ss / 2 % 2 == 0) {
                float tmp = u1;
                u1 = u0;
                u0 = tmp;
            }

            fireVertex(pose, buffer, -r, -yo, zo, u1, v1);
            fireVertex(pose, buffer, r, -yo, zo, u0, v1);
            fireVertex(pose, buffer, r, 1.4F - yo, zo, u0, v0);
            fireVertex(pose, buffer, -r, 1.4F - yo, zo, u1, v0);
            h -= 0.45F;
            yo -= 0.45F;
            r *= 0.9F;
            zo -= 0.03F;
            ss++;
        }
    }

    private static void fireVertex(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float z,
                                   float u, float v) {
        buffer.addVertex(pose, x, y, z).setColor(-1).setUv(u, v).setUv1(0, 10).setLight(240)
                .setNormal(pose, 0.0F, 1.0F, 0.0F);
    }

    /** {@code LeashFeatureRenderer.renderLeash}, written at once. */
    @Override
    public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
        VertexConsumer builder = provider.getBuffer(RenderType.leash());
        Matrix4f pose = scratchPose.set(poseStack.last().pose());
        float dx = (float) (leashState.end.x - leashState.start.x);
        float dy = (float) (leashState.end.y - leashState.start.y);
        float dz = (float) (leashState.end.z - leashState.start.z);
        float offsetFactor = Mth.invSqrt(dx * dx + dz * dz) * 0.05F / 2.0F;
        float dxOff = dz * offsetFactor;
        float dzOff = dx * offsetFactor;
        pose.translate((float) leashState.offset.x, (float) leashState.offset.y, (float) leashState.offset.z);

        for (int k = 0; k <= 24; k++) {
            addLeashVertexPair(builder, pose, dx, dy, dz, 0.05F, dxOff, dzOff, k, false, leashState);
        }

        for (int k = 24; k >= 0; k--) {
            addLeashVertexPair(builder, pose, dx, dy, dz, 0.0F, dxOff, dzOff, k, true, leashState);
        }
    }

    private static void addLeashVertexPair(
            VertexConsumer builder, Matrix4f pose, float dx, float dy, float dz, float fudge,
            float dxOff, float dzOff, int k, boolean backwards, EntityRenderState.LeashState state) {
        float progress = k / 24.0F;
        int block = (int) Mth.lerp(progress, state.startBlockLight, state.endBlockLight);
        int sky = (int) Mth.lerp(progress, state.startSkyLight, state.endSkyLight);
        int lightCoords = LightTexture.pack(block, sky);
        float colorModifier = k % 2 == (backwards ? 1 : 0) ? 0.7F : 1.0F;
        float r = 0.5F * colorModifier;
        float g = 0.4F * colorModifier;
        float b = 0.3F * colorModifier;
        float x = dx * progress;
        float y;
        if (state.slack) {
            y = dy > 0.0F ? dy * progress * progress : dy - dy * (1.0F - progress) * (1.0F - progress);
        } else {
            y = dy * progress;
        }

        float z = dz * progress;
        builder.addVertex(pose, x - dxOff, y + fudge, z + dzOff).setColor(r, g, b, 1.0F).setLight(lightCoords);
        builder.addVertex(pose, x + dxOff, y + 0.05F - fudge, z - dzOff).setColor(r, g, b, 1.0F).setLight(lightCoords);
    }

    // ---- Models ----

    /**
     * {@code ModelFeatureRenderer.renderModel}, written at once on the submitting
     * stack, so a capture's {@link RecyclingMatrixStack} poses the parts. The outline
     * copy vanilla queues for a glowing entity goes to the glow target, not the scene.
     * The crack vanilla draws over a model through a decal projection is not written
     * either: the capture holds the model itself, and the crack decal belongs to
     * {@link RemixBlockDamagePass}.
     */
    @Override
    public <S> void submitModel(
            Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
            int lightCoords, int overlayCoords, int tintedColor, @Nullable TextureAtlasSprite sprite, int outlineColor,
            ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay) {
        if (renderType.isOutline()) {
            return;
        }
        VertexConsumer buffer = modelBuffer(model, renderType, sprite);
        if (sprite != null) {
            buffer = sprite.wrap(buffer);
        }
        model.setupAnim(state);
        model.renderToBuffer(poseStack, buffer, lightCoords, overlayCoords, tintedColor);
    }

    /**
     * The buffer a model is written into. Vanilla submits a glint pass right after the
     * surface it covers, the same model under the same sprite, so it is captured against
     * that surface, whose holes it must not cover. Over anything else, a patterned shield
     * for instance, it is captured by itself.
     */
    private VertexConsumer modelBuffer(Model<?> model, RenderType renderType, @Nullable TextureAtlasSprite sprite) {
        RenderLayerUtils.GlintLayer glint = RenderLayerUtils.glint(renderType);
        if (glint == null) {
            glintSurfaceModel = model;
            glintSurfaceSprite = sprite;
            glintSurface = renderType;
            return provider.getBuffer(renderType);
        }
        boolean overSurface = model == glintSurfaceModel && sprite == glintSurfaceSprite;
        return provider.getBuffer(overSurface ? glintSurface : renderType, glint);
    }

    /**
     * {@code ModelPartFeatureRenderer.render}, written at once on the submitting stack.
     * Vanilla writes a part's foil together with its surface, so the two are requested
     * together; outline and crumbling copies are not drawn, as for a whole model.
     */
    @Override
    public void submitModelPart(
            ModelPart modelPart, PoseStack poseStack, RenderType renderType, int lightCoords, int overlayCoords,
            @Nullable TextureAtlasSprite sprite, boolean sheeted, boolean hasFoil, int tintedColor,
            ModelFeatureRenderer.@Nullable CrumblingOverlay crumblingOverlay, int outlineColor) {
        if (renderType.isOutline()) {
            return;
        }
        VertexConsumer buffer = hasFoil
                ? provider.getBuffer(renderType, RenderLayerUtils.partGlint(sheeted))
                : provider.getBuffer(renderType);
        modelPart.render(poseStack, sprite == null ? buffer : sprite.wrap(buffer),
                lightCoords, overlayCoords, tintedColor);
    }

    // ---- Blocks ----

    /** {@code BlockFeatureRenderer}'s block submits, written at once; the outline copy is not drawn. */
    @Override
    public void submitBlock(
            PoseStack poseStack, BlockState state, int lightCoords, int overlayCoords, int outlineColor) {
        Minecraft.getInstance().getBlockRenderer()
                .renderSingleBlock(state, poseStack, provider::getBuffer, lightCoords, overlayCoords);
    }

    /** {@code BlockFeatureRenderer}'s moving block submits, written at once: one layer per model part. */
    @Override
    public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlockRenderState) {
        BlockRenderDispatcher blockRenderer = Minecraft.getInstance().getBlockRenderer();
        BlockState blockState = movingBlockRenderState.blockState;
        MinecraftTerrainHooks.collectBlockParts(
                blockRenderer.getBlockModel(blockState), movingBlockRenderState,
                movingBlockRenderState.blockPos, blockState,
                RandomSource.create(blockState.getSeed(movingBlockRenderState.randomSeedPos)), movingParts);
        try {
            for (BlockModelPart part : movingParts) {
                scratchStack.setIdentity();
                scratchStack.mulPose(poseStack.last().pose());
                blockRenderer.getModelRenderer().tesselateBlock(
                        movingBlockRenderState, List.of(part), blockState, movingBlockRenderState.blockPos,
                        scratchStack,
                        provider.getBuffer(movingBlockType(MinecraftTerrainHooks.blockPartLayer(part, blockState))),
                        false, OverlayTexture.NO_OVERLAY);
            }
        } finally {
            movingParts.clear();
        }
    }

    private static RenderType movingBlockType(ChunkSectionLayer layer) {
        return switch (layer) {
            case SOLID -> RenderType.solid();
            case CUTOUT_MIPPED -> RenderType.cutoutMipped();
            case CUTOUT -> RenderType.cutout();
            case TRANSLUCENT -> RenderType.translucentMovingBlock();
            case TRIPWIRE -> RenderType.tripwire();
        };
    }

    /** {@code BlockFeatureRenderer}'s block model submits, written at once; the outline copy is not drawn. */
    @Override
    public void submitBlockModel(
            PoseStack poseStack, RenderType renderType, BlockStateModel model, float red, float green, float blue,
            int lightCoords, int overlayCoords, int outlineColor) {
        if (renderType.isOutline()) {
            return;
        }
        ModelBlockRenderer.renderModel(poseStack.last(), provider.getBuffer(renderType), model,
                red, green, blue, lightCoords, overlayCoords);
    }

    // ---- Items ----

    /**
     * {@code ItemRenderer.renderItem}, written at once; the outline copy is
     * not drawn, and the glint pass is requested with the surface. Then the lit element owed to the item, if any, while its pose is still on
     * the stack.
     */
    @Override
    public void submitItem(
            PoseStack poseStack, ItemDisplayContext displayContext, int lightCoords, int overlayCoords,
            int outlineColor, int[] tintLayers, List<BakedQuad> quads, RenderType renderType,
            ItemStackRenderState.FoilType foilType) {
        PoseStack.Pose pose = poseStack.last();
        PoseStack.@Nullable Pose foilDecalPose = foilType == ItemStackRenderState.FoilType.SPECIAL
                ? computeFoilDecalPose(displayContext, pose)
                : null;
        VertexConsumer buffer = provider.getBuffer(renderType, RenderLayerUtils.itemGlint(foilType));
        for (BakedQuad quad : quads) {
            int color = quad.isTinted() ? layerColor(tintLayers, quad.tintIndex()) : -1;
            if (foilDecalPose != null && buffer instanceof RemixCapturingConsumer capturing) {
                capturing.putBakedQuadWithGlint(pose, quad, color, overlayCoords, foilDecalPose);
            } else {
                buffer.putBulkData(pose, quad, ARGB.redFloat(color), ARGB.greenFloat(color),
                        ARGB.blueFloat(color), ARGB.alphaFloat(color), lightCoords, overlayCoords);
            }
        }

        ItemStack heldEffect = heldEffectStack;
        if (heldEffect != null) {
            // Once per item: a second quad submission for the same stack is another of
            // its layers, not another item.
            heldEffectStack = null;
            HeldItemEffectsRenderer.render(heldEffect, displayContext, poseStack, provider, heldEffectDisplayScale);
        }
    }

    private static PoseStack.Pose computeFoilDecalPose(ItemDisplayContext type, PoseStack.Pose pose) {
        PoseStack.Pose foilDecalPose = pose.copy();
        if (type == ItemDisplayContext.GUI) {
            MatrixUtil.mulComponentWise(foilDecalPose.pose(), 0.5F);
        } else if (type.firstPerson()) {
            MatrixUtil.mulComponentWise(foilDecalPose.pose(), 0.75F);
        }
        return foilDecalPose;
    }

    private static int layerColor(int[] layers, int layer) {
        return layer >= 0 && layer < layers.length ? layers[layer] : -1;
    }

    // ---- Custom geometry and the rest ----

    @Override
    public void submitCustomGeometry(PoseStack poseStack, RenderType renderType,
                                     SubmitNodeCollector.CustomGeometryRenderer customGeometryRenderer) {
        if (renderType.isOutline()) {
            return;
        }
        customGeometryRenderer.render(poseStack.last(), provider.getBuffer(renderType));
    }

    /** Particles reach Remix through the particle renderer, never through an owner's capture. */
    @Override
    public void submitParticleGroup(SubmitNodeCollector.ParticleGroupRenderer particleGroupRenderer) {
    }
}
