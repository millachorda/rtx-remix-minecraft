/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import com.nvidia.rtxremix.minecraft.texture.ScrolledGlintTextures;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.rendertype.RenderType;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.MatrixUtil;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The enchantment-glint overlay: its texture coordinates match vanilla's glint texturing
 * and special-foil projection, and it keeps the surface's geometry and part identity.
 */
class GlintOverlayTest {

    private static final float EPSILON = 1.0e-5f;
    private static final Identifier GLINT = Identifier.withDefaultNamespace("textures/misc/enchanted_glint_item.png");

    @AfterEach
    void clearRenderContext() {
        EntityRenderContext.get().reset();
    }

    @Test
    void glintCoordinatesMatchVanillaTexturingWithoutTheScroll() {
        for (float scale : new float[] {GlintUv.ITEM_SCALE, GlintUv.ENTITY_SCALE, GlintUv.ARMOR_SCALE}) {
            // TextureTransform.setupGlintTexturing, with the time offset left out.
            Matrix4f vanilla = new Matrix4f().translation(0.0F, 0.0F, 0.0F)
                    .rotateZ((float) (Math.PI / 18)).scale(scale);
            Vector3f expected = vanilla.transformPosition(0.3f, 0.7f, 0.0f, new Vector3f());
            assertEquals(expected.x, GlintUv.u(scale, 0.3f, 0.7f), EPSILON);
            assertEquals(expected.y, GlintUv.v(scale, 0.3f, 0.7f), EPSILON);
        }
    }

    @Test
    void scrollOffsetsFollowVanillasGlintClock() {
        long millis = GlintUv.glintMillis(13_750L, 1.0);
        assertEquals(110_000L, millis);
        assertEquals(0.0f, GlintUv.scrollU(millis), EPSILON);
        assertEquals(20_000f / 30_000f, GlintUv.scrollV(millis), EPSILON);
        assertEquals(-0.5f, GlintUv.scrollU(55_000L), EPSILON);
    }

    @Test
    void scrolledGlintIsTheShiftedTextureSquaredAndScaledByStrength() {
        int w = 4, h = 2;
        byte[] src = new byte[w * h * 4];
        for (int i = 0; i < w * h; i++) {
            src[i * 4] = (byte) (i * 30);
            src[i * 4 + 1] = (byte) 255;
            src[i * 4 + 2] = (byte) 128;
            src[i * 4 + 3] = (byte) 7;
        }
        byte[] dst = new byte[src.length];

        GlintUv.scrollGlint(src, w, h, 0.0f, 0.0f, 1.0f, dst);
        assertEquals(255, dst[1] & 0xFF);
        assertEquals(Math.round(128f * 128f / 255f), dst[2] & 0xFF);
        assertEquals(255, dst[3] & 0xFF);

        // One whole texel right and one down: texel (0, 0) reads source texel (1, 1).
        GlintUv.scrollGlint(src, w, h, 1.0f / w, 1.0f / h, 1.0f, dst);
        int source = (1 * w + 1) * 30;
        assertEquals(Math.round(source * source / 255f), dst[0] & 0xFF);

        // A negative shift wraps: texel (0, 0) reads source texel (3, 0).
        GlintUv.scrollGlint(src, w, h, -1.0f / w, 0.0f, 0.5f, dst);
        assertEquals(Math.round(90f * 90f / 255f * 0.5f), dst[0] & 0xFF);

        // Half a texel blends the two neighbours.
        GlintUv.scrollGlint(src, w, h, 0.5f / w, 0.0f, 1.0f, dst);
        assertEquals(Math.round(15f * 15f / 255f), dst[0] & 0xFF);
    }

