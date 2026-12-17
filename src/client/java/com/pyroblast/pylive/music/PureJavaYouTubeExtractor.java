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
package com.pyroblast.pylive.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 100% Pure-Java YouTube search and audio stream resolver using YouTube InnerTube API.
 * Requires ZERO external binaries (no yt-dlp, no Python), making it fully compatible with
 * Android launchers such as Zalith Launcher and PojavLauncher.
 */
public final class PureJavaYouTubeExtractor {
    public record ResolvedAudio(
        String videoId,
        String title,
        String author,
        String streamUrl,
        String mimeType,
        int durationSec,
        String pageUrl,
        String userAgent,
        String thumbnailUrl,
        boolean isLive
    ) {}

    private static final class HttpHolder {
        static final HttpClient CLIENT = buildClient();
        private static HttpClient buildClient() {
            CookieManager cm = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
            try {
                HttpCookie c1 = new HttpCookie("CONSENT", "YES+cb.20240101-17-p0.en+FX+678");
                c1.setDomain(".youtube.com"); c1.setPath("/");
                HttpCookie c2 = new HttpCookie("SOCS", "CAI");
                c2.setDomain(".youtube.com"); c2.setPath("/");
                cm.getCookieStore().add(URI.create("https://www.youtube.com/"), c1);
                cm.getCookieStore().add(URI.create("https://www.youtube.com/"), c2);
            } catch (Exception ignored) {}
            return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .cookieHandler(cm)
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        }
    }

    private static volatile String cachedVisitorData = "";
    private static volatile long visitorDataFetchedMs = 0L;
    private static final AtomicBoolean VISITOR_FETCHING = new AtomicBoolean(false);
    private static volatile int lastWorkingClientIdx = 0;

    private record CachedSearch(List<YtDlpMusicManager.SearchResult> items, long expiresMs) {}
    private record CachedStream(ResolvedAudio audio, long expiresMs) {}

    private record PickedFormat(String url, String mimeType, int score) {}
    private static final Map<String, CachedSearch> SEARCH_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, CachedStream> STREAM_CACHE = new ConcurrentHashMap<>();

    private static final Object VISITOR_LOCK = new Object();
    private static volatile String lastFailureReason = "";

    public static String getLastFailureReason() {
        return lastFailureReason;
    }

    private static void recordFailure(String reason) {
        if (reason != null && !reason.isBlank()) {
            lastFailureReason = reason;
        }
    }

