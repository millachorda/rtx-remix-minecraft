/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.RemixException;
import com.nvidia.rtxremix.core.ExperimentalGpuTuning;
import com.nvidia.rtxremix.core.WineHost;
import com.nvidia.rtxremix.minecraft.light.BlockLightIntensityControls;
import com.nvidia.rtxremix.minecraft.light.HeldLightPolicy;
import com.nvidia.rtxremix.minecraft.light.HeldLightState;
import com.nvidia.rtxremix.minecraft.texture.BlockIconTiles;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import com.nvidia.rtxremix.minecraft.logic.SunGlare;
import com.nvidia.rtxremix.minecraft.texture.detail.TextureDetail;
import com.nvidia.rtxremix.minecraft.terrain.ChunkManager;
import com.nvidia.rtxremix.minecraft.terrain.FarTerrainZone;
import com.nvidia.rtxremix.minecraft.terrain.WindSway;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.sky.SkyLightRenderer;
import com.nvidia.rtxremix.minecraft.sky.SkyRenderer;
import com.nvidia.rtxremix.minecraft.UnfocusedFramerateLimit;
import com.nvidia.rtxremix.minecraft.entity.RemixEntityPass;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Constructs the curated RtxSettings bound to a live, initialized RemixRenderer. */
public final class RtxSettingsFactory {

    private static final Logger LOGGER = LoggerFactory.getLogger(RtxSettingsFactory.class);

    /**
     * Minecraft's maximum render distance, and therefore the point past which a
     * cull can no longer remove anything.
     */
    private static final int MAX_DISTANCE_CHUNKS = 32;

    private RtxSettingsFactory() {}

