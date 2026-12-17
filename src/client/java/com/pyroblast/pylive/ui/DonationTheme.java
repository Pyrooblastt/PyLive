/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * PyLive Mod - Copyright (C) 2026 Pyrooblastt
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * See the LICENSE and NOTICE files in the project root for details.
 */
package com.pyroblast.pylive.ui;

/** Six glass presets for Saweria & SociaBuzz Donation Overlay. Colors are 0xAARRGGBB. */
public enum DonationTheme {
    //         label       fill        edge        shine       text        chip        accent
    FROST    ("Frost",     0xC7F8FBFF, 0xF2FFFFFF, 0xFFFFFFFF, 0xFF132033, 0xB3FFFFFF, 0xFF164FB0),
    MIDNIGHT ("Midnight",  0xC20C1226, 0x8C96AFFF, 0x38FFFFFF, 0xFFFFFFFF, 0x2996AFFF, 0xFFA9C1FF),
    AMBER    ("Amber",     0xC2342212, 0xBFFFB52E, 0x4DFFE6B4, 0xFFFFF6E6, 0x29FFB52E, 0xFFFFC24A),
    DEEP_SEA ("Deep Sea",  0xC203303E, 0xA66EF0E6, 0x4DBEFFFA, 0xFFE8FFFD, 0x266EF0E6, 0xFF7FF3E8),
    SAKURA   ("Sakura",    0xD1FFE8F1, 0xF2FFFFFF, 0xFFFFFFFF, 0xFF4A1630, 0xA6FFFFFF, 0xFFA8185A),
    EMERALD  ("Emerald",   0xC2082A1C, 0x995EEE96, 0x47C8FFDC, 0xFFEFFFF5, 0x265EEE96, 0xFF7DF5A8);

    public final String label;
    public final int fill, edge, shine, text, chip, accent;

    DonationTheme(String label, int fill, int edge, int shine, int text, int chip, int accent) {
        this.label = label;
        this.fill = fill;
        this.edge = edge;
        this.shine = shine;
        this.text = text;
        this.chip = chip;
        this.accent = accent;
    }

    public DonationTheme next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public static DonationTheme byName(String name) {
        if (name == null || name.isBlank()) return AMBER;
        for (DonationTheme t : values()) {
            if (t.name().equalsIgnoreCase(name.trim())) return t;
        }
        return AMBER;
    }
}
