/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import com.mojang.blaze3d.platform.InputConstants;
import com.nvidia.rtxremix.ErrorCode;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.core.ExperimentalGpuConfig;
import com.nvidia.rtxremix.core.GpuSupport;
import com.nvidia.rtxremix.RemixException;
import com.nvidia.rtxremix.minecraft.camera.CameraController;
import com.nvidia.rtxremix.minecraft.input.RemixInputGate;
import com.nvidia.rtxremix.minecraft.input.RemixKeyboardAccess;
import com.nvidia.rtxremix.minecraft.input.RemixMouseAccess;
import com.nvidia.rtxremix.minecraft.terrain.ClientLightSnapshots;
import com.nvidia.rtxremix.minecraft.logic.ConfLayerDriver;
import com.nvidia.rtxremix.minecraft.logic.MarkerBlockScanner;
import com.nvidia.rtxremix.minecraft.logic.ZoneDefinition;
import com.nvidia.rtxremix.minecraft.logic.ZonePersistentState;
import com.nvidia.rtxremix.minecraft.logic.ZoneRegistry;
import com.nvidia.rtxremix.minecraft.particle.WaterSplashBurst;
import com.nvidia.rtxremix.minecraft.profiling.TracyGCListener;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.sky.SkyRenderer;
import com.nvidia.rtxremix.minecraft.settings.PerformanceProfile;
import com.nvidia.rtxremix.minecraft.settings.RtxSettingsScreen;
import com.nvidia.rtxremix.minecraft.settings.PerformanceProfiles;
import com.nvidia.rtxremix.minecraft.settings.RtxSettings;
import com.nvidia.rtxremix.minecraft.settings.RtxSettingsFactory;
import com.nvidia.rtxremix.minecraft.settings.RtxSettingsStore;
import com.nvidia.rtxremix.minecraft.software.MinecraftSectionSource;
import com.nvidia.rtxremix.minecraft.software.SoftwareMode;
import com.nvidia.rtxremix.minecraft.terrain.ClientLightSnapshotPolicy;
import com.nvidia.rtxremix.minecraft.terrain.LocalChunkBatchPacing;
import com.nvidia.rtxremix.minecraft.terrain.NeighbourReflagFilter;
import com.nvidia.rtxremix.minecraft.terrain.SkyLightSurfaceScanPolicy;
import com.nvidia.rtxremix.minecraft.texture.AtlasAnimationForwarder;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.ToIntBiFunction;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Canonical client runtime. Loaders translate their events into these methods;
 * renderer state and policy do not belong to a loader.
 */
public final class MinecraftClientRuntime implements MinecraftRuntime.Host {
    private static final long CAMERA_TIME_STEP_TICKS = 10L;
    private static final long CAMERA_TIME_FAST_STEP_TICKS = 250L;

    private static final SystemToast.SystemToastId DISABLED_TOAST =
            new SystemToast.SystemToastId(15000L);
    private static final SystemToast.SystemToastId EXPERIMENTAL_TOAST =
            new SystemToast.SystemToastId(15000L);
    /** Client ticks between requesting TAA-U and reading back whether it took. */
    private static final int UPSCALER_CHECK_DELAY_TICKS = 40;

    private int upscalerCheckTicks;

    private final RemixInputGate inputGate = MinecraftRuntime.inputGate();
    private final ToIntBiFunction<String, byte[]> configReader =
            (key, value) -> renderer().getRemixApi()
                    .getConfigVariableResolved(key, value);

    /** Ticks in a world before the chat line, so it is not lost among the join messages. */
    private static final int NOTICE_DELAY_TICKS = 60;

    private int noticeTicks;
    private Component toggleKeyName = Component.translatable("key.keyboard.f8");
    private boolean remixAvailable;
    private boolean bootstrapped;
    private boolean setupFinished;
    private boolean nativeExtractionSucceeded;
    private boolean frameReady;
    private boolean frameFailureLogged;
    private boolean menuReadFailureLogged;
    private boolean clientStarted;
    private boolean pendingJoin;
    private RtxSettings settings;
    private RtxSettingsStore settingsStore;
    private RemixRenderer rendererAwaitingNativeShutdown;