    @Test
    void specialFoilProjectionMatchesVanillasSheetedDecal() {
        Matrix4f pose = new Matrix4f().translate(0.4f, -1.2f, 2.0f).rotateY(0.6f).rotateX(-0.3f).scale(0.75f);
        for (float factor : new float[] {1.0f, 0.75f, 0.5f}) {
            Matrix4f decalPose = new Matrix4f(pose);
            MatrixUtil.mulComponentWise(decalPose, factor);
            float decalScale = RemixCapturingConsumer.decalScale(pose, decalPose);
            for (Direction face : Direction.values()) {
                Vector3f local = new Vector3f(0.2f, 0.9f, -0.35f);
                Vector3f normal = new Vector3f(face.getUnitVec3f());
                RecordingUv recorded = new RecordingUv();
                PoseStack.Pose decal = new PoseStack().last();
                decal.pose().set(decalPose);
                decal.normal().set(new Matrix3f(pose));
                Vector3f position = pose.transformPosition(local, new Vector3f());
                Vector3f posedNormal = new Matrix3f(pose).transform(normal, new Vector3f());
                new SheetedDecalTextureGenerator(recorded, decal, GlintUv.DECAL_TEXTURE_SCALE)
                        .addVertex(position.x, position.y, position.z)
                        .setNormal(posedNormal.x, posedNormal.y, posedNormal.z);

                float[] rows = RemixCapturingConsumer.decalRows(normal.x, normal.y, normal.z);
                float scale = decalScale * GlintUv.DECAL_TEXTURE_SCALE;
                assertEquals(recorded.u, RemixCapturingConsumer.decalU(rows, local.x, local.y, local.z, scale),
                        EPSILON, face + " at " + factor);
                assertEquals(recorded.v, RemixCapturingConsumer.decalV(rows, local.x, local.y, local.z, scale),
                        EPSILON, face + " at " + factor);
            }
        }
    }

    @Test
    void overlayKeepsGeometryAndRewritesTexcoordsColourAndHash() {
        EntityRenderContext.get().begin(true);
        RemixCapturingConsumer surface = new RemixCapturingConsumer(GLINT, true);
        Matrix4f pose = new Matrix4f().translate(1.0f, 2.0f, 3.0f);
        float[][] corners = {{0, 0, 0}, {1, 0, 0}, {1, 1, 0}, {0, 1, 0}};
        for (int i = 0; i < 4; i++) {
            surface.addVertex(pose, corners[i][0], corners[i][1], corners[i][2])
                    .setColor(0xFF336699)
                    .setUv(0.1f * i, 0.05f * i)
                    .setNormal(0.0f, 0.0f, 1.0f);
        }
        surface.finishOpenVertex();

        RemixCapturingConsumer overlay = new RemixCapturingConsumer(GLINT, true);
        RenderLayerUtils.GlintLayer glint = new RenderLayerUtils.GlintLayer(GLINT, GlintUv.ITEM_SCALE, false, false);
        overlay.writeGlintOverlay(surface, glint);

        assertSame(glint, overlay.getGlintOverlay());
        assertNull(surface.getGlintOverlay());
        assertEquals(4, overlay.getVertexCount());
        assertEquals(surface.getPartCount(), overlay.getPartCount());
        for (int i = 0; i < 4; i++) {
            assertEquals(surface.getPx()[i], overlay.getPx()[i]);
            assertEquals(surface.getBoneIndices()[i], overlay.getBoneIndices()[i]);
            assertEquals(0xFFFFFFFF, overlay.getColors()[i]);
            assertEquals(GlintUv.u(GlintUv.ITEM_SCALE, 0.1f * i, 0.05f * i), overlay.getTu()[i], EPSILON);
            assertEquals(GlintUv.v(GlintUv.ITEM_SCALE, 0.1f * i, 0.05f * i), overlay.getTv()[i], EPSILON);
            assertEquals(0, overlay.getTexcoordBoundsMin()[i]);
        }
        assertEquals(surface.getPartBone(0), overlay.getPartBone(0));
        assertNotEquals(0L, overlay.getPartHash(0));
        assertNotEquals(surface.getPartHash(0), overlay.getPartHash(0));
    }

