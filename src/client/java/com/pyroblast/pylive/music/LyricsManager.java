/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * PyLive Mod - Copyright (C) 2026 Pyrooblastt
 * Adapted from DangoMusic by Sorihiko (https://github.com/Sorihiko/DangoMusic),
 * originally licensed under GPL-3.0. Modified for PyLive (2026).
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * See the LICENSE and NOTICE files in the project root for details.
 */
package com.pyroblast.pylive.music;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pyroblast.pylive.config.PyLiveConfig;
import net.fabricmc.loader.api.FabricLoader;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 100% Pure-Java synchronized lyrics engine (works identically on PC and Android/Zalith).
 *
 * Waterfall sources:
 *  1. Local disk cache (config/pylive/lyrics/<key>.json)
 *  2. Unison / Better Lyrics API (by YouTube videoId -> TTML word-level richsync)
 *  3. LRCLIB API (by cleaned title/artist/duration -> LRC line-synced & enhanced word-synced)
 *
 * Structure and binary-search lookup inspired by DangoMusic (GPL-3.0).
 */
public final class LyricsManager {
    public record LyricWord(long startMs, long durMs, String text) {}

    public record LyricLine(long timeMs, long endMs, String text, List<LyricWord> words) {
        public boolean hasWords() {
            return words != null && !words.isEmpty();
        }
    }

    public static final class LyricsTrack {
        public final String cacheKey;
        public final String sourceName;
        public final String submitter;
        public final List<LyricLine> lines;
        public final boolean hasWordSync;

        public LyricsTrack(String cacheKey, String sourceName, String submitter, List<LyricLine> rawLines) {
            this.cacheKey = cacheKey;
            this.sourceName = sourceName == null ? "Unknown" : sourceName;
            this.submitter = submitter == null ? "" : submitter;
            List<LyricLine> filtered = new ArrayList<>();
            boolean wordSync = false;
            if (rawLines != null) {
                for (LyricLine line : rawLines) {
                    if (line == null || line.text() == null || line.text().isBlank()) continue;
                    if (isPlaceholder(line.text())) continue;
                    filtered.add(line);
                    if (line.hasWords()) wordSync = true;
                }
            }
            filtered.sort(Comparator.comparingLong(LyricLine::timeMs));
            this.lines = List.copyOf(filtered);
            this.hasWordSync = wordSync;
        }

        /** Binary search: last line whose start time <= posMs, or -1 if before first line. */
        public int indexAt(long posMs) {
            int lo = 0;
            int hi = lines.size() - 1;
            int ans = -1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (lines.get(mid).timeMs() <= posMs) {
                    ans = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            return ans;
        }
    }

    public record ActiveSnapshot(
        LyricsTrack track,
        LyricLine prev,
        LyricLine current,
        LyricLine next,
        int activeIndex,
        long posMs,
        long lineElapsedMs
    ) {}

    private static final Gson GSON = new GsonBuilder().create();
    private static final String USER_AGENT = "PyLive/3.3.0 (https://github.com/Pyrooblastt)";

    private static final class HttpHolder {
        static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    private static final ExecutorService FETCH_POOL = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PyLive-Lyrics-Fetch");
        t.setDaemon(true);
        return t;
    });

    private static final Map<String, LyricsTrack> MEM_CACHE = new ConcurrentHashMap<>();
    private static volatile String activeKey = "";
    private static volatile LyricsTrack activeLyrics = null;
    private static volatile boolean loading = false;

    private static final Pattern LRC_LINE_PAT = Pattern.compile("((?:\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\])+)\\s*(.*)");
    private static final Pattern LRC_TIME_PAT = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern ENHANCED_WORD_PAT = Pattern.compile("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>([^<]*)");
    private static final Pattern TTML_P_PAT = Pattern.compile(
        "<p\\b([^>]*)>([\\s\\S]*?)</p>", Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TTML_SPAN_PAT = Pattern.compile(
        "<span\\b([^>]*)>([\\s\\S]*?)</span>", Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ATTR_BEGIN_PAT = Pattern.compile("\\bbegin\\s*=\\s*\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR_END_PAT = Pattern.compile("\\bend\\s*=\\s*\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAG_STRIP_PAT = Pattern.compile("<[^>]+>");

    private LyricsManager() {}

    public static boolean isLoading() {
        return loading;
    }

    public static LyricsTrack getActiveLyrics() {
        return activeLyrics;
    }

    public static void clear() {
        activeKey = "";
        activeLyrics = null;
        loading = false;
    }

    /** Called by YtDlpMusicManager whenever a new track starts playing. */
    public static void onTrackChanged(YtDlpMusicManager.Track track) {
        if (track == null) {
            clear();
            return;
        }
        String videoId = PureJavaYouTubeExtractor.extractVideoId(track.pageUrl());
        String key = !videoId.isEmpty() ? videoId : sanitizeCacheKey(track.author() + "_" + track.title());
        if (key.equals(activeKey) && (activeLyrics != null || loading)) {
            return;
        }
        activeKey = key;
        activeLyrics = null;

        LyricsTrack cached = MEM_CACHE.get(key);
        if (cached != null) {
            activeLyrics = cached;
            loading = false;
            return;
        }

        loading = true;
        final String fetchKey = key;
        final String fetchVideoId = videoId;
        FETCH_POOL.submit(() -> {
            try {
                LyricsTrack result = loadDiskCache(fetchKey);
                if (result == null && !fetchVideoId.isEmpty()) {
                    result = fetchFromUnison(fetchKey, fetchVideoId);
                }
                if (result == null) {
                    result = fetchFromLrclib(fetchKey, track.title(), track.author(), track.durationSec());
                }
                if (result != null && !result.lines.isEmpty()) {
                    MEM_CACHE.put(fetchKey, result);
                    saveDiskCache(result);
                    if (fetchKey.equals(activeKey)) {
                        activeLyrics = result;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (fetchKey.equals(activeKey)) {
                    loading = false;
                }
            }
        });
    }

    /** Returns the active lyric snapshot synced to current PCM playback time + user offset. */
    public static ActiveSnapshot getActiveSnapshot() {
        LyricsTrack track = activeLyrics;
        if (track == null || track.lines.isEmpty()) return null;
        if (YtDlpMusicManager.getCurrentTrack() == null) return null;

        PyLiveConfig cfg = PyLiveConfig.get();
        long posMs = YtDlpMusicManager.getCurrentPositionMs() + cfg.lyricsOffsetMs;
        int idx = track.indexAt(posMs);
        LyricLine prev = (idx > 0) ? track.lines.get(idx - 1) : null;
        LyricLine cur = (idx >= 0 && idx < track.lines.size()) ? track.lines.get(idx) : null;
        LyricLine next = (idx + 1 >= 0 && idx + 1 < track.lines.size()) ? track.lines.get(idx + 1) : null;
        long lineElapsed = (cur != null) ? Math.max(0L, posMs - cur.timeMs()) : 0L;
        return new ActiveSnapshot(track, prev, cur, next, idx, posMs, lineElapsed);
    }

    // =========================================================================
    // Source 1: Unison / Better Lyrics (YouTube videoId -> TTML word-sync)
    // =========================================================================
    private static LyricsTrack fetchFromUnison(String key, String videoId) {
        try {
            String url = "https://unison.betterlyrics.org/lyrics?v=" + URLEncoder.encode(videoId, StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) return null;

            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            if (!root.has("success") || !root.get("success").getAsBoolean()) return null;
            if (!root.has("data") || !root.get("data").isJsonObject()) return null;

            JsonObject data = root.getAsJsonObject("data");
            String rawLyrics = getStr(data, "lyrics");
            if (rawLyrics.isBlank()) return null;

            String format = getStr(data, "format").toLowerCase(Locale.ROOT);
            String submitter = "";
            if (data.has("submitter") && data.get("submitter").isJsonObject()) {
                submitter = getStr(data.getAsJsonObject("submitter"), "displayName");
            }

            List<LyricLine> lines = format.contains("ttml") || rawLyrics.contains("<tt")
                ? parseTtml(rawLyrics)
                : parseLrc(rawLyrics);
            if (lines.isEmpty()) return null;
            return new LyricsTrack(key, "Unison", submitter, lines);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // =========================================================================
    // Source 2: LRCLIB (Free public API -> LRC synced lyrics)
    // =========================================================================
    private static LyricsTrack fetchFromLrclib(String key, String rawTitle, String rawAuthor, int durationSec) {
        String[] cleaned = cleanTrackMeta(rawTitle, rawAuthor);
        String trackName = cleaned[0];
        String artistName = cleaned[1];
        if (trackName.isBlank()) return null;

        // 2a. Exact match via /api/get
        try {
            StringBuilder url = new StringBuilder("https://lrclib.net/api/get?track_name=")
                .append(URLEncoder.encode(trackName, StandardCharsets.UTF_8));
            if (!artistName.isBlank()) {
                url.append("&artist_name=").append(URLEncoder.encode(artistName, StandardCharsets.UTF_8));
            }
            if (durationSec > 10) {
                url.append("&duration=").append(durationSec);
            }
            LyricsTrack exact = requestLrclibObject(key, url.toString());
            if (exact != null && !exact.lines.isEmpty()) return exact;
        } catch (Throwable ignored) {}

        // 2b. Search fallback via /api/search?q=...
        try {
            String q = (artistName.isBlank() ? trackName : (artistName + " " + trackName)).trim();
            String url = "https://lrclib.net/api/search?q=" + URLEncoder.encode(q, StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200 || resp.body() == null) return null;

            JsonElement parsed = JsonParser.parseString(resp.body());
            if (!parsed.isJsonArray()) return null;
            JsonArray arr = parsed.getAsJsonArray();

            JsonObject best = null;
            int bestScore = Integer.MAX_VALUE;
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) continue;
                JsonObject obj = el.getAsJsonObject();
                String synced = getStr(obj, "syncedLyrics");
                if (synced.isBlank()) continue;
                int dur = obj.has("duration") && obj.get("duration").isJsonPrimitive()
                    ? (int) Math.round(obj.get("duration").getAsDouble()) : 0;
                int diff = (durationSec > 10 && dur > 0) ? Math.abs(dur - durationSec) : 0;
                if (diff < bestScore) {
                    bestScore = diff;
                    best = obj;
                }
            }
            if (best != null) {
                List<LyricLine> lines = parseLrc(getStr(best, "syncedLyrics"));
                if (!lines.isEmpty()) return new LyricsTrack(key, "LRCLIB", "", lines);
            }
        } catch (Throwable ignored) {}

        return null;
    }

    private static LyricsTrack requestLrclibObject(String key, String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() != 200 || resp.body() == null) return null;
            JsonObject obj = JsonParser.parseString(resp.body()).getAsJsonObject();
            String synced = getStr(obj, "syncedLyrics");
            if (synced.isBlank()) return null;
            List<LyricLine> lines = parseLrc(synced);
            if (lines.isEmpty()) return null;
            return new LyricsTrack(key, "LRCLIB", "", lines);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // =========================================================================
    // Parsers: TTML (word-level richsync) & LRC (line + enhanced word tags)
    // =========================================================================
    public static List<LyricLine> parseTtml(String xml) {
        List<LyricLine> out = new ArrayList<>();
        if (xml == null || xml.isBlank()) return out;

        Matcher pm = TTML_P_PAT.matcher(xml);
        while (pm.find()) {
            String attrs = pm.group(1);
            String body = pm.group(2);
            long pBegin = parseTtmlTime(extractAttr(attrs, ATTR_BEGIN_PAT));
            long pEnd = parseTtmlTime(extractAttr(attrs, ATTR_END_PAT));
            if (pBegin < 0) continue;

            List<LyricWord> words = new ArrayList<>();
            Matcher sm = TTML_SPAN_PAT.matcher(body);
            StringBuilder fullText = new StringBuilder();
            int lastEnd = 0;
            while (sm.find()) {
                String gap = unescapeXml(TAG_STRIP_PAT.matcher(body.substring(lastEnd, sm.start())).replaceAll(""));
                boolean hasGapSpace = !gap.isEmpty() && gap.chars().anyMatch(Character::isWhitespace);
                lastEnd = sm.end();

                String sAttrs = sm.group(1);
                String sText = unescapeXml(TAG_STRIP_PAT.matcher(sm.group(2)).replaceAll(""));
                long wBegin = parseTtmlTime(extractAttr(sAttrs, ATTR_BEGIN_PAT));
                long wEnd = parseTtmlTime(extractAttr(sAttrs, ATTR_END_PAT));
                if (wBegin >= 0 && !sText.isEmpty()) {
                    long dur = wEnd > wBegin ? (wEnd - wBegin) : 250L;
                    if (!words.isEmpty() && hasGapSpace) {
                        LyricWord prev = words.get(words.size() - 1);
                        if (!prev.text().endsWith(" ") && !sText.startsWith(" ")) {
                            words.set(words.size() - 1, new LyricWord(prev.startMs(), prev.durMs(), prev.text() + " "));
                        }
                    }
                    if (fullText.length() > 0 && hasGapSpace
                        && !Character.isWhitespace(fullText.charAt(fullText.length() - 1))
                        && !Character.isWhitespace(sText.charAt(0))) {
                        fullText.append(' ');
                    }
                    words.add(new LyricWord(wBegin, dur, sText));
                    fullText.append(sText);
                }
            }

            String lineText;
            if (!words.isEmpty()) {
                lineText = fullText.toString().replaceAll("\\s+", " ").trim();
            } else {
                lineText = unescapeXml(TAG_STRIP_PAT.matcher(body).replaceAll("")).replaceAll("\\s+", " ").trim();
            }
            if (!lineText.isBlank()) {
                long endMs = pEnd > pBegin ? pEnd : (pBegin + 4000L);
                out.add(new LyricLine(pBegin, endMs, lineText, words.isEmpty() ? null : words));
            }
        }
        out.sort(Comparator.comparingLong(LyricLine::timeMs));
        return out;
    }

    public static List<LyricLine> parseLrc(String lrc) {
        List<LyricLine> out = new ArrayList<>();
        if (lrc == null || lrc.isBlank()) return out;

        String[] rawLines = lrc.split("\\r?\\n");
        for (String raw : rawLines) {
            Matcher lm = LRC_LINE_PAT.matcher(raw.trim());
            if (!lm.matches()) continue;
            String tags = lm.group(1);
            String content = lm.group(2).trim();
            if (content.isEmpty()) continue;

            // Check for enhanced LRC word tags: <mm:ss.xx>word
            List<LyricWord> words = null;
            String plainContent = content;
            if (content.contains("<") && content.contains(">")) {
                List<LyricWord> parsedWords = new ArrayList<>();
                Matcher wm = ENHANCED_WORD_PAT.matcher(content);
                StringBuilder sb = new StringBuilder();
                while (wm.find()) {
                    long wMs = toMs(wm.group(1), wm.group(2), wm.group(3));
                    String wText = wm.group(4);
                    if (!wText.isEmpty()) {
                        parsedWords.add(new LyricWord(wMs, 300L, wText));
                        sb.append(wText);
                    }
                }
                if (!parsedWords.isEmpty()) {
                    // Fill accurate word durations from next word start
                    List<LyricWord> fixed = new ArrayList<>(parsedWords.size());
                    for (int i = 0; i < parsedWords.size(); i++) {
                        LyricWord cur = parsedWords.get(i);
                        long dur = (i + 1 < parsedWords.size())
                            ? Math.max(80L, parsedWords.get(i + 1).startMs() - cur.startMs())
                            : 450L;
                        fixed.add(new LyricWord(cur.startMs(), dur, cur.text()));
                    }
                    words = fixed;
                    plainContent = sb.toString().trim();
                }
            }

            Matcher tm = LRC_TIME_PAT.matcher(tags);
            while (tm.find()) {
                long ms = toMs(tm.group(1), tm.group(2), tm.group(3));
                out.add(new LyricLine(ms, ms + 4000L, plainContent, words));
            }
        }
        out.sort(Comparator.comparingLong(LyricLine::timeMs));

        // Update endMs to next line's startMs
        List<LyricLine> normalized = new ArrayList<>(out.size());
        for (int i = 0; i < out.size(); i++) {
            LyricLine cur = out.get(i);
            long end = (i + 1 < out.size()) ? Math.max(cur.timeMs() + 300L, out.get(i + 1).timeMs()) : (cur.timeMs() + 5000L);
            normalized.add(new LyricLine(cur.timeMs(), end, cur.text(), cur.words()));
        }
        return normalized;
    }

    // =========================================================================
    // Helpers: Title cleanup, Placeholder filter, Disk Cache
    // =========================================================================
    private static String[] cleanTrackMeta(String rawTitle, String rawAuthor) {
        String title = rawTitle == null ? "" : rawTitle.trim();
        String author = rawAuthor == null ? "" : rawAuthor.trim();

        // Strip common YouTube noise tags
        title = title.replaceAll("(?i)\\s*[\\(\\[](official\\s*(music\\s*)?video|official\\s*audio|official\\s*lyric\\s*video|lyrics?|mv|m/v|hd|4k|visualizer|live|audio|video)[\\)\\]]", "");
        title = title.replaceAll("(?i)\\s*\\|\\s*.*$", "").trim();
        author = author.replaceAll("(?i)\\s*-\\s*topic$", "").replaceAll("(?i)\\s*vevo$", "").trim();

        // If title is "Artist - Song", split it cleanly
        int dash = title.indexOf(" - ");
        if (dash > 0 && dash < title.length() - 3) {
            String left = title.substring(0, dash).trim();
            String right = title.substring(dash + 3).trim();
            if (!left.isEmpty() && !right.isEmpty()) {
                author = left;
                title = right;
            }
        }
        return new String[]{title, author};
    }

    private static boolean isPlaceholder(String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(Character.toLowerCase(c));
        }
        String t = sb.toString();
        if (t.isEmpty()) return false;
        return t.equals("instrumental") || t.equals("纯音乐") || t.startsWith("纯音乐请欣赏")
            || t.contains("没有填词的纯音乐") || t.equals("暂无歌词");
    }

    private static long toMs(String minStr, String secStr, String fracStr) {
        long min = Long.parseLong(minStr);
        long sec = Long.parseLong(secStr);
        long ms = 0;
        if (fracStr != null && !fracStr.isEmpty()) {
            if (fracStr.length() == 1) ms = Long.parseLong(fracStr) * 100L;
            else if (fracStr.length() == 2) ms = Long.parseLong(fracStr) * 10L;
            else ms = Long.parseLong(fracStr.substring(0, 3));
        }
        return min * 60_000L + sec * 1000L + ms;
    }

    private static long parseTtmlTime(String s) {
        if (s == null || s.isBlank()) return -1L;
        String t = s.trim();
        try {
            if (t.endsWith("ms")) {
                return Math.round(Double.parseDouble(t.substring(0, t.length() - 2)));
            }
            if (t.endsWith("s")) {
                return Math.round(Double.parseDouble(t.substring(0, t.length() - 1)) * 1000.0);
            }
            String[] parts = t.split(":");
            if (parts.length == 3) {
                double h = Double.parseDouble(parts[0]);
                double m = Double.parseDouble(parts[1]);
                double sec = Double.parseDouble(parts[2]);
                return Math.round((h * 3600.0 + m * 60.0 + sec) * 1000.0);
            } else if (parts.length == 2) {
                double m = Double.parseDouble(parts[0]);
                double sec = Double.parseDouble(parts[1]);
                return Math.round((m * 60.0 + sec) * 1000.0);
            }
            return Math.round(Double.parseDouble(t) * 1000.0);
        } catch (Exception ignored) {
            return -1L;
        }
    }

    private static String extractAttr(String attrs, Pattern pat) {
        Matcher m = pat.matcher(attrs);
        return m.find() ? m.group(1) : "";
    }

    private static String unescapeXml(String s) {
        return s.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'");
    }

    private static String getStr(JsonObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.get(key).isJsonNull()) return "";
        try {
            return obj.get(key).getAsString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String sanitizeCacheKey(String raw) {
        String s = raw == null ? "unknown" : raw.replaceAll("[^A-Za-z0-9_\\-]", "_");
        return s.length() > 64 ? s.substring(0, 64) : s;
    }

    private static Path cachePath(String key) {
        return FabricLoader.getInstance().getConfigDir().resolve("pylive/lyrics").resolve(sanitizeCacheKey(key) + ".json");
    }

    private static LyricsTrack loadDiskCache(String key) {
        try {
            Path p = cachePath(key);
            if (!Files.exists(p)) return null;
            String json = Files.readString(p, StandardCharsets.UTF_8);
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            String src = getStr(obj, "source");
            String sub = getStr(obj, "submitter");
            int schemaVer = obj.has("v") && obj.get("v").isJsonPrimitive() ? obj.get("v").getAsInt() : 1;
            if (schemaVer < 2 && src.startsWith("Unison")) return null;
            JsonArray arr = obj.getAsJsonArray("lines");
            if (arr == null || arr.isEmpty()) return null;
            List<LyricLine> lines = new ArrayList<>();
            for (JsonElement el : arr) {
                JsonObject lo = el.getAsJsonObject();
                long timeMs = lo.get("t").getAsLong();
                long endMs = lo.has("e") ? lo.get("e").getAsLong() : (timeMs + 4000L);
                String text = getStr(lo, "x");
                List<LyricWord> words = null;
                if (lo.has("w") && lo.get("w").isJsonArray()) {
                    words = new ArrayList<>();
                    for (JsonElement wel : lo.getAsJsonArray("w")) {
                        JsonObject wo = wel.getAsJsonObject();
                        words.add(new LyricWord(wo.get("s").getAsLong(), wo.get("d").getAsLong(), getStr(wo, "x")));
                    }
                }
                lines.add(new LyricLine(timeMs, endMs, text, words));
            }
            return new LyricsTrack(key, src, sub, lines);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void saveDiskCache(LyricsTrack track) {
        try {
            Path p = cachePath(track.cacheKey);
            Files.createDirectories(p.getParent());
            JsonObject root = new JsonObject();
            root.addProperty("v", 2);
            root.addProperty("source", track.sourceName);
            root.addProperty("submitter", track.submitter);
            JsonArray arr = new JsonArray();
            for (LyricLine line : track.lines) {
                JsonObject lo = new JsonObject();
                lo.addProperty("t", line.timeMs());
                lo.addProperty("e", line.endMs());
                lo.addProperty("x", line.text());
                if (line.hasWords()) {
                    JsonArray warr = new JsonArray();
                    for (LyricWord w : line.words()) {
                        JsonObject wo = new JsonObject();
                        wo.addProperty("s", w.startMs());
                        wo.addProperty("d", w.durMs());
                        wo.addProperty("x", w.text());
                        warr.add(wo);
                    }
                    lo.add("w", warr);
                }
                arr.add(lo);
            }
            root.add("lines", arr);
            Files.writeString(p, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {}
    }
}