    public void bootstrap() {
        if (bootstrapped) {
            return;
        }
        MinecraftPlatform.Services platform = MinecraftPlatform.services();
        LoaderArchitectureContract.validateInstalled(platform);
        bootstrapped = true;
        MinecraftRuntime.install(this);
        MinecraftRuntime.LOGGER.info(
                "RTX Remix Renderer v{} initializing...",
                platform.modVersion());
        // Normally decided by the Mixin plugin already; this covers a launch
        // where the plugin did not run first.
        RemixSupport.decideBeforeLaunch();
        if (RemixSupport.isDisabled()) {
            // Nothing native is unpacked or loaded on a machine that cannot use it.
            remixAvailable = false;
            SoftwareMode.configure(platform.configDirectory(), new MinecraftSectionSource(),
                    outcome -> sayInChat(Minecraft.getInstance(), softwareText(outcome.key())));
            return;
        }
        applyLowProfileMemoryBudgets(platform.configDirectory().resolve("rtxremix.json"));
        nativeExtractionSucceeded = NativeExtractor.extractIfNeeded();
        TracyGCListener.install();
        MinecraftRuntime.LOGGER.info(NeighbourReflagFilter.effectiveStateLine());
        MinecraftRuntime.LOGGER.info(ClientLightSnapshotPolicy.effectiveStateLine());
        MinecraftRuntime.LOGGER.info(LocalChunkBatchPacing.effectiveStateLine());
        MinecraftRuntime.LOGGER.info(SkyLightSurfaceScanPolicy.effectiveStateLine());
        Path dll = RemixRenderer.runtimeDll(
                MinecraftPlatform.services().gameDirectory());
        remixAvailable = Files.isRegularFile(dll);
        if (remixAvailable) {
            MinecraftRuntime.LOGGER.info("Found RTX Remix SDK at: {}", dll);
        } else {
            MinecraftRuntime.LOGGER.warn("RTX Remix SDK not found at {}", dll);
            if (!nativeExtractionSucceeded) {
                MinecraftRuntime.LOGGER.warn(
                        "Extracting the runtime from the mod JAR failed this launch; "
                                + "see the error above. Relaunch to retry.");
            }
        }
    }

    /** Logs completion after the active loader has registered its thin adapter hooks. */
    public void finishSetup() {
        if (setupFinished) {
            return;
        }
        setupFinished = true;
        if (RemixSupport.isDisabled()) {
            MinecraftRuntime.LOGGER.warn(
                    "RTX Remix Renderer mod setup complete, with RTX Remix disabled");
        } else if (remixAvailable) {
            MinecraftRuntime.LOGGER.info("RTX Remix Renderer mod setup complete");
        } else {
            MinecraftRuntime.LOGGER.warn(
                    "RTX Remix Renderer mod setup complete, with path tracing disabled: "
                            + "the runtime is missing");
        }
    }

    @Override
    public void onClientStarted(Minecraft client) {
        if (clientStarted) {
            return;
        }
        clientStarted = true;
        if (RemixSupport.isDisabled()) {
            disableForSession(null, null);
            return;
        }
        if (!remixAvailable) {
            disableForSession(RemixSupport.Reason.RUNTIME_MISSING,
                    RemixRenderer.runtimeDll(MinecraftPlatform.services().gameDirectory()).toString());
            return;
        }
        if (!RemixSupport.isGlContextSupported()) {
            // The window is not on an OpenGL context Remix was checked against,
            // for instance because vanilla chose its Vulkan backend.
            disableForSession(RemixSupport.Reason.RUNTIME_FAILED,
                    "Minecraft is not running on a checked OpenGL context");
            return;
        }
        RemixRenderer renderer = null;
        try {
            renderer = new RemixRenderer();
            renderer.initialize();
            if (RemixSupport.isExperimentalTier()) {
                selectExperimentalUpscaler(renderer.getRemixApi());
            }
            settings = RtxSettingsFactory.build(renderer);
            Path configPath = MinecraftPlatform.services()
                    .configDirectory().resolve("rtxremix.json");
            settingsStore = new RtxSettingsStore(configPath);
            PerformanceProfiles profiles = settings.performanceProfiles();
            if (profiles != null) {
                profiles.beginLoad();
            }
            try {
                settingsStore.load(settings);
            } finally {
                if (profiles != null) {
                    profiles.endLoad();
                }
            }
            applyLaunchPreset(renderer);
            MinecraftRuntime.publishRenderer(renderer);
            MinecraftRuntime.LOGGER.info("RTX Remix renderer created successfully");
            if (pendingJoin) {
                onJoin(client);
            }
        } catch (RemixException e) {
            retainFailedRenderer(renderer);
            MinecraftRuntime.LOGGER.error(
                    "Failed to initialize RTX Remix renderer", e);
            // The game keeps running as vanilla rather than stopping.
            disableForSession(
                    e.getErrorCode() == ErrorCode.HRESULT_DRIVER_VERSION_BELOW_MINIMUM
                            ? RemixSupport.Reason.DRIVER_TOO_OLD
                            : RemixSupport.Reason.RUNTIME_FAILED,
                    String.valueOf(e.getMessage()));
        } catch (Exception e) {
            retainFailedRenderer(renderer);
            MinecraftRuntime.LOGGER.error(
                    "Failed to initialize RTX Remix renderer", e);
            disableForSession(RemixSupport.Reason.RUNTIME_FAILED, e.toString());
        }
    }