    @Test
    void overlayCuboidsCarryAStableGlintMappingThatTheRebuildApplies() {
        EntityRenderContext.get().begin(true);
        ModelPart.Polygon[] sides = quad();
        UvMapping sprite = new UvMapping() {
            @Override public float getU(float offset) { return 0.5f + offset * 0.25f; }
            @Override public float getV(float offset) { return 0.25f + offset * 0.125f; }
        };
        RemixCapturingConsumer surface = new RemixCapturingConsumer(GLINT, true);
        surface.acceptCuboid(sides, 0xFF808080, new Matrix4f(), sprite);
        surface.finishOpenVertex();

        RenderLayerUtils.GlintLayer glint = new RenderLayerUtils.GlintLayer(GLINT, GlintUv.ARMOR_SCALE, false, false);
        RemixCapturingConsumer overlay = new RemixCapturingConsumer(GLINT, true);
        overlay.writeGlintOverlay(surface, glint);
        RemixCapturingConsumer again = new RemixCapturingConsumer(GLINT, true);
        again.writeGlintOverlay(surface, glint);

        assertSame(sides, overlay.getPartSides(0));
        assertEquals(0xFFFFFFFF, overlay.getPartTint(0));
        assertTrue(overlay.getPartSprite(0) instanceof GlintUvMapping);
        assertSame(overlay.getPartSprite(0), again.getPartSprite(0), "mesh keys compare the mapping by identity");
        assertSame(overlay.getPartSprite(0), GlintUvMapping.of(overlay.getPartSprite(0), GlintUv.ARMOR_SCALE));

        RemixCapturingConsumer plain = new RemixCapturingConsumer(GLINT, false);
        plain.emitCuboid(sides, 0xFFFFFFFF, 0, sprite);
        plain.finishOpenVertex();
        RemixCapturingConsumer rebuilt = new RemixCapturingConsumer(GLINT, false);
        rebuilt.emitCuboid(sides, 0xFFFFFFFF, 0, overlay.getPartSprite(0));
        rebuilt.finishOpenVertex();
        for (int i = 0; i < 4; i++) {
            float u = plain.getTu()[i];
            float v = plain.getTv()[i];
            assertEquals(GlintUv.u(GlintUv.ARMOR_SCALE, u, v), rebuilt.getTu()[i], EPSILON);
            assertEquals(GlintUv.v(GlintUv.ARMOR_SCALE, u, v), rebuilt.getTv()[i], EPSILON);
            assertEquals(plain.getPx()[i], rebuilt.getPx()[i]);
        }
        GlintUvMapping.clear();
    }

    @Test
    void maskedGlintIsTransparentWhereTheSurfaceIsCutAway() {
        int gw = 2, gh = 2;
        byte[] glint = new byte[gw * gh * 4];
        java.util.Arrays.fill(glint, (byte) 200);
        boolean[] covered = {true, false, false, true};
        byte[] dst = new byte[4 * 4];
        GlintUv.maskedGlint(glint, gw, gh, covered, 2, 2, GlintUv.ARMOR_SCALE, 0.3f, 0.6f, 1.0f, dst);
        int expected = Math.round(200f * 200f / 255f);
        assertEquals(255, dst[3] & 0xFF);
        assertEquals(expected, dst[0] & 0xFF);
        assertEquals(0, dst[4 + 3]);
        assertEquals(0, dst[4]);
        assertEquals(0, dst[8 + 3]);
        assertEquals(255, dst[12 + 3] & 0xFF);
    }

    @Test
    void maskedOverlayKeepsSurfaceUvsAndSkippedCardFacesCloseUp() {
        EntityRenderContext.get().begin(true);
        RemixCapturingConsumer surface = new RemixCapturingConsumer(GLINT, true);
        Matrix4f pose = new Matrix4f();
        for (int i = 0; i < 4; i++) {
            surface.addVertex(pose, i, 0, 0).setColor(-1).setUv(0.1f * i, 0.2f).setNormal(0, 0, 1);
        }
        surface.finishOpenVertex();
        RenderLayerUtils.GlintLayer glint = new RenderLayerUtils.GlintLayer(GLINT, GlintUv.ARMOR_SCALE, false, false);

        RemixCapturingConsumer masked = new RemixCapturingConsumer(GLINT, true);
        masked.writeGlintOverlay(surface, glint, true, false);
        assertEquals(4, masked.getVertexCount());
        for (int i = 0; i < 4; i++) {
            assertEquals(surface.getTu()[i], masked.getTu()[i]);
            assertEquals(surface.getTv()[i], masked.getTv()[i]);
        }
        assertNotEquals(surface.getPartHash(0), masked.getPartHash(0));
    }

