/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import static org.lwjgl.opengl.GL33C.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

/**
 * Ray traced lighting without ray tracing hardware, on the OpenGL 3.2 context Minecraft itself asks
 * for, plus sampler objects, which every driver of the last decade has, macOS included.
 *
 * <p>Minecraft keeps drawing the world, so every block shape, texture, entity and depth value is
 * its own. A frame goes like this:
 * <ol>
 *   <li>{@link #begin}: the light map turns white, so Minecraft draws surfaces unlit.</li>
 *   <li>{@link #light}: once everything solid is drawn, rays through a voxel copy of the
 *       surroundings find the light on each pixel, which multiplies the picture. The sky is painted
 *       to match, and lamps and the sun get a glow. The light map
 *       comes back for what is drawn later: water, particles, clouds and the hand.</li>
 *   <li>{@link #reflect}: once water is drawn, it mirrors the voxel world.</li>
 * </ol>
 *
 * <p>Render thread only, except the encoding done by {@link #worker}.
 */
public final class SoftwareRenderer implements AutoCloseable {
    private static final String SHADERS = "/assets/rtx-remix-renderer/software/";
    private static final String VERTEX = "#version 150 core\nvoid main() {"
            + " vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);"
            + " gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0); }";
    /** GPU time the renderer aims to stay under. */
    static final double GPU_BUDGET_MS = Double.parseDouble(System.getProperty("rtxremix.software.budgetMs", "6"));
    /** Render thread time spent copying and uploading sections in one frame. */
    private static final long CPU_BUDGET_NANOS = 1_500_000;
    /** Sections waiting for the encoding thread; more would only hold memory. */
    private static final int MAX_IN_FLIGHT = 256;
    private static final int SIZE = VoxelWindow.EDGE * Voxels.EDGE;
    private static final int LIGHTS_PER_ROW = 64;
    private static final int MATERIALS_PER_ROW = 64;
    private static final int TIMERS = 4;
    /** Height of the picture the glow is blurred in, whatever the window's. */
    private static final int GLOW_HEIGHT = 180;

    private record Encoded(int generation, int slot, int x, int y, int z, Voxels.Section section) {
    }

    private record Lights(int generation, int x, int y, int z, LightGrid.Result grid) {
    }

