/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RtxSettingsUiTest {

    private static final int[][] WINDOWS = {
        {640, 480}, {854, 480}, {1280, 720}, {1920, 1080}, {2560, 1440}, {3440, 1440}, {5120, 1440}, {3840, 2160}};

    /** The GUI sizes Minecraft gives these windows at scales 1 to 4 and Auto. */
    private static List<int[]> guiSizes() {
        List<int[]> sizes = new ArrayList<>();
        sizes.add(new int[] {320, 240});
        for (int[] window : WINDOWS) {
            for (int setting = 0; setting <= 4; setting++) {
                int scale = 1;
                while (scale != setting && window[0] / (scale + 1) >= 320 && window[1] / (scale + 1) >= 240) {
                    scale++;
                }
                sizes.add(new int[] {(window[0] + scale - 1) / scale, (window[1] + scale - 1) / scale});
            }
        }
        return sizes;
    }

    private record Box(String text, int left, int top, int right, int bottom) {
        boolean overlaps(Box other) {
            return left < other.right && other.left < right && top < other.bottom && other.top < bottom;
        }
    }

    /** Keeps every drawn line of text, cut to the clip it was drawn under. */
    private static final class Recorder implements SettingsCanvas {
        final List<Box> texts = new ArrayList<>();
        private final Box floating;
        private int[] clip;

        /** @param floating a description that hides what is under it on purpose, or null */
        Recorder(Box floating) {
            this.floating = floating;
        }

        @Override
        public void fill(int left, int top, int right, int bottom, int argb) {
            assertTrue(left < right && top < bottom, "empty fill");
            if (floating != null && left == floating.left && right == floating.right && bottom == floating.bottom - 1) {
                texts.removeIf(floating::overlaps);
            }
        }

        @Override
        public void text(String text, int x, int y, int argb) {
            Box box = new Box(text, x, y, x + SettingsFixture.Font.WIDTHS.width(text) - 1, y + 8);
            if (clip != null) {
                assertTrue(box.left >= clip[0] && box.right <= clip[2], text + " is cut at the side");
                box = new Box(text, x, Math.max(y, clip[1]), box.right, Math.min(y + 8, clip[3]));
            }
            if (box.top < box.bottom) {
                texts.add(box);
            }
        }

        @Override
        public void clip(int left, int top, int right, int bottom) {
            clip = new int[] {left, top, right, bottom};
        }

        @Override
        public void unclip() {
            clip = null;
        }
    }

    private static void openPage(SettingsFixture game, SettingCategory page) {
        for (int i = 0; i < SettingCategory.values().length; i++) {
            game.ui.keyPressed(RtxSettingsUi.Key.PAGE_UP);
        }
        while (game.ui.page() != page) {
            game.ui.keyPressed(RtxSettingsUi.Key.PAGE_DOWN);
        }
        while (!game.ui.focused().id.equals("page." + page)) {
            game.ui.keyPressed(RtxSettingsUi.Key.TAB);
        }
    }

    private static RtxSettingsUi.Item item(SettingsFixture game, String id) {
        return game.ui.items().stream().filter(item -> item.id.equals(id)).findFirst().orElseThrow();
    }

    @ParameterizedTest
    @ValueSource(strings = {"en_us", "es_es"})
    void nothingOverlapsOrIsCutAtAnyScaleAndSize(String locale) {
        SettingsFixture game = new SettingsFixture(locale);
        for (int[] size : guiSizes()) {
            game.ui.resize(size[0], size[1]);
            for (SettingCategory page : SettingCategory.values()) {
                openPage(game, page);
                String where = locale + " " + size[0] + "x" + size[1] + " " + page + " ";
                checkItems(game, size, where);
                // Tab through everything, so each row is drawn scrolled into view with its description.
                for (int i = 0; i < game.ui.items().size(); i++) {
                    game.ui.keyPressed(RtxSettingsUi.Key.TAB);
                    game.now += 1_000_000_000L;
                    checkPicture(game, size, where + game.ui.focused().id + " ");
                }
            }
        }
    }

    private static void checkItems(SettingsFixture game, int[] size, String where) {
        RtxSettingsUi ui = game.ui;
        assertTrue(ui.panelX >= 0 && ui.panelX + ui.panelWidth <= size[0]
                && ui.panelY >= 0 && ui.panelY + ui.panelHeight <= size[1], where + "panel off screen");
        List<RtxSettingsUi.Item> items = ui.items();
        for (RtxSettingsUi.Item a : items) {
            assertTrue(a.x >= ui.panelX && a.x + a.width <= ui.panelX + ui.panelWidth, where + a.id + " sticks out");
            if (!a.isRow()) {
                assertTrue(a.y >= ui.panelY && a.y + a.height <= ui.panelY + ui.panelHeight,
                        where + a.id + " sticks out");
            }
            for (RtxSettingsUi.Item b : items) {
                if (a != b && a.isRow() == b.isRow()) {
                    assertFalse(a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height
                            && b.y < a.y + a.height, where + a.id + " overlaps " + b.id);
                }
            }
            for (String line : a.lines) {
                assertTrue(game.width(line) <= a.width, where + a.id + " is cut");
            }
        }
    }

    private static void checkPicture(SettingsFixture game, int[] size, String where) {
        RtxSettingsUi ui = game.ui;
        RtxSettingsUi.Item focused = ui.focused();
        ui.draw(new Recorder(null)); // brings the list to its new scroll position
        int[] tip = ui.descriptionBox(focused);
        Box tipBox = new Box("description", tip[0], tip[1], tip[2], tip[3]);
        Recorder picture = new Recorder(ui.floating ? tipBox : null);
        ui.draw(picture);
        assertEquals(ui.descriptionHeight(focused), tip[3] - tip[1], where + "description is cut");
        assertTrue(tip[0] >= 0 && tip[1] >= 0 && tip[2] <= size[0] && tip[3] <= size[1],
                where + "description off screen");
        int top = focused.isRow() ? ui.listTop + focused.y - ui.scroll() : focused.y;
        if (focused.isRow()) {
            assertTrue(top >= ui.listTop && top + focused.height <= ui.listBottom, where + "not scrolled into view");
        }
        assertFalse(tipBox.overlaps(new Box("", focused.x, top, focused.x + focused.width, top + focused.height)),
                where + "description covers its own control");
        for (int i = 0; i < picture.texts.size(); i++) {
            Box a = picture.texts.get(i);
            assertTrue(a.left >= 0 && a.right <= size[0] && a.top >= 0 && a.bottom <= size[1],
                    where + a.text + " off screen");
            for (int j = i + 1; j < picture.texts.size(); j++) {
                Box b = picture.texts.get(j);
                assertFalse(a.overlaps(b), where + a.text + " overlaps " + b.text);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en_us", "es_es"})
    void rowsKeepTheirValuesApartFromTheirLabels(String locale) {
        SettingsFixture game = new SettingsFixture(locale);
        for (int[] size : guiSizes()) {
            game.ui.resize(size[0], size[1]);
            for (SettingCategory page : SettingCategory.values()) {
                openPage(game, page);
                for (RtxSettingsUi.Item row : game.ui.items()) {
                    if (row.setting == null
                            || RtxOptionFactory.control(row.setting) != RtxOptionFactory.Control.SLIDER) {
                        continue;
                    }
                    for (int i = 0; i <= 200; i++) {
                        String value = RtxOptionFactory.valueText(game, row.setting,
                                RtxOptionFactory.valueAt(row.setting, i / 200.0));
                        assertTrue(game.width(value) <= row.controlWidth, row.id + " " + value);
                    }
                    for (String line : row.lines) {
                        assertTrue(row.x + 6 + game.width(line) < row.controlX, row.id + " " + line);
                    }
                }
            }
        }
    }

    @Test
    void everySettingShowsOnceAndEveryPageIsReachable() {
        SettingsFixture game = new SettingsFixture("en_us");
        game.ui.resize(427, 240);
        List<String> shown = new ArrayList<>();
        for (SettingCategory page : SettingCategory.values()) {
            openPage(game, page);
            game.ui.items().stream().filter(item -> item.setting != null).forEach(item -> shown.add(item.id));
        }
        assertEquals(new HashSet<>(shown).size(), shown.size());
        assertEquals(game.settings.all().size(), shown.size());
    }

    @Test
    void aSettingRegisteredLaterNeedsNoScreenCode() {
        SettingsFixture game = new SettingsFixture("en_us");
        String[] names = {"options.off", "options.on", "options.framerateLimit.max"};
        RtxSetting<Integer> wind = RtxSetting.ofInt("wind", SettingGroup.HELD_LIGHTS,
                "rtxremix.setting.light.reach", "rtxremix.setting.light.reach.tip", 0, 2, 1, () -> 1, v -> { })
                .withImpact(PerformanceImpact.LOW).withValueNames(names);
        RtxSettingsUi ui = new RtxSettingsUi(new RtxSettings(List.of(wind)), game, () -> game.now);
        ui.resize(427, 240);
        ui.keyPressed(RtxSettingsUi.Key.RIGHT);
        RtxSettingsUi.Item row = ui.items().stream().filter(item -> item.setting == wind).findFirst().orElseThrow();
        assertEquals(RtxOptionFactory.Control.CHOICE, RtxOptionFactory.control(row.setting));
        assertEquals(PerformanceImpact.LOW, RtxOptionFactory.impact(wind));
        assertTrue(ui.narration().startsWith("Light Reach: ON. Default: ON. FPS impact: low"), ui.narration());
    }

    @Test
    void arrowsAloneAndTabAloneReachEveryControlOfAPage() {
        SettingsFixture game = new SettingsFixture("es_es");
        game.ui.resize(427, 240);
        for (SettingCategory page : SettingCategory.values()) {
            openPage(game, page);
            Set<String> controls = new HashSet<>();
            game.ui.items().stream().filter(item -> item.kind != RtxSettingsUi.Kind.PAGE)
                    .forEach(item -> controls.add(item.id));

            Set<String> tabbed = new HashSet<>();
            for (int i = 0; i <= controls.size(); i++) {
                game.ui.keyPressed(RtxSettingsUi.Key.TAB);
                tabbed.add(game.ui.focused().id);
            }
            assertTrue(tabbed.containsAll(controls), page + " by Tab");
            game.ui.keyPressed(RtxSettingsUi.Key.BACK_TAB);

            openPage(game, page);
            Set<String> visited = new HashSet<>();
            press(game, visited, RtxSettingsUi.Key.RIGHT);
            press(game, visited, RtxSettingsUi.Key.UP);
            for (int i = 0; i < controls.size(); i++) {
                press(game, visited, RtxSettingsUi.Key.DOWN);
            }
            for (int i = 0; i < 2; i++) {
                press(game, visited, RtxSettingsUi.Key.RIGHT);
            }
            for (int i = 0; i < 3; i++) {
                press(game, visited, RtxSettingsUi.Key.LEFT);
            }
            assertTrue(visited.containsAll(controls), page + " by arrows, saw " + visited);
            press(game, visited, RtxSettingsUi.Key.UP);
            assertEquals("page." + page, game.ui.focused().id);
        }
    }

    private static void press(SettingsFixture game, Set<String> visited, RtxSettingsUi.Key key) {
        game.ui.keyPressed(key);
        visited.add(game.ui.focused().id);
    }

    @Test
    void draggingASliderPreviewsLiveAndUndoGoesBack() {
        SettingsFixture game = new SettingsFixture("en_us");
        game.ui.resize(960, 540);
        openPage(game, SettingCategory.IMAGE);
        RtxSettingsUi.Item shadows = item(game, "post.shadows");
        int y = game.ui.listTop + shadows.y + 10;

        game.ui.mousePressed(shadows.controlX + shadows.controlWidth, y);
        assertEquals(5.0, game.live.get("post.shadows"));
        game.ui.mouseMoved(0, 0);
        assertEquals(-5.0, game.live.get("post.shadows"));
        game.ui.released();
        game.ui.mouseMoved(900, 0);
        assertEquals(-5.0, game.live.get("post.shadows"));
        assertFalse(game.calls.contains("save"));

        RtxSettingsUi.Item undo = item(game, "rtxremix.settings.undo");
        game.ui.mousePressed(undo.x + 2, undo.y + 2);
        assertEquals(1.0, game.live.get("post.shadows"));
        assertFalse(game.calls.contains("save"));
    }

    @Test
    void closingUndoesWhatWasNotAppliedAndKeepsWhatWas() {
        SettingsFixture game = new SettingsFixture("en_us");
        game.ui.resize(960, 540);
        openPage(game, SettingCategory.PERFORMANCE);
        RtxSettingsUi.Item fade = item(game, "dist.autoFade");
        RtxSettingsUi.Item cull = item(game, "terrain.occlusionCull");
        game.ui.mousePressed(fade.x + 5, game.ui.listTop + fade.y + 5);
        RtxSettingsUi.Item apply = item(game, "rtxremix.settings.apply");
        game.ui.mousePressed(apply.x + 2, apply.y + 2);
        assertTrue(game.calls.contains("save"));
        game.ui.mousePressed(cull.x + 5, game.ui.listTop + cull.y + 5);
        assertEquals(false, game.live.get("terrain.occlusionCull"));

        game.ui.keyPressed(RtxSettingsUi.Key.CLOSE);
        game.ui.dispose();
        assertEquals(false, game.live.get("dist.autoFade"));
        assertEquals(true, game.live.get("terrain.occlusionCull"));
        assertEquals(1, game.calls.stream().filter("save"::equals).count());
        assertEquals(1, game.calls.stream().filter("close"::equals).count());
    }

    @Test
    void holdingCompareTurnsRtxOffOnceAndAlwaysBackOn() {
        SettingsFixture game = new SettingsFixture("en_us");
        game.ui.resize(427, 240);
        RtxSettingsUi.Item compare = item(game, "compare");

        game.ui.mousePressed(compare.x + 2, compare.y + 2);
        game.ui.tick();
        game.ui.released();
        assertEquals(List.of(), game.calls, "a click is not a hold");

        game.ui.mousePressed(compare.x + 2, compare.y + 2);
        game.now += 200_000_000L;
        game.ui.tick();
        game.ui.tick();
        assertEquals(List.of("rtx false"), game.calls);
        game.ui.dispose();
        assertEquals(List.of("rtx false", "rtx true"), game.calls);

        SettingsFixture menu = new SettingsFixture("en_us");
        menu.inWorld = false;
        menu.ui.resize(427, 240);
        menu.ui.keyPressed(RtxSettingsUi.Key.BACK_TAB);
        assertEquals("compare", menu.ui.focused().id);
        menu.ui.keyPressed(RtxSettingsUi.Key.ACTIVATE);
        menu.now += 200_000_000L;
        menu.ui.tick();
        menu.ui.released();
        assertEquals(List.of(), menu.calls, "nothing to compare outside a world");
    }

    @Test
    void theNarratorHearsNameValueAndDescription() {
        SettingsFixture game = new SettingsFixture("en_us");
        game.ui.resize(427, 240);
        game.ui.keyPressed(RtxSettingsUi.Key.RIGHT);
        assertTrue(game.ui.narration().startsWith("Profile: Auto. Auto for RTX 5090 Laptop GPU: Ultra. Default: Auto"),
                game.ui.narration());
        assertFalse(game.ui.narrationUsage().isEmpty());
    }
}
