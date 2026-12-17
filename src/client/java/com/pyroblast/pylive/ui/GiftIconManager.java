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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lazy-loading TikTok gift PNG icon resolver backed by bundled 48x48 RGBA PNGs
 * (/assets/pylive/textures/gifts/*.png) + index (/assets/pylive/gift_icons.json).
 * 100% Pure Java + OpenGL — works identically on PC and Android (Zalith/Pojav) with zero ffmpeg.
 */
public final class GiftIconManager {
    private static volatile Map<String, String> index = null;

    private GiftIconManager() {}

    private static Map<String, String> ensureIndex() {
        Map<String, String> idx = index;
        if (idx != null) return idx;
        synchronized (GiftIconManager.class) {
            idx = index;
            if (idx != null) return idx;
            Map<String, String> loaded = new ConcurrentHashMap<>();
            try (InputStream is = GiftIconManager.class.getResourceAsStream("/assets/pylive/gift_icons.json")) {
                if (is != null) {
                    JsonObject obj = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
                    for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                        if (e.getValue().isJsonPrimitive()) {
                            loaded.put(e.getKey(), e.getValue().getAsString());
                        }
                    }
                }
            } catch (Exception ignored) {}
            index = loaded;
            return loaded;
        }
    }

    public static String normalizeKey(String raw) {
        if (raw == null || raw.isBlank()) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Resolves a TikTok gift name to its bundled classpath PNG path, or null if not found. */
    public static String resolveResourcePath(String giftName) {
        if (giftName == null || giftName.isBlank()) return null;
        Map<String, String> idx = ensureIndex();
        if (idx.isEmpty()) return null;

        String key = normalizeKey(giftName);
        if (key.isEmpty()) return null;
        String file = idx.get(key);
        if (file == null && key.endsWith("s") && key.length() > 3) {
            file = idx.get(key.substring(0, key.length() - 1));
        }
        if (file == null) {
            // Partial match fallback for common prefixed/suffixed gift names
            for (Map.Entry<String, String> e : idx.entrySet()) {
                String k = e.getKey();
                if (k.length() >= 4 && (key.contains(k) || k.contains(key))) {
                    file = e.getValue();
                    break;
                }
            }
        }
        return file != null ? ("/pylive_gifts/" + file) : null;
    }

    /** Queues the gift PNG icon for rendering via DynamicGlImageRenderer. Returns true if an icon exists. */
    public static boolean queueGiftIcon(String giftName, int guiX, int guiY, int size, float alpha) {
        String resPath = resolveResourcePath(giftName);
        if (resPath == null) return false;
        return DynamicGlImageRenderer.queueClasspathPng(resPath, guiX, guiY, size, size, Math.max(2, size / 6), alpha, false);
    }
}