    @Test
    void truncateDropsWhatAFailedRendererWrote() {
        EntityRenderContext.get().begin(true);
        RemixCapturingConsumer consumer = new RemixCapturingConsumer(GLINT, true);
        Matrix4f pose = new Matrix4f();
        for (int i = 0; i < 4; i++) {
            consumer.addVertex(pose, i, 0, 0).setColor(-1).setUv(0, 0).setNormal(0, 0, 1);
        }
        consumer.finishOpenVertex();
        int vertices = consumer.getVertexCount();
        int parts = consumer.getPartCount();
        consumer.acceptCuboid(quad(), -1, new Matrix4f().translate(1, 0, 0), null);
        consumer.addVertex(pose, 9, 9, 9).setColor(-1).setUv(0, 0).setNormal(0, 0, 1);
        consumer.addVertex(pose, 8, 9, 9);

        consumer.truncate(vertices, parts);
        consumer.finishOpenVertex();
        assertEquals(vertices, consumer.getVertexCount());
        assertEquals(parts, consumer.getPartCount());
        assertNull(consumer.getPartSides(parts));
    }

    @Test
    void anArmorGlintPassIsMaskedByTheArmorItCovers() {
        Identifier armor = Identifier.withDefaultNamespace("textures/entity/equipment/humanoid/chainmail.png");
        RenderType surface = RenderTypes.armorCutoutNoCull(armor);
        RenderType pass = RenderTypes.armorEntityGlint();
        RemixVertexConsumerProvider provider = new RemixVertexConsumerProvider();
        EntityRenderContext.get().begin(true);
        provider.beginEntity();
        ((RemixCapturingConsumer) provider.getBuffer(surface)).acceptCuboid(quad(), -1, new Matrix4f(), null);
        ((RemixCapturingConsumer) provider.getBuffer(surface, RenderLayerUtils.glint(pass)))
                .acceptCuboid(quad(), -1, new Matrix4f(), null);
        ((RemixCapturingConsumer) provider.getBuffer(pass)).acceptCuboid(quad(), -1, new Matrix4f(), null);

        var layers = provider.endEntity();
        assertEquals(3, layers.size(), "a glint pass is a layer of its own and appends none");
        assertEquals(armor, layers.get(0).consumer().getTextureId());
        Identifier glint = RenderLayerUtils.glint(pass).glintTexture();
        assertEquals(ScrolledGlintTextures.maskedId(glint, armor, GlintUv.ARMOR_SCALE),
                layers.get(1).consumer().getTextureId());
        assertNull(layers.get(1).consumer().getPartSprite(0), "a masked glint keeps the armor's own UVs");
        assertEquals(ScrolledGlintTextures.scrolledId(glint), layers.get(2).consumer().getTextureId());
        assertTrue(layers.get(2).consumer().getPartSprite(0) instanceof GlintUvMapping);
    }

    @Test
    void anItemGlintIsAppendedAfterItsSurface() {
        RenderType sheet = RenderTypes.itemEntityTranslucentCull(TextureAtlas.LOCATION_ITEMS);
        RemixVertexConsumerProvider provider = new RemixVertexConsumerProvider();
        EntityRenderContext.get().begin(true);
        provider.beginEntity();
        ((RemixCapturingConsumer) provider.getBuffer(sheet)).acceptCuboid(quad(), -1, new Matrix4f(), null);
        ((RemixCapturingConsumer) provider.getBuffer(sheet,
                RenderLayerUtils.itemGlint(ItemStackRenderState.FoilType.STANDARD)))
                .acceptCuboid(quad(), -1, new Matrix4f(), null);

        var layers = provider.endEntity();
        assertEquals(3, layers.size(), "the plain item, the enchanted one, and the glint owed to the latter");
        assertFalse(layers.get(1).isGlintOverlay());
        assertTrue(layers.get(2).isAppendedGlintOverlay());
    }

    private static ModelPart.Polygon[] quad() {
        ModelPart.Vertex[] vs = new ModelPart.Vertex[4];
        for (int v = 0; v < 4; v++) {
            vs[v] = new ModelPart.Vertex(v, v & 1, 0.0f, v * 0.25f, (v & 1) * 0.5f);
        }
        return new ModelPart.Polygon[] {new ModelPart.Polygon(vs, 0, 0, 0, 0, 1, 1, false, Direction.NORTH)};
    }

    /** Keeps the UV vanilla's projection writes. */
    private static final class RecordingUv implements VertexConsumer {
        float u;
        float v;

        @Override public VertexConsumer addVertex(float x, float y, float z) { return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int color) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { this.u = u; this.v = v; return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }
}
