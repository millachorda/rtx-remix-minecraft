/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.mojang.blaze3d.platform.NativeImage;
import com.nvidia.rtxremix.minecraft.texture.AnimatedSpriteBinding;
import com.nvidia.rtxremix.minecraft.texture.AtlasAnimationForwarder;
import com.nvidia.rtxremix.minecraft.texture.MinecraftBlockAtlasSource;
import java.util.List;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forwards each animated sprite's new frame to Remix as an atlas patch.
 *
 * <p>Minecraft 26.1.2 no longer uploads animation frames from the CPU: the atlas ticks every
 * animation state and then draws the states that changed into the atlas on the GPU,
 * blending interpolated animations in a shader. The patch is therefore built here, right
 * after {@code tick} has advanced the state, with the patches the CPU upload used to
 * produce: when the state moves to a different frame, a window of the sprite's sheet; on
 * every other tick of an interpolated animation whose next frame differs, the blend of the
 * two frames, written to a sprite-sized image the state owns. The blend reproduces the
 * shader, {@code mix(current, next, progress)} on every channel with the progress quantised
 * to thousandths, rounded to the nearest 8-bit value.
 *
 * <p>The initial frame is drawn while the atlas uploads, outside the animation tick, and was
 * never forwarded: the forwarder only accepts patches inside the block atlas's tick scope.
 */
@Mixin(SpriteContents.AnimationState.class)
public abstract class SpriteContentsUploadMixin implements AnimatedSpriteBinding {

    @Shadow private int frame;
    @Shadow private int subFrame;
    @Shadow @Final private SpriteContents.AnimatedTexture animationInfo;
    @Shadow private boolean isDirty;

    @Unique private TextureAtlasSprite rtxremix$sprite;
    /**
     * Largest sprite area, in pixels, whose interpolated in-between frames are
     * blended and forwarded; 32x32 by default. Larger sprites forward frame
     * changes only. {@code -Drtxremix.atlas.maxBlendedPixels=0} disables blending.
     */
    @Unique private static final int rtxremix$MAX_BLENDED_PIXELS =
            Integer.getInteger("rtxremix.atlas.maxBlendedPixels", 32 * 32);

    /** Mip 0 of an interpolated animation's blended frame; allocated on first use. */
    @Unique private NativeImage rtxremix$blendedFrame;

    @Override
    public void rtxremix$bindSprite(TextureAtlasSprite sprite) {
        rtxremix$sprite = sprite;
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void rtxremix$forwardFrame(CallbackInfo ci) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        TextureAtlasSprite sprite = rtxremix$sprite;
        if (sprite == null) {
            return;
        }
        SpriteContents contents = sprite.contents();
        NativeImage[] mips = contents.byMipLevel;
        if (mips == null || mips.length == 0 || mips[0] == null) {
            return;
        }
        List<SpriteContents.FrameInfo> frames = animationInfo.frames;
        int currentIndex = frames.get(frame).index();
        if (subFrame == 0) {
            // The state has just moved on; vanilla redraws it only when the frame changed.
            if (isDirty) {
                rtxremix$forwardSheetFrame(sprite, contents, mips[0], currentIndex);
            }
            return;
        }
        if (!((SpriteAnimatedTextureAccessor) animationInfo).rtxremix$interpolateFrames()) {
            return;
        }
        // Blending runs on the CPU every tick and each blended patch re-runs the
        // LabPBR sidecar processing in the forwarder. For high-resolution packs
        // (64x/128x water, lava, portal...) that costs more than a frame, so large
        // sprites forward only their real frame changes and Remix steps between them.
        if (contents.width() * contents.height() > rtxremix$MAX_BLENDED_PIXELS) {
            return;
        }
        int nextIndex = frames.get((frame + 1) % frames.size()).index();
        if (currentIndex != nextIndex) {
            // drawToAtlas passes the progress to the shader in thousandths.
            float frameProgress = (float) subFrame / frames.get(frame).time();
            float progress = (int) (frameProgress * 1000.0F) / 1000.0F;
            rtxremix$forwardBlendedFrame(sprite, contents, mips[0], currentIndex, nextIndex, progress);
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void rtxremix$releaseBlendedFrame(CallbackInfo ci) {
        if (rtxremix$blendedFrame != null) {
            rtxremix$blendedFrame.close();
            rtxremix$blendedFrame = null;
        }
    }

    @Unique
    private void rtxremix$forwardSheetFrame(TextureAtlasSprite sprite, SpriteContents contents,
                                            NativeImage mip0, int frameIndex) {
        SpriteAnimatedTextureAccessor animation = (SpriteAnimatedTextureAccessor) animationInfo;
        int width = contents.width();
        int height = contents.height();
        int srcX = animation.rtxremix$getFrameX(frameIndex) * width;
        int srcY = animation.rtxremix$getFrameY(frameIndex) * height;
        int imgWidth = mip0.getWidth();
        int imgHeight = mip0.getHeight();
        long pixelPtr = mip0.getPointer() + ((long) srcY * imgWidth + srcX) * 4;
        AtlasAnimationForwarder.addPatch(contents.name(),
                MinecraftBlockAtlasSource.contentX(sprite), MinecraftBlockAtlasSource.contentY(sprite), srcX, srcY, width, height,
                imgWidth, imgHeight, pixelPtr, imgWidth * 4);
    }

    @Unique
    private void rtxremix$forwardBlendedFrame(TextureAtlasSprite sprite, SpriteContents contents,
                                              NativeImage mip0, int currentIndex, int nextIndex,
                                              float progress) {
        SpriteAnimatedTextureAccessor animation = (SpriteAnimatedTextureAccessor) animationInfo;
        int width = contents.width();
        int height = contents.height();
        NativeImage blended = rtxremix$blendedFrame;
        if (blended == null) {
            blended = new NativeImage(width, height, false);
            rtxremix$blendedFrame = blended;
        }
        long sheetRowPitch = (long) mip0.getWidth() * 4;
        long sheet = mip0.getPointer();
        long current = sheet
                + (long) animation.rtxremix$getFrameY(currentIndex) * height * sheetRowPitch
                + (long) animation.rtxremix$getFrameX(currentIndex) * width * 4;
        long next = sheet
                + (long) animation.rtxremix$getFrameY(nextIndex) * height * sheetRowPitch
                + (long) animation.rtxremix$getFrameX(nextIndex) * width * 4;
        long target = blended.getPointer();
        int rowBytes = width * 4;
        float keep = 1.0F - progress;
        for (int y = 0; y < height; y++) {
            long currentRow = current + y * sheetRowPitch;
            long nextRow = next + y * sheetRowPitch;
            long targetRow = target + (long) y * rowBytes;
            for (int i = 0; i < rowBytes; i++) {
                float a = (MemoryUtil.memGetByte(currentRow + i) & 0xFF) / 255.0F;
                float b = (MemoryUtil.memGetByte(nextRow + i) & 0xFF) / 255.0F;
                int value = (int) ((a * keep + b * progress) * 255.0F + 0.5F);
                MemoryUtil.memPutByte(targetRow + i, (byte) Math.min(255, Math.max(0, value)));
            }
        }
        AtlasAnimationForwarder.addPatch(contents.name(),
                MinecraftBlockAtlasSource.contentX(sprite), MinecraftBlockAtlasSource.contentY(sprite), 0, 0, width, height,
                width, height, target, rowBytes);
    }
}
