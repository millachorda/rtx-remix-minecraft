/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;

/**
 * Converts between JOML, which the renderer uses, and the {@code com.mojang.math} classes
 * this version uses in its place. Mojang names an element row first, JOML column first.
 */
public final class MojangMath {
    private MojangMath() {
    }

    public static Matrix4f toJoml(com.mojang.math.Matrix4f m, Matrix4f dest) {
        return dest.set(
                m.m00, m.m10, m.m20, m.m30,
                m.m01, m.m11, m.m21, m.m31,
                m.m02, m.m12, m.m22, m.m32,
                m.m03, m.m13, m.m23, m.m33);
    }

    public static com.mojang.math.Matrix4f set(com.mojang.math.Matrix4f dest, Matrix4f m) {
        dest.m00 = m.m00(); dest.m10 = m.m01(); dest.m20 = m.m02(); dest.m30 = m.m03();
        dest.m01 = m.m10(); dest.m11 = m.m11(); dest.m21 = m.m12(); dest.m31 = m.m13();
        dest.m02 = m.m20(); dest.m12 = m.m21(); dest.m22 = m.m22(); dest.m32 = m.m23();
        dest.m03 = m.m30(); dest.m13 = m.m31(); dest.m23 = m.m32(); dest.m33 = m.m33();
        return dest;
    }

    public static com.mojang.math.Matrix4f toMojang(Matrix4f m) {
        return set(new com.mojang.math.Matrix4f(), m);
    }

    public static com.mojang.math.Matrix3f set(com.mojang.math.Matrix3f dest, Matrix3f m) {
        dest.m00 = m.m00(); dest.m10 = m.m01(); dest.m20 = m.m02();
        dest.m01 = m.m10(); dest.m11 = m.m11(); dest.m21 = m.m12();
        dest.m02 = m.m20(); dest.m12 = m.m21(); dest.m22 = m.m22();
        return dest;
    }

    public static Quaternionf toJoml(com.mojang.math.Quaternion q, Quaternionf dest) {
        return dest.set(q.i(), q.j(), q.k(), q.r());
    }

    public static com.mojang.math.Quaternion toMojang(Quaternionfc q) {
        return new com.mojang.math.Quaternion(q.x(), q.y(), q.z(), q.w());
    }
}
