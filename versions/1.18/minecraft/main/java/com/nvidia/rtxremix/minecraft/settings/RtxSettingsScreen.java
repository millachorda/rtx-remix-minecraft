/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.nvidia.rtxremix.minecraft.input.RemixInputGate;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.TranslatableComponent;

/** Landing page for the categorized RTX Remix settings. */
public final class RtxSettingsScreen extends Screen {
    private static final int BODY_WIDTH = 204;
    private static final int ROW_STEP = 24;
    /** Space between the window's edge and what is in it. */
    private static final int PADDING = 12;
    /** Title, gap, then the buttons; and the gap that sets the last one and the footer apart. */
    private static final int TITLE_ROW = 18;
    private static final int GAP = 8;

    private final Screen parent;
    private final RtxSettings settings;
    private final Runnable saveSettings;
    private int top;
    private int bottom;

    public RtxSettingsScreen(Screen parent, RtxSettings settings, Runnable saveSettings) {
        super(new TranslatableComponent("rtxremix.settings.title"));
        this.parent = parent;
        this.settings = settings;
        this.saveSettings = saveSettings;
    }

    @Override
    protected void init() {
        List<TipButton> body = new ArrayList<>();
        for (SettingCategory category : SettingCategory.values()) {
            if (settings.category(category).isEmpty()) {
                continue;
            }
            body.add(new TipButton(
                    BODY_WIDTH,
                    new TranslatableComponent(category.labelKey()),
                    null,
                    button -> this.minecraft.setScreen(new RtxSettingsCategoryScreen(
                            this, settings, saveSettings, category))));
        }
        body.add(openRemixMenuButton());

        // Set apart from the categories because it leaves Minecraft's screens
        // for Remix's own menu rather than opening another page.
        int content = TITLE_ROW + body.size() * ROW_STEP + GAP + GAP + 20;
        top = (this.height - content) / 2;
        bottom = top + content;
        int y = top + TITLE_ROW;
        for (int i = 0; i < body.size(); i++) {
            this.addRenderableWidget(body.get(i).at(
                    (this.width - BODY_WIDTH) / 2,
                    y + i * ROW_STEP + (i == body.size() - 1 ? GAP : 0)));
        }

        this.addRenderableWidget(new TipButton(
                98,
                new TranslatableComponent("rtxremix.settings.resetAll"),
                new TranslatableComponent("rtxremix.settings.resetAll.tip"),
                button -> confirmReset()).at(this.width / 2 - 102, bottom - 20));
        this.addRenderableWidget(new TipButton(
                98, CommonComponents.GUI_DONE, null, button -> onClose())
                .at(this.width / 2 + 4, bottom - 20));
    }

    @Override
    public void render(PoseStack matrices, int mouseX, int mouseY, float tickDelta) {
        // In a world the window stands alone over the live picture, so a changed setting can be judged at once.
        if (this.minecraft.level == null) {
            this.renderBackground(matrices);
        }
        int left = this.width / 2 - BODY_WIDTH / 2 - PADDING;
        int right = this.width / 2 + BODY_WIDTH / 2 + PADDING;
        fill(matrices, left - 1, top - PADDING - 1, right + 1, bottom + PADDING + 1, 0xFF5A6378);
        fill(matrices, left, top - PADDING, right, bottom + PADDING, 0xF0141821);
        super.render(matrices, mouseX, mouseY, tickDelta);
        drawCenteredString(matrices, this.font, this.title, this.width / 2, top, 0xFFFFFF);
        Tooltips.render(this, matrices, mouseX, mouseY);
    }

    private TipButton openRemixMenuButton() {
        return new TipButton(
                BODY_WIDTH,
                new TranslatableComponent("rtxremix.settings.openRemixMenu"),
                new TranslatableComponent("rtxremix.settings.openRemixMenu.tip"),
                // Queued so the click that pressed this button finishes
                // dispatching before opening releases that same press.
                button -> this.minecraft.tell(() -> MinecraftRuntime.openRemixMenu(
                        RemixInputGate.Menu.GRAPHICS_SETTINGS)));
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
        }, new TranslatableComponent("rtxremix.settings.resetAll.confirm.title"),
                new TranslatableComponent("rtxremix.settings.resetAll.confirm.message")));
    }

    @Override
    public void onClose() {
        if (saveSettings != null) {
            saveSettings.run();
        }
        this.minecraft.setScreen(this.parent);
    }
}
