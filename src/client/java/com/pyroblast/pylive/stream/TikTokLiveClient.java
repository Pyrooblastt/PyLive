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

import com.pyroblast.pylive.config.PyLiveConfig;
import io.github.jwdeveloper.tiktok.api.data.events.TikTokCommentEvent;
import io.github.jwdeveloper.tiktok.api.data.events.TikTokConnectedEvent;
import io.github.jwdeveloper.tiktok.api.data.events.TikTokDisconnectedEvent;
import io.github.jwdeveloper.tiktok.api.data.events.TikTokEmoteEvent;
import io.github.jwdeveloper.tiktok.api.data.events.TikTokErrorEvent;
import io.github.jwdeveloper.tiktok.api.data.events.TikTokLiveEndedEvent;
import io.github.jwdeveloper.tiktok.api.data.events.common.TikTokHeaderEvent;
import io.github.jwdeveloper.tiktok.api.data.events.gift.TikTokGiftComboEvent;
import io.github.jwdeveloper.tiktok.api.data.events.gift.TikTokGiftEvent;
import io.github.jwdeveloper.tiktok.api.data.events.room.TikTokRoomInfoEvent;
import io.github.jwdeveloper.tiktok.api.data.events.social.TikTokFollowEvent;
import io.github.jwdeveloper.tiktok.api.data.events.social.TikTokJoinEvent;
import io.github.jwdeveloper.tiktok.api.data.events.social.TikTokLikeEvent;
import io.github.jwdeveloper.tiktok.api.data.events.social.TikTokShareEvent;
import io.github.jwdeveloper.tiktok.api.data.events.websocket.TikTokWebsocketUnhandledMessageEvent;
import io.github.jwdeveloper.tiktok.api.data.models.Emote;
import io.github.jwdeveloper.tiktok.api.data.models.Picture;
import io.github.jwdeveloper.tiktok.api.data.models.gifts.Gift;
import io.github.jwdeveloper.tiktok.api.data.models.gifts.GiftComboStateType;
import io.github.jwdeveloper.tiktok.api.data.models.users.User;
import io.github.jwdeveloper.tiktok.api.live.LiveClient;
import io.github.jwdeveloper.tiktok.api.live.LiveRoomInfo;
import io.github.jwdeveloper.tiktok.api.websocket.LiveClientStopType;
import io.github.jwdeveloper.tiktok.client.TikTokLive;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java TikTok Live client powered by TikTokLiveJava 1.13.1-Release (Jar-in-Jar).
 * - Zero external Python/Node.js bridge processes (works identically on Windows, Linux, and Android Pojav/Zalith).
 * - Optional sessionId, ttTargetIdc, and EulerStream apiKey auth support from PyLiveConfig to prevent ChatMessage throttling.
 * - Background daemon ExecutorService + 40-second Watchdog timer with automatic 5-second backoff reconnect against silent disconnects.
 * - Thread-safe handoff to Minecraft's main client thread via Minecraft.getInstance().execute(...).
 */
public final class TikTokLiveClient {
    private static final Logger LOGGER = LoggerFactory.getLogger("PyLive-TikTok");

    private static final long WATCHDOG_SILENCE_TIMEOUT_MS = 90_000L;
    private static final long WATCHDOG_CHECK_INTERVAL_MS = 5_000L;
    private static final long RECONNECT_BACKOFF_MS = 5_000L;
    private static final long UNHANDLED_LOG_COOLDOWN_MS = 30_000L;
    private static final int MAX_SEEN_MSG_IDS = 4096;
    private static final long STALE_EVENT_GRACE_MS = 4_000L;
    private static final long RECONNECT_BACKLOG_GUARD_MS = 3_000L;

    public enum CheckStatus {
        LIVE("LIVE"),
        OFFLINE("OFFLINE"),
        NOT_FOUND("NOT FOUND"),
        ERROR("ERROR");

        public final String label;
        CheckStatus(String label) { this.label = label; }
    }

    public record CheckResult(CheckStatus status, String roomId, String title, String detail) {}

