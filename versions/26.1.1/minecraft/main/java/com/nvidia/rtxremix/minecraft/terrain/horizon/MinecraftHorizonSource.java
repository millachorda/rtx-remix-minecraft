/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.horizon;

import com.nvidia.rtxremix.minecraft.loader.LoaderCompat;
import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.core.terrain.TerrainCategory;
import com.nvidia.rtxremix.core.terrain.TerrainTexturePolicy;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonCachePolicy;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonColumn;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonLook;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonPalette;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonSource;
import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import com.nvidia.rtxremix.minecraft.terrain.FarCanopyBlocks;
import com.nvidia.rtxremix.minecraft.terrain.capture.BlockQuadEmitter;
import com.nvidia.rtxremix.minecraft.terrain.capture.DirectQuadWriter;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.ARGB;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelResource;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * The extended horizon's Minecraft 26.1.1 side for one client level: saved
 * chunks of the integrated server, read through its region storage worker
 * (read-only, never generating, never on the server thread), loaded client
 * chunks, and the top-face look of a block state.
 *
 * <p>The cache lives in {@code <world>/rtx_remix_lod/<dimension>/} in single
 * player and in {@code <game>/rtx_remix_lod/servers/<server>/<dimension>/} in
 * multiplayer, where only what the client has seen is kept.
 */
public final class MinecraftHorizonSource implements HorizonSource {
    private static final long READ_TIMEOUT_SECONDS = 10L;
    private static final int MAX_FLOOR_DEPTH = 64;
    private static final int CANOPY_MAX_DEPTH = 3;
    private static final Predicate<BlockState> TOP =
            Heightmap.Types.MOTION_BLOCKING.isOpaque();
    private static final Predicate<BlockState> FLOOR =
            Heightmap.Types.OCEAN_FLOOR.isOpaque();
    private static final float MIN_TOP_AREA = 0.2f;

    private final ClientLevel level;
    private final @Nullable ServerLevel serverLevel;
    private final @Nullable Path cacheDirectory;
    private final @Nullable Path regionDirectory;
    private final BlockTextureManager textures;
    private final Map<BlockState, String> stateNames = new ConcurrentHashMap<>();

    private MinecraftHorizonSource(ClientLevel level, @Nullable ServerLevel serverLevel,
                                   @Nullable Path cacheDirectory, @Nullable Path regionDirectory,
                                   BlockTextureManager textures) {
        this.level = level;
        this.serverLevel = serverLevel;
        this.cacheDirectory = cacheDirectory;
        this.regionDirectory = regionDirectory;
        this.textures = textures;
    }

    /** A source for the client's current level; render thread. */
    public static MinecraftHorizonSource create(ClientLevel level, BlockTextureManager textures) {
        Minecraft client = Minecraft.getInstance();
        ResourceKey<Level> dimension = level.dimension();
        String dimensionFolder = sanitize(dimension.identifier().toString());
        var server = client.getSingleplayerServer();
        if (server != null) {
            ServerLevel serverLevel = server.getLevel(dimension);
            Path root = server.getWorldPath(LevelResource.ROOT);
            Path regions = DimensionType.getStorageFolder(dimension, root).resolve("region");
            return new MinecraftHorizonSource(level, serverLevel,
                    root.resolve("rtx_remix_lod").resolve(dimensionFolder), regions, textures);
        }
        ServerData data = client.getCurrentServer();
        Path cache = null;
        if (data != null) {
            cache = client.gameDirectory.toPath().resolve("rtx_remix_lod").resolve("servers")
                    .resolve(sanitize(data.ip)).resolve(dimensionFolder);
        }
        return new MinecraftHorizonSource(level, null, cache, null, textures);
    }

    public ClientLevel level() {
        return level;
    }

    private static String sanitize(String name) {
        return name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }

    @Override
    public Path cacheDirectory() {
        return cacheDirectory;
    }

    @Override
    public boolean canReadStorage() {
        return serverLevel != null;
    }