    /**
     * Turns Remix off for the rest of the session and drops what the capture hooks
     * gathered before the decision, so nothing more is captured or kept.
     */
    private void disableForSession(RemixSupport.Reason reason, String detail) {
        if (reason != null) {
            RemixSupport.disable(reason, detail);
        }
        remixAvailable = false;
        AtlasAnimationForwarder.pause();
        com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache.clearAll();
        com.nvidia.rtxremix.minecraft.texture.GlyphStagingImages.clear();
        com.nvidia.rtxremix.minecraft.sky.MinecraftStarField.clear();
    }

    private void retainFailedRenderer(RemixRenderer renderer) {
        MinecraftRuntime.publishRenderer(null);
        settings = null;
        settingsStore = null;
        if (renderer == null) {
            return;
        }
        try {
            renderer.shutdown();
        } catch (Exception cleanupFailure) {
            MinecraftRuntime.LOGGER.error(
                    "Failed to clean up RTX Remix after initialization failure",
                    cleanupFailure);
        }
        rendererAwaitingNativeShutdown = renderer;
    }

    public RtxSettings settings() {
        return settings;
    }

    public boolean isRemixAvailable() {
        return remixAvailable;
    }

    /**
     * On an experimental GPU, Remix was started with XeSS requested; options resolve during
     * startup, so the resolved value shows whether the runtime took it. If not, TAA-U is
     * requested by each documented spelling in turn, and checked once frames have resolved
     * it; if that fails too, the runtime's default stays.
     */
    private void selectExperimentalUpscaler(RemixAPI api) {
        String resolved = readOption(api, ExperimentalGpuConfig.UPSCALER_OPTION);
        if (ExperimentalGpuConfig.interpret(resolved) == ExperimentalGpuConfig.Upscaler.XESS) {
            MinecraftRuntime.LOGGER.info("Experimental GPU: upscaler set to XeSS ({} = {})",
                    ExperimentalGpuConfig.UPSCALER_OPTION, resolved);
            return;
        }
        MinecraftRuntime.LOGGER.warn("Experimental GPU: XeSS was not taken ({} = {}); trying TAA-U",
                ExperimentalGpuConfig.UPSCALER_OPTION, resolved);
        for (String candidate : ExperimentalGpuConfig.TAAU_CANDIDATES) {
            try {
                api.setConfigVariable(ExperimentalGpuConfig.UPSCALER_OPTION, candidate);
                upscalerCheckTicks = UPSCALER_CHECK_DELAY_TICKS;
                MinecraftRuntime.LOGGER.info("Experimental GPU: requested {} = {}",
                        ExperimentalGpuConfig.UPSCALER_OPTION, candidate);
                return;
            } catch (RuntimeException e) {
                MinecraftRuntime.LOGGER.warn("Experimental GPU: {} = {} rejected: {}",
                        ExperimentalGpuConfig.UPSCALER_OPTION, candidate, e.toString());
            }
        }
        MinecraftRuntime.LOGGER.warn("Experimental GPU: neither XeSS nor TAA-U could be selected; "
                + "the runtime's default upscaler stays ({})", resolved);
    }

    /** Logs, once the runtime has resolved a few frames, whether the TAA-U request took. */
    private void verifyExperimentalUpscaler() {
        if (upscalerCheckTicks <= 0 || --upscalerCheckTicks > 0) {
            return;
        }
        RemixRenderer renderer = renderer();
        if (renderer == null || !renderer.isInitialized()) {
            return;
        }
        String resolved = readOption(renderer.getRemixApi(), ExperimentalGpuConfig.UPSCALER_OPTION);
        if (ExperimentalGpuConfig.interpret(resolved) == ExperimentalGpuConfig.Upscaler.TAAU) {
            MinecraftRuntime.LOGGER.info("Experimental GPU: upscaler set to TAA-U ({} = {})",
                    ExperimentalGpuConfig.UPSCALER_OPTION, resolved);
        } else {
            MinecraftRuntime.LOGGER.warn("Experimental GPU: TAA-U was not taken; "
                    + "the runtime's upscaler stays ({} = {})", ExperimentalGpuConfig.UPSCALER_OPTION, resolved);
        }
    }

    private static String readOption(RemixAPI api, String key) {
        try {
            return api.getConfigVariableResolved(key);
        } catch (RuntimeException e) {
            return "unreadable: " + e.getMessage();
        }
    }

    /** Tells the player once that Remix runs in experimental AMD or Intel mode. */
    private static void notifyExperimentalOnce(Minecraft client) {
        if (client == null || client.gui == null || client.gui.overlay() != null
                || !RemixSupport.takeExperimentalNotification()) {
            return;
        }
        String vendor = RemixSupport.tier() == GpuSupport.Tier.EXPERIMENTAL_AMD ? "AMD" : "Intel";
        SystemToast.addOrUpdate(
                client.gui.toastManager(),
                EXPERIMENTAL_TOAST,
                Component.translatable("rtxremix.experimental.title"),
                Component.translatable("rtxremix.experimental.message", vendor));
    }

    /** Whether RTX Remix is off for this session and the game runs as vanilla. */
    public boolean isRemixDisabled() {
        return RemixSupport.isDisabled();
    }

