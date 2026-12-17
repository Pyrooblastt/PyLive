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

import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.util.PlatformEnv;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Multi-Slot OBS-style Web Browser Overlay Manager (Section 10).
 * Supports BOTH:
 *  1. MCEF Modern (net.dimaskama.mcef.api.MCEFApi) — invokes methods via PUBLIC interfaces to avoid IllegalAccessException
 *  2. Classic CinemaMod MCEF (com.cinemamod.mcef.MCEF) — legacy fallback
 */
public final class BrowserOverlayManager {
    private enum Backend { NONE, MCEF_MODERN, MCEF_CLASSIC }

    private static volatile Backend detectedBackend = null;
    private static volatile Class<?> clsModernApi = null;
    private static volatile Class<?> clsModernInit = null;
    private static volatile Class<?> clsModernBrowser = null;
    private static volatile Object modernInit = null;
    private static volatile Object modernApi = null;
    private static volatile boolean initTriggered = false;
    private static volatile String lastError = "";

    private static final Map<String, Object> BROWSERS = new ConcurrentHashMap<>();
    private static final Map<String, String> ACTIVE_URLS = new ConcurrentHashMap<>();

    private BrowserOverlayManager() {}

    private static Backend detectBackend() {
        if (PlatformEnv.isAndroid()) return Backend.NONE;
        Backend cached = detectedBackend;
        if (cached != null) return cached;
        try {
            clsModernApi = Class.forName("net.dimaskama.mcef.api.MCEFApi");
            clsModernInit = Class.forName("net.dimaskama.mcef.api.MCEFApi$Initialization");
            clsModernBrowser = Class.forName("net.dimaskama.mcef.api.MCEFBrowser");
            detectedBackend = Backend.MCEF_MODERN;
            return detectedBackend;
        } catch (Throwable ignored) {}
        try {
            Class.forName("com.cinemamod.mcef.MCEF");
            detectedBackend = Backend.MCEF_CLASSIC;
            return detectedBackend;
        } catch (Throwable ignored) {}
        detectedBackend = Backend.NONE;
        return detectedBackend;
    }

    public static boolean isMcefInstalled() {
        return detectBackend() != Backend.NONE;
    }

    public static String getEngineStatusLabel() {
        if (PlatformEnv.isAndroid()) {
            return "Android: Gunakan WebSocket Alert (Browser Source khusus PC)";
        }
        Backend b = detectBackend();
        if (b == Backend.MCEF_MODERN) {
            if (!lastError.isBlank()) return "MCEF Modern Error: " + lastError;
            if (modernApi != null) {
                return "MCEF Modern READY (" + BROWSERS.size() + " slot aktif)";
            }
            if (modernInit != null && clsModernInit != null) {
                try {
                    Object stage = clsModernInit.getMethod("getStage").invoke(modernInit);
                    Object pctObj = clsModernInit.getMethod("getPercentage").invoke(modernInit);
                    float pct = pctObj instanceof Number n ? n.floatValue() : -1f;
                    String pStr = pct >= 0f ? (" " + Math.round(pct) + "%") : "";
                    return "MCEF Modern: " + stage + pStr + " (tunggu selesai...)";
                } catch (Throwable ignored) {}
            }
            return "MCEF Modern terdeteksi (siap — tambahkan URL untuk mulai)";
        }
        if (b == Backend.MCEF_CLASSIC) {
            return "MCEF Classic Active (" + BROWSERS.size() + " slot)";
        }
        return "Belum terpasang — Install mod MCEF Modern (mcef-modern) di folder mods/";
    }

    /** Syncs configured browser overlay slots; triggers async MCEF Modern init if needed and auto-retries when ready. */
    public static void syncAll(List<PyLiveConfig.BrowserOverlayConfig> slots) {
        Backend b = detectBackend();
        if (b == Backend.NONE || slots == null || slots.isEmpty()) {
            closeAll();
            return;
        }
        boolean anyActive = false;
        for (PyLiveConfig.BrowserOverlayConfig s : slots) {
            if (s != null && s.enabled && s.url != null && !s.url.isBlank()) {
                anyActive = true;
                break;
            }
        }
        if (!anyActive) {
            closeAll();
            return;
        }

        if (b == Backend.MCEF_MODERN) {
            if (modernApi == null) {
                startModernInitAsync();
                return;
            }
        } else if (b == Backend.MCEF_CLASSIC) {
            ensureClassicInitialized();
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc != null && !mc.isSameThread()) {
            mc.execute(() -> syncSlotsOnMainThread(b, slots));
        } else {
            syncSlotsOnMainThread(b, slots);
        }
    }

