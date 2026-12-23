/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.nvidia.rtxremix.minecraft.camera.CameraController;
import com.nvidia.rtxremix.minecraft.camera.CameraPlaybackMode;
import com.nvidia.rtxremix.minecraft.camera.StillShot;
import com.nvidia.rtxremix.minecraft.light.HeldLightState;
import com.nvidia.rtxremix.minecraft.logic.ConfLayerDriver;
import com.nvidia.rtxremix.minecraft.logic.LogicChannels;
import com.nvidia.rtxremix.minecraft.logic.MarkerBlockScanner;
import com.nvidia.rtxremix.minecraft.logic.ZoneDefinition;
import com.nvidia.rtxremix.minecraft.logic.ZonePersistentState;
import com.nvidia.rtxremix.minecraft.logic.ZoneRegistry;
import com.nvidia.rtxremix.minecraft.sky.SkyLightRenderer;
import com.nvidia.rtxremix.minecraft.sky.SkyRenderer;
import com.nvidia.rtxremix.minecraft.terrain.ChunkManager;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Canonical loader-neutral implementation of the full client {@code /rtx} tree. */
public final class RtxClientCommands<S> {
    private static final Logger LOGGER = LoggerFactory.getLogger(RtxClientCommands.class);
    private static final String DOCS_SHOT_SET = "docs";

    /** Loader bridge for the two source operations used by command behavior. */
    public interface SourceAdapter<S> {
        void feedback(S source, Component message);
        LocalPlayer player(S source);
    }

    private final MinecraftClientRuntime runtime;
    private final SourceAdapter<S> sourceAdapter;

    public RtxClientCommands(MinecraftClientRuntime runtime, SourceAdapter<S> sourceAdapter) {
        this.runtime = runtime;
        this.sourceAdapter = sourceAdapter;
    }

