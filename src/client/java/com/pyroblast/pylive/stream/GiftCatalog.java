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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Full TikTok Live gift catalog combining curated popular gifts (with official IDs & coin values)
 * and all 1,000+ bundled TikTok gifts from assets/pylive/gift_icons.json for instant search dropdowns.
 */
public final class GiftCatalog {
    public record GiftEntry(String id, String name, int coins, String badge, int colorArgb) {}

    public static final List<GiftEntry> POPULAR_GIFTS = List.of(
        new GiftEntry("5655", "Rose", 1, "✿", 0xFFFF3B5C),
        new GiftEntry("56560", "My First Rose", 1, "✿", 0xFFFF6B81),
        new GiftEntry("7934", "Heart Me", 1, "♥", 0xFFFF2D55),
        new GiftEntry("5269", "TikTok", 1, "♪", 0xFF25F4EE),
        new GiftEntry("5827", "Ice Cream Cone", 1, "🍦", 0xFFFFB3C1),
        new GiftEntry("6064", "GG", 1, "GG", 0xFFFFD60A),
        new GiftEntry("15232", "You're Awesome", 1, "★", 0xFFFFD60A),
        new GiftEntry("5487", "Finger Heart", 5, "🫰", 0xFFFF6B81),
        new GiftEntry("5658", "Perfume", 20, "✦", 0xFFBF5AF2),
        new GiftEntry("5879", "Doughnut", 30, "◎", 0xFFFF9F0A),
        new GiftEntry("5995", "Paper Crane", 99, "❖", 0xFF64D2FF),
        new GiftEntry("6427", "Hat and Mustache", 99, "🎩", 0xFFA2845E),
        new GiftEntry("5585", "Confetti", 100, "★", 0xFFFFD60A),
        new GiftEntry("6104", "Hand Heart", 100, "♥", 0xFFFF375F),
        new GiftEntry("5660", "Hand Hearts", 100, "♥♥", 0xFFFF375F),
        new GiftEntry("6267", "Corgi", 299, "🐾", 0xFFFF9F0A),
        new GiftEntry("6070", "Swan", 699, "✧", 0xFFE5E5EA),
        new GiftEntry("5760", "Galaxy", 1000, "✦", 0xFF5E5CE6),
        new GiftEntry("6369", "Lion", 29999, "♛", 0xFFFFD60A),
        new GiftEntry("6203", "TikTok Universe", 44999, "✪", 0xFF30D158),
        new GiftEntry("ANY", "Any Gift (by Min Coins)", 1, "★", 0xFFFFD60A),
        new GiftEntry("CUSTOM", "Custom Gift (ID + Name)", 1, "✎", 0xFF64D2FF)
    );

