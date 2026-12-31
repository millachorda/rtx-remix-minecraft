/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.nvidia.rtxremix.minecraft.input.RemixInputGate;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.gui.GuiGraphics;
import java.util.ArrayList;
import java.util.List;

/** Landing page for the categorized RTX Remix settings. */
public final class RtxSettingsScreen extends Screen {
    private static final int BODY_WIDTH = 204;
    private static final int ROW_STEP = 28;

    private final Screen parent;
    private final RtxSettings settings;
    private final Runnable saveSettings;

    public RtxSettingsScreen(Screen parent, RtxSettings settings, Runnable saveSettings) {
        super(Component.translatable("rtxremix.settings.title"));
        this.parent = parent;
        this.settings = settings;
        this.saveSettings = saveSettings;
    }

    @Override
    protected void init() {
        List<Button> body = new ArrayList<>();
        for (SettingCategory category : SettingCategory.values()) {
            if (settings.category(category).isEmpty()) {
                continue;
            }
            body.add(Button.builder(
                            Component.translatable(category.labelKey()),
                            button -> this.minecraft.setScreen(new RtxSettingsCategoryScreen(
                                    this, settings, saveSettings, category)))
                    .width(BODY_WIDTH)
                    .build());
        }
        body.add(openRemixMenuButton());

        // Set apart from the categories because it leaves Minecraft's screens
        // for Remix's own menu rather than opening another page.
        int menuGap = 8;
        int y = (this.height - body.size() * ROW_STEP + ROW_STEP - 20 - menuGap) / 2;
        for (int i = 0; i < body.size(); i++) {
            Button button = body.get(i);
            button.setX((this.width - BODY_WIDTH) / 2);
            button.setY(y + i * ROW_STEP + (i == body.size() - 1 ? menuGap : 0));
            this.addRenderableWidget(button);
        }

        this.addRenderableWidget(Button.builder(
                        Component.translatable("rtxremix.settings.resetAll"), button -> confirmReset())
                .tooltip(Tooltip.create(Component.translatable("rtxremix.settings.resetAll.tip")))
                .bounds(this.width / 2 - 102, this.height - 27, 98, 20)
                .build());
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(this.width / 2 + 4, this.height - 27, 98, 20)
                .build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float tickDelta) {
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, tickDelta);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 12, 0xFFFFFF);
    }

    private Button openRemixMenuButton() {
        return Button.builder(
                        Component.translatable("rtxremix.settings.openRemixMenu"),
                        // Queued so the click that pressed this button finishes
                        // dispatching before opening releases that same press.
                        button -> this.minecraft.tell(() -> MinecraftRuntime.openRemixMenu(
                                RemixInputGate.Menu.GRAPHICS_SETTINGS)))
                .tooltip(Tooltip.create(Component.translatable("rtxremix.settings.openRemixMenu.tip")))
                .width(BODY_WIDTH)
                .build();
    }

    /**
     * Resets every setting, then reopens this page as a new screen instance.
     *
     * <p>A refreshed page must be a fresh screen, never {@code clearAndInit()}
     * on this one. The {@code layout} field is built once, in its initializer,
     * and is never cleared, so re-running {@code init()} appends a second
     * header, body, and footer to the same layout. The same rule holds for the
     * category and block-light pages, where the stacking is visible: their
     * option lists draw a translucent background, so every refresh would add
     * another dark layer over a duplicated set of widgets.
     */
    private void confirmReset() {
        this.minecraft.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) {
                boolean rebuildBlockLights =
                        settings.hasOverrides(SettingGroup.BLOCK_LIGHTS);
                settings.resetAll();
                BlockTextureManager textures = BlockTextureManager.get();
                boolean rebuildMaterials = textures != null
                        && textures.commitTerrainEmissionMultiplier();
                if (saveSettings != null) {
                    saveSettings.run();
                }
                if (rebuildMaterials) {
                    MinecraftRuntime.rebuildTerrainForMaterialSettings();
                } else if (rebuildBlockLights) {
                    MinecraftRuntime.rebuildLoadedTerrain();
                }
            }
            this.minecraft.setScreen(new RtxSettingsScreen(parent, settings, saveSettings));
        }, Component.translatable("rtxremix.settings.resetAll.confirm.title"),
                Component.translatable("rtxremix.settings.resetAll.confirm.message")));
    }

    @Override
    public void onClose() {
        if (saveSettings != null) {
            saveSettings.run();
        }
        this.minecraft.setScreen(this.parent);
    }
}
