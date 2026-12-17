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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.music.PcmAudioOutput;
import com.pyroblast.pylive.music.PureJavaAudioDecoder;
import com.pyroblast.pylive.music.YtDlpMusicManager;
import com.pyroblast.pylive.util.PlatformEnv;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Multi-Connection External WebSocket Alert Manager for Saweria, SociaBuzz, Trakteer, TikFinity & Custom WS.
 * Each configured WebSocketOverlayConfig maintains an independent WebSocket session and routes alerts
 * to its own HUD overlay box.
 */
public final class ExternalAlertClient {
    private static final Pattern STREAM_KEY_PAT = Pattern.compile("streamKey=([A-Za-z0-9_\\-]+)");

    /** Lazy holder: the HttpClient (and its SSL init) is only built on first real use, never at game boot. */
    private static final class HttpHolder {
        static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    private static final ExecutorService ALERT_AUDIO_EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PyLive-AlertAudio");
        t.setDaemon(true);
        return t;
    });

    private static final class WsSession {
        final String overlayId;
        volatile String rawUrl = "";
        volatile String normalizedUrl = "";
        volatile WebSocket activeWs;
        volatile ServerSocket activeServer;
        volatile boolean running = false;
        volatile boolean connected = false;
        volatile String status = "Disconnected";
        volatile String ablyChannel = "";

        WsSession(String overlayId) {
            this.overlayId = overlayId;
        }

        void start(String url) {
            stop();
            if (url == null || url.isBlank()) {
                status = "URL kosong";
                return;
            }
            rawUrl = url.trim();
            int webhookPort = parseWebhookPort(rawUrl);
            if (webhookPort > 0) {
                normalizedUrl = "webhook://127.0.0.1:" + webhookPort + "/sociabuzz";
                running = true;
                status = "Starting Webhook :" + webhookPort + "...";
                CompletableFuture.runAsync(() -> runWebhookServer(webhookPort));
                return;
            }
            if (isSociaBuzzAlertPage(rawUrl)) {
                normalizedUrl = rawUrl;
                running = true;
                status = "Memeriksa SociaBuzz...";
                CompletableFuture.runAsync(() -> runSociaBuzzAlertBridge(rawUrl));
                return;
            }
            normalizedUrl = normalizeWsUrl(rawUrl);
            running = true;
            status = "Connecting (" + detectSource(normalizedUrl, "") + ")...";
            final String targetUrl = normalizedUrl;
            CompletableFuture.runAsync(() -> openSocketLoop(targetUrl));
        }

        void stop() {
            running = false;
            connected = false;
            status = "Disconnected";
            ablyChannel = "";
            WebSocket ws = activeWs;
            activeWs = null;
            if (ws != null) {
                try { ws.sendClose(WebSocket.NORMAL_CLOSURE, "disconnect"); } catch (Exception ignored) {}
            }
            ServerSocket srv = activeServer;
            activeServer = null;
            if (srv != null) {
                try { srv.close(); } catch (Exception ignored) {}
            }
        }

        private void runWebhookServer(int port) {
            try (ServerSocket server = new ServerSocket()) {
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress("0.0.0.0", port));
                activeServer = server;
                connected = true;
                status = "Webhook Aktif (:" + port + ")";
                StreamEventBus.publish(StreamEvent.system(StreamPlatform.TIKTOK,
                    "SociaBuzz Webhook aktif di http://127.0.0.1:" + port + "/sociabuzz"));
                while (running && !server.isClosed()) {
                    try {
                        Socket client = server.accept();
                        CompletableFuture.runAsync(() -> handleWebhookClient(client));
                    } catch (Exception e) {
                        if (running) status = "Webhook Error: " + e.getMessage();
                    }
                }
            } catch (Exception e) {
                connected = false;
                if (running) status = "Port :" + port + " gagal: " + e.getMessage();
            } finally {
                activeServer = null;
                connected = false;
            }
        }

        private void handleWebhookClient(Socket client) {
            try (Socket s = client) {
                s.setSoTimeout(5000);
                BufferedInputStream in = new BufferedInputStream(s.getInputStream());
                StringBuilder hdr = new StringBuilder();
                int prev = -1, cur;
                int contentLength = 0;
                while ((cur = in.read()) != -1) {
                    hdr.append((char) cur);
                    if (hdr.length() >= 4 && hdr.substring(hdr.length() - 4).equals("\r\n\r\n")) {
                        break;
                    }
                    if (hdr.length() > 16384) break;
                }
                for (String line : hdr.toString().split("\r\n")) {
                    if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                        try {
                            contentLength = Math.min(262144, Integer.parseInt(line.substring(15).trim()));
                        } catch (Exception ignored) {}
                    }
                }
                String body = "";
                if (contentLength > 0) {
                    byte[] buf = in.readNBytes(contentLength);
                    body = new String(buf, StandardCharsets.UTF_8);
                }
                if (!body.isBlank()) {
                    handlePayload(body);
                }
                byte[] resp = ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                    + "Access-Control-Allow-Origin: *\r\nContent-Length: 15\r\nConnection: close\r\n\r\n"
                    + "{\"status\":\"ok\"}").getBytes(StandardCharsets.UTF_8);
                OutputStream out = s.getOutputStream();
                out.write(resp);
                out.flush();
            } catch (Exception ignored) {}
        }

        private void runSociaBuzzAlertBridge(String pageUrl) {
            int backoffMs = 2500;
            while (running) {
                try {
                    String channelId = extractSociaBuzzChannelId(pageUrl);
                    String authUrl = "https://sociabuzz.com/pro/ably/auth";
                    String clientId = channelId.isBlank() ? "" : (channelId + "_overlay");

                    // Try fetching the overlay HTML to discover exact authUrl, clientId, and channel
                    try {
                        HttpRequest pageReq = HttpRequest.newBuilder(URI.create(pageUrl))
                            .timeout(Duration.ofSeconds(10))
                            .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
                            .GET()
                            .build();
                        HttpResponse<String> pageRes = HttpHolder.CLIENT.send(pageReq, HttpResponse.BodyHandlers.ofString());
                        String html = pageRes.body() == null ? "" : pageRes.body();

                        Matcher chMat = Pattern.compile("channels\\.get\\s*\\(\\s*[\"']([^\"']+)[\"']\\s*\\)").matcher(html);
                        if (chMat.find()) {
                            channelId = chMat.group(1).trim();
                        }
                        Matcher cidMat = Pattern.compile("clientId\\s*=\\s*[\"']([^\"']+)[\"']").matcher(html);
                        if (cidMat.find()) {
                            clientId = cidMat.group(1).trim();
                        } else if (!channelId.isBlank()) {
                            clientId = channelId + "_overlay";
                        }
                        Matcher authMat = Pattern.compile("authUrl\\s*:\\s*[\"'](https?://[^\"']+)[\"']").matcher(html);
                        if (authMat.find()) {
                            authUrl = authMat.group(1).trim();
                        }
                    } catch (Exception ignored) {}

                    if (channelId.isBlank()) {
                        connected = false;
                        status = "ID SociaBuzz tidak ditemukan di URL";
                        return;
                    }
                    if (clientId.isBlank()) clientId = channelId + "_overlay";
                    this.ablyChannel = channelId;

                    // Step 1: Request signed Ably TokenRequest from SociaBuzz
                    long rnd1 = ThreadLocalRandom.current().nextLong(1_000_000_000_000_000L, 9_999_999_999_999_999L);
                    String sep = authUrl.contains("?") ? "&" : "?";
                    String tokenReqUrl = authUrl + sep + "clientId=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8) + "&rnd=" + rnd1;
                    status = "Auth Ably (SociaBuzz)...";
                    HttpRequest authReq = HttpRequest.newBuilder(URI.create(tokenReqUrl))
                        .timeout(Duration.ofSeconds(10))
                        .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
                        .header("Referer", pageUrl)
                        .header("Accept", "application/json")
                        .GET()
                        .build();
                    HttpResponse<String> authRes = HttpHolder.CLIENT.send(authReq, HttpResponse.BodyHandlers.ofString());
                    if (authRes.statusCode() < 200 || authRes.statusCode() >= 300) {
                        throw new IllegalStateException("SociaBuzz Ably auth HTTP " + authRes.statusCode());
                    }
                    String tokenReqBody = authRes.body();
                    JsonObject tokenReqObj = JsonParser.parseString(tokenReqBody).getAsJsonObject();
                    String keyName = str(tokenReqObj, "keyName", "");
                    if (keyName.isBlank()) {
                        throw new IllegalStateException("Ably keyName kosong");
                    }

                    // Step 2: Exchange signed TokenRequest for an Ably access_token
                    long rnd2 = ThreadLocalRandom.current().nextLong(1_000_000_000_000_000L, 9_999_999_999_999_999L);
                    String ablyRestUrl = "https://rest.ably.io/keys/" + URLEncoder.encode(keyName, StandardCharsets.UTF_8)
                        + "/requestToken?rnd=" + rnd2;
                    HttpRequest ablyReq = HttpRequest.newBuilder(URI.create(ablyRestUrl))
                        .timeout(Duration.ofSeconds(10))
                        .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
                        .header("Origin", "https://sociabuzz.com")
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(tokenReqBody, StandardCharsets.UTF_8))
                        .build();
                    HttpResponse<String> ablyRes = HttpHolder.CLIENT.send(ablyReq, HttpResponse.BodyHandlers.ofString());
                    if (ablyRes.statusCode() < 200 || ablyRes.statusCode() >= 300) {
                        throw new IllegalStateException("Ably requestToken HTTP " + ablyRes.statusCode());
                    }
                    JsonObject ablyTokenObj = JsonParser.parseString(ablyRes.body()).getAsJsonObject();
                    String accessToken = str(ablyTokenObj, "token", "");
                    if (accessToken.isBlank()) {
                        throw new IllegalStateException("Ably access_token kosong");
                    }

                    // Step 3: Connect to Ably Realtime WebSocket (single session; outer loop refreshes token on close)
                    String wsUrl = "wss://realtime.ably.io/?access_token="
                        + URLEncoder.encode(accessToken, StandardCharsets.UTF_8)
                        + "&format=json&heartbeats=true&v=2&agent=ably-js%2F1.2.50%20browser";
                    normalizedUrl = wsUrl;
                    openSingleSocket(wsUrl);
                    backoffMs = 2500;
                } catch (Exception e) {
                    connected = false;
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    status = "Retry (SociaBuzz): " + (cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName());
                }

                if (!running) break;
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                backoffMs = Math.min(15000, backoffMs + 2500);
            }
        }

        private void openSocketLoop(String wsUrl) {
            int backoffMs = 2500;
            while (running) {
                try {
                    openSingleSocket(wsUrl);
                    backoffMs = 2500;
                } catch (Exception e) {
                    connected = false;
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    status = "Retry: " + cause.getClass().getSimpleName()
                        + (cause.getMessage() != null ? (" - " + cause.getMessage()) : "");
                }

                if (!running) break;
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                backoffMs = Math.min(15000, backoffMs + 2500);
            }
        }

        private void openSingleSocket(String wsUrl) {
                    StringBuilder frameBuf = new StringBuilder();
                    CompletableFuture<Void> closedFuture = new CompletableFuture<>();
                    String srcName = detectSource(wsUrl, "");

                    WebSocket.Builder builder = HttpHolder.CLIENT.newWebSocketBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36");
                    if (wsUrl.contains("saweria.co")) {
                        builder.header("Origin", "https://saweria.co");
                    } else if (wsUrl.contains("sociabuzz.com")) {
                        builder.header("Origin", "https://sociabuzz.com");
                    }

                    WebSocket ws = builder.buildAsync(URI.create(wsUrl), new WebSocket.Listener() {
                        @Override
                        public void onOpen(WebSocket webSocket) {
                            activeWs = webSocket;
                            if (ablyChannel != null && !ablyChannel.isBlank()) {
                                status = "Attaching (" + srcName + ")...";
                            } else {
                                connected = true;
                                status = "Connected (" + srcName + ")";
                                PyLiveConfig.WebSocketOverlayConfig ov = PyLiveConfig.get().findWsOverlay(overlayId);
                                String label = ov != null ? ov.name : srcName;
                                StreamEventBus.publish(StreamEvent.system(StreamPlatform.TIKTOK, label + " WebSocket terhubung!"));
                            }
                            webSocket.request(1);
                        }

                        @Override
                        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                            frameBuf.append(data);
                            if (last) {
                                String payload = frameBuf.toString();
                                frameBuf.setLength(0);
                                handlePayload(payload);
                            }
                            webSocket.request(1);
                            return null;
                        }

                        @Override
                        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                            connected = false;
                            status = "Reconnecting (" + srcName + ")...";
                            closedFuture.complete(null);
                            return null;
                        }

                        @Override
                        public void onError(WebSocket webSocket, Throwable error) {
                            connected = false;
                            String msg = error == null ? "connection lost" : error.getMessage();
                            status = "Error: " + (msg == null ? error.getClass().getSimpleName() : msg);
                            closedFuture.complete(null);
                        }
                    }).join();

                    activeWs = ws;
                    closedFuture.join();
        }

        private void handlePayload(String raw) {
            if (raw == null || raw.isBlank()) return;
            String trimmed = raw.trim();

            if (trimmed.startsWith("42")) {
                int arrIdx = trimmed.indexOf('[');
                if (arrIdx >= 0) {
                    try {
                        var arr = JsonParser.parseString(trimmed.substring(arrIdx)).getAsJsonArray();
                        if (arr.size() >= 2 && arr.get(1).isJsonObject()) {
                            processJsonObject(arr.get(0).getAsString(), arr.get(1).getAsJsonObject());
                            return;
                        }
                    } catch (Exception ignored) {}
                }
            }
            if (trimmed.equals("2")) {
                WebSocket ws = activeWs;
                if (ws != null) ws.sendText("3", true);
                return;
            }

            try {
                JsonElement el = JsonParser.parseString(trimmed);
                if (!el.isJsonObject()) return;
                JsonObject obj = el.getAsJsonObject();
                if (obj.has("action") && obj.get("action").isJsonPrimitive()) {
                    int action = obj.get("action").getAsInt();
                    if (action == 0) {
                        // Ably heartbeat
                        return;
                    }
                    if (action == 4) {
                        // Ably CONNECTED -> attach to channel
                        WebSocket ws = activeWs;
                        if (ws != null && ablyChannel != null && !ablyChannel.isBlank()) {
                            JsonObject attach = new JsonObject();
                            attach.addProperty("action", 10);
                            attach.addProperty("channel", ablyChannel);
                            ws.sendText(attach.toString(), true);
                        }
                        return;
                    }
                    if (action == 11) {
                        // Ably ATTACHED
                        connected = true;
                        status = "Connected (SociaBuzz)";
                        PyLiveConfig.WebSocketOverlayConfig ov = PyLiveConfig.get().findWsOverlay(overlayId);
                        String label = ov != null ? ov.name : "SociaBuzz";
                        StreamEventBus.publish(StreamEvent.system(StreamPlatform.TIKTOK,
                            label + " Ably terhubung! (Channel " + ablyChannel + ")"));
                        return;
                    }
                    if (action == 15 && obj.has("messages") && obj.get("messages").isJsonArray()) {
                        // Ably MESSAGE
                        for (JsonElement msgEl : obj.getAsJsonArray("messages")) {
                            if (!msgEl.isJsonObject()) continue;
                            JsonObject msgObj = msgEl.getAsJsonObject();
                            String msgName = str(msgObj, "name", "");
                            if ("alert.hide".equalsIgnoreCase(msgName)) continue;
                            if (!msgObj.has("data") || msgObj.get("data").isJsonNull()) continue;
                            JsonElement dataEl = msgObj.get("data");
                            JsonObject payloadObj = null;
                            if (dataEl.isJsonObject()) {
                                payloadObj = dataEl.getAsJsonObject();
                            } else if (dataEl.isJsonPrimitive()) {
                                try {
                                    JsonElement parsed = JsonParser.parseString(dataEl.getAsString());
                                    if (parsed.isJsonObject()) payloadObj = parsed.getAsJsonObject();
                                } catch (Exception ignored) {}
                            }
                            if (payloadObj != null) {
                                processJsonObject("sociabuzz", payloadObj);
                            }
                        }
                        return;
                    }
                    if (action == 9 || action == 13 || action == 14) {
                        // Ably DISCONNECTED / CLOSED / ERROR -> trigger reconnect with fresh token
                        connected = false;
                        WebSocket ws = activeWs;
                        if (ws != null) {
                            try { ws.sendClose(WebSocket.NORMAL_CLOSURE, "ably_reconnect"); } catch (Exception ignored) {}
                        }
                        return;
                    }
                    return;
                }
                String type = str(obj, "type", str(obj, "event", "donation")).toLowerCase(Locale.ROOT);
                if ("ping".equals(type) || "pong".equals(type) || "heartbeat".equals(type)) return;

                if (obj.has("data") && obj.get("data").isJsonArray()) {
                    for (JsonElement item : obj.getAsJsonArray("data")) {
                        if (item.isJsonObject()) processJsonObject(type, item.getAsJsonObject());
                    }
                    return;
                }
                JsonObject data = obj.has("data") && obj.get("data").isJsonObject()
                    ? obj.getAsJsonObject("data") : obj;
                processJsonObject(type, data);
            } catch (Exception ignored) {}
        }

        private void processJsonObject(String eventType, JsonObject d) {
            String lower = eventType == null ? "" : eventType.toLowerCase(Locale.ROOT);

            if (lower.contains("chat") || lower.contains("comment")) {
                String user = firstStr(d, "uniqueId", "username", "user", "sender");
                String nick = firstStr(d, "nickname", "displayName", "name", user);
                String msg = firstStr(d, "comment", "message", "text", "");
                if (!msg.isBlank()) {
                    StreamEventBus.publish(StreamEvent.chat(StreamPlatform.TIKTOK, user, nick, msg, false, false, false));
                }
                return;
            }

            String donor = firstStr(d, "donator", "donator_name", "supporter", "supporter_name", "sender", "username", "nickname", "name", "from");
            if (donor.isBlank()) donor = "Supporter";
            String msg = firstStr(d, "message", "note", "comment", "text", "");
            String currency = firstStr(d, "currency", "Rp");
            long amount = firstLong(d, "amount_raw", "amount", "nominal", "price", "value");
            String amountText = amount > 0
                ? (currency + " " + NumberFormat.getIntegerInstance(Locale.of("id", "ID")).format(amount))
                : firstStr(d, "amount_formatted", "formatted_amount", "Support");

            String source = detectSource(normalizedUrl, lower);
            String mediaUrl = firstStr(d, "tts", "vn", "voice_note", "sound_yes", "soundboard", "audio_url", "audioUrl", "sound_url", "soundUrl", "media_url", "mediaUrl", "video_url");

            if (mediaUrl.isBlank() && d.has("media") && d.get("media").isJsonObject()) {
                JsonObject m = d.getAsJsonObject("media");
                mediaUrl = firstStr(m, "url", "audio", "src", "link");
            }

            StreamEventBus.publish(StreamEvent.donation(overlayId, source, donor, amountText, msg, mediaUrl));

            PyLiveConfig.WebSocketOverlayConfig ovCfg = PyLiveConfig.get().findWsOverlay(overlayId);
            boolean playAudio = ovCfg != null ? ovCfg.playAudio : true;
            boolean autoPause = ovCfg != null ? ovCfg.autoPauseMusic : true;
            if (playAudio && !mediaUrl.isBlank() && isSafeHttpUrl(mediaUrl)) {
                final String audioLink = mediaUrl;
                final boolean shouldDuck = autoPause;
                ALERT_AUDIO_EXEC.submit(() -> playAlertMediaWithMusicDuck(audioLink, shouldDuck));
            }
        }
    }

    private final Map<String, WsSession> sessions = new ConcurrentHashMap<>();

    public void syncAll(List<PyLiveConfig.WebSocketOverlayConfig> overlays) {
        Set<String> keep = new HashSet<>();
        if (overlays != null) {
            for (PyLiveConfig.WebSocketOverlayConfig ov : overlays) {
                if (ov == null || ov.id == null || ov.id.isBlank()) continue;
                keep.add(ov.id);
                if (ov.enabled && ov.url != null && !ov.url.isBlank()) {
                    WsSession s = sessions.computeIfAbsent(ov.id, WsSession::new);
                    if (!s.running || !ov.url.trim().equals(s.rawUrl)) {
                        s.start(ov.url);
                    }
                } else {
                    WsSession s = sessions.get(ov.id);
                    if (s != null && s.running) s.stop();
                }
            }
        }
        sessions.entrySet().removeIf(e -> {
            if (!keep.contains(e.getKey())) {
                e.getValue().stop();
                return true;
            }
            return false;
        });
    }

    public void connectOverlay(PyLiveConfig.WebSocketOverlayConfig ov) {
        if (ov == null || ov.id == null) return;
        WsSession s = sessions.computeIfAbsent(ov.id, WsSession::new);
        s.start(ov.url);
    }

    public void disconnectOverlay(String overlayId) {
        if (overlayId == null) return;
        WsSession s = sessions.get(overlayId);
        if (s != null) s.stop();
    }

    public void disconnectAll() {
        for (WsSession s : sessions.values()) s.stop();
        sessions.clear();
    }

    public boolean isConnected(String overlayId) {
        WsSession s = overlayId != null ? sessions.get(overlayId) : null;
        return s != null && s.connected;
    }

    public String getStatus(String overlayId) {
        WsSession s = overlayId != null ? sessions.get(overlayId) : null;
        return s != null ? s.status : "Disconnected";
    }

    public int getConnectedCount() {
        int c = 0;
        for (WsSession s : sessions.values()) {
            if (s.connected) c++;
        }
        return c;
    }

    private static String normalizeWsUrl(String url) {
        String low = url.toLowerCase(Locale.ROOT);
        Matcher m = STREAM_KEY_PAT.matcher(url);
        if (low.contains("saweria") && m.find()) {
            return "wss://events.saweria.co/stream?streamKey=" + m.group(1);
        }
        if (url.matches("[a-fA-F0-9]{24,64}")) {
            return "wss://events.saweria.co/stream?streamKey=" + url;
        }
        if (url.startsWith("https://")) return "wss://" + url.substring("https://".length());
        if (url.startsWith("http://")) return "ws://" + url.substring("http://".length());
        if (!url.startsWith("ws://") && !url.startsWith("wss://")) return "wss://" + url;
        return url;
    }

    private static void playAlertMediaWithMusicDuck(String mediaUrl, boolean autoPauseMusic) {
        PyLiveConfig cfg = PyLiveConfig.get();
        boolean ducked = false;
        Process ff = null;
        PcmAudioOutput[] outRef = new PcmAudioOutput[1];
        try {
            if (autoPauseMusic) {
                YtDlpMusicManager.beginExternalAlertDucking();
                ducked = true;
                Thread.sleep(350);
            }

            float vol = Math.clamp(cfg.sfxVolume * 1.15f, 0.1f, 1.5f);

            if (PlatformEnv.isAndroid() || !YtDlpMusicManager.isFfmpegAvailable()) {
                PureJavaAudioDecoder.streamUrl(mediaUrl, "", () -> false, (buf, len, sampleRate) -> {
                    if (len <= 0) return;
                    if (outRef[0] == null) {
                        outRef[0] = PcmAudioOutput.open(sampleRate > 0 ? sampleRate : 44100);
                    }
                    scalePcmVolume(buf, len, vol);
                    outRef[0].write(buf, 0, len);
                });
                if (outRef[0] != null) outRef[0].drain();
            } else {
                ProcessBuilder pb = new ProcessBuilder(
                    YtDlpMusicManager.resolveFfmpegCommand(),
                    "-hide_banner", "-loglevel", "error", "-nostdin",
                    "-i", mediaUrl,
                    "-vn", "-ac", "2", "-ar", "44100", "-f", "s16le", "pipe:1"
                );
                ff = pb.start();

                PcmAudioOutput out = PcmAudioOutput.open(44100);
                outRef[0] = out;

                byte[] buf = new byte[4096];
                InputStream in = ff.getInputStream();
                int n;
                while ((n = in.read(buf)) != -1) {
                    int framesBytes = n - (n % 4);
                    if (framesBytes <= 0) continue;
                    scalePcmVolume(buf, framesBytes, vol);
                    out.write(buf, 0, framesBytes);
                }
                out.drain();
            }
        } catch (Exception e) {
            System.err.println("[PyLive] External alert audio error: " + e.getMessage());
        } finally {
            if (ff != null && ff.isAlive()) ff.destroyForcibly();
            if (outRef[0] != null) {
                try { outRef[0].close(); } catch (Exception ignored) {}
            }
            if (ducked) {
                YtDlpMusicManager.endExternalAlertDucking();
            }
        }
    }

    private static void scalePcmVolume(byte[] buf, int framesBytes, float vol) {
        for (int i = 0; i < framesBytes; i += 2) {
            int s = (buf[i] & 0xFF) | (buf[i + 1] << 8);
            int scaled = Math.clamp(Math.round(s * vol), -32768, 32767);
            buf[i] = (byte) (scaled & 0xFF);
            buf[i + 1] = (byte) ((scaled >> 8) & 0xFF);
        }
    }

    private static boolean isSafeHttpUrl(String u) {
        String low = u.toLowerCase(Locale.ROOT);
        return low.startsWith("https://") || low.startsWith("http://");
    }

    private static int parseWebhookPort(String url) {
        if (url == null) return -1;
        String low = url.trim().toLowerCase(Locale.ROOT);
        if (low.equals("sociabuzz://webhook") || low.equals("webhook://sociabuzz") || low.equals("webhook")) {
            return 21580;
        }
        Matcher m = Pattern.compile("^(?:webhook://(?:127\\.0\\.0\\.1:|localhost:)?|https?://(?:127\\.0\\.0\\.1|localhost):)(\\d{2,5})(?:/.*)?$").matcher(low);
        if (m.matches()) {
            try {
                int p = Integer.parseInt(m.group(1));
                if (p >= 1024 && p <= 65535) return p;
            } catch (Exception ignored) {}
        }
        return -1;
    }

    private static String extractSociaBuzzChannelId(String url) {
        if (url == null) return "";
        Matcher m = Pattern.compile("/alert\\d*/(?:v\\d+/)?([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE).matcher(url);
        if (m.find()) return m.group(1);
        Matcher m2 = Pattern.compile("/overlay/[^/]+/([A-Za-z0-9_\\-]+)", Pattern.CASE_INSENSITIVE).matcher(url);
        if (m2.find()) return m2.group(1);
        return "";
    }

    private static boolean isSociaBuzzAlertPage(String url) {
        if (url == null) return false;
        String low = url.trim().toLowerCase(Locale.ROOT);
        return (low.startsWith("https://") || low.startsWith("http://"))
            && low.contains("sociabuzz.com")
            && (low.contains("/alert") || low.contains("/tribe/"));
    }

    private static String detectSource(String url, String type) {
        String low = (url == null ? "" : url.toLowerCase(Locale.ROOT));
        if (low.contains("saweria")) return "Saweria";
        if (low.contains("sociabuzz") || low.contains("ably.io") || low.startsWith("webhook://")) return "SociaBuzz";
        if (low.contains("trakteer")) return "Trakteer";
        if (low.contains("tako")) return "Tako";
        if (low.contains("bagibagi")) return "BagiBagi";
        if (type != null && !type.isBlank() && !type.equals("donation")) return type.toUpperCase(Locale.ROOT);
        return "Donation";
    }

    private static String str(JsonObject o, String key, String def) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return def;
        try { return o.get(key).getAsString(); } catch (Exception e) { return def; }
    }

    private static String firstStr(JsonObject o, String... keys) {
        for (String k : keys) {
            String v = str(o, k, "");
            if (!v.isBlank()) return v;
        }
        return "";
    }

    private static long firstLong(JsonObject o, String... keys) {
        for (String k : keys) {
            if (o != null && o.has(k) && !o.get(k).isJsonNull()) {
                try { return o.get(k).getAsLong(); } catch (Exception ignored) {}
            }
        }
        return 0L;
    }
}
