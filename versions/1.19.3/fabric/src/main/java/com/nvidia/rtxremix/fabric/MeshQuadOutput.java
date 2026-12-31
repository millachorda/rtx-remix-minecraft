/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;

import java.util.function.Consumer;

/** Copies meshes through the public quad API without allocating a consumer per mesh. */
public final class MeshQuadOutput implements Consumer<QuadView> {
    private static final ThreadLocal<MeshQuadOutput> LOCAL = ThreadLocal.withInitial(MeshQuadOutput::new);

    private QuadEmitter emitter;

    private MeshQuadOutput() {}

    /**
     * Copies and emits each quad without retaining the mesh, its quads, or the emitter.
     *
     * @param mesh mesh to read on the calling thread
     * @param emitter destination whose {@link QuadEmitter#emit()} resets its quad state
     */
    public static void output(Mesh mesh, QuadEmitter emitter) {
        MeshQuadOutput output = LOCAL.get();
        QuadEmitter previous = output.emitter;
        output.emitter = emitter;
        try {
            mesh.forEach(output);
        } finally {
            // A transform can output another mesh into a different context on this thread.
            output.emitter = previous;
        }
    }

    @Override
    public void accept(QuadView quad) {
        if (emitter instanceof FabricRenderContext.CapturingQuadEmitter) {
            copy(quad, emitter);
        } else {
            quad.copyTo(emitter);
        }
        emitter.emit();
    }

    // shortcut: copies sprite layer 0 only; the capture takes one texture per quad.
    /** Copies {@code source} through the public accessors, for targets Indigo cannot write into. */
    public static void copy(QuadView source, MutableQuadView target) {
        for (int v = 0; v < 4; v++) {
            target.pos(v, source.x(v), source.y(v), source.z(v));
            target.spriteColor(v, 0, source.spriteColor(v, 0));
            target.sprite(v, 0, source.spriteU(v, 0), source.spriteV(v, 0));
            target.lightmap(v, source.lightmap(v));
            if (target instanceof FabricRenderContext.CapturingQuadEmitter capture) {
                capture.clearNormal(v);
            }
            if (source.hasNormal(v)) {
                target.normal(v, source.normalX(v), source.normalY(v), source.normalZ(v));
            }
        }
        target.nominalFace(source.nominalFace());
        target.cullFace(source.cullFace());
        target.material(source.material());
        target.colorIndex(source.colorIndex());
        target.tag(source.tag());
    }
}
