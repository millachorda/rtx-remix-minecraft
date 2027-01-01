/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * The RTX Remix settings screen: layout, input, scrolling and animation, in GUI pixels and
 * without any Minecraft type. Its pages and rows come from the {@link RtxSettings} registry, so a
 * newly registered setting shows up by itself. Each version's {@code RtxSettingsScreen} forwards
 * input and supplies the {@link SettingsHost} and {@link SettingsCanvas}.
 */
public final class RtxSettingsUi {

    /** The keys the screen understands. */
    public enum Key { UP, DOWN, LEFT, RIGHT, TAB, BACK_TAB, PAGE_UP, PAGE_DOWN, ACTIVATE, CLOSE }

    enum Kind { PAGE, COMPARE, RESET, SETTING, REMIX_MENU, RESET_ALL, APPLY, UNDO, CLOSE }

    /** One thing that can be pointed at or focused. Rows are placed relative to the unscrolled list. */
    static final class Item {
        final Kind kind;
        final String id;
        final SettingCategory page;
        final RtxSetting<?> setting;
        final List<String> lines;
        int x;
        int y;
        int width;
        int height;
        /** The control at the right of a row; the segments of the profile row lie inside it. */
        int controlX;
        int controlWidth;
        int[] segmentEnds = {};

        private Item(Kind kind, String id, SettingCategory page, RtxSetting<?> setting, List<String> lines) {
            this.kind = kind;
            this.id = id;
            this.page = page;
            this.setting = setting;
            this.lines = lines;
        }

        boolean isRow() {
            return kind == Kind.SETTING || kind == Kind.REMIX_MENU || kind == Kind.RESET_ALL;
        }

        boolean isFooter() {
            return kind == Kind.APPLY || kind == Kind.UNDO || kind == Kind.CLOSE;
        }

        private RtxOptionFactory.Control control() {
            return RtxOptionFactory.control(setting);
        }
    }

    static final int LINE = 9;

    private static final int PANEL = 0xDB10131B;
    private static final int SIDEBAR = 0x38000000;
    private static final int LINE_COLOR = 0x20F2EFE6;
    private static final int ROW = 0x10F2EFE6;
    private static final int HOVER = 0x1CF2EFE6;
    private static final int TRACK = 0x48F2EFE6;
    private static final int TEXT = 0xFFF2EFE6;
    private static final int MUTED = 0xFFB4B4B8;
    private static final int DISABLED = 0xFF74767E;
    private static final int ACCENT = 0xFFFFB64D;
    private static final int INK = 0xFF10131B;

    private static final int HEADER_HEIGHT = 20;
    private static final int FOOTER_HEIGHT = 24;
    private static final int ROW_PADDING = 6;
    private static final int GROUP_GAP = 6;
    /** The least room for a description beside the panel; without it, one floats over the rows. */
    private static final int MIN_SIDE_WIDTH = 124;
    private static final int MIN_CONTENT_WIDTH = 180;
    private static final long OPEN_NANOS = 160_000_000L;
    /** A shorter press is a click, not worth rebuilding the terrain twice for. */
    private static final long COMPARE_NANOS = 150_000_000L;
    private static final long FLOATING_TIP_NANOS = 400_000_000L;

    private final RtxSettings settings;
    private final SettingsHost host;
    private final SettingsSession session;
    private final LongSupplier clock;
    private final List<Item> items = new ArrayList<>();
    private final Map<String, Float> glow = new HashMap<>();

    private SettingCategory page;
    private int screenWidth;
    private int screenHeight;
    int panelX;
    int panelY;
    int panelWidth;
    int panelHeight;
    int sidebarWidth;
    int listTop;
    int listBottom;
    /** The width of the description box, beside the panel or, when {@link #floating}, over it. */
    int tipWidth;
    boolean floating;
    private int listHeight;

    private double scrollTarget;
    private double scrollShown;
    private double mouseX = -1;
    private double mouseY = -1;
    private Item focused;
    private boolean keyboard;
    private Item dragged;
    private boolean draggingScroll;
    private Item hovered;
    private long hoveredSince;
    private long compareSince;
    private boolean comparing;
    private boolean disposed;

    private long openedAt;
    private long lastFrame;
    private long fpsSince;
    private int fpsFrames;
    private int fps;

    public RtxSettingsUi(RtxSettings settings, SettingsHost host) {
        this(settings, host, System::nanoTime);
    }

    RtxSettingsUi(RtxSettings settings, SettingsHost host, LongSupplier clock) {
        this.settings = settings;
        this.host = host;
        this.clock = clock;
        this.session = new SettingsSession(settings, host);
        this.page = pages().get(0);
    }

    // --- Layout ---------------------------------------------------------------------------------

