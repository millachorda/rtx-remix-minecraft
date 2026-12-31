/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.minecraft.MinecraftClientRuntime;
import com.nvidia.rtxremix.minecraft.MinecraftParticleHooks;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import com.nvidia.rtxremix.minecraft.RtxClientCommands;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlock;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlockEntity;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconScreenHandler;
import com.nvidia.rtxremix.minecraft.entity.CopperBeaconBlockEntityRenderer;
import com.nvidia.rtxremix.minecraft.particle.rapids.RapidFoamDotParticle;
import com.nvidia.rtxremix.minecraft.particle.rapids.RapidFoamParticle;
import com.nvidia.rtxremix.minecraft.particle.rapids.RapidFoamParticles;
import com.nvidia.rtxremix.minecraft.particle.rapids.RapidMistParticle;
import com.nvidia.rtxremix.minecraft.particle.rapids.WaterRapidParticleSpawner;
import com.nvidia.rtxremix.minecraft.screen.CopperBeaconScreen;
import com.nvidia.rtxremix.minecraft.settings.MinecraftSettingsButton;
import java.util.ArrayList;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Client-only NeoForge adapter installation. */
final class NeoForgeClientBootstrap {
    static final MinecraftClientRuntime RUNTIME = new MinecraftClientRuntime();
    private static final Identifier RELOAD_LISTENER_ID =
            Identifier.fromNamespaceAndPath(RtxRemixNeoForge.MOD_ID, "client_resources");

    private NeoForgeClientBootstrap() {
    }

    private static KeyMapping toggleHeldLights;
    private static KeyMapping toggleRtx;
    private static KeyMapping openSettings;

    static void install(IEventBus modBus) {
        MinecraftTerrainHooks.install(new NeoForgeTerrainHooks());
        MinecraftParticleHooks.install(
                WaterRapidParticleSpawner::spawnRandomDisplayParticles);
        NeoForgeNetworking.installClientSender();
        RUNTIME.bootstrap();
        modBus.addListener(NeoForgeClientBootstrap::onRegister);
        modBus.addListener(NeoForgeClientBootstrap::onRegisterLayers);
        modBus.addListener(NeoForgeClientBootstrap::onRegisterKeyMappings);
        modBus.addListener(NeoForgeClientBootstrap::onRegisterReloadListeners);
        modBus.addListener(NeoForgeRemixTexturePack::onAddPackFinders);
        IEventBus gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener(NeoForgeClientBootstrap::onClientTick);
        gameBus.addListener(NeoForgeClientBootstrap::onLogout);
        gameBus.addListener(NeoForgeClientBootstrap::onLogin);
        gameBus.addListener(NeoForgeClientBootstrap::onBlockOutlineExtract);
        gameBus.addListener(NeoForgeClientBootstrap::onScreenInit);
        gameBus.addListener(NeoForgeClientBootstrap::onRegisterCommands);
        gameBus.addListener(NeoForgeClientBootstrap::onShutdown);
        gameBus.addListener(NeoForgeClientBootstrap::onChunkUnload);
        gameBus.addListener(NeoForgeClientBootstrap::onChunkLoad);
        RUNTIME.finishSetup();
    }

    // Client objects are registered under the id of the common object they serve.
    private static void onRegister(RegisterEvent event) {
        event.register(ClientRegistries.MENU_SCREEN, id(CopperBeaconBlock.ID), () -> beaconScreen());
        event.register(ClientRegistries.BLOCK_ENTITY_RENDERER, id(CopperBeaconBlock.ID), () -> beaconRenderer());
        event.register(ClientRegistries.PARTICLE_PROVIDER, id("rapid_foam"),
                () -> ParticleResources.instantiateSpriteParticleRegistration(
                        RapidFoamParticles.RAPID_FOAM, RapidFoamParticle.Factory::new));
        event.register(ClientRegistries.PARTICLE_PROVIDER, id("rapid_foam_dot"),
                () -> ParticleResources.instantiateSpriteParticleRegistration(
                        RapidFoamParticles.RAPID_FOAM_DOT, RapidFoamDotParticle.Factory::new));
        event.register(ClientRegistries.PARTICLE_PROVIDER, id("rapid_mist"),
                () -> ParticleResources.instantiateSpriteParticleRegistration(
                        RapidFoamParticles.RAPID_MIST, RapidMistParticle.Factory::new));
    }

    private static MenuScreens.ScreenConstructor<CopperBeaconScreenHandler, CopperBeaconScreen> beaconScreen() {
        return CopperBeaconScreen::new;
    }

