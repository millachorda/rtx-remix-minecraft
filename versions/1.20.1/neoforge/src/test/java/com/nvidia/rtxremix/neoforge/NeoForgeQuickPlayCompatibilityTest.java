/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NeoForgeQuickPlayCompatibilityTest {
    private static final class OneStaticManager {
        private static Object manager;
        private Object instanceManager;
    }

    private static final class AmbiguousManagers {
        private static Object first;
        private static Object second;
    }

    @Test
    void findsOneStaticFieldByTypeWithoutDependingOnItsName() {
        assertNotNull(NeoForgeQuickPlayCompatibility.findStaticField(
                OneStaticManager.class.getName(), Object.class));
    }

    @Test
    void rejectsAnAmbiguousInternalStructure() {
        assertNull(NeoForgeQuickPlayCompatibility.findStaticField(
                AmbiguousManagers.class.getName(), Object.class));
    }

    @Test
    void existingManagerDoesNoWork() {
        Object existing = new Object();
        AtomicInteger loads = new AtomicInteger();
        AtomicInteger publications = new AtomicInteger();

        NeoForgeQuickPlayCompatibility.initializeIfMissing(
                existing,
                () -> {
                    loads.incrementAndGet();
                    return new Object();
                },
                ignored -> publications.incrementAndGet());

        assertEquals(0, loads.get());
        assertEquals(0, publications.get());
    }

    @Test
    void missingManagerIsLoadedBeforePublication() {
        Object loaded = new Object();
        AtomicReference<Object> published = new AtomicReference<>();

        NeoForgeQuickPlayCompatibility.initializeIfMissing(
                null, () -> loaded, published::set);

        assertSame(loaded, published.get());
    }

    @Test
    void failedReloadIsNeverPublished() {
        AtomicInteger publications = new AtomicInteger();

        assertThrows(
                IllegalStateException.class,
                () -> NeoForgeQuickPlayCompatibility.initializeIfMissing(
                        null,
                        () -> {
                            throw new IllegalStateException("reload failed");
                        },
                        ignored -> publications.incrementAndGet()));
        assertEquals(0, publications.get());
    }
}
