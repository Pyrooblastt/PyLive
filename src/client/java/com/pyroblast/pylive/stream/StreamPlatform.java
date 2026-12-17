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
package com.pyroblast.pylive.stream;

public enum StreamPlatform {
    TIKTOK("TikTok", 0xFFFF2D55),
    YOUTUBE("YouTube", 0xFFFF3B30);

    public final String displayName;
    public final int accentArgb;

    StreamPlatform(String displayName, int accentArgb) {
        this.displayName = displayName;
        this.accentArgb = accentArgb;
    }
}