    /**
     * Builds the curated registry.
     *
     * <p>A new setting is one entry here, bound to an authoritative live getter
     * and setter, plus the {@code rtxremix.setting.} label and {@code .tip}
     * keys for its id in the language file. It then appears in
     * the menu, persists, and resets without further wiring. A setting needs
     * both a live model and a defined authored baseline. A boolean Remix
     * option gets both from {@link #remixBool}.
     *
     * <p><b>A declared range must contain the live default.</b> Defaults are
     * captured from the live getters as this method runs. A default outside its
     * own {@code [min, max]} is rejected by the store's range guard when the
     * saved file is read back, so the setting silently loses its persisted
     * value. Sun and moon intensity are normalized to {@code 1.0}; the other
     * artist-authored controls expose their native values, so check the runtime
     * model as well as the range when adding one.
     *
     * <p>The screen places a setting by its {@link SettingGroup}. State what it
     * costs with {@link RtxSetting#withImpact}, and give a list of named values
     * instead of a number with {@link RtxSetting#withValueNames}.
     * {@code RtxSettingsUiTest} lays out every label of the language files at
     * all GUI scales, so a new setting needs no test entry.
     */
    public static RtxSettings build(RemixRenderer renderer) {
        List<RtxSetting<?>> list = new ArrayList<>();

        ChunkManager chunks = renderer.getChunkManager();
        RemixEntityPass entities = renderer.getEntityPass();
        PostProcessingSettings postProcessing = renderer.getPostProcessingSettings();

        // --- Performance profile (first row; applies a bundle of the settings below) ---
        PerformanceProfiles profiles = new PerformanceProfiles(RtxSettingsFactory::autoProfile);
        list.add(profiles.setting());
        RemixAPI presetRemix = renderer.getRemixApi();
        // Remix's own quality tier; 0 = Ultra ... 3 = Low, drawn Low to Ultra on the slider.
        remixInt(PerformanceProfile.GRAPHICS_PRESET_ID, SettingGroup.PERFORMANCE_PROFILE,
                "rtxremix.setting.quality.graphicsPreset",
                "rtx.graphicsPreset", PerformanceProfile.REMIX_PRESET_ULTRA,
                PerformanceProfile.REMIX_PRESET_LOW,
                ExperimentalGpuTuning.reader(com.nvidia.rtxremix.minecraft.RemixSupport.isExperimentalTier(),
                        presetRemix::getConfigVariableResolved),
                ExperimentalGpuTuning.writer(
                        com.nvidia.rtxremix.minecraft.RemixSupport.isExperimentalTier(), "rtx.graphicsPreset",
                        presetRemix::getConfigVariableResolved, presetRemix::setConfigVariable))
                .map(RtxSetting::deferSliderApply)
                .ifPresent(list::add);

        // --- Render distances (live-bound to managers) ---
        list.add(RtxSetting.ofBool("dist.autoFade", SettingGroup.RENDER_DISTANCE,
                "rtxremix.setting.dist.autoFade", "rtxremix.setting.dist.autoFade.tip",
                renderer.isViewDistanceFadeAuto(), renderer::isViewDistanceFadeAuto,
                renderer::setViewDistanceFadeAuto));

        // Both ranges are 0 to 32 chunks and both zeros mean Auto, Minecraft's
        // render distance. 32 is Minecraft's maximum render distance and
        // therefore the point past which a cull stops culling anything, so one
        // ceiling fits every distance and they share a single sentinel position.
        list.add(RtxSetting.ofInt("dist.light", SettingGroup.RENDER_DISTANCE,
                "rtxremix.setting.dist.light", "rtxremix.setting.dist.light.tip",
                0, MAX_DISTANCE_CHUNKS, chunks.getLightCullDistance(),
                chunks::getLightCullDistance, chunks::setLightCullDistance));

        list.add(RtxSetting.ofInt("dist.entity", SettingGroup.RENDER_DISTANCE,
                "rtxremix.setting.dist.entity", "rtxremix.setting.dist.entity.tip",
                0, MAX_DISTANCE_CHUNKS, entities.getEntityCullDistance(),
                entities::getEntityCullDistance, entities::setEntityCullDistance));

        list.add(RtxSetting.ofInt("light.reach", SettingGroup.RENDER_DISTANCE,
                "rtxremix.setting.light.reach", "rtxremix.setting.light.reach.tip",
                ChunkManager.MIN_LIGHT_REACH_BLOCKS, ChunkManager.MAX_LIGHT_REACH_BLOCKS,
                chunks.getLightReach(), chunks::getLightReach, chunks::setLightReach));

        // --- Terrain detail (scene size the path tracer pays for) ---
        list.add(RtxSetting.ofBool("terrain.occlusionCull", SettingGroup.TERRAIN_DETAIL,
                "rtxremix.setting.terrain.occlusionCull",
                "rtxremix.setting.terrain.occlusionCull.tip",
                chunks.isOcclusionCullEnabled(), chunks::isOcclusionCullEnabled,
                chunks::setOcclusionCullEnabled));
        list.add(RtxSetting.ofBool("terrain.farLod", SettingGroup.TERRAIN_DETAIL,
                "rtxremix.setting.terrain.farLod",
                "rtxremix.setting.terrain.farLod.tip",
                chunks.isFarTerrainLodEnabled(), chunks::isFarTerrainLodEnabled,
                chunks::setFarTerrainLodEnabled));
        list.add(RtxSetting.ofInt("terrain.fullDetailDistance", SettingGroup.TERRAIN_DETAIL,
                "rtxremix.setting.terrain.fullDetailDistance",
                "rtxremix.setting.terrain.fullDetailDistance.tip",
                FarTerrainZone.MIN_FULL_DETAIL_CHUNKS, FarTerrainZone.MAX_FULL_DETAIL_CHUNKS,
                chunks.getFullDetailDistance(),
                chunks::getFullDetailDistance, chunks::setFullDetailDistance));
        // 0 is off; any other value below the render distance acts as the render distance.
        list.add(RtxSetting.ofInt("terrain.extendedHorizon", SettingGroup.TERRAIN_DETAIL,
                "rtxremix.setting.terrain.extendedHorizon",
                "rtxremix.setting.terrain.extendedHorizon.tip",
                0, ChunkManager.MAX_EXTENDED_HORIZON_CHUNKS,
                chunks.getExtendedHorizonDistance(),
                chunks::getExtendedHorizonDistance, chunks::setExtendedHorizonDistance));

        list.add(RtxSetting.ofInt("terrain.wind", SettingGroup.TERRAIN_DETAIL,
                "rtxremix.setting.terrain.wind", "rtxremix.setting.terrain.wind.tip",
                WindSway.OFF, WindSway.HIGH, WindSway.DEFAULT_MODE,
                WindSway::getMode, WindSway::setMode)
                .withValueNames("rtxremix.settings.value.off", "rtxremix.settings.value.preset.low",
                        "rtxremix.settings.value.preset.high"));

        // --- Framerate ---
        list.add(unfocusedFramerate());

        // --- Sky & time of day ---
        list.add(RtxSetting.ofBool("sky.enabled", SettingGroup.SKY,
                "rtxremix.setting.sky.enabled", "rtxremix.setting.sky.enabled.tip",
                MinecraftRuntime.isSkyEnabled(), MinecraftRuntime::isSkyEnabled,
                v -> {
                    MinecraftRuntime.setSkyEnabled(v);
                    if (renderer.getSkyRenderer() != null) {
                        renderer.getSkyRenderer().forceRefresh();
                    }
                }));

        list.add(RtxSetting.ofBool("sky.ambient", SettingGroup.SKY,
                "rtxremix.setting.sky.ambient", "rtxremix.setting.sky.ambient.tip",
                SkyRenderer.isSkyAmbientRectEnabled(),
                SkyRenderer::isSkyAmbientRectEnabled,
                v -> {
                    SkyRenderer.setSkyAmbientRectEnabled(v);
                    if (renderer.getSkyRenderer() != null) {
                        renderer.getSkyRenderer().forceRefresh();
                    }
                }));
        list.add(skyFloat(
                renderer,
                "sky.mieScatteringAnisotropy",
                "rtxremix.setting.sky.haloFocus",
                0.0,
                SkyRenderer.MAX_MIE_SCATTERING_ANISOTROPY,
                SkyRenderer::getMieScatteringAnisotropy,
                SkyRenderer::setMieScatteringAnisotropy));
        list.add(skyFloat(
                renderer,
                "sky.minimumCelestialWeatherVisibility",
                "rtxremix.setting.sky.minimumCelestialWeatherVisibility",
                0.0,
                1.0,
                SkyRenderer::getMinimumCelestialWeatherVisibility,
                SkyRenderer::setMinimumCelestialWeatherVisibility));

        list.add(RtxSetting.ofBool("clouds.procedural", SettingGroup.CLOUDS,
                "rtxremix.setting.clouds.procedural",
                "rtxremix.setting.clouds.procedural.tip",
                false,
                renderer.getCloudRenderer()::isProceduralClouds,
                renderer.getCloudRenderer()::setProceduralClouds));
        list.add(floatSetting(
                "clouds.vanillaEdgeSmoothness",
                SettingGroup.CLOUDS,
                "rtxremix.setting.clouds.vanillaEdgeSmoothness",
                0.0,
                1.99,
                renderer.getCloudRenderer()::getVanillaEdgeSmoothness,
                renderer.getCloudRenderer()::setVanillaEdgeSmoothness)
                .deferSliderApply());
        list.add(floatSetting(
                "clouds.size",
                SettingGroup.CLOUDS,
                "rtxremix.setting.clouds.size",
                0.1,
                2.0,
                renderer.getCloudRenderer()::getCloudSize,
                renderer.getCloudRenderer()::setCloudSize)
                .deferSliderApply());
        list.add(floatSetting(
                "clouds.height",
                SettingGroup.CLOUDS,
                "rtxremix.setting.clouds.height",
                -128.0,
                128.0,
                renderer.getCloudRenderer()::getCloudsHeight,
                renderer.getCloudRenderer()::setCloudsHeight));

        list.add(skyFloat(renderer, "sky.sunIntensity", "rtxremix.setting.sky.sunIntensity",
                0.0, 100.0,
                SkyLightRenderer::getSunIntensity, SkyLightRenderer::setSunIntensity));
        list.add(RtxSetting.ofInt("sky.sunGlare", SettingGroup.SKY,
                "rtxremix.setting.sky.sunGlare", "rtxremix.setting.sky.sunGlare.tip",
                0, 100, SunGlare.DEFAULT_PERCENT,
                SunGlare::getPercent, SunGlare::setPercent)
                .withImpact(PerformanceImpact.NONE));
        list.add(skyFloat(renderer, "sky.moonIntensity", "rtxremix.setting.sky.moonIntensity",
                0.0, 10.0,
                SkyLightRenderer::getMoonIntensity, SkyLightRenderer::setMoonIntensity));
        list.add(skyFloat(renderer, "sky.dayAmbient", "rtxremix.setting.sky.dayAmbient",
                0.0, 5.0,
                SkyRenderer::getDayAmbientBoost, SkyRenderer::setDayAmbientBoost));
        list.add(skyFloat(renderer, "sky.nightAmbient", "rtxremix.setting.sky.nightAmbient",
                0.0, 10.0,
                SkyRenderer::getNightAmbientBoost, SkyRenderer::setNightAmbientBoost));

        for (BlockLightIntensityControls.Control control
                : BlockLightIntensityControls.controls()) {
            list.add(RtxSetting.ofFloat(
                    control.settingId(),
                    SettingGroup.BLOCK_LIGHTS,
                    control.labelKey(),
                    "rtxremix.setting.blockLights.multiplier.tip",
                    0.0,
                    BlockLightIntensityControls.MAX_MULTIPLIER,
                    BlockLightIntensityControls.DEFAULT_MULTIPLIER,
                    control::get,
                    control::set));
        }

        list.add(underwaterFlames());

        // --- DLSS and frame generation (runtime options; hidden when the runtime lacks them) ---
        // NVIDIA only: on an experimental AMD or Intel GPU these rows are not offered, and
        // the runtime was started with them off.
        RemixAPI upscalingRemix = renderer.getRemixApi();
        if (!com.nvidia.rtxremix.minecraft.RemixSupport.isExperimentalTier()) {
            remixInt(PerformanceProfile.DLSS_QUALITY_ID, SettingGroup.UPSCALING,
                    "rtxremix.setting.dlss.quality",
                    "rtx.qualityDLSS", PerformanceProfile.DLSS_ULTRA_PERFORMANCE,
                    PerformanceProfile.DLSS_QUALITY,
                    upscalingRemix::getConfigVariableResolved, upscalingRemix::setConfigVariable)
                    .map(RtxSetting::deferSliderApply)
                    .ifPresent(list::add);
            if (WineHost.frameGenerationAllowed()) {
                remixBool("dlss.frameGeneration", SettingGroup.UPSCALING,
                        "rtxremix.setting.dlss.frameGeneration",
                        "rtx.dlfg.enable",
                        upscalingRemix::getConfigVariableResolved, upscalingRemix::setConfigVariable)
                        .ifPresent(list::add);
                remixInt("dlss.generatedFrames", SettingGroup.UPSCALING,
                        "rtxremix.setting.dlss.generatedFrames",
                        "rtx.dlfg.maxInterpolatedFrames", 1, 5,
                        upscalingRemix::getConfigVariableResolved, upscalingRemix::setConfigVariable)
                        .ifPresent(list::add);
            }
            remixInt("dlss.reflex", SettingGroup.UPSCALING,
                    "rtxremix.setting.dlss.reflex",
                    "rtx.reflexMode", 0, 2,
                    upscalingRemix::getConfigVariableResolved, upscalingRemix::setConfigVariable)
                    .ifPresent(list::add);
        } else {
            // Remix's XeSSPreset counts like its DLSSProfile up to Quality, so the profiles' DLSS value fits.
            remixInt(PerformanceProfile.DLSS_QUALITY_ID, SettingGroup.UPSCALING,
                    "rtxremix.setting.xess.quality",
                    "rtx.xess.preset", PerformanceProfile.DLSS_ULTRA_PERFORMANCE,
                    PerformanceProfile.DLSS_QUALITY,
                    upscalingRemix::getConfigVariableResolved, ExperimentalGpuTuning.writer(
                            com.nvidia.rtxremix.minecraft.RemixSupport.isExperimentalTier(), "rtx.xess.preset",
                            upscalingRemix::getConfigVariableResolved, upscalingRemix::setConfigVariable))
                    .map(RtxSetting::deferSliderApply)
                    .ifPresent(list::add);
        }

        // --- Memory ---
        remixInt(RtxOptionFactory.TEXTURE_VRAM_ID, SettingGroup.MEMORY,
                "rtxremix.setting.memory.textureVram",
                "rtx.texturemanager.budgetPercentageOfAvailableVram", 10, 95,
                presetRemix::getConfigVariableResolved, presetRemix::setConfigVariable)
                .map(RtxSetting::deferSliderApply)
                .ifPresent(list::add);

        // --- Materials ---
        BlockTextureManager textures = renderer.getTextureManager();
        list.add(RtxSetting.ofFloat(
                RtxOptionFactory.TERRAIN_EMISSION_MULTIPLIER_ID,
                SettingGroup.MATERIALS,
                "rtxremix.setting.materials.terrainEmission",
                "rtxremix.setting.materials.terrainEmission.tip",
                0.0,
                BlockTextureManager.MAX_TERRAIN_EMISSION_MULTIPLIER,
                BlockTextureManager.DEFAULT_TERRAIN_EMISSION_MULTIPLIER,
                () -> (double) textures.getTerrainEmissionMultiplier(),
                value -> textures.setTerrainEmissionMultiplier(value.floatValue())));
        RemixAPI remix = renderer.getRemixApi();
        remixBool("materials.smoothReliefMaps", SettingGroup.MATERIALS,
                "rtxremix.setting.materials.smoothReliefMaps",
                "rtx.materials.smoothReliefMapFiltering",
                remix::getConfigVariableResolved, remix::setConfigVariable)
                .ifPresent(list::add);
        list.add(RtxSetting.ofInt(TextureDetail.SETTING_ID, SettingGroup.MATERIALS,
                "rtxremix.setting.materials.textureDetail",
                "rtxremix.setting.materials.textureDetail.tip",
                TextureDetail.OFF, TextureDetail.HIGH, TextureDetail.DEFAULT,
                TextureDetail::level,
                value -> {
                    if (TextureDetail.setLevel(value)) {
                        renderer.requestMaterialSettingsReload();
                    }
                })
                .withValueNames("rtxremix.settings.value.off", "rtxremix.settings.value.detail.normal",
                        "rtxremix.settings.value.detail.high")
                .deferSliderApply());
        list.add(RtxSetting.ofBool(BlockIconTiles.SETTING_ID, SettingGroup.MATERIALS,
                "rtxremix.setting.materials.blockIcons", "rtxremix.setting.materials.blockIcons.tip",
                BlockIconTiles.DEFAULT_ENABLED, BlockIconTiles::isEnabled,
                value -> {
                    if (BlockIconTiles.setEnabled(value)) {
                        renderer.requestMaterialSettingsReload();
                    }
                }));

        // --- Tonemapping ---
        list.add(floatSetting("post.exposure", SettingGroup.TONEMAPPING,
                "rtxremix.setting.post.exposure", 0.0, 2.0,
                postProcessing::getExposure, postProcessing::setExposure));
        list.add(floatSetting("post.shadows", SettingGroup.TONEMAPPING,
                "rtxremix.setting.post.shadows", -5.0, 5.0,
                postProcessing::getShadowLevel, postProcessing::setShadowLevel));
        list.add(floatSetting("post.highlights", SettingGroup.TONEMAPPING,
                "rtxremix.setting.post.highlights", -5.0, 10.0,
                postProcessing::getHighlightsLevel, postProcessing::setHighlightsLevel));

        // --- Eye adaptation ---
        list.add(floatSetting("post.lowLightAdaptation", SettingGroup.EYE_ADAPTATION,
                "rtxremix.setting.post.lowLightAdaptation", -5.0, 5.0,
                postProcessing::getLowLightAdaptation, postProcessing::setLowLightAdaptation));
        list.add(floatSetting("post.highLightAdaptation", SettingGroup.EYE_ADAPTATION,
                "rtxremix.setting.post.highLightAdaptation", -5.0, 10.0,
                postProcessing::getHighLightAdaptation, postProcessing::setHighLightAdaptation));

        list.addAll(com.nvidia.rtxremix.minecraft.sound.SoundSettings.settings());

        RtxSettings settings = new RtxSettings(list);
        settings.attach(profiles);
        return settings;
    }

