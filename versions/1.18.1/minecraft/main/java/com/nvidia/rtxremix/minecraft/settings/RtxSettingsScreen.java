/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.nvidia.rtxremix.minecraft.input.RemixInputGate;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.sounds.SoundEvents;

/** Puts the shared {@link RtxSettingsUi} on this version's screen, input and drawing classes. */
public final class RtxSettingsScreen extends Screen {

    private final Screen parent;
    private final Runnable saveSettings;
    private final RtxSettingsUi ui;
    private final KeyMapping openKey;
    /** False until the key press that opened this screen ends, whose repeats must not close it. */
    private boolean openKeyReleased;

    public RtxSettingsScreen(Screen parent, RtxSettings settings, Runnable saveSettings) {
        super(new TranslatableComponent("rtxremix.settings.title"));
        this.parent = parent;
        this.saveSettings = saveSettings;
        this.ui = new RtxSettingsUi(settings, new Host());
        KeyMapping found = null;
        for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
            if ("key.rtxremix.openSettings".equals(mapping.getName())) {
                found = mapping;
            }
        }
        this.openKey = found;
        this.openKeyReleased = found == null || !found.isDown();
    }

    @Override
    protected void init() {
        ui.resize(this.width, this.height);
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.minecraft.isWindowActive()) {
            ui.released();
        }
        ui.tick();
    }

    @Override
    public void render(PoseStack graphics, int mouseX, int mouseY, float partialTick) {
        // In a world the live picture stays clear, so a changed setting can be judged at once.
        if (this.minecraft.level == null) {
            this.renderBackground(graphics);
        }
        ui.draw(new Canvas(graphics));
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (openKey != null && openKey.matches(key, scanCode)) {
            return !openKeyReleased || ui.keyPressed(RtxSettingsUi.Key.CLOSE);
        }
        RtxSettingsUi.Key pressed = switch (key) {
            case InputConstants.KEY_UP -> RtxSettingsUi.Key.UP;
            case InputConstants.KEY_DOWN -> RtxSettingsUi.Key.DOWN;
            case InputConstants.KEY_LEFT -> RtxSettingsUi.Key.LEFT;
            case InputConstants.KEY_RIGHT -> RtxSettingsUi.Key.RIGHT;
            case InputConstants.KEY_TAB -> hasShiftDown() ? RtxSettingsUi.Key.BACK_TAB : RtxSettingsUi.Key.TAB;
            case InputConstants.KEY_PAGEUP -> RtxSettingsUi.Key.PAGE_UP;
            case InputConstants.KEY_PAGEDOWN -> RtxSettingsUi.Key.PAGE_DOWN;
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER, InputConstants.KEY_SPACE ->
                    RtxSettingsUi.Key.ACTIVATE;
            case InputConstants.KEY_ESCAPE -> RtxSettingsUi.Key.CLOSE;
            default -> null;
        };
        return pressed != null && ui.keyPressed(pressed);
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        openKeyReleased |= openKey != null && openKey.matches(key, scanCode);
        ui.released();
        return true;
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        ui.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && ui.mousePressed(mouseX, mouseY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        ui.released();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        ui.scrolled(amount);
        return true;
    }

    /** Escape and any other way Minecraft closes a screen. */
    @Override
    public void onClose() {
        ui.keyPressed(RtxSettingsUi.Key.CLOSE);
    }

    @Override
    public void removed() {
        ui.dispose();
    }

    @Override
    protected void updateNarratedWidget(NarrationElementOutput output) {
        String text = ui.narration();
        if (!text.isEmpty()) {
            output.add(NarratedElementType.TITLE, text);
            output.add(NarratedElementType.USAGE, ui.narrationUsage());
        }
    }

    /** Draws with the matrix stack of the versions before {@code GuiGraphics}. */
    private final class Canvas implements SettingsCanvas {

        private final PoseStack graphics;

        Canvas(PoseStack graphics) {
            this.graphics = graphics;
        }

        @Override
        public void fill(int left, int top, int right, int bottom, int argb) {
            GuiComponent.fill(graphics, left, top, right, bottom, argb);
        }

        @Override
        public void text(String text, int x, int y, int argb) {
            font.draw(graphics, text, x, y, argb);
        }

        /** The scissor counts framebuffer pixels from the bottom left corner. */
        @Override
        public void clip(int left, int top, int right, int bottom) {
            double scale = minecraft.getWindow().getGuiScale();
            RenderSystem.enableScissor((int) (left * scale),
                    (int) (minecraft.getWindow().getHeight() - bottom * scale),
                    (int) ((right - left) * scale), (int) ((bottom - top) * scale));
        }

        @Override
        public void unclip() {
            RenderSystem.disableScissor();
        }
    }

    private final class Host implements SettingsHost {

        @Override
        public String text(String key, Object... args) {
            return I18n.get(key, args);
        }

        @Override
        public int width(String text) {
            return Minecraft.getInstance().font.width(text);
        }

        @Override
        public String gpuName() {
            return RemixSupport.gpuName();
        }

        @Override
        public boolean reducedMotion() {
            return minecraft.options.screenEffectScale == 0.0f;
        }

        @Override
        public void click() {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
        }

        @Override
        public void save() {
            if (saveSettings != null) {
                saveSettings.run();
            }
        }

        @Override
        public void rebuildTerrain(boolean blockLights) {
            BlockTextureManager textures = BlockTextureManager.get();
            if (textures != null && textures.commitTerrainEmissionMultiplier()) {
                MinecraftRuntime.rebuildTerrainForMaterialSettings();
            } else if (blockLights) {
                MinecraftRuntime.rebuildLoadedTerrain();
            }
        }

        @Override
        public void openRemixMenu() {
            // Queued so the click on the button finishes before opening releases that same press.
            minecraft.tell(() -> MinecraftRuntime.openRemixMenu(RemixInputGate.Menu.GRAPHICS_SETTINGS));
        }

        @Override
        public boolean canCompare() {
            return minecraft.level != null && MinecraftRuntime.isRtxEnabled();
        }

        @Override
        public void setRtxEnabled(boolean enabled) {
            MinecraftRuntime.setRtxEnabled(enabled);
        }

        @Override
        public void close() {
            minecraft.setScreen(parent);
        }
    }
}
