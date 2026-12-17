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
package com.pyroblast.pylive.config;

public enum QualityPreset {
    LOW("Low", 1, 4, false),
    BALANCED("Balanced", 2, 7, true),
    ULTRA("Ultra", 3, 10, true);

    public final String label;
    public final int blurPasses;
    public final int maxVisibleTiles;
    public final boolean enableSpringAnimations;

    QualityPreset(
        String label,
        int blurPasses,
        int maxVisibleTiles,
        boolean enableSpringAnimations
    ) {
        this.label = label;
        this.blurPasses = blurPasses;
        this.maxVisibleTiles = maxVisibleTiles;
        this.enableSpringAnimations = enableSpringAnimations;
    }

    public QualityPreset next() {
        QualityPreset[] values = values();
        return values[(ordinal() + 1) % values.length];
    }
}
