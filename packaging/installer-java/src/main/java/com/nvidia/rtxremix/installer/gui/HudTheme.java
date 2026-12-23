package com.nvidia.rtxremix.installer.gui;

import javafx.scene.paint.Color;

/**
 * Modern dark Minecraft-style theme palette.
 * Dark blacks/grays for surfaces, neon green/cyan accents,
 * status colors, and elevated surface tones.
 */
public final class HudTheme {

    /* Base surfaces */
    public static final Color BG_DARK      = Color.web("#0a0a0a");
    public static final Color BG_PANEL     = Color.web("#141414");
    public static final Color BG_SURFACE   = Color.web("#1e1e1e");
    public static final Color BG_SURFACE_HI= Color.web("#252525");
    public static final Color BORDER       = Color.web("#2a2a2a");
    public static final Color BORDER_BRIGHT= Color.web("#3a3a3a");

    /* Accents */
    public static final Color ACCENT_GREEN = Color.web("#00ff88");
    public static final Color ACCENT_CYAN  = Color.web("#00d4ff");
    public static final Color ACCENT_AMBER = Color.web("#ffb800");
    public static final Color ACCENT_RED   = Color.web("#ff4444");
    public static final Color ACCENT_PURPLE= Color.web("#b86cff");

    /* Text */
    public static final Color TEXT_PRIMARY   = Color.web("#e0e0e0");
    public static final Color TEXT_SECONDARY = Color.web("#888888");
    public static final Color TEXT_DIM       = Color.web("#555555");
    public static final Color TEXT_ON_ACCENT = Color.web("#000000");

    /* Status colors */
    public static final Color STATUS_INFO    = Color.web("#00d4ff"); // cyan
    public static final Color STATUS_SUCCESS = Color.web("#00ff88"); // green
    public static final Color STATUS_WARNING = Color.web("#ffb800"); // amber
    public static final Color STATUS_ERROR   = Color.web("#ff4444"); // red

    private HudTheme() {}
}