    /** The tier the Auto profile stands for on the GPU Remix runs on. */
    public static PerformanceProfile autoProfile() {
        return PerformanceProfile.autoFor(com.nvidia.rtxremix.minecraft.RemixSupport.gpuName(),
                com.nvidia.rtxremix.minecraft.RemixSupport.gpuMemoryBytes(),
                com.nvidia.rtxremix.minecraft.RemixSupport.tier());
    }

    static RtxSetting<Integer> unfocusedFramerate() {
        return RtxSetting.ofInt(RtxOptionFactory.UNFOCUSED_FRAMERATE_ID, SettingGroup.FRAMERATE,
                "rtxremix.setting.framerate.unfocused",
                "rtxremix.setting.framerate.unfocused.tip",
                UnfocusedFramerateLimit.MIN, UnfocusedFramerateLimit.UNLIMITED,
                UnfocusedFramerateLimit.DEFAULT,
                UnfocusedFramerateLimit::get, UnfocusedFramerateLimit::set)
                .withStep(UnfocusedFramerateLimit.STEP);
    }

    /**
     * Whether a held open flame keeps burning under water. The default is the
     * policy's own rather than the live value, because {@code /rtx heldlights
     * underwater} writes the same switch and may have run before this.
     */
    static RtxSetting<Boolean> underwaterFlames() {
        return RtxSetting.ofBool("heldLights.underwaterFlames", SettingGroup.HELD_LIGHTS,
                "rtxremix.setting.heldLights.underwaterFlames",
                "rtxremix.setting.heldLights.underwaterFlames.tip",
                HeldLightPolicy.DEFAULT_FLAMES_ALLOWED_UNDERWATER,
                HeldLightState::areFlamesAllowedUnderwater,
                HeldLightState::setFlamesAllowedUnderwater);
    }