    /**
     * Ensures visitorData is primed synchronously on the very first request (up to 3.5s timeout)
     * so InnerTube does not reject/throttle the first song, then refreshes asynchronously every 30 min.
     */
    private static String ensureVisitorData() {
        long now = System.currentTimeMillis();
        if (cachedVisitorData.isEmpty()) {
            if (VISITOR_FETCHING.compareAndSet(false, true)) {
                RACE_POOL.submit(() -> {
                    try { fetchVisitorDataSync(); } finally { VISITOR_FETCHING.set(false); }
                });
            }
            long waitEnd = now + 750L;
            while (cachedVisitorData.isEmpty() && System.currentTimeMillis() < waitEnd) {
                try { Thread.sleep(20L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            return cachedVisitorData;
        }
        if ((now - visitorDataFetchedMs) >= 30 * 60_000L && VISITOR_FETCHING.compareAndSet(false, true)) {
            RACE_POOL.submit(() -> {
                try {
                    fetchVisitorDataSync();
                } finally {
                    VISITOR_FETCHING.set(false);
                }
            });
        }
        return cachedVisitorData;
    }

    private static void fetchVisitorDataSync() {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false"))
                .timeout(Duration.ofMillis(1800))
                .header("Content-Type", "application/json")
                .header("User-Agent", WEB_UA)
                .header("X-YouTube-Client-Name", "1")
                .header("X-YouTube-Client-Version", "2.20260301.01.00")
                .POST(HttpRequest.BodyPublishers.ofString("{\"context\":{\"client\":{\"clientName\":\"WEB\",\"clientVersion\":\"2.20260301.01.00\"}}}"))
                .build();
            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() >= 200 && resp.statusCode() < 300 && resp.body() != null) {
                JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
                if (root.has("responseContext") && root.get("responseContext").isJsonObject()) {
                    String vd = str(root.getAsJsonObject("responseContext"), "visitorData", "");
                    if (!vd.isBlank()) {
                        cachedVisitorData = vd;
                        visitorDataFetchedMs = System.currentTimeMillis();
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private static final String WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final Pattern VIDEO_ID_PAT = Pattern.compile(
        "(?:v=|youtu\\.be/|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})"
    );

    private record ClientProfile(String name, String clientNameId, String version, String userAgent, String extraJson, boolean isWeb) {}

    // Runtime health-checked Invidious & Piped pools (unhealthy hosts automatically enter 5-min cooldown)
    private static final List<String> INVIDIOUS_INSTANCES = List.of(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be",
        "https://inv.tux.pizza",
        "https://iv.ggtyler.dev",
        "https://invidious.tiekoetter.com",
        "https://invidious.perennialte.ch"
    );
    private static final List<String> PIPED_INSTANCES = List.of(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
        "https://pipedapi.leptons.xyz",
        "https://pipedapi.drgns.space"
    );
    private static final Map<String, Long> HOST_COOLDOWN_UNTIL = new ConcurrentHashMap<>();
    private static final long HOST_COOLDOWN_MS = 5 * 60_000L;

    private static boolean isHostHealthy(String baseUrl) {
        Long until = HOST_COOLDOWN_UNTIL.get(baseUrl);
        return until == null || System.currentTimeMillis() >= until;
    }

    private static void markHostUnhealthy(String baseUrl) {
        HOST_COOLDOWN_UNTIL.put(baseUrl, System.currentTimeMillis() + HOST_COOLDOWN_MS);
    }

    private static void markHostHealthy(String baseUrl) {
        HOST_COOLDOWN_UNTIL.remove(baseUrl);
    }

    private static volatile String lastWorkingInvidious = "";
    private static volatile String lastWorkingPiped = "";
    private static final ExecutorService RACE_POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "PyLive-MusicRace");
        t.setDaemon(true);
        return t;
    });

    static {
        RACE_POOL.submit(() -> {
            try { fetchVisitorDataSync(); } catch (Exception ignored) {}
        });
    }

    private static final String AUDIUS_API_BASE = "https://api.audius.co/v1";

    // Resilient InnerTube client chain (non-web native clients omit Origin/Referer & web visitorData to avoid 403)
    private static final List<ClientProfile> PLAYER_CLIENTS = List.of(
        new ClientProfile(
            "ANDROID_VR", "28", "1.71.26",
            "com.google.android.apps.youtube.vr.oculus/1.71.26 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            "\"deviceMake\":\"Oculus\",\"deviceModel\":\"Quest 3\",\"osName\":\"Android\",\"osVersion\":\"12L\",\"androidSdkVersion\":32",
            false
        ),
        new ClientProfile(
            "ANDROID_TESTSUITE", "30", "1.9",
            "com.google.android.youtube/1.9 (Linux; U; Android 12; en_US) gzip",
            "\"osName\":\"Android\",\"osVersion\":\"12\",\"androidSdkVersion\":31",
            false
        ),
        new ClientProfile(
            "TVHTML5", "7", "7.20250923.13.00",
            "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
            "\"platform\":\"TV\"",
            true
        ),
        new ClientProfile(
            "ANDROID_MUSIC", "21", "8.10.52",
            "com.google.android.apps.youtube.music/8.10.52 (Linux; U; Android 14; en_US) gzip",
            "\"osName\":\"Android\",\"osVersion\":\"14\",\"androidSdkVersion\":34",
            false
        ),
        new ClientProfile(
            "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "85", "2.0",
            WEB_UA,
            "\"clientScreen\":\"EMBED\"",
            true
        ),
        new ClientProfile(
            "ANDROID", "3", "20.14.38",
            "com.google.android.youtube/20.14.38 (Linux; U; Android 14; en_US) gzip",
            "\"osName\":\"Android\",\"osVersion\":\"14\",\"androidSdkVersion\":34",
            false
        )
    );

    private PureJavaYouTubeExtractor() {}

    public static String extractVideoId(String urlOrId) {
        if (urlOrId == null) return "";
        String s = urlOrId.trim();
        if (s.matches("[A-Za-z0-9_-]{11}")) return s;
        Matcher m = VIDEO_ID_PAT.matcher(s);
        return m.find() ? m.group(1) : "";
    }

    /** Searches YouTube via InnerTube /youtubei/v1/search without yt-dlp. */
    public static List<YtDlpMusicManager.SearchResult> search(String rawQuery, int maxResults) {
        List<YtDlpMusicManager.SearchResult> out = new ArrayList<>();
        if (rawQuery == null || rawQuery.isBlank()) return out;
        String q = rawQuery.trim();
        if (q.startsWith("ytsearch1:")) q = q.substring("ytsearch1:".length()).trim();
        else if (q.startsWith("ytsearch6:")) q = q.substring("ytsearch6:".length()).trim();

        String cacheKey = q.toLowerCase(Locale.ROOT) + "|" + maxResults;
        CachedSearch cs = SEARCH_CACHE.get(cacheKey);
        if (cs != null && System.currentTimeMillis() < cs.expiresMs()) {
            return new ArrayList<>(cs.items());
        }

        String directId = extractVideoId(q);
        if (!directId.isEmpty() && (q.startsWith("http://") || q.startsWith("https://"))) {
            ResolvedAudio resolved = resolveByVideoId(directId);
            if (resolved != null) {
                out.add(new YtDlpMusicManager.SearchResult(
                    resolved.title(), resolved.author(), resolved.pageUrl(), resolved.durationSec(), resolved.thumbnailUrl()
                ));
            }
            return out;
        }

        try {
            String visitorData = ensureVisitorData();
            JsonObject client = new JsonObject();
            client.addProperty("clientName", "WEB");
            client.addProperty("clientVersion", "2.20260301.01.00");
            client.addProperty("hl", "en");
            client.addProperty("gl", "US");
            if (!visitorData.isBlank()) client.addProperty("visitorData", visitorData);

            JsonObject context = new JsonObject();
            context.add("client", client);

            JsonObject payload = new JsonObject();
            payload.add("context", context);
            payload.addProperty("query", q);
            payload.addProperty("params", "EgIQAQ%3D%3D"); // Videos only

            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create("https://www.youtube.com/youtubei/v1/search?prettyPrint=false"))
                .timeout(Duration.ofMillis(2800))
                .header("Content-Type", "application/json")
                .header("User-Agent", WEB_UA)
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .header("X-YouTube-Client-Name", "1")
                .header("X-YouTube-Client-Version", "2.20260301.01.00");
            if (!visitorData.isBlank()) rb.header("X-Goog-Visitor-Id", visitorData);

            HttpRequest req = rb
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
                .build();

            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || resp.body() == null) return out;

            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            collectVideoRenderers(root, out, Math.max(1, maxResults));
        } catch (Exception ignored) {}
        if (out.isEmpty()) {
            out.addAll(searchAudius(q, Math.max(1, maxResults)));
        }
        if (!out.isEmpty()) {
            if (SEARCH_CACHE.size() > 64) SEARCH_CACHE.clear();
            SEARCH_CACHE.put(cacheKey, new CachedSearch(List.copyOf(out), System.currentTimeMillis() + 3 * 60_000L));
            // Background prefetch top result stream URL so clicking Play starts instantaneously
            String firstUrl = out.get(0).videoUrl();
            String firstId = extractVideoId(firstUrl);
            if (!firstId.isEmpty() && !STREAM_CACHE.containsKey(firstId)) {
                RACE_POOL.submit(() -> {
                    try { resolveByVideoId(firstId); } catch (Exception ignored) {}
                });
            }
        }
        return out;
    }

    /** Resolves a YouTube URL or search query into a direct playable audio stream URL. */
    public static ResolvedAudio resolve(String target) {
        if (target == null || target.isBlank()) return null;
        String clean = target.trim();
        if (clean.startsWith("ytsearch1:")) clean = clean.substring("ytsearch1:".length()).trim();

        // Direct Audius track URL support (100% Pure-Java MP3 stream, zero 403!)
        if (clean.startsWith("audius://")) {
            return resolveAudiusTrackId(clean.substring("audius://".length()));
        }

        String videoId = extractVideoId(clean);
        if (videoId.isEmpty()) {
            List<YtDlpMusicManager.SearchResult> found = search(clean, 4);
            for (YtDlpMusicManager.SearchResult sr : found) {
                if (sr.videoUrl().startsWith("audius://")) {
                    ResolvedAudio ar = resolveAudiusTrackId(sr.videoUrl().substring("audius://".length()));
                    if (ar != null && !ar.streamUrl().isBlank()) return ar;
                    continue;
                }
                String id = extractVideoId(sr.videoUrl());
                if (!id.isEmpty()) {
                    ResolvedAudio res = resolveByVideoId(id);
                    if (res != null && !res.streamUrl().isBlank()) return res;
                }
            }
            // Final zero-API fallback: Audius direct MP3 stream
            return resolveViaAudius(clean);
        }
        ResolvedAudio direct = resolveByVideoId(videoId);
        if (direct != null && !direct.streamUrl().isBlank()) return direct;
        return resolveViaInvidious(videoId, true);
    }

    public static void invalidateStreamCache(String videoId) {
        if (videoId != null && !videoId.isBlank()) {
            STREAM_CACHE.remove(videoId);
        }
    }

    public static ResolvedAudio resolveByVideoId(String videoId) {
        return resolveByVideoId(videoId, 0);
    }

    public static ResolvedAudio resolveByVideoId(String videoId, int startClientIdx) {
        if (videoId == null || videoId.isBlank()) return null;
        if (startClientIdx == 0) {
            CachedStream cached = STREAM_CACHE.get(videoId);
            if (cached != null && System.currentTimeMillis() < cached.expiresMs()) {
                return cached.audio();
            }
        }
        String visitorData = ensureVisitorData();
        int n = PLAYER_CLIENTS.size();
        int baseIdx = startClientIdx > 0 ? startClientIdx : lastWorkingClientIdx;

        // Prioritize ANDROID_VR (220ms head-start) since it returns unthrottled non-403 Opus/WebM URLs,
        // while racing the remaining clients in parallel with a tight 2.8s deadline.
        List<CompletableFuture<ResolvedAudio>> futures = new ArrayList<>(n);
        AtomicReference<ResolvedAudio> winner = new AtomicReference<>(null);
        for (int offset = 0; offset < n; offset++) {
            final int ord = offset;
            final int clientIdx = (Math.max(0, baseIdx) + offset) % n;
            final ClientProfile cp = PLAYER_CLIENTS.get(clientIdx);
            futures.add(CompletableFuture.supplyAsync(() -> {
                if (ord > 0) {
                    try { Thread.sleep(220L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return null; }
                }
                if (winner.get() != null) return null;
                ResolvedAudio res = resolveSingleClient(videoId, cp, visitorData);
                if (res != null && winner.compareAndSet(null, res)) {
                    lastWorkingClientIdx = clientIdx;
                    if (STREAM_CACHE.size() > 64) STREAM_CACHE.clear();
                    STREAM_CACHE.put(videoId, new CachedStream(res, System.currentTimeMillis() + 12 * 60_000L));
                }
                return res;
            }, RACE_POOL));
        }

        long deadline = System.currentTimeMillis() + 4500L;
        while (winner.get() == null && System.currentTimeMillis() < deadline) {
            boolean allDone = true;
            for (CompletableFuture<ResolvedAudio> f : futures) {
                if (!f.isDone()) { allDone = false; break; }
            }
            if (allDone) break;
            try { Thread.sleep(25L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        return winner.get();
    }

    private static boolean probeStreamPlayable(String streamUrl, String ua) {
        if (streamUrl == null || streamUrl.isBlank()) return false;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(streamUrl))
                .timeout(Duration.ofMillis(1800))
                .header("User-Agent", (ua != null && !ua.isBlank()) ? ua : WEB_UA)
                .header("Accept", "*/*")
                .header("Range", "bytes=0-0")
                .GET()
                .build();
            HttpResponse<java.io.InputStream> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
            int code = resp.statusCode();
            try { resp.body().close(); } catch (Exception ignored) {}
            if (code == 200 || code == 206) {
                String ctype = resp.headers().firstValue("content-type").orElse("").toLowerCase(Locale.ROOT);
                return !ctype.contains("text/html") && !ctype.contains("application/json");
            }
            // Retry probe once without Range header in case host rejects byte-range on first byte
            if (code == 403 || code == 416) {
                HttpRequest req2 = HttpRequest.newBuilder(URI.create(streamUrl))
                    .timeout(Duration.ofMillis(1500))
                    .header("User-Agent", (ua != null && !ua.isBlank()) ? ua : WEB_UA)
                    .header("Accept", "*/*")
                    .GET()
                    .build();
                HttpResponse<java.io.InputStream> resp2 = HttpHolder.CLIENT.send(req2, HttpResponse.BodyHandlers.ofInputStream());
                int code2 = resp2.statusCode();
                try { resp2.body().close(); } catch (Exception ignored) {}
                return code2 == 200 || code2 == 206;
            }
            return false;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static ResolvedAudio resolveSingleClient(String videoId, ClientProfile cp, String visitorData) {
        try {
            String vdField = (cp.isWeb() && !visitorData.isBlank()) ? (",\"visitorData\":\"" + escapeJson(visitorData) + "\"") : "";
            String thirdParty = cp.isWeb() ? ",\"thirdParty\":{\"embedUrl\":\"https://www.youtube.com/\"}" : "";
            String body = "{"
                + "\"videoId\":\"" + escapeJson(videoId) + "\","
                + "\"contentCheckOk\":true,"
                + "\"racyCheckOk\":true,"
                + "\"context\":{"
                + "\"client\":{"
                + "\"clientName\":\"" + cp.name() + "\","
                + "\"clientVersion\":\"" + cp.version() + "\","
                + "\"hl\":\"en\",\"gl\":\"US\","
                + cp.extraJson()
                + vdField
                + "}"
                + thirdParty
                + "}"
                + "}";

            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create("https://www.youtube.com/youtubei/v1/player?prettyPrint=false"))
                .timeout(Duration.ofMillis(2600))
                .header("Content-Type", "application/json")
                .header("User-Agent", cp.userAgent())
                .header("X-YouTube-Client-Name", cp.clientNameId())
                .header("X-YouTube-Client-Version", cp.version());
            if (cp.isWeb()) {
                rb.header("Origin", "https://www.youtube.com")
                  .header("Referer", "https://www.youtube.com/");
                if (!visitorData.isBlank()) rb.header("X-Goog-Visitor-Id", visitorData);
            }
            HttpRequest req = rb.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();

            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || resp.body() == null) return null;

            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            if (root.has("playabilityStatus") && root.get("playabilityStatus").isJsonObject()) {
                String pStatus = str(root.getAsJsonObject("playabilityStatus"), "status", "");
                if (!pStatus.isEmpty() && !"OK".equalsIgnoreCase(pStatus)) return null;
            }
            JsonObject details = root.has("videoDetails") && root.get("videoDetails").isJsonObject()
                ? root.getAsJsonObject("videoDetails") : null;
            JsonObject streaming = root.has("streamingData") && root.get("streamingData").isJsonObject()
                ? root.getAsJsonObject("streamingData") : null;
            if (streaming == null) return null;

            PickedFormat picked = pickBestPureJavaAudio(streaming);
            if (picked == null || picked.url().isBlank()) return null;
            if (!probeStreamPlayable(picked.url(), cp.userAgent())) return null;

            String title = details != null ? str(details, "title", "YouTube Audio") : "YouTube Audio";
            String author = details != null ? str(details, "author", "YouTube") : "YouTube";
            int duration = details != null ? parseIntSafe(str(details, "lengthSeconds", "0")) : 0;
            boolean isLive = details != null && details.has("isLiveContent") && details.get("isLiveContent").getAsBoolean() && duration <= 0;
            String pageUrl = "https://www.youtube.com/watch?v=" + videoId;
            String thumb = "https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg";

            return new ResolvedAudio(videoId, title, author, picked.url(), picked.mimeType(), duration, pageUrl, cp.userAgent(), thumb, isLive);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static PickedFormat pickBestPureJavaAudio(JsonObject streaming) {
        PickedFormat best = null;
        best = scanFormats(streaming, "adaptiveFormats", best);
        if (best == null) {
            best = scanFormats(streaming, "formats", best);
        }
        return best;
    }

    private static PickedFormat scanFormats(JsonObject streaming, String arrayKey, PickedFormat currentBest) {
        if (!streaming.has(arrayKey) || !streaming.get(arrayKey).isJsonArray()) return currentBest;
        PickedFormat best = currentBest;
        JsonArray arr = streaming.getAsJsonArray(arrayKey);
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject f = el.getAsJsonObject();
            String url = str(f, "url", "");
            if (url.isBlank()) continue;

            String mime = str(f, "mimeType", "").toLowerCase(Locale.ROOT);
            int itag = f.has("itag") && !f.get("itag").isJsonNull() ? f.get("itag").getAsInt() : 0;
            int bitrate = f.has("bitrate") && !f.get("bitrate").isJsonNull() ? f.get("bitrate").getAsInt() : 0;

            int score = 0;
            if (mime.contains("audio/webm") && mime.contains("opus")) {
                // Highest priority: WebM/Opus is decoded natively in 100% Pure Java via Concentus!
                score = 10000 + Math.min(bitrate / 100, 3000);
                if (itag == 251) score += 500;
                else if (itag == 250) score += 300;
                else if (itag == 249) score += 100;
            } else if (mime.contains("audio/ogg") || mime.contains("audio/mpeg") || mime.contains("audio/mp3")) {
                score = 5000 + Math.min(bitrate / 100, 2000);
            } else if (mime.startsWith("audio/") && !mime.contains("mp4") && !mime.contains("aac")) {
                score = 1000 + Math.min(bitrate / 100, 1000);
            } else {
                continue;
            }

            if (best == null || score > best.score()) {
                best = new PickedFormat(url, mime, score);
            }
        }
        return best;
    }

    private static void collectVideoRenderers(JsonElement node, List<YtDlpMusicManager.SearchResult> out, int maxResults) {
        if (out.size() >= maxResults || node == null) return;
        if (node.isJsonObject()) {
            JsonObject obj = node.getAsJsonObject();
            if (obj.has("videoRenderer") && obj.get("videoRenderer").isJsonObject()) {
                JsonObject vr = obj.getAsJsonObject("videoRenderer");
                String id = str(vr, "videoId", "");
                if (!id.isBlank()) {
                    String title = extractRunsText(vr.get("title"));
                    String author = extractRunsText(vr.get("ownerText"));
                    if (author.isBlank()) author = extractRunsText(vr.get("longBylineText"));
                    if (author.isBlank()) author = "YouTube";
                    String lenStr = extractRunsText(vr.get("lengthText"));
                    int durSec = parseDurationText(lenStr);
                    if (!title.isBlank()) {
                        out.add(new YtDlpMusicManager.SearchResult(
                            title, author, "https://www.youtube.com/watch?v=" + id, durSec,
                            "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg"
                        ));
                        if (out.size() >= maxResults) return;
                    }
                }
            }
            for (var entry : obj.entrySet()) {
                collectVideoRenderers(entry.getValue(), out, maxResults);
                if (out.size() >= maxResults) return;
            }
        } else if (node.isJsonArray()) {
            for (JsonElement el : node.getAsJsonArray()) {
                collectVideoRenderers(el, out, maxResults);
                if (out.size() >= maxResults) return;
            }
        }
    }

    private static String extractRunsText(JsonElement el) {
        if (el == null || !el.isJsonObject()) return "";
        JsonObject o = el.getAsJsonObject();
        if (o.has("simpleText") && !o.get("simpleText").isJsonNull()) {
            return o.get("simpleText").getAsString().trim();
        }
        if (o.has("runs") && o.get("runs").isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonElement r : o.getAsJsonArray("runs")) {
                if (r.isJsonObject() && r.getAsJsonObject().has("text")) {
                    sb.append(r.getAsJsonObject().get("text").getAsString());
                }
            }
            return sb.toString().trim();
        }
        return "";
    }

    private static int parseDurationText(String s) {
        if (s == null || s.isBlank() || !s.contains(":")) return 0;
        String[] parts = s.trim().split(":");
        int total = 0;
        for (String p : parts) {
            total = total * 60 + parseIntSafe(p);
        }
        return total;
    }

    private static int parseIntSafe(String s) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    private static String str(JsonObject o, String key, String def) {
        if (o != null && o.has(key) && !o.get(key).isJsonNull()) {
            try { return o.get(key).getAsString(); } catch (Exception ignored) {}
        }
        return def;
    }

    /**
     * Tier 2 Pure-Java fallback: Invidious Public API (/api/v1/videos/{id}).
     * When {@code useLocalProxy} is true, prefers proxied audio streams so Android/PC avoids googlevideo 403.
     */
    /**
     * Tier 2 Pure-Java fallback: Health-checked Invidious & Piped Public APIs.
     * Skips hosts in 5-minute cooldown after failures and races healthy instances in parallel.
     */
    public static ResolvedAudio resolveViaInvidious(String videoId, boolean useLocalProxy) {
        if (videoId == null || videoId.isBlank()) return null;
        String cachedInv = lastWorkingInvidious;
        String cachedPiped = lastWorkingPiped;

        // Parallel race across cached + all healthy Invidious & Piped instances (3.5s max)
        CompletableFuture<ResolvedAudio> winner = new CompletableFuture<>();
        List<CompletableFuture<Void>> tasks = new ArrayList<>();

        List<String> invPool = new ArrayList<>();
        if (!cachedInv.isBlank() && isHostHealthy(cachedInv)) invPool.add(cachedInv);
        for (String base : INVIDIOUS_INSTANCES) {
            if (!base.equals(cachedInv) && isHostHealthy(base)) invPool.add(base);
        }
        if (invPool.isEmpty()) invPool.addAll(INVIDIOUS_INSTANCES);

        for (String base : invPool) {
            tasks.add(CompletableFuture.runAsync(() -> {
                if (winner.isDone()) return;
                ResolvedAudio res = fetchFromSingleInvidious(base, videoId, useLocalProxy);
                if (res != null) {
                    markHostHealthy(base);
                    if (winner.complete(res)) lastWorkingInvidious = base;
                } else {
                    markHostUnhealthy(base);
                }
            }, RACE_POOL));
        }

        List<String> pipedPool = new ArrayList<>();
        if (!cachedPiped.isBlank() && isHostHealthy(cachedPiped)) pipedPool.add(cachedPiped);
        for (String base : PIPED_INSTANCES) {
            if (!base.equals(cachedPiped) && isHostHealthy(base)) pipedPool.add(base);
        }
        if (pipedPool.isEmpty()) pipedPool.addAll(PIPED_INSTANCES);

        for (String base : pipedPool) {
            tasks.add(CompletableFuture.runAsync(() -> {
                if (winner.isDone()) return;
                ResolvedAudio res = fetchFromSinglePiped(base, videoId);
                if (res != null) {
                    markHostHealthy(base);
                    if (winner.complete(res)) lastWorkingPiped = base;
                } else {
                    markHostUnhealthy(base);
                }
            }, RACE_POOL));
        }

        CompletableFuture.allOf(tasks.toArray(new CompletableFuture[0])).whenComplete((v, e) -> winner.complete(null));
        try {
            ResolvedAudio res = winner.get(3500, TimeUnit.MILLISECONDS);
            if (res == null) recordFailure("Invidious & Piped instances unavailable or returned no Opus/WebM/MP3 stream");
            return res;
        } catch (Exception ignored) {
            recordFailure("Invidious & Piped lookup timed out");
            return null;
        }
    }

    private static ResolvedAudio fetchFromSinglePiped(String base, String videoId) {
        try {
            String apiUrl = base + "/streams/" + URLEncoder.encode(videoId, StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder(URI.create(apiUrl))
                .timeout(Duration.ofMillis(2800))
                .header("User-Agent", WEB_UA)
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || resp.body() == null || !resp.body().startsWith("{")) {
                return null;
            }
            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            if (root.has("livestream") && root.get("livestream").getAsBoolean()) return null;
            String title = str(root, "title", "YouTube Audio");
            String author = str(root, "uploader", "YouTube");
            int duration = root.has("duration") && !root.get("duration").isJsonNull()
                ? root.get("duration").getAsInt() : 0;

            String bestUrl = "";
            String bestMime = "";
            int bestScore = -1;
            if (root.has("audioStreams") && root.get("audioStreams").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("audioStreams")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject f = el.getAsJsonObject();
                    String mime = str(f, "mimeType", "").toLowerCase(Locale.ROOT);
                    String codec = str(f, "codec", "").toLowerCase(Locale.ROOT);
                    String u = str(f, "url", "");
                    if (u.isBlank()) continue;
                    int score = 0;
                    if (mime.contains("audio/webm") && (codec.contains("opus") || mime.contains("opus"))) score = 10000;
                    else if (mime.contains("audio/ogg") || mime.contains("audio/mpeg")) score = 5000;
                    else continue; // skip m4a/mp4/aac
                    int br = f.has("bitrate") && !f.get("bitrate").isJsonNull() ? f.get("bitrate").getAsInt() : 0;
                    score += Math.min(br / 100, 2000);
                    if (score > bestScore) {
                        bestScore = score;
                        bestUrl = u;
                        bestMime = mime;
                    }
                }
            }
            if (!bestUrl.isBlank()) {
                return new ResolvedAudio(
                    videoId, title, author, bestUrl, bestMime, duration,
                    "https://www.youtube.com/watch?v=" + videoId, WEB_UA,
                    "https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg", false
                );
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static ResolvedAudio fetchFromSingleInvidious(String base, String videoId, boolean useLocalProxy) {
        try {
            String apiUrl = base + "/api/v1/videos/" + URLEncoder.encode(videoId, StandardCharsets.UTF_8)
                + (useLocalProxy ? "?local=true" : "");
            HttpRequest req = HttpRequest.newBuilder(URI.create(apiUrl))
                .timeout(Duration.ofMillis(2800))
                .header("User-Agent", WEB_UA)
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || resp.body() == null || !resp.body().startsWith("{")) {
                return null;
            }
            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            String title = str(root, "title", "YouTube Audio");
            String author = str(root, "author", "YouTube");
            int duration = root.has("lengthSeconds") && !root.get("lengthSeconds").isJsonNull()
                ? root.get("lengthSeconds").getAsInt() : 0;
            boolean isLive = root.has("liveNow") && root.get("liveNow").getAsBoolean();
            if (isLive) return null;

            String bestUrl = "";
            String bestMime = "";
            int bestScore = -1;
            if (root.has("adaptiveFormats") && root.get("adaptiveFormats").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("adaptiveFormats")) {
                    if (!el.isJsonObject()) continue;
                    JsonObject f = el.getAsJsonObject();
                    String mime = str(f, "type", "").toLowerCase(Locale.ROOT);
                    String u = str(f, "url", "");
                    if (u.isBlank()) continue;
                    if (u.startsWith("/")) u = base + u;
                    int score = 0;
                    if (mime.contains("audio/webm") && mime.contains("opus")) score = 10000;
                    else if (mime.contains("audio/ogg") || mime.contains("audio/mpeg")) score = 5000;
                    else continue;
                    int br = parseIntSafe(str(f, "bitrate", "0"));
                    score += Math.min(br / 100, 2000);
                    if (score > bestScore) {
                        bestScore = score;
                        bestUrl = u;
                        bestMime = mime;
                    }
                }
            }
            if (!bestUrl.isBlank()) {
                if (useLocalProxy && bestUrl.contains("googlevideo.com")) {
                    String itagParam = "251";
                    Matcher m = Pattern.compile("itag=(\\d+)").matcher(bestUrl);
                    if (m.find()) itagParam = m.group(1);
                    bestUrl = base + "/latest_version?id=" + URLEncoder.encode(videoId, StandardCharsets.UTF_8)
                        + "&itag=" + itagParam + "&local=true";
                }
                return new ResolvedAudio(
                    videoId, title, author, bestUrl, bestMime, duration,
                    "https://www.youtube.com/watch?v=" + videoId, WEB_UA,
                    "https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg", false
                );
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Tier 3 Zero-API fallback: Audius Open REST API (direct MP3 streams, decoded natively via JLayer).
     */
    public static List<YtDlpMusicManager.SearchResult> searchAudius(String query, int maxResults) {
        List<YtDlpMusicManager.SearchResult> out = new ArrayList<>();
        if (query == null || query.isBlank()) return out;
        try {
            String url = AUDIUS_API_BASE + "/tracks/search?query="
                + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8)
                + "&app_name=PyLiveMod";
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .header("User-Agent", WEB_UA)
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() < 200 || resp.statusCode() >= 300 || resp.body() == null) return out;
            JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
            if (!root.has("data") || !root.get("data").isJsonArray()) return out;
            for (JsonElement el : root.getAsJsonArray("data")) {
                if (out.size() >= maxResults) break;
                if (!el.isJsonObject()) continue;
                JsonObject t = el.getAsJsonObject();
                String id = str(t, "id", "");
                String title = str(t, "title", "");
                if (id.isBlank() || title.isBlank()) continue;
                String author = "Audius";
                if (t.has("user") && t.get("user").isJsonObject()) {
                    author = str(t.getAsJsonObject("user"), "name", "Audius");
                }
                int dur = t.has("duration") && !t.get("duration").isJsonNull() ? t.get("duration").getAsInt() : 0;
                String art = extractAudiusArtwork(t);
                out.add(new YtDlpMusicManager.SearchResult(title, author, "audius://" + id, dur, art));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static ResolvedAudio resolveViaAudius(String query) {
        return resolveViaAudius(query, 0);
    }

    /**
     * Strict Audius fallback: only accepts a candidate if title/author token overlap is >= 50%
     * AND (when expectedDurationSec > 0) duration is within +/-35% (or <= 90s difference),
     * preventing Audius from silently playing a completely wrong track.
     */
    public static ResolvedAudio resolveViaAudius(String query, int expectedDurationSec) {
        if (query == null || query.isBlank()) return null;
        List<YtDlpMusicManager.SearchResult> list = searchAudius(query, 8);
        if (list.isEmpty()) {
            recordFailure("Audius returned no matches for '" + query + "'");
            return null;
        }
        Set<String> queryTokens = tokenizeMeaningful(query);
        YtDlpMusicManager.SearchResult best = null;
        double bestScore = 0.0;

        for (YtDlpMusicManager.SearchResult cand : list) {
            if (cand.videoUrl() == null || !cand.videoUrl().startsWith("audius://")) continue;
            // Verify duration compatibility when expected duration is known
            if (expectedDurationSec > 0 && cand.durationSec() > 0) {
                int diff = Math.abs(cand.durationSec() - expectedDurationSec);
                double ratio = diff / (double) Math.max(1, expectedDurationSec);
                if (ratio > 0.35 && diff > 90) {
                    continue;
                }
            }
            Set<String> candTokens = tokenizeMeaningful(cand.title() + " " + cand.author());
            if (queryTokens.isEmpty() || candTokens.isEmpty()) continue;
            int hits = 0;
            for (String qt : queryTokens) {
                if (candTokens.contains(qt)) hits++;
            }
            double overlap = hits / (double) queryTokens.size();
            if (overlap >= 0.50 && overlap > bestScore) {
                bestScore = overlap;
                best = cand;
            }
        }

        if (best == null) {
            recordFailure("Audius rejected mismatched candidates for '" + query + "'");
            return null;
        }
        String id = best.videoUrl().substring("audius://".length());
        return new ResolvedAudio(
            "audius:" + id, best.title(), best.author(),
            AUDIUS_API_BASE + "/tracks/" + URLEncoder.encode(id, StandardCharsets.UTF_8) + "/stream?app_name=PyLiveMod",
            "audio/mpeg", best.durationSec(), best.videoUrl(), WEB_UA, best.thumbnailUrl(), false
        );
    }

    private static Set<String> tokenizeMeaningful(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null) return tokens;
        String cleaned = text.toLowerCase(Locale.ROOT)
            .replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ")
            .replaceAll("[^a-z0-9\\s]", " ");
        for (String tok : cleaned.split("\\s+")) {
            if (tok.length() < 2) continue;
            if (tok.equals("official") || tok.equals("video") || tok.equals("audio")
                || tok.equals("lyrics") || tok.equals("lyric") || tok.equals("mv")
                || tok.equals("hd") || tok.equals("4k") || tok.equals("feat")
                || tok.equals("ft") || tok.equals("topic") || tok.equals("vevo")) {
                continue;
            }
            tokens.add(tok);
        }
        return tokens;
    }

    public static ResolvedAudio resolveAudiusTrackId(String id) {
        if (id == null || id.isBlank()) return null;
        try {
            String url = AUDIUS_API_BASE + "/tracks/" + URLEncoder.encode(id.trim(), StandardCharsets.UTF_8) + "?app_name=PyLiveMod";
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .header("User-Agent", WEB_UA)
                .header("Accept", "application/json")
                .GET()
                .build();
            HttpResponse<String> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() >= 200 && resp.statusCode() < 300 && resp.body() != null) {
                JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
                JsonObject t = root.has("data") && root.get("data").isJsonObject() ? root.getAsJsonObject("data") : null;
                if (t != null) {
                    String title = str(t, "title", "Audius Track");
                    String author = t.has("user") && t.get("user").isJsonObject()
                        ? str(t.getAsJsonObject("user"), "name", "Audius") : "Audius";
                    int dur = t.has("duration") && !t.get("duration").isJsonNull() ? t.get("duration").getAsInt() : 0;
                    String art = extractAudiusArtwork(t);
                    return new ResolvedAudio(
                        "audius:" + id, title, author,
                        AUDIUS_API_BASE + "/tracks/" + URLEncoder.encode(id.trim(), StandardCharsets.UTF_8) + "/stream?app_name=PyLiveMod",
                        "audio/mpeg", dur, "audius://" + id.trim(), WEB_UA, art, false
                    );
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String extractAudiusArtwork(JsonObject track) {
        if (track != null && track.has("artwork") && track.get("artwork").isJsonObject()) {
            JsonObject art = track.getAsJsonObject("artwork");
            String a150 = str(art, "150x150", "");
            if (!a150.isBlank()) return a150;
            String a480 = str(art, "480x480", "");
            if (!a480.isBlank()) return a480;
        }
        return "";
    }

    /**
     * Region-aware Autoplay Recommender based on the first/current played track.
     * Keeps recommendations aligned with the local region & genre, and occasionally hops region
     * (every 4th track) while staying in the same music vibe/radio graph.
     */
    public static ResolvedAudio recommendNext(String seedVideoId, String seedTitle, String seedAuthor,
                                              Set<String> recentIds, int autoplayStep, int maxDurationSec) {
        String localCountry = Locale.getDefault().getCountry();
        if (localCountry == null || localCountry.length() != 2) localCountry = "ID";
        String localLang = Locale.getDefault().getLanguage();
        if (localLang == null || localLang.length() != 2) localLang = "id";

        // Occasionally hop region (every 4th track) while preserving the same music radio graph
        boolean crossRegionTurn = (autoplayStep > 0 && autoplayStep % 4 == 0);
        String gl = crossRegionTurn ? ("ID".equalsIgnoreCase(localCountry) ? "US" : "JP") : localCountry.toUpperCase(Locale.ROOT);
        String hl = crossRegionTurn ? "en" : localLang.toLowerCase(Locale.ROOT);

        if (seedVideoId != null && !seedVideoId.isBlank() && !seedVideoId.startsWith("audius:")) {
            try {
                String visitorData = ensureVisitorData();
                JsonObject client = new JsonObject();
                client.addProperty("clientName", "WEB");
                client.addProperty("clientVersion", "2.20260301.01.00");
                client.addProperty("hl", hl);
                client.addProperty("gl", gl);
                if (!visitorData.isBlank()) client.addProperty("visitorData", visitorData);

                JsonObject context = new JsonObject();
                context.add("client", client);

                JsonObject payload = new JsonObject();
                payload.add("context", context);
                payload.addProperty("videoId", seedVideoId);
                payload.addProperty("playlistId", "RD" + seedVideoId); // YouTube Radio Mix for same genre/vibe

                HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create("https://www.youtube.com/youtubei/v1/next?prettyPrint=false"))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", WEB_UA)
                    .header("Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com/watch?v=" + seedVideoId)
                    .header("X-YouTube-Client-Name", "1")
                    .header("X-YouTube-Client-Version", "2.20260301.01.00");
                if (!visitorData.isBlank()) rb.header("X-Goog-Visitor-Id", visitorData);

                HttpResponse<String> resp = HttpHolder.CLIENT.send(
                    rb.POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
                );
                if (resp.statusCode() >= 200 && resp.statusCode() < 300 && resp.body() != null) {
                    JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
                    List<String> candidates = new ArrayList<>();
                    collectRecommendedIds(root, candidates, 18);
                    for (String candId : candidates) {
                        if (candId.equals(seedVideoId) || (recentIds != null && recentIds.contains(candId))) continue;
                        ResolvedAudio res = resolveByVideoId(candId);
                        if (res == null || res.streamUrl().isBlank()) res = resolveViaInvidious(candId, true);
                        if (res != null && !res.isLive() && (maxDurationSec <= 0 || res.durationSec() <= maxDurationSec)) {
                            return res;
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        // Fallback: search similar music by artist/title
        String query = (seedAuthor != null && !seedAuthor.isBlank() && !"YouTube".equalsIgnoreCase(seedAuthor))
            ? (seedAuthor + " music")
            : (seedTitle != null ? seedTitle : "chill music");
        List<YtDlpMusicManager.SearchResult> results = search(query, 6);
        for (YtDlpMusicManager.SearchResult sr : results) {
            String cid = sr.videoUrl().startsWith("audius://") ? ("audius:" + sr.videoUrl().substring(9)) : extractVideoId(sr.videoUrl());
            if (cid.isBlank() || (recentIds != null && recentIds.contains(cid))) continue;
            if (maxDurationSec > 0 && sr.durationSec() > maxDurationSec) continue;
            ResolvedAudio res = resolve(sr.videoUrl());
            if (res != null && !res.isLive()) return res;
        }
        return null;
    }

    private static void collectRecommendedIds(JsonElement node, List<String> out, int limit) {
        if (node == null || out.size() >= limit) return;
        if (node.isJsonObject()) {
            JsonObject obj = node.getAsJsonObject();
            for (String key : new String[]{"playlistPanelVideoRenderer", "compactVideoRenderer", "lockupViewModel"}) {
                if (obj.has(key) && obj.get(key).isJsonObject()) {
                    JsonObject r = obj.getAsJsonObject(key);
                    String id = str(r, "videoId", str(r, "contentId", ""));
                    if (id.matches("[A-Za-z0-9_-]{11}") && !out.contains(id)) {
                        out.add(id);
                        if (out.size() >= limit) return;
                    }
                }
            }
            for (var e : obj.entrySet()) {
                collectRecommendedIds(e.getValue(), out, limit);
                if (out.size() >= limit) return;
            }
        } else if (node.isJsonArray()) {
            for (JsonElement el : node.getAsJsonArray()) {
                collectRecommendedIds(el, out, limit);
                if (out.size() >= limit) return;
            }
        }
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
