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

import net.minecraft.client.Minecraft;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Renders the local player's Minecraft skin head (8x8 face + hat overlay) with soft rounded/squircle
 * corners, crisp nearest-neighbor scaling, subtle shadow, and instant Steve fallback when offline.
 * Works identically across Minecraft 1.21.11, 26.2, and 26.3 via DynamicGlImageRenderer.
 */
public final class PlayerHeadRenderer {
    private static final String FALLBACK_KEY = "pylive:player_head_fallback";
    private static volatile byte[] fallbackRgba = null;

    // 8x8 Steve head fallback palette
    private static final String[] STEVE_FACE = {
        "HHHHHHHH",
        "HHHHHHHH",
        "HSSSSSSH",
        "SWPSSPWS",
        "SSSSSSSS",
        "SSSBBSSS",
        "SSBMMBSS",
        "SSSSSSSS"
    };

    private PlayerHeadRenderer() {}

    public static String getLocalPlayerName() {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getUser() != null && mc.getUser().getName() != null && !mc.getUser().getName().isBlank()) {
                return mc.getUser().getName();
            }
        } catch (Throwable ignored) {}
        return "Player";
    }

    private static byte[] ensureFallbackRgba() {
        byte[] data = fallbackRgba;
        if (data != null) return data;
        byte[] px = new byte[8 * 8 * 4];
        for (int y = 0; y < 8; y++) {
            String row = STEVE_FACE[y];
            for (int x = 0; x < 8; x++) {
                int rgb = switch (row.charAt(x)) {
                    case 'H' -> 0x4A3322;
                    case 'S' -> 0xC98F68;
                    case 'W' -> 0xFFFFFF;
                    case 'P' -> 0x5B49A8;
                    case 'B' -> 0xA8704F;
                    case 'M' -> 0x7A3F33;
                    default -> 0xC98F68;
                };
                int idx = (y * 8 + x) * 4;
                px[idx] = (byte) ((rgb >> 16) & 0xFF);
                px[idx + 1] = (byte) ((rgb >> 8) & 0xFF);
                px[idx + 2] = (byte) (rgb & 0xFF);
                px[idx + 3] = (byte) 0xFF;
            }
        }
        fallbackRgba = px;
        return px;
    }

    /**
     * Queues the player's rounded squircle head (with hat layer) at the given GUI rect.
     * Uses nearest-neighbor filtering for sharp pixel art and soft rounded corners.
     */
    public static void queueHead(int guiX, int guiY, int size, float alpha, int ringRgb) {
        if (size <= 4 || alpha <= 0.01f) return;
        int radius = Math.max(4, Math.round(size * 0.30f)); // soft squircle corners
        String name = getLocalPlayerName();
        String url = "https://minotar.net/helm/" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "/64.png";

        boolean queuedOnline = DynamicGlImageRenderer.queueUrlImageNearest(
            url, guiX, guiY, size, size, radius, alpha, false, ringRgb
        );
        if (!queuedOnline) {
            DynamicGlImageRenderer.queueRawRgba(
                FALLBACK_KEY, 8, 8, ensureFallbackRgba(),
                guiX, guiY, size, size, radius, alpha, true, ringRgb
            );
        }
    }
}
