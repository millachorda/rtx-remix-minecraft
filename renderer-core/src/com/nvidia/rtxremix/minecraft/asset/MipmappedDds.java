/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.asset;

import com.nvidia.rtxremix.TextureFormat;
import com.nvidia.rtxremix.TexturePurpose;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Encodes an 8-bit image as a DDS file with its whole mip chain.
 *
 * <p>The runtime builds the mips of a texture created from memory on the GPU, and on AMD every level below the first
 * comes out as zeros. A texture it loads from a file keeps the levels the file holds. The levels here follow
 * {@link TexturePurpose}: the average of each 2x2 block, or its maximum for a height map, and a tangent-space normal
 * map is averaged as vectors and stored in the runtime's own octahedral encoding.
 */
public final class MipmappedDds {
    static final int HEADER_BYTES = 148;
    private static final int DXGI_R8G8B8A8_UNORM = 28;
    private static final int DXGI_R8G8B8A8_UNORM_SRGB = 29;
    private static final int DXGI_R8G8_UNORM = 49;
    private static final int DXGI_R8_UNORM = 61;
    private static final int DXGI_B8G8R8A8_UNORM = 87;
    private static final int DXGI_B8G8R8A8_UNORM_SRGB = 91;

    private MipmappedDds() {
    }

    /** Whether {@link #encode} takes this format: the 8-bit ones, with RGBA for a tangent-space normal map. */
    public static boolean supports(int format, int purpose) {
        boolean tangentNormals = isTangentNormal(purpose);
        return switch (format) {
            case TextureFormat.RGBA8_UNORM -> true;
            case TextureFormat.RGBA8_SRGB, TextureFormat.BGRA8_UNORM, TextureFormat.BGRA8_SRGB,
                    TextureFormat.R8_UNORM, TextureFormat.RG8_UNORM -> !tangentNormals;
            default -> false;
        };
    }

    /** The length of the file {@link #encode} writes. */
    public static int fileBytes(int width, int height, int format, int purpose) {
        int texelBytes = isTangentNormal(purpose) ? 2 : texelBytes(format);
        int size = HEADER_BYTES;
        for (int level = levels(width, height) - 1; level >= 0; level--) {
            size = Math.addExact(size, Math.multiplyExact(
                    Math.multiplyExact(Math.max(1, width >> level), Math.max(1, height >> level)), texelBytes));
        }
        return size;
    }

    /**
     * Encodes tightly packed pixels into a file image.
     *
     * @param pixels read from its position, which does not move
     * @param file   at least {@link #fileBytes} long; written from index 0 and left ready to read
     */
    public static void encode(ByteBuffer pixels, int width, int height, int format, int purpose, ByteBuffer file) {
        if (!supports(format, purpose)) {
            throw new IllegalArgumentException("Unsupported texture format " + format + " for purpose " + purpose);
        }
        int size = fileBytes(width, height, format, purpose);
        file.clear().limit(size).order(ByteOrder.LITTLE_ENDIAN);
        if (isTangentNormal(purpose)) {
            encodeNormals(pixels, width, height, purpose == TexturePurpose.NORMAL_DX, file);
            file.position(0);
            return;
        }
        int channels = texelBytes(format);
        writeHeader(file, width, height, channels, dxgiFormat(format));
        file.position(HEADER_BYTES);
        file.put(pixels.slice(pixels.position(), width * height * channels));
        // Each level is read back from the file image, so a texture of hundreds of megabytes needs no second copy.
        int source = HEADER_BYTES;
        for (int w = width, h = height; w > 1 || h > 1; w = Math.max(1, w >> 1), h = Math.max(1, h >> 1)) {
            int target = source + w * h * channels;
            halve(file, source, w, h, channels, purpose == TexturePurpose.HEIGHTMAP, file, target);
            source = target;
        }
        file.position(0);
    }

    /** Averages the RGBA vectors level by level and stores each level as {@link #octahedral}. */
    private static void encodeNormals(ByteBuffer pixels, int width, int height, boolean directX, ByteBuffer file) {
        writeHeader(file, width, height, 2, DXGI_R8G8_UNORM);
        file.position(HEADER_BYTES);
        ByteBuffer level = pixels.slice(pixels.position(), width * height * 4);
        for (int w = width, h = height; ; w = Math.max(1, w >> 1), h = Math.max(1, h >> 1)) {
            for (int i = 0, end = w * h * 4; i < end; i += 4) {
                int green = level.get(i + 1) & 0xFF;
                file.putShort((short) octahedral(level.get(i) & 0xFF, directX ? 255 - green : green,
                        level.get(i + 2) & 0xFF));
            }
            if (w == 1 && h == 1) {
                return;
            }
            ByteBuffer next = ByteBuffer.allocate(Math.max(1, w >> 1) * Math.max(1, h >> 1) * 4);
            halve(level, 0, w, h, 4, false, next, 0);
            level = next;
        }
    }

