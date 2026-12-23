/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CompileTaskRegionClaimTest {

    @Test
    void aCancelBeforeTheRunClaimsTheRegionAndBlocksTheRun() {
        CompileTaskRegionClaim claim = new CompileTaskRegionClaim();
        assertTrue(claim.tryClaimUnrun());
        assertFalse(claim.tryClaimUnrun(), "a second cancel must not release again");
        assertFalse(claim.tryBeginRun(), "a dropped task must not read its released region");
        assertEquals(CompileTaskRegionClaim.RELEASED, claim.state());
    }

    @Test
    void aCancelDuringOrAfterTheRunLeavesTheRegionToTheWorker() {
        CompileTaskRegionClaim claim = new CompileTaskRegionClaim();
        assertTrue(claim.tryBeginRun());
        assertFalse(claim.tryClaimUnrun());
        assertEquals(CompileTaskRegionClaim.RUNNING, claim.state());
    }

    @Test
    void exactlyOneSideWinsARace() throws InterruptedException {
        for (int i = 0; i < 2_000; i++) {
            CompileTaskRegionClaim claim = new CompileTaskRegionClaim();
            AtomicInteger owners = new AtomicInteger();
            CountDownLatch start = new CountDownLatch(1);
            Thread worker = new Thread(() -> {
                await(start);
                if (claim.tryBeginRun()) {
                    owners.incrementAndGet();
                }
            });
            Thread canceller = new Thread(() -> {
                await(start);
                if (claim.tryClaimUnrun()) {
                    owners.incrementAndGet();
                }
            });
            worker.start();
            canceller.start();
            start.countDown();
            worker.join();
            canceller.join();
            assertEquals(1, owners.get());
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
