/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.nvidia.rtxremix.core.GpuSupport;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A performance profile: one coherent bundle of the performance settings, chosen as a unit.
 *
 * <p>The ordinal is the persisted value of the {@link #SETTING_ID} setting, so constants are
 * only ever appended. {@link #AUTO} resolves to one of the concrete tiers from the GPU;
 * {@link #CUSTOM} is what the profile becomes when a bundled setting is changed by hand, and
 * applies nothing.
 *
 * <p>The bundles, by setting id (distances in chunks, 0 = Auto, Minecraft's render distance;
 * light reach in blocks):
 *
 * <pre>
 *                               Low        Medium     High       Ultra
 * quality.graphicsPreset        3 Low      2 Medium   1 High     0 Ultra     rtx.graphicsPreset
 * dlss.quality                  0 UltraP   1 Perf     2 Balanced 3 Quality   rtx.qualityDLSS; on AMD and Intel rtx.xess.preset
 * dlss.frameGeneration          on         on         on         on          rtx.dlfg.enable
 * dlss.generatedFrames          1          1          2          2           rtx.dlfg.maxInterpolatedFrames
 * dlss.reflex                   2 On+Boost 2          2          2           rtx.reflexMode
 * terrain.fullDetailDistance    6          8          12         16
 * terrain.farLod                on         on         on         on
 * terrain.extendedHorizon       0 (off)    32         48         64
 * terrain.occlusionCull         on         on         on         on
 * dist.light                    4          6          8          0 (Auto)
 * dist.entity                   4          6          7          12
 * light.reach                   64         96         128        192
 * clouds.procedural             Classic    -          -          -
 * </pre>
 *
 * <p>"-" leaves the setting as the player has it: the cloud style is a look, not a cost,
 * except on Low where the cheaper Classic clouds are forced. Frame generation and Reflex are
 * NVIDIA options the runtime ignores on a GPU that lacks them (and the mod hides on AMD and
 * Intel), so a bundle entry for a setting that is absent is skipped. High's distances and
 * horizon equal the mod's shipped defaults; Medium and Low trade scene size, which is what
 * a path tracer pays for in BVH builds and VRAM, for framerate.
 */
public enum PerformanceProfile {
    AUTO,
    LOW,
    MEDIUM,
    HIGH,
    ULTRA,
    CUSTOM;

    /** The persisted setting that selects the profile. */
    public static final String SETTING_ID = "performance.profile";

    public static final String GRAPHICS_PRESET_ID = "quality.graphicsPreset";
    public static final String DLSS_QUALITY_ID = "dlss.quality";
    public static final String FRAME_GENERATION_ID = "dlss.frameGeneration";
    public static final String GENERATED_FRAMES_ID = "dlss.generatedFrames";
    public static final String REFLEX_ID = "dlss.reflex";
    public static final String FULL_DETAIL_ID = "terrain.fullDetailDistance";
    public static final String FAR_LOD_ID = "terrain.farLod";
    public static final String EXTENDED_HORIZON_ID = "terrain.extendedHorizon";
    public static final String OCCLUSION_CULL_ID = "terrain.occlusionCull";
    public static final String LIGHT_DISTANCE_ID = "dist.light";
    public static final String ENTITY_DISTANCE_ID = "dist.entity";
    public static final String LIGHT_REACH_ID = "light.reach";
    public static final String PROCEDURAL_CLOUDS_ID = "clouds.procedural";

    /** Remix's {@code GraphicsPreset} values for {@code rtx.graphicsPreset}. */
    public static final int REMIX_PRESET_ULTRA = 0;
    public static final int REMIX_PRESET_HIGH = 1;
    public static final int REMIX_PRESET_MEDIUM = 2;
    public static final int REMIX_PRESET_LOW = 3;
    /** Remix's {@code DLSSProfile} values for {@code rtx.qualityDLSS}. */
    public static final int DLSS_ULTRA_PERFORMANCE = 0;
    public static final int DLSS_PERFORMANCE = 1;
    public static final int DLSS_BALANCED = 2;
    public static final int DLSS_QUALITY = 3;

    /**
     * Below this much dedicated video memory a GPU is Low whatever its model: the path tracer's
     * acceleration structures and the runtime's caches fill 6 GB cards at the mod's defaults.
     * 7.5 GiB rather than 8 so an 8 GB card that reports slightly less still counts as 8.
     */
    public static final long LOW_VRAM_BYTES = 7680L * 1024L * 1024L;

    /**
     * The mod's own memory budgets on Low, as the existing {@code rtxremix.*} tunables, set
     * only when the launch did not set them. Each halves its shipped default (see the named
     * classes); all are caps on queued or idle memory, so they bound peaks without dropping
     * work. They take effect at the next launch, since the classes read them once.
     */
    public static final Map<String, String> LOW_MEMORY_PROPERTIES;

    private static final Map<PerformanceProfile, Map<String, Object>> BUNDLES;
    private static final Pattern RTX_MODEL =
            Pattern.compile("\\bRTX\\s*(\\d{4})((?:\\s*(?:TI|SUPER)\\b)*)");
    private static final Pattern PROFESSIONAL =
            Pattern.compile("\\bRTX\\s*(A\\d{3,4}|PRO)\\b|\\b(ADA|BLACKWELL)\\b|QUADRO");
    private static final Pattern LAPTOP = Pattern.compile("\\b(LAPTOP|MOBILE|MAX-Q)\\b");

    static {
        Map<String, String> memory = new LinkedHashMap<>();
        // DirectBufferPool: idle direct buffers kept for reuse (default 256 MiB).
        memory.put("rtxremix.directBufferPool.maxBytes", Long.toString(96L << 20));
        // BlockDataQueue: captured sections waiting for the column builder (512 / 128 MiB).
        memory.put("rtxremix.blockDataQueue.maxPendingItems", "256");
        memory.put("rtxremix.blockDataQueue.maxPendingBytes", Long.toString(64L << 20));
        // ColumnPublicationOrchestrator: built pages waiting to be installed (256 MiB).
        memory.put("rtxremix.chunk.maxPendingMeshBytes", Long.toString(128L << 20));
        // TerrainAssetRetirementQueue: replaced pages awaiting retirement (256 / 512 MiB).
        memory.put("rtxremix.chunk.meshRetireSoftBytes", Long.toString(128L << 20));
        memory.put("rtxremix.chunk.meshRetireHardBytes", Long.toString(256L << 20));
        // RemixEntitySubmitter: cached entity meshes (8192 entries).
        memory.put("rtxremix.entity.meshCache.maxEntries", "4096");
        LOW_MEMORY_PROPERTIES = Collections.unmodifiableMap(memory);

        Map<PerformanceProfile, Map<String, Object>> bundles = new LinkedHashMap<>();
        bundles.put(LOW, bundle(REMIX_PRESET_LOW, DLSS_ULTRA_PERFORMANCE, 1,
                6, 0, 4, 4, 64, Boolean.FALSE));
        bundles.put(MEDIUM, bundle(REMIX_PRESET_MEDIUM, DLSS_PERFORMANCE, 1,
                8, 32, 6, 6, 96, null));
        bundles.put(HIGH, bundle(REMIX_PRESET_HIGH, DLSS_BALANCED, 2,
                12, 48, 8, 7, 128, null));
        bundles.put(ULTRA, bundle(REMIX_PRESET_ULTRA, DLSS_QUALITY, 2,
                16, 64, 0, 12, 192, null));
        BUNDLES = Collections.unmodifiableMap(bundles);
    }

    /**
     * Builds one bundle. Insertion order is apply order: the graphics preset goes first because
     * Remix derives other options from it, and the DLSS quality must land after it.
     */
    private static Map<String, Object> bundle(int graphicsPreset, int dlssQuality,
            int generatedFrames, int fullDetail, int horizon, int lightDistance,
            int entityDistance, int lightReach, Boolean proceduralClouds) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(GRAPHICS_PRESET_ID, graphicsPreset);
        values.put(DLSS_QUALITY_ID, dlssQuality);
        values.put(FRAME_GENERATION_ID, Boolean.TRUE);
        values.put(GENERATED_FRAMES_ID, generatedFrames);
        values.put(REFLEX_ID, 2);
        values.put(FULL_DETAIL_ID, fullDetail);
        values.put(FAR_LOD_ID, Boolean.TRUE);
        values.put(EXTENDED_HORIZON_ID, horizon);
        values.put(OCCLUSION_CULL_ID, Boolean.TRUE);
        values.put(LIGHT_DISTANCE_ID, lightDistance);
        values.put(ENTITY_DISTANCE_ID, entityDistance);
        values.put(LIGHT_REACH_ID, lightReach);
        if (proceduralClouds != null) {
            values.put(PROCEDURAL_CLOUDS_ID, proceduralClouds);
        }
        return Collections.unmodifiableMap(values);
    }

    /** Whether this is one of the four tiers that carry a bundle. */
    public boolean concrete() {
        return BUNDLES.containsKey(this);
    }

    /**
     * The setting values this tier applies, by setting id, in apply order. Empty for
     * {@link #AUTO} (resolve it first) and {@link #CUSTOM}.
     */
    public Map<String, Object> bundle() {
        Map<String, Object> values = BUNDLES.get(this);
        return values == null ? Map.of() : values;
    }

    /** Every id any bundle sets: the settings whose manual change makes the profile Custom. */
    public static java.util.Set<String> bundledIds() {
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        for (Map<String, Object> values : BUNDLES.values()) {
            ids.addAll(values.keySet());
        }
        return ids;
    }

    /** The profile for a persisted ordinal; out-of-range values read as {@link #AUTO}. */
    public static PerformanceProfile fromOrdinal(int ordinal) {
        PerformanceProfile[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : AUTO;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * The tier {@link #AUTO} picks for a GPU.
     *
     * <ul>
     *   <li>AMD and Intel (experimental, no DLSS or frame generation): Low.</li>
     *   <li>Less than {@link #LOW_VRAM_BYTES} of video memory, when known: Low.</li>
     *   <li>Otherwise by model, {@link #forModel}.</li>
     * </ul>
     *
     * @param gpuName     the adapter or {@code GL_RENDERER} name, may be null
     * @param memoryBytes dedicated video memory, 0 when unknown
     * @param tier        the tier Remix runs on, null when unknown (treated as NVIDIA)
     */
    public static PerformanceProfile autoFor(String gpuName, long memoryBytes, GpuSupport.Tier tier) {
        if (tier != null && tier.experimental()) {
            return LOW;
        }
        if (memoryBytes > 0 && memoryBytes < LOW_VRAM_BYTES) {
            return LOW;
        }
        return forModel(gpuName);
    }

    /**
     * The tier for a GPU name alone.
     *
     * <pre>
     * Low     RTX 20 series and RTX 2050, 3050, 3060, x050 of any series, any laptop 30 series,
     *         AMD and Intel
     * Medium  3060 Ti, 3070 (Ti), 4060 (Ti), 5050, laptop 40/50 series below x080
     *         (and below 5070 Ti), professional RTX cards (A-series, Ada, Blackwell, PRO), and
 *         any RTX name without a model number
     * High    3080, 3090 (Ti), 4070 (Super, Ti), 5060 (Ti), 5070 (Ti), laptop x080/x090, laptop 5070 Ti
     * Ultra   4080, 4090, 5080, 5090 and newer x080/x090 desktop cards
     * </pre>
     *
     * A name that is not recognised at all, as when the GPU check is skipped, is Medium.
     */
    static PerformanceProfile forModel(String gpuName) {
        if (gpuName == null || gpuName.isBlank()) {
            return MEDIUM;
        }
        GpuSupport.Tier tier = GpuSupport.tierOf(gpuName);
        if (tier != null && tier.experimental()) {
            return LOW;
        }
        String upper = gpuName.toUpperCase(Locale.ROOT);
        if (PROFESSIONAL.matcher(upper).find()) {
            // Workstation numbers (RTX A4000, RTX 2000 Ada, RTX PRO 6000) do not rank like
            // GeForce ones; video memory, checked first, is the better guide for them.
            return MEDIUM;
        }
        Matcher model = RTX_MODEL.matcher(upper);
        if (!model.find()) {
            return MEDIUM;
        }
        int number = Integer.parseInt(model.group(1));
        int series = number / 100;
        int tierClass = number % 100;
        boolean ti = model.group(2).contains("TI");
        boolean laptop = LAPTOP.matcher(upper).find();
        if (series < 30 || tierClass <= 50 && series < 50) {
            return LOW;
        }
        if (laptop) {
            if (series == 30 || tierClass <= 50) {
                return LOW;
            }
            boolean flagship = tierClass >= 80 || series >= 50 && tierClass == 70 && ti;
            return flagship ? HIGH : MEDIUM;
        }
        if (series == 30) {
            if (tierClass == 60) {
                return ti ? MEDIUM : LOW;
            }
            return tierClass == 70 ? MEDIUM : HIGH;
        }
        if (series == 40) {
            if (tierClass == 60) {
                return MEDIUM;
            }
            return tierClass == 70 ? HIGH : ULTRA;
        }
        // 50 series and newer.
        if (tierClass <= 50) {
            return MEDIUM;
        }
        return tierClass >= 80 ? ULTRA : HIGH;
    }
}
