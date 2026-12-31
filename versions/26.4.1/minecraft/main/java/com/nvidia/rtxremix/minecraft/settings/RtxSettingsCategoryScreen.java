/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Native options list for one RTX settings category. */
final class RtxSettingsCategoryScreen extends OptionsSubScreen {

    private final RtxSettings settings;
    private final Runnable saveSettings;
    private final SettingCategory category;
    private Button profileButton;
    private PerformanceProfile shownProfile;

    RtxSettingsCategoryScreen(
            Screen parent,
            RtxSettings settings,
            Runnable saveSettings,
            SettingCategory category) {
        super(parent, Minecraft.getInstance().options, Component.translatable(category.labelKey()));
        this.settings = settings;
        this.saveSettings = saveSettings;
        this.category = category;
    }

    @Override
    protected void addOptions() {
        for (SettingGroup group : SettingGroup.values()) {
            if (group.category() != category) {
                continue;
            }
            List<RtxSetting<?>> groupSettings = settings.group(group);
            if (groupSettings.isEmpty()) {
                continue;
            }
            if (opensSubscreen(group)) {
                this.list.addSmall(
                        new StringWidget(
                                150,
                                20,
                                Component.translatable(group.labelKey()).withStyle(ChatFormatting.BOLD),
                                this.font),
                        Button.builder(
                                        Component.translatable("rtxremix.settings.configure"),
                                        button -> this.minecraft.gui.setScreen(
                                                new RtxBlockLightsScreen(
                                                        this, settings, saveSettings)))
                                .width(150)
                                .build());
                continue;
            }

            StringWidget header = new StringWidget(
                    310,
                    20,
                    Component.translatable(group.labelKey()).withStyle(ChatFormatting.BOLD),
                    this.font);
            this.list.addSmall(header, null);

            List<OptionInstance<?>> options = new ArrayList<>();
            for (RtxSetting<?> setting : groupSettings) {
                if (PerformanceProfile.SETTING_ID.equals(setting.id())) {
                    addProfileRow();
                    continue;
                }
                options.add(RtxOptionFactory.toOption(setting));
            }
            if (options.isEmpty()) {
                continue;
            }
            if (fullWidthRows(group)) {
                options.forEach(this.list::addBig);
            } else {
                this.list.addSmall(options.toArray(new OptionInstance<?>[0]));
            }
        }
    }

    /**
     * The profile row: a full-width button that cycles Auto, Low, Medium, High, Ultra. A click
     * applies the next profile's bundle once and reopens this page, so every row below shows
     * the values it set. Custom is never chosen here; it is what a hand edit leaves.
     */
    private void addProfileRow() {
        PerformanceProfiles profiles = settings.performanceProfiles();
        if (profiles == null) {
            return;
        }
        shownProfile = profiles.selected();
        profileButton = Button.builder(profileMessage(profiles), button -> cycleProfile(profiles))
                .tooltip(profileTooltip(profiles))
                .width(310)
                .build();
        this.list.addBig(profileButton);
    }

    @SuppressWarnings("unchecked")
    private void cycleProfile(PerformanceProfiles profiles) {
        PerformanceProfile next = nextProfile(profiles.selected());
        // Commit pending slider values first, so they do not land over the new bundle.
        this.list.applyUnsavedChanges();
        ((RtxSetting<Integer>) settings.byId(PerformanceProfile.SETTING_ID)).apply(next.ordinal());
        if (saveSettings != null) {
            saveSettings.run();
        }
        this.minecraft.gui.setScreen(
                new RtxSettingsCategoryScreen(this.lastScreen, settings, saveSettings, category));
    }

    static PerformanceProfile nextProfile(PerformanceProfile current) {
        return switch (current) {
            case AUTO -> PerformanceProfile.LOW;
            case LOW -> PerformanceProfile.MEDIUM;
            case MEDIUM -> PerformanceProfile.HIGH;
            case HIGH -> PerformanceProfile.ULTRA;
            case ULTRA, CUSTOM -> PerformanceProfile.AUTO;
        };
    }

