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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages named HUD & Notch layout presets ("Scenes") so streamers can switch cleanly
 * between setups like Live Full, Notch Minimal, and Chill Music without dragging overlays again.
 */
public final class ScenePresetManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path SCENES_PATH = FabricLoader.getInstance().getConfigDir().resolve("pylive_scenes.json");
    private static final Type LIST_TYPE = new TypeToken<List<ScenePreset>>() {}.getType();

    private static List<ScenePreset> scenes;

    public static final class ScenePreset {
        public String name;
        public boolean builtin;
        public boolean notchEnabled;
        public boolean feedOverlayEnabled;
        public boolean joinOverlayEnabled;
        public boolean tapOverlayEnabled;
        public boolean followOverlayEnabled;
        public boolean giftOverlayEnabled;
        public boolean eventGiftOverlayEnabled;
        public boolean walkingTextEnabled;
        public boolean lyricsOverlayEnabled;
        public boolean musicPillEnabled;
        public boolean wsMasterOverlayEnabled;
        public Map<String, PyLiveConfig.WidgetLayout> layouts = new LinkedHashMap<>();

        public ScenePreset() {}

        public ScenePreset(String name, boolean builtin) {
            this.name = name;
            this.builtin = builtin;
        }
    }

    private ScenePresetManager() {}

    public static synchronized List<ScenePreset> getScenes() {
        if (scenes == null) {
            load();
        }
        return scenes;
    }

    public static synchronized void load() {
        List<ScenePreset> loaded = null;
        if (Files.exists(SCENES_PATH)) {
            try {
                String json = Files.readString(SCENES_PATH);
                loaded = GSON.fromJson(json, LIST_TYPE);
            } catch (Exception e) {
                System.err.println("[PyLive] Failed to load scenes, using defaults: " + e.getMessage());
            }
        }
        if (loaded == null || loaded.isEmpty()) {
            scenes = createDefaultScenes();
            save();
        } else {
            scenes = new ArrayList<>(loaded);
            ensureBuiltinsPresent();
        }
    }

    public static synchronized void save() {
        if (scenes == null) return;
        try {
            Files.createDirectories(SCENES_PATH.getParent());
            Path tmp = SCENES_PATH.resolveSibling("pylive_scenes.json.tmp");
            Files.writeString(tmp, GSON.toJson(scenes));
            Files.move(tmp, SCENES_PATH, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            System.err.println("[PyLive] Failed to save scenes: " + e.getMessage());
        }
    }

    public static synchronized boolean applyScene(String sceneName) {
        if (sceneName == null || sceneName.isBlank()) return false;
        ScenePreset target = findByName(sceneName);
        if (target == null) return false;

        PyLiveConfig cfg = PyLiveConfig.get();
        cfg.notchEnabled = target.notchEnabled;
        cfg.feedOverlayEnabled = target.feedOverlayEnabled;
        cfg.joinOverlayEnabled = target.joinOverlayEnabled;
        cfg.tapOverlayEnabled = target.tapOverlayEnabled;
        cfg.followOverlayEnabled = target.followOverlayEnabled;
        cfg.giftOverlayEnabled = target.giftOverlayEnabled;
        cfg.eventGiftOverlayEnabled = target.eventGiftOverlayEnabled;
        cfg.walkingTextEnabled = target.walkingTextEnabled;
        cfg.lyricsOverlayEnabled = target.lyricsOverlayEnabled;
        cfg.musicPillEnabled = target.musicPillEnabled;
        cfg.wsMasterOverlayEnabled = target.wsMasterOverlayEnabled;

        if (target.layouts != null && !target.layouts.isEmpty()) {
            if (cfg.widgetLayouts == null) {
                cfg.widgetLayouts = PyLiveConfig.defaultWidgetLayouts();
            }
            for (Map.Entry<String, PyLiveConfig.WidgetLayout> e : target.layouts.entrySet()) {
                PyLiveConfig.WidgetLayout copy = copyLayout(e.getValue());
                if (copy != null) {
                    cfg.widgetLayouts.put(e.getKey(), copy);
                }
            }
        }

        cfg.activeSceneName = target.name;
        PyLiveConfig.save();
        return true;
    }

    public static synchronized ScenePreset saveCurrentAs(String sceneName) {
        String clean = (sceneName == null || sceneName.isBlank()) ? "Custom Scene" : sceneName.trim();
        PyLiveConfig cfg = PyLiveConfig.get();
        ScenePreset existing = findByName(clean);
        ScenePreset p = existing != null ? existing : new ScenePreset(clean, false);

        p.notchEnabled = cfg.notchEnabled;
        p.feedOverlayEnabled = cfg.feedOverlayEnabled;
        p.joinOverlayEnabled = cfg.joinOverlayEnabled;
        p.tapOverlayEnabled = cfg.tapOverlayEnabled;
        p.followOverlayEnabled = cfg.followOverlayEnabled;
        p.giftOverlayEnabled = cfg.giftOverlayEnabled;
        p.eventGiftOverlayEnabled = cfg.eventGiftOverlayEnabled;
        p.walkingTextEnabled = cfg.walkingTextEnabled;
        p.lyricsOverlayEnabled = cfg.lyricsOverlayEnabled;
        p.musicPillEnabled = cfg.musicPillEnabled;
        p.wsMasterOverlayEnabled = cfg.wsMasterOverlayEnabled;
        p.layouts = new LinkedHashMap<>();
        if (cfg.widgetLayouts != null) {
            for (Map.Entry<String, PyLiveConfig.WidgetLayout> e : cfg.widgetLayouts.entrySet()) {
                PyLiveConfig.WidgetLayout copy = copyLayout(e.getValue());
                if (copy != null) {
                    p.layouts.put(e.getKey(), copy);
                }
            }
        }

        if (existing == null) {
            getScenes().add(p);
        }
        cfg.activeSceneName = p.name;
        save();
        PyLiveConfig.save();
        return p;
    }

    public static synchronized String cycleNextScene() {
        List<ScenePreset> list = getScenes();
        if (list.isEmpty()) return "";
        String cur = PyLiveConfig.get().activeSceneName;
        int idx = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).name.equalsIgnoreCase(cur)) {
                idx = i;
                break;
            }
        }
        ScenePreset next = list.get((idx + 1) % list.size());
        applyScene(next.name);
        return next.name;
    }

    private static ScenePreset findByName(String name) {
        for (ScenePreset p : getScenes()) {
            if (p != null && p.name != null && p.name.equalsIgnoreCase(name)) {
                return p;
            }
        }
        return null;
    }

    private static void ensureBuiltinsPresent() {
        for (ScenePreset def : createDefaultScenes()) {
            if (findByName(def.name) == null) {
                scenes.add(def);
            }
        }
    }

    private static List<ScenePreset> createDefaultScenes() {
        List<ScenePreset> list = new ArrayList<>();

        ScenePreset liveFull = new ScenePreset("Live Full", true);
        liveFull.notchEnabled = true;
        liveFull.feedOverlayEnabled = true;
        liveFull.joinOverlayEnabled = true;
        liveFull.tapOverlayEnabled = true;
        liveFull.followOverlayEnabled = true;
        liveFull.giftOverlayEnabled = true;
        liveFull.eventGiftOverlayEnabled = true;
        liveFull.walkingTextEnabled = true;
        liveFull.lyricsOverlayEnabled = true;
        liveFull.musicPillEnabled = false; // Notch handles music compactly
        liveFull.wsMasterOverlayEnabled = true;
        list.add(liveFull);

        ScenePreset notchMin = new ScenePreset("Notch Minimal", true);
        notchMin.notchEnabled = true;
        notchMin.feedOverlayEnabled = false;
        notchMin.joinOverlayEnabled = false;
        notchMin.tapOverlayEnabled = false;
        notchMin.followOverlayEnabled = false;
        notchMin.giftOverlayEnabled = true;
        notchMin.eventGiftOverlayEnabled = false;
        notchMin.walkingTextEnabled = false;
        notchMin.lyricsOverlayEnabled = false;
        notchMin.musicPillEnabled = false;
        notchMin.wsMasterOverlayEnabled = true;
        list.add(notchMin);

        ScenePreset chill = new ScenePreset("Chill Music", true);
        chill.notchEnabled = true;
        chill.feedOverlayEnabled = false;
        chill.joinOverlayEnabled = false;
        chill.tapOverlayEnabled = false;
        chill.followOverlayEnabled = false;
        chill.giftOverlayEnabled = false;
        chill.eventGiftOverlayEnabled = false;
        chill.walkingTextEnabled = false;
        chill.lyricsOverlayEnabled = true;
        chill.musicPillEnabled = false;
        chill.wsMasterOverlayEnabled = false;
        list.add(chill);

        return list;
    }

    private static PyLiveConfig.WidgetLayout copyLayout(PyLiveConfig.WidgetLayout src) {
        if (src == null) return null;
        return new PyLiveConfig.WidgetLayout(
            src.id, src.xPct, src.yPct, src.wPct, src.hPct,
            src.anchor, src.minW, src.minH, src.maxW, src.maxH
        );
    }
}