    /**
     * Writes the next mip level: each texel is the rounded mean, or the maximum, of the 2x2 texels above it.
     * The last row or column of an odd size is dropped, as Vulkan's own level sizes do.
     */
    private static void halve(ByteBuffer from, int source, int width, int height, int channels, boolean maximum,
                              ByteBuffer to, int target) {
        int w = Math.max(1, width >> 1);
        int h = Math.max(1, height >> 1);
        int right = width > 1 ? channels : 0;
        int below = height > 1 ? width * channels : 0;
        for (int y = 0; y < h; y++) {
            int in = source + y * 2 * width * channels;
            for (int x = 0; x < w; x++, in += 2 * channels) {
                for (int c = 0; c < channels; c++) {
                    int p00 = from.get(in + c) & 0xFF;
                    int p10 = from.get(in + c + right) & 0xFF;
                    int p01 = from.get(in + c + below) & 0xFF;
                    int p11 = from.get(in + c + below + right) & 0xFF;
                    to.put(target++, (byte) (maximum
                            ? Math.max(Math.max(p00, p10), Math.max(p01, p11))
                            : (p00 + p10 + p01 + p11 + 2) >> 2));
                }
            }
        }
    }

    private static int levels(int width, int height) {
        return 32 - Integer.numberOfLeadingZeros(Math.max(width, height));
    }

    private static int texelBytes(int format) {
        return format == TextureFormat.R8_UNORM ? 1 : format == TextureFormat.RG8_UNORM ? 2 : 4;
    }

    private static boolean isTangentNormal(int purpose) {
        return purpose == TexturePurpose.NORMAL_DX || purpose == TexturePurpose.NORMAL_OGL;
    }

    /**
     * The runtime's hemisphere octahedral encoding of an OpenGL normal in bytes: x + y in the low byte, x - y above
     * it, the same as {@code OctahedralNormals} writes for textures that go through memory.
     */
    static int octahedral(int red, int green, int blue) {
        float x = red - 127.5f;
        float y = green - 127.5f;
        float z = Math.max(0.0f, blue - 127.5f);
        // 128 is how an 8-bit map spells zero; treat it as exactly flat.
        if (red == 128) {
            x = 0.0f;
        }
        if (green == 128 || green == 127) {
            y = 0.0f;
        }
        float length = Math.abs(x) + Math.abs(y) + z;
        if (length == 0.0f) {
            return 0x8080;
        }
        x /= length;
        y /= length;
        int u = Math.round(((x + y) * 0.5f + 0.5f) * 255.0f);
        int v = Math.round(((x - y) * 0.5f + 0.5f) * 255.0f);
        return u | v << 8;
    }

    private static int dxgiFormat(int format) {
        return switch (format) {
            case TextureFormat.RGBA8_UNORM -> DXGI_R8G8B8A8_UNORM;
            case TextureFormat.RGBA8_SRGB -> DXGI_R8G8B8A8_UNORM_SRGB;
            case TextureFormat.BGRA8_UNORM -> DXGI_B8G8R8A8_UNORM;
            case TextureFormat.BGRA8_SRGB -> DXGI_B8G8R8A8_UNORM_SRGB;
            case TextureFormat.R8_UNORM -> DXGI_R8_UNORM;
            case TextureFormat.RG8_UNORM -> DXGI_R8G8_UNORM;
            default -> throw new IllegalArgumentException("Unsupported texture format " + format);
        };
    }

    private static void writeHeader(ByteBuffer file, int width, int height, int texelBytes, int dxgi) {
        for (int i = 0; i < HEADER_BYTES; i += 4) {
            file.putInt(i, 0);
        }
        // DDS_HEADER: caps, height, width, pitch, pixel format, mip count.
        file.putInt(0x20534444).putInt(124).putInt(0x2100F).putInt(height).putInt(width)
                .putInt(width * texelBytes).putInt(0).putInt(levels(width, height));
        file.position(76);
        file.putInt(32).putInt(0x4).putInt(0x30315844);
        file.position(108);
        file.putInt(0x401008);
        // DDS_HEADER_DXT10: format, 2D, no flags, one array slice.
        file.position(128);
        file.putInt(dxgi).putInt(3).putInt(0).putInt(1).putInt(0);
    }
}
