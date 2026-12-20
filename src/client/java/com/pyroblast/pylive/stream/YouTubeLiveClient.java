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
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Direct YouTube Live Chat poller with targeted liveChatRenderer continuation extraction,
 * bounded deduplication, and LiveSessionStats integration.
 */
public final class YouTubeLiveClient {
    private static final Pattern LIVE_CHAT_CONT_PATTERN = Pattern.compile("\"liveChatRenderer\"[\\s\\S]{0,2500}?\"continuation\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern API_KEY_PATTERN = Pattern.compile("\"INNERTUBE_API_KEY\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern CLIENT_VERSION_PATTERN = Pattern.compile("\"INNERTUBE_CONTEXT_CLIENT_VERSION\"\\s*:\\s*\"([^\"]+)\"");
    private static final String FALLBACK_CLIENT_VERSION = "2.20260301.01.00";
    private static final Pattern TITLE_PATTERN = Pattern.compile("<title>([^<]+)</title>");
    private static final Pattern VIEWER_PATTERN = Pattern.compile("\"viewCount\"\\s*:\\s*\"(\\d+)\"");
    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private volatile HttpClient httpClient;

    private volatile String activeTarget = "";
    private volatile String activeTitle = "";
    public String getActiveTarget() { return activeTarget; }
    public String getActiveTitle() { return activeTitle; }