    /** Lays the screen out again: on opening, on a new window size, GUI scale or language. */
    public void resize(int width, int height) {
        screenWidth = width;
        screenHeight = height;
        String focus = focused == null ? null : focused.id;
        items.clear();
        dragged = null;
        hovered = null;

        int margin = width < 500 || height < 300 ? 6 : 12;
        int available = width - 2 * margin;
        List<SettingCategory> pages = pages();
        sidebarWidth = 64;
        for (SettingCategory category : pages) {
            sidebarWidth = Math.max(sidebarWidth, host.width(host.text(category.labelKey())) + 16);
        }
        sidebarWidth = Math.min(sidebarWidth, Math.max(64, available / 3));

        int beside = available - margin - sidebarWidth;
        floating = beside < MIN_CONTENT_WIDTH + MIN_SIDE_WIDTH;
        int contentWidth;
        if (floating) {
            contentWidth = Math.min(340, available - sidebarWidth);
            tipWidth = Math.min(sidebarWidth + contentWidth - 16, 300);
        } else {
            tipWidth = Math.max(MIN_SIDE_WIDTH, Math.min(230, beside * 2 / 5));
            contentWidth = Math.min(340, beside - tipWidth);
        }
        panelX = margin;
        panelWidth = sidebarWidth + contentWidth;
        panelHeight = Math.min(height - 2 * margin, 380);
        panelY = (height - panelHeight) / 2;
        listTop = panelY + 2 * HEADER_HEIGHT;
        listBottom = panelY + panelHeight - FOOTER_HEIGHT;

        layOutSidebar(pages);
        layOutRows(contentWidth);
        layOutButtons(contentWidth);

        focused = byId(focus);
        if (focused == null) {
            focused = selectedPage();
        }
        scrollTo(scrollTarget);
        scrollShown = scrollTarget;
    }

    private void layOutSidebar(List<SettingCategory> pages) {
        int y = panelY + HEADER_HEIGHT + 3;
        for (SettingCategory category : pages) {
            Item item = new Item(Kind.PAGE, "page." + category, category, null,
                    wrap(host.text(category.labelKey()), sidebarWidth - 14));
            place(item, panelX, y, sidebarWidth, item.lines.size() * LINE + 8);
            y += item.height;
        }
        Item compare = new Item(Kind.COMPARE, "compare", null, null,
                wrap(host.text("rtxremix.settings.compare"), sidebarWidth - 16));
        int height = compare.lines.size() * LINE + 7;
        place(compare, panelX + 4, panelY + panelHeight - height - 4, sidebarWidth - 8, height);
    }

    private void layOutRows(int contentWidth) {
        int x = panelX + sidebarWidth + 6;
        int width = contentWidth - 14;
        int y = 0;
        for (List<RtxSetting<?>> group : groups(page)) {
            for (RtxSetting<?> setting : group) {
                y = layOutSetting(setting, x, y, width);
            }
            y += GROUP_GAP;
        }
        if (page == SettingCategory.ADVANCED) {
            y = layOutAction(Kind.REMIX_MENU, "rtxremix.settings.openRemixMenu", x, y, width);
            y = layOutAction(Kind.RESET_ALL, "rtxremix.settings.resetAll", x, y, width) + GROUP_GAP;
        }
        listHeight = Math.max(0, y - GROUP_GAP);
    }

    private int layOutSetting(RtxSetting<?> setting, int x, int y, int width) {
        RtxOptionFactory.Control control = RtxOptionFactory.control(setting);
        String label = host.text(setting.labelKey());
        int inner = width - 2 * ROW_PADDING;
        int controlWidth;
        switch (control) {
            case PROFILE:
                controlWidth = inner;
                break;
            case TOGGLE:
                controlWidth = 20;
                break;
            case CHOICE:
                controlWidth = 0;
                for (String name : RtxOptionFactory.valueNames(setting)) {
                    controlWidth = Math.max(controlWidth, host.width(host.text(name)));
                }
                controlWidth += 20;
                break;
            default:
                controlWidth = Math.max(66, Math.min(110, inner * 2 / 5));
                for (int i = 0; i <= 8; i++) {
                    controlWidth = Math.max(controlWidth, host.width(RtxOptionFactory.valueText(
                            host, setting, RtxOptionFactory.valueAt(setting, i / 8.0))));
                }
                break;
        }
        int labelWidth = control == RtxOptionFactory.Control.PROFILE ? inner / 2 : inner - controlWidth - 6;
        Item item = new Item(Kind.SETTING, setting.id(), null, setting, wrap(label, labelWidth));
        int height = Math.max(20, item.lines.size() * LINE + 5);
        if (control == RtxOptionFactory.Control.PROFILE) {
            height += 17;
            item.segmentEnds = segments(inner);
        }
        place(item, x, y, width, height);
        item.controlWidth = controlWidth;
        item.controlX = x + width - ROW_PADDING - controlWidth;
        return y + height + 1;
    }

    private int layOutAction(Kind kind, String key, int x, int y, int width) {
        Item item = new Item(kind, key, null, null, wrap(host.text(key), width - 2 * ROW_PADDING - 14));
        place(item, x, y, width, Math.max(20, item.lines.size() * LINE + 5));
        return y + item.height + 1;
    }