    private static Component profileMessage(PerformanceProfiles profiles) {
        PerformanceProfile selected = profiles.selected();
        Component value = selected == PerformanceProfile.AUTO
                ? Component.translatable("rtxremix.settings.value.profile.autoResolved",
                        Component.translatable(profileValueKey(profiles.effective())))
                : Component.translatable(profileValueKey(selected));
        return Component.translatable("rtxremix.setting.performance.profile")
                .append(": ").append(value);
    }

    static String profileValueKey(PerformanceProfile profile) {
        return "rtxremix.settings.value.profile." + profile.id();
    }

    private static Tooltip profileTooltip(PerformanceProfiles profiles) {
        String gpu = com.nvidia.rtxremix.minecraft.RemixSupport.gpuName();
        return Tooltip.create(CommonComponents.joinLines(
                Component.translatable("rtxremix.setting.performance.profile.tip"),
                Component.translatable("rtxremix.settings.profile.detected",
                        gpu.isEmpty() ? Component.translatable("rtxremix.settings.profile.unknownGpu")
                                : Component.literal(gpu),
                        Component.translatable(profileValueKey(
                                RtxSettingsFactory.autoProfile())))));
    }

    @Override
    public void tick() {
        super.tick();
        PerformanceProfiles profiles = settings.performanceProfiles();
        if (profileButton != null && profiles != null && profiles.selected() != shownProfile) {
            shownProfile = profiles.selected();
            profileButton.setMessage(profileMessage(profiles));
        }
    }

    @Override
    protected void addFooter() {
        LinearLayout footer = LinearLayout.horizontal().spacing(8);
        footer.addChild(Button.builder(
                        Component.translatable("rtxremix.settings.reset"), button -> confirmReset())
                .tooltip(Tooltip.create(Component.translatable("rtxremix.settings.reset.tip")))
                .width(98)
                .build());
        footer.addChild(Button.builder(CommonComponents.GUI_DONE, button -> onClose()).width(98).build());
        this.layout.addToFooter(footer);
    }

    private void confirmReset() {
        this.minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) {
                resetCurrentScreen();
                if (saveSettings != null) {
                    saveSettings.run();
                }
                if (commitTerrainEmission()) {
                    MinecraftRuntime.rebuildTerrainForMaterialSettings();
                }
                this.minecraft.gui.setScreen(
                        new RtxSettingsCategoryScreen(
                                this.lastScreen, settings, saveSettings, category));
            } else {
                this.minecraft.gui.setScreen(this);
            }
        }, Component.translatable("rtxremix.settings.reset.confirm.title",
                        Component.translatable(category.labelKey())),
                Component.translatable("rtxremix.settings.reset.confirm.message",
                        Component.translatable(category.labelKey()))));
    }

    private void resetCurrentScreen() {
        // The profile group last, so the bundle of its default (Auto) is what the
        // other groups' settings end on.
        List<SettingGroup> groups = new ArrayList<>(resettableGroups(category));
        if (groups.remove(SettingGroup.PERFORMANCE_PROFILE)) {
            groups.add(SettingGroup.PERFORMANCE_PROFILE);
        }
        for (SettingGroup group : groups) {
            settings.resetGroup(group);
        }
    }

    static List<SettingGroup> resettableGroups(SettingCategory category) {
        List<SettingGroup> groups = new ArrayList<>();
        for (SettingGroup group : SettingGroup.values()) {
            if (group.category() == category && !opensSubscreen(group)) {
                groups.add(group);
            }
        }
        return List.copyOf(groups);
    }

    private static boolean opensSubscreen(SettingGroup group) {
        return group == SettingGroup.BLOCK_LIGHTS;
    }

    private static boolean fullWidthRows(SettingGroup group) {
        return group == SettingGroup.FRAMERATE;
    }

    private boolean commitTerrainEmission() {
        BlockTextureManager textures = BlockTextureManager.get();
        return category == SettingCategory.MATERIALS
                && textures != null
                && textures.commitTerrainEmissionMultiplier();
    }

    @Override
    public void onClose() {
        if (this.list != null) {
            this.list.applyUnsavedChanges();
        }
        if (saveSettings != null) {
            saveSettings.run();
        }
        if (commitTerrainEmission()) {
            MinecraftRuntime.rebuildTerrainForMaterialSettings();
        }
        this.minecraft.gui.setScreen(this.lastScreen);
    }
}