    @Override
    public long storageStamp(int cx, int cz) {
        if (regionDirectory == null) return HorizonCachePolicy.UNKNOWN;
        Path region = regionDirectory.resolve("r." + (cx >> 5) + "." + (cz >> 5) + ".mca");
        try {
            return Files.getLastModifiedTime(region).toMillis();
        } catch (Exception absent) {
            return HorizonCachePolicy.UNKNOWN;
        }
    }

    @Override
    public HorizonColumn readStorage(int cx, int cz, HorizonPalette states, HorizonPalette biomes)
            throws Exception {
        ServerLevel server = serverLevel;
        if (server == null) return null;
        long stamp = storageStamp(cx, cz);
        Optional<CompoundTag> tag = server.getChunkSource().chunkMap.read(new ChunkPos(cx, cz))
                .get(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (tag.isEmpty()) return null;
        CompoundTag chunk = tag.get();
        int current = SharedConstants.getCurrentVersion().dataVersion().version();
        // Older chunks would need the server's data fixers; they show once visited.
        if (NbtUtils.getDataVersion(chunk, -1) != current) return null;
        SerializableChunkData data = SerializableChunkData.parse(
                server, server.palettedContainerFactory(), chunk);
        if (data == null || !data.chunkStatus().isOrAfter(ChunkStatus.FEATURES)) return null;
        int minSection = server.getMinSectionY();
        LevelChunkSection[] sections = new LevelChunkSection[server.getSectionsCount()];
        for (SerializableChunkData.SectionData section : data.sectionData()) {
            int index = section.y() - minSection;
            if (index >= 0 && index < sections.length) sections[index] = section.chunkSection();
        }
        HorizonColumn column = sample(cx, cz, sections, minSection, states, biomes);
        column.stamp = stamp;
        return column;
    }

    @Override
    public HorizonColumn sampleLoaded(int cx, int cz, HorizonPalette states, HorizonPalette biomes) {
        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, false);
        if (chunk == null) return null;
        HorizonColumn column = sample(cx, cz, chunk.getSections(), level.getMinSectionY(),
                states, biomes);
        column.stamp = System.currentTimeMillis();
        return column;
    }

    /**
     * Ground top, the block under it, bed under water, biome, and canopy of
     * every block column, scanning each one down from the highest non-empty
     * section. Canopy blocks ({@link FarCanopyBlocks}) above the ground are not
     * the ground: the first of them is the canopy top, and the canopy bottom is
     * the base of the canopy run it starts, at most
     * {@value #CANOPY_MAX_DEPTH} blocks down.
     */
    private HorizonColumn sample(int cx, int cz, LevelChunkSection[] sections, int minSection,
                                 HorizonPalette states, HorizonPalette biomes) {
        HorizonColumn column = new HorizonColumn(cx, cz);
        int topSection = sections.length - 1;
        while (topSection >= 0 && (sections[topSection] == null || sections[topSection].hasOnlyAir())) {
            topSection--;
        }
        if (topSection < 0) return column;
        int startY = ((minSection + topSection) << 4) + 15;
        int minY = minSection << 4;
        for (int cell = 0; cell < HorizonColumn.CELLS; cell++) {
            int x = cell & 15;
            int z = cell >> 4;
            int canopyTop = HorizonColumn.NO_SURFACE;
            int canopyBottom = HorizonColumn.NO_SURFACE;
            boolean canopyRun = false;
            for (int y = startY; y >= minY; y--) {
                LevelChunkSection section = sections[(y >> 4) - minSection];
                if (section == null || section.hasOnlyAir()) {
                    y &= ~15; // skip the rest of this section
                    canopyRun = false;
                    continue;
                }
                BlockState state = section.getBlockState(x, y & 15, z);
                if (!TOP.test(state)) {
                    canopyRun = false;
                    continue;
                }
                if (FarCanopyBlocks.isCanopy(state)) {
                    if (canopyTop == HorizonColumn.NO_SURFACE) {
                        canopyTop = y + 1;
                        canopyBottom = y;
                        canopyRun = true;
                        column.canopyState[cell] = (short) states.id(stateName(state));
                    } else if (canopyRun && y >= canopyTop - CANOPY_MAX_DEPTH) {
                        canopyBottom = y;
                    }
                    continue;
                }
                boolean water = isWaterTop(state);
                BlockState shown = water ? Blocks.WATER.defaultBlockState() : state;
                column.topHeight[cell] = HorizonColumn.clampHeight(y + 1);
                column.topState[cell] = (short) states.id(stateName(shown));
                column.biome[cell] = (short) biomes.id(biomeName(section.getNoiseBiome(x >> 2, (y & 15) >> 2, z >> 2)));
                if (water) {
                    findFloor(column, cell, sections, minSection, y - 1, states);
                } else {
                    findUnder(column, cell, sections, minSection, y - 1, states);
                }
                if (canopyTop != HorizonColumn.NO_SURFACE) {
                    column.canopyHeight[cell] = HorizonColumn.clampHeight(canopyTop);
                    column.canopyBottom[cell] = HorizonColumn.clampHeight(Math.max(canopyBottom, y + 1));
                }
                break;
            }
            if (column.topHeight[cell] == HorizonColumn.NO_SURFACE && canopyTop != HorizonColumn.NO_SURFACE) {
                // Canopy over the void: draw it as the ground, as before canopy was told apart.
                column.topHeight[cell] = HorizonColumn.clampHeight(canopyTop);
                column.topState[cell] = column.canopyState[cell];
                column.canopyState[cell] = 0;
            }
        }
        return column;
    }