    private static final ExecutorService NET_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "PyLive-TikTok-Net");
        t.setDaemon(true);
        return t;
    });

    private static final ScheduledExecutorService WATCHDOG_EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "PyLive-TikTok-Watchdog");
        t.setDaemon(true);
        return t;
    });

    private static final HttpClient AVATAR_HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(6))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private static final Pattern AVATAR_PATTERN = Pattern.compile("\"avatarLarger\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern AVATAR_MED_PATTERN = Pattern.compile("\"avatarMedium\"\\s*:\\s*\"([^\"]+)\"");

    private record ComboState(int emitted, long streakId, long lastSeenMs) {}
    private final Map<String, ComboState> activeCombos = new ConcurrentHashMap<>();
    private final AtomicLong streakSeq = new AtomicLong(0L);
    private final AtomicLong sessionGen = new AtomicLong(0L);
    private final AtomicBoolean reconnectScheduled = new AtomicBoolean(false);
    private final Map<String, Long> unhandledLogTimestamps = new ConcurrentHashMap<>();
    private final Set<Long> seenMessageIds = new LinkedHashSet<>();
    private final Map<String, Long> recentFingerprints = new ConcurrentHashMap<>();

    private volatile LiveClient activeClient;
    private volatile ScheduledFuture<?> watchdogTask;
    private volatile ScheduledFuture<?> reconnectTask;

    private volatile boolean connected = false;
    private volatile boolean connecting = false;
    private volatile boolean manualDisconnect = true;
    private volatile boolean liveActive = false;

    private volatile String activeUsername = "";
    private volatile String activeLiveTitle = "";
    private volatile String lastError = "";
    private volatile long lastEventTimeMs = 0L;
    private volatile long sessionConnectEpochMs = 0L;
    private volatile long lastReconnectConnectedMs = 0L;
    private volatile long totalLikesSeen = 0L;

    public boolean isConnected() {
        return connected;
    }

    public boolean isConnecting() {
        return connecting;
    }

    public String getActiveUsername() {
        return activeUsername;
    }

    public String getActiveLiveTitle() {
        return activeLiveTitle;
    }

    public String getLastError() {
        return lastError;
    }

    /**
     * Compatibility stub kept for existing dashboard UI button.
     * External Python/Node bridges are no longer required in Pure-Java mode.
     */
    public CompletableFuture<String> refreshPythonBridge() {
        return CompletableFuture.completedFuture("Pure-Java TikTokLiveJava active (no external bridge needed)");
    }

    /**
     * Checks whether a TikTok host exists and is currently live without starting a full WebSocket session.
     */
    public CompletableFuture<CheckResult> checkUsername(String rawUsername) {
        String username = cleanUsername(rawUsername);
        if (username.isEmpty()) {
            return CompletableFuture.completedFuture(
                new CheckResult(CheckStatus.NOT_FOUND, "", "", "Username TikTok kosong")
            );
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                boolean online = TikTokLive.isLiveOnline(username);
                if (online) {
                    return new CheckResult(CheckStatus.LIVE, "", "Live @" + username, "Live aktif (Pure Java)");
                }
                boolean valid = TikTokLive.isHostNameValid(username);
                if (!valid) {
                    return new CheckResult(CheckStatus.NOT_FOUND, "", "", "User @" + username + " tidak ditemukan");
                }
                return new CheckResult(CheckStatus.OFFLINE, "", "", "@" + username + " sedang offline");
            } catch (Exception ex) {
                String msg = sanitizeError(ex);
                LOGGER.warn("[PyLive-TikTok] checkUsername(@{}) error: {}", username, msg);
                return new CheckResult(CheckStatus.ERROR, "", "", msg);
            }
        }, NET_EXECUTOR);
    }

    /**
     * Connects to the specified TikTok Live host on a dedicated background thread using TikTokLiveJava 1.13.1-Release.
     */
    public CompletableFuture<Boolean> connect(String rawUsername) {
        String username = cleanUsername(rawUsername);
        if (username.isEmpty()) {
            lastError = "Username TikTok kosong";
            return CompletableFuture.completedFuture(false);
        }

        // Cleanly tear down any previous session before starting a new one
        disconnectInternal(true);

        final long gen = sessionGen.incrementAndGet();
        activeUsername = username;
        activeLiveTitle = "";
        lastError = "";
        totalLikesSeen = 0L;
        manualDisconnect = false;
        liveActive = true;
        connected = false;
        connecting = true;
        long nowMs = System.currentTimeMillis();
        lastEventTimeMs = nowMs;
        sessionConnectEpochMs = nowMs;
        lastReconnectConnectedMs = 0L;
        synchronized (seenMessageIds) {
            seenMessageIds.clear();
        }
        recentFingerprints.clear();

        CompletableFuture<Boolean> result = new CompletableFuture<>();
        NET_EXECUTOR.submit(() -> startSession(username, gen, result, false));
        return result;
    }

    /**
     * Disconnects the active TikTok Live session and cancels Watchdog / auto-reconnect timers.
     */
    public void disconnect() {
        disconnectInternal(false);
    }

    private void disconnectInternal(boolean silent) {
        manualDisconnect = true;
        liveActive = false;
        sessionGen.incrementAndGet();
        reconnectScheduled.set(false);
        cancelScheduledTasks();
        activeCombos.clear();

        boolean wasActive = connected || connecting;
        connected = false;
        connecting = false;

        LiveClient client = activeClient;
        activeClient = null;
        if (client != null) {
            NET_EXECUTOR.submit(() -> safeDisconnectClient(client, LiveClientStopType.DISCONNECT));
        }

        if (!silent && wasActive) {
            dispatchOnMainThread(() -> {
                LiveSessionStats.onStreamDisconnected(StreamPlatform.TIKTOK);
                StreamEventBus.publish(StreamEvent.system(StreamPlatform.TIKTOK, "TikTok Live disconnected"));
            });
        }
    }

    private void startSession(String username, long gen, CompletableFuture<Boolean> initialResult, boolean isReconnect) {
        if (gen != sessionGen.get() || manualDisconnect) {
            if (initialResult != null) initialResult.complete(false);
            return;
        }

        if (isReconnect) {
            LiveClient prev = activeClient;
            activeClient = null;
            if (prev != null) {
                safeDisconnectClient(prev, LiveClientStopType.DISCONNECT);
            }
            activeCombos.clear();
        }
        connecting = true;
        connected = false;
        lastEventTimeMs = System.currentTimeMillis();

        PyLiveConfig cfg = PyLiveConfig.get();
        String sessionId = resolveSessionId(cfg);
        String ttTargetIdc = resolveTargetIdc(cfg);
        String apiKey = cfg.tiktokSignApiKey == null ? "" : cfg.tiktokSignApiKey.trim();

        LOGGER.info(
            "[PyLive-TikTok] {} @{} (auth: sessionId={}, ttTargetIdc={}, apiKey={})",
            isReconnect ? "Reconnecting to" : "Connecting to",
            username,
            !sessionId.isEmpty(),
            !ttTargetIdc.isEmpty(),
            !apiKey.isEmpty()
        );

        try {
            LiveClient client = TikTokLive.newClient(username)
                .configure(settings -> {
                    settings.setRetryOnConnectionFailure(false);
                    settings.setPingInterval(10_000L);
                    settings.setPrintToConsole(false);
                    settings.setLogLevel(Level.WARNING);
                    settings.setFetchGifts(true);
                    if (!sessionId.isEmpty()) {
                        settings.setSessionId(sessionId);
                    }
                    if (!ttTargetIdc.isEmpty()) {
                        settings.setTtTargetIdc(ttTargetIdc);
                    }
                    if (!apiKey.isEmpty()) {
                        settings.setApiKey(apiKey);
                    }
                })
                .onConnected((c, event) -> handleConnected(c, event, username, gen, initialResult, isReconnect))
                .onRoomInfo((c, event) -> handleRoomInfo(event, gen))
                .onComment((c, event) -> handleComment(event, gen))
                .onEmote((c, event) -> handleEmote(event, gen))
                .onGift((c, event) -> handleGift(event, gen))
                .onGiftCombo((c, event) -> handleGiftCombo(event, gen))
                .onJoin((c, event) -> handleJoin(event, gen))
                .onLike((c, event) -> handleLike(event, gen))
                .onShare((c, event) -> handleShare(event, gen))
                .onFollow((c, event) -> handleFollow(event, gen))
                .onLiveEnded((c, event) -> handleLiveEnded(event, gen))
                .onDisconnected((c, event) -> handleDisconnected(event, username, gen))
                .onError((c, event) -> handleError(event, gen, initialResult))
                .onWebsocketUnhandledMessage((c, event) -> handleUnhandledPacket(event, gen))
                .build();

            if (gen != sessionGen.get() || manualDisconnect) {
                safeDisconnectClient(client, LiveClientStopType.DISCONNECT);
                if (initialResult != null) initialResult.complete(false);
                return;
            }

            activeClient = client;
            client.connect();

            if (gen == sessionGen.get() && !connected && initialResult != null && !initialResult.isDone()) {
                // If connect() returned synchronously without firing onConnected, check room info
                LiveRoomInfo info = client.getRoomInfo();
                if (info != null && info.getRoomId() != null && !info.getRoomId().isBlank()) {
                    handleConnected(client, TikTokConnectedEvent.of(), username, gen, initialResult, isReconnect);
                }
            }
        } catch (Throwable t) {
            if (gen != sessionGen.get()) {
                if (initialResult != null) initialResult.complete(false);
                return;
            }
            connecting = false;
            connected = false;
            String errMsg = sanitizeError(t);
            lastError = errMsg;
            LOGGER.error("[PyLive-TikTok] Connection failed for @{}: {}", username, errMsg, t);

            if (initialResult != null && !initialResult.isDone()) {
                initialResult.complete(false);
            }

            if (isReconnect && !manualDisconnect && liveActive) {
                scheduleReconnect(username, gen, "reconnect attempt failed: " + errMsg);
            } else {
                dispatchOnMainThread(() -> StreamEventBus.publish(
                    StreamEvent.system(StreamPlatform.TIKTOK, "TikTok error: " + errMsg)
                ));
            }
        }
    }

    private void handleConnected(
        LiveClient client,
        TikTokConnectedEvent event,
        String username,
        long gen,
        CompletableFuture<Boolean> initialResult,
        boolean isReconnect
    ) {
        if (gen != sessionGen.get() || manualDisconnect) return;

        connected = true;
        connecting = false;
        liveActive = true;
        reconnectScheduled.set(false);
        touchEventTime();
        if (isReconnect) {
            lastReconnectConnectedMs = System.currentTimeMillis();
        }

        LiveRoomInfo info = client.getRoomInfo();
        String title = (info != null && info.getTitle() != null && !info.getTitle().isBlank())
            ? info.getTitle().trim()
            : ("Live @" + username);
        activeLiveTitle = title;

        int viewers = info != null ? Math.max(0, info.getViewersCount()) : 0;
        String hostAvatar = extractPictureUrl(info != null && info.getHost() != null ? info.getHost().getPicture() : null);

        LOGGER.info("[PyLive-TikTok] Connected to @{} (title='{}', viewers={})", username, title, viewers);

        startWatchdog(username, gen);

        if (!hostAvatar.isEmpty()) {
            LiveSessionStats.setConnectedHostAvatarUrl(hostAvatar);
        } else {
            fetchHostAvatarAsync(username);
        }

        dispatchOnMainThread(() -> {
            LiveSessionStats.onStreamConnected(StreamPlatform.TIKTOK, username, title);
            if (viewers > 0) LiveSessionStats.updateViewerCount(viewers);
            StreamEventBus.publish(StreamEvent.system(
                StreamPlatform.TIKTOK,
                isReconnect
                    ? ("TikTok reconnected to @" + username)
                    : ("Connected to @" + username + " (Pure Java)")
            ));
        });

        if (initialResult != null && !initialResult.isDone()) {
            initialResult.complete(true);
        }
    }

    private void handleRoomInfo(TikTokRoomInfoEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();

        LiveRoomInfo info = event.getRoomInfo();
        if (info == null) return;

        String title = info.getTitle();
        int viewers = info.getViewersCount();
        String hostAvatar = extractPictureUrl(info.getHost() != null ? info.getHost().getPicture() : null);

        if (title != null && !title.isBlank()) {
            activeLiveTitle = title.trim();
        }
        if (!hostAvatar.isEmpty()) {
            LiveSessionStats.setConnectedHostAvatarUrl(hostAvatar);
        }

        dispatchOnMainThread(() -> {
            if (title != null && !title.isBlank()) {
                LiveSessionStats.updateLiveTitle(title);
            }
            if (viewers >= 0) {
                LiveSessionStats.updateViewerCount(viewers);
            }
        });
    }

    private void handleComment(TikTokCommentEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();

        User u = event.getUser();
        String username = extractUsername(u);
        String nickname = extractNickname(u, username);
        String avatarUrl = extractUserAvatar(u);
        String text = event.getText() == null ? "" : event.getText().trim();

        String stickerUrl = "";
        List<Picture> pics = event.getPictures();
        if (pics != null && !pics.isEmpty()) {
            stickerUrl = extractPictureUrl(pics.get(0));
        }

        if (text.isEmpty() && stickerUrl.isEmpty()) return;
        if (shouldSkipBacklogOrDuplicate(event, "C|" + username.toLowerCase(Locale.ROOT) + "|" + text + "|" + stickerUrl)) {
            return;
        }

        boolean isFollower = u != null && u.isFollower();
        boolean isSubscriber = u != null && u.isSubscriber();
        boolean isMod = u != null && (u.isModerator() || u.isAdmin() || u.isLiveHost());

        StreamEvent streamEvent = StreamEvent.chatWithAvatar(
            StreamPlatform.TIKTOK,
            username,
            nickname,
            text,
            isFollower,
            isSubscriber,
            isMod,
            stickerUrl,
            avatarUrl
        );
        dispatchEvent(streamEvent, username, avatarUrl);
    }

    private void handleEmote(TikTokEmoteEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();

        User u = event.getUser();
        String username = extractUsername(u);
        String nickname = extractNickname(u, username);
        String avatarUrl = extractUserAvatar(u);

        String stickerUrl = "";
        List<Emote> emotes = event.getEmotes();
        if (emotes != null && !emotes.isEmpty() && emotes.get(0) != null) {
            stickerUrl = extractPictureUrl(emotes.get(0).getPicture());
        }
        if (stickerUrl.isEmpty()) return;
        if (shouldSkipBacklogOrDuplicate(event, "E|" + username.toLowerCase(Locale.ROOT) + "|" + stickerUrl)) {
            return;
        }

        boolean isFollower = u != null && u.isFollower();
        boolean isSubscriber = u != null && u.isSubscriber();
        boolean isMod = u != null && (u.isModerator() || u.isAdmin() || u.isLiveHost());

        StreamEvent streamEvent = StreamEvent.chatWithAvatar(
            StreamPlatform.TIKTOK,
            username,
            nickname,
            "",
            isFollower,
            isSubscriber,
            isMod,
            stickerUrl,
            avatarUrl
        );
        dispatchEvent(streamEvent, username, avatarUrl);
    }

    /** Computes incremental delta for a gift combo streak: returns [delta, streakId]. */
    private long[] advanceCombo(String key, int total, boolean begin, boolean finished) {
        long now = System.currentTimeMillis();
        if (activeCombos.size() > 512) {
            activeCombos.entrySet().removeIf(e -> (now - e.getValue().lastSeenMs()) > 45_000L);
        }
        long[] out = new long[2];
        activeCombos.compute(key, (k, prev) -> {
            boolean stale = prev != null && (now - prev.lastSeenMs()) > 45_000L;
            boolean fresh = prev == null || stale || begin || total < prev.emitted();
            int already = fresh ? 0 : prev.emitted();
            long id = fresh ? streakSeq.incrementAndGet() : prev.streakId();
            out[0] = Math.max(0, total - already);
            out[1] = id;
            return finished ? null : new ComboState(Math.max(total, already), id, now);
        });
        return out;
    }

    private void handleGift(TikTokGiftEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();
        emitGiftEvent(event, false, true);
    }

    private void handleGiftCombo(TikTokGiftComboEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();
        GiftComboStateType st = event.getComboState();
        // TikTokLiveJava fires BOTH onGiftCombo(Finished) and onGift for the same finished combo -> let onGift finalize it
        if (st == GiftComboStateType.Finished) return;
        emitGiftEvent(event, st == GiftComboStateType.Begin, false);
    }

    private void emitGiftEvent(TikTokGiftEvent event, boolean begin, boolean finished) {
        User u = event.getUser();
        Gift g = event.getGift();
        String username = extractUsername(u);
        String nickname = extractNickname(u, username);
        String avatarUrl = extractUserAvatar(u);

        int rawGiftId = g != null ? g.getId() : 0;
        String giftId = rawGiftId > 0 ? String.valueOf(rawGiftId) : "0";
        int totalCombo = Math.max(1, event.getCombo());
        if (shouldSkipBacklogOrDuplicate(event, null)) {
            return;
        }

        String comboKey = username.toLowerCase(Locale.ROOT) + ":" + giftId;
        long[] adv = advanceCombo(comboKey, totalCombo, begin, finished);
        int delta = (int) adv[0];
        if (delta <= 0) {
            return;
        }

        String rawName = (g != null && g.getName() != null && !"undefined".equalsIgnoreCase(g.getName()))
            ? g.getName().trim()
            : "";
        String giftName = GiftCatalog.resolveDisplayName(giftId, rawName, "");
        int eventCoins = (g != null) ? g.getDiamondCost() : 0;
        GiftCatalog.learnCoins(giftId, eventCoins);
        int coinValue = GiftCatalog.resolveCoins(giftId, eventCoins);
        if (coinValue < 0) {
            LOGGER.warn("[PyLive-TikTok] Harga gift tidak diketahui: id={} name='{}' (diamondCost=0)", giftId, giftName);
            coinValue = 0;
        }
        String comboGroupId = comboKey + ":" + adv[1];

        StreamEvent streamEvent = StreamEvent.giftWithAvatar(
            StreamPlatform.TIKTOK,
            username,
            nickname,
            giftId,
            giftName,
            delta,
            coinValue,
            comboGroupId,
            avatarUrl
        );
        dispatchEvent(streamEvent, username, avatarUrl);
    }

    private void handleJoin(TikTokJoinEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();
        if (shouldSkipBacklogOrDuplicate(event, null)) return;

        User u = event.getUser();
        String username = extractUsername(u);
        String nickname = extractNickname(u, username);
        String avatarUrl = extractUserAvatar(u);

        StreamEvent streamEvent = StreamEvent.simpleWithAvatar(StreamEvent.Type.JOIN, StreamPlatform.TIKTOK, username, nickname, avatarUrl);
        dispatchEvent(streamEvent, username, avatarUrl);
    }

    private void handleLike(TikTokLikeEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();

        User u = event.getUser();
        String username = extractUsername(u);
        String nickname = extractNickname(u, username);
        String avatarUrl = extractUserAvatar(u);

        int likes = Math.max(1, event.getLikes());
        long total = Math.max(totalLikesSeen + likes, event.getTotalLikes());
        totalLikesSeen = total;

        StreamEvent streamEvent = StreamEvent.like(StreamPlatform.TIKTOK, username, nickname, likes, total);
        dispatchEvent(streamEvent, username, avatarUrl);
    }

    private void handleShare(TikTokShareEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();
        if (shouldSkipBacklogOrDuplicate(event, null)) return;

        User u = event.getUser();
        String username = extractUsername(u);
        String nickname = extractNickname(u, username);
        String avatarUrl = extractUserAvatar(u);

        StreamEvent streamEvent = StreamEvent.simpleWithAvatar(StreamEvent.Type.SHARE, StreamPlatform.TIKTOK, username, nickname, avatarUrl);
        dispatchEvent(streamEvent, username, avatarUrl);
    }

    private void handleFollow(TikTokFollowEvent event, long gen) {
        if (gen != sessionGen.get() || event == null) return;
        touchEventTime();
        if (shouldSkipBacklogOrDuplicate(event, null)) return;

        User u = event.getUser();
        String username = extractUsername(u);
        String nickname = extractNickname(u, username);
        String avatarUrl = extractUserAvatar(u);

        StreamEvent streamEvent = StreamEvent.simpleWithAvatar(StreamEvent.Type.FOLLOW, StreamPlatform.TIKTOK, username, nickname, avatarUrl);
        dispatchEvent(streamEvent, username, avatarUrl);
    }

    private void handleLiveEnded(TikTokLiveEndedEvent event, long gen) {
        if (gen != sessionGen.get()) return;
        LOGGER.info("[PyLive-TikTok] Live stream ended for @{}", activeUsername);

        liveActive = false;
        manualDisconnect = true;
        connected = false;
        connecting = false;
        cancelScheduledTasks();

        LiveClient client = activeClient;
        activeClient = null;
        if (client != null) {
            NET_EXECUTOR.submit(() -> safeDisconnectClient(client, LiveClientStopType.NORMAL));
        }

        dispatchOnMainThread(() -> {
            LiveSessionStats.onStreamDisconnected(StreamPlatform.TIKTOK);
            StreamEventBus.publish(StreamEvent.system(StreamPlatform.TIKTOK, "TikTok Live stream ended"));
        });
    }

    private void handleDisconnected(TikTokDisconnectedEvent event, String username, long gen) {
        if (gen != sessionGen.get()) return;
        connected = false;
        connecting = false;

        int code = event != null ? event.getCode() : -1;
        String reason = event != null && event.getReason() != null ? event.getReason() : "Unknown";
        LOGGER.info("[PyLive-TikTok] Disconnected from @{} (code={}, reason={})", username, code, reason);

        if (!manualDisconnect && liveActive) {
            scheduleReconnect(username, gen, "disconnected (code=" + code + ", reason=" + reason + ")");
        }
    }

    private void handleError(TikTokErrorEvent event, long gen, CompletableFuture<Boolean> initialResult) {
        if (gen != sessionGen.get() || event == null) return;

        Throwable ex = event.getException();
        String errMsg = sanitizeError(ex);
        lastError = errMsg;

        if (ex != null) {
            LOGGER.warn("[PyLive-TikTok] onError [{}]: {}", ex.getClass().getSimpleName(), errMsg);
            LOGGER.debug("[PyLive-TikTok] onError stacktrace", ex);
        } else {
            LOGGER.warn("[PyLive-TikTok] onError: {}", errMsg);
        }

        if (initialResult != null && !initialResult.isDone() && !connected) {
            connecting = false;
            initialResult.complete(false);
        }
    }

    private void handleUnhandledPacket(TikTokWebsocketUnhandledMessageEvent event, long gen) {
        if (gen != sessionGen.get() || event == null || event.getMessage() == null) return;
        touchEventTime();
        String method = event.getMessage().getMethod();
        int size = event.getMessage().getPayload() != null ? event.getMessage().getPayload().size() : 0;
        long now = System.currentTimeMillis();
        Long lastLogged = unhandledLogTimestamps.get(method);
        if (lastLogged == null || (now - lastLogged) >= UNHANDLED_LOG_COOLDOWN_MS) {
            unhandledLogTimestamps.put(method, now);
            LOGGER.debug("[PyLive-TikTok] Unhandled/unmapped protobuf packet: method='{}', payloadBytes={}", method, size);
        }
    }

    // ------------------------------------------------------------------------------------------
    // Watchdog Timer & Auto-Reconnect (40s silence detection -> force disconnect -> 5s backoff)
    // ------------------------------------------------------------------------------------------

    /**
     * Drops stale pre-connect history events from TikTok's initial room fetch and deduplicates
     * replayed events across auto-reconnects using TikTok's 64-bit messageId + reconnect fingerprint guard.
     */
    private boolean shouldSkipBacklogOrDuplicate(TikTokHeaderEvent event, String fingerprint) {
        if (event == null) return false;
        long eventTsMs = normalizeEpochMs(event.getTimeStamp());
        if (eventTsMs > 0L && sessionConnectEpochMs > 0L && eventTsMs < (sessionConnectEpochMs - STALE_EVENT_GRACE_MS)) {
            return true;
        }
        long msgId = event.getMessageId();
        if (msgId > 0L) {
            synchronized (seenMessageIds) {
                if (!seenMessageIds.add(msgId)) {
                    return true;
                }
                if (seenMessageIds.size() > MAX_SEEN_MSG_IDS) {
                    Iterator<Long> it = seenMessageIds.iterator();
                    for (int i = 0; i < 1024 && it.hasNext(); i++) {
                        it.next();
                        it.remove();
                    }
                }
            }
        }
        if (fingerprint != null && !fingerprint.isEmpty()) {
            long now = System.currentTimeMillis();
            Long prev = recentFingerprints.put(fingerprint, now);
            boolean inReconnectBurst = lastReconnectConnectedMs > 0L
                && (now - lastReconnectConnectedMs) <= RECONNECT_BACKLOG_GUARD_MS;
            if (prev != null && ((inReconnectBurst && (now - prev) < 300_000L) || (now - prev) < 1_500L)) {
                return true;
            }
            if (recentFingerprints.size() > 1024) {
                recentFingerprints.entrySet().removeIf(e -> (now - e.getValue()) > 300_000L);
            }
        }
        return false;
    }

    private static long normalizeEpochMs(long ts) {
        if (ts >= 1_700_000_000_000L && ts <= 4_000_000_000_000L) return ts;
        if (ts >= 1_700_000_000L && ts <= 4_000_000_000L) return ts * 1000L;
        return 0L;
    }

    private void touchEventTime() {
        lastEventTimeMs = System.currentTimeMillis();
    }

    private void startWatchdog(String username, long gen) {
        ScheduledFuture<?> prev = watchdogTask;
        if (prev != null) prev.cancel(false);

        watchdogTask = WATCHDOG_EXECUTOR.scheduleAtFixedRate(() -> {
            if (gen != sessionGen.get() || manualDisconnect || !liveActive) {
                return;
            }
            if (!connected) {
                return;
            }
            long silentMs = System.currentTimeMillis() - lastEventTimeMs;
            if (silentMs >= WATCHDOG_SILENCE_TIMEOUT_MS) {
                LOGGER.warn(
                    "[PyLive-TikTok] Watchdog: no events received from @{} for {}s (silent disconnect). Forcing disconnect & reconnecting in 5s...",
                    username, silentMs / 1000L
                );
                connected = false;
                LiveClient stale = activeClient;
                activeClient = null;
                if (stale != null) {
                    NET_EXECUTOR.submit(() -> safeDisconnectClient(stale, LiveClientStopType.DISCONNECT));
                }
                scheduleReconnect(username, gen, "watchdog 90s silence timeout");
            }
        }, WATCHDOG_CHECK_INTERVAL_MS, WATCHDOG_CHECK_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void scheduleReconnect(String username, long gen, String reason) {
        if (gen != sessionGen.get() || manualDisconnect || !liveActive) return;
        if (!reconnectScheduled.compareAndSet(false, true)) return;

        LOGGER.info("[PyLive-TikTok] Scheduling auto-reconnect for @{} in {}ms ({})", username, RECONNECT_BACKOFF_MS, reason);
        dispatchOnMainThread(() -> StreamEventBus.publish(
            StreamEvent.system(StreamPlatform.TIKTOK, "TikTok reconnecting in 5s (" + reason + ")...")
        ));

        reconnectTask = WATCHDOG_EXECUTOR.schedule(() -> {
            reconnectScheduled.set(false);
            if (gen != sessionGen.get() || manualDisconnect || !liveActive) return;
            NET_EXECUTOR.submit(() -> startSession(username, gen, null, true));
        }, RECONNECT_BACKOFF_MS, TimeUnit.MILLISECONDS);
    }

    private void cancelScheduledTasks() {
        ScheduledFuture<?> wd = watchdogTask;
        watchdogTask = null;
        if (wd != null) wd.cancel(false);

        ScheduledFuture<?> rc = reconnectTask;
        reconnectTask = null;
        if (rc != null) rc.cancel(false);
    }

    private static void safeDisconnectClient(LiveClient client, LiveClientStopType stopType) {
        if (client == null) return;
        try {
            client.disconnect(stopType);
        } catch (Throwable ignored) {
            try {
                client.disconnect();
            } catch (Throwable ignored2) {}
        }
    }

    // ------------------------------------------------------------------------------------------
    // Thread-Safe Minecraft Main-Thread Handoff (1.21.11, 26.2, 26.3 Mojang mappings)
    // ------------------------------------------------------------------------------------------

    private static void dispatchEvent(StreamEvent event, String username, String avatarUrl) {
        dispatchOnMainThread(() -> {
            if (avatarUrl != null && !avatarUrl.isBlank()) {
                LiveSessionStats.recordUserAvatar(username, avatarUrl);
            }
            StreamEventBus.publish(event);
        });
    }

    private static void dispatchOnMainThread(Runnable task) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null) {
                mc.execute(task);
                return;
            }
        } catch (Throwable ignored) {}
        task.run();
    }

    // ------------------------------------------------------------------------------------------
    // Helpers (Auth Cookie Parsing, User Extraction, Host Avatar Fetch)
    // ------------------------------------------------------------------------------------------

    private static String resolveSessionId(PyLiveConfig cfg) {
        if (cfg == null) return "";
        if (cfg.tiktokSessionId != null && !cfg.tiktokSessionId.isBlank()) {
            return cfg.tiktokSessionId.trim();
        }
        String fromCookie = extractCookieValue(cfg.tiktokRawCookie, "sessionid");
        if (!fromCookie.isEmpty()) return fromCookie;
        return extractCookieValue(cfg.tiktokRawCookie, "sessionid_ss");
    }

    private static String resolveTargetIdc(PyLiveConfig cfg) {
        if (cfg == null) return "";
        if (cfg.tiktokTargetIdc != null && !cfg.tiktokTargetIdc.isBlank()) {
            return cfg.tiktokTargetIdc.trim();
        }
        return extractCookieValue(cfg.tiktokRawCookie, "tt-target-idc");
    }

    private static String extractCookieValue(String rawCookie, String key) {
        if (rawCookie == null || rawCookie.isBlank()) return "";
        String[] parts = rawCookie.split(";");
        for (String part : parts) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String k = part.substring(0, eq).trim();
            if (k.equalsIgnoreCase(key)) {
                return part.substring(eq + 1).trim();
            }
        }
        return "";
    }

    private static String cleanUsername(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("http://") || s.startsWith("https://")) {
            int at = s.indexOf("/@");
            if (at >= 0) {
                s = s.substring(at + 2);
                int slash = s.indexOf('/');
                if (slash >= 0) s = s.substring(0, slash);
                int q = s.indexOf('?');
                if (q >= 0) s = s.substring(0, q);
            }
        }
        while (s.startsWith("@")) s = s.substring(1);
        return s.trim();
    }

    private static String extractUsername(User u) {
        if (u == null) return "viewer";
        String name = u.getName();
        if (name != null && !name.isBlank()) return name.trim();
        String nick = u.getProfileName();
        return (nick != null && !nick.isBlank()) ? nick.trim() : "viewer";
    }

    private static String extractNickname(User u, String fallback) {
        if (u == null) return fallback;
        String nick = u.getProfileName();
        return (nick != null && !nick.isBlank()) ? nick.trim() : fallback;
    }

    private static String extractUserAvatar(User u) {
        return u != null ? extractPictureUrl(u.getPicture()) : "";
    }

    private static String extractPictureUrl(Picture pic) {
        if (pic == null || pic.getLink() == null) return "";
        String link = pic.getLink().trim();
        return (link.startsWith("http://") || link.startsWith("https://")) ? link : "";
    }

    private static String sanitizeError(Throwable t) {
        if (t == null) return "Unknown TikTok error";
        String msg = t.getMessage();
        if (msg == null || msg.isBlank()) {
            Throwable cause = t.getCause();
            msg = (cause != null && cause.getMessage() != null && !cause.getMessage().isBlank())
                ? cause.getMessage()
                : t.getClass().getSimpleName();
        }
        msg = msg.replace('\r', ' ').replace('\n', ' ').trim();
        return msg.length() > 140 ? msg.substring(0, 140) + "..." : msg;
    }

    /**
     * Fetches the TikTok host's avatar URL asynchronously for the HUD/Dashboard profile card.
     */
    public static void fetchHostAvatarAsync(String username) {
        String clean = cleanUsername(username);
        if (clean.isEmpty()) return;
        NET_EXECUTOR.submit(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create("https://www.tiktok.com/@" + clean))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .GET()
                    .build();
                HttpResponse<String> resp = AVATAR_HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                String foundUrl = "";
                if (resp.statusCode() == 200 && resp.body() != null) {
                    Matcher m = AVATAR_PATTERN.matcher(resp.body());
                    if (!m.find()) m = AVATAR_MED_PATTERN.matcher(resp.body());
                    if (m.find()) {
                        String url = m.group(1).replace("\\u002F", "/").replace("\\/", "/");
                        if (url.startsWith("http")) foundUrl = url;
                    }
                }
                if (foundUrl.isBlank()) {
                    // Fallback via tikwm public user profile API
                    HttpRequest req2 = HttpRequest.newBuilder(URI.create("https://www.tikwm.com/api/user/info?unique_id=" + java.net.URLEncoder.encode(clean, java.nio.charset.StandardCharsets.UTF_8)))
                        .timeout(Duration.ofSeconds(8))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36")
                        .GET().build();
                    HttpResponse<String> r2 = AVATAR_HTTP.send(req2, HttpResponse.BodyHandlers.ofString());
                    if (r2.statusCode() == 200 && r2.body() != null) {
                        Matcher m2 = AVATAR_PATTERN.matcher(r2.body());
                        if (!m2.find()) m2 = AVATAR_MED_PATTERN.matcher(r2.body());
                        if (m2.find()) {
                            String url = m2.group(1).replace("\\u002F", "/").replace("\\/", "/");
                            if (url.startsWith("http")) foundUrl = url;
                        }
                    }
                }
                if (!foundUrl.isBlank()) {
                    LiveSessionStats.setConnectedHostAvatarUrl(foundUrl);
                }
            } catch (Exception ignored) {}
        });
    }
}