    /**
     * Tells the player once, with a toast that does not block, that RTX Remix is off
     * and why. Waits for the loading overlay to finish so the toast is seen.
     */
    private static void notifyDisabledOnce(Minecraft client) {
        if (client == null || client.gui == null || client.gui.overlay() != null) {
            return;
        }
        if (!RemixSupport.takePendingNotification()) {
            return;
        }
        if (SoftwareMode.isAvailable()) {
            // Software ray tracing takes over; the first world's chat line says so.
            return;
        }
        RemixSupport.Disabled disabled = RemixSupport.disabled();
        String detail = disabled.detail();
        // The full detail, an exception message perhaps, is in the log.
        if (detail.length() > 80) {
            detail = detail.substring(0, 77) + "...";
        }
        Component reason = detail.isEmpty()
                ? Component.translatable(disabled.reason().translationKey() + ".short")
                : Component.translatable(disabled.reason().translationKey(), detail);
        MinecraftRuntime.LOGGER.info(
                "Showing the player why RTX Remix is disabled: {}", reason.getString());
        SystemToast.addOrUpdate(
                client.gui.toastManager(),
                DISABLED_TOAST,
                Component.translatable("rtxremix.disabled.title"),
                reason);
    }

    public void saveSettings() {
        if (settings != null && settingsStore != null) {
            settingsStore.save(settings);
        }
    }

    public void onClientTick(Minecraft client) {
        if (RemixSupport.isDisabled()) {
            notifyDisabledOnce(client);
            return;
        }
        notifyExperimentalOnce(client);
        verifyExperimentalUpscaler();
        WaterSplashBurst.tick(client);
        try (ProfileScope ignored =
                ProfileScope.begin("ClientTick.END.benchmark")) {
            RemixRenderer renderer = renderer();
            if (renderer != null) {
                renderer.getCameraController().onClientTick(client);
                renderer.getBenchmarkController().onClientTick(client);
            }
        }
    }

    /**
     * The mod's key-binding category. Its label is the translation key
     * {@code key.category.rtx_remix_renderer.rtxremix}; the loader registers it
     * before the bindings in it.
     */
    public static final KeyMapping.Category KEY_CATEGORY = new KeyMapping.Category(
            Identifier.fromNamespaceAndPath("rtx_remix_renderer", "rtxremix"));

    public static KeyMapping createToggleHeldLightsKey() {
        return new KeyMapping(
                "key.rtxremix.toggleHeldLights",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_G,
                KEY_CATEGORY);
    }

    public static KeyMapping createToggleRtxKey() {
        return new KeyMapping(
                "key.rtxremix.toggleRtx",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F8,
                KEY_CATEGORY);
    }

    public static KeyMapping createOpenSettingsKey() {
        return new KeyMapping(
                "key.rtxremix.openSettings",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_F9,
                KEY_CATEGORY);
    }

    public void handleKeyMappings(
            Minecraft client,
            KeyMapping toggleHeldLights,
            KeyMapping toggleRtx,
            KeyMapping openSettings) {
        if (RemixSupport.isDisabled()) {
            tellRendererOnce(client, toggleRtx);
            // Drain the presses so they do not queue up, and leave everything vanilla.
            while (toggleHeldLights != null && toggleHeldLights.consumeClick()) {
                // discard
            }
            boolean toggleSoftware = false;
            while (toggleRtx != null && toggleRtx.consumeClick()) {
                toggleSoftware = !toggleSoftware;
            }
            if (toggleSoftware && SoftwareMode.isCandidate() && client.player != null) {
                Component message = softwareText(SoftwareMode.toggle().key());
                client.player.sendOverlayMessage(message);
            }
            while (openSettings != null && openSettings.consumeClick()) {
                // discard
            }
            return;
        }
        if (toggleHeldLights != null) {
            try (ProfileScope ignored =
                    ProfileScope.begin("ClientTick.END.heldLightsKeybind")) {
                while (toggleHeldLights.consumeClick()) {
                    toggleHeldLights();
                }
            }
        }

        boolean settingsPressed = false;
        while (openSettings != null && openSettings.consumeClick()) {
            settingsPressed = true;
        }
        if (settingsPressed && client.gui.screen() == null && settings() != null) {
            client.gui.setScreen(new RtxSettingsScreen(null, settings(), this::saveSettings));
        }

        if (toggleRtx == null) {
            return;
        }
        int presses = 0;
        while (toggleRtx.consumeClick()) {
            presses++;
        }
        // Several queued presses have the same net effect as one exactly when
        // their count is odd; consume the whole queue so every loader
        // integration observes the same toggle semantics.
        if ((presses & 1) != 0) {
            toggleRtxFromKey(client);
        }
    }

