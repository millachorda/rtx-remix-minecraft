/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import com.nvidia.rtxremix.core.GpuSupport;
import com.nvidia.rtxremix.minecraft.software.SoftwareMode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * Whether RTX Remix runs this session, and if not, why.
 *
 * <p>The first decision is made at Mixin configuration time, before Minecraft's window or
 * graphics backend exists, from the kill switch, the platform and the display adapters
 * Windows reports. When it disables Remix, {@link RemixMixinPlugin} applies none of the
 * rendering mixins, so the game runs as vanilla. Otherwise the mixins apply and Remix can
 * still be disabled later, by the GL context Minecraft actually got or by the runtime
 * failing to start; every hook then sees {@link MinecraftRuntime#isRtxEnabled()} false
 * and no renderer, and keeps vanilla's path.
 *
 * <p>Loads no Minecraft class: it runs from the Mixin plugin.
 */
public final class RemixSupport {
    /** {@code -Drtxremix.forceDisable=true} runs the game as vanilla on any machine. */
    public static final String FORCE_DISABLE_PROPERTY = "rtxremix.forceDisable";
    /** {@code -Drtxremix.skipGpuCheck=true} skips the adapter and GL vendor checks. */
    public static final String SKIP_GPU_CHECK_PROPERTY = "rtxremix.skipGpuCheck";
    /** {@code -Drtxremix.allowExperimentalGpus=false} keeps Remix off on AMD and Intel GPUs. */
    public static final String ALLOW_EXPERIMENTAL_PROPERTY = "rtxremix.allowExperimentalGpus";
    /**
     * {@code -Drtxremix.interop.forceFallbackSync=true} uses the CPU-side interop sync even
     * where GL timeline semaphores exist, to exercise the AMD/Intel path on NVIDIA.
     */
    public static final String FORCE_FALLBACK_SYNC_PROPERTY = "rtxremix.interop.forceFallbackSync";

    private static final Logger LOGGER = LoggerFactory.getLogger("RTX Remix");
    private static final long ADAPTER_QUERY_TIMEOUT_SECONDS = 15;
    private static final String DISPLAY_CLASS_KEY =
            "HKLM\\SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}";
    private static final String ADAPTER_QUERY =
            "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-CimInstance Win32_VideoController | ForEach-Object { $_.Name + '|' + $_.DriverVersion }";

    /** Why Remix is off. Each has a translation key {@code rtxremix.disabled.<id>}. */
    public enum Reason {
        KILL_SWITCH("kill_switch"),
        UNSUPPORTED_PLATFORM("unsupported_platform"),
        UNSUPPORTED_GPU("unsupported_gpu"),
        DRIVER_TOO_OLD("driver_too_old"),
        /** A capable GPU exists, but Minecraft's GL context is on another one. */
        WRONG_GPU("wrong_gpu"),
        INTEROP_UNSUPPORTED("interop_unsupported"),
        RUNTIME_MISSING("runtime_missing"),
        RUNTIME_FAILED("runtime_failed");

        private final String id;

        Reason(String id) {
            this.id = id;
        }

        public String translationKey() {
            return "rtxremix.disabled." + id;
        }
    }

    /** The reason Remix is off and the GPU or error it was decided on. */
    public record Disabled(Reason reason, String detail) {
    }

    private static boolean decided;
    private static boolean disabledBeforeLaunch;
    private static GpuSupport.Verdict adapterVerdict = new GpuSupport.Verdict(GpuSupport.Status.UNKNOWN, "");
    private static volatile Disabled disabled;
    private static volatile boolean glContextSupported;
    /** Whether the interop syncs through GL timeline semaphores; false selects the CPU fallback. */
    private static volatile boolean glSemaphoreSync = true;
    private static volatile GpuSupport.Tier tier;
    /** The GPU Remix runs on, for the Auto performance profile; empty until known. */
    private static volatile String gpuName = "";
    /** That GPU's dedicated video memory from the adapter registry, 0 when unknown. */
    private static volatile long gpuMemoryBytes;
    private static final AtomicBoolean NOTIFIED = new AtomicBoolean();
    private static final AtomicBoolean EXPERIMENTAL_NOTIFIED = new AtomicBoolean();

    private RemixSupport() {
    }

    /** Whether AMD and Intel GPUs may run Remix; true unless the property is {@code false}. */
    public static boolean experimentalGpusAllowed() {
        return !"false".equalsIgnoreCase(System.getProperty(ALLOW_EXPERIMENTAL_PROPERTY, "true").strip());
    }

    /**
     * Makes the pre-launch decision once; later calls return the first answer.
     *
     * @return whether Remix is disabled before the game starts
     */
    public static synchronized boolean decideBeforeLaunch() {
        if (decided) {
            return disabledBeforeLaunch;
        }
        decided = true;
        if (Boolean.getBoolean(FORCE_DISABLE_PROPERTY)) {
            disable(Reason.KILL_SWITCH, "-D" + FORCE_DISABLE_PROPERTY + "=true");
        } else if (SoftwareMode.forced()) {
            disable(Reason.KILL_SWITCH, "-D" + SoftwareMode.FORCE_PROPERTY + "=true");
            SoftwareMode.setCandidate();
        } else if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            disable(Reason.UNSUPPORTED_PLATFORM, System.getProperty("os.name", "unknown OS"));
            // No adapter list here; the OpenGL context names the GPU later.
            SoftwareMode.setCandidate();
        } else if (Boolean.getBoolean(SKIP_GPU_CHECK_PROPERTY)) {
            LOGGER.warn("GPU check skipped ({}=true); RTX Remix will try to start on any GPU",
                    SKIP_GPU_CHECK_PROPERTY);
            adapterVerdict = new GpuSupport.Verdict(GpuSupport.Status.SUPPORTED_NVIDIA, "GPU check skipped");
        } else {
            List<GpuSupport.Adapter> adapters = queryAdapters();
            adapterVerdict = GpuSupport.classifyAdapters(adapters, experimentalGpusAllowed());
            if (adapterVerdict.allowed()) {
                for (GpuSupport.Adapter adapter : adapters) {
                    if (adapter.name().equals(adapterVerdict.detail())) {
                        gpuName = adapter.name();
                        gpuMemoryBytes = adapter.memoryBytes();
                        break;
                    }
                }
            }
            switch (adapterVerdict.status()) {
                case SUPPORTED_NVIDIA -> LOGGER.info("RTX Remix capable GPU found: {}", adapterVerdict.detail());
                case EXPERIMENTAL_AMD, EXPERIMENTAL_INTEL -> LOGGER.warn(
                        "Experimental RTX Remix GPU found: {} ({}); set -D{}=false to keep Remix off",
                        adapterVerdict.detail(), adapterVerdict.status(), ALLOW_EXPERIMENTAL_PROPERTY);
                case UNSUPPORTED -> {
                    disable(Reason.UNSUPPORTED_GPU, adapterVerdict.detail());
                    if (GpuSupport.lacksRayTracing(adapters)) {
                        SoftwareMode.setCandidate();
                    }
                }
                case DRIVER_TOO_OLD -> disable(Reason.DRIVER_TOO_OLD, adapterVerdict.detail());
                case UNKNOWN -> LOGGER.warn(
                        "Could not list display adapters ({}); deciding from the GL context instead",
                        adapterVerdict.detail());
            }
            tier = adapterVerdict.status().tier();
        }
        disabledBeforeLaunch = disabled != null;
        return disabledBeforeLaunch;
    }

    /** Whether the pre-launch decision disabled Remix, so no rendering mixin applies. */
    public static synchronized boolean isDisabledBeforeLaunch() {
        return decided && disabledBeforeLaunch;
    }

    /**
     * Whether Minecraft's backend choice is replaced by OpenGL alone: when an adapter Remix
     * may run on, supported or experimental, was found, and when the adapters could not be
     * listed, since OpenGL is vanilla's default and the GL context check then decides.
     */
    public static synchronized boolean shouldForceOpenGl() {
        return decided && disabled == null
                && (adapterVerdict.allowed() || adapterVerdict.status() == GpuSupport.Status.UNKNOWN);
    }

    public static boolean isDisabled() {
        return disabled != null;
    }

    public static Disabled disabled() {
        return disabled;
    }

    /** Whether the GL context Minecraft created is on a GPU Remix may run on and has the interop extensions. */
    public static boolean isGlContextSupported() {
        return glContextSupported;
    }

    /**
     * The tier Remix runs on: the GL context's GPU once it is known, else the best adapter.
     * Null when neither was recognised; callers then treat the GPU as NVIDIA, as before
     * experimental tiers existed.
     */
    public static GpuSupport.Tier tier() {
        return tier;
    }

    /**
     * The name of the GPU Remix runs on: the adapter chosen before launch, else the GL
     * context's renderer string. Empty while neither is known.
     */
    public static String gpuName() {
        return gpuName;
    }

    /** The dedicated video memory of {@link #gpuName()}, 0 when Windows did not report it. */
    public static long gpuMemoryBytes() {
        return gpuMemoryBytes;
    }

    /** Whether Remix runs on an AMD or Intel GPU, with NVIDIA-only features off. */
    public static boolean isExperimentalTier() {
        GpuSupport.Tier value = tier;
        return value != null && value.experimental();
    }

    /** Disables Remix for the session. The first reason wins. */
    public static void disable(Reason reason, String detail) {
        synchronized (RemixSupport.class) {
            if (disabled != null) {
                return;
            }
            disabled = new Disabled(reason, detail == null ? "" : detail);
        }
        LOGGER.warn("RTX Remix is disabled ({}{}); Minecraft renders as vanilla this session",
                reason.name().toLowerCase(Locale.ROOT),
                detail == null || detail.isEmpty() ? "" : ": " + detail);
    }

    /**
     * Checks the GL context Minecraft created, on the render thread, before Remix starts:
     * its GPU, and the GL extensions the GL/Vulkan interop calls.
     *
     * @param extensions the interop extensions the context exposes
     */
    public static void onGlContextCreated(
            String vendor, String renderer, String version, Collection<String> extensions) {
        LOGGER.info("OpenGL context: {} / {} / {}", vendor, renderer, version);
        if (gpuName.isEmpty() && renderer != null) {
            gpuName = renderer.strip();
        }
        if (isDisabled()) {
            return;
        }
        if (Boolean.getBoolean(SKIP_GPU_CHECK_PROPERTY)) {
            GpuSupport.Tier named = GpuSupport.tierOf(renderer);
            tier = named == null ? GpuSupport.Tier.NVIDIA : named;
        } else {
            GpuSupport.Verdict verdict =
                    GpuSupport.classifyGlContext(vendor, renderer, version, experimentalGpusAllowed());
            switch (verdict.status()) {
                case SUPPORTED_NVIDIA, EXPERIMENTAL_AMD, EXPERIMENTAL_INTEL -> tier = verdict.status().tier();
                case DRIVER_TOO_OLD -> disable(Reason.DRIVER_TOO_OLD, verdict.detail());
                case UNSUPPORTED -> {
                    if (adapterVerdict.allowed()) {
                        // A hybrid machine whose capable GPU is not the one Minecraft runs on.
                        disable(Reason.WRONG_GPU, verdict.detail() + "; capable GPU: " + adapterVerdict.detail());
                    } else {
                        disable(Reason.UNSUPPORTED_GPU, verdict.detail());
                    }
                }
                // An unreadable context keeps the adapter's tier and is left to the
                // runtime's own initialization.
                case UNKNOWN -> {
                }
            }
            if (isDisabled()) {
                return;
            }
        }
        List<String> missing = GpuSupport.missingInteropExtensions(extensions);
        if (!missing.isEmpty()) {
            disable(Reason.INTEROP_UNSUPPORTED, String.join(", ", missing));
            return;
        }
        glSemaphoreSync = GpuSupport.glSemaphoreSync(extensions, Boolean.getBoolean(FORCE_FALLBACK_SYNC_PROPERTY));
        if (glSemaphoreSync) {
            LOGGER.info("GL interop sync: GL timeline semaphores (GL_NV_timeline_semaphore)");
        } else {
            LOGGER.warn("GL interop sync: CPU fallback (Vulkan host wait/signal and glFinish; costs some "
                    + "frame time) because {}", Boolean.getBoolean(FORCE_FALLBACK_SYNC_PROPERTY)
                    ? "-D" + FORCE_FALLBACK_SYNC_PROPERTY + "=true"
                    : "the GL driver lacks " + String.join(", ", missingOf(extensions)));
        }
        glContextSupported = true;
        if (isExperimentalTier()) {
            LOGGER.warn("RTX Remix runs in experimental {} mode: DLSS, Frame Generation and Reflex are off",
                    tier == GpuSupport.Tier.EXPERIMENTAL_AMD ? "AMD" : "Intel");
        }
    }

    /** Whether the GL interop syncs through GL timeline semaphores rather than the CPU fallback. */
    public static boolean glSemaphoreSync() {
        return glSemaphoreSync;
    }

    private static List<String> missingOf(Collection<String> extensions) {
        List<String> missing = new java.util.ArrayList<>(GpuSupport.GL_SEMAPHORE_SYNC_EXTENSIONS);
        missing.removeAll(extensions);
        return missing;
    }

    /**
     * True exactly once after Remix was disabled, for the one player notification. The kill
     * switch is the player's own choice, so it gets no notification, only the log line.
     */
    public static boolean takePendingNotification() {
        Disabled value = disabled;
        return value != null && value.reason() != Reason.KILL_SWITCH && NOTIFIED.compareAndSet(false, true);
    }

    /** True exactly once while Remix runs on an experimental tier, for its one notification. */
    public static boolean takeExperimentalNotification() {
        return !isDisabled() && isExperimentalTier() && EXPERIMENTAL_NOTIFIED.compareAndSet(false, true);
    }

    /**
     * Lists the display adapters: from the display class registry key through
     * {@code reg.exe}, and through PowerShell's CIM query when the registry gives
     * nothing. Each runs with a timeout and its output read as it comes.
     */
    private static List<GpuSupport.Adapter> queryAdapters() {
        String systemRoot = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
        // One key per adapter, never the whole class with /s: a driver keeps thousands of values
        // below its key, and dumping them all took over 13 seconds of every start.
        StringBuilder registry = new StringBuilder();
        boolean complete = true;
        for (int index = 0, missing = 0; index < 32 && missing < 3; index++) {
            String key = run(List.of(systemRoot + "\\System32\\reg.exe", "query",
                    DISPLAY_CLASS_KEY + String.format(Locale.ROOT, "\\%04d", index)), nativeCharset());
            if (key == null) {
                complete = false;
                key = "";
            }
            missing = key.isBlank() ? missing + 1 : 0;
            registry.append(key).append('\n');
        }
        List<GpuSupport.Adapter> adapters = GpuSupport.parseRegistryQuery(registry.toString());
        String source = "registry";
        if (adapters.isEmpty()) {
            String lines = run(
                    List.of(systemRoot + "\\System32\\WindowsPowerShell\\v1.0\\powershell.exe",
                            "-NoProfile", "-NonInteractive", "-Command", ADAPTER_QUERY),
                    StandardCharsets.UTF_8);
            complete = lines != null;
            adapters = GpuSupport.parseAdapterLines(complete ? lines : "");
            source = "PowerShell";
        }
        for (GpuSupport.Adapter adapter : adapters) {
            LOGGER.info("Display adapter ({}): {} (driver {}, {} MiB video memory)", source, adapter.name(),
                    adapter.windowsDriverVersion().isEmpty() ? "unknown" : adapter.windowsDriverVersion(),
                    adapter.memoryBytes() == 0 ? "unknown" : Long.toString(adapter.memoryBytes() >> 20));
        }
        return GpuSupport.trustedAdapters(adapters, complete);
    }

    private static Charset nativeCharset() {
        try {
            return Charset.forName(System.getProperty("native.encoding", "UTF-8"));
        } catch (RuntimeException e) {
            return StandardCharsets.UTF_8;
        }
    }

    /** Runs a command and returns its standard output, an empty string on failure, or null on timeout. */
    private static String run(List<String> command, Charset charset) {
        Process process = null;
        try {
            process = new ProcessBuilder(command)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            process.getOutputStream().close();
            InputStream stdout = process.getInputStream();
            CompletableFuture<byte[]> output = CompletableFuture.supplyAsync(() -> {
                try (stdout) {
                    return stdout.readAllBytes();
                } catch (IOException e) {
                    return new byte[0];
                }
            });
            if (!process.waitFor(ADAPTER_QUERY_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                LOGGER.warn("Display adapter query timed out: {}", command.get(0));
                return null;
            }
            return new String(output.get(ADAPTER_QUERY_TIMEOUT_SECONDS, TimeUnit.SECONDS), charset);
        } catch (IOException | ExecutionException | TimeoutException e) {
            LOGGER.warn("Display adapter query failed ({}): {}", command.get(0), e.toString());
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
