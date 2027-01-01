/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

/**
 * Tunable description of one surface class, read from {@code texture_detail.json}. Lengths are in texels of a
 * 16-texel block, heights in the same unit, so a class looks alike at every upscale factor.
 *
 * <p>The surface is a sum of layers, and a layer with no height is skipped.
 */
public final class DetailMaterial {
    /** Overlapping tufts, feathers, or scales: height, spacing across and along, and their shape. */
    float tuft;
    float tuftAcross = 1.5f;
    float tuftAlong = 2.5f;
    float tuftJitter = 0.5f;
    /** 0 keeps a round end, 1 narrows it to a point. */
    float tuftTip = 0.5f;
    /** Height of the shaft down the middle of a feather, or of the keel of a scale. */
    float tuftRidge;

    /** Fine strands or grain that follow the surface direction. */
    float fibre;
    float fibreLength = 4f;
    float fibreWidth = 0.25f;

    /** How far the direction wanders, in texels. */
    float swirl = 0.6f;
    /** Runs the strands along the texture's horizontal instead of down it. */
    boolean across;

    /** Creases between rounded cells: skin, leather, cracked stone. */
    float cell;
    float cellSize = 1.5f;

    /** Round curls with a spiral lock, as on a fleece. */
    float curl;
    float curlSize = 1.2f;

    /** Woven threads. */
    float weave;
    float weaveSize = 1f;

    /** Smooth lumps. */
    float lump;
    float lumpSize = 4f;

    /** Unfiltered grain, one value for each output texel. */
    float grain;

    /** Height taken from the source texture's own brightness. */
    float relief;

    /** How strongly the height darkens and lightens the colour. */
    float tint = 0.1f;
    /** How strongly single strands darken and lighten the colour, whatever the light. */
    float fibreTint;
    /** Colour difference from one tuft to the next. */
    float mottle;
    /** How far the colour follows the tufts instead of the source texel grid, 0 to 1. */
    float warp;
    /** How far close colours blend between source texels, 0 to 1. */
    float soft = 0.6f;

    float roughness = 0.75f;
    /** Added to the roughness across the height range: positive makes raised parts glossier. */
    float roughnessSpread = 0.1f;
    /** Roughness taken off a fully saturated colour, so the gems in an ore shine and the stone does not. */
    float gemGloss;
    boolean metal;
    /** Keeps small marks that stand out, such as a face or a beak, on the source texel grid. */
    boolean keepMarks;
    /** Finds paired eyes and gives them the {@code eye} class. */
    boolean eyes;
}