    private static void syncSlotsOnMainThread(Backend b, List<PyLiveConfig.BrowserOverlayConfig> slots) {
        java.util.Set<String> keepIds = new java.util.HashSet<>();
        for (PyLiveConfig.BrowserOverlayConfig slot : slots) {
            if (slot == null || !slot.enabled || slot.url == null || slot.url.isBlank()) continue;
            keepIds.add(slot.id);
            String prevUrl = ACTIVE_URLS.get(slot.id);
            if (!slot.url.equals(prevUrl) || !BROWSERS.containsKey(slot.id)) {
                closeSlot(slot.id);
                Object browser = createBrowser(b, slot.url, Math.max(320, slot.virtualWidth), Math.max(180, slot.virtualHeight));
                if (browser != null) {
                    BROWSERS.put(slot.id, browser);
                    ACTIVE_URLS.put(slot.id, slot.url);
                    lastError = "";
                }
            }
        }
        for (String existingId : new java.util.ArrayList<>(BROWSERS.keySet())) {
            if (!keepIds.contains(existingId)) {
                closeSlot(existingId);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void startModernInitAsync() {
        if (initTriggered || clsModernApi == null || clsModernInit == null) return;
        initTriggered = true;
        try {
            Object initObj = clsModernApi.getMethod("initialize").invoke(null);
            modernInit = initObj;
            // Invoke getFuture() on the PUBLIC interface MCEFApi$Initialization, NOT on the private impl class!
            CompletableFuture<Object> fut = (CompletableFuture<Object>) clsModernInit.getMethod("getFuture").invoke(initObj);
            fut.whenComplete((api, err) -> {
                if (err != null) {
                    lastError = err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName();
                    initTriggered = false;
                } else if (api != null) {
                    modernApi = api;
                    lastError = "";
                    Minecraft mc = Minecraft.getInstance();
                    if (mc != null) {
                        mc.execute(() -> syncAll(PyLiveConfig.get().browserOverlays));
                    }
                }
            });
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            lastError = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
            initTriggered = false;
        }
    }

    private static void ensureClassicInitialized() {
        if (initTriggered) return;
        initTriggered = true;
        try {
            Class<?> mcefCls = Class.forName("com.cinemamod.mcef.MCEF");
            Object ok = mcefCls.getMethod("isInitialized").invoke(null);
            if (Boolean.FALSE.equals(ok)) {
                mcefCls.getMethod("initialize").invoke(null);
            }
        } catch (Throwable ignored) {}
    }

    private static Object createBrowser(Backend b, String url, int w, int h) {
        try {
            Object browser;
            if (b == Backend.MCEF_MODERN) {
                if (modernApi == null || clsModernApi == null || clsModernBrowser == null) return null;
                Method create = clsModernApi.getMethod("createBrowser", String.class, boolean.class);
                browser = create.invoke(modernApi, url, true); // transparent = true
                if (browser != null) {
                    clsModernBrowser.getMethod("resize", int.class, int.class).invoke(browser, w, h);
                }
            } else {
                Class<?> mcefCls = Class.forName("com.cinemamod.mcef.MCEF");
                Method create = mcefCls.getMethod("createBrowser", String.class, boolean.class);
                browser = create.invoke(null, url, true);
                if (browser != null) {
                    try {
                        browser.getClass().getMethod("resize", int.class, int.class).invoke(browser, w, h);
                    } catch (Throwable ignored) {}
                }
            }
            return browser;
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            lastError = "Create browser: " + (cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName());
            return null;
        }
    }

    public static void reloadSlot(String id) {
        Object b = BROWSERS.get(id);
        if (b == null) return;
        try {
            if (clsModernBrowser != null && clsModernBrowser.isInstance(b)) {
                Object cef = clsModernBrowser.getMethod("getCefBrowser").invoke(b);
                if (cef != null) {
                    Method rel = findPublicMethod(cef.getClass(), "reload");
                    if (rel != null) rel.invoke(cef);
                }
                return;
            }
            b.getClass().getMethod("reload").invoke(b);
        } catch (Throwable ignored) {}
    }

    public static void closeSlot(String id) {
        ACTIVE_URLS.remove(id);
        Object b = BROWSERS.remove(id);
        if (b != null) {
            try {
                if (clsModernBrowser != null && clsModernBrowser.isInstance(b)) {
                    clsModernBrowser.getMethod("close").invoke(b);
                } else {
                    b.getClass().getMethod("close").invoke(b);
                }
            } catch (Throwable ignored) {}
        }
    }

    public static void closeAll() {
        for (String id : new java.util.ArrayList<>(BROWSERS.keySet())) {
            closeSlot(id);
        }
    }

    /** Returns the OpenGL texture ID for an active MCEF Modern or Classic browser slot, or 0 if unavailable. */
    public static int getGlTextureId(String slotId) {
        Object b = BROWSERS.get(slotId);
        if (b == null) return 0;
        try {
            if (clsModernBrowser != null && clsModernBrowser.isInstance(b)) {
                Object gpuTex = clsModernBrowser.getMethod("getTexture").invoke(b);
                if (gpuTex != null) {
                    int id = extractGlId(gpuTex);
                    if (id > 0) return id;
                }
                Object view = clsModernBrowser.getMethod("getTextureView").invoke(b);
                if (view != null) {
                    Method texM = findPublicMethod(view.getClass(), "texture");
                    if (texM != null) {
                        Object tex = texM.invoke(view);
                        if (tex != null) {
                            int id = extractGlId(tex);
                            if (id > 0) return id;
                        }
                    }
                }
                return 0;
            }

            // Classic MCEF
            Object renderer = b.getClass().getMethod("getRenderer").invoke(b);
            if (renderer != null) {
                Object idObj = renderer.getClass().getMethod("getTextureID").invoke(renderer);
                if (idObj instanceof Number n) return n.intValue();
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static Method findPublicMethod(Class<?> cls, String name) {
        for (Class<?> iface : cls.getInterfaces()) {
            try { return iface.getMethod(name); } catch (NoSuchMethodException ignored) {}
        }
        try {
            Method m = cls.getMethod(name);
            try { m.setAccessible(true); } catch (Throwable ignored) {}
            return m;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static int extractGlId(Object glTex) {
        for (String mName : new String[]{"glId", "getGlId", "getId", "textureId"}) {
            try {
                Method m = findPublicMethod(glTex.getClass(), mName);
                if (m != null) {
                    Object res = m.invoke(glTex);
                    if (res instanceof Number n) return n.intValue();
                }
            } catch (Throwable ignored) {}
        }
        return 0;
    }
}