    /** The right edges of the profile segments, each as wide as its name plus an equal share. */
    private int[] segments(int width) {
        int count = PerformanceProfile.ULTRA.ordinal() + 1;
        int[] ends = new int[count];
        int names = 0;
        for (int i = 0; i < count; i++) {
            names += host.width(profileName(i));
        }
        int used = 0;
        for (int i = 0; i < count; i++) {
            used += host.width(profileName(i));
            ends[i] = used + (width - names) * (i + 1) / count;
        }
        return ends;
    }

    private void layOutButtons(int contentWidth) {
        int x = panelX + sidebarWidth + 6;
        int width = contentWidth - 12;
        String resetLabel = host.text("rtxremix.settings.reset");
        Item reset = new Item(Kind.RESET, "reset", null, null, List.of(resetLabel));
        int resetWidth = host.width(resetLabel) + 8;
        place(reset, x + width - resetWidth, panelY + HEADER_HEIGHT + 3, resetWidth, 14);
        Kind[] kinds = {Kind.APPLY, Kind.UNDO, Kind.CLOSE};
        String[] keys = {"rtxremix.settings.apply", "rtxremix.settings.undo", "rtxremix.settings.close"};
        for (int i = 0; i < 3; i++) {
            Item button = new Item(kinds[i], keys[i], null, null, List.of(host.text(keys[i])));
            int left = x + (width + 4) * i / 3;
            place(button, left, panelY + panelHeight - 20, x + (width + 4) * (i + 1) / 3 - 4 - left, 16);
        }
    }

    private void place(Item item, int x, int y, int width, int height) {
        item.x = x;
        item.y = y;
        item.width = width;
        item.height = height;
        items.add(item);
    }

