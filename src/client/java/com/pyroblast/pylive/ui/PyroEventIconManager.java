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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lazy-loading PyroEvent card icon resolver backed by a single packed binary blob
 * (/pylive_pyro_icons.bin + /pylive_pyro_icons.idx) stored outside assets/ so Minecraft
 * never scans them during startup. 100% Pure Java + OpenGL (PC & Android/Zalith).
 */
public final class PyroEventIconManager {
    private static final String PACK_RESOURCE = "/pylive_pyro_icons.bin";
    private static final String PACK_INDEX_RESOURCE = "/pylive_pyro_icons.idx";

    private record PackSlice(long offset, int length) {}

    private static volatile Map<String, PackSlice> packIndex = null;

    private PyroEventIconManager() {}

    private static Map<String, PackSlice> ensurePackIndex() {
        Map<String, PackSlice> pIdx = packIndex;
        if (pIdx != null) return pIdx;
        synchronized (PyroEventIconManager.class) {
            pIdx = packIndex;
            if (pIdx != null) return pIdx;
            Map<String, PackSlice> loaded = new ConcurrentHashMap<>();
            try (InputStream is = PyroEventIconManager.class.getResourceAsStream(PACK_INDEX_RESOURCE)) {
                if (is != null) {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            int eq = line.indexOf('=');
                            int colon = line.indexOf(':', eq + 1);
                            if (eq > 0 && colon > eq + 1) {
                                String key = line.substring(0, eq).trim().toUpperCase(Locale.ROOT);
                                long off = Long.parseLong(line.substring(eq + 1, colon));
                                int len = Integer.parseInt(line.substring(colon + 1));
                                loaded.put(key, new PackSlice(off, len));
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
        try (InputStream is = PyroEventIconManager.class.getResourceAsStream(PACK_RESOURCE)) {
            if (is == null) return null;
            is.skipNBytes(slice.offset);
            byte[] buf = is.readNBytes(slice.length);
            return buf.length == slice.length ? buf : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Queues the stylized PyroEvent icon card image for GPU rounded rendering. */
    public static boolean queueEventIcon(String eventKey, float guiX, float guiY, float size, float radius, float alpha) {
        if (eventKey == null || eventKey.isBlank()) return false;
        String key = eventKey.trim().toUpperCase(Locale.ROOT);
        PackSlice slice = ensurePackIndex().get(key);
        if (slice == null) return false;
        return DynamicGlImageRenderer.queuePackPng(
            "pyroev:" + key,
            () -> readSliceBytes(slice),
            guiX, guiY, size, size, radius, alpha, false
        );
    }
}
