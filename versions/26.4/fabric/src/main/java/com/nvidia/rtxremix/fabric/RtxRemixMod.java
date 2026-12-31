/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

import com.nvidia.rtxremix.minecraft.MinecraftClientRuntime;
import com.nvidia.rtxremix.minecraft.MinecraftNetworking;
import com.nvidia.rtxremix.minecraft.MinecraftParticleHooks;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.nvidia.rtxremix.minecraft.RtxClientCommands;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlockEntity;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconScreenHandler;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconUpdatePayload;
import com.nvidia.rtxremix.minecraft.entity.CopperBeaconBlockEntityRenderer;
import com.nvidia.rtxremix.minecraft.particle.rapids.WaterRapidParticleSpawner;
import com.nvidia.rtxremix.minecraft.screen.CopperBeaconScreen;
import com.nvidia.rtxremix.minecraft.settings.MinecraftSettingsButton;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.client.rendering.v1.ModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.core.WritableRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Fabric registration and event adapter for the canonical Minecraft client runtime. */
public final class RtxRemixMod implements ClientModInitializer {
    private static final MinecraftClientRuntime CLIENT_RUNTIME =
            new MinecraftClientRuntime();

    private KeyMapping toggleHeldLightsKey;
    private KeyMapping toggleRtxKey;
    private KeyMapping openSettingsKey;

    @Override
    public void onInitializeClient() {
        CLIENT_RUNTIME.bootstrap();
        MinecraftTerrainHooks.install(new FabricTerrainHooks());
        MinecraftParticleHooks.install(
                WaterRapidParticleSpawner::spawnRandomDisplayParticles);
        MinecraftNetworking.installClientSender(payload -> {
            if (ClientPlayNetworking.canSend(CopperBeaconUpdatePayload.ID)) {
                ClientPlayNetworking.send(payload);
            }
        });

        registerRenderers();
        registerCommands();
        FabricParticles.registerProviders();
        registerKeyBindings();
        registerScreenHooks();
        registerLifecycleHooks();
        registerChunkHooks();
        registerResourceHooks();
        registerWorldRenderHooks();

        CLIENT_RUNTIME.finishSetup();
    }

    private static void registerRenderers() {
        ModelLayerRegistry.registerModelLayer(
                CopperBeaconBlockEntityRenderer.BODY_MODEL_LAYER,
                CopperBeaconBlockEntityRenderer::getBodyTexturedModelData);
        ModelLayerRegistry.registerModelLayer(
                CopperBeaconBlockEntityRenderer.LENS_MODEL_LAYER,
                CopperBeaconBlockEntityRenderer::getLensTexturedModelData);
        // Fabric keeps the client registries open until every client initializer has run.
        BlockEntityRenderers.register(
                (WritableRegistry<BlockEntityRendererProvider<?, ?>>) BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                CopperBeaconBlockEntity.TYPE,
                CopperBeaconBlockEntityRenderer::new);
        MenuScreens.register(
                (WritableRegistry<MenuScreens.ScreenConstructor<?, ?>>) BuiltInClientRegistries.MENU_SCREEN,
                CopperBeaconScreenHandler.TYPE,
                CopperBeaconScreen::new);
    }

    private static void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            if (CLIENT_RUNTIME.isRemixDisabled()) {
                // The /rtx commands drive a renderer this session does not have.
                return;
            }
            new RtxClientCommands<>(
                    CLIENT_RUNTIME,
                    new RtxClientCommands.SourceAdapter<FabricClientCommandSource>() {
                        @Override
                        public void feedback(
                                FabricClientCommandSource source,
                                Component message) {
                            source.sendFeedback(message);
                        }

                        @Override
                        public LocalPlayer player(FabricClientCommandSource source) {
                            return source.getPlayer();
                        }
                    }).register(dispatcher);
            MinecraftRuntime.LOGGER.info("Registered /rtx command");
        });
    }

    private void registerKeyBindings() {
        toggleHeldLightsKey = KeyMappingHelper.registerKeyMapping(
                MinecraftClientRuntime.createToggleHeldLightsKey());
        toggleRtxKey = KeyMappingHelper.registerKeyMapping(
                MinecraftClientRuntime.createToggleRtxKey());
        openSettingsKey = KeyMappingHelper.registerKeyMapping(
                MinecraftClientRuntime.createOpenSettingsKey());

        ClientTickEvents.END_CLIENT_TICK.register(client ->
                CLIENT_RUNTIME.handleKeyMappings(
                        client, toggleHeldLightsKey, toggleRtxKey, openSettingsKey));
    }

    private static void registerScreenHooks() {
        ScreenEvents.AFTER_INIT.register(
                (client, screen, scaledWidth, scaledHeight) ->
                        MinecraftSettingsButton.add(
                                client,
                                screen,
                                scaledWidth,
                                scaledHeight,
                                Screens.getWidgets(screen),
                                CLIENT_RUNTIME.settings(),
                                CLIENT_RUNTIME::saveSettings));
    }

    private void registerLifecycleHooks() {
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            CLIENT_RUNTIME.onClientStopping();
        });
        ClientPlayConnectionEvents.JOIN.register(
                (handler, sender, client) -> CLIENT_RUNTIME.onJoin(client));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            CLIENT_RUNTIME.onDisconnect();
        });
        ClientTickEvents.END_CLIENT_TICK.register(CLIENT_RUNTIME::onClientTick);
    }

    private static void registerChunkHooks() {
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            var pos = chunk.getPos();
            CLIENT_RUNTIME.onClientChunkUnload(pos.x(), pos.z());
        });
        ServerChunkEvents.CHUNK_LOAD.register(
                (world, chunk, generated) ->
                        CLIENT_RUNTIME.onServerChunkLoad(world.getServer(), chunk));
    }

    private static void registerResourceHooks() {
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                Identifier.fromNamespaceAndPath(RtxRemixCommonMod.MOD_ID, "client_resources"),
                (ResourceManagerReloadListener) CLIENT_RUNTIME::onClientResourcesReload);
        // shortcut: decided once at startup; if Remix fails later its sun, moon and explosion
        // textures stay until restart, as Fabric cannot withdraw a registered built-in pack.
        if (!RemixSupport.isDisabled()) {
            ResourceLoader.registerBuiltinPack(
                    Identifier.fromNamespaceAndPath(RtxRemixCommonMod.MOD_ID, "remix_textures"),
                    FabricLoader.getInstance()
                            .getModContainer(RtxRemixCommonMod.MOD_ID).orElseThrow(),
                    Component.literal("RTX Remix textures"),
                    PackActivationType.ALWAYS_ENABLED);
        }
    }

    /** Captures the outline on exactly the frames vanilla draws it. */
    private static void registerWorldRenderHooks() {
        LevelRenderEvents.AFTER_BLOCK_OUTLINE_EXTRACTION.register((context, hit) -> {
            Minecraft client = Minecraft.getInstance();
            if (!(hit instanceof BlockHitResult blockHit)
                    || hit.getType() != HitResult.Type.BLOCK
                    || !client.gameRenderer.shouldRenderBlockOutline()) {
                return;
            }
            var pos = blockHit.getBlockPos();
            var state = context.level().getBlockState(pos);
            if (state.isAir()) {
                return;
            }
            CLIENT_RUNTIME.captureBlockOutline(
                    context.level(),
                    pos,
                    state,
                    context.camera().entity(),
                    context.camera(),
                    context.deltaTracker().getGameTimeDeltaPartialTick(false));
        });
    }
}
