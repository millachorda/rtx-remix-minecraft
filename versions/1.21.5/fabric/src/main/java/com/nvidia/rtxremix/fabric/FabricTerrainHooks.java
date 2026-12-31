/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

import net.minecraft.util.random.Weighted;
import net.minecraft.client.resources.model.WeightedVariants;
import net.minecraft.client.renderer.block.model.multipart.MultiPartModel;
import net.minecraft.client.renderer.block.model.SingleVariant;
import net.minecraft.client.renderer.block.model.SimpleModelWrapper;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.fabricmc.fabric.api.renderer.v1.model.MeshBakedGeometry;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBlockStateModel;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBlockModelPart;
import java.lang.reflect.Method;
import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBlockData;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Fabric Renderer API adaptation for the canonical terrain emitter. */
public final class FabricTerrainHooks implements MinecraftTerrainHooks.Hooks {
    private static final ThreadLocal<FabricRenderContext> CONTEXT =
            ThreadLocal.withInitial(FabricRenderContext::new);

    /** Whether a model or part class draws through its own {@code emitQuads}. */
    private static final ClassValue<Boolean> OVERRIDES_EMIT_QUADS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Method method : type.getMethods()) {
                if (method.getName().equals("emitQuads")
                        && method.getDeclaringClass() != FabricBlockStateModel.class
                        && method.getDeclaringClass() != FabricBlockModelPart.class) {
                    return true;
                }
            }
            return false;
        }
    };

    /**
     * Whether any part of the model needs Fabric's emitter. Vanilla's own containers are
     * looked into, because Fabric overrides {@code emitQuads} on them only to forward it to
     * their children.
     */
    @Override
    public boolean isCustomBlockModel(BlockStateModel model) {
        Class<?> type = model.getClass();
        if (type == SingleVariant.class) {
            return isCustomPart(((SingleVariant) model).model);
        }
        if (type == WeightedVariants.class) {
            List<Weighted<BlockStateModel>> variants = ((WeightedVariants) model).list.unwrap();
            for (int i = 0, n = variants.size(); i < n; i++) {
                if (isCustomBlockModel(variants.get(i).value())) {
                    return true;
                }
            }
            return false;
        }
        if (type == MultiPartModel.class) {
            List<MultiPartModel.Selector<BlockStateModel>> selectors =
                    ((MultiPartModel) model).shared.selectors;
            for (int i = 0, n = selectors.size(); i < n; i++) {
                if (isCustomBlockModel(selectors.get(i).model())) {
                    return true;
                }
            }
            return false;
        }
        return OVERRIDES_EMIT_QUADS.get(type);
    }

    private static boolean isCustomPart(BlockModelPart part) {
        return part instanceof SimpleModelWrapper wrapper
                ? wrapper.quads() instanceof MeshBakedGeometry
                : OVERRIDES_EMIT_QUADS.get(part.getClass());
    }

    @Override
    public List<SectionBlockData.BlockQuad> emitCustomBlock(
            BlockStateModel model,
            BlockAndTintGetter world,
            BlockState state,
            BlockPos pos,
            Supplier<RandomSource> random,
            Predicate<Direction> cullTest) {
        FabricRenderContext context = CONTEXT.get();
        context.prepare(cullTest);
        model.emitQuads(context.getEmitter(), world, pos, state, random.get(), context::isFaceCulled);
        return context.harvest();
    }

    @Override
    public boolean fluidVisuals(
            BlockAndTintGetter world,
            BlockPos pos,
            FluidState state,
            boolean resolveColor,
            MinecraftTerrainHooks.FluidVisuals output) {
        FluidRenderHandler handler =
                FluidRenderHandlerRegistry.INSTANCE.get(state.getType());
        if (handler == null) {
            return false;
        }
        var sprites = handler.getFluidSprites(world, pos, state);
        if (sprites == null || sprites.length < 2) {
            return false;
        }
        output.set(
                sprites[0],
                sprites[1],
                resolveColor ? handler.getFluidColor(world, pos, state) : 0);
        return true;
    }

    @Override
    public int fluidColor(BlockAndTintGetter world, BlockPos pos, FluidState state) {
        FluidRenderHandler handler =
                FluidRenderHandlerRegistry.INSTANCE.get(state.getType());
        return handler != null ? handler.getFluidColor(world, pos, state) : 0x3F76E4;
    }
}
