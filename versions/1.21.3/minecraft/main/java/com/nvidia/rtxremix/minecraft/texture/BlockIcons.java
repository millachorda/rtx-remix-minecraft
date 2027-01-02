/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.client.renderer.ShaderProgram;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws block icons in the GUI with the blocks' RTX materials while RTX is on.
 *
 * <p>This version draws every icon again in every frame, each with a draw call of its own. The quads of a 3D block
 * icon go to a render type that differs from Minecraft's in its shader alone, so the number of draw calls stays the
 * same. Everything drawn over an icon, and every other use of an item model, stays Minecraft's.
 *
 * <p>Render thread only.
 */
public final class BlockIcons {
    private static final Logger LOGGER = LoggerFactory.getLogger(BlockIcons.class);
    private static final ShaderProgram SHADER = new ShaderProgram(
            ResourceLocation.fromNamespaceAndPath("rtx-remix-renderer", "core/block_icon"),
            DefaultVertexFormat.NEW_ENTITY, ShaderDefines.EMPTY);

    private static BlockIconTiles uploaded;
    /** The tiles to draw with, or null while the icons are Minecraft's. */
    private static BlockIconTiles shown;
    private static boolean failed;
    private static int colour;
    private static int surface;
    private static int bounds;
    private static RenderType cutout;
    private static RenderType translucent;
    private static boolean drawingBlockIcon;
    /** Where the quads of the icon's current layer go, or null when Minecraft draws them. */
    private static MultiBufferSource buffers;
    private static RenderType type;

    private BlockIcons() {}

    /** Called at the start of every frame, so that new tiles are ready before an icon needs them. */
    public static void refresh() {
        BlockIconTiles wanted = BlockIconTiles.isEnabled() && MinecraftRuntime.isRtxEnabled() && !failed
                ? BlockIconTiles.latest() : null;
        if (wanted != null && wanted != uploaded) {
            try {
                upload(wanted);
            } catch (Exception e) {
                failed = true;
                wanted = null;
                LOGGER.error("Block icons stay as Minecraft draws them: their textures or shader failed", e);
            }
        }
        shown = wanted;
    }

    public static void beginIcon(boolean blockLight) {
        drawingBlockIcon = blockLight && shown != null;
        buffers = null;
    }

    public static void endIcon() {
        drawingBlockIcon = false;
        buffers = null;
    }

    /** Notes the render type Minecraft chose for the quads that come next. */
    public static void beginQuads(MultiBufferSource source, RenderType vanilla, boolean foil) {
        if (!drawingBlockIcon) {
            return;
        }
        type = vanilla == Sheets.cutoutBlockSheet() ? cutout
                : vanilla == Sheets.translucentItemSheet() ? translucent : null;
        // An enchanted icon keeps Minecraft's render type, which draws the glint.
        buffers = type == null || foil ? null : source;
    }

    /**
     * Writes an icon's quads as Minecraft does, with the sprite's tile for the shader in the overlay coordinates.
     *
     * @return false when Minecraft has to draw these quads
     */
    public static boolean drawQuads(PoseStack pose, List<BakedQuad> quads, ToIntFunction<BakedQuad> tints, int light) {
        if (buffers == null) {
            return false;
        }
        for (BakedQuad quad : quads) {
            if (shown.tile(quad.getSprite().contents().name()) < 0) {
                return false;
            }
        }
        VertexConsumer vertices = buffers.getBuffer(type);
        for (BakedQuad quad : quads) {
            int tint = quad.isTinted() ? tints.applyAsInt(quad) : -1;
            int tile = shown.tile(quad.getSprite().contents().name());
            vertices.putBulkData(pose.last(), quad, (tint >> 16 & 0xFF) / 255.0f, (tint >> 8 & 0xFF) / 255.0f,
                    (tint & 0xFF) / 255.0f, (tint >>> 24) / 255.0f, light, tile | (shown.isAnimated(tile) ? 1 << 16 : 0));
        }
        return true;
    }

    private static void upload(BlockIconTiles tiles) throws Exception {
        long started = System.nanoTime();
        int width = tiles.width();
        int height = tiles.height();
        colour = texture(colour, width, height, tiles.colour());
        surface = texture(surface, width, height, tiles.surface());
        bounds = texture(bounds, tiles.tableWidth(), tiles.tableHeight(), tiles.table());
        tiles.release();
        uploaded = tiles;
        if (cutout == null) {
            Minecraft.getInstance().getShaderManager().getProgramForLoading(SHADER);
            cutout = new IconRenderType("rtx_remix_block_icon_cutout", false);
            translucent = new IconRenderType("rtx_remix_block_icon_translucent", true);
        }
        LOGGER.info("Block icons: {}x{} texels, {} MB of video memory, in {} ms", width, height,
                width * height * 8L >> 20, (System.nanoTime() - started) / 1_000_000L);
    }

    private static int texture(int old, int width, int height, byte[] rgba) {
        int texture = old != 0 ? old : GlStateManager._genTexture();
        ByteBuffer texels = MemoryUtil.memAlloc(rgba.length);
        texels.put(rgba).flip();
        try {
            GlStateManager._bindTexture(texture);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, texels);
            return texture;
        } finally {
            MemoryUtil.memFree(texels);
        }
    }

    /** The state of Minecraft's two block item render types around the icon shader. */
    private static final class IconRenderType extends RenderType {
        IconRenderType(String name, boolean blended) {
            super(name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, false, blended, () -> {
                (blended ? TRANSLUCENT_TRANSPARENCY : NO_TRANSPARENCY).setupRenderState();
                LEQUAL_DEPTH_TEST.setupRenderState();
                CULL.setupRenderState();
                COLOR_DEPTH_WRITE.setupRenderState();
                RenderSystem.setShader(SHADER);
                // As Minecraft's own render types do before they draw from the atlas.
                Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS)
                        .setFilter(false, false);
                RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_BLOCKS);
                RenderSystem.setShaderTexture(3, colour);
                RenderSystem.setShaderTexture(4, surface);
                RenderSystem.setShaderTexture(5, bounds);
            }, () -> {
                COLOR_DEPTH_WRITE.clearRenderState();
                CULL.clearRenderState();
                LEQUAL_DEPTH_TEST.clearRenderState();
                (blended ? TRANSLUCENT_TRANSPARENCY : NO_TRANSPARENCY).clearRenderState();
            });
        }
    }
}
