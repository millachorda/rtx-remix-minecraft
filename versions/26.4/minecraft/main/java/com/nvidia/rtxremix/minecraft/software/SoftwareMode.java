/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import com.nvidia.rtxremix.core.GpuSupport;
import com.nvidia.rtxremix.minecraft.RemixSupport;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Whether software ray tracing is offered, whether the player turned it on, and the renderer.
 *
 * <p>It runs only where no GPU has ray tracing hardware; everywhere else RTX Remix, or
 * vanilla, is left alone. The first half of that decision is made before the window exists, from
 * the display adapters, and lets the software mixins apply. The second is made from the GPU the
 * OpenGL context is really on. It starts on at every launch; F8 turns it off and on for the
 * session. Any failure turns it off until the next launch, and a launch that follows a crash while
 * starting leaves it off once.
 */
public final class SoftwareMode {
    /**
     * {@code -Drtxremix.software=true} runs software ray tracing, not Remix, on any GPU, for
     * development; {@code false} never runs it, for support.
     */
    public static final String FORCE_PROPERTY = "rtxremix.software";

    /** What became of a request to turn the renderer on or off; {@code key} is its translation. */
    public enum Outcome {
        ON("rtxremix.software.on"),
        OFF("rtxremix.software.off"),
        NEEDS_OPENGL("rtxremix.software.needs_opengl"),
        FAILED("rtxremix.software.failed"),
        TOO_SLOW("rtxremix.software.too_slow"),
        UNAVAILABLE("rtxremix.software.unavailable");

        private final String key;

        Outcome(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    /** The one chat line of a session's first world; {@code key} is its translation, null for none. */
    public enum Notice {
        ON("rtxremix.software.notice.on"),
        /** Left off because the last launch died while starting it. */
        AFTER_CRASH("rtxremix.software.notice.after_crash"),
        NEEDS_OPENGL("rtxremix.software.needs_opengl"),
        /** Neither renderer runs on this machine. */
        VANILLA("rtxremix.software.notice.vanilla"),
        /** Remix could run here but is off; its own reason says more. */
        REMIX_REASON(null),
        NONE(null);

        private final String key;

        Notice(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger("RTX Software");
    private static final String START_MARK = "rtxremix-software.starting";

    private static volatile boolean candidate;
    private static volatile boolean hooked;
    private static StartGuard guard;
    private static SectionSource source;
    private static Consumer<Outcome> announce = outcome -> { };
    private static Outcome obstacle;
    private static boolean checked;
    private static boolean enabled;
    private static boolean failed;
    private static boolean heldBack;
    private static Thread renderThread;
    private static boolean pendingReset;
    private static boolean pendingMaterials;
    private static SoftwareRenderer renderer;

    private SoftwareMode() {
    }

    /** Whether the development flag asks for software ray tracing whatever the GPU. */
    public static boolean forced() {
        return "true".equalsIgnoreCase(System.getProperty(FORCE_PROPERTY));
    }

    /** Marks this machine as one where software ray tracing may be offered. */
    public static void setCandidate() {
        candidate = !"false".equalsIgnoreCase(System.getProperty(FORCE_PROPERTY));
    }

    public static boolean isCandidate() {
        return candidate;
    }

    /** Called when this version and loader apply the hooks that drive the renderer. */
    static void setHooked() {
        hooked = true;
    }

    /**
     * Supplies the version's blocks and decides how this launch starts.
     *
     * @param onFailure told when the renderer turns itself off or proves too slow
     */
    public static void configure(Path configDirectory, SectionSource sectionSource, Consumer<Outcome> onFailure) {
        guard = new StartGuard(configDirectory.resolve(START_MARK));
        source = sectionSource;
        announce = onFailure;
        heldBack = guard.takeFailure();
        enabled = !heldBack;
        if (candidate && heldBack) {
            LOGGER.warn("Minecraft closed unexpectedly while software ray tracing was starting; it stays off this launch");
        }
    }

    static boolean startsOn() {
        return enabled;
    }

    /** Whether F8 works here. Render thread, once the window exists. */
    public static boolean isAvailable() {
        return hooked && source != null && obstacle() == null;
    }

    /** Turns it on or off for this session. Render thread. */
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
        if (!enabled) {
            // Kept, so that turning it on again shows the full quality at once and not a cold start.
            guard.settled();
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
                guard.starting();
                renderer = new SoftwareRenderer(source);
                LOGGER.info("Software ray tracing started on {}", GL11C.glGetString(GL11C.GL_RENDERER));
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
            run(() -> {
                renderer.light(frame);
                guard.frameDrawn();
                if (renderer.takeUnusable()) {
                    LOGGER.warn("Software ray tracing is very slow here, even at its lowest resolution");
                    announce.accept(Outcome.TOO_SLOW);
                }
            });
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
        guard.settled();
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
            if (SoftwareRenderer.supports(GL.getCapabilities())) {
                obstacle = refusal(forced(), GL11C.glGetString(GL11C.GL_RENDERER));
                LOGGER.info("Software ray tracing is {} on {}", obstacle == null ? "available (F8)" : "not offered",
                        GL11C.glGetString(GL11C.GL_RENDERER));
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

    /** What to tell the player in the session's first world. Render thread. */
    public static Notice notice() {
        return notice(hooked && source != null, hooked && source != null ? obstacle() : null, enabled, failed, heldBack,
                RemixSupport.isDisabled() ? RemixSupport.disabled().reason() : null);
    }

    static Notice notice(boolean offered, Outcome obstacle, boolean enabled, boolean failed, boolean heldBack,
            RemixSupport.Reason remixOff) {
        if (offered && obstacle == null) {
            // A failure was already told when it happened.
            return failed ? Notice.NONE : enabled ? Notice.ON : heldBack ? Notice.AFTER_CRASH : Notice.NONE;
        }
        if (offered && obstacle == Outcome.NEEDS_OPENGL) {
            return Notice.NEEDS_OPENGL;
        }
        if (remixOff == null || remixOff == RemixSupport.Reason.KILL_SWITCH) {
            return Notice.NONE;
        }
        return remixOff == RemixSupport.Reason.UNSUPPORTED_PLATFORM || remixOff == RemixSupport.Reason.UNSUPPORTED_GPU
                ? Notice.VANILLA : Notice.REMIX_REASON;
    }

    /** The game is closing in good order. */
    public static void onClientStopping() {
        if (guard != null) {
            guard.settled();
        }
    }
}
