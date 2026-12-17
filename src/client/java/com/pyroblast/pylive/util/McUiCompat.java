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
package com.pyroblast.pylive.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

/**
 * Multi-version Stonecutter compatibility helper for Minecraft 1.21.11 vs 26.2 / 26.3.
 */
public final class McUiCompat {
    private McUiCompat() {}

    public static Screen getScreen(Minecraft mc) {
        if (mc == null) return null;
        //? if >=26.2 {
        return mc.gui != null ? mc.gui.screen() : null;
        //?} else {
        /*return mc.screen;*/
        //?}
    }

    public static void setScreen(Minecraft mc, Screen screen) {
        if (mc == null) return;
        //? if >=26.2 {
        if (mc.gui != null) mc.gui.setScreen(screen);
        //?} else {
        /*mc.setScreen(screen);*/
        //?}
    }

    public static void sendSystemMessage(LocalPlayer player, Component msg) {
        if (player == null || msg == null) return;
        //? if >=26.2 {
        player.sendSystemMessage(msg);
        //?} else {
        /*player.displayClientMessage(msg, false);*/
        //?}
    }
}