    public void register(CommandDispatcher<S> dispatcher) {
        dispatcher.register(literal("rtx")
            .executes(context -> {
                toggleRtx();
                feedback(context.getSource(), Component.translatable("rtxremix.command.rtx.toggle", onOff(MinecraftRuntime.isRtxEnabled())));
                return 1;
            })
            .then(literal("on")
                .executes(context -> {
                    MinecraftRuntime.setRtxEnabled(true);
                    feedback(context.getSource(), Component.translatable("rtxremix.command.rtx.toggle", onOff(true)));
                    return 1;
                }))
            .then(literal("off")
                .executes(context -> {
                    MinecraftRuntime.setRtxEnabled(false);
                    feedback(context.getSource(), Component.translatable("rtxremix.command.rtx.toggle", onOff(false)));
                    return 1;
                }))
            .then(literal("status")
                .executes(context -> {
                    feedback(context.getSource(), Component.translatable("rtxremix.command.status.header"));
                    feedback(context.getSource(), Component.translatable("rtxremix.command.status.enabled", MinecraftRuntime.isRtxEnabled()));
                    feedback(context.getSource(), Component.translatable("rtxremix.command.status.features",
                            MinecraftRuntime.isWorldEnabled(), isWorldActive(),
                            MinecraftRuntime.isEntitiesEnabled(), isEntitiesActive(),
                            MinecraftRuntime.isBlockEntitiesEnabled(), isBlockEntitiesActive(),
                            MinecraftRuntime.isParticlesEnabled(), isParticlesActive(),
                            MinecraftRuntime.isSkyEnabled(), isSkyActive()));
                    feedback(context.getSource(), Component.translatable("rtxremix.command.status.sky", SkyRenderer.isEnabled(), SkyRenderer.isSkyAmbientRectEnabled()));
                    feedback(context.getSource(), Component.translatable("rtxremix.command.status.held_lights",
                            onOff(!HeldLightState.isLocalHeldLightsOff()),
                            flamesUnderwater(HeldLightState.areFlamesAllowedUnderwater())));
                    feedback(context.getSource(), Component.translatable("rtxremix.command.status.renderer_initialized",
                            renderer() != null && renderer().isInitialized()));
                    feedback(context.getSource(), Component.translatable("rtxremix.command.status.sdk_available", runtime.isRemixAvailable()));
                    if (renderer() != null && renderer().getChunkManager() != null) {
                        ChunkManager cm = renderer().getChunkManager();
                        feedback(context.getSource(), Component.translatable("rtxremix.command.status.loaded_chunks", cm.getLoadedChunkCount()));
                        feedback(context.getSource(), Component.translatable("rtxremix.command.status.retained_pages", cm.getTerrainDiagnostics().retainedPages()));
                    }
                    if (renderer() != null && renderer().getEntityPass() != null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.status.entity_cull_distance",
                                renderer().getEntityPass().getEntityCullDistance()));
                    }
                    if (renderer() != null && renderer().getChunkManager() != null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.status.light_cull_distance",
                                renderer().getChunkManager().getLightCullDistance(),
                                viewDistanceSuffix(renderer().getChunkManager().getLightCullDistance())));
                        feedback(context.getSource(), Component.translatable("rtxremix.command.status.light_reach",
                                renderer().getChunkManager().getLightReach()));
                    }
                    if (renderer() != null && renderer().getLightManager() != null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.status.active_lights", renderer().getLightManager().getLightCount()));
                    }
                    if (renderer() != null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.status.view_distance_fade", renderer().getViewDistanceFade().describe()));
                    }
                    return 1;
                }))
            .then(literal("entities")
                .executes(context -> {
                    setEntitiesEnabled(!MinecraftRuntime.isEntitiesEnabled());
                    feedback(context.getSource(), Component.translatable("rtxremix.command.entities.toggle", onOff(MinecraftRuntime.isEntitiesEnabled())));
                    return 1;
                }))
            // /rtx blockentities - toggle block entity rendering (chests, furnaces, signs, etc.)
            .then(literal("blockentities")
                .executes(context -> {
                    setBlockEntitiesEnabled(!MinecraftRuntime.isBlockEntitiesEnabled());
                    feedback(context.getSource(), Component.translatable("rtxremix.command.blockentities.toggle", onOff(MinecraftRuntime.isBlockEntitiesEnabled())));
                    return 1;
                }))
            .then(literal("particles")
                .executes(context -> {
                    setParticlesEnabled(!MinecraftRuntime.isParticlesEnabled());
                    feedback(context.getSource(), Component.translatable("rtxremix.command.particles.toggle", onOff(MinecraftRuntime.isParticlesEnabled())));
                    return 1;
                }))
            // /rtx heldlights - put the local player's held lights out or relight
            // them, as the Toggle Held Lights key does; /rtx heldlights underwater
            // lets open flames keep burning under water.
            .then(literal("heldlights")
                .executes(context -> {
                    boolean off = HeldLightState.toggleLocalHeldLights();
                    feedback(context.getSource(), Component.translatable("rtxremix.command.heldlights.toggle", onOff(!off)));
                    return 1;
                })
                .then(literal("underwater")
                    .executes(context -> {
                        boolean allowed = !HeldLightState.areFlamesAllowedUnderwater();
                        HeldLightState.setFlamesAllowedUnderwater(allowed);
                        feedback(context.getSource(), Component.translatable("rtxremix.command.heldlights.underwater",
                                flamesUnderwater(allowed)));
                        return 1;
                    })))
            // /rtx world - toggle world rendering
            .then(literal("world")
                .executes(context -> {
                    setWorldEnabled(!MinecraftRuntime.isWorldEnabled());
                    feedback(context.getSource(), Component.translatable("rtxremix.command.world.toggle", onOff(MinecraftRuntime.isWorldEnabled())));
                    return 1;
                }))
            .then(literal("skyDomeMult")
                .executes(context -> {
                    feedback(context.getSource(), Component.translatable("rtxremix.command.sky.dome_multiplier",
                            SkyRenderer.getSkyDomeMultiplier()));
                    return 1;
                })
                .then(argument("value",
                        FloatArgumentType.floatArg(0.0f))
                    .executes(context -> {
                        float v = FloatArgumentType.getFloat(context, "value");
                        SkyRenderer.setSkyDomeMultiplier(v);
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sky.dome_multiplier", v));
                        return 1;
                    })))
            .then(literal("sky")
                .executes(context -> {
                    MinecraftRuntime.setSkyEnabled(!MinecraftRuntime.isSkyEnabled());
                    feedback(context.getSource(), Component.translatable("rtxremix.command.sky.toggle", onOff(MinecraftRuntime.isSkyEnabled())));
                    return 1;
                })
                .then(literal("ambient")
                    .executes(context -> {
                        SkyRenderer.setSkyAmbientRectEnabled(!SkyRenderer.isSkyAmbientRectEnabled());
                        boolean on = SkyRenderer.isSkyAmbientRectEnabled();
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sky.ambient", onOff(on)));
                        return 1;
                    })
                    .then(literal("night")
                        .executes(context -> {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.sky.night_boost", SkyRenderer.getNightAmbientBoost()));
                            return 1;
                        })
                        .then(argument("value",
                                FloatArgumentType.floatArg(0.0f, 10.0f))
                            .executes(context -> {
                                float v = FloatArgumentType.getFloat(context, "value");
                                SkyRenderer.setNightAmbientBoost(v);
                                if (renderer() != null && renderer().getSkyRenderer() != null)
                                    renderer().getSkyRenderer().forceRefresh();
                                feedback(context.getSource(), Component.translatable("rtxremix.command.sky.night_boost", v));
                                return 1;
                            })))
                    .then(literal("day")
                        .executes(context -> {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.sky.day_boost", SkyRenderer.getDayAmbientBoost()));
                            return 1;
                        })
                        .then(argument("value",
                                FloatArgumentType.floatArg(0.0f, 5.0f))
                            .executes(context -> {
                                float v = FloatArgumentType.getFloat(context, "value");
                                SkyRenderer.setDayAmbientBoost(v);
                                if (renderer() != null && renderer().getSkyRenderer() != null)
                                    renderer().getSkyRenderer().forceRefresh();
                                feedback(context.getSource(), Component.translatable("rtxremix.command.sky.day_boost", v));
                                return 1;
                            }))))
                .then(literal("minimumopacity")
                    .executes(context -> {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sky.minimum_opacity", SkyRenderer.getMinimumCelestialWeatherVisibility()));
                        return 1;
                    })
                    .then(argument("value",
                            FloatArgumentType.floatArg(0.0f, 1.0f))
                        .executes(context -> {
                            float v = FloatArgumentType.getFloat(context, "value");
                            SkyRenderer.setMinimumCelestialWeatherVisibility(v);
                            if (renderer() != null && renderer().getSkyRenderer() != null)
                                renderer().getSkyRenderer().forceRefresh();
                            runtime.saveSettings();
                            feedback(context.getSource(),
                                    Component.translatable("rtxremix.command.sky.minimum_opacity", v));
                            return 1;
                        })))
                .then(literal("sun")
                    .executes(context -> {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sky.sun", SkyLightRenderer.getSunIntensity()));
                        return 1;
                    })
                    .then(argument("value",
                            FloatArgumentType.floatArg(0.0f, 100.0f))
                        .executes(context -> {
                            float v = FloatArgumentType.getFloat(context, "value");
                            SkyLightRenderer.setSunIntensity(v);
                            if (renderer() != null && renderer().getSkyRenderer() != null)
                                renderer().getSkyRenderer().forceRefresh();
                            feedback(context.getSource(), Component.translatable("rtxremix.command.sky.sun", v));
                            return 1;
                        })))
                .then(literal("moon")
                    .executes(context -> {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sky.moon", SkyLightRenderer.getMoonIntensity()));
                        return 1;
                    })
                    .then(argument("value",
                            FloatArgumentType.floatArg(0.0f, 10.0f))
                        .executes(context -> {
                            float v = FloatArgumentType.getFloat(context, "value");
                            SkyLightRenderer.setMoonIntensity(v);
                            if (renderer() != null && renderer().getSkyRenderer() != null)
                                renderer().getSkyRenderer().forceRefresh();
                            feedback(context.getSource(), Component.translatable("rtxremix.command.sky.moon", v));
                            return 1;
                        }))))
            .then(literal("culldistance")
                .executes(context -> {
                    if (renderer() != null && renderer().getChunkManager() != null) {
                        int light = renderer().getChunkManager().getLightCullDistance();
                        feedback(context.getSource(), Component.translatable("rtxremix.command.culldistance.light", light, viewDistanceSuffix(light)));
                        if (renderer().getEntityPass() != null) {
                            int entity = renderer().getEntityPass().getEntityCullDistance();
                            feedback(context.getSource(), Component.translatable("rtxremix.command.culldistance.entity", entity, viewDistanceSuffix(entity)));
                        }
                        feedback(context.getSource(), Component.translatable("rtxremix.command.culldistance.reach",
                                renderer().getChunkManager().getLightReach()));
                    } else {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.chunk_manager_unavailable"));
                    }
                    return 1;
                })
                .then(literal("light")
                    .then(argument("chunks",
                            IntegerArgumentType.integer(0, 32))
                        .executes(context -> {
                            int n = IntegerArgumentType.getInteger(context, "chunks");
                            if (renderer() != null && renderer().getChunkManager() != null) {
                                renderer().getChunkManager().setLightCullDistance(n);
                                feedback(context.getSource(), Component.translatable("rtxremix.command.culldistance.light_set", n, viewDistanceSuffix(n)));
                            } else {
                                feedback(context.getSource(), Component.translatable("rtxremix.command.chunk_manager_unavailable"));
                            }
                            return 1;
                        })))
                .then(literal("entity")
                    .then(argument("chunks",
                            IntegerArgumentType.integer(0, 32))
                        .executes(context -> {
                            int n = IntegerArgumentType.getInteger(context, "chunks");
                            if (renderer() != null && renderer().getEntityPass() != null) {
                                renderer().getEntityPass().setEntityCullDistance(n);
                                feedback(context.getSource(), Component.translatable("rtxremix.command.culldistance.entity_set", n, viewDistanceSuffix(n)));
                            } else {
                                feedback(context.getSource(), Component.translatable("rtxremix.command.culldistance.entity_unavailable"));
                            }
                            return 1;
                        })))
                .then(literal("reach")
                    .then(argument("blocks",
                            IntegerArgumentType.integer(
                                    ChunkManager.MIN_LIGHT_REACH_BLOCKS, ChunkManager.MAX_LIGHT_REACH_BLOCKS))
                        .executes(context -> {
                            int n = IntegerArgumentType.getInteger(context, "blocks");
                            if (renderer() != null && renderer().getChunkManager() != null) {
                                renderer().getChunkManager().setLightReach(n);
                                feedback(context.getSource(), Component.translatable("rtxremix.command.culldistance.reach_set", n));
                            } else {
                                feedback(context.getSource(), Component.translatable("rtxremix.command.chunk_manager_unavailable"));
                            }
                            return 1;
                        }))))
            .then(literal("lights")
                .executes(context -> {
                    if (renderer() == null || renderer().getChunkManager() == null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.chunk_manager_unavailable"));
                        return 1;
                    }
                    List<ChunkManager.LightRuleStats> stats =
                            renderer().getChunkManager().lightStatsByRule();
                    int total = 0, drawn = 0;
                    for (ChunkManager.LightRuleStats s : stats) {
                        total += s.total();
                        drawn += s.drawn();
                    }
                    feedback(context.getSource(), Component.translatable("rtxremix.command.lights.summary", drawn, total));
                    for (ChunkManager.LightRuleStats s : stats) {
                        String ruleId = s.ruleId();
                        int separator = ruleId.indexOf(':');
                        String rulePath = separator >= 0
                                ? ruleId.substring(separator + 1)
                                : ruleId;
                        feedback(context.getSource(), Component.literal(
                                "  " + rulePath + ": "
                                        + s.drawn() + " / " + s.total()));
                    }
                    return 1;
                }))
            .then(literal("preset")
                .executes(context -> {
                    feedback(context.getSource(), Component.translatable("rtxremix.command.preset.list",
                            String.join(", ", QualityPreset.ids())));
                    return 1;
                })
                .then(argument("name",
                        StringArgumentType.word())
                    .suggests((context, builder) -> {
                        for (String name : QualityPreset.ids()) {
                            builder.suggest(name);
                        }
                        return builder.buildFuture();
                    })
                    .executes(context -> {
                        String name = StringArgumentType
                                .getString(context, "name");
                        feedback(context.getSource(), applyQualityPreset(name));
                        return 1;
                    })))
            .then(literal("viewdistance")
                .executes(context -> {
                    if (renderer() != null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.viewdistance.fade", renderer().getViewDistanceFade().describe()));
                    } else {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.renderer_unavailable"));
                    }
                    return 1;
                })
                .then(literal("auto")
                    .executes(context -> {
                        if (renderer() != null) {
                            boolean on = !renderer().getViewDistanceFade().isAuto();
                            renderer().setViewDistanceFadeAuto(on);
                            feedback(context.getSource(), Component.translatable("rtxremix.command.viewdistance.fade", renderer().getViewDistanceFade().describe()));
                        }
                        return 1;
                    })
                    .then(literal("on")
                        .executes(context -> {
                            if (renderer() != null) {
                                renderer().setViewDistanceFadeAuto(true);
                                feedback(context.getSource(), Component.translatable("rtxremix.command.viewdistance.fade", renderer().getViewDistanceFade().describe()));
                            }
                            return 1;
                        }))
                    .then(literal("off")
                        .executes(context -> {
                            if (renderer() != null) {
                                renderer().setViewDistanceFadeAuto(false);
                                feedback(context.getSource(), Component.translatable("rtxremix.command.viewdistance.fade", renderer().getViewDistanceFade().describe()));
                            }
                            return 1;
                        }))))
            .then(literal("reload")
                .executes(context -> {
                    if (MinecraftRuntime.rebuildLoadedTerrain()) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.reload.done"));
                    } else {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.reload.inactive"));
                    }
                    return 1;
                }))
            .then(sssCommand())
            .then(zoneCommand())
            .then(literal("conf")
                .then(literal("reload")
                    .executes(context -> {
                        // Layers parse their conf files at acquire time, so a
                        // release + re-acquire re-reads every conf from disk and
                        // re-scans confs/zones/ for new or removed zone confs:
                        // a no-restart iteration loop for conf authors.
                        ConfLayerDriver driver = renderer() != null ? renderer().getConfLayerDriver() : null;
                        if (driver == null) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.conf.unavailable"));
                            return 1;
                        }
                        if (driver.reload()) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.conf.reloaded"));
                        } else if (driver.isActive()) {
                            // reload() also reports failure when only the
                            // selected quality preset could not be
                            // re-acquired; the catalog is driving.
                            feedback(context.getSource(), Component.translatable("rtxremix.command.conf.preset_reload_failed"));
                        } else {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.conf.reload_failed"));
                        }
                        return 1;
                    }))
                .then(literal("status")
                    // Default: only interesting rows (nonzero strengths and
                    // unacquired layers) + a summary; "all" dumps every layer.
                    .executes(context -> sendConfStatus(context.getSource(), false))
                    .then(literal("all")
                        .executes(context -> sendConfStatus(context.getSource(), true)))))
            .then(literal("water")
                .executes(context -> {
                    BlockTextureManager textureManager = getTextureManager();
                    if (textureManager == null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.water.unavailable"));
                        return 0;
                    }
                    sendWaterStatus(context.getSource(), textureManager);
                    return 1;
                })
                .then(literal("ior")
                    .executes(context -> {
                        BlockTextureManager textureManager = getTextureManager();
                        if (textureManager == null) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.water.unavailable"));
                            return 0;
                        }
                        feedback(context.getSource(), Component.translatable("rtxremix.command.water.ior", textureManager.getWaterIor()));
                        return 1;
                    })
                    .then(argument("value",
                        FloatArgumentType.floatArg(1.0f, 5.0f))
                        .executes(context -> {
                            float value = FloatArgumentType.getFloat(context, "value");
                            return updateWaterSetting(context.getSource(),
                                    manager -> manager.updateWaterIor(value),
                                    Component.translatable("rtxremix.command.water.ior_set", value));
                        })))
                .then(literal("distance")
                    .executes(context -> {
                        BlockTextureManager textureManager = getTextureManager();
                        if (textureManager == null) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.water.unavailable"));
                            return 0;
                        }
                        feedback(context.getSource(), Component.translatable("rtxremix.command.water.distance",
                            textureManager.getWaterTransmittanceDistance()));
                        return 1;
                    })
                    .then(argument("value",
                        FloatArgumentType.floatArg(0.001f, 1000.0f))
                        .executes(context -> {
                            float value = FloatArgumentType.getFloat(context, "value");
                            return updateWaterSetting(context.getSource(),
                                    manager -> manager.updateWaterTransmittanceDistance(value),
                                    Component.translatable("rtxremix.command.water.distance_set", value));
                        })))
                .then(literal("color")
                    .executes(context -> {
                        BlockTextureManager textureManager = getTextureManager();
                        if (textureManager == null) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.water.unavailable"));
                            return 0;
                        }
                        feedback(context.getSource(), Component.translatable("rtxremix.command.water.color",
                            textureManager.getWaterTransmittanceR(),
                            textureManager.getWaterTransmittanceG(),
                            textureManager.getWaterTransmittanceB()));
                        return 1;
                    })
                    .then(argument("r",
                        FloatArgumentType.floatArg(0.0f, 10.0f))
                        .then(argument("g",
                            FloatArgumentType.floatArg(0.0f, 10.0f))
                            .then(argument("b",
                                FloatArgumentType.floatArg(0.0f, 10.0f))
                                .executes(context -> {
                                    float r = FloatArgumentType.getFloat(context, "r");
                                    float g = FloatArgumentType.getFloat(context, "g");
                                    float b = FloatArgumentType.getFloat(context, "b");
                                    return updateWaterSetting(context.getSource(),
                                            manager -> manager.updateWaterTransmittanceColor(r, g, b),
                                            Component.translatable("rtxremix.command.water.color_set", r, g, b));
                                }))))))
        );

        dispatcher.register(literal("rtx")
            .then(benchmarkCommand())
            .then(cameraCommand())
            .then(shotCommand())
        );
    }


    private RemixRenderer renderer() {
        return runtime.renderer();
    }

    private void feedback(S source, Component message) {
        sourceAdapter.feedback(source, message);
    }

    private LiteralArgumentBuilder<S> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private <T> RequiredArgumentBuilder<S, T> argument(String name, ArgumentType<T> type) {
        return RequiredArgumentBuilder.argument(name, type);
    }

    private void toggleRtx() {
        MinecraftRuntime.setRtxEnabled(!MinecraftRuntime.isRtxEnabled());
    }

    private void setEntitiesEnabled(boolean value) {
        publishFeatures(
                value,
                MinecraftRuntime.isWorldEnabled(),
                MinecraftRuntime.isBlockEntitiesEnabled(),
                MinecraftRuntime.isParticlesEnabled());
    }

    private void setWorldEnabled(boolean value) {
        publishFeatures(
                MinecraftRuntime.isEntitiesEnabled(),
                value,
                MinecraftRuntime.isBlockEntitiesEnabled(),
                MinecraftRuntime.isParticlesEnabled());
    }

    private void setBlockEntitiesEnabled(boolean value) {
        publishFeatures(
                MinecraftRuntime.isEntitiesEnabled(),
                MinecraftRuntime.isWorldEnabled(),
                value,
                MinecraftRuntime.isParticlesEnabled());
    }

    private void setParticlesEnabled(boolean value) {
        publishFeatures(
                MinecraftRuntime.isEntitiesEnabled(),
                MinecraftRuntime.isWorldEnabled(),
                MinecraftRuntime.isBlockEntitiesEnabled(),
                value);
    }

    private void publishFeatures(boolean entities, boolean world, boolean blockEntities, boolean particles) {
        MinecraftRuntime.publishFeatureState(
                MinecraftRuntime.isRtxEnabled(), entities, world, MinecraftRuntime.isSkyEnabled(),
                blockEntities, particles, MinecraftRuntime.isFirstPersonSmokeEnabled());
    }

    private boolean isWorldActive() { return MinecraftRuntime.isRtxEnabled() && MinecraftRuntime.isWorldEnabled(); }
    private boolean isEntitiesActive() { return MinecraftRuntime.isRtxEnabled() && MinecraftRuntime.isEntitiesEnabled(); }
    private boolean isBlockEntitiesActive() { return MinecraftRuntime.isRtxEnabled() && MinecraftRuntime.isBlockEntitiesEnabled(); }
    private boolean isParticlesActive() { return MinecraftRuntime.isRtxEnabled() && MinecraftRuntime.isParticlesEnabled(); }
    private boolean isSkyActive() { return MinecraftRuntime.isRtxEnabled() && MinecraftRuntime.isSkyEnabled(); }

    private Component applyQualityPreset(String name) {
        Optional<QualityPreset> preset = QualityPreset.byId(name);
        if (preset.isEmpty()) {
            return Component.translatable("rtxremix.command.preset.unknown", name, String.join(", ", QualityPreset.ids()));
        }
        RemixRenderer renderer = renderer();
        if (renderer == null || renderer.getRemixApi() == null) {
            return Component.translatable("rtxremix.command.preset.unavailable", name);
        }
        preset.get().writeTo(renderer.getRemixApi()::setConfigVariable);
        return Component.translatable("rtxremix.command.preset.applied", name);
    }

    /**
     * /rtx conf status: with a large authored catalog a flat dump can flood
     * chat, so the default view is the bounded summary from
     * ConfLayerDriver.formatStatusSummary; "all" prints every layer.
     */
    private int sendConfStatus(S source,
                               boolean all) {
        ConfLayerDriver driver = renderer() != null ? renderer().getConfLayerDriver() : null;
        if (driver == null) {
            feedback(source, Component.translatable("rtxremix.command.conf.unavailable"));
            return 1;
        }
        if (!driver.isActive()) {
            feedback(source, Component.translatable("rtxremix.command.conf.inactive"));
            return 1;
        }
        List<ConfLayerDriver.LayerStatus> layers = driver.snapshot();
        if (all) {
            int active = 0;
            int idle = 0;
            int unacquired = 0;
            for (ConfLayerDriver.LayerStatus layer : layers) {
                if (!layer.acquired()) {
                    unacquired++;
                } else if (layer.strength() > 0.0f) {
                    active++;
                } else {
                    idle++;
                }
                feedback(source, Component.translatable("rtxremix.command.conf.layer", layer.name(),
                        layer.acquired() ? Component.literal(String.valueOf(layer.strength()))
                                : Component.translatable("rtxremix.command.conf.layer_unacquired")));
            }
            feedback(source, Component.translatable("rtxremix.command.conf.summary",
                    active, idle, unacquired));
        } else {
            // Bounded default view (worst case 12 lines; healthy quiet = 1):
            // summary header, capped active rows, one line for unacquired.
            for (String line : ConfLayerDriver.formatStatusSummary(layers)) {
                feedback(source, Component.literal(line));
            }
        }
        return 1;
    }


    /** Queues an integrated-server state update; false means remote multiplayer. */
    private boolean saveZoneToCurrentWorld(ZoneDefinition zone,
                                                   Consumer<Boolean> completion) {
        Minecraft client = Minecraft.getInstance();
        MinecraftServer server = client.getSingleplayerServer();
        if (server == null) {
            return false;
        }
        try {
            server.execute(() -> {
                boolean succeeded = true;
                try {
                    // Storing a definition is the one path that should create
                    // the save data if this world has none yet.
                    ZonePersistentState.getOrCreate(server).put(zone);
                } catch (RuntimeException e) {
                    succeeded = false;
                    LOGGER.error("Failed to save RTX Remix zone '{}'", zone.name(), e);
                }
                boolean result = succeeded;
                client.execute(() -> {
                    if (client.getSingleplayerServer() == server) {
                        completion.accept(result);
                    }
                });
            });
        } catch (RuntimeException e) {
            LOGGER.error("Failed to queue save for RTX Remix zone '{}'", zone.name(), e);
            completion.accept(false);
        }
        return true;
    }

    /** Queues deletion from the integrated-server state; false means remote multiplayer. */
    private boolean removeZoneFromCurrentWorld(String name,
                                                       Consumer<Boolean> completion) {
        Minecraft client = Minecraft.getInstance();
        MinecraftServer server = client.getSingleplayerServer();
        if (server == null) {
            return false;
        }
        try {
            server.execute(() -> {
                boolean succeeded = true;
                try {
                    // Nothing saved means nothing to remove; do not create the
                    // save data just to delete from it.
                    ZonePersistentState state = ZonePersistentState.getIfPresent(server);
                    if (state != null) {
                        state.remove(name);
                    }
                } catch (RuntimeException e) {
                    succeeded = false;
                    LOGGER.error("Failed to remove saved RTX Remix zone '{}'", name, e);
                }
                boolean result = succeeded;
                client.execute(() -> {
                    if (client.getSingleplayerServer() == server) {
                        completion.accept(result);
                    }
                });
            });
        } catch (RuntimeException e) {
            LOGGER.error("Failed to queue removal of saved RTX Remix zone '{}'", name, e);
            completion.accept(false);
        }
        return true;
    }


    private LiteralArgumentBuilder<
            S> zoneCommand() {
        return literal("zone")
            // /rtx zone define <name> [--inner r] [--outer r] [--center x y z] ... - define or replace a
            // logic zone; radii are optional (bare define = inner 10 / outer 30, box --fade defaults to 20)
            .then(literal("define")
                .then(argument("spec",
                        StringArgumentType.greedyString())
                    .executes(context -> {
                        if (renderer() == null) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.remix_renderer_unavailable"));
                            return 1;
                        }
                        ConfLayerDriver defineDriver = renderer().getConfLayerDriver();
                        if (defineDriver == null || !defineDriver.isActive()) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.zone.blending_inactive"));
                            return 1;
                        }
                        LocalPlayer player = sourceAdapter.player(context.getSource());
                        if (player == null) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.zone.player_unavailable"));
                            return 1;
                        }
                        String spec = "rtx zone define "
                                + StringArgumentType.getString(context, "spec");
                        try {
                            ZoneDefinition zone = ZoneDefinition.parse(spec, player.getX(), player.getY(), player.getZ());
                            ZoneRegistry activeRegistry = renderer().getZoneRegistry();
                            activeRegistry.put(zone);
                            boolean savedToWorld = saveZoneToCurrentWorld(zone, succeeded -> {
                                // A join-time snapshot may have been queued just
                                // before this command. Reapply the newer mutation
                                // after its server-state task so stale hydration
                                // cannot restore the previous geometry.
                                if (renderer() != null && renderer().getZoneRegistry() == activeRegistry) {
                                    activeRegistry.put(zone);
                                }
                                feedback(context.getSource(), (succeeded
                                    ? Component.translatable("rtxremix.command.zone.saved", zone.name(), zone.channel())
                                    : Component.translatable("rtxremix.command.zone.save_failed", zone.name())));
                            });
                            if (!savedToWorld) {
                                feedback(context.getSource(), Component.translatable("rtxremix.command.zone.local_only", zone.name(), zone.channel()));
                            }
                            if (spec.contains("--center") || spec.contains("--box")) {
                                feedback(context.getSource(), Component.translatable("rtxremix.command.zone.marker_hint"));
                            } else {
                                feedback(context.getSource(), Component.translatable("rtxremix.command.zone.centered",
                                    oneDecimal(player.getX()), oneDecimal(player.getY()), oneDecimal(player.getZ())));
                            }
                            if (zone.usedDefaultRadii()) {
                                feedback(context.getSource(), Component.translatable("rtxremix.command.zone.default_radii",
                                    oneDecimal(zone.innerRadius()), oneDecimal(zone.outerRadius())));
                            } else if (zone.usedDefaultFade()) {
                                feedback(context.getSource(), Component.translatable("rtxremix.command.zone.default_fade", oneDecimal(zone.fade())));
                            }
                            if (!defineDriver.hasAcquiredLayer(zone.channel())) {
                                feedback(context.getSource(), noConfHint(zone.channel()));
                            }
                        } catch (IllegalArgumentException e) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.zone.invalid", e.getMessage()));
                        }
                        return 1;
                    })))
            .then(literal("list")
                .executes(context -> {
                    if (renderer() == null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.remix_renderer_unavailable"));
                        return 1;
                    }
                    Collection<ZoneDefinition> zones = renderer().getZoneRegistry().zones();
                    feedback(context.getSource(), Component.translatable("rtxremix.command.zone.count", zones.size()));
                    for (ZoneDefinition zone : zones) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.zone.entry", zone.name(), zone.channel()));
                    }
                    return 1;
                }))
            .then(literal("remove")
                .then(argument("name",
                        StringArgumentType.word())
                    .executes(context -> {
                        if (renderer() == null) {
                            feedback(context.getSource(), Component.translatable("rtxremix.command.remix_renderer_unavailable"));
                            return 1;
                        }
                        String name = StringArgumentType.getString(context, "name");
                        ZoneRegistry activeRegistry = renderer().getZoneRegistry();
                        boolean removed = activeRegistry.remove(name);
                        boolean removedFromWorld = removeZoneFromCurrentWorld(name, succeeded -> {
                            // See define above: a stale join snapshot must not
                            // resurrect a definition after this newer removal.
                            if (renderer() != null && renderer().getZoneRegistry() == activeRegistry) {
                                activeRegistry.remove(name);
                            }
                            Component message;
                            if (!succeeded) {
                                message = Component.translatable("rtxremix.command.zone.remove_save_failed", name);
                            } else if (removed) {
                                message = Component.translatable("rtxremix.command.zone.removed", name);
                            } else {
                                message = Component.translatable("rtxremix.command.zone.remove_missing", name);
                            }
                            feedback(context.getSource(), message);
                        });
                        if (!removedFromWorld) {
                            feedback(context.getSource(), (removed
                                    ? Component.translatable("rtxremix.command.zone.removed_local", name)
                                    : Component.translatable("rtxremix.command.zone.remove_local_missing", name)));
                        }
                        return 1;
                    })))
            .then(literal("rescan")
                .executes(context -> {
                    if (renderer() == null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.remix_renderer_unavailable"));
                        return 1;
                    }
                    MinecraftServer server = Minecraft.getInstance().getSingleplayerServer();
                    if (server == null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.zone.rescan_needs_server"));
                        return 1;
                    }
                    feedback(context.getSource(), Component.translatable("rtxremix.command.zone.rescanning"));
                    MarkerBlockScanner.rescan(server, renderer().getZoneRegistry());
                    return 1;
                }))
            .then(literal("status")
                .executes(context -> {
                    if (renderer() == null) {
                        feedback(context.getSource(), Component.translatable("rtxremix.command.remix_renderer_unavailable"));
                        return 1;
                    }
                    Collection<ZoneDefinition> zones = renderer().getZoneRegistry().zones();
                    feedback(context.getSource(), Component.translatable("rtxremix.command.zone.count", zones.size()));
                    LocalPlayer player = sourceAdapter.player(context.getSource());
                    ConfLayerDriver statusDriver = renderer().getConfLayerDriver();
                    for (ZoneDefinition zone : zones) {
                        List<Component> notes = new ArrayList<>();
                        if (player != null) {
                            notes.add(Component.translatable("rtxremix.command.zone.weight_here", String.format("%.3f",
                                zone.weight(player.getX(), player.getY(), player.getZ()))));
                        }
                        // Zone layers are discovered from conf file names; flag
                        // zones whose channel has no conf backing it yet.
                        if (statusDriver != null && statusDriver.isActive()
                                && !statusDriver.hasAcquiredLayer(zone.channel())) {
                            notes.add(noConfHint(zone.channel()));
                        }
                        Component line;
                        if (notes.isEmpty()) {
                            line = Component.translatable("rtxremix.command.zone.entry", zone.name(), zone.channel());
                        } else {
                            MutableComponent joined = Component.empty();
                            for (int i = 0; i < notes.size(); i++) {
                                if (i > 0) joined.append("; ");
                                joined.append(notes.get(i));
                            }
                            line = Component.translatable("rtxremix.command.zone.entry_with_notes", zone.name(), zone.channel(), joined);
                        }
                        feedback(context.getSource(), line);
                    }
                    feedback(context.getSource(), Component.translatable("rtxremix.command.zone.conf_status_hint"));
                    return 1;
                }));
    }


    /** One-line pointer from a zone channel with no acquired layer to the conf that would create it. */
    private Component noConfHint(String channel) {
        if (channel.startsWith(LogicChannels.ZONE_PREFIX)) {
            String stem = channel.substring(LogicChannels.ZONE_PREFIX.length());
            return Component.translatable("rtxremix.command.zone.no_conf", stem);
        }
        return Component.translatable("rtxremix.command.zone.no_conf_layer", channel);
    }

    private static Component onOff(boolean on) {
        return Component.translatable(on ? "rtxremix.command.on" : "rtxremix.command.off");
    }

    private static Component flamesUnderwater(boolean allowed) {
        return Component.translatable(allowed ? "rtxremix.command.heldlights.allowed" : "rtxremix.command.heldlights.extinguished");
    }

    /** The " (view distance)" note for a cull distance of 0 (Auto), else nothing. */
    private static Component viewDistanceSuffix(int chunks) {
        return chunks == 0 ? Component.translatable("rtxremix.command.view_distance_suffix") : Component.empty();
    }

    private static String oneDecimal(double value) {
        return String.format("%.1f", value);
    }

    private LiteralArgumentBuilder<
            S> sssCommand() {
        return literal("sss")
            .executes(context -> {
                BlockTextureManager textureManager = getTextureManager();
                if (!isCutoutSssAvailable(context.getSource(), textureManager)) return 0;
                sendCutoutSssStatus(context.getSource(), textureManager);
                return 1;
            })
            .then(literal("cutout")
                .executes(context -> {
                    BlockTextureManager textureManager = getTextureManager();
                    if (!isCutoutSssAvailable(context.getSource(), textureManager)) return 0;
                    sendCutoutSssStatus(context.getSource(), textureManager);
                    return 1;
                })
                .then(literal("transmissionDistance")
                    .executes(context -> {
                        BlockTextureManager textureManager = getTextureManager();
                        if (!isCutoutSssAvailable(context.getSource(), textureManager)) return 0;
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sss.transmission_distance",
                                textureManager.getCutoutSssTransmissionDistance()));
                        return 1;
                    })
                    .then(argument("value",
                            FloatArgumentType.floatArg(0.0001f, 1000.0f))
                        .executes(context -> {
                            float value = FloatArgumentType.getFloat(context, "value");
                            return updateCutoutSssSetting(context.getSource(),
                                    textureManager -> textureManager.updateCutoutSssTransmissionDistance(value),
                                    Component.translatable("rtxremix.command.sss.transmission_distance_set", value));
                        })))
                .then(literal("anisotropy")
                    .executes(context -> {
                        BlockTextureManager textureManager = getTextureManager();
                        if (!isCutoutSssAvailable(context.getSource(), textureManager)) return 0;
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sss.anisotropy",
                                textureManager.getCutoutSssAnisotropy()));
                        return 1;
                    })
                    .then(argument("value",
                            FloatArgumentType.floatArg(-1.0f, 1.0f))
                        .executes(context -> {
                            float value = FloatArgumentType.getFloat(context, "value");
                            return updateCutoutSssSetting(context.getSource(),
                                    textureManager -> textureManager.updateCutoutSssAnisotropy(value),
                                    Component.translatable("rtxremix.command.sss.anisotropy_set", value));
                        })))
                .then(literal("albedo")
                    .executes(context -> {
                        BlockTextureManager textureManager = getTextureManager();
                        if (!isCutoutSssAvailable(context.getSource(), textureManager)) return 0;
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sss.albedo",
                                textureManager.getCutoutSssAlbedoR(),
                                textureManager.getCutoutSssAlbedoG(),
                                textureManager.getCutoutSssAlbedoB()));
                        return 1;
                    })
                    .then(argument("r",
                            FloatArgumentType.floatArg(0.0f, 1.0f))
                        .then(argument("g",
                                FloatArgumentType.floatArg(0.0f, 1.0f))
                            .then(argument("b",
                                    FloatArgumentType.floatArg(0.0f, 1.0f))
                                .executes(context -> {
                                    float r = FloatArgumentType.getFloat(context, "r");
                                    float g = FloatArgumentType.getFloat(context, "g");
                                    float b = FloatArgumentType.getFloat(context, "b");
                                    return updateCutoutSssSetting(context.getSource(),
                                            textureManager -> textureManager.updateCutoutSssAlbedo(r, g, b),
                                            Component.translatable("rtxremix.command.sss.albedo_set", r, g, b));
                                })))))
                .then(literal("albedoTexture")
                    .executes(context -> {
                        BlockTextureManager textureManager = getTextureManager();
                        if (!isCutoutSssAvailable(context.getSource(), textureManager)) return 0;
                        feedback(context.getSource(), Component.translatable("rtxremix.command.sss.albedo_texture",
                                textureManager.isCutoutSssAlbedoTextureEnabled()));
                        return 1;
                    })
                    .then(literal("on")
                        .executes(context -> updateCutoutSssSetting(context.getSource(),
                                textureManager -> textureManager.updateCutoutSssAlbedoTextureEnabled(true),
                                Component.translatable("rtxremix.command.sss.albedo_texture_enabled"))))
                    .then(literal("off")
                        .executes(context -> updateCutoutSssSetting(context.getSource(),
                                textureManager -> textureManager.updateCutoutSssAlbedoTextureEnabled(false),
                                Component.translatable("rtxremix.command.sss.albedo_texture_disabled"))))
                    .then(argument("enabled",
                            BoolArgumentType.bool())
                        .executes(context -> {
                            boolean enabled = BoolArgumentType.getBool(
                                    context, "enabled");
                            return updateCutoutSssSetting(context.getSource(),
                                    textureManager -> textureManager.updateCutoutSssAlbedoTextureEnabled(enabled),
                                    Component.translatable(enabled ? "rtxremix.command.sss.albedo_texture_enabled" : "rtxremix.command.sss.albedo_texture_disabled"));
                        })))
                .then(literal("reset")
                    .executes(context -> updateCutoutSssSetting(context.getSource(),
                            BlockTextureManager::resetCutoutSss,
                            Component.translatable("rtxremix.command.sss.reset")))));
    }

    private boolean isCutoutSssAvailable(
            S source,
            BlockTextureManager textureManager) {
        if (textureManager == null || !textureManager.isInitialized()) {
            feedback(source, Component.translatable("rtxremix.command.sss.unavailable"));
            return false;
        }
        return true;
    }

    private int updateCutoutSssSetting(
            S source,
            Function<BlockTextureManager, Boolean> updater,
            Component successMessage) {
        BlockTextureManager textureManager = getTextureManager();
        if (!isCutoutSssAvailable(source, textureManager)) return 0;

        boolean hadActiveAtlasMaterial = textureManager.hasCutoutSssAtlasMaterial();
        if (hadActiveAtlasMaterial) {
            clearTerrainForMaterialRebuild();
        }

        boolean rebuilt = Boolean.TRUE.equals(updater.apply(textureManager));
        if (hadActiveAtlasMaterial && !rebuilt) {
            feedback(source, Component.translatable("rtxremix.command.sss.rebuild_failed"));
            return 0;
        }
        if (rebuilt) {
            requestTerrainRebuildForMaterialChange();
        }

        feedback(source, Component.empty().append(successMessage).append(Component.translatable(rebuilt
                ? "rtxremix.command.terrain_rebuild_requested"
                : "rtxremix.command.sss.no_atlas_material")));
        return 1;
    }

    private int updateWaterSetting(
            S source,
            Function<BlockTextureManager, Boolean> updater,
            Component successMessage) {
        BlockTextureManager textureManager = getTextureManager();
        if (textureManager == null) {
            feedback(source, Component.translatable("rtxremix.command.water.unavailable"));
            return 0;
        }

        clearTerrainForMaterialRebuild();

        boolean rebuilt = Boolean.TRUE.equals(updater.apply(textureManager));
        if (!rebuilt) {
            feedback(source, Component.translatable("rtxremix.command.water.rebuild_failed"));
            return 0;
        }

        requestTerrainRebuildForMaterialChange();
        feedback(source, Component.empty().append(successMessage).append(Component.translatable("rtxremix.command.terrain_rebuild_requested")));
        return 1;
    }

    private void clearTerrainForMaterialRebuild() {
        if (renderer() != null && renderer().getChunkManager() != null) {
            renderer().getChunkManager().clear();
        }
    }


    private void requestTerrainRebuildForMaterialChange() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.levelRenderer != null) {
            LongSet built = MinecraftRuntime.builtSections(client);
            client.levelExtractor.allChanged();
            MinecraftRuntime.recaptureTerrainForRemix(client, built);
        }
    }


    private LiteralArgumentBuilder<
            S> benchmarkCommand() {
        return literal("benchmark")
            .executes(context -> {
                if (renderer() != null && renderer().getBenchmarkController() != null) {
                    feedback(context.getSource(),
                            Component.literal(renderer().getBenchmarkController().start()));
                }
                return 1;
            })
            .then(literal("stop")
                .executes(context -> {
                    if (renderer() != null && renderer().getBenchmarkController() != null) {
                        renderer().getBenchmarkController().stop(renderer().getPerfTimer());
                        feedback(context.getSource(), Component.translatable("rtxremix.command.benchmark.stopped"));
                    }
                    return 1;
                }))
            .then(literal("status")
                .executes(context -> {
                    if (renderer() != null && renderer().getBenchmarkController() != null) {
                        feedback(context.getSource(),
                            Component.translatable("rtxremix.command.benchmark.status", renderer().getBenchmarkController().getStatus(),
                                renderer().getBenchmarkController().getTargetStatus()));
                    }
                    return 1;
                }));
    }

    LiteralArgumentBuilder<
            S> cameraCommand() {
        return literal("camera")
            .executes(context -> cameraStatus(context.getSource()))
            .then(literal("record")
                .then(argument("name",
                        StringArgumentType.word())
                    .executes(context -> {
                        String name = StringArgumentType.getString(context, "name");
                        CameraController controller = getCameraControllerForCommand(context.getSource());
                        if (controller == null) return 0;
                        feedback(context.getSource(), Component.literal(controller.arm(name)));
                        return 1;
                    })))
            .then(literal("play")
                .then(argument("name",
                        StringArgumentType.word())
                    .executes(context -> playCamera(
                            context.getSource(),
                            StringArgumentType.getString(context, "name"),
                            CameraPlaybackMode.TIME
                    ))
                    .then(literal("time")
                        .executes(context -> playCamera(
                                context.getSource(),
                                StringArgumentType.getString(context, "name"),
                                CameraPlaybackMode.TIME
                        )))
                    .then(literal("fixed-60")
                        .executes(context -> playCamera(
                                context.getSource(),
                                StringArgumentType.getString(context, "name"),
                                CameraPlaybackMode.FIXED_60
                        )))))
            .then(literal("seek")
                .then(argument("seconds",
                        DoubleArgumentType.doubleArg(0.0))
                    .executes(context -> {
                        double seconds = DoubleArgumentType.getDouble(
                                context, "seconds");
                        CameraController controller = getCameraControllerForCommand(context.getSource());
                        if (controller == null) return 0;
                        feedback(context.getSource(), Component.literal(
                                controller.seek(Math.round(seconds * 1_000.0))));
                        return 1;
                    }))
                .then(argument("name",
                        StringArgumentType.word())
                    .then(argument("seconds",
                            DoubleArgumentType.doubleArg(0.0))
                        .executes(context -> {
                            String name = StringArgumentType.getString(
                                    context, "name");
                            double seconds = DoubleArgumentType.getDouble(
                                    context, "seconds");
                            CameraController controller = getCameraControllerForCommand(context.getSource());
                            if (controller == null) return 0;
                            feedback(context.getSource(), Component.literal(
                                    controller.seek(name, Math.round(seconds * 1_000.0))));
                            return 1;
                        }))))
            .then(literal("pause")
                .executes(context -> {
                    CameraController controller = getCameraControllerForCommand(context.getSource());
                    if (controller == null) return 0;
                    feedback(context.getSource(), Component.literal(controller.pause()));
                    return 1;
                }))
            .then(literal("resume")
                .executes(context -> {
                    CameraController controller = getCameraControllerForCommand(context.getSource());
                    if (controller == null) return 0;
                    feedback(context.getSource(), Component.literal(controller.resume()));
                    return 1;
                }))
            .then(literal("stop")
                .executes(context -> {
                    CameraController controller = getCameraControllerForCommand(context.getSource());
                    if (controller == null) return 0;
                    feedback(context.getSource(), Component.literal(controller.stop()));
                    return 1;
                }))
            .then(literal("status")
                .executes(context -> cameraStatus(context.getSource())))
            .then(literal("time")
                .then(literal("day")
                    .executes(context -> setCameraTime(context.getSource(), 1000)))
                .then(literal("noon")
                    .executes(context -> setCameraTime(context.getSource(), 6000)))
                .then(literal("sunset")
                    .executes(context -> setCameraTime(context.getSource(), 12000)))
                .then(literal("night")
                    .executes(context -> setCameraTime(context.getSource(), 13000)))
                .then(literal("midnight")
                    .executes(context -> setCameraTime(context.getSource(), 18000)))
                .then(argument("ticks",
                        LongArgumentType.longArg(0, 23999))
                    .executes(context -> {
                        long ticks = LongArgumentType.getLong(context, "ticks");
                        return setCameraTime(context.getSource(), ticks);
                    })));
    }

    /**
     * Still shots for documentation screenshots. A mark is a pose plus the
     * scene state the pose alone cannot carry, taken at the instant the command
     * runs; the harness captures the set headlessly later.
     */
    LiteralArgumentBuilder<
            S> shotCommand() {
        return literal("shot")
            .executes(context -> listShots(context.getSource()))
            .then(literal("mark")
                .then(argument("name",
                        StringArgumentType.word())
                    .executes(context -> markShot(
                            context.getSource(),
                            StringArgumentType.getString(context, "name")))))
            .then(literal("list")
                .executes(context -> listShots(context.getSource())))
            .then(literal("remove")
                .then(argument("name",
                        StringArgumentType.word())
                    .executes(context -> {
                        CameraController controller = getCameraControllerForCommand(context.getSource());
                        if (controller == null) return 0;
                        feedback(context.getSource(), Component.literal(controller.removeStillShot(
                                DOCS_SHOT_SET, StringArgumentType.getString(context, "name"))));
                        return 1;
                    })));
    }

    private int markShot(S source, String name) {
        CameraController controller = getCameraControllerForCommand(source);
        if (controller == null) return 0;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            feedback(source, Component.translatable("rtxremix.command.shot.no_world"));
            return 0;
        }
        CameraController.StillShotScene scene = new CameraController.StillShotScene(
                StillShot.Weather.of(client.level.isRaining(), client.level.isThundering()),
                MinecraftRuntime.isRtxEnabled(),
                renderer().getCloudRenderer() != null && renderer().getCloudRenderer().isProceduralClouds());
        feedback(source, Component.literal(controller.markStillShot(DOCS_SHOT_SET, name, scene)));
        return 1;
    }

    private int listShots(S source) {
        CameraController controller = getCameraControllerForCommand(source);
        if (controller == null) return 0;
        for (String line : controller.describeStillShots(DOCS_SHOT_SET).split("\n")) {
            feedback(source, Component.literal(line));
        }
        return 1;
    }

    private int cameraStatus(
            S source) {
        CameraController controller = getCameraControllerForCommand(source);
        if (controller == null) return 0;
        feedback(source, Component.literal(controller.status()));
        return 1;
    }

    private int playCamera(
            S source,
            String name,
            CameraPlaybackMode mode) {
        CameraController controller = getCameraControllerForCommand(source);
        if (controller == null) return 0;
        feedback(source, Component.literal(controller.play(name, mode)));
        return 1;
    }

    private int setCameraTime(
            S source,
            long timeOfDay) {
        CameraController controller = getCameraControllerForCommand(source);
        if (controller == null) return 0;
        feedback(source, Component.literal(controller.setTimeOfDay(timeOfDay)));
        return 1;
    }

    private CameraController getCameraControllerForCommand(
            S source) {
        if (renderer() == null || !renderer().isInitialized() || renderer().getCameraController() == null) {
            feedback(source, Component.translatable("rtxremix.command.camera.unavailable"));
            return null;
        }
        if (renderer().getBenchmarkController() != null && renderer().getBenchmarkController().isRunning()) {
            feedback(source, Component.translatable("rtxremix.command.camera.benchmark_running"));
            return null;
        }
        return renderer().getCameraController();
    }

    private BlockTextureManager getTextureManager() {
        if (renderer() == null || !renderer().isInitialized()) {
            return null;
        }
        return renderer().getTextureManager();
    }

    private void sendWaterStatus(S source,
                                 BlockTextureManager textureManager) {
        feedback(source, Component.translatable("rtxremix.command.water.status.header"));
        feedback(source, Component.translatable("rtxremix.command.water.status.ior", textureManager.getWaterIor()));
        feedback(source, Component.translatable("rtxremix.command.water.status.color",
                textureManager.getWaterTransmittanceR(),
                textureManager.getWaterTransmittanceG(),
                textureManager.getWaterTransmittanceB()));
        feedback(source, Component.translatable("rtxremix.command.water.status.distance",
                textureManager.getWaterTransmittanceDistance()));
    }

    private void sendCutoutSssStatus(
            S source,
            BlockTextureManager textureManager) {
        feedback(source, Component.translatable("rtxremix.command.sss.status.header"));
        feedback(source, Component.translatable("rtxremix.command.sss.status.active_atlas_material",
                textureManager.hasCutoutSssAtlasMaterial()));
        feedback(source, Component.translatable("rtxremix.command.sss.status.transmission_distance",
                textureManager.getCutoutSssTransmissionDistance()));
        feedback(source, Component.translatable("rtxremix.command.sss.status.anisotropy", textureManager.getCutoutSssAnisotropy()));
        feedback(source, Component.translatable("rtxremix.command.sss.status.albedo",
                textureManager.getCutoutSssAlbedoR(),
                textureManager.getCutoutSssAlbedoG(),
                textureManager.getCutoutSssAlbedoB()));
        feedback(source, Component.translatable("rtxremix.command.sss.status.albedo_texture",
                textureManager.isCutoutSssAlbedoTextureEnabled()));
    }
}