    /** The first ground block under a land top, for the deep part of its skirts. */
    private void findUnder(HorizonColumn column, int cell, LevelChunkSection[] sections,
                           int minSection, int startY, HorizonPalette states) {
        int x = cell & 15;
        int z = cell >> 4;
        for (int y = startY; y > startY - MAX_FLOOR_DEPTH; y--) {
            int index = (y >> 4) - minSection;
            if (index < 0) return;
            LevelChunkSection section = sections[index];
            if (section == null) continue;
            BlockState state = section.getBlockState(x, y & 15, z);
            if (FLOOR.test(state) && !FarCanopyBlocks.isCanopy(state)) {
                column.subState[cell] = (short) states.id(stateName(state));
                return;
            }
        }
    }

    private void findFloor(HorizonColumn column, int cell, LevelChunkSection[] sections,
                           int minSection, int startY, HorizonPalette states) {
        int x = cell & 15;
        int z = cell >> 4;
        for (int y = startY; y > startY - MAX_FLOOR_DEPTH; y--) {
            int index = (y >> 4) - minSection;
            if (index < 0) return;
            LevelChunkSection section = sections[index];
            if (section == null) continue;
            BlockState state = section.getBlockState(x, y & 15, z);
            if (FLOOR.test(state)) {
                column.floorHeight[cell] = HorizonColumn.clampHeight(y + 1);
                column.floorState[cell] = (short) states.id(stateName(state));
                return;
            }
        }
    }

    private static boolean isWaterTop(BlockState state) {
        FluidState fluid = state.getFluidState();
        return !fluid.isEmpty() && fluid.is(FluidTags.WATER) && !state.isSolidRender();
    }

    private String stateName(BlockState state) {
        return stateNames.computeIfAbsent(state, BlockStateParser::serialize);
    }

    private static String biomeName(Holder<Biome> biome) {
        return biome.unwrapKey().map(key -> key.identifier().toString()).orElse("minecraft:plains");
    }

    // --- looks (mesh thread) ---

    @Override
    public HorizonLook look(String stateName, String biomeName) {
        return look(stateName, biomeName, Direction.UP);
    }

    @Override
    public HorizonLook sideLook(String stateName, String biomeName) {
        return look(stateName, biomeName, Direction.NORTH);
    }

    private HorizonLook look(String stateName, String biomeName, Direction face) {
        BlockState state = parseState(stateName);
        Holder<Biome> biome = parseBiome(biomeName);
        TintGetter getter = new TintGetter(state, biome, level);
        try {
            if (isWaterTop(state) || state.is(Blocks.WATER)) return waterLook(state, getter);
            HorizonLook look = modelLook(state, getter, face);
            if (look != null) return look;
        } catch (RuntimeException unresolvable) {
            // Fall through to the particle sprite.
        }
        return particleLook(state);
    }