    private HttpClient http() {
        HttpClient c = httpClient;
        if (c == null) {
            synchronized (this) {
                c = httpClient;
                if (c == null) {
                    CookieManager cm = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
                    try {
                        HttpCookie consent = new HttpCookie("CONSENT", "YES+cb.20240101-17-p0.en+FX+678");
                        consent.setDomain(".youtube.com"); consent.setPath("/");
                        HttpCookie socs = new HttpCookie("SOCS", "CAI");
                        socs.setDomain(".youtube.com"); socs.setPath("/");
                        cm.getCookieStore().add(URI.create("https://www.youtube.com/"), consent);
                        cm.getCookieStore().add(URI.create("https://www.youtube.com/"), socs);
                    } catch (Exception ignored) {}
                    c = HttpClient.newBuilder()
                        .cookieHandler(cm)
                        .connectTimeout(Duration.ofSeconds(10))
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build();
                    httpClient = c;
                }
            }
        }
        return c;
    }

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "PyLive-YouTube-Poller");
        t.setDaemon(true);
        return t;
    });

    private volatile ScheduledFuture<?> pollTask;
    private volatile boolean connected = false;
    private volatile boolean connecting = false;
    private volatile boolean initialHistorySkipped = false;
    private volatile String continuation = "";
    private volatile String apiKey = "";
    private volatile String clientVersion = FALLBACK_CLIENT_VERSION;
    private volatile int consecutiveErrors = 0;
    private volatile int emptyContinuationCount = 0;
    private volatile long lastErrLogMs = 0L;
    private final Set<String> seenIds = new LinkedHashSet<>();

    public boolean isConnected() { return connected; }
    public boolean isConnecting() { return connecting; }

    private static String extractContinuation(String html) {
        if (html == null || !html.contains("liveChatRenderer")) return "";
        Matcher lm = LIVE_CHAT_CONT_PATTERN.matcher(html);
        return lm.find() ? lm.group(1) : "";
    }

    private static String extractClientVersion(String html) {
        if (html == null) return FALLBACK_CLIENT_VERSION;
        Matcher m = CLIENT_VERSION_PATTERN.matcher(html);
        return m.find() ? m.group(1) : FALLBACK_CLIENT_VERSION;
    }

    public CompletableFuture<TikTokLiveClient.CheckResult> checkTarget(String rawTarget) {
        String url = resolveLiveUrl(rawTarget);
        if (url.isEmpty()) {
            return CompletableFuture.completedFuture(
                new TikTokLiveClient.CheckResult(TikTokLiveClient.CheckStatus.NOT_FOUND, "", "", "Empty YouTube target"));
        }

        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(15))
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .GET()
            .build();

        return http().sendAsync(req, HttpResponse.BodyHandlers.ofString())
            .thenApply(res -> {
                if (res.statusCode() == 404) {
                    return new TikTokLiveClient.CheckResult(TikTokLiveClient.CheckStatus.NOT_FOUND, "", "", "Channel/Video not found");
                }
                String body = res.body() == null ? "" : res.body();
                String cont = extractContinuation(body);
                Matcher km = API_KEY_PATTERN.matcher(body);
                String title = extractTitle(body, rawTarget);
                if (!cont.isEmpty() && km.find()) {
                    return new TikTokLiveClient.CheckResult(TikTokLiveClient.CheckStatus.LIVE, cont, title, "YouTube Live ready");
                }
                return new TikTokLiveClient.CheckResult(TikTokLiveClient.CheckStatus.OFFLINE, "", title, "No active YouTube livestream");
            })
            .exceptionally(ex -> new TikTokLiveClient.CheckResult(TikTokLiveClient.CheckStatus.ERROR, "", "", ex.getMessage()));
    }

    public CompletableFuture<Boolean> connect(String rawTarget) {
        disconnect();
        String url = resolveLiveUrl(rawTarget);
        if (url.isEmpty()) return CompletableFuture.completedFuture(false);
        connecting = true;

        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(15))
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .GET()
            .build();

        return http().sendAsync(req, HttpResponse.BodyHandlers.ofString())
            .thenApply(res -> {
                String body = res.body() == null ? "" : res.body();
                String cont = extractContinuation(body);
                Matcher km = API_KEY_PATTERN.matcher(body);
                if (cont.isEmpty() || !km.find()) {
                    StreamEventBus.publish(StreamEvent.system(StreamPlatform.YOUTUBE, "YouTube live chat not active"));
                    return false;
                }
                continuation = cont;
                apiKey = km.group(1);
                clientVersion = extractClientVersion(body);
                consecutiveErrors = 0;
                emptyContinuationCount = 0;
                connected = true;
                initialHistorySkipped = false;
                seenIds.clear();

                String title = extractTitle(body, rawTarget);
                activeTarget = rawTarget.trim();
                activeTitle = title;
                LiveSessionStats.onStreamConnected(StreamPlatform.YOUTUBE, activeTarget, title);
                Matcher vm = VIEWER_PATTERN.matcher(body);
                if (vm.find()) {
                    try { LiveSessionStats.updateViewerCount(Integer.parseInt(vm.group(1))); } catch (Exception ignored) {}
                }

                StreamEventBus.publish(StreamEvent.system(StreamPlatform.YOUTUBE, "Connected to YouTube Live: " + title));
                pollTask = scheduler.scheduleWithFixedDelay(this::pollOnce, 1, 2, TimeUnit.SECONDS);
                return true;
            })
            .exceptionally(ex -> {
                StreamEventBus.publish(StreamEvent.system(StreamPlatform.YOUTUBE, "YouTube error: " + ex.getMessage()));
                return false;
            })
            .whenComplete((ok, ex) -> connecting = false);
    }

    private void pollOnce() {
        if (!connected || continuation.isEmpty() || apiKey.isEmpty()) return;
        try {
            String endpoint = "https://www.youtube.com/youtubei/v1/live_chat/get_live_chat?key=" + apiKey;
            String cv = (clientVersion == null || clientVersion.isBlank()) ? FALLBACK_CLIENT_VERSION : clientVersion;
            String payload = "{\"context\":{\"client\":{\"clientName\":\"WEB\",\"clientVersion\":\"" + cv + "\"}},\"continuation\":\""
                + continuation + "\"}";
            HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/json")
                .header("X-YouTube-Client-Name", "1")
                .header("X-YouTube-Client-Version", cv)
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build();

            HttpResponse<String> res = http().send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                logThrottled("HTTP " + res.statusCode());
                handlePollFailure("HTTP " + res.statusCode());
                return;
            }

            consecutiveErrors = 0;
            JsonObject root = JsonParser.parseString(res.body()).getAsJsonObject();
            if (!root.has("continuationContents") || !root.getAsJsonObject("continuationContents").has("liveChatContinuation")) {
                if (++emptyContinuationCount >= 3) {
                    StreamEventBus.publish(StreamEvent.system(StreamPlatform.YOUTUBE, "YouTube livestream berakhir"));
                    disconnect();
                }
                return;
            }
            JsonObject liveChat = root.getAsJsonObject("continuationContents").getAsJsonObject("liveChatContinuation");

            boolean gotNextCont = false;
            if (liveChat.has("continuations")) {
                JsonArray conts = liveChat.getAsJsonArray("continuations");
                for (JsonElement el : conts) {
                    if (!el.isJsonObject()) continue;
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("invalidationContinuationData")) {
                        continuation = obj.getAsJsonObject("invalidationContinuationData").get("continuation").getAsString();
                        gotNextCont = true;
                    } else if (obj.has("timedContinuationData")) {
                        continuation = obj.getAsJsonObject("timedContinuationData").get("continuation").getAsString();
                        gotNextCont = true;
                    } else if (obj.has("reloadContinuationData")) {
                        continuation = obj.getAsJsonObject("reloadContinuationData").get("continuation").getAsString();
                        gotNextCont = true;
                    }
                }
            }
            if (!gotNextCont) {
                if (++emptyContinuationCount >= 3) {
                    StreamEventBus.publish(StreamEvent.system(StreamPlatform.YOUTUBE, "YouTube live chat ditutup / selesai"));
                    disconnect();
                    return;
                }
            } else {
                emptyContinuationCount = 0;
            }

            boolean emitEvents = initialHistorySkipped;
            initialHistorySkipped = true;
            if (liveChat.has("actions")) {
                for (JsonElement actionEl : liveChat.getAsJsonArray("actions")) {
                    try {
                        if (!actionEl.isJsonObject()) continue;
                        JsonObject action = actionEl.getAsJsonObject();
                        if (!action.has("addChatItemAction")) continue;
                        JsonObject item = action.getAsJsonObject("addChatItemAction").getAsJsonObject("item");
                        if (item == null) continue;
                        parseChatItem(item, emitEvents);
                    } catch (Exception itemEx) {
                        // Isolate malformed chat item so the rest of the batch is never dropped
                        logThrottled("Skipped malformed YT item: " + itemEx.getMessage());
                    }
                }
            }

            if (seenIds.size() > 2000) {
                var it = seenIds.iterator();
                for (int i = 0; i < 800 && it.hasNext(); i++) {
                    it.next();
                    it.remove();
                }
            }
        } catch (Exception e) {
            logThrottled(e.getClass().getSimpleName() + ": " + e.getMessage());
            handlePollFailure(e.getClass().getSimpleName());
        }
    }

    private void handlePollFailure(String reason) {
        if (++consecutiveErrors >= 5) {
            String target = activeTarget;
            disconnect();
            StreamEventBus.publish(StreamEvent.system(StreamPlatform.YOUTUBE,
                "YouTube terputus (" + reason + "), mencoba reconnect..."));
            if (target != null && !target.isBlank()) {
                CompletableFuture.runAsync(() -> {
                    try { Thread.sleep(3000L); } catch (InterruptedException ignored) { return; }
                    if (!connected && !connecting) connect(target);
                });
            }
        }
    }

    private void logThrottled(String msg) {
        long now = System.currentTimeMillis();
        if (now - lastErrLogMs >= 10_000L) {
            lastErrLogMs = now;
            System.err.println("[PyLive] YouTube poll warning: " + msg);
        }
    }

    private void parseChatItem(JsonObject item, boolean emitEvents) {
        if (item.has("liveChatTextMessageRenderer")) {
            JsonObject r = item.getAsJsonObject("liveChatTextMessageRenderer");
            String id = r.has("id") ? r.get("id").getAsString() : "";
            if (!id.isEmpty() && !seenIds.add(id)) return;
            if (!emitEvents) return;

            String author = r.has("authorName") ? r.getAsJsonObject("authorName").get("simpleText").getAsString() : "Viewer";
            StringBuilder msg = new StringBuilder();
            if (r.has("message") && r.getAsJsonObject("message").has("runs")) {
                for (JsonElement run : r.getAsJsonObject("message").getAsJsonArray("runs")) {
                    JsonObject ro = run.getAsJsonObject();
                    if (ro.has("text")) msg.append(ro.get("text").getAsString());
                }
            }
            boolean isMod = false;
            boolean isSub = false;
            if (r.has("authorBadges")) {
                for (JsonElement badgeEl : r.getAsJsonArray("authorBadges")) {
                    String badgeStr = badgeEl.toString().toUpperCase();
                    if (badgeStr.contains("MODERATOR") || badgeStr.contains("OWNER")) isMod = true;
                    if (badgeStr.contains("MEMBER") || badgeStr.contains("SPONSOR")) isSub = true;
                }
            }
            String avatarUrl = "";
            try {
                if (r.has("authorPhoto") && r.get("authorPhoto").isJsonObject()) {
                    var thumbs = r.getAsJsonObject("authorPhoto").getAsJsonArray("thumbnails");
                    if (thumbs != null && !thumbs.isEmpty()) {
                        avatarUrl = thumbs.get(thumbs.size() - 1).getAsJsonObject().get("url").getAsString();
                    }
                }
            } catch (Exception ignored) {}
            if (!msg.isEmpty()) {
                StreamEventBus.publish(StreamEvent.chatWithAvatar(StreamPlatform.YOUTUBE, author, author, msg.toString(), false, isSub, isMod, "", avatarUrl));
            }
        } else if (item.has("liveChatPaidMessageRenderer")) {
            JsonObject r = item.getAsJsonObject("liveChatPaidMessageRenderer");
            String id = r.has("id") ? r.get("id").getAsString() : "";
            if (!id.isEmpty() && !seenIds.add(id)) return;
            if (!emitEvents) return;

            String author = r.has("authorName") ? r.getAsJsonObject("authorName").get("simpleText").getAsString() : "Viewer";
            String amount = r.has("purchaseAmountText")
                ? r.getAsJsonObject("purchaseAmountText").get("simpleText").getAsString()
                : "SuperChat";
            String scAvatar = "";
            if (r.has("authorPhoto") && r.getAsJsonObject("authorPhoto").has("thumbnails")) {
                JsonArray thumbs = r.getAsJsonObject("authorPhoto").getAsJsonArray("thumbnails");
                if (!thumbs.isEmpty()) {
                    JsonObject last = thumbs.get(thumbs.size() - 1).getAsJsonObject();
                    if (last.has("url")) scAvatar = last.get("url").getAsString();
                }
            }
            StreamEventBus.publish(StreamEvent.giftWithAvatar(StreamPlatform.YOUTUBE, author, author,
                "superchat", amount, 1, 100, author + ":superchat", scAvatar));
        }
    }

    public void disconnect() {
        connecting = false;
        connected = false;
        LiveSessionStats.onStreamDisconnected(StreamPlatform.YOUTUBE);
        if (pollTask != null) {
            pollTask.cancel(true);
            pollTask = null;
        }
    }

    private static String extractTitle(String html, String fallback) {
        Matcher m = TITLE_PATTERN.matcher(html);
        if (m.find()) {
            return m.group(1).replace(" - YouTube", "").trim();
        }
        return "YouTube Live (" + fallback.trim() + ")";
    }

    private static String resolveLiveUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("http://") || s.startsWith("https://")) return s;
        if (s.startsWith("@")) return "https://www.youtube.com/" + s + "/live";
        if (s.startsWith("UC")) return "https://www.youtube.com/channel/" + s + "/live";
        return "https://www.youtube.com/@" + s + "/live";
    }
}
