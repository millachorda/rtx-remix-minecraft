/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.phys.AABB;

/** Reads this Minecraft version's loaded chunks and baked block models for the software renderer. */
public final class MinecraftSectionSource implements SectionSource {
    /** A section's blocks, null for only air, and its light. */
    private record Copy(PalettedContainer<BlockState> states, Light sky, Light block) {
    }

    /** One kind of light in a section; {@code levels} is null when it is the same everywhere. */
    private record Light(DataLayer levels, int even) {
        int at(int index) {
            return levels == null ? even : levels.get(index & 15, index >> 4 & 15, index >> 8);
        }
    }

    private static Light light(ClientLevel level, LightLayer layer, SectionPos at) {
        LayerLightEventListener engine = level.getLightEngine().getLayerListener(layer);
        DataLayer levels = engine.getDataLayerData(at);
        return new Light(levels == null || levels.isEmpty() ? null : levels.copy(), engine.getLightValue(at.center()));
    }

    /** Direction of each face in {@link MaterialTable.Description} order. */
    private static final Direction[] FACES = {
        Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH};

    @Override
    public Object copy(int sectionX, int sectionY, int sectionZ) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        LevelChunk chunk = level.getChunkSource().getChunk(sectionX, sectionZ, ChunkStatus.FULL, false);
        int index = level.getSectionIndexFromSectionY(sectionY);
        if (chunk == null || index < 0 || index >= chunk.getSections().length) {
            return null;
        }
        LevelChunkSection section = chunk.getSections()[index];
        SectionPos at = SectionPos.of(sectionX, sectionY, sectionZ);
        return new Copy(section == null || section.hasOnlyAir() ? null : section.getStates().copy(),
                light(level, LightLayer.SKY, at), light(level, LightLayer.BLOCK, at));
    }

    @Override
    public void read(Object copy, int[] ids, byte[] light, MaterialTable table) {
        Copy section = (Copy) copy;
        for (int i = 0; i < Voxels.VOLUME; i++) {
            light[i] = (byte) (section.sky.at(i) | section.block.at(i) << 4);
        }
        PalettedContainer<BlockState> states = section.states;
        if (states == null) {
            return;
        }
        BlockState previous = null;
        int id = 0;
        for (int i = 0; i < Voxels.VOLUME; i++) {
            BlockState state = states.get(i & 15, i >> 4 & 15, i >> 8);
            if (state != previous) {
                previous = state;
                id = table.of(state, () -> state.isAir() ? null : describe(state));
            }
            ids[i] = id;
        }
    }

    private static MaterialTable.Description describe(BlockState state) {
        MaterialTable.Description description = new MaterialTable.Description();
        try {
            fill(description, state);
        } catch (RuntimeException e) {
            // A mod's block may need a world to answer; it stays visible and only stops no light.
            description.kind = Voxels.OPEN;
        }
        return description;
    }

    private static void fill(MaterialTable.Description description, BlockState state) {
        description.emission = state.getLightEmission();
        description.lightColor = MaterialTable.lightColorOf(
                BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath());
        boolean water = state.getFluidState().is(FluidTags.WATER);
        boolean lava = state.getFluidState().is(FluidTags.LAVA);
        List<AABB> shapes = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs();
        double[] boxes = new double[shapes.size() * 6];
        for (int i = 0; i < shapes.size(); i++) {
            AABB box = shapes.get(i);
            double[] values = {box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ};
            System.arraycopy(values, 0, boxes, i * 6, 6);
        }
        Minecraft client = Minecraft.getInstance();
        MaterialTable.Layer layer = MaterialTable.Layer.OPAQUE;
        if (!state.getFluidState().isEmpty() && shapes.isEmpty()) {
            FluidModel fluid = client.getModelManager().getFluidStateModelSet().get(state.getFluidState());
            BlockTintSource tint = fluid.tintSource();
            if (tint != null) {
                description.tint = tint.color(state);
                description.tintedFaces = 63;
            }
            for (int face = 0; face < 6; face++) {
                sprite(description, face, fluid.stillMaterial().sprite());
            }
        } else {
            BlockStateModel model = client.getModelManager().getBlockStateModelSet().get(state);
            List<BlockStateModelPart> parts = new ArrayList<>();
            model.collectParts(RandomSource.create(42L), parts);
            for (int face = 0; face < 6; face++) {
                sprite(description, face, model.particleMaterial().sprite());
                BakedQuad quad = quadOf(parts, FACES[face]);
                if (quad == null) {
                    continue;
                }
                BakedQuad.MaterialInfo look = quad.materialInfo();
                sprite(description, face, look.sprite());
                if (look.layer() == ChunkSectionLayer.TRANSLUCENT) {
                    layer = MaterialTable.Layer.TRANSLUCENT;
                } else if (look.layer() == ChunkSectionLayer.CUTOUT && layer == MaterialTable.Layer.OPAQUE) {
                    layer = MaterialTable.Layer.CUTOUT;
                }
                BlockTintSource tint = look.isTinted()
                        ? client.getBlockColors().getTintSource(state, look.tintIndex()) : null;
                if (tint != null) {
                    description.tint = tint.color(state);
                    description.tintedFaces |= 1 << face;
                }
            }
        }
        MaterialTable.classify(description, boxes, state.getRenderShape() != RenderShape.INVISIBLE, layer,
                state.getBlock() instanceof IronBarsBlock, water, lava);
    }

    /** The first quad facing a direction: the base texture, under any overlay. */
    private static BakedQuad quadOf(List<BlockStateModelPart> parts, Direction face) {
        for (BlockStateModelPart part : parts) {
            List<BakedQuad> culled = part.getQuads(face);
            if (!culled.isEmpty()) {
                return culled.get(0);
            }
            for (BakedQuad quad : part.getQuads(null)) {
                if (quad.direction() == face) {
                    return quad;
                }
            }
        }
        return null;
    }

    private static void sprite(MaterialTable.Description description, int face, TextureAtlasSprite sprite) {
        description.sprite(face, sprite.getU0(), sprite.getV0(), sprite.getU1(), sprite.getV1());
    }
}
