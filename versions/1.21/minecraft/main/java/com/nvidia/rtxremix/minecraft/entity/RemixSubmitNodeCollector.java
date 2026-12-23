/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.MatrixUtil;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.nvidia.rtxremix.minecraft.mixin.FeatureRenderDispatcherAccessor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderer;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.GizmoFeatureRenderer;
import net.minecraft.client.renderer.feature.QuadParticleFeatureRenderer;
import net.minecraft.client.renderer.feature.ShadowFeatureRenderer;
import net.minecraft.client.renderer.feature.ShapeOutlineFeatureRenderer;
import net.neoforged.neoforge.client.submit.RenderPhaseKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.TextRenderable;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.NeoForgeRenderTypes;
import net.neoforged.neoforge.client.submit.RenderPhaseKey;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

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
 *   <li>crumbling overlays and breaking-block models: vanilla draws them with their own
 *       decal projection over a separate consumer, and Remix's crack is the
 *       {@link RemixBlockDamagePass} decal;</li>
 *   <li>shape outlines, gizmos and particles: lines, debug furniture and a separate
 *       particle path, none of them entity geometry;</li>
 *   <li>NeoForge {@code submitSpecial} nodes in phases that never reach the scene
 *       (outline, shadows, gizmos, the breaking overlay, the water mask) or of the
 *       shadow, particle, gizmo and shape-outline feature types, and nodes whose
 *       feature renderer does not write vertices through
 *       {@code RenderTypeFeatureRenderer}, which leaves nothing to capture.</li>
 * </ul>
 *
 * <p>Every other {@code submitSpecial} node, a mod's custom node type included, is
 * built at once by the feature renderer the game's dispatcher holds for its type,
 * vanilla's or one a mod registered through {@code RegisterFeatureRenderersEvent},
 * with its {@code getVertexBuilder} answered by the provider; see
 * {@link FeatureGroupCapture}.
 *
 * <p>Every submission order maps onto this one collector: the order only sequences GPU
 * draws, and captured geometry is ordered by the submitter.
 *
 * <p>Render thread only, like the capture it feeds.
 */
public final class RemixSubmitNodeCollector implements SubmitNodeCollector {

    private static final Logger LOGGER = LoggerFactory.getLogger(RemixSubmitNodeCollector.class);

    private final RemixVertexConsumerProvider provider;
    private final QuadInstance quadInstance = new QuadInstance();
    private final PoseStack scratchStack = new PoseStack();
    private final Matrix4f scratchPose = new Matrix4f();
    private final CapturingGlyphVisitor glyphs = new CapturingGlyphVisitor();

    // ---- submitSpecial state ----
    /** The provider's buffers as a feature renderer asks for them; outline layers are dropped. */
    private final Function<RenderType, VertexConsumer> featureSink = this::featureBuffer;
    /** The single node handed to a feature renderer's buildGroup, reused across nodes. */
    private final List<SubmitNode> specialNodes = new ArrayList<>(1);
    private @Nullable FeatureFrameContext featureContext;
    /** Feature types whose renderer failed or cannot be captured; each is reported once. */
    private final Set<FeatureRendererType<?>> skippedFeatureTypes =
            Collections.newSetFromMap(new IdentityHashMap<>());

    // The lit effect owed to the item being submitted; see setHeldItemEffect.
    private @Nullable ItemStack heldEffectStack;
    private float heldEffectDisplayScale;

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

