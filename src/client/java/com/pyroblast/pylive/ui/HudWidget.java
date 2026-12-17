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

import net.minecraft.client.gui.Font;
//? if >=26.2 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;*/
//?}

/**
 * Two-stage HUD overlay widget contract:
 * 1) measure(font, width) -> computes natural height from available width
 * 2) render(g, font, rect) -> renders strictly within the computed Rect bounds
 */
public interface HudWidget {
    record Rect(int x, int y, int w, int h) {}

    String id();

    int measure(Font font, int width);

    //? if >=26.2 {
    void render(GuiGraphicsExtractor g, Font font, Rect rect);
    //?} else {
    /*void render(GuiGraphics g, Font font, Rect rect);*/
    //?}
}