    /**
     * Says once, in the chat of the session's first world, what draws the game when RTX Remix does
     * not. The toast at the title screen is easy to miss.
     */
    private void tellRendererOnce(Minecraft client, KeyMapping toggleRtx) {
        if (noticeTicks > NOTICE_DELAY_TICKS || client.player == null || client.level == null) {
            return;
        }
        if (toggleRtx != null) {
            toggleKeyName = toggleRtx.getTranslatedKeyMessage();
        }
        if (++noticeTicks <= NOTICE_DELAY_TICKS) {
            return;
        }
        SoftwareMode.Notice notice = SoftwareMode.notice();
        MinecraftRuntime.LOGGER.info("Renderer notice for the player: {}", notice);
        if (notice.key() != null) {
            sayInChat(client, softwareText(notice.key()));
        } else if (notice == SoftwareMode.Notice.REMIX_REASON) {
            sayInChat(client, Component.translatable(RemixSupport.disabled().reason().translationKey() + ".short"));
        }
    }

    /** A software ray tracing text; every one may name the key that toggles it. */
    private Component softwareText(String key) {
        return Component.translatable(key, toggleKeyName);
    }

    private static void sayInChat(Minecraft client, Component message) {
        if (client.player != null) {
            client.player.sendSystemMessage(message);
        }
    }

    public void toggleHeldLights() {
        boolean off = com.nvidia.rtxremix.minecraft.light.HeldLightState
                .toggleLocalHeldLights();
        MinecraftRuntime.LOGGER.info("Held lights {}", off ? "off" : "on");
    }

    public void toggleRtxFromKey(Minecraft client) {
        boolean enabled = !MinecraftRuntime.isRtxEnabled();
        MinecraftRuntime.setRtxEnabled(enabled);
        if (client.player != null) {
            client.player.sendOverlayMessage(
                    Component.translatable(
                            "rtxremix.command.rtx.toggle",
                            Component.translatable(
                                    enabled ? "rtxremix.command.on" : "rtxremix.command.off")));
        }
    }

    public void onClientResourcesReload(ResourceManager manager) {
        if (RemixSupport.isDisabled()) {
            SoftwareMode.reset(true);
            return;
        }
        com.nvidia.rtxremix.minecraft.light.BlockLightRuleManager.reload(manager);
        RemixRenderer renderer = renderer();
        if (renderer != null) {
            renderer.requestTextureReload();
        }
    }

