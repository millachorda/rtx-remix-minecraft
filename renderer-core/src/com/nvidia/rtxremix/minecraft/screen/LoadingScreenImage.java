/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.screen;

import java.util.Random;

/**
 * Which picture stands behind Minecraft's loading screens, and the part of it a window shows.
 *
 * <p>Joining a world goes through more than one screen, and all of them show the same picture: a new one is drawn
 * by lot once no loading screen has been up for a while. Render thread only.
 */
public final class LoadingScreenImage {
    /** Pictures shipped as {@code textures/gui/loading/<index>.png}. */
    public static final int COUNT = 5;
    public static final int WIDTH = 1280;
    public static final int HEIGHT = 720;

    private static final long SAME_LOAD_NANOS = 3_000_000_000L;
    private static final Random RANDOM = new Random();

    private static int index = -1;
    private static long lastShown;

    private LoadingScreenImage() {
    }

    /** The resource path, in the mod's namespace, of the picture for the load in progress. */
    public static String path() {
        return "textures/gui/loading/" + choose(System.nanoTime(), RANDOM) + ".png";
    }

    static int choose(long now, Random random) {
        if (index < 0) {
            index = random.nextInt(COUNT);
        } else if (now - lastShown > SAME_LOAD_NANOS) {
            // Never the same one twice running.
            index = (index + 1 + random.nextInt(COUNT - 1)) % COUNT;
        }
        lastShown = now;
        return index;
    }

    /** The largest centred part of the picture with the window's shape, as {@code {u, v, width, height}}. */
    public static int[] crop(int screenWidth, int screenHeight) {
        int width = WIDTH;
        int height = HEIGHT;
        if ((long) screenWidth * HEIGHT > (long) screenHeight * WIDTH) {
            height = Math.max(1, (int) ((long) WIDTH * screenHeight / Math.max(1, screenWidth)));
        } else {
            width = Math.max(1, (int) ((long) HEIGHT * screenWidth / Math.max(1, screenHeight)));
        }
        return new int[] {(WIDTH - width) / 2, (HEIGHT - height) / 2, width, height};
    }
}