    private static BlockEntityRendererProvider<
            CopperBeaconBlockEntity, CopperBeaconBlockEntityRenderer.CopperBeaconRenderState> beaconRenderer() {
        return CopperBeaconBlockEntityRenderer::new;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MinecraftPlatform.RESOURCE_NAMESPACE, path);
    }

    private static void onRegisterLayers(
            EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(
                CopperBeaconBlockEntityRenderer.BODY_MODEL_LAYER,
                CopperBeaconBlockEntityRenderer::getBodyTexturedModelData);
        event.registerLayerDefinition(
                CopperBeaconBlockEntityRenderer.LENS_MODEL_LAYER,
                CopperBeaconBlockEntityRenderer::getLensTexturedModelData);
    }

    private static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.registerCategory(MinecraftClientRuntime.KEY_CATEGORY);
        toggleHeldLights = MinecraftClientRuntime.createToggleHeldLightsKey();
        toggleRtx = MinecraftClientRuntime.createToggleRtxKey();
        openSettings = MinecraftClientRuntime.createOpenSettingsKey();
        event.register(toggleHeldLights);
        event.register(toggleRtx);
        event.register(openSettings);
    }

    private static void onRegisterReloadListeners(
            AddClientReloadListenersEvent event) {
        event.addListener(
                RELOAD_LISTENER_ID,
                (ResourceManagerReloadListener) manager ->
                        RUNTIME.onClientResourcesReload(manager));
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        RUNTIME.handleKeyMappings(client, toggleHeldLights, toggleRtx, openSettings);
        RUNTIME.onClientTick(client);
        NeoForgeRemixTexturePack.dropIfRemixDisabled(client);
    }

    private static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        RUNTIME.onDisconnect();
    }

    private static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        Minecraft client = Minecraft.getInstance();
        RUNTIME.onJoin(client);
    }

    /**
     * Vanilla extracts the targeted block's outline once per frame and draws it
     * only when the frame renders block outlines; the outline is captured on
     * exactly those frames, as the highlight render event used to report them.
     */
    private static void onBlockOutlineExtract(ExtractBlockOutlineRenderStateEvent event) {
        Minecraft client = Minecraft.getInstance();
        if (!client.gameRenderer.shouldRenderBlockOutline()) {
            return;
        }
        var camera = event.getCamera();
        RUNTIME.captureBlockOutline(
                event.getLevel(),
                event.getBlockPos(),
                event.getBlockState(),
                camera.entity(),
                camera,
                client.getDeltaTracker().getGameTimeDeltaPartialTick(false));
    }

    private static void onScreenInit(ScreenEvent.Init.Post event) {
        var widgets =
                new ArrayList<net.minecraft.client.gui.components.AbstractWidget>();
        for (var listener : event.getListenersList()) {
            if (listener
                    instanceof net.minecraft.client.gui.components.AbstractWidget widget) {
                widgets.add(widget);
            }
        }
        Minecraft client = Minecraft.getInstance();
        MinecraftSettingsButton.add(
                client,
                event.getScreen(),
                event.getScreen().width,
                event.getScreen().height,
                widgets,
                RUNTIME.settings(),
                RUNTIME::saveSettings);
        for (var widget : widgets) {
            if (!event.getListenersList().contains(widget)) {
                event.addListener(widget);
            }
        }
    }

    private static void onRegisterCommands(RegisterClientCommandsEvent event) {
        if (RUNTIME.isRemixDisabled()) {
            // The /rtx commands drive a renderer this session does not have.
            return;
        }
        new RtxClientCommands<>(
                RUNTIME,
                new RtxClientCommands.SourceAdapter<
                        net.minecraft.commands.CommandSourceStack>() {
                    @Override
                    public void feedback(
                            net.minecraft.commands.CommandSourceStack source,
                            net.minecraft.network.chat.Component message) {
                        source.sendSuccess(() -> message, false);
                    }

                    @Override
                    public net.minecraft.client.player.LocalPlayer player(
                            net.minecraft.commands.CommandSourceStack source) {
                        return Minecraft.getInstance().player;
                    }
                }).register(event.getDispatcher());
    }

    private static void onShutdown(GameShuttingDownEvent event) {
        RUNTIME.onClientStopping();
    }

    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (!event.getLevel().isClientSide()) {
            return;
        }
        var pos = event.getChunk().getPos();
        RUNTIME.onClientChunkUnload(pos.x(), pos.z());
    }

    private static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        RUNTIME.onServerChunkLoad(event.getLevel().getServer(), event.getChunk());
    }
}
