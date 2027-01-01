/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import com.nvidia.rtxremix.core.GpuSupport;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.Consumer;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Whether software ray tracing is offered, whether the player turned it on, and the renderer.
 *
 * <p>It is offered only where no GPU has ray tracing hardware; everywhere else RTX Remix, or
 * vanilla, is left alone. The first half of that decision is made before the window exists, from
 * the display adapters, and lets the software mixins apply. The second is made from the GPU the
 * OpenGL context is really on. It starts off, and any failure turns it off for the session.
 */
public final class SoftwareMode {
    /** {@code -Drtxremix.software=true} runs software ray tracing, not Remix, on any GPU, for development. */
    public static final String FORCE_PROPERTY = "rtxremix.software";

    /** What became of a request to turn the renderer on or off; {@code key} is its translation. */
    public enum Outcome {
        ON("rtxremix.software.on"),
        OFF("rtxremix.software.off"),
        NEEDS_OPENGL("rtxremix.software.needs_opengl"),
        FAILED("rtxremix.software.failed"),
        UNAVAILABLE("rtxremix.software.unavailable");

        private final String key;

        Outcome(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("RTX Software");
    private static final String FILE = "rtxremix-software.properties";

    private static volatile boolean candidate;
    private static volatile boolean hooked;
    private static Path file;
    private static SectionSource source;
    private static Consumer<Outcome> announce = outcome -> { };
    private static Outcome obstacle;
    private static boolean checked;
    private static boolean enabled;
    private static boolean failed;
    private static Thread renderThread;
    private static boolean pendingReset;
    private static boolean pendingMaterials;
    private static SoftwareRenderer renderer;

    private SoftwareMode() {
    }

    /** Whether the development flag asks for software ray tracing whatever the GPU. */
    public static boolean forced() {
        return Boolean.getBoolean(FORCE_PROPERTY);
    }

    /** Marks this machine as one where software ray tracing may be offered. */
    public static void setCandidate() {
        candidate = true;
    }

    public static boolean isCandidate() {
        return candidate;
    }

    /** Called when this version and loader apply the hooks that drive the renderer. */
    static void setHooked() {
        hooked = true;
    }

    /**
     * Supplies the version's blocks and reads the player's choice.
     *
     * @param onFailure told when the renderer turns itself off
     */
    public static void configure(Path configDirectory, SectionSource sectionSource, Consumer<Outcome> onFailure) {
        file = configDirectory.resolve(FILE);
        source = sectionSource;
        announce = onFailure;
        enabled = forced() || readEnabled(file);
    }

    /** Whether F8 can turn it on here. Render thread, once the window exists. */
    public static boolean isAvailable() {
        return hooked && source != null && obstacle() == null;
    }

    /** Turns it on or off and remembers the choice. Render thread. */
    public static Outcome toggle() {
        if (!hooked || source == null) {
            return Outcome.UNAVAILABLE;
        }
        if (failed) {
            return Outcome.FAILED;
        }
        if (obstacle() != null) {
            return obstacle();
        }
        enabled = !enabled;
        writeEnabled(file, enabled);
        if (!enabled) {
            closeRenderer();
        }
        LOGGER.info("Software ray tracing {}", enabled ? "on" : "off");
        return enabled ? Outcome.ON : Outcome.OFF;
    }

    /** Whether frames are being lit; the version's hooks skip all their work when not. */
    public static boolean isActive() {
        return hooked && enabled && !failed && source != null && obstacle() == null;
    }

    public static void begin(SoftwareFrame frame) {
        run(() -> {
            if (renderer == null) {
                renderThread = Thread.currentThread();
                renderer = new SoftwareRenderer(source);
                LOGGER.info("Software ray tracing started on {}", GL33C.glGetString(GL33C.GL_RENDERER));
            }
            if (pendingReset) {
                renderer.reset(pendingMaterials);
                pendingReset = false;
                pendingMaterials = false;
            }
            renderer.begin(frame);
        });
    }

    public static void light(SoftwareFrame frame) {
        if (renderer != null) {
            run(() -> renderer.light(frame));
        }
    }

    public static void reflect(SoftwareFrame frame) {
        if (renderer != null) {
            run(() -> renderer.reflect(frame));
        }
    }

    /** A section's blocks may have changed. */
    public static void markDirty(int sectionX, int sectionY, int sectionZ) {
        if (renderer != null && Thread.currentThread() == renderThread) {
            renderer.markDirty(sectionX, sectionY, sectionZ);
        }
    }

    /**
     * The world, or with {@code materialsChanged} the textures and models, were replaced. Takes
     * effect with the next frame, when a resource reload has finished. Render thread.
     */
    public static void reset(boolean materialsChanged) {
        if (renderer != null) {
            pendingReset = true;
            pendingMaterials |= materialsChanged;
        }
    }

    private static void run(Runnable step) {
        if (!isActive()) {
            return;
        }
        try {
            step.run();
        } catch (Throwable failure) {
            failed = true;
            LOGGER.error("Software ray tracing failed and is off until Minecraft restarts", failure);
            closeRenderer();
            announce.accept(Outcome.FAILED);
        }
    }

    private static void closeRenderer() {
        SoftwareRenderer old = renderer;
        renderer = null;
        if (old == null) {
            return;
        }
        try {
            old.abandonFrame();
            old.close();
        } catch (Throwable failure) {
            LOGGER.warn("Software ray tracing did not close cleanly", failure);
        }
    }

    private static Outcome obstacle() {
        if (checked) {
            return obstacle;
        }
        try {
            if (GL.getCapabilities().OpenGL33) {
                obstacle = refusal(forced(), GL33C.glGetString(GL33C.GL_RENDERER));
                LOGGER.info("Software ray tracing is {} on {}", obstacle == null ? "available (F8)" : "not offered",
                        GL33C.glGetString(GL33C.GL_RENDERER));
            } else {
                obstacle = Outcome.NEEDS_OPENGL;
            }
        } catch (IllegalStateException noContext) {
            // Minecraft 26 can also run on Vulkan, where this thread has no OpenGL context.
            obstacle = Outcome.NEEDS_OPENGL;
        }
        checked = true;
        return obstacle;
    }

    /** Why the context's GPU may not use it, or null when it may. */
    static Outcome refusal(boolean forced, String glRenderer) {
        return forced || GpuSupport.rayTracing(glRenderer) == GpuSupport.RayTracing.NONE
                ? null : Outcome.UNAVAILABLE;
    }

    static boolean readEnabled(Path from) {
        if (!Files.isRegularFile(from)) {
            return false;
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(from)) {
            properties.load(reader);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.warn("Could not read {}; software ray tracing stays off", from, e);
        }
        return Boolean.parseBoolean(properties.getProperty("enabled"));
    }

    static void writeEnabled(Path to, boolean value) {
        Properties properties = new Properties();
        properties.setProperty("enabled", Boolean.toString(value));
        try {
            Files.createDirectories(to.getParent());
            try (Writer writer = Files.newBufferedWriter(to)) {
                properties.store(writer, "Software ray tracing for GPUs without ray tracing hardware (F8 in game)");
            }
        } catch (IOException e) {
            LOGGER.warn("Could not save {}", to, e);
        }
    }
}
