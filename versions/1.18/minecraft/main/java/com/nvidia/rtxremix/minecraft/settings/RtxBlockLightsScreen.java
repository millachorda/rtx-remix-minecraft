/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.TranslatableComponent;

/** Two-column editor for built-in block-light intensity multipliers. */
final class RtxBlockLightsScreen extends RtxOptionsSubScreen {

    private final RtxSettings settings;
    private final Runnable saveSettings;
    private final List<BlockLightMultiplierSlider> sliders = new ArrayList<>();

    RtxBlockLightsScreen(Screen parent, RtxSettings settings, Runnable saveSettings) {
        super(
                parent,
                Minecraft.getInstance().options,
                new TranslatableComponent("rtxremix.settings.blockLights.title"));
        this.settings = settings;
        this.saveSettings = saveSettings;
    }

    @Override
    @SuppressWarnings("unchecked")
    protected void addOptions() {
        sliders.clear();
        this.list.addSmall(
                new LabelWidget(
                        150,
                        20,
                        new TranslatableComponent("rtxremix.settings.blockLights.block")
                                .withStyle(ChatFormatting.BOLD),
                        this.font),
                new LabelWidget(
                        150,
                        20,
                        new TranslatableComponent("rtxremix.settings.blockLights.intensity")
                                .withStyle(ChatFormatting.BOLD),
                        this.font));

        for (RtxSetting<?> raw : settings.group(SettingGroup.BLOCK_LIGHTS)) {
            RtxSetting<Double> setting = (RtxSetting<Double>) raw;
            LabelWidget name =
                    new LabelWidget(150, 20, new TranslatableComponent(setting.labelKey()), this.font);
            name.setTooltip(new TranslatableComponent(setting.tooltipKey()));
            BlockLightMultiplierSlider slider = new BlockLightMultiplierSlider(setting);
            sliders.add(slider);
            this.list.addSmall(name, slider);
        }
    }

    @Override
    protected void addFooter() {
        this.addFooterButtons(
                new TipButton(98, new TranslatableComponent("rtxremix.settings.reset"),
                        new TranslatableComponent("rtxremix.settings.reset.tip"), button -> confirmReset()),
                new TipButton(98, CommonComponents.GUI_DONE, null, button -> onClose()));
    }

    private boolean commitPendingValues() {
        boolean changed = false;
        for (BlockLightMultiplierSlider slider : sliders) {
            changed |= slider.commit();
        }
        return changed;
    }

    private void confirmReset() {
        boolean pendingChanged = commitPendingValues();
        this.minecraft.setScreen(new ConfirmScreen(confirmed -> {
            boolean rebuild = pendingChanged;
            if (confirmed) {
                rebuild |= settings.hasOverrides(SettingGroup.BLOCK_LIGHTS);
                settings.resetGroup(SettingGroup.BLOCK_LIGHTS);
            }
            if (saveSettings != null) {
                saveSettings.run();
            }
            if (rebuild) {
                MinecraftRuntime.rebuildLoadedTerrain();
            }
            this.minecraft.setScreen(new RtxBlockLightsScreen(this.lastScreen, settings, saveSettings));
        }, new TranslatableComponent(
                        "rtxremix.settings.reset.confirm.title",
                        new TranslatableComponent("rtxremix.settings.blockLights.title")),
                new TranslatableComponent(
                        "rtxremix.settings.reset.confirm.message",
                        new TranslatableComponent("rtxremix.settings.blockLights.title"))));
    }

    @Override
    public void onClose() {
        boolean changed = commitPendingValues();
        if (saveSettings != null) {
            saveSettings.run();
        }
        if (changed) {
            MinecraftRuntime.rebuildLoadedTerrain();
        }
        this.minecraft.setScreen(this.lastScreen);
    }
}
