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
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Automatically fetches and caches the creator's live TikTok profile (@pyrooblastt),
 * including display name, bio, follower/following/like counts, and avatar image bytes.
 * Updates the local disk cache whenever refreshed so changing TikTok PP updates the mod automatically.
 */
public final class TikTokProfileFetcher {
    private static final String CREATOR_HANDLE = "pyrooblastt";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CACHE_DIR = FabricLoader.getInstance().getConfigDir().resolve("pylive/cache");
    private static final Path PROFILE_JSON = CACHE_DIR.resolve("creator_profile.json");
    private static final Path AVATAR_FILE = CACHE_DIR.resolve("creator_avatar.img");

    /** Lazy holder: the HttpClient (and its SSL init) is only built on first real use, never at game boot. */
    private static final class HttpHolder {
        static final HttpClient CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();
    }

    public static final class CreatorProfile {
        public String handle = "@" + CREATOR_HANDLE;
        public String nickname = "Pyrooblastt";
        public String bio = "Creator of PyLive Mod • Minecraft " + com.pyroblast.pylive.PyLiveClient.getMinecraftVersion() + " Livestream Integration";
        public String followers = "-";
        public String following = "-";
        public String likes = "-";
        public String avatarUrl = "";
        public long lastUpdatedMs = 0L;
    }

    private static volatile CreatorProfile cached = new CreatorProfile();
    private static volatile byte[] cachedAvatarBytes = null;
    private static volatile long avatarVersion = 0L;
    private static final AtomicBoolean FETCHING = new AtomicBoolean(false);
    private static volatile boolean loadedFromDisk = false;

    private TikTokProfileFetcher() {}

    public static CreatorProfile getProfile() {
        ensureLoadedFromDisk();
        return cached;
    }

    public static byte[] getCachedAvatarBytes() {
        ensureLoadedFromDisk();
        return cachedAvatarBytes;
    }

    public static long getAvatarVersion() {
        return avatarVersion;
    }

    public static boolean isFetching() {
        return FETCHING.get();
    }

    private static void ensureLoadedFromDisk() {
        if (loadedFromDisk) return;
        loadedFromDisk = true;
        try {
            if (Files.exists(PROFILE_JSON)) {
                CreatorProfile p = GSON.fromJson(Files.readString(PROFILE_JSON), CreatorProfile.class);
                if (p != null) cached = p;
            }
            if (Files.exists(AVATAR_FILE)) {
                byte[] b = Files.readAllBytes(AVATAR_FILE);
                if (b.length > 64) {
                    cachedAvatarBytes = b;
                    avatarVersion++;
                }
            }
        } catch (Exception ignored) {}
    }

    /** Refreshes TikTok profile & avatar asynchronously and updates the local cache. */
    public static void refreshAsync(boolean force) {
        ensureLoadedFromDisk();
        long ageMs = System.currentTimeMillis() - cached.lastUpdatedMs;
        if (!force && ageMs < 15 * 60 * 1000L && cachedAvatarBytes != null) {
            return;
        }
        if (!FETCHING.compareAndSet(false, true)) return;

        CompletableFuture.runAsync(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create("https://www.tiktok.com/@" + CREATOR_HANDLE))
                    .timeout(Duration.ofSeconds(12))
                    .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                    .header("Accept-Language", "en-US,en;q=0.9,id;q=0.8")
                    .GET()
                    .build();

                HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                    String html = resp.body();
                    CreatorProfile parsed = parseUniversalData(html);
                    if (parsed != null) {
                        parsed.lastUpdatedMs = System.currentTimeMillis();
                        cached = parsed;
                        Files.createDirectories(CACHE_DIR);
                        Files.writeString(PROFILE_JSON, GSON.toJson(parsed));

                        if (parsed.avatarUrl != null && !parsed.avatarUrl.isBlank()) {
                            downloadAvatar(parsed.avatarUrl);
                        }
                    }
                }
            } catch (Exception ignored) {
                // Keep existing local cache silently on offline/rate-limit
            } finally {
                FETCHING.set(false);
            }
        });
    }

    private static void downloadAvatar(String url) {
        try {
            HttpRequest imgReq = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                .GET()
                .build();
            HttpResponse<byte[]> imgResp = HttpHolder.CLIENT.send(imgReq, HttpResponse.BodyHandlers.ofByteArray());
            if (imgResp.statusCode() >= 200 && imgResp.statusCode() < 300 && imgResp.body().length > 128) {
                byte[] bytes = imgResp.body();
                Files.createDirectories(CACHE_DIR);
                Files.write(AVATAR_FILE, bytes);
                cachedAvatarBytes = bytes;
                avatarVersion++;
            }
        } catch (Exception ignored) {}
    }

    private static CreatorProfile parseUniversalData(String html) {
        String marker = "id=\"__UNIVERSAL_DATA_FOR_REHYDRATION__\"";
        int idx = html.indexOf(marker);
        if (idx < 0) return null;
        int start = html.indexOf('>', idx);
        int end = html.indexOf("</script>", start);
        if (start < 0 || end <= start) return null;

        String jsonStr = html.substring(start + 1, end).trim();
        JsonObject root = JsonParser.parseString(jsonStr).getAsJsonObject();
        JsonObject scope = root.has("__DEFAULT_SCOPE__") ? root.getAsJsonObject("__DEFAULT_SCOPE__") : null;
        if (scope == null || !scope.has("webapp.user-detail")) return null;
        JsonObject detail = scope.getAsJsonObject("webapp.user-detail");
        if (!detail.has("userInfo")) return null;
        JsonObject userInfo = detail.getAsJsonObject("userInfo");

        CreatorProfile out = new CreatorProfile();
        out.handle = "@" + CREATOR_HANDLE;
        if (userInfo.has("user") && userInfo.get("user").isJsonObject()) {
            JsonObject u = userInfo.getAsJsonObject("user");
            String nick = str(u, "nickname");
            if (!nick.isBlank()) out.nickname = nick;
            String sig = str(u, "signature");
            if (!sig.isBlank()) out.bio = sig.replace('\n', ' ').trim();
            String avatar = str(u, "avatarMedium");
            if (avatar.isBlank()) avatar = str(u, "avatarLarger");
            if (avatar.isBlank()) avatar = str(u, "avatarThumb");
            out.avatarUrl = avatar;
        }
        if (userInfo.has("stats") && userInfo.get("stats").isJsonObject()) {
            JsonObject st = userInfo.getAsJsonObject("stats");
            out.followers = compactCount(lng(st, "followerCount"));
            out.following = compactCount(lng(st, "followingCount"));
            out.likes = compactCount(lng(st, "heartCount"));
        }
        return out;
    }

    private static String str(JsonObject o, String k) {
        return (o.has(k) && !o.get(k).isJsonNull()) ? o.get(k).getAsString() : "";
    }

    private static long lng(JsonObject o, String k) {
        if (!o.has(k) || o.get(k).isJsonNull()) return 0L;
        try { return o.get(k).getAsLong(); } catch (Exception e) { return 0L; }
    }

    private static String compactCount(long n) {
        if (n >= 1_000_000) return String.format(java.util.Locale.ROOT, "%.1fM", n / 1_000_000.0);
        if (n >= 1_000) return String.format(java.util.Locale.ROOT, "%.1fK", n / 1_000.0);
        return String.valueOf(n);
    }
}