    @Override
    public void submitNameTag(
            PoseStack poseStack, @Nullable Vec3 nameTagAttachment, int offset, Component name,
            boolean seeThrough, int lightCoords, CameraRenderState camera) {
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
        poseStack.rotate(camera.orientation);
        poseStack.scale(0.025F, -0.025F, 0.025F);
        Matrix4f pose = poseStack.last().pose();
        float x = -font.width(name) / 2.0F;
        float backgroundAlpha = minecraft.gameRenderer.gameRenderState().optionsRenderState.getBackgroundOpacity(0.25F);
        int backgroundColor = ARGB.color(backgroundAlpha, -16777216);
        float textAlpha = Math.max((backgroundAlpha + 0.75F) * 0.5F, 0.5F);
        int textColor = ARGB.color(textAlpha, -1);
        FormattedCharSequence visualOrderName = name.getVisualOrderText();
        if (seeThrough) {
            renderText(font, pose, Font.DisplayMode.NORMAL, LightCoordsUtil.lightCoordsWithEmission(lightCoords, 2),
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

    @Override
    public void submitTextBackground(PoseStack poseStack, float x0, float y0, float x1, float y1, int color,
                                     Font.DisplayMode displayMode, int lightCoords) {
        glyphs.begin(poseStack.last().pose(), lightCoords, displayMode);
        glyphs.acceptRenderable(Minecraft.getInstance().font.prepareBackground(x0, y0, x1, y1, color));
    }

    /** {@code TextFeatureRenderer.renderText}, written at once. */
    private void renderText(Font font, Matrix4fc pose, Font.DisplayMode displayMode, int lightCoords,
                            float x, float y, FormattedCharSequence string, boolean dropShadow,
                            int color, int backgroundColor, int outlineColor) {
        glyphs.begin(pose, lightCoords, displayMode);
        if (outlineColor == 0) {
            font.prepareText(string, x, y, color, dropShadow, false, backgroundColor).visit(glyphs);
        } else {
            Font.PreparedText outline = font.prepare8xTextOutline(string, x, y, outlineColor);
            Font.PreparedText text = font.prepareText(string, x, y, color, false, false, 0);
            glyphs.displayMode = Font.DisplayMode.NORMAL;
            outline.visit(glyphs);
            glyphs.displayMode = Font.DisplayMode.POLYGON_OFFSET;
            text.visit(glyphs);
        }
    }

    /** {@code FlameFeatureRenderer.prepare}, written at once. */
    @Override
    public void submitFlame(PoseStack poseStack, EntityRenderState state, Quaternionf rotation) {
        VertexConsumer buffer = provider.getBuffer(RenderTypes.entityCutoutCull(TextureAtlas.LOCATION_BLOCKS));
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
        int lightCoords = LightCoordsUtil.withBlock(state.lightCoords, 15);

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

            fireVertex(pose, buffer, -r, -yo, zo, u1, v1, lightCoords);
            fireVertex(pose, buffer, r, -yo, zo, u0, v1, lightCoords);
            fireVertex(pose, buffer, r, 1.4F - yo, zo, u0, v0, lightCoords);
            fireVertex(pose, buffer, -r, 1.4F - yo, zo, u1, v0, lightCoords);
            h -= 0.45F;
            yo -= 0.45F;
            r *= 0.9F;
            zo -= 0.03F;
            ss++;
        }
    }

    private static void fireVertex(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float z,
                                   float u, float v, int lightCoords) {
        buffer.addVertex(pose, x, y, z).setColor(-1).setUv(u, v).setUv1(0, 10).setLight(lightCoords)
                .setNormal(pose, 0.0F, 1.0F, 0.0F);
    }

    /** {@code LeashFeatureRenderer.prepare}, written at once. */
    @Override
    public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
        VertexConsumer builder = provider.getBuffer(RenderTypes.leash());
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
            VertexConsumer builder, Matrix4fc pose, float dx, float dy, float dz, float fudge,
            float dxOff, float dzOff, int k, boolean backwards, EntityRenderState.LeashState state) {
        float progress = k / 24.0F;
        int block = (int) Mth.lerp(progress, state.startBlockLight, state.endBlockLight);
        int sky = (int) Mth.lerp(progress, state.startSkyLight, state.endSkyLight);
        int lightCoords = LightCoordsUtil.pack(block, sky);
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
     * {@code ModelFeatureRenderer.prepareModel}, written at once on the submitting
     * stack, so a capture's {@link RecyclingMatrixStack} poses the parts. The outline
     * copy vanilla queues for a glowing entity goes to the glow target, not the scene.
     */
    @Override
    public <S> void submitModel(
            Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
            int lightCoords, int overlayCoords, int tintedColor, @Nullable UvMapping uvMapping, int outlineColor) {
        if (renderType.isOutline()) {
            return;
        }
        VertexConsumer buffer = provider.getBuffer(renderType);
        if (uvMapping != null) {
            buffer = uvMapping.wrap(buffer);
        }
        model.setupAnim(state);
        // Neo: the model visibility a RegisterRenderStateModifiersEvent asked for, as
        // vanilla's feature renderer applies it.
        var previousVisibility = ClientHooks.updateModelVisibility(model, state);
        try {
            model.renderToBuffer(poseStack, buffer, lightCoords, overlayCoords, tintedColor);
        } finally {
            ClientHooks.resetVisibility(previousVisibility);
        }
    }

    /**
     * Vanilla draws the crack over a model through a decal projection into its own
     * pass; the capture holds the model itself, and the crack decal belongs to
     * {@link RemixBlockDamagePass}.
     */
    @Override
    public <S> void submitCrumblingOverlay(
            Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
            int lightCoords, int overlayCoords, int tintedColor, ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
    }

    // ---- Blocks ----

    /** {@code MovingBlockFeatureRenderer.buildGroup}, written at once; the outline copy is not drawn. */
    @Override
    public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlockRenderState, int outlineColor) {
        Minecraft minecraft = Minecraft.getInstance();
        OptionsRenderState options = minecraft.gameRenderer.gameRenderState().optionsRenderState;
        BlockState blockState = movingBlockRenderState.blockState;
        BlockStateModel model = minecraft.getModelManager().getBlockStateModelSet().get(blockState);
        boolean forceTranslucent = model.hasMaterialFlag(
                movingBlockRenderState, movingBlockRenderState.blockPos, blockState, BakedQuad.FLAG_TRANSLUCENT);
        ModelBlockRenderer blockRenderer = new ModelBlockRenderer(options.ambientOcclusion, false, minecraft.getBlockColors());
        scratchStack.setIdentity();
        scratchStack.mulPose(poseStack.last().pose());
        BlockQuadOutput quadOutput = (x, y, z, quad, instance) -> putMovingBlockQuad(
                x, y, z, quad, instance, forceTranslucent ? ChunkSectionLayer.TRANSLUCENT : quad.materialInfo().layer());
        BlockQuadOutput solidQuadOutput = (x, y, z, quad, instance) -> putMovingBlockQuad(
                x, y, z, quad, instance, forceTranslucent ? ChunkSectionLayer.TRANSLUCENT : ChunkSectionLayer.SOLID);
        BlockQuadOutput blockOutput = ModelBlockRenderer.forceOpaque(options.cutoutLeaves, blockState)
                ? solidQuadOutput
                : quadOutput;
        long blockSeed = blockState.getSeed(movingBlockRenderState.randomSeedPos);
        blockRenderer.tesselateBlock(blockOutput, 0.0F, 0.0F, 0.0F, movingBlockRenderState,
                movingBlockRenderState.blockPos, blockState, model, blockSeed);
    }

    private void putMovingBlockQuad(float x, float y, float z, BakedQuad quad, QuadInstance instance,
                                    ChunkSectionLayer layer) {
        scratchStack.pushPose();
        scratchStack.translate(x, y, z);
        RenderType renderType = switch (layer) {
            case SOLID -> RenderTypes.solidMovingBlock();
            case CUTOUT -> RenderTypes.cutoutMovingBlock();
            case TRANSLUCENT -> RenderTypes.translucentMovingBlock();
        };
        provider.getBuffer(renderType).putBakedQuad(scratchStack.last(), quad, instance);
        scratchStack.popPose();
    }

    /** {@code BlockModelFeatureRenderer.buildGroup}, written at once; the outline copy is not drawn. */
    @Override
    public void submitBlockModel(
            PoseStack poseStack, RenderType renderType, List<BlockStateModelPart> parts, int[] tintLayers,
            int lightCoords, int overlayCoords, int outlineColor) {
        if (renderType.isOutline()) {
            return;
        }
        VertexConsumer buffer = provider.getBuffer(renderType);
        quadInstance.setLightCoords(lightCoords);
        quadInstance.setOverlayCoords(overlayCoords);
        PoseStack.Pose pose = poseStack.last();
        for (BlockStateModelPart part : parts) {
            for (Direction direction : DIRECTIONS) {
                for (BakedQuad quad : part.getQuads(direction)) {
                    putBlockQuad(pose, quad, -1, tintLayers, buffer);
                }
            }
            for (BakedQuad quad : part.getQuads(null)) {
                putBlockQuad(pose, quad, -1, tintLayers, buffer);
            }
        }
    }

    /** NeoForge's {@code ExtendedBlockModelFeatureRenderer}, written at once: one layer per quad. */
    @Override
    public void submitMultiLayerBlockModel(
            PoseStack poseStack, List<BlockStateModelPart> parts, boolean translucent, int[] tintLayers,
            int lightCoords, int overlayCoords, int outlineColor) {
        quadInstance.setLightCoords(lightCoords);
        quadInstance.setOverlayCoords(overlayCoords);
        PoseStack.Pose pose = poseStack.last();
        for (BlockStateModelPart part : parts) {
            for (Direction direction : DIRECTIONS) {
                for (BakedQuad quad : part.getQuads(direction)) {
                    putBlockQuad(pose, quad, -1, tintLayers, multiLayerBuffer(quad));
                }
            }
            for (BakedQuad quad : part.getQuads(null)) {
                putBlockQuad(pose, quad, -1, tintLayers, multiLayerBuffer(quad));
            }
        }
    }

    private VertexConsumer multiLayerBuffer(BakedQuad quad) {
        return provider.getBuffer(switch (quad.materialInfo().layer()) {
            case SOLID -> NeoForgeRenderTypes.SOLID_BLOCK_SHEET;
            case CUTOUT -> Sheets.cutoutBlockItemSheet();
            case TRANSLUCENT -> Sheets.translucentBlockItemSheet();
        });
    }

    private static final Direction[] DIRECTIONS = Direction.values();

    private void putBlockQuad(PoseStack.Pose pose, BakedQuad quad, int baseTintColor, int[] tintLayers,
                              VertexConsumer buffer) {
        int tintIndex = quad.materialInfo().tintIndex();
        boolean useTintLayer = tintIndex != -1 && tintIndex < tintLayers.length;
        quadInstance.setColor(useTintLayer ? ARGB.multiply(baseTintColor, tintLayers[tintIndex]) : baseTintColor);
        buffer.putBakedQuad(pose, quad, quadInstance);
    }

    /** The breaking crack is {@link RemixBlockDamagePass}'s decal; see {@link #submitCrumblingOverlay}. */
    @Override
    public void submitBreakingBlockModel(PoseStack poseStack, List<BlockStateModelPart> parts, int progress,
                                         boolean isBlockTranslucent) {
    }

    /** Lines: the targeted-block outline reaches Remix through its own outline pass. */
    @Override
    public void submitShapeOutline(PoseStack poseStack, VoxelShape shape, RenderType renderType, int color,
                                   float width, boolean afterTerrain) {
    }

    // ---- Items ----

    /**
     * {@code ItemFeatureRenderer.prepareMainSubmit}, written at once, solid quads
     * before translucent ones as vanilla's phases draw them; the outline copy is not
     * drawn. Then the lit element owed to the item, if any, while its pose is still on
     * the stack.
     */
    @Override
    public void submitItem(
            PoseStack poseStack, ItemDisplayContext displayContext, int lightCoords, int overlayCoords,
            int outlineColor, int[] tintLayers, ItemQuads quads, ItemStackRenderState.FoilType foilType) {
        PoseStack.Pose pose = poseStack.last();
        quadInstance.setLightCoords(lightCoords);
        quadInstance.setOverlayCoords(overlayCoords);
        PoseStack.@Nullable Pose foilDecalPose = foilType == ItemStackRenderState.FoilType.SPECIAL
                ? computeFoilDecalPose(displayContext, pose)
                : null;
        putItemQuads(pose, quads.solid(), tintLayers, foilType, foilDecalPose);
        putItemQuads(pose, quads.translucent(), tintLayers, foilType, foilDecalPose);

        ItemStack heldEffect = heldEffectStack;
        if (heldEffect != null) {
            // Once per item: a second quad submission for the same stack is another of
            // its layers, not another item.
            heldEffectStack = null;
            HeldItemEffectsRenderer.render(heldEffect, displayContext, poseStack, provider, heldEffectDisplayScale);
        }
    }

    private void putItemQuads(PoseStack.Pose pose, List<BakedQuad> quads, int[] tintLayers,
                              ItemStackRenderState.FoilType foilType, PoseStack.@Nullable Pose foilDecalPose) {
        for (BakedQuad quad : quads) {
            BakedQuad.MaterialInfo material = quad.materialInfo();
            RenderType renderType = switch (foilType) {
                case NONE -> material.itemRenderType();
                case STANDARD -> material.itemGlintRenderType();
                case SPECIAL -> material.itemGlintSpecialRenderType();
            };
            quadInstance.setColor(material.isTinted() ? layerColor(tintLayers, material.tintIndex()) : -1);
            VertexConsumer buffer = provider.getBuffer(renderType);
            if (foilDecalPose != null) {
                buffer.putBakedQuadWithGlint(pose, quad, quadInstance, foilDecalPose);
            } else {
                buffer.putBakedQuad(pose, quad, quadInstance);
            }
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
    public void submitQuadParticleGroup(QuadParticleRenderState particles) {
    }

    /** Debug gizmos are screen furniture, not scene geometry. */
    @Override
    public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {
    }

    /**
     * NeoForge's extension point for nodes outside vanilla's submission methods, chiefly
     * a mod's own {@link SubmitNode} type drawn by the feature renderer it registered
     * through {@code RegisterFeatureRenderersEvent}. The node is built at once by that
     * renderer, as vanilla's dispatcher would build its group, with the renderer's vertex
     * consumers supplied by the provider, so its geometry is captured exactly like a
     * vanilla feature's. Phases and feature types the scene never shows are dropped, as
     * their vanilla counterparts are above.
     */
    @Override
    public <T extends SubmitNode, S extends T> void submitSpecial(RenderPhaseKey<T> phaseKey, S submitNode) {
        if (submitNode == null || isUncapturedPhase(phaseKey)) {
            return;
        }
        FeatureRendererType<?> type = submitNode.featureType();
        if (type == null || isUncapturedFeature(type) || skippedFeatureTypes.contains(type)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        FeatureRenderer<?> renderer = ((FeatureRenderDispatcherAccessor) minecraft.gameRenderer
                .featureRenderDispatcher()).rtxremix$getFeatureRenderers().get(type);
        if (!(renderer instanceof FeatureGroupCapture capture)) {
            skippedFeatureTypes.add(type);
            LOGGER.info("Feature type {} has no vertex-writing renderer ({}); its nodes are not captured",
                    type, renderer == null ? "none registered" : renderer.getClass().getName());
            return;
        }
        specialNodes.add(submitNode);
        provider.mark();
        try {
            capture.rtxremix$captureGroup(featureContext(minecraft), specialNodes, featureSink);
        } catch (RuntimeException e) {
            // Whatever the renderer wrote before failing, an open vertex included, is
            // dropped, so the owner keeps none of a half-built node. A mod renderer may
            // depend on state vanilla's prepare phase sets up; one that cannot be built
            // out of band is left to vanilla rather than failing every frame.
            provider.rollbackToMark();
            skippedFeatureTypes.add(type);
            LOGGER.warn("Feature type {} failed to build for capture; its nodes are not captured", type, e);
        } finally {
            specialNodes.clear();
        }
    }

    private VertexConsumer featureBuffer(RenderType renderType) {
        return renderType.isOutline()
                ? RemixVertexConsumerProvider.discardingConsumer()
                : provider.getBuffer(renderType);
    }

    private static boolean isUncapturedPhase(RenderPhaseKey<?> phaseKey) {
        return phaseKey == RenderPhaseKeys.OUTLINE
                || phaseKey == RenderPhaseKeys.SHADOWS
                || phaseKey == RenderPhaseKeys.SHAPE_OUTLINES
                || phaseKey == RenderPhaseKeys.TRANSLUCENT_GIZMOS
                || phaseKey == RenderPhaseKeys.ALWAYS_ON_TOP
                || phaseKey == RenderPhaseKeys.BREAKING_OVERLAY
                || phaseKey == RenderPhaseKeys.WATER_MASK;
    }

    private static boolean isUncapturedFeature(FeatureRendererType<?> type) {
        return type == ShadowFeatureRenderer.TYPE
                || type == QuadParticleFeatureRenderer.TYPE
                || type == GizmoFeatureRenderer.TYPE
                || type == ShapeOutlineFeatureRenderer.TYPE;
    }

    /**
     * The frame context a feature renderer builds against, as the dispatcher assembles
     * it, rebuilt only when one of the parts that can change with a reload or resize has.
     */
    private FeatureFrameContext featureContext(Minecraft minecraft) {
        OptionsRenderState options = minecraft.gameRenderer.gameRenderState().optionsRenderState;
        BlockStateModelSet models = minecraft.getModelManager().getBlockStateModelSet();
        GpuTextureView lightmap = minecraft.gameRenderer.lightmap();
        StagedVertexBuffer staged = minecraft.gameRenderer.renderBuffers().stagedVertexBuffer();
        FeatureFrameContext context = featureContext;
        if (context == null
                || context.options() != options
                || context.blockStateModelSet() != models
                || context.lightmap() != lightmap
                || context.stagedVertexBuffer() != staged
                || context.font() != minecraft.font
                || context.atlasManager() != minecraft.getAtlasManager()) {
            context = new FeatureFrameContext(options, minecraft.font, models, minecraft.getBlockColors(),
                    minecraft.getTextureManager(), minecraft.getAtlasManager(), lightmap, staged);
            featureContext = context;
        }
        return context;
    }

    /** {@code TextFeatureRenderer.GlyphRenderer}, writing into the provider. */
    private final class CapturingGlyphVisitor implements Font.GlyphVisitor {
        private final Matrix4f pose = new Matrix4f();
        private int lightCoords = LightCoordsUtil.FULL_BRIGHT;
        private Font.DisplayMode displayMode = Font.DisplayMode.NORMAL;

        void begin(Matrix4fc pose, int lightCoords, Font.DisplayMode displayMode) {
            this.pose.set(pose);
            this.lightCoords = lightCoords;
            this.displayMode = displayMode;
        }

        @Override
        public void acceptRenderable(TextRenderable renderable) {
            renderable.render(pose, provider.getBuffer(renderable.renderType(displayMode)), lightCoords, false);
        }
    }
}
