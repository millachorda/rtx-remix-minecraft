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
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.ResourcePackActivationType;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceProvider;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import net.fabricmc.fabric.api.client.command.v1.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v1.FabricClientCommandSource;
import net.minecraft.server.packs.resources.SimpleResource;

/** Fabric registration and event adapter for the canonical Minecraft client runtime. */
public final class RtxRemixMod implements ClientModInitializer {
    private static final MinecraftClientRuntime CLIENT_RUNTIME =
            new MinecraftClientRuntime();

    private static boolean commandsRegistered;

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
                FriendlyByteBuf buffer = PacketByteBufs.create();
                payload.write(buffer);
                ClientPlayNetworking.send(CopperBeaconUpdatePayload.ID, buffer);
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
        EntityModelLayerRegistry.registerModelLayer(
                CopperBeaconBlockEntityRenderer.BODY_MODEL_LAYER,
                CopperBeaconBlockEntityRenderer::getBodyTexturedModelData);
        EntityModelLayerRegistry.registerModelLayer(
                CopperBeaconBlockEntityRenderer.LENS_MODEL_LAYER,
                CopperBeaconBlockEntityRenderer::getLensTexturedModelData);
        BlockEntityRenderers.register(
                CopperBeaconBlockEntity.TYPE,
                CopperBeaconBlockEntityRenderer::new);
        MenuScreens.register(
                CopperBeaconScreenHandler.TYPE,
                CopperBeaconScreen::new);
    }

    /**
     * Loads the rain shader. Fabric API does not register namespaced core shaders here, and
     * this version's {@code ShaderInstance} asks for every file in the minecraft namespace.
     */
    private static void loadRainShader(ResourceManager manager) {
        ResourceLocation id = RemixWeatherRenderer.rainShaderId();
        String prefix = "shaders/core/" + id.getPath();
        ResourceProvider files = file -> {
            if (!file.getPath().startsWith(prefix)) {
                return manager.getResource(file);
            }
            Resource own = manager.getResource(
                    new ResourceLocation(id.getNamespace(), file.getPath()));
            return file.getPath().endsWith(".json")
                    ? withoutNamespace(own, id.getNamespace()) : own;
        };
        try {
            RemixWeatherRenderer.setRainShader(new ShaderInstance(
                    files, id.getPath(), RemixWeatherRenderer.rainShaderFormat()));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load Remix weather shader", e);
        }
    }

    /** The shader definition with its program names unqualified, as this version reads them. */
    private static Resource withoutNamespace(Resource definition, String namespace)
            throws IOException {
        try (definition; InputStream in = definition.getInputStream()) {
            return new SimpleResource(
                    definition.getSourceName(),
                    definition.getLocation(),
                    new ByteArrayInputStream(new String(in.readAllBytes(), StandardCharsets.UTF_8)
                            .replace(namespace + ":", "").getBytes(StandardCharsets.UTF_8)),
                    null);
        }
    }

    private static void registerCommands() {
        // This API's dispatcher is built once, so the command joins it with the first world, by
        // when it is known whether the session has the renderer the /rtx commands drive.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (commandsRegistered || CLIENT_RUNTIME.isRemixDisabled()) {
                return;
            }
            commandsRegistered = true;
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
                    }).register(ClientCommandManager.DISPATCHER);
            MinecraftRuntime.LOGGER.info("Registered /rtx command");
        });
    }

    private void registerKeyBindings() {
        toggleHeldLightsKey = KeyBindingHelper.registerKeyBinding(
                MinecraftClientRuntime.createToggleHeldLightsKey());
        toggleRtxKey = KeyBindingHelper.registerKeyBinding(
                MinecraftClientRuntime.createToggleRtxKey());
        openSettingsKey = KeyBindingHelper.registerKeyBinding(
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
                                Screens.getButtons(screen),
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
            CLIENT_RUNTIME.onClientChunkUnload(pos.x, pos.z);
        });
        ServerChunkEvents.CHUNK_LOAD.register(
                (world, chunk) ->
                        CLIENT_RUNTIME.onServerChunkLoad(world.getServer(), chunk));
    }

    private static void registerResourceHooks() {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES)
                .registerReloadListener(new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public ResourceLocation getFabricId() {
                        return new ResourceLocation(
                                RtxRemixCommonMod.MOD_ID, "atlas_reload");
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager manager) {
                        loadRainShader(manager);
                        CLIENT_RUNTIME.onClientResourcesReload(manager);
                    }
                });
        // shortcut: decided once at startup; if Remix fails later its sun, moon and explosion
        // textures stay until restart, as Fabric cannot withdraw a registered built-in pack.
        if (!RemixSupport.isDisabled()) {
            ResourceManagerHelper.registerBuiltinResourcePack(
                    new ResourceLocation(RtxRemixCommonMod.MOD_ID, "remix_textures"),
                    FabricLoader.getInstance()
                            .getModContainer(RtxRemixCommonMod.MOD_ID).orElseThrow(),
                    "RTX Remix textures",
                    ResourcePackActivationType.ALWAYS_ENABLED);
        }
    }

    private void registerWorldRenderHooks() {
        WorldRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, hitResult) -> {
            return true;
        });
        WorldRenderEvents.BLOCK_OUTLINE.register((context, outlineContext) -> {
            CLIENT_RUNTIME.captureBlockOutline(
                    context.world(),
                    outlineContext.blockPos(),
                    outlineContext.blockState(),
                    outlineContext.entity(),
                    context.camera(),
                    context.tickDelta());
            return true;
        });
    }

}
