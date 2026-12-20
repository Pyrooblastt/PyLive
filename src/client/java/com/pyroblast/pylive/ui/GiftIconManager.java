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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lazy-loading TikTok gift PNG icon resolver backed by a single packed binary blob
 * (/pylive_gifts.bin + /pylive_gifts.idx) + name index (/assets/pylive/gift_icons.json).
 * Eliminates 1,679 loose JAR entries for faster Fabric Loader boot while remaining 100% Pure Java.
 */
public final class GiftIconManager {
    private static final String PACK_RESOURCE = "/pylive_gifts.bin";
    private static final String PACK_INDEX_RESOURCE = "/pylive_gifts.idx";

    private record PackSlice(long offset, int length) {}

    private static volatile Map<String, String> index = null;
    private static volatile Map<String, PackSlice> packIndex = null;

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

    private static Map<String, PackSlice> ensurePackIndex() {
        Map<String, PackSlice> pIdx = packIndex;
        if (pIdx != null) return pIdx;
        synchronized (GiftIconManager.class) {
            pIdx = packIndex;
            if (pIdx != null) return pIdx;
            Map<String, PackSlice> loaded = new ConcurrentHashMap<>();
            try (InputStream is = GiftIconManager.class.getResourceAsStream(PACK_INDEX_RESOURCE)) {
                if (is != null) {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            int eq = line.indexOf('=');
                            int colon = line.indexOf(':', eq + 1);
                            if (eq > 0 && colon > eq + 1) {
                                String fname = line.substring(0, eq);
                                long off = Long.parseLong(line.substring(eq + 1, colon));
                                int len = Integer.parseInt(line.substring(colon + 1));
                                loaded.put(fname, new PackSlice(off, len));
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
            packIndex = loaded;
            return loaded;
        }
    }

    private static byte[] readSliceBytes(PackSlice slice) {
        if (slice == null || slice.length <= 0) return null;
        try (InputStream is = GiftIconManager.class.getResourceAsStream(PACK_RESOURCE)) {
            if (is == null) return null;
            is.skipNBytes(slice.offset);
            byte[] buf = is.readNBytes(slice.length);
            return buf.length == slice.length ? buf : null;
        } catch (Exception ignored) {
            return null;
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

    private static String resolveFileName(String giftName) {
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
        return file;
    }

    /** Resolves a TikTok gift name to its bundled identifier path, or null if not found. */
    public static String resolveResourcePath(String giftName) {
        String file = resolveFileName(giftName);
        return file != null ? ("/pylive_gifts/" + file) : null;
    }

    /** Queues the gift PNG icon for rendering via DynamicGlImageRenderer. Returns true if an icon exists. */
    public static boolean queueGiftIcon(String giftName, int guiX, int guiY, int size, float alpha) {
        String file = resolveFileName(giftName);
        if (file == null) return false;
        int radius = Math.max(2, size / 6);
        PackSlice slice = ensurePackIndex().get(file);
        if (slice != null) {
            return DynamicGlImageRenderer.queuePackPng(
                "gift:" + file,
                () -> readSliceBytes(slice),
                guiX, guiY, size, size, radius, alpha, false
            );
        }
        return DynamicGlImageRenderer.queueClasspathPng("/pylive_gifts/" + file, guiX, guiY, size, size, radius, alpha, false);
    }
}