    public void onClientChunkUnload(int chunkX, int chunkZ) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        RemixRenderer renderer = renderer();
        if (renderer != null && renderer.getChunkManager() != null) {
            renderer.getChunkManager().onChunkUnloaded(chunkX, chunkZ);
        }
        Minecraft client = Minecraft.getInstance();
        if (client.levelRenderer
                instanceof com.nvidia.rtxremix.minecraft.terrain
                        .WorldRendererTerrainAccess access) {
            access.rtxremix$onNeighbourColumnInvalidated(chunkX, chunkZ);
        }
    }

    public void onServerChunkLoad(MinecraftServer server, LevelChunk chunk) {
        RemixRenderer renderer = renderer();
        if (renderer != null
                && Minecraft.getInstance().getSingleplayerServer() == server) {
            MarkerBlockScanner.scanChunk(renderer.getZoneRegistry(), chunk);
        }
    }

    public void captureBlockOutline(
            ClientLevel world,
            BlockPos pos,
            BlockState state,
            Entity entity,
            Camera camera,
            float tickDelta) {
        RemixRenderer renderer = renderer();
        if (world == null
                || renderer == null
                || !renderer.isInitialized()
                || !MinecraftRuntime.isRtxEnabled()) {
            return;
        }
        com.nvidia.rtxremix.minecraft.entity.MinecraftBlockOutlineCapture.capture(
                renderer.getBlockOutlinePass(),
                world,
                pos,
                state,
                entity,
                camera,
                tickDelta);
    }

    @Override
    public void beginWorldRenderFrame() {
        RemixRenderer renderer = renderer();
        if (renderer != null && renderer.isInitialized()) {
            renderer.beginBlockOutlineFrame();
            renderer.beginWorldRenderFrame();
        }
    }

    @Override
    public void markFrameReady() {
        RemixRenderer renderer = renderer();
        frameReady = renderer != null && renderer.isInitialized();
    }

    public void onDisconnect() {
        pendingJoin = false;
        if (RemixSupport.isDisabled()) {
            return;
        }
        releaseMenuCapture();
        RemixRenderer renderer = renderer();
        if (renderer == null) {
            return;
        }
        releaseWorldSession(renderer);
    }

    private static void releaseWorldSession(RemixRenderer renderer) {
        renderer.getBenchmarkController().onDisconnect(renderer.getPerfTimer());
        renderer.getCameraController().resetSession();
        releaseWorldState(renderer);
    }

    private static void releaseWorldState(RemixRenderer renderer) {
        renderer.getZoneRegistry().clear();
        if (renderer.getConfLayerDriver() != null) {
            renderer.getConfLayerDriver().onWorldLeave();
        }
        if (renderer.isInitialized()) {
            renderer.clearWorld();
        }
    }

    public void onJoin(Minecraft client) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        pendingJoin = true;
        releaseMenuCapture();
        RemixRenderer renderer = renderer();
        if (renderer == null) {
            return;
        }
        pendingJoin = false;
        // JOIN and DISCONNECT are not paired during server reconfiguration.
        // Release state owned by the previous world before acquiring this one,
        // but preserve an idle pending benchmark: QuickPlay's initial JOIN is
        // the event that pending trigger is waiting for.
        renderer.getBenchmarkController().onWorldJoin(renderer.getPerfTimer());
        if (renderer.getCameraController().state()
                != CameraController.State.IDLE) {
            renderer.getCameraController().resetSession();
        }
        releaseWorldState(renderer);
        ZoneRegistry zones = renderer.getZoneRegistry();
        restoreWorldSavedZones(client, renderer, zones);
        acquireWorldConfLayers(client, renderer);
    }

    public void onClientStopping() {
        SoftwareMode.onClientStopping();
        releaseMenuCapture();
        TracyGCListener.uninstall();
        frameReady = false;
        RemixRenderer renderer = renderer();
        if (renderer != null) {
            renderer.shutdown();
        }
    }

    @Override
    public void shutdownAfterMinecraftClose() {
        RemixRenderer renderer = renderer();
        if (renderer != null) {
            renderer.shutdownNativeRuntime();
            MinecraftRuntime.publishRenderer(null);
        }
        RemixRenderer failedRenderer = rendererAwaitingNativeShutdown;
        rendererAwaitingNativeShutdown = null;
        if (failedRenderer != null && failedRenderer != renderer) {
            failedRenderer.shutdownNativeRuntime();
        }
    }

    public RemixRenderer renderer() {
        return MinecraftRuntime.renderer();
    }

    @Override
    public void setRtxEnabled(boolean enabled) {
        Minecraft client = Minecraft.getInstance();
        if (client != null && !client.isSameThread()) {
            throw new IllegalStateException(
                    "setRtxEnabled must run on the render thread");
        }
        if (MinecraftRuntime.isRtxEnabled() == enabled) {
            return;
        }
        if (!enabled && client != null && client.level != null) {
            ClientLightSnapshots.publishRealSnapshots(client.level);
        }
        MinecraftRuntime.publishFeatureState(
                enabled,
                MinecraftRuntime.isEntitiesEnabled(),
                MinecraftRuntime.isWorldEnabled(),
                MinecraftRuntime.isSkyEnabled(),
                MinecraftRuntime.isBlockEntitiesEnabled(),
                MinecraftRuntime.isParticlesEnabled(),
                MinecraftRuntime.isFirstPersonSmokeEnabled());
        if (enabled) {
            AtlasAnimationForwarder.resume();
        } else {
            AtlasAnimationForwarder.pause();
        }
        if (client == null) {
            return;
        }
        client.execute(() -> {
            RemixRenderer renderer = renderer();
            if (renderer != null
                    && renderer.isInitialized()
                    && renderer.getChunkManager() != null) {
                renderer.getChunkManager().clear();
            }
            if (client.levelRenderer != null) {
                LongSet built = enabled
                        ? MinecraftRuntime.builtSections(client)
                        : LongSets.emptySet();
                client.levelExtractor.allChanged();
                if (enabled) {
                    MinecraftRuntime.recaptureTerrainForRemix(client, built);
                }
            }
        });
    }

    @Override
    public void setSkyEnabled(boolean enabled) {
        MinecraftRuntime.publishFeatureState(
                MinecraftRuntime.isRtxEnabled(),
                MinecraftRuntime.isEntitiesEnabled(),
                MinecraftRuntime.isWorldEnabled(),
                enabled,
                MinecraftRuntime.isBlockEntitiesEnabled(),
                MinecraftRuntime.isParticlesEnabled(),
                MinecraftRuntime.isFirstPersonSmokeEnabled());
        SkyRenderer.setEnabled(enabled);
    }

    @Override
    public void openRemixMenu(RemixInputGate.Menu menu) {
        RemixRenderer renderer = renderer();
        if (renderer == null
                || !renderer.isInitialized()
                || inputGate.isCaptureSessionOpen()) {
            return;
        }
        try {
            inputGate.open(menu, renderer.getRemixApi()::setConfigVariable);
            takeInputFromMinecraft();
        } catch (Exception e) {
            MinecraftRuntime.LOGGER.warn("Failed to open Remix menu", e);
        }
    }

    @Override
    public void toggleRemixMenu() {
        if (inputGate.isCaptureSessionOpen()) {
            releaseMenuCapture();
            relockCursorUnlessScreenOpen();
        } else {
            openRemixMenu(RemixInputGate.Menu.DEVELOPER);
        }
    }

    @Override
    public void followRemixMenuVisibility() {
        RemixRenderer renderer = renderer();
        if (renderer == null || !renderer.isInitialized()) {
            return;
        }
        RemixInputGate.VisibilityChange change;
        try {
            change = inputGate.followVisibility(configReader);
        } catch (RemixException e) {
            if (!menuReadFailureLogged) {
                MinecraftRuntime.LOGGER.warn(
                        "Failed to read Remix menu visibility", e);
                menuReadFailureLogged = true;
            }
            return;
        }
        menuReadFailureLogged = false;
        switch (change) {
            case OPENED -> takeInputFromMinecraft();
            case CLOSED -> {
                KeyMapping.releaseAll();
                relockCursorUnlessScreenOpen();
            }
            case OWN_WRITE_OVERDUE -> MinecraftRuntime.LOGGER.warn(
                    "Remix did not apply the mod's rtx.showUI write after {} frames",
                    RemixInputGate.OWN_WRITE_OVERDUE_FRAMES);
            case NONE -> {
            }
        }
    }

    @Override
    public boolean shouldCaptureFirstPersonModel() {
        RemixRenderer renderer = renderer();
        return frameReady
                && renderer != null
                && renderer.isInitialized()
                && MinecraftRuntime.isRtxEnabled();
    }

    @Override
    public void submitRemixFrameIfReady() {
        if (!frameReady) {
            return;
        }
        frameReady = false;
        RemixRenderer renderer = renderer();
        if (renderer == null || !renderer.isInitialized()) {
            return;
        }
        if (!MinecraftRuntime.isHostSurfaceAcquired()) {
            // Minimized: Minecraft will not present this frame, so a submitted Remix
            // frame would stay unpresented and the next submit would fail.
            return;
        }
        try (ProfileScope callbackScope = ProfileScope.begin("WorldRender.END")) {
            int remixTexture;
            try {
                renderer.renderAndSubmitFrame();
                remixTexture = renderer.acquireHostOutputTexture();
            } catch (RuntimeException e) {
                if (!frameFailureLogged) {
                    MinecraftRuntime.LOGGER.error(
                            "Remix frame failed; skipping compositing this frame", e);
                    frameFailureLogged = true;
                }
                return;
            }
            frameFailureLogged = false;
            if (remixTexture > 0
                    && MinecraftRuntime.isRtxEnabled()) {
                renderer.compositeHostOutput(remixTexture);
            }
        }
    }

    @Override
    public void togglePathRecording() {
        RemixRenderer renderer = renderer();
        Minecraft client = Minecraft.getInstance();
        if (renderer == null || !renderer.isInitialized()) {
            sendCameraMessage(client, "Camera recording unavailable.");
            return;
        }
        String message = renderer.getCameraController().toggleRecording();
        sendCameraMessage(client, message);
    }

    @Override
    public boolean shouldHandlePlainPathRecordingShortcut() {
        RemixRenderer renderer = renderer();
        return renderer != null
                && renderer.isInitialized()
                && renderer.getCameraController().shouldHandleRecordingShortcut();
    }

    @Override
    public boolean handleCameraTimeShortcut(int key, int action, int mods) {
        if (action != InputConstants.PRESS && action != InputConstants.REPEAT) {
            return false;
        }
        int direction = switch (key) {
            case InputConstants.KEY_EQUALS -> 1;
            case InputConstants.KEY_MINUS -> -1;
            default -> 0;
        };
        RemixRenderer renderer = renderer();
        if (direction == 0
                || renderer == null
                || !renderer.isInitialized()) {
            return false;
        }
        CameraController controller = renderer.getCameraController();
        if (controller == null || !controller.isRecording()) {
            return false;
        }
        long step = (mods & InputConstants.MOD_CONTROL) != 0
                ? CAMERA_TIME_FAST_STEP_TICKS
                : CAMERA_TIME_STEP_TICKS;
        Long time = controller.adjustTimeOfDay(direction * step);
        sendCameraActionBar(
                Minecraft.getInstance(),
                time == null ? "No world loaded." : "Time of day: " + time);
        return true;
    }

    private void releaseMenuCapture() {
        RemixRenderer renderer = renderer();
        try {
            if (renderer != null && renderer.isInitialized()) {
                inputGate.close((option, value) ->
                        renderer.getRemixApi().setConfigVariable(option, value));
            }
        } catch (Exception e) {
            MinecraftRuntime.LOGGER.warn(
                    "Failed to hide Remix menu while releasing input capture", e);
        } finally {
            KeyMapping.releaseAll();
        }
    }

    private static void takeInputFromMinecraft() {
        Minecraft client = Minecraft.getInstance();
        KeyMapping.releaseAll();
        ((RemixKeyboardAccess) client.keyboardHandler)
                .rtxremix$resetDebugKeyState();
        try {
            ((RemixMouseAccess) client.mouseHandler)
                    .rtxremix$releaseActiveButton();
        } finally {
            client.mouseHandler.releaseMouse();
        }
    }

    private static void relockCursorUnlessScreenOpen() {
        Minecraft client = Minecraft.getInstance();
        if (client.gui.screen() == null) {
            client.mouseHandler.grabMouse();
        }
    }

    private static void sendCameraMessage(Minecraft client, String message) {
        if (client != null && client.player != null) {
            client.player.sendSystemMessage(
                    Component.translatable("rtxremix.camera.overlay", message));
        }
    }

    private static void sendCameraActionBar(Minecraft client, String message) {
        if (client != null && client.player != null) {
            client.player.sendOverlayMessage(
                    Component.translatable("rtxremix.camera.overlay", message));
        }
    }

    /**
     * Lowers the mod's own memory budgets when the saved performance profile is Low (or Auto
     * resolving to Low, or Custom on Remix's Low preset). The budgets are the existing
     * {@code rtxremix.*} tunables, read once when their classes load, so this runs at
     * bootstrap, before any of them, and a launch that sets one keeps its own value. A profile
     * chosen in the menu takes effect here at the next launch.
     */
    private static void applyLowProfileMemoryBudgets(Path settingsFile) {
        PerformanceProfile saved = PerformanceProfile.fromOrdinal(RtxSettingsStore
                .peekInt(settingsFile, PerformanceProfile.SETTING_ID)
                .orElse(PerformanceProfile.AUTO.ordinal()));
        boolean low = switch (saved) {
            case AUTO -> RtxSettingsFactory.autoProfile() == PerformanceProfile.LOW;
            case LOW -> true;
            case CUSTOM -> RtxSettingsStore.peekInt(settingsFile, PerformanceProfile.GRAPHICS_PRESET_ID)
                    .orElse(-1) == PerformanceProfile.REMIX_PRESET_LOW;
            default -> false;
        };
        if (!low) {
            return;
        }
        List<String> applied = new ArrayList<>();
        for (Map.Entry<String, String> budget : PerformanceProfile.LOW_MEMORY_PROPERTIES.entrySet()) {
            if (System.getProperty(budget.getKey()) == null) {
                System.setProperty(budget.getKey(), budget.getValue());
                applied.add(budget.getKey() + "=" + budget.getValue());
            }
        }
        MinecraftRuntime.LOGGER.info("Low performance profile ({}): reduced memory budgets {}",
                saved.id(), applied.isEmpty() ? "(all set by the launch)" : String.join(", ", applied));
    }

    private static void applyLaunchPreset(RemixRenderer renderer) {
        String name = System.getProperty("rtxremix.preset");
        if (name == null || name.isBlank()) {
            return;
        }
        Optional<QualityPreset> preset = QualityPreset.byId(name.strip());
        if (preset.isEmpty()) {
            MinecraftRuntime.LOGGER.warn(
                    "No preset '{}'. Available: {}",
                    name,
                    String.join(", ", QualityPreset.ids()));
            return;
        }
        preset.get().writeTo(renderer.getRemixApi()::setConfigVariable);
        MinecraftRuntime.LOGGER.info(
                "Remix graphics preset '{}' applied for this session", name);
    }

    private static void acquireWorldConfLayers(
            Minecraft client, RemixRenderer renderer) {
        ConfLayerDriver driver = renderer.getConfLayerDriver();
        if (driver == null) {
            return;
        }
        MinecraftServer server = client.getSingleplayerServer();
        if (server == null) {
            driver.onWorldLeave();
            return;
        }
        server.execute(() -> {
            Path worldDir;
            try {
                worldDir = server.getWorldPath(LevelResource.ROOT).normalize();
            } catch (RuntimeException e) {
                MinecraftRuntime.LOGGER.error(
                        "Failed to resolve the world directory for conf layers", e);
                return;
            }
            client.execute(() -> {
                if (client.getSingleplayerServer() == server
                        && MinecraftRuntime.renderer() == renderer
                        && renderer.getConfLayerDriver() == driver) {
                    driver.onWorldJoin(worldDir);
                }
            });
        });
    }

    private static void restoreWorldSavedZones(
            Minecraft client,
            RemixRenderer renderer,
            ZoneRegistry targetRegistry) {
        MinecraftServer server = client.getSingleplayerServer();
        if (server == null) {
            return;
        }
        server.execute(() -> {
            Collection<ZoneDefinition> saved;
            try {
                ZonePersistentState state =
                        ZonePersistentState.getIfPresent(server);
                saved = state != null ? state.snapshot() : List.of();
            } catch (RuntimeException e) {
                MinecraftRuntime.LOGGER.error(
                        "Failed to load world-saved RTX Remix zones", e);
                return;
            }
            client.execute(() -> {
                if (client.getSingleplayerServer() != server
                        || MinecraftRuntime.renderer() != renderer
                        || renderer.getZoneRegistry() != targetRegistry) {
                    return;
                }
                targetRegistry.putAll(saved);
                MarkerBlockScanner.rescan(
                        server,
                        targetRegistry,
                        () -> client.getSingleplayerServer() == server
                                && MinecraftRuntime.renderer() == renderer
                                && renderer.getZoneRegistry() == targetRegistry);
            });
        });
    }
}