    /** Breaks text into lines that fit, at spaces or, for a word that is too long, inside it. */
    private List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : text.split(" ")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (host.width(longer) <= width) {
                line = longer;
                continue;
            }
            if (!line.isEmpty()) {
                lines.add(line);
            }
            line = word;
            while (host.width(line) > width && line.codePointCount(0, line.length()) > 1) {
                int end = line.length();
                do {
                    end = line.offsetByCodePoints(end, -1);
                } while (end > line.offsetByCodePoints(0, 1) && host.width(line.substring(0, end)) > width);
                lines.add(line.substring(0, end));
                line = line.substring(end);
            }
        }
        lines.add(line);
        return lines;
    }

    private List<SettingCategory> pages() {
        List<SettingCategory> pages = new ArrayList<>();
        for (SettingCategory category : SettingCategory.values()) {
            if (category == SettingCategory.ADVANCED || !groups(category).isEmpty()) {
                pages.add(category);
            }
        }
        return pages;
    }

    private List<List<RtxSetting<?>>> groups(SettingCategory category) {
        List<List<RtxSetting<?>>> groups = new ArrayList<>();
        for (SettingGroup group : SettingGroup.values()) {
            if (group.category() != category) {
                continue;
            }
            List<RtxSetting<?>> members = new ArrayList<>();
            for (RtxSetting<?> setting : settings.all()) {
                if (RtxOptionFactory.group(setting) == group) {
                    members.add(setting);
                }
            }
            if (!members.isEmpty()) {
                groups.add(members);
            }
        }
        return groups;
    }

    List<Item> items() {
        return items;
    }

    Item focused() {
        return focused;
    }

    SettingCategory page() {
        return page;
    }

    int scroll() {
        return (int) Math.round(scrollShown);
    }

    private Item byId(String id) {
        for (Item item : items) {
            if (item.id.equals(id)) {
                return item;
            }
        }
        return null;
    }

    private Item selectedPage() {
        return byId("page." + page);
    }

    private List<Item> rows() {
        List<Item> rows = new ArrayList<>();
        for (Item item : items) {
            if (item.isRow()) {
                rows.add(item);
            }
        }
        return rows;
    }

    // --- Input ----------------------------------------------------------------------------------

    public void mouseMoved(double x, double y) {
        if (x == mouseX && y == mouseY) {
            return;
        }
        mouseX = x;
        mouseY = y;
        keyboard = false;
        if (dragged != null) {
            slideTo(x);
        } else if (draggingScroll) {
            int view = listBottom - listTop;
            scrollTo((y - listTop - view * view / 2.0 / listHeight) * listHeight / view);
            scrollShown = scrollTarget;
        }
    }

    public boolean mousePressed(double x, double y) {
        mouseMoved(x, y);
        keyboard = false;
        int right = panelX + panelWidth;
        if (maxScroll() > 0 && x >= right - 7 && x < right && y >= listTop && y < listBottom) {
            draggingScroll = true;
            return true;
        }
        Item item = itemAt(x, y);
        if (item == null) {
            return false;
        }
        focused = item;
        if (item.kind == Kind.COMPARE) {
            compareSince = clock.getAsLong();
        } else if (item.kind == Kind.SETTING && item.control() == RtxOptionFactory.Control.SLIDER) {
            if (x >= item.controlX - 4) {
                dragged = item;
                slideTo(x);
            }
        } else if (item.kind == Kind.SETTING && item.control() == RtxOptionFactory.Control.PROFILE) {
            for (int i = 0; i < item.segmentEnds.length; i++) {
                if (x < item.controlX + item.segmentEnds[i]) {
                    edit(item.setting, i);
                    break;
                }
            }
        } else if (item.kind == Kind.SETTING && item.control() == RtxOptionFactory.Control.CHOICE) {
            boolean back = x >= item.controlX && x < item.controlX + 10;
            edit(item.setting, RtxOptionFactory.step(item.setting, session.value(item.setting), back ? -1 : 1));
        } else {
            activate(item);
        }
        return true;
    }

    /** Ends a drag or a comparison: on releasing the button or key, or when the window loses focus. */
    public void released() {
        draggingScroll = false;
        if (dragged != null) {
            dragged = null;
            session.settle();
        }
        compareSince = 0;
        if (comparing) {
            comparing = false;
            host.setRtxEnabled(true);
        }
    }

    public void scrolled(double amount) {
        scrollTo(scrollTarget - amount * 24);
    }

    /** Handles a key press; false when the screen has no use for it. */
    public boolean keyPressed(Key key) {
        keyboard = true;
        switch (key) {
            case CLOSE:
                close();
                return true;
            case TAB:
                tab(1);
                return true;
            case BACK_TAB:
                tab(-1);
                return true;
            case PAGE_UP:
                turnPage(-1);
                return true;
            case PAGE_DOWN:
                turnPage(1);
                return true;
            case ACTIVATE:
                if (focused.kind == Kind.COMPARE) {
                    // The key repeats while held; only the first press starts the comparison.
                    compareSince = compareSince == 0 ? clock.getAsLong() : compareSince;
                } else {
                    activate(focused);
                }
                return true;
            default:
                arrow(key);
                return true;
        }
    }

    private void arrow(Key key) {
        List<Item> rows = rows();
        int row = rows.indexOf(focused);
        boolean vertical = key == Key.UP || key == Key.DOWN;
        int direction = key == Key.UP || key == Key.LEFT ? -1 : 1;
        if (row >= 0) {
            if (vertical) {
                int next = row + direction;
                focus(next < 0 ? byId("reset") : next < rows.size() ? rows.get(next) : ofKind(Kind.APPLY));
            } else if (focused.kind == Kind.SETTING) {
                edit(focused.setting,
                        RtxOptionFactory.step(focused.setting, session.value(focused.setting), direction));
            } else if (key == Key.LEFT) {
                focus(selectedPage());
            }
        } else if (focused.kind == Kind.PAGE) {
            if (key == Key.RIGHT) {
                focus(rows.get(0));
            } else if (vertical && !turnPage(direction) && key == Key.DOWN) {
                focus(ofKind(Kind.COMPARE));
            }
        } else if (focused.kind == Kind.COMPARE) {
            if (vertical ? key == Key.UP : key == Key.RIGHT) {
                focus(vertical ? selectedPage() : ofKind(Kind.APPLY));
            }
        } else if (focused.kind == Kind.RESET) {
            if (key == Key.DOWN) {
                focus(rows.get(0));
            } else if (key == Key.LEFT) {
                focus(selectedPage());
            }
        } else if (key == Key.UP) {
            focus(rows.get(rows.size() - 1));
        } else if (!vertical) {
            Kind[] footer = {Kind.COMPARE, Kind.APPLY, Kind.UNDO, Kind.CLOSE};
            for (int i = 1; i < footer.length; i++) {
                if (footer[i] == focused.kind && i + direction < footer.length) {
                    focus(ofKind(footer[i + direction]));
                    break;
                }
            }
        }
    }

    /** Tab visits the selected page rather than all of them; the arrows change it. */
    private void tab(int direction) {
        List<Item> stops = new ArrayList<>();
        stops.add(selectedPage());
        stops.add(ofKind(Kind.RESET));
        stops.addAll(rows());
        stops.add(ofKind(Kind.APPLY));
        stops.add(ofKind(Kind.UNDO));
        stops.add(ofKind(Kind.CLOSE));
        stops.add(ofKind(Kind.COMPARE));
        focus(stops.get(Math.floorMod(stops.indexOf(focused) + direction, stops.size())));
    }

    private Item ofKind(Kind kind) {
        for (Item item : items) {
            if (item.kind == kind) {
                return item;
            }
        }
        throw new IllegalStateException("No " + kind);
    }

    private void focus(Item item) {
        released();
        focused = item;
        if (item.isRow()) {
            int view = listBottom - listTop;
            scrollTo(Math.max(item.y + item.height + GROUP_GAP - view, Math.min(scrollTarget, item.y - GROUP_GAP)));
        }
    }

    private boolean turnPage(int direction) {
        List<SettingCategory> pages = pages();
        int next = pages.indexOf(page) + direction;
        if (next < 0 || next >= pages.size()) {
            return false;
        }
        show(pages.get(next));
        return true;
    }

    private void show(SettingCategory next) {
        released();
        session.settle();
        page = next;
        focused = null;
        scrollTarget = 0;
        resize(screenWidth, screenHeight);
    }

    private void activate(Item item) {
        switch (item.kind) {
            case PAGE:
                host.click();
                if (item.page != page) {
                    show(item.page);
                }
                break;
            case SETTING:
                if (item.control() == RtxOptionFactory.Control.TOGGLE) {
                    edit(item.setting, !(Boolean) session.value(item.setting));
                } else if (item.control() == RtxOptionFactory.Control.CHOICE) {
                    edit(item.setting, RtxOptionFactory.step(item.setting, session.value(item.setting), 1));
                }
                break;
            case RESET:
                host.click();
                List<RtxSetting<?>> shown = new ArrayList<>();
                groups(page).forEach(shown::addAll);
                session.reset(shown);
                break;
            case RESET_ALL:
                host.click();
                session.reset(settings.all());
                break;
            case REMIX_MENU:
                host.click();
                host.openRemixMenu();
                break;
            case APPLY:
                if (session.isChanged()) {
                    host.click();
                    session.apply();
                }
                break;
            case UNDO:
                if (session.isChanged()) {
                    host.click();
                    session.undo();
                }
                break;
            case CLOSE:
                host.click();
                close();
                break;
            default:
                break;
        }
    }

    private void edit(RtxSetting<?> setting, Object value) {
        host.click();
        session.set(setting, value, clock.getAsLong());
    }

    private void slideTo(double x) {
        double progress = (x - dragged.controlX - 1) / (dragged.controlWidth - 2);
        session.set(dragged.setting, RtxOptionFactory.valueAtDrag(dragged.setting, progress), clock.getAsLong());
    }

    private void close() {
        dispose();
        host.close();
    }

    /** Undoes what was not applied. Call whenever the screen goes away, however that happens. */
    public void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        released();
        session.undo();
    }

    /** Runs delayed work; call once per game tick, outside rendering. */
    public void tick() {
        long now = clock.getAsLong();
        session.tick(now, dragged != null);
        if (compareSince != 0 && !comparing && now - compareSince >= COMPARE_NANOS && host.canCompare()) {
            comparing = true;
            host.setRtxEnabled(false);
        }
    }

    private int maxScroll() {
        return Math.max(0, listHeight - (listBottom - listTop));
    }

    private void scrollTo(double target) {
        scrollTarget = Math.max(0, Math.min(maxScroll(), target));
    }

    private Item itemAt(double x, double y) {
        for (Item item : items) {
            double top = item.y;
            if (item.isRow()) {
                if (y < listTop || y >= listBottom) {
                    continue;
                }
                top += listTop - scroll();
            }
            if (x >= item.x && x < item.x + item.width && y >= top && y < top + item.height) {
                return item;
            }
        }
        return null;
    }

    // --- Drawing --------------------------------------------------------------------------------

    public void draw(SettingsCanvas canvas) {
        long now = clock.getAsLong();
        if (openedAt == 0) {
            openedAt = now;
            lastFrame = now;
            fpsSince = now;
        }
        double seconds = Math.min(0.1, (now - lastFrame) / 1.0e9);
        lastFrame = now;
        countFrame(now);
        boolean still = host.reducedMotion();
        double open = still ? 1.0 : Math.min(1.0, (now - openedAt) / (double) OPEN_NANOS);
        double ease = 1.0 - (1.0 - open) * (1.0 - open);
        double follow = still ? 1.0 : 1.0 - Math.exp(-18.0 * seconds);
        scrollShown += (scrollTarget - scrollShown) * follow;
        if (Math.abs(scrollTarget - scrollShown) < 0.5) {
            scrollShown = scrollTarget;
        }

        Item under = dragged != null ? dragged : draggingScroll ? null : itemAt(mouseX, mouseY);
        if (under != hovered) {
            hovered = under;
            hoveredSince = now;
        }
        Item active = keyboard ? focused : hovered;
        for (Item item : items) {
            float from = glow.getOrDefault(item.id, 0f);
            glow.put(item.id, from + (float) (((item == active ? 1f : 0f) - from) * follow));
        }

        Pen pen = new Pen(canvas, ease, (int) Math.round((ease - 1.0) * 12.0));
        drawPanel(pen);
        for (Item item : items) {
            if (!item.isRow()) {
                drawFixed(pen, item);
            }
        }
        canvas.clip(panelX, listTop, panelX + panelWidth, listBottom);
        for (Item item : items) {
            int top = listTop + item.y - scroll();
            if (item.isRow() && top < listBottom && top + item.height > listTop) {
                drawRow(pen, item, top);
            }
        }
        canvas.unclip();
        drawScrollbar(pen);
        boolean waits = floating && !keyboard && now - hoveredSince < FLOATING_TIP_NANOS;
        // Out of the way of the picture while comparing, and of the rows while dragging.
        if (active != null && !waits && !comparing && !(floating && dragged != null)) {
            drawDescription(pen, active);
        }
    }

    /** The screen counts its own frames, since where Minecraft keeps its count varies by version. */
    private void countFrame(long now) {
        fpsFrames++;
        if (now - fpsSince >= 500_000_000L) {
            fps = (int) Math.round(fpsFrames * 1.0e9 / (now - fpsSince));
            fpsFrames = 0;
            fpsSince = now;
        }
    }

    private void drawPanel(Pen pen) {
        int right = panelX + panelWidth;
        int bottom = panelY + panelHeight;
        pen.box(panelX, panelY, right, bottom, PANEL);
        pen.fill(panelX, panelY + HEADER_HEIGHT, panelX + sidebarWidth, bottom - 1, SIDEBAR);
        pen.fill(panelX, panelY + HEADER_HEIGHT - 1, right, panelY + HEADER_HEIGHT, LINE_COLOR);
        int textY = panelY + 6;
        String title = "RTX Remix";
        pen.text(title, panelX + 8, textY, ACCENT);
        String frames = fps == 0 ? "" : host.text("rtxremix.settings.fps", fps);
        int x = right - 8 - host.width(frames);
        pen.text(frames, x, textY, TEXT);
        String gpu = shortGpuName(host.gpuName());
        int gpuX = right - 8 - host.width(host.text("rtxremix.settings.fps", 888)) - 8 - host.width(gpu);
        if (!gpu.isEmpty() && gpuX > panelX + 8 + host.width(title) + 8) {
            pen.text(gpu, gpuX, textY, MUTED);
        }
        pen.text(host.text(page.labelKey()), panelX + sidebarWidth + 8, panelY + HEADER_HEIGHT + 6, TEXT);
    }

    /** Card names lead with words every card of the maker shares; the model is what tells them apart. */
    static String shortGpuName(String name) {
        return name.replaceAll("(?i)NVIDIA|GeForce|AMD|Radeon(?=.*\\bRX)|\\((?:R|TM)\\)|/PCIe/SSE2", "")
                .trim().replaceAll("\\s+", " ");
    }

    private void drawFixed(Pen pen, Item item) {
        float light = glow.getOrDefault(item.id, 0f);
        int right = item.x + item.width;
        int bottom = item.y + item.height;
        if (item.kind == Kind.PAGE) {
            boolean selected = item.page == page;
            pen.fill(item.x, item.y, right, bottom, selected ? ROW : 0);
            pen.fill(item.x, item.y, right, bottom, fade(HOVER, light));
            if (selected) {
                pen.fill(item.x, item.y, item.x + 2, bottom, ACCENT);
            }
            lines(pen, item, item.x + 8, item.y, selected ? ACCENT : TEXT);
        } else {
            boolean changes = item.kind == Kind.APPLY || item.kind == Kind.UNDO;
            boolean enabled = item.kind == Kind.COMPARE ? comparing || host.canCompare()
                    : !changes || session.isChanged();
            boolean filled = item.kind == Kind.APPLY && enabled || item.kind == Kind.COMPARE && comparing;
            if (item.kind != Kind.RESET) {
                pen.box(item.x, item.y, right, bottom, filled ? ACCENT : ROW);
            }
            pen.box(item.x, item.y, right, bottom, fade(HOVER, enabled ? light : light / 2));
            int color = filled ? INK : !enabled ? DISABLED : item.kind == Kind.RESET ? MUTED : TEXT;
            int y = item.y + (item.height - item.lines.size() * LINE) / 2 + 1;
            for (String line : item.lines) {
                pen.text(line, item.x + (item.width - host.width(line)) / 2, y, color);
                y += LINE;
            }
        }
        focusRing(pen, item, item.y);
    }

    private void drawRow(Pen pen, Item item, int top) {
        pen.fill(item.x, top, item.x + item.width, top + item.height, ROW);
        pen.fill(item.x, top, item.x + item.width, top + item.height, fade(HOVER, glow.getOrDefault(item.id, 0f)));
        boolean profile = item.kind == Kind.SETTING && item.control() == RtxOptionFactory.Control.PROFILE;
        boolean changed = item.kind == Kind.SETTING && session.isChanged(item.setting);
        if (changed) {
            pen.fill(item.x, top, item.x + 2, top + item.height, ACCENT);
        }
        int labelHeight = item.height - (profile ? 17 : 0);
        int y = top + (labelHeight - item.lines.size() * LINE) / 2 + 1;
        for (String line : item.lines) {
            pen.text(line, item.x + ROW_PADDING, y, TEXT);
            y += LINE;
        }
        if (item.kind != Kind.SETTING) {
            int x = item.x + item.width - ROW_PADDING - 5;
            chevron(pen, x, top + item.height / 2 - 3, 1, ACCENT);
        } else {
            drawControl(pen, item, top);
        }
        focusRing(pen, item, top);
    }

    private void drawControl(Pen pen, Item item, int top) {
        RtxSetting<?> setting = item.setting;
        Object value = session.value(setting);
        int left = item.controlX;
        int right = left + item.controlWidth;
        String text = RtxOptionFactory.valueText(host, setting, value);
        switch (item.control()) {
            case PROFILE: {
                PerformanceProfiles profiles = settings.performanceProfiles();
                String state = (Integer) value == PerformanceProfile.AUTO.ordinal() && profiles != null
                        ? host.text("rtxremix.settings.value.profile.autoResolved",
                                host.text(RtxOptionFactory.profileKey(profiles.effective()))) : text;
                pen.text(state, right - host.width(state), top + 6, ACCENT);
                int y = top + item.height - 18;
                pen.box(left, y, right, y + 14, 0x50000000);
                int start = 0;
                for (int i = 0; i < item.segmentEnds.length; i++) {
                    int end = item.segmentEnds[i];
                    boolean selected = i == (Integer) value;
                    boolean pointed = item == hovered && !keyboard && mouseY >= y
                            && mouseX >= left + start && mouseX < left + end;
                    if (selected || pointed) {
                        pen.box(left + start + 1, y + 1, left + end - 1, y + 13, selected ? ACCENT : HOVER);
                    }
                    String name = profileName(i);
                    pen.text(name, left + start + (end - start - host.width(name) + 1) / 2, y + 3,
                            selected ? INK : TEXT);
                    start = end;
                }
                break;
            }
            case TOGGLE: {
                int y = top + item.height / 2 - 5;
                boolean on = (Boolean) value;
                pen.box(left, y, right, y + 10, on ? ACCENT : TRACK);
                int knob = on ? right - 9 : left + 1;
                pen.box(knob, y + 1, knob + 8, y + 9, on ? INK : TEXT);
                break;
            }
            case CHOICE: {
                int y = top + item.height / 2 - 3;
                chevron(pen, left, y, -1, ACCENT);
                chevron(pen, right - 5, y, 1, ACCENT);
                pen.text(text, left + (item.controlWidth - host.width(text)) / 2, y - 1, TEXT);
                break;
            }
            default: {
                int y = top + item.height / 2 - 7;
                pen.text(text, right - host.width(text), y, TEXT);
                int track = y + 11;
                int knob = left + (int) Math.round(
                        RtxOptionFactory.progress(setting, value) * (item.controlWidth - 3));
                pen.fill(left, track, right, track + 1, TRACK);
                pen.fill(left, track, knob, track + 1, ACCENT);
                pen.fill(knob, track - 2, knob + 3, track + 3, ACCENT);
                break;
            }
        }
    }

    private static void chevron(Pen pen, int x, int y, int direction, int color) {
        for (int i = 0; i < 7; i++) {
            int reach = 3 - Math.abs(3 - i);
            int left = direction > 0 ? x + reach : x + 3 - reach;
            pen.fill(left, y + i, left + 1, y + i + 1, color);
        }
    }

    private void focusRing(Pen pen, Item item, int top) {
        if (!keyboard || item != focused) {
            return;
        }
        int right = item.x + item.width;
        int bottom = top + item.height;
        pen.fill(item.x, top, right, top + 1, ACCENT);
        pen.fill(item.x, bottom - 1, right, bottom, ACCENT);
        pen.fill(item.x, top + 1, item.x + 1, bottom - 1, ACCENT);
        pen.fill(right - 1, top + 1, right, bottom - 1, ACCENT);
    }

    private void lines(Pen pen, Item item, int x, int top, int color) {
        int y = top + (item.height - item.lines.size() * LINE) / 2 + 1;
        for (String line : item.lines) {
            pen.text(line, x, y, color);
            y += LINE;
        }
    }

    private void drawScrollbar(Pen pen) {
        if (maxScroll() == 0) {
            return;
        }
        int view = listBottom - listTop;
        int height = Math.max(12, view * view / listHeight);
        int top = listTop + (int) Math.round(scrollShown / maxScroll() * (view - height));
        int right = panelX + panelWidth - 3;
        pen.fill(right - 2, listTop, right, listBottom, ROW);
        pen.fill(right - 2, top, right, top + height, draggingScroll ? ACCENT : TRACK);
    }

    private void drawDescription(Pen pen, Item item) {
        int[] box = descriptionBox(item);
        List<String> title = wrap(title(item), tipWidth - 12);
        pen.box(box[0], box[1], box[2], box[3], floating ? 0xFF1B1F2A : PANEL);
        pen.fill(box[0], box[1] + 1, box[0] + 1, box[3] - 1, ACCENT);
        int y = box[1] + 6;
        int limit = box[3] - 6 - LINE + 1;
        for (String line : title) {
            pen.text(line, box[0] + 7, y, TEXT);
            y += LINE;
        }
        y += 3;
        for (String line : wrap(description(item), tipWidth - 12)) {
            if (y > limit) {
                return;
            }
            pen.text(line, box[0] + 7, y, MUTED);
            y += LINE;
        }
        y += 3;
        for (String fact : facts(item)) {
            for (String line : wrap(fact, tipWidth - 12)) {
                if (y > limit) {
                    return;
                }
                pen.text(line, box[0] + 7, y, TEXT);
                y += LINE;
            }
        }
    }

    /** Left, top, right and bottom of an item's description. */
    int[] descriptionBox(Item item) {
        int height = descriptionHeight(item);
        int top = item.isRow() ? listTop + item.y - scroll() : item.y;
        int x;
        int y;
        if (floating) {
            // Clear of the item it describes: below it, or above when that side has more room.
            x = panelX + (panelWidth - tipWidth) / 2;
            int below = screenHeight - 2 - (top + item.height + 2);
            int above = top - 2 - 2;
            y = height <= below || below >= above ? top + item.height + 2 : top - 2 - height;
            y = Math.max(2, Math.min(y, screenHeight - 2 - height));
        } else {
            x = panelX + panelWidth + 4;
            y = Math.max(panelY, Math.min(top, panelY + panelHeight - height));
        }
        return new int[] {x, y, x + tipWidth, Math.min(y + height, screenHeight - 2)};
    }

    /** How tall the description would be if nothing limited it. */
    int descriptionHeight(Item item) {
        int lines = wrap(title(item), tipWidth - 12).size() + wrap(description(item), tipWidth - 12).size();
        for (String fact : facts(item)) {
            lines += wrap(fact, tipWidth - 12).size();
        }
        return lines * LINE + 12 + (facts(item).isEmpty() ? 3 : 6) - 1;
    }

    private String title(Item item) {
        return item.kind == Kind.PAGE ? host.text(item.page.labelKey())
                : item.kind == Kind.SETTING ? host.text(item.setting.labelKey()) : String.join(" ", item.lines);
    }

    private String description(Item item) {
        switch (item.kind) {
            case PAGE:
                return host.text(item.page.labelKey() + ".tip");
            case SETTING:
                return host.text(item.setting.tooltipKey());
            case COMPARE:
                return host.text("rtxremix.settings.compare.tip");
            case RESET:
                return host.text("rtxremix.settings.reset.tip");
            default:
                return host.text(item.id + ".tip");
        }
    }

    private List<String> facts(Item item) {
        if (item.kind != Kind.SETTING) {
            return List.of();
        }
        List<String> facts = new ArrayList<>();
        if (item.control() == RtxOptionFactory.Control.PROFILE && settings.performanceProfiles() != null) {
            String gpu = shortGpuName(host.gpuName());
            facts.add(host.text("rtxremix.settings.profile.detected",
                    gpu.isEmpty() ? host.text("rtxremix.settings.profile.unknownGpu") : gpu,
                    host.text(RtxOptionFactory.profileKey(settings.performanceProfiles().autoTier()))));
        }
        facts.add(host.text("rtxremix.settings.tooltip.default",
                RtxOptionFactory.valueText(host, item.setting, item.setting.defaultValue())));
        facts.add(host.text("rtxremix.settings.impact",
                host.text(RtxOptionFactory.impact(item.setting).labelKey())));
        return facts;
    }

    private String profileName(int ordinal) {
        return host.text(RtxOptionFactory.profileKey(PerformanceProfile.fromOrdinal(ordinal)));
    }

    // --- Narration ------------------------------------------------------------------------------

    /** What the narrator reads for the focused or pointed control, or an empty text. */
    public String narration() {
        Item item = keyboard ? focused : hovered;
        if (item == null) {
            return "";
        }
        String text = title(item);
        if (item.kind == Kind.SETTING) {
            text += ": " + RtxOptionFactory.valueText(host, item.setting, session.value(item.setting));
        }
        for (String fact : facts(item)) {
            text += ". " + fact;
        }
        return text + ". " + description(item);
    }

    /** How to use the control {@link #narration} names. */
    public String narrationUsage() {
        Item item = keyboard ? focused : hovered;
        if (item == null) {
            return "";
        }
        return host.text(item.kind == Kind.PAGE ? "rtxremix.settings.usage.page"
                : item.kind == Kind.SETTING ? "rtxremix.settings.usage.setting"
                : item.kind == Kind.COMPARE ? "rtxremix.settings.usage.hold" : "rtxremix.settings.usage.button");
    }

    private static int fade(int argb, double by) {
        return (int) Math.round((argb >>> 24) * by) << 24 | argb & 0xFFFFFF;
    }

    /** Draws with the opening animation's fade and slide. */
    private static final class Pen {
        private final SettingsCanvas canvas;
        private final double alpha;
        private final int slide;

        Pen(SettingsCanvas canvas, double alpha, int slide) {
            this.canvas = canvas;
            this.alpha = alpha;
            this.slide = slide;
        }

        void fill(int left, int top, int right, int bottom, int argb) {
            int color = fade(argb, alpha);
            if (color >>> 24 != 0 && right > left && bottom > top) {
                canvas.fill(left + slide, top, right + slide, bottom, color);
            }
        }

        /** A rectangle without its four corner pixels. */
        void box(int left, int top, int right, int bottom, int argb) {
            fill(left + 1, top, right - 1, top + 1, argb);
            fill(left, top + 1, right, bottom - 1, argb);
            fill(left + 1, bottom - 1, right - 1, bottom, argb);
        }

        void text(String text, int x, int y, int argb) {
            int color = fade(argb, alpha);
            // Minecraft reads an almost transparent text colour as an opaque one.
            if (color >>> 24 >= 8 && !text.isEmpty()) {
                canvas.text(text, x + slide, y, color);
            }
        }
    }
}