    private static volatile List<GiftEntry> allGiftsCache = null;
    private static final Map<String, Integer> LEARNED_COINS = new ConcurrentHashMap<>();
    private static volatile boolean learnedLoaded = false;
    private static final AtomicBoolean saveScheduled = new AtomicBoolean(false);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final ScheduledExecutorService SAVE_EXEC = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "PyLive-GiftCoins");
        t.setDaemon(true);
        return t;
    });

    private GiftCatalog() {}

    private static Path learnedPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("pylive_learned_gifts.json");
    }

    private static void ensureLearnedLoaded() {
        if (learnedLoaded) return;
        synchronized (LEARNED_COINS) {
            if (learnedLoaded) return;
            learnedLoaded = true;
            try {
                Path p = learnedPath();
                if (Files.exists(p)) {
                    String raw = Files.readString(p, StandardCharsets.UTF_8);
                    JsonObject obj = JsonParser.parseString(raw).getAsJsonObject();
                    for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                        if (e.getValue().isJsonPrimitive()) {
                            int v = e.getValue().getAsInt();
                            if (v > 0) LEARNED_COINS.put(e.getKey(), v);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    private static void saveLearnedAsync() {
        if (!saveScheduled.compareAndSet(false, true)) return;
        SAVE_EXEC.schedule(() -> {
            saveScheduled.set(false);
            try {
                Path p = learnedPath();
                Files.createDirectories(p.getParent());
                Files.writeString(p, GSON.toJson(LEARNED_COINS), StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
        }, 3, TimeUnit.SECONDS);
    }

    /** Records observed live gift coin price (> 0) into local learned cache. */
    public static void learnCoins(String giftId, int coins) {
        if (giftId == null || giftId.isBlank() || coins <= 0) return;
        ensureLearnedLoaded();
        String key = giftId.trim();
        Integer prev = LEARNED_COINS.put(key, coins);
        if (prev == null || prev != coins) {
            saveLearnedAsync();
        }
    }

    /** Finds only curated official gifts (never synthetic 70000+ entries or ANY/CUSTOM). */
    public static GiftEntry findPopularById(String id) {
        if (id == null || id.isBlank()) return null;
        String t = id.trim();
        for (GiftEntry g : POPULAR_GIFTS) {
            if ("ANY".equals(g.id()) || "CUSTOM".equals(g.id())) continue;
            if (g.id().equalsIgnoreCase(t)) return g;
        }
        return null;
    }

    /**
     * Resolves coin price in priority order: live event (>0) -> learned cache -> POPULAR_GIFTS.
     * Returns -1 when unknown (never silently falls back to 1).
     */
    public static int resolveCoins(String giftId, int eventCoins) {
        if (eventCoins > 0) return eventCoins;
        ensureLearnedLoaded();
        if (giftId != null && !giftId.isBlank()) {
            Integer learned = LEARNED_COINS.get(giftId.trim());
            if (learned != null && learned > 0) return learned;
            GiftEntry pop = findPopularById(giftId);
            if (pop != null && pop.coins() > 0) return pop.coins();
        }
        return -1;
    }

    /** Returns all known TikTok gifts (popular gifts first + all bundled gift_icons.json entries). */
    public static List<GiftEntry> getAllGifts() {
        List<GiftEntry> cached = allGiftsCache;
        if (cached != null) return cached;
        synchronized (GiftCatalog.class) {
            if (allGiftsCache != null) return allGiftsCache;
            List<GiftEntry> list = new ArrayList<>();
            Set<String> seenNames = new LinkedHashSet<>();
            for (GiftEntry g : POPULAR_GIFTS) {
                if ("ANY".equals(g.id()) || "CUSTOM".equals(g.id())) continue;
                list.add(g);
                seenNames.add(normalize(g.name()));
            }
            try (InputStream in = GiftCatalog.class.getResourceAsStream("/assets/pylive/gift_icons.json")) {
                if (in != null) {
                    JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                    int syntheticId = 70000;
                    for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                        String file = e.getValue().getAsString();
                        String stem = file.endsWith(".png") ? file.substring(0, file.length() - 4) : file;
                        String display = humanizeSlug(stem);
                        String norm = normalize(display);
                        if (seenNames.add(norm)) {
                            list.add(new GiftEntry(String.valueOf(syntheticId++), display, 0, "?", 0xFFFFB347));
                        }
                    }
                }
            } catch (Exception ignored) {}
            allGiftsCache = List.copyOf(list);
            return allGiftsCache;
        }
    }

    private static String normalize(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String humanizeSlug(String slug) {
        if (slug == null || slug.isBlank()) return "Gift";
        String[] parts = slug.split("-");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) sb.append(part.substring(1));
        }
        return sb.toString();
    }

    public static List<GiftEntry> search(String query) {
        if (query == null || query.isBlank()) return POPULAR_GIFTS;
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<GiftEntry> out = new ArrayList<>();
        for (GiftEntry g : POPULAR_GIFTS) {
            if (g.name().toLowerCase(Locale.ROOT).contains(q)
                || g.id().toLowerCase(Locale.ROOT).contains(q)
                || (g.coins() + " coin").contains(q)) {
                out.add(g);
            }
        }
        return out;
    }

    /** Searches across all 1,000+ TikTok gifts (prefix matches first, then contains matches) for simulation dropdown. */
    public static List<GiftEntry> searchAll(String query, int limit) {
        List<GiftEntry> all = getAllGifts();
        if (query == null || query.isBlank()) {
            return all.subList(0, Math.min(limit, all.size()));
        }
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<GiftEntry> prefix = new ArrayList<>();
        List<GiftEntry> contains = new ArrayList<>();
        for (GiftEntry g : all) {
            String low = g.name().toLowerCase(Locale.ROOT);
            if (low.startsWith(q) || g.id().equals(q)) {
                prefix.add(g);
            } else if (low.contains(q) || g.id().contains(q)) {
                contains.add(g);
            }
            if (prefix.size() >= limit) break;
        }
        List<GiftEntry> out = new ArrayList<>(prefix);
        for (GiftEntry g : contains) {
            if (out.size() >= limit) break;
            out.add(g);
        }
        return out;
    }

    public static GiftEntry findById(String id) {
        if (id == null || id.isBlank()) return null;
        for (GiftEntry g : POPULAR_GIFTS) {
            if (g.id().equalsIgnoreCase(id.trim())) return g;
        }
        for (GiftEntry g : getAllGifts()) {
            if (g.id().equalsIgnoreCase(id.trim())) return g;
        }
        return null;
    }

    public static String resolveDisplayName(String giftId, String incomingName, String customOverrideName) {
        if (customOverrideName != null && !customOverrideName.isBlank()) {
            return customOverrideName.trim();
        }
        if (incomingName != null && !incomingName.isBlank() && !incomingName.equalsIgnoreCase("Gift")) {
            return incomingName.trim();
        }
        GiftEntry known = findById(giftId);
        if (known != null && !"ANY".equals(known.id()) && !"CUSTOM".equals(known.id())) {
            return known.name();
        }
        return (giftId != null && !giftId.isBlank()) ? ("Gift #" + giftId) : "Gift";
    }
}