    private final SectionSource source;
    private final MaterialTable materials = new MaterialTable();
    private final VoxelWindow window = new VoxelWindow();
    private final SkyLight sky = new SkyLight();
    private final ResolutionGovernor governor;
    private long lastFrameNanos;
    private boolean unusable;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "RTX software voxels");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private final ConcurrentLinkedQueue<Encoded> encoded = new ConcurrentLinkedQueue<>();
    private final int[][] slotLights = new int[VoxelWindow.SLOTS][];
    private volatile Throwable workerFailure;
    private volatile Lights builtLights;
    private boolean lightsStale;
    private boolean lightsBuilding;
    private int generation;
    private int inFlight;
    private int lightOriginX;
    private int lightOriginY;
    private int lightOriginZ;

    private final Program trace;
    private final Program filter;
    private final Program bloom;
    private final Program composite;
    private final Program water;
    private final int vertexArray;
    private final int sampler;
    private final int voxelTexture;
    private final int gameLightTexture;
    private final int smoothSampler;
    private final int edgeSampler;
    private final int materialTexture;
    private final int lightTexture;
    private final int cellTexture;
    private final int hostFramebuffer;
    private final int copyFramebuffer;
    private final int savedLightMap;
    private int savedLightMapSource;
    private int colorCopy;
    private int width;
    private int height;
    private int lowWidth;
    private int lowHeight;
    private int sizedLevel = -1;
    private final int[] lightImages = new int[4];
    private final int[] surfaceImages = new int[2];
    private final int[] lowFramebuffers = new int[4];
    private int glowWidth;
    private final int[] glowImages = new int[3];
    private final int[] glowFramebuffers = new int[3];

    /** Start and end of the lighting, then of the water. */
    private final int[] timers = new int[TIMERS * 4];
    private final boolean[] timerPending = new boolean[TIMERS];
    private final boolean[] waterTimed = new boolean[TIMERS];
    private final boolean canTime;
    private double gpuMilliseconds;

    private final float[] unproject = new float[16];
    private final float[] entityBoxes = new float[SoftwareFrame.MAX_ENTITIES * 8];
    private final float[] previousProject = new float[16];
    private double previousX;
    private double previousY;
    private double previousZ;
    private boolean historyValid;
    private int frameNumber;
    private boolean began;

    /**
     * Creates every GL object that does not depend on the window's size.
     *
     * @throws IllegalStateException when a shader or texture is refused
     */
    public SoftwareRenderer(SectionSource source) {
        this.source = source;
        try (GlStateGuard ignored = new GlStateGuard()) {
            drainErrors();
            String common = resource("common.glsl");
            trace = new Program("trace.frag", common);
            filter = new Program("filter.frag", common);
            bloom = new Program("bloom.frag", common);
            composite = new Program("composite.frag", common);
            water = new Program("water.frag", common);
            vertexArray = glGenVertexArrays();
            // One nearest sampler everywhere: Minecraft's textures may be incomplete without theirs.
            sampler = glGenSamplers();
            glSamplerParameteri(sampler, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glSamplerParameteri(sampler, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glActiveTexture(GL_TEXTURE0);
            voxelTexture = glGenTextures();
            glBindTexture(GL_TEXTURE_3D, voxelTexture);
            glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAX_LEVEL, 0);
            glTexImage3D(GL_TEXTURE_3D, 0, GL_R16UI, SIZE, SIZE, SIZE, 0, GL_RED_INTEGER, GL_UNSIGNED_SHORT, 0L);
            gameLightTexture = glGenTextures();
            glBindTexture(GL_TEXTURE_3D, gameLightTexture);
            glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAX_LEVEL, 0);
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RG8, SIZE, SIZE, SIZE, 0, GL_RG, GL_UNSIGNED_BYTE, 0L);
            // Repeating, as sections wrap around the texture's edges.
            smoothSampler = glGenSamplers();
            glSamplerParameteri(smoothSampler, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glSamplerParameteri(smoothSampler, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            edgeSampler = glGenSamplers();
            glSamplerParameteri(edgeSampler, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glSamplerParameteri(edgeSampler, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glSamplerParameteri(edgeSampler, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glSamplerParameteri(edgeSampler, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            cellTexture = glGenTextures();
            glBindTexture(GL_TEXTURE_3D, cellTexture);
            glTexParameteri(GL_TEXTURE_3D, GL_TEXTURE_MAX_LEVEL, 0);
            uploadCells(new short[LightGrid.EDGE * LightGrid.EDGE * LightGrid.EDGE * LightGrid.PER_CELL]);
            materialTexture = image(GL_RGBA32F, MATERIALS_PER_ROW * 8, Voxels.MAX_MATERIALS / MATERIALS_PER_ROW);
            lightTexture = image(GL_RGBA32F, LIGHTS_PER_ROW * 2, LightGrid.MAX_LIGHTS / LIGHTS_PER_ROW);
            savedLightMap = image(GL_RGBA8, 16, 16);
            hostFramebuffer = glGenFramebuffers();
            copyFramebuffer = glGenFramebuffers();
            clearWindow();
            GLCapabilities capabilities = GL.getCapabilities();
            canTime = (capabilities.OpenGL33 || capabilities.GL_ARB_timer_query)
                    && glGetQueryi(GL_TIMESTAMP, GL_QUERY_COUNTER_BITS) >= 32;
            governor = new ResolutionGovernor(GPU_BUDGET_MS, canTime);
            glGenQueries(timers);
            checkErrors("setup");
        } catch (Throwable failure) {
            worker.shutdownNow();
            throw failure;
        }
    }

    /** Whether a context has everything used here. */
    static boolean supports(GLCapabilities capabilities) {
        return capabilities.OpenGL33 || capabilities.OpenGL32 && capabilities.GL_ARB_sampler_objects;
    }

    // ---- what Minecraft tells us ----

    /** A block or a whole section changed. */
    public void markDirty(int sectionX, int sectionY, int sectionZ) {
        window.markDirty(sectionX, sectionY, sectionZ);
    }

    /** Starts over: another world, or other textures and models. */
    public void reset(boolean materialsChanged) {
        generation++;
        inFlight = 0;
        encoded.clear();
        window.reset();
        Arrays.fill(slotLights, null);
        lightsStale = true;
        historyValid = false;
        if (materialsChanged) {
            worker.execute(materials::clear);
        }
    }

    /** The last measured GPU time, 0 until measured; for logs and tests. */
    public double gpuMilliseconds() {
        return gpuMilliseconds;
    }

    public float lightingScale() {
        return governor.scale();
    }

    /** True once, when this computer proved too slow even at the lowest resolution. */
    public boolean takeUnusable() {
        boolean result = unusable;
        unusable = false;
        return result;
    }

    /** Sections still to read or encode; 0 once the surroundings are complete. */
    public int pendingSections() {
        return window.dirtyCount() + inFlight + (lightsStale || lightsBuilding ? 1 : 0);
    }

    // ---- the frame ----

    /** Before anything solid is drawn: catches up with the world and whitens the light map. */
    public void begin(SoftwareFrame frame) {
        if (workerFailure != null) {
            throw new IllegalStateException("The voxel thread failed", workerFailure);
        }
        if (began) {
            throw new IllegalStateException("The last frame was never lit; another mod changes how the world is drawn");
        }
        try (GlStateGuard ignored = new GlStateGuard()) {
            updateWorld(frame);
            whitenLightMap(frame.lightMapTexture);
            began = true;
        }
        timeFrame(frame.focused);
    }

    /** Follows the time between frames; pauses, and windows Minecraft itself slows down, do not count. */
    private void timeFrame(boolean focused) {
        long now = System.nanoTime();
        double milliseconds = (now - lastFrameNanos) / 1e6;
        boolean counts = lastFrameNanos != 0 && focused && milliseconds < 1000;
        historyValid &= milliseconds < 1000; // it was off meanwhile
        lastFrameNanos = now;
        if (counts) {
            unusable |= governor.becameUnusable(milliseconds);
            if (!canTime) {
                governor.sample(milliseconds);
            }
        }
    }

    /** After everything solid is drawn: lights the picture and restores the light map. */
    public void light(SoftwareFrame frame) {
        if (!began) {
            return;
        }
        began = false;
        try (GlStateGuard ignored = new GlStateGuard()) {
            if (frameNumber < 3) {
                drainErrors(); // Minecraft's own, if any
            }
            restoreLightMap();
            if (!invert(frame.viewProjection, unproject)) {
                return;
            }
            sky.update(frame);
            resize(frame);
            int timer = frameNumber % TIMERS;
            readTimer(timer);
            stamp(timer * 4);
            glBindVertexArray(vertexArray);
            copyColor(frame);
            int now = frameNumber & 1;
            traceLight(frame, now);
            int filtered = filterLight(frame, now);
            gatherGlow(frame);
            glBindFramebuffer(GL_FRAMEBUFFER, hostFramebuffer);
            glViewport(0, 0, width, height);
            use(composite, frame);
            composite.sampler("uColor", 4, GL_TEXTURE_2D, colorCopy);
            composite.sampler("uLight", 5, GL_TEXTURE_2D, filtered);
            composite.sampler("uSurface", 6, GL_TEXTURE_2D, surfaceImages[now]);
            glUniform2i(composite.at("uLowSize"), lowWidth, lowHeight);
            composite.sampler("uBloom", 7, GL_TEXTURE_2D, glowImages[0]);
            glBindSampler(7, edgeSampler);
            composite.sampler("uWideBloom", 9, GL_TEXTURE_2D, glowImages[2]);
            glBindSampler(9, edgeSampler);
            glUniform3fv(composite.at("uVanillaSky"), frame.skyColor);
            glUniform4fv(composite.at("uFaceShade"), frame.faceShade);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            stamp(timer * 4 + 1);
            timerPending[timer] = canTime;
            waterTimed[timer] = false;
            if (frameNumber < 3) {
                checkErrors("lighting");
            }
            System.arraycopy(frame.viewProjection, 0, previousProject, 0, 16);
            previousX = frame.cameraX;
            previousY = frame.cameraY;
            previousZ = frame.cameraZ;
            historyValid = true;
            frameNumber++;
        }
    }

    /** After water is drawn into the same target. */
    public void reflect(SoftwareFrame frame) {
        if (frame.cameraInWater || !historyValid) {
            return;
        }
        try (GlStateGuard ignored = new GlStateGuard()) {
            if (frameNumber < 3) {
                drainErrors();
            }
            int timer = frameNumber - 1 & TIMERS - 1;
            stamp(timer * 4 + 2);
            glBindVertexArray(vertexArray);
            copyColor(frame);
            glBindFramebuffer(GL_FRAMEBUFFER, hostFramebuffer);
            glViewport(0, 0, width, height);
            use(water, frame);
            water.sampler("uColor", 4, GL_TEXTURE_2D, colorCopy);
            glUniform3fv(water.at("uAmbient"), sky.ambient);
            glUniform1i(water.at("uBounce"), governor.bounce() ? 1 : 0);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            stamp(timer * 4 + 3);
            waterTimed[timer] = canTime;
            if (frameNumber < 3) {
                checkErrors("reflections");
            }
        }
    }

    /** Gives the light map back when a frame is abandoned between {@link #begin} and the end. */
    public void abandonFrame() {
        if (savedLightMapSource != 0) {
            try (GlStateGuard ignored = new GlStateGuard()) {
                restoreLightMap();
            }
        }
        began = false;
    }

    private void traceLight(SoftwareFrame frame, int now) {
        glBindFramebuffer(GL_FRAMEBUFFER, lowFramebuffers[now]);
        glViewport(0, 0, lowWidth, lowHeight);
        use(trace, frame);
        trace.sampler("uLights", 4, GL_TEXTURE_2D, lightTexture);
        trace.sampler("uHistoryLight", 5, GL_TEXTURE_2D, lightImages[1 - now]);
        trace.sampler("uHistorySurface", 6, GL_TEXTURE_2D, surfaceImages[1 - now]);
        trace.sampler("uLightCells", 7, GL_TEXTURE_3D, cellTexture);
        glUniform3f(trace.at("uLightOffset"), (window.originX() - lightOriginX) * 16f,
                (window.originY() - lightOriginY) * 16f, (window.originZ() - lightOriginZ) * 16f);
        glUniformMatrix4fv(trace.at("uPreviousProject"), false, previousProject);
        glUniform3f(trace.at("uCameraStep"), (float) (frame.cameraX - previousX),
                (float) (frame.cameraY - previousY), (float) (frame.cameraZ - previousZ));
        glUniform2i(trace.at("uLowSize"), lowWidth, lowHeight);
        glUniform1i(trace.at("uFrame"), frameNumber);
        glUniform1i(trace.at("uBounce"), governor.bounce() ? 1 : 0);
        glUniform1i(trace.at("uReset"), historyValid ? 0 : 1);
        glUniform3fv(trace.at("uAmbient"), sky.ambient);
        trace.sampler("uLightMap", 9, GL_TEXTURE_2D, savedLightMap);
        glBindSampler(9, smoothSampler);
        entityBoxes(frame);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    private void entityBoxes(SoftwareFrame frame) {
        for (int i = 0; i < frame.entityCount; i++) {
            entityBoxes[i * 8] = (float) (frame.entities[i * 6] - window.originX() * 16.0);
            entityBoxes[i * 8 + 1] = (float) (frame.entities[i * 6 + 1] - window.originY() * 16.0);
            entityBoxes[i * 8 + 2] = (float) (frame.entities[i * 6 + 2] - window.originZ() * 16.0);
            entityBoxes[i * 8 + 3] = (float) frame.entities[i * 6 + 3];
            entityBoxes[i * 8 + 4] = (float) frame.entities[i * 6 + 4];
            entityBoxes[i * 8 + 5] = (float) frame.entities[i * 6 + 5];
        }
        glUniform1i(trace.at("uEntityCount"), frame.entityCount);
        if (frame.entityCount > 0) {
            glUniform4fv(trace.at("uEntities[0]"), entityBoxes);
        }
    }

    /** Blurs the traced light, leaving it untouched as history, and returns the result. */
    private int filterLight(SoftwareFrame frame, int now) {
        use(filter, frame);
        glUniform2i(filter.at("uLowSize"), lowWidth, lowHeight);
        filter.sampler("uSurface", 6, GL_TEXTURE_2D, surfaceImages[now]);
        int from = lightImages[now];
        for (int pass = 0; pass < 4; pass++) {
            glBindFramebuffer(GL_FRAMEBUFFER, lowFramebuffers[2 + (pass & 1)]);
            filter.sampler("uLight", 5, GL_TEXTURE_2D, from);
            glUniform1i(filter.at("uStep"), 1 << pass);
            glDrawArrays(GL_TRIANGLES, 0, 3);
            from = lightImages[2 + (pass & 1)];
        }
        return from;
    }

    /** Collects what shines and blurs it: narrow into the first glow image, wide into the last. */
    private void gatherGlow(SoftwareFrame frame) {
        use(bloom, frame);
        glViewport(0, 0, glowWidth, GLOW_HEIGHT);
        glUniform2i(bloom.at("uGlowSize"), glowWidth, GLOW_HEIGHT);
        bloom.sampler("uColor", 4, GL_TEXTURE_2D, colorCopy);
        glowPass(1, 0, 0, 0);
        glowPass(0, 1, 1, 0);
        glowPass(1, 0, 0, 1);
        glowPass(0, 1, 4, 0);
        glowPass(1, 2, 0, 4);
    }

    private void glowPass(int from, int to, float x, float y) {
        glBindFramebuffer(GL_FRAMEBUFFER, glowFramebuffers[to]);
        bloom.sampler("uSource", 5, GL_TEXTURE_2D, glowImages[from]);
        glBindSampler(5, edgeSampler);
        glUniform2f(bloom.at("uAxis"), x, y);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }

    private void use(Program program, SoftwareFrame frame) {
        glUseProgram(program.id);
        program.sampler("uVoxels", 0, GL_TEXTURE_3D, voxelTexture);
        program.sampler("uMaterials", 1, GL_TEXTURE_2D, materialTexture);
        program.sampler("uAtlas", 2, GL_TEXTURE_2D, frame.atlasTexture);
        program.sampler("uDepth", 3, GL_TEXTURE_2D, frame.depthTexture);
        program.sampler("uGameLight", 8, GL_TEXTURE_3D, gameLightTexture);
        glBindSampler(8, smoothSampler);
        glUniform3i(program.at("uWrap"), window.originX() * 16 & SIZE - 1,
                window.originY() * 16 & SIZE - 1, window.originZ() * 16 & SIZE - 1);
        glUniform3f(program.at("uCamera"), (float) (frame.cameraX - window.originX() * 16.0),
                (float) (frame.cameraY - window.originY() * 16.0), (float) (frame.cameraZ - window.originZ() * 16.0));
        glUniformMatrix4fv(program.at("uUnproject"), false, unproject);
        glUniform3f(program.at("uDepthMode"), frame.zeroToOneDepth ? 1 : 2, frame.zeroToOneDepth ? 0 : -1,
                frame.clearDepth);
        glUniform2i(program.at("uSize"), width, height);
        glUniform3fv(program.at("uSunDirection"), sky.direction);
        glUniform3fv(program.at("uSunColor"), sky.sun);
        glUniform3fv(program.at("uZenith"), sky.zenith);
        glUniform3fv(program.at("uHorizon"), sky.horizon);
        glUniform1f(program.at("uTime"), frame.timeSeconds);
        glUniform3fv(program.at("uSkyTop"), sky.top);
        glUniform3fv(program.at("uSkyLow"), sky.low);
        glUniform3fv(program.at("uGlow"), sky.glow);
        glUniform3fv(program.at("uDisc"), sky.disc);
        glUniform1f(program.at("uSkyShare"), sky.share);
        glUniform4fv(program.at("uFogColor"), frame.fogColor);
        glUniform4fv(program.at("uFogRange"), frame.fogRange);
    }

    // ---- the voxel copy of the world ----

    private void updateWorld(SoftwareFrame frame) {
        int cameraX = (int) Math.floor(frame.cameraX) >> 4;
        int cameraY = (int) Math.floor(frame.cameraY) >> 4;
        int cameraZ = (int) Math.floor(frame.cameraZ) >> 4;
        glActiveTexture(GL_TEXTURE0);
        if (!window.contains(cameraX, cameraY, cameraZ)) {
            // First frame, or a teleport: one clear beats four thousand small ones.
            window.follow(cameraX, cameraY, cameraZ, slot -> slotLights[slot] = null);
            clearWindow();
            lightsStale = true;
        } else if (window.follow(cameraX, cameraY, cameraZ, slot -> {
            slotLights[slot] = null;
            uploadSection(slot, Voxels.Section.EMPTY);
        })) {
            lightsStale = true;
        }

        long deadline = System.nanoTime() + CPU_BUDGET_NANOS;
        Encoded ready;
        while (System.nanoTime() < deadline && (ready = encoded.poll()) != null) {
            if (ready.generation != generation) {
                continue;
            }
            inFlight--;
            // The window may have moved on while this section was being encoded.
            if (window.contains(ready.x, ready.y, ready.z)) {
                uploadSection(ready.slot, ready.section);
                int[] lights = ready.section.lights().length == 0 ? null : ready.section.lights();
                if (!Arrays.equals(slotLights[ready.slot], lights)) {
                    slotLights[ready.slot] = lights;
                    lightsStale = true;
                }
            }
        }
        uploadMaterials();
        while (inFlight < MAX_IN_FLIGHT && System.nanoTime() < deadline) {
            int slot = window.takeDirty();
            if (slot < 0) {
                break;
            }
            encode(slot);
        }
        updateLights();
    }

    private void encode(int slot) {
        int x = window.sectionX(slot);
        int y = window.sectionY(slot);
        int z = window.sectionZ(slot);
        int current = generation;
        Object copy = source.copy(x, y, z);
        inFlight++;
        if (copy == null) {
            encoded.add(new Encoded(current, slot, x, y, z, Voxels.Section.EMPTY));
            return;
        }
        worker.execute(() -> {
            try {
                int[] ids = new int[Voxels.VOLUME];
                byte[] light = new byte[Voxels.VOLUME];
                source.read(copy, ids, light, materials);
                encoded.add(new Encoded(current, slot, x, y, z, Voxels.encode(ids, light, materials)));
            } catch (Throwable failure) {
                workerFailure = failure;
            }
        });
    }

    private void uploadSection(int slot, Voxels.Section section) {
        int edge = VoxelWindow.EDGE;
        int x = slot % edge * 16;
        int y = slot / edge % edge * 16;
        int z = slot / edge / edge * 16;
        // Two bytes per block for the voxels, and then for the light.
        ByteBuffer buffer = MemoryUtil.memAlloc(Voxels.VOLUME * 2);
        try {
            if (section.voxels() == null) {
                fillEmpty(buffer);
            } else {
                buffer.asShortBuffer().put(section.voxels());
            }
            glBindTexture(GL_TEXTURE_3D, voxelTexture);
            glTexSubImage3D(GL_TEXTURE_3D, 0, x, y, z, 16, 16, 16, GL_RED_INTEGER, GL_UNSIGNED_SHORT, buffer);
            if (section.light() == null) {
                fillOpenSky(buffer);
            } else {
                buffer.put(section.light()).rewind();
            }
            glBindTexture(GL_TEXTURE_3D, gameLightTexture);
            glTexSubImage3D(GL_TEXTURE_3D, 0, x, y, z, 16, 16, 16, GL_RG, GL_UNSIGNED_BYTE, buffer);
        } finally {
            MemoryUtil.memFree(buffer);
        }
    }

    private static void fillEmpty(ByteBuffer buffer) {
        ShortBuffer voxels = buffer.asShortBuffer();
        for (int i = 0; i < voxels.capacity(); i++) {
            voxels.put(i, Voxels.EMPTY_SECTION);
        }
    }

    /** No block light, full sky light. */
    private static void fillOpenSky(ByteBuffer buffer) {
        for (int i = 0; i < buffer.capacity(); i += 2) {
            buffer.put(i, (byte) 0).put(i + 1, (byte) 255);
        }
    }

    private void clearWindow() {
        ByteBuffer slab = MemoryUtil.memAlloc(SIZE * SIZE * 16 * 2);
        try {
            fillEmpty(slab);
            glBindTexture(GL_TEXTURE_3D, voxelTexture);
            for (int z = 0; z < SIZE; z += 16) {
                glTexSubImage3D(GL_TEXTURE_3D, 0, 0, 0, z, SIZE, SIZE, 16, GL_RED_INTEGER, GL_UNSIGNED_SHORT, slab);
            }
            fillOpenSky(slab);
            glBindTexture(GL_TEXTURE_3D, gameLightTexture);
            for (int z = 0; z < SIZE; z += 16) {
                glTexSubImage3D(GL_TEXTURE_3D, 0, 0, 0, z, SIZE, SIZE, 16, GL_RG, GL_UNSIGNED_BYTE, slab);
            }
        } finally {
            MemoryUtil.memFree(slab);
        }
    }

    private void uploadMaterials() {
        MaterialTable.Pending pending = materials.takePending();
        if (pending == null) {
            return;
        }
        glBindTexture(GL_TEXTURE_2D, materialTexture);
        FloatBuffer row = MemoryUtil.memAllocFloat(MATERIALS_PER_ROW * MaterialTable.STRIDE);
        try {
            int id = pending.firstId();
            int read = 0;
            while (read < pending.rows().length) {
                int column = id % MATERIALS_PER_ROW;
                int count = Math.min(MATERIALS_PER_ROW - column,
                        (pending.rows().length - read) / MaterialTable.STRIDE);
                row.clear();
                row.put(pending.rows(), read, count * MaterialTable.STRIDE).flip();
                glTexSubImage2D(GL_TEXTURE_2D, 0, column * 8, id / MATERIALS_PER_ROW, count * 8, 1,
                        GL_RGBA, GL_FLOAT, row);
                read += count * MaterialTable.STRIDE;
                id += count;
            }
        } finally {
            MemoryUtil.memFree(row);
        }
    }

    private void updateLights() {
        Lights built = builtLights;
        if (built != null) {
            builtLights = null;
            lightsBuilding = false;
            if (built.generation == generation) {
                lightOriginX = built.x;
                lightOriginY = built.y;
                lightOriginZ = built.z;
                uploadLights(built.grid);
            } else {
                lightsStale = true;
            }
        }
        if (!lightsStale || lightsBuilding) {
            return;
        }
        lightsStale = false;
        lightsBuilding = true;
        int current = generation;
        int x = window.originX();
        int y = window.originY();
        int z = window.originZ();
        int[][] sections = slotLights.clone();
        int[] offsets = new int[sections.length * 3];
        for (int slot = 0; slot < sections.length; slot++) {
            offsets[slot * 3] = (window.sectionX(slot) - x) * 16;
            offsets[slot * 3 + 1] = (window.sectionY(slot) - y) * 16;
            offsets[slot * 3 + 2] = (window.sectionZ(slot) - z) * 16;
        }
        worker.execute(() -> {
            try {
                builtLights = new Lights(current, x, y, z, LightGrid.build(collectLights(sections, offsets)));
            } catch (Throwable failure) {
                workerFailure = failure;
            }
        });
    }

    private float[] collectLights(int[][] sections, int[] offsets) {
        int count = 0;
        for (int[] section : sections) {
            count += section == null ? 0 : section.length;
        }
        float[] lights = new float[count * LightGrid.LIGHT_STRIDE];
        int at = 0;
        for (int slot = 0; slot < sections.length; slot++) {
            if (sections[slot] == null) {
                continue;
            }
            for (int packed : sections[slot]) {
                int index = packed >> 13;
                int id = packed & Voxels.MAX_MATERIALS - 1;
                float emission = materials.emission(id);
                int color = materials.lightColor(id);
                lights[at] = offsets[slot * 3] + (index & 15) + 0.5f;
                lights[at + 1] = offsets[slot * 3 + 1] + (index >> 4 & 15) + 0.6f;
                lights[at + 2] = offsets[slot * 3 + 2] + (index >> 8) + 0.5f;
                lights[at + 3] = 1.2f * 15 * emission + 1;
                for (int i = 0; i < 3; i++) {
                    lights[at + 4 + i] = (float) Math.pow((color >> 16 - 8 * i & 255) / 255f, 2.2);
                }
                lights[at + 7] = 7 * emission * emission;
                at += LightGrid.LIGHT_STRIDE;
            }
        }
        return lights;
    }

    private void uploadLights(LightGrid.Result grid) {
        if (grid.count() > 0) {
            int rows = (grid.count() + LIGHTS_PER_ROW - 1) / LIGHTS_PER_ROW;
            FloatBuffer buffer = MemoryUtil.memCallocFloat(rows * LIGHTS_PER_ROW * LightGrid.LIGHT_STRIDE);
            try {
                buffer.put(grid.lights(), 0, grid.count() * LightGrid.LIGHT_STRIDE).rewind();
                glBindTexture(GL_TEXTURE_2D, lightTexture);
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, LIGHTS_PER_ROW * 2, rows, GL_RGBA, GL_FLOAT, buffer);
            } finally {
                MemoryUtil.memFree(buffer);
            }
        }
        glBindTexture(GL_TEXTURE_3D, cellTexture);
        uploadCells(grid.cells());
    }

    /** Each cell's eight indices fill two texels, half the texture's depth apart. */
    private static void uploadCells(short[] cells) {
        int edge = LightGrid.EDGE;
        int half = edge * edge * edge * 4;
        ShortBuffer buffer = MemoryUtil.memAllocShort(cells.length);
        try {
            for (int i = 0; i < cells.length; i++) {
                int cell = i / LightGrid.PER_CELL;
                int place = i % LightGrid.PER_CELL;
                buffer.put(cell * 4 + (place & 3) + (place >= 4 ? half : 0), cells[i]);
            }
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RGBA16UI, edge, edge, edge * 2, 0, GL_RGBA_INTEGER,
                    GL_UNSIGNED_SHORT, buffer);
        } finally {
            MemoryUtil.memFree(buffer);
        }
    }

    // ---- targets ----

    private void whitenLightMap(int texture) {
        attach(hostFramebuffer, texture);
        attach(copyFramebuffer, savedLightMap);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, hostFramebuffer);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, copyFramebuffer);
        glBlitFramebuffer(0, 0, 16, 16, 0, 0, 16, 16, GL_COLOR_BUFFER_BIT, GL_NEAREST);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, hostFramebuffer);
        glClearBufferfv(GL_COLOR, 0, new float[] {1, 1, 1, 1});
        savedLightMapSource = texture;
    }

    private void restoreLightMap() {
        if (savedLightMapSource == 0) {
            return;
        }
        attach(hostFramebuffer, savedLightMapSource);
        attach(copyFramebuffer, savedLightMap);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, copyFramebuffer);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, hostFramebuffer);
        glBlitFramebuffer(0, 0, 16, 16, 0, 0, 16, 16, GL_COLOR_BUFFER_BIT, GL_NEAREST);
        savedLightMapSource = 0;
    }

    /** Copies the picture, since a pass cannot read the target it draws to; leaves it attached. */
    private void copyColor(SoftwareFrame frame) {
        attach(hostFramebuffer, frame.colorTexture);
        attach(copyFramebuffer, colorCopy);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, hostFramebuffer);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, copyFramebuffer);
        glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST);
    }

    private static void attach(int framebuffer, int... textures) {
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        for (int i = 0; i < textures.length; i++) {
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + i, GL_TEXTURE_2D, textures[i], 0);
        }
    }

    private void resize(SoftwareFrame frame) {
        if (frame.width == width && frame.height == height && sizedLevel == governor.level()) {
            return;
        }
        if (frame.width != width || frame.height != height) {
            width = frame.width;
            height = frame.height;
            glDeleteTextures(colorCopy);
            colorCopy = image(GL_RGBA8, width, height);
            glowWidth = Math.max(1, Math.round((float) GLOW_HEIGHT * width / height));
            glDeleteTextures(glowImages);
            glDeleteFramebuffers(glowFramebuffers);
            for (int i = 0; i < glowImages.length; i++) {
                glowImages[i] = image(GL_RGBA16F, glowWidth, GLOW_HEIGHT);
                glowFramebuffers[i] = glGenFramebuffers();
                attach(glowFramebuffers[i], glowImages[i]);
                requireComplete();
            }
        }
        drainErrors();
        sizedLevel = governor.level();
        lowWidth = Math.max(1, Math.round(width * governor.scale()));
        lowHeight = Math.max(1, Math.round(height * governor.scale()));
        glDeleteTextures(lightImages);
        glDeleteTextures(surfaceImages);
        glDeleteFramebuffers(lowFramebuffers);
        for (int i = 0; i < 4; i++) {
            lightImages[i] = image(GL_RGBA16F, lowWidth, lowHeight);
            lowFramebuffers[i] = glGenFramebuffers();
            if (i < 2) {
                surfaceImages[i] = image(GL_RGBA16F, lowWidth, lowHeight);
                attach(lowFramebuffers[i], lightImages[i], surfaceImages[i]);
                glDrawBuffers(new int[] {GL_COLOR_ATTACHMENT0, GL_COLOR_ATTACHMENT1});
            } else {
                attach(lowFramebuffers[i], lightImages[i]);
            }
            requireComplete();
        }
        historyValid = false;
        checkErrors("resizing"); // out of video memory shows up here
    }

    private static void requireComplete() {
        int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Lighting framebuffer refused: 0x" + Integer.toHexString(status));
        }
    }

    private static int image(int format, int width, int height) {
        int texture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
        glTexImage2D(GL_TEXTURE_2D, 0, format, width, height, 0, GL_RGBA,
                format == GL_RGBA8 ? GL_UNSIGNED_BYTE : GL_FLOAT, 0L);
        return texture;
    }

    // ---- time ----

    private void stamp(int query) {
        if (canTime) {
            // A timestamp, not an elapsed-time query: Minecraft may have one of those open.
            glQueryCounter(timers[query], GL_TIMESTAMP);
        }
    }

    private void readTimer(int timer) {
        if (!timerPending[timer]) {
            return;
        }
        timerPending[timer] = false;
        int last = timer * 4 + (waterTimed[timer] ? 3 : 1);
        if (glGetQueryObjecti(timers[last], GL_QUERY_RESULT_AVAILABLE) == 0) {
            return;
        }
        gpuMilliseconds = elapsed(timer * 4) + (waterTimed[timer] ? elapsed(timer * 4 + 2) : 0);
        if (gpuMilliseconds > 0) {
            governor.sample(gpuMilliseconds);
        }
    }

    private double elapsed(int start) {
        return (glGetQueryObjectui64(timers[start + 1], GL_QUERY_RESULT)
                - glGetQueryObjectui64(timers[start], GL_QUERY_RESULT)) / 1e6;
    }

    // ---- plumbing ----

    private static void drainErrors() {
        for (int i = 0; i < 16 && glGetError() != GL_NO_ERROR; i++) {
            // Errors raised before this renderer existed are not its own.
        }
    }

    private static void checkErrors(String stage) {
        int error = glGetError();
        if (error != GL_NO_ERROR) {
            throw new IllegalStateException("OpenGL error 0x" + Integer.toHexString(error) + " during " + stage);
        }
    }

    private static String resource(String name) {
        try (InputStream in = SoftwareRenderer.class.getResourceAsStream(SHADERS + name)) {
            if (in == null) {
                throw new IllegalStateException("Missing shader " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Unreadable shader " + name, e);
        }
    }

    private final class Program {
        private final int id;
        private final Map<String, Integer> locations = new HashMap<>();

        Program(String fragment, String common) {
            id = glCreateProgram();
            int vertexShader = compile(GL_VERTEX_SHADER, "vertex", VERTEX);
            int fragmentShader = compile(GL_FRAGMENT_SHADER, fragment,
                    "#version 150 core\n" + common + "#line 1\n" + resource(fragment));
            glAttachShader(id, vertexShader);
            glAttachShader(id, fragmentShader);
            // GLSL 1.50 cannot number its outputs itself.
            glBindFragDataLocation(id, 0, fragment.equals("composite.frag") || fragment.equals("water.frag") ? "oColor" : "oLight");
            glBindFragDataLocation(id, 1, "oSurface");
            glLinkProgram(id);
            glDeleteShader(vertexShader);
            glDeleteShader(fragmentShader);
            if (glGetProgrami(id, GL_LINK_STATUS) == 0) {
                throw new IllegalStateException(fragment + " does not link: " + glGetProgramInfoLog(id));
            }
        }

        private static int compile(int type, String name, String code) {
            int shader = glCreateShader(type);
            glShaderSource(shader, code);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
                throw new IllegalStateException(name + " does not compile: " + glGetShaderInfoLog(shader));
            }
            return shader;
        }

        int at(String uniform) {
            return locations.computeIfAbsent(uniform, name -> glGetUniformLocation(id, name));
        }

        void sampler(String uniform, int unit, int target, int texture) {
            glUniform1i(at(uniform), unit);
            glActiveTexture(GL_TEXTURE0 + unit);
            glBindTexture(target, texture);
            glBindSampler(unit, sampler);
        }
    }

    /** Inverts a 4x4 matrix; false when it has no inverse. */
    static boolean invert(float[] m, float[] out) {
        double[][] rows = new double[4][8];
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                rows[r][c] = m[c * 4 + r];
            }
            rows[r][4 + r] = 1;
        }
        for (int c = 0; c < 4; c++) {
            int pivot = c;
            for (int r = c + 1; r < 4; r++) {
                if (Math.abs(rows[r][c]) > Math.abs(rows[pivot][c])) {
                    pivot = r;
                }
            }
            if (Math.abs(rows[pivot][c]) < 1e-12) {
                return false;
            }
            double[] swap = rows[c];
            rows[c] = rows[pivot];
            rows[pivot] = swap;
            double scale = 1 / rows[c][c];
            for (int k = 0; k < 8; k++) {
                rows[c][k] *= scale;
            }
            for (int r = 0; r < 4; r++) {
                double factor = rows[r][c];
                if (r == c || factor == 0) {
                    continue;
                }
                for (int k = 0; k < 8; k++) {
                    rows[r][k] -= factor * rows[c][k];
                }
            }
        }
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < 4; c++) {
                out[c * 4 + r] = (float) rows[r][4 + c];
            }
        }
        return true;
    }

    /** Frees everything; the light map must already be back. */
    @Override
    public void close() {
        generation++;
        worker.shutdownNow();
        for (Program program : new Program[] {trace, filter, bloom, composite, water}) {
            glDeleteProgram(program.id);
        }
        glDeleteTextures(new int[] {voxelTexture, gameLightTexture, materialTexture, lightTexture, cellTexture, savedLightMap, colorCopy});
        glDeleteTextures(lightImages);
        glDeleteTextures(surfaceImages);
        glDeleteFramebuffers(lowFramebuffers);
        glDeleteTextures(glowImages);
        glDeleteFramebuffers(glowFramebuffers);
        glDeleteFramebuffers(new int[] {hostFramebuffer, copyFramebuffer});
        glDeleteVertexArrays(vertexArray);
        glDeleteSamplers(sampler);
        glDeleteSamplers(smoothSampler);
        glDeleteSamplers(edgeSampler);
        glDeleteQueries(timers);
    }
}
