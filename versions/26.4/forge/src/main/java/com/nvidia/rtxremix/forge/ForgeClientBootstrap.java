/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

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
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.event.GameShuttingDownEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.registries.RegisterEvent;

/** Client-only NeoForge adapter installation. */
final class ForgeClientBootstrap {
    static final MinecraftClientRuntime RUNTIME = new MinecraftClientRuntime();
    private ForgeClientBootstrap() {
    }

    private static KeyMapping toggleHeldLights;
    private static KeyMapping toggleRtx;
    private static KeyMapping openSettings;

    static void install(BusGroup modBus) {
        MinecraftTerrainHooks.install(new ForgeTerrainHooks());
        MinecraftParticleHooks.install(
                WaterRapidParticleSpawner::spawnRandomDisplayParticles);
        ForgeNetworking.installClientSender(() -> {
            var listener = Minecraft.getInstance().getConnection();
            return listener != null ? listener.getConnection() : null;
        });
        RUNTIME.bootstrap();
        RegisterEvent.getBus(modBus).addListener(ForgeClientBootstrap::onRegister);
        EntityRenderersEvent.RegisterLayerDefinitions.BUS.addListener(ForgeClientBootstrap::onRegisterLayers);
        RegisterKeyMappingsEvent.BUS.addListener(ForgeClientBootstrap::onRegisterKeyMappings);
        RegisterClientReloadListenersEvent.BUS.addListener(ForgeClientBootstrap::onRegisterReloadListeners);
        AddPackFindersEvent.BUS.addListener(ForgeRemixTexturePack::onAddPackFinders);
        TickEvent.ClientTickEvent.Post.BUS.addListener(ForgeClientBootstrap::onClientTick);
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(ForgeClientBootstrap::onLogout);
        ClientPlayerNetworkEvent.LoggingIn.BUS.addListener(ForgeClientBootstrap::onLogin);
        RenderHighlightEvent.Block.BUS.addListener(ForgeClientBootstrap::onBlockHighlight);
        ScreenEvent.Init.Post.BUS.addListener(ForgeClientBootstrap::onScreenInit);
        RegisterClientCommandsEvent.BUS.addListener(ForgeClientBootstrap::onRegisterCommands);
        GameShuttingDownEvent.BUS.addListener(ForgeClientBootstrap::onShutdown);
        ChunkEvent.Unload.BUS.addListener(ForgeClientBootstrap::onChunkUnload);
        ChunkEvent.Load.BUS.addListener(ForgeClientBootstrap::onChunkLoad);
        RUNTIME.finishSetup();
    }

    // Client objects are registered under the id of the common object they serve.
    private static void onRegister(RegisterEvent event) {
        event.register(ClientRegistries.MENU_SCREEN, id(CopperBeaconBlock.ID), () -> beaconScreen());
        event.register(ClientRegistries.BLOCK_ENTITY_RENDERER, id(CopperBeaconBlock.ID), () -> beaconRenderer());
        if (event.getRegistryKey().equals(ClientRegistries.PARTICLE_PROVIDER)) {
            registerSprites(RapidFoamParticles.RAPID_FOAM, RapidFoamParticle.Factory::new);
            registerSprites(RapidFoamParticles.RAPID_FOAM_DOT, RapidFoamDotParticle.Factory::new);
            registerSprites(RapidFoamParticles.RAPID_MIST, RapidMistParticle.Factory::new);
        }
    }

    private static MenuScreens.ScreenConstructor<CopperBeaconScreenHandler, CopperBeaconScreen> beaconScreen() {
        return CopperBeaconScreen::new;
    }

    private static BlockEntityRendererProvider<
            CopperBeaconBlockEntity, CopperBeaconBlockEntityRenderer.CopperBeaconRenderState> beaconRenderer() {
        return CopperBeaconBlockEntityRenderer::new;
    }

    private static void registerSprites(
            SimpleParticleType type,
            ParticleResources.SpriteParticleRegistration<SimpleParticleType> factory) {
        ParticleResources.register(
                (WritableRegistry<ParticleProvider<?>>) BuiltInClientRegistries.PARTICLE_PROVIDER, type, factory);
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
        KeyMapping.Category.register(MinecraftClientRuntime.KEY_CATEGORY.id());
        toggleHeldLights = MinecraftClientRuntime.createToggleHeldLightsKey();
        toggleRtx = MinecraftClientRuntime.createToggleRtxKey();
        openSettings = MinecraftClientRuntime.createOpenSettingsKey();
        event.register(toggleHeldLights);
        event.register(toggleRtx);
        event.register(openSettings);
    }

    private static void onRegisterReloadListeners(
            RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(
                (ResourceManagerReloadListener) manager ->
                        RUNTIME.onClientResourcesReload(manager));
    }

    private static void onClientTick(TickEvent.ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        RUNTIME.handleKeyMappings(client, toggleHeldLights, toggleRtx, openSettings);
        RUNTIME.onClientTick(client);
        ForgeRemixTexturePack.dropIfRemixDisabled(client);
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
     * exactly those frames.
     */
    private static void onBlockHighlight(RenderHighlightEvent.Block event) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || !client.gameRenderer.shouldRenderBlockOutline()) {
            return;
        }
        var pos = event.getTarget().getBlockPos();
        BlockState state = client.level.getBlockState(pos);
        if (state.isAir()) {
            return;
        }
        var camera = event.getCamera();
        RUNTIME.captureBlockOutline(
                client.level,
                pos,
                state,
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
        if (event.getChunk() instanceof LevelChunk chunk) {
            RUNTIME.onServerChunkLoad(event.getLevel().getServer(), chunk);
        }
    }
}