    private BlockState parseState(String name) {
        if (name != null) {
            try {
                return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, name, false).blockState();
            } catch (Exception unknown) {
                // A block this game no longer has.
            }
        }
        return Blocks.STONE.defaultBlockState();
    }

    private Holder<Biome> parseBiome(String name) {
        var registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
        if (name != null) {
            Identifier id = Identifier.tryParse(name);
            if (id != null) {
                var holder = registry.get(ResourceKey.create(Registries.BIOME, id));
                if (holder.isPresent()) return holder.get();
            }
        }
        return registry.getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS);
    }

    private static HorizonLook waterLook(BlockState state, TintGetter getter) {
        FluidState fluid = Blocks.WATER.defaultBlockState().getFluidState();
        int color = MinecraftTerrainHooks.fluidColor(getter, BlockPos.ZERO, fluid, -1);
        float span = 1f / BlockTextureManager.getWaterTileSize();
        return new HorizonLook("water", TerrainCategory.TRANSLUCENT, 0xFF000000 | (color & 0xFFFFFF),
                HardcodedVertex.packHalf2x16(0, 0), HardcodedVertex.packHalf2x16(1, 1),
                0f, 0f, span, span);
    }

    /**
     * The look of the block's face toward {@code face}: for {@link Direction#UP}
     * the highest top face, for a side the largest face, the first on a tie, so
     * a grass block's base side wins over its tinted overlay.
     */
    private HorizonLook modelLook(BlockState state, TintGetter getter, Direction face) {
        boolean up = face == Direction.UP;
        Minecraft client = Minecraft.getInstance();
        BlockStateModel model = client.getModelManager().getBlockStateModelSet().get(state);
        List<BlockStateModelPart> parts = new ArrayList<>();
        MinecraftTerrainHooks.collectBlockParts(model, getter, BlockPos.ZERO, state,
                RandomSource.create(42L), parts);
        BakedQuad best = null;
        float bestScore = -Float.MAX_VALUE;
        for (BlockStateModelPart part : parts) {
            for (int pass = 0; pass < 2; pass++) {
                for (BakedQuad quad : part.getQuads(pass == 0 ? face : null)) {
                    if (quad.direction() != face) continue;
                    float minX = 1, maxX = 0, minZ = 1, maxZ = 0, y = 0;
                    float minY = 1, maxY = 0;
                    for (int v = 0; v < 4; v++) {
                        Vector3fc p = quad.position(v);
                        minX = Math.min(minX, p.x());
                        maxX = Math.max(maxX, p.x());
                        minY = Math.min(minY, p.y());
                        maxY = Math.max(maxY, p.y());
                        minZ = Math.min(minZ, p.z());
                        maxZ = Math.max(maxZ, p.z());
                        y += p.y();
                    }
                    float area = up ? (maxX - minX) * (maxZ - minZ) : (maxX - minX) * (maxY - minY);
                    if (area < MIN_TOP_AREA) continue;
                    float score = up ? y : area;
                    if (score > bestScore) {
                        bestScore = score;
                        best = quad;
                    }
                }
            }
        }
        if (best == null) return null;

        // Horizontal extent along U and, for a top, Z or, for a side, Y along V.
        float minX = 1, maxX = 0, minZ = 1, maxZ = 0;
        float minU = Float.MAX_VALUE, maxU = -Float.MAX_VALUE;
        float minV = Float.MAX_VALUE, maxV = -Float.MAX_VALUE;
        for (int v = 0; v < 4; v++) {
            Vector3fc p = best.position(v);
            long uv = best.packedUV(v);
            minX = Math.min(minX, p.x());
            maxX = Math.max(maxX, p.x());
            minZ = Math.min(minZ, up ? p.z() : p.y());
            maxZ = Math.max(maxZ, up ? p.z() : p.y());
            minU = Math.min(minU, UVPair.unpackU(uv));
            maxU = Math.max(maxU, UVPair.unpackU(uv));
            minV = Math.min(minV, UVPair.unpackV(uv));
            maxV = Math.max(maxV, UVPair.unpackV(uv));
        }
        BakedQuad.MaterialInfo material = best.materialInfo();
        TextureAtlasSprite sprite = material.sprite();
        boolean cutoutLeaves = client.options.cutoutLeaves().get();
        String layer;
        if (ModelBlockRenderer.forceOpaque(cutoutLeaves, state)) {
            layer = "solid";
        } else if (state.is(Blocks.GLASS) || state.is(Blocks.GLASS_PANE)) {
            layer = "glass";
        } else {
            layer = BlockQuadEmitter.classifyRenderLayer(material.layer());
        }
        TerrainTexturePolicy.SpriteFacts facts = sprite != null
                ? textures.sprite(sprite.contents().name()) : null;
        int category = DirectQuadWriter.blockQuadCategory(layer, facts);
        String bucket = DirectQuadWriter.blockQuadBucket(layer, category, facts, textures);
        int color = LoaderCompat.quadColor(best, 0);
        int tintIndex = material.tintIndex();
        if (tintIndex >= 0) {
            color = ARGB.multiply(color, 0xFF000000 | (tint(state, getter, tintIndex) & 0x00FFFFFF));
        }
        float spanU = (maxU - minU) / Math.max(1e-3f, maxX - minX);
        float spanV = (maxV - minV) / Math.max(1e-3f, maxZ - minZ);
        int boundsMin = sprite != null
                ? HardcodedVertex.packHalf2x16(sprite.getU0(), sprite.getV0())
                : HardcodedVertex.packHalf2x16(0, 0);
        int boundsMax = sprite != null
                ? HardcodedVertex.packHalf2x16(sprite.getU1(), sprite.getV1())
                : HardcodedVertex.packHalf2x16(1, 1);
        return new HorizonLook(bucket, category, color, boundsMin, boundsMax,
                minU, minV, spanU, spanV);
    }

    private static int tint(BlockState state, TintGetter getter, int index) {
        List<BlockTintSource> sources = Minecraft.getInstance().getBlockColors().getTintSources(state);
        if (!sources.isEmpty()) {
            if (index >= sources.size() || sources.get(index) == null) return -1;
            return sources.get(index).colorInWorld(state, getter, BlockPos.ZERO);
        }
        it.unimi.dsi.fastutil.ints.IntArrayList dynamic = new it.unimi.dsi.fastutil.ints.IntArrayList();
        MinecraftTerrainHooks.collectDynamicTintValues(state, getter, BlockPos.ZERO, dynamic);
        return index < dynamic.size() ? dynamic.getInt(index) : -1;
    }

    /** Fallback: the block's particle sprite, opaque and untinted. */
    private HorizonLook particleLook(BlockState state) {
        TextureAtlasSprite sprite = Minecraft.getInstance().getModelManager()
                .getBlockStateModelSet().get(state).particleMaterial().sprite();
        TerrainTexturePolicy.SpriteFacts facts = textures.sprite(sprite.contents().name());
        int category = DirectQuadWriter.blockQuadCategory("solid", facts);
        return new HorizonLook(DirectQuadWriter.blockQuadBucket("solid", category, facts, textures),
                category, 0xFFFFFFFF,
                HardcodedVertex.packHalf2x16(sprite.getU0(), sprite.getV0()),
                HardcodedVertex.packHalf2x16(sprite.getU1(), sprite.getV1()),
                sprite.getU0(), sprite.getV0(),
                sprite.getU1() - sprite.getU0(), sprite.getV1() - sprite.getV0());
    }

    /** One block in one biome, enough for tint sources to resolve biome colours. */
    private static final class TintGetter implements BlockAndTintGetter {
        private final BlockState state;
        private final Holder<Biome> biome;
        private final ClientLevel level;

        TintGetter(BlockState state, Holder<Biome> biome, ClientLevel level) {
            this.state = state;
            this.biome = biome;
            this.level = level;
        }

        @Override
        public CardinalLighting cardinalLighting() {
            return CardinalLighting.DEFAULT;
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return LevelLightEngine.EMPTY;
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            return resolver.getColor(biome.value(), pos.getX(), pos.getZ());
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return pos.equals(BlockPos.ZERO) ? state : Blocks.AIR.defaultBlockState();
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return level.getHeight();
        }

        @Override
        public int getMinY() {
            return level.getMinY();
        }
    }
}
