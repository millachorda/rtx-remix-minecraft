/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Finds a mob's eyes: two small marks that stand out from what surrounds them, side by side on the same rows,
 * and mirror images of each other. Fur spots and stains rarely meet all three.
 */
final class EyeFinder {
    private static final int MAX_WIDTH = 3;
    private static final int MAX_HEIGHT = 3;
    private static final int MAX_GAP = 8;
    /** Colour distance from the surrounding median, summed over the channels, that makes a mark. */
    private static final int CONTRAST = 150;
    /** Colour distance between mirrored texels, summed over the channels. */
    private static final int MIRROR_TOLERANCE = 60;

    private EyeFinder() {}

    /** Texels that stand out from what surrounds them. */
    static boolean[] marks(byte[] rgba, int w, int h) {
        boolean[] mark = new boolean[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                mark[y * w + x] = standsOut(rgba, w, h, x, y);
            }
        }
        return mark;
    }

    /** Texel indices of every eye among the {@link #marks}. */
    static List<Integer> find(byte[] rgba, boolean[] mark, int w, int h) {
        List<int[]> marks = new ArrayList<>();
        boolean[] seen = new boolean[w * h];
        int[] stack = new int[w * h];
        for (int i = 0; i < mark.length; i++) {
            if (mark[i] && !seen[i]) {
                int[] box = flood(mark, seen, stack, w, h, i);
                if (box[2] - box[0] < MAX_WIDTH && box[3] - box[1] < MAX_HEIGHT) {
                    marks.add(box);
                }
            }
        }
        List<Integer> eyes = new ArrayList<>();
        for (int a = 0; a < marks.size(); a++) {
            for (int b = 0; b < marks.size(); b++) {
                int[] left = marks.get(a);
                int[] right = marks.get(b);
                int gap = right[0] - left[2] - 1;
                if (gap < 1 || gap > MAX_GAP || left[1] != right[1] || left[3] != right[3]
                        || left[2] - left[0] != right[2] - right[0] || !mirrored(rgba, w, left, right)) {
                    continue;
                }
                for (int[] box : new int[][] {left, right}) {
                    for (int y = box[1]; y <= box[3]; y++) {
                        for (int x = box[0]; x <= box[2]; x++) {
                            if (mark[y * w + x]) {
                                eyes.add(y * w + x);
                            }
                        }
                    }
                }
            }
        }
        return eyes;
    }

    private static boolean standsOut(byte[] rgba, int w, int h, int x, int y) {
        int own = (y * w + x) * 4;
        if ((rgba[own + 3] & 0xFF) < 128) {
            return false;
        }
        int distance = 0;
        int[] values = new int[49];
        for (int c = 0; c < 3; c++) {
            int count = 0;
            for (int sy = Math.max(0, y - 3); sy <= Math.min(h - 1, y + 3); sy++) {
                for (int sx = Math.max(0, x - 3); sx <= Math.min(w - 1, x + 3); sx++) {
                    int i = (sy * w + sx) * 4;
                    if ((rgba[i + 3] & 0xFF) >= 128) {
                        values[count++] = rgba[i + c] & 0xFF;
                    }
                }
            }
            // A mark on a small island has nothing to stand out from.
            if (count < 16) {
                return false;
            }
            Arrays.sort(values, 0, count);
            distance += Math.abs((rgba[own + c] & 0xFF) - values[count / 2]);
        }
        return distance > CONTRAST;
    }

    /** Bounds of the connected mark holding {@code start}, as left, top, right, bottom. */
    private static int[] flood(boolean[] mark, boolean[] seen, int[] stack, int w, int h, int start) {
        int[] box = {start % w, start / w, start % w, start / w};
        int size = 0;
        stack[size++] = start;
        seen[start] = true;
        while (size > 0) {
            int i = stack[--size];
            int x = i % w;
            int y = i / w;
            box[0] = Math.min(box[0], x);
            box[1] = Math.min(box[1], y);
            box[2] = Math.max(box[2], x);
            box[3] = Math.max(box[3], y);
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? -1 : k == 1 ? 1 : 0);
                int ny = y + (k == 2 ? -1 : k == 3 ? 1 : 0);
                if (nx >= 0 && ny >= 0 && nx < w && ny < h && mark[ny * w + nx] && !seen[ny * w + nx]) {
                    seen[ny * w + nx] = true;
                    stack[size++] = ny * w + nx;
                }
            }
        }
        return box;
    }

    private static boolean mirrored(byte[] rgba, int w, int[] left, int[] right) {
        for (int y = left[1]; y <= left[3]; y++) {
            for (int k = 0; k <= left[2] - left[0]; k++) {
                int a = (y * w + left[0] + k) * 4;
                int b = (y * w + right[2] - k) * 4;
                int distance = 0;
                for (int c = 0; c < 3; c++) {
                    distance += Math.abs((rgba[a + c] & 0xFF) - (rgba[b + c] & 0xFF));
                }
                if (distance > MIRROR_TOLERANCE) {
                    return false;
                }
            }
        }
        return true;
    }
}