    /**
     * Binds a boolean Remix option, with the value Remix resolved at startup as
     * its default. The setting then reports its own writes rather than reading
     * the option again, because Remix resolves a write at a later option
     * update and a read before that still returns the previous value.
     *
     * <p>Returns empty when the loaded runtime cannot resolve the option, for
     * example a runtime built before the option existed, so the menu leaves
     * the setting out instead of failing client startup.
     */
    static Optional<RtxSetting<Boolean>> remixBool(String id, SettingGroup group, String labelKey,
            String option, Function<String, String> configReader,
            BiConsumer<String, String> configWriter) {
        boolean[] value = new boolean[1];
        try {
            value[0] = Boolean.parseBoolean(configReader.apply(option));
        } catch (RemixException e) {
            LOGGER.warn("Remix option {} is unavailable in this runtime, so the {} setting is hidden",
                    option, id, e);
            return Optional.empty();
        }
        return Optional.of(RtxSetting.ofBool(id, group, labelKey, labelKey + ".tip", value[0],
                () -> value[0],
                v -> {
                    value[0] = v;
                    configWriter.accept(option, Boolean.toString(v));
                }));
    }

    /**
     * An integer runtime option in {@code [min, max]}, read and written through
     * the runtime's config variables. Empty, like {@link #remixBool}, when the
     * loaded runtime cannot resolve the option.
     */
    static Optional<RtxSetting<Integer>> remixInt(String id, SettingGroup group, String labelKey,
            String option, int min, int max, Function<String, String> configReader,
            BiConsumer<String, String> configWriter) {
        int[] value = new int[1];
        try {
            value[0] = Math.max(min, Math.min(max, Integer.parseInt(configReader.apply(option).trim())));
        } catch (RemixException | NumberFormatException e) {
            LOGGER.warn("Remix option {} is unavailable in this runtime, so the {} setting is hidden",
                    option, id, e);
            return Optional.empty();
        }
        return Optional.of(RtxSetting.ofInt(id, group, labelKey, labelKey + ".tip", min, max, value[0],
                () -> value[0],
                v -> {
                    value[0] = v;
                    configWriter.accept(option, Integer.toString(v));
                }));
    }

    private static RtxSetting<Double> skyFloat(RemixRenderer renderer, String id, String labelKey,
            double min, double max,
            Supplier<Float> getter, Consumer<Float> setter) {
        return RtxSetting.ofFloat(id, SettingGroup.SKY, labelKey, labelKey + ".tip",
                min, max, getter.get(),
                () -> (double) getter.get(),
                v -> {
                    setter.accept(v.floatValue());
                    if (renderer.getSkyRenderer() != null) {
                        renderer.getSkyRenderer().forceRefresh();
                    }
                });
    }

    private static RtxSetting<Double> floatSetting(String id, SettingGroup group, String labelKey,
            double min, double max,
            Supplier<Float> getter, Consumer<Float> setter) {
        return RtxSetting.ofFloat(id, group, labelKey, labelKey + ".tip", min, max, getter.get(),
                () -> (double) getter.get(), v -> setter.accept(v.floatValue()));
    }

}
