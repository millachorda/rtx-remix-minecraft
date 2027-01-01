/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.ErrorCode;
import com.nvidia.rtxremix.minecraft.RenderOrigin;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.minecraft.asset.RemixInstance;
import com.nvidia.rtxremix.minecraft.asset.RemixMesh;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshSurface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class FarTerrainZoneTest {
    private static final RenderOrigin ORIGIN = new RenderOrigin((x, y, z) -> ErrorCode.SUCCESS);


    @Test
    void radiusClampsToItsRangeAndTheRenderDistance() {
        assertEquals(12, FarTerrainZone.effectiveFullDetailChunks(12, 32));
        assertEquals(8, FarTerrainZone.effectiveFullDetailChunks(12, 8));
        assertEquals(4, FarTerrainZone.effectiveFullDetailChunks(1, 32));
        assertEquals(32, FarTerrainZone.effectiveFullDetailChunks(99, 32));
        assertFalse(FarTerrainZone.hasFarZone(true, 12, 12), "No far zone inside the render distance");
        assertTrue(FarTerrainZone.hasFarZone(true, 12, 32));
        assertFalse(FarTerrainZone.hasFarZone(false, 12, 32));
    }

    @Test
    void switchingHasOneChunkOfHysteresis() {
        // Full detail stays until a column is two chunks past a radius of 12.
        assertFalse(FarTerrainZone.wantsFarMesh(false, 12, 12));
        assertFalse(FarTerrainZone.wantsFarMesh(false, 13, 12));
        assertTrue(FarTerrainZone.wantsFarMesh(false, 14, 12));
        // The far mesh stays until the column is back inside the radius.
        assertTrue(FarTerrainZone.wantsFarMesh(true, 13, 12));
        assertFalse(FarTerrainZone.wantsFarMesh(true, 12, 12));
        assertTrue(FarTerrainZone.startsFar(13, 12));
        assertFalse(FarTerrainZone.startsFar(12, 12));
    }

    @Test
    void columnSwapsOnlyToAnInstalledRepresentation() throws Exception {
        ColumnPublicationOrchestrator manager = new ColumnPublicationOrchestrator(new TerrainState(128), ORIGIN);
        try {
            Object state = invoke(manager, "markDirty",
                    new Class<?>[]{int.class, int.class, int.class, boolean.class},
                    20, 0, 1, false);
            set(manager, "farZoneActive", true);
            Object full = page(false);
            pages(state, "activePages").add(full);
            set(state, "hasPublishedState", true);
            set(state, "wantsLod", true);

            update(manager, state);
            assertFalse(bool(state, "showLod"), "No far mesh yet: full detail stays");
            assertFalse(bool(full, "hidden"));

            Object far = page(true);
            set(far, "hidden", true);
            pages(state, "lodPages").add(far);
            set(state, "lodPublished", true);
            set(state, "lodDirty", false);
            update(manager, state);
            assertTrue(bool(state, "showLod"));
            assertFalse(bool(far, "hidden"));
            assertTrue(pages(state, "activePages").isEmpty(), "Far columns drop their full pages");
            assertTrue(bool(state, "fullRetired"));

            set(state, "wantsLod", false);
            update(manager, state);
            assertTrue(bool(state, "showLod"), "Never neither: the far mesh stays until full detail is rebuilt");

            Object rebuilt = page(false);
            set(rebuilt, "hidden", true);
            pages(state, "activePages").add(rebuilt);
            set(state, "fullRetired", false);
            update(manager, state);
            assertFalse(bool(state, "showLod"));
            assertFalse(bool(rebuilt, "hidden"));
            assertTrue(bool(far, "hidden"));
        } finally {
            manager.destroy();
        }
    }

    @Test
    void culledBandsHideOnlyTheirFullDetailPages() throws Exception {
        ColumnPublicationOrchestrator manager = new ColumnPublicationOrchestrator(new TerrainState(128), ORIGIN);
        try {
            Object state = invoke(manager, "markDirty",
                    new Class<?>[]{int.class, int.class, int.class, boolean.class},
                    2, 3, 1, false);
            Object deep = page(false, 0);
            Object surface = page(false, 2);
            pages(state, "activePages").add(deep);
            pages(state, "activePages").add(surface);
            manager.setBandCulling((cx, cz, band) -> band == 0);

            manager.refreshColumnVisibility(2, 3, null);

            assertTrue(bool(deep, "hidden"));
            assertFalse(bool(surface, "hidden"));

            manager.setBandCulling(ColumnPublicationOrchestrator.BandCulling.NONE);
            manager.refreshColumnVisibility(2, 3, null);
            assertFalse(bool(deep, "hidden"));
        } finally {
            manager.destroy();
        }
    }

    private static void update(ColumnPublicationOrchestrator manager, Object state) throws Exception {
        invoke(manager, "updateRepresentation",
                new Class<?>[]{nested("ColumnRenderState"), RemixAPI.class}, state, null);
    }

    private static Object page(boolean lod) throws Exception {
        return page(lod, BlockMeshBuilder.NO_BAND);
    }

    private static Object page(boolean lod, int band) throws Exception {
        Constructor<?> constructor = nested("InstalledMeshPage").getDeclaredConstructor(
                RemixInstance.class, int.class, int.class, int.class, boolean.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(
                new RemixInstance(new RemixMesh(new RemixMeshSurface[0])), 0, 0, band, lod, WindSway.STILL);
    }

    private static Class<?> nested(String name) {
        return Arrays.stream(ColumnPublicationOrchestrator.class.getDeclaredClasses())
                .filter(type -> type.getSimpleName().equals(name)).findFirst().orElseThrow();
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args)
            throws Exception {
        Method method = target.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(target, args);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> pages(Object state, String name) throws Exception {
        return (List<Object>) field(state, name).get(state);
    }

    private static boolean bool(Object target, String name) throws Exception {
        return field(target, name).getBoolean(target);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        field(target, name).set(target, value);
    }

    private static Field field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
