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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Tracks real-time livestream telemetry, Top 10 leaderboards (Tap-Tap, Gift Coins),
 * recent 10 followers, recent chat, and recent gifts for the 3-Tab Drawer and Dashboard.
 */
public final class LiveSessionStats {
    public record LeaderboardEntry(String username, String nickname, long score, long secondary) {}
    public record FollowerEntry(String username, String nickname, long timestampMs) {}

    private static volatile StreamPlatform activePlatform = StreamPlatform.TIKTOK;
    private static volatile String activeUsername = "";
    private static volatile String liveTitle = "";
    private static volatile boolean connected = false;
    private static volatile String connectedHostAvatarUrl = "";

    private static final AtomicInteger CURRENT_VIEWERS = new AtomicInteger(0);
    private static final AtomicLong TOTAL_GIFTS_COUNT = new AtomicLong(0);
    private static final AtomicLong TOTAL_GIFT_COINS = new AtomicLong(0);
    private static final AtomicLong UNKNOWN_PRICE_GIFTS = new AtomicLong(0);
    private static final AtomicLong TOTAL_TAP_TAPS = new AtomicLong(0);
    private static final AtomicLong TOTAL_VIEWER_JOINS = new AtomicLong(0);
    private static final AtomicLong TOTAL_FOLLOWS = new AtomicLong(0);
    private static final AtomicLong TOTAL_SHARES = new AtomicLong(0);

    private static final Set<String> SESSION_FOLLOWERS = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> USER_TAPS = new ConcurrentHashMap<>();
    private static final Map<String, Long> USER_GIFT_COINS = new ConcurrentHashMap<>();
    private static final Map<String, Long> USER_GIFT_COUNT = new ConcurrentHashMap<>();
    private static final Map<String, String> USER_NICKNAMES = new ConcurrentHashMap<>();
    private static final Map<String, String> USER_AVATARS = new ConcurrentHashMap<>();

    private static final Deque<StreamEvent> RECENT_CHATS = new ArrayDeque<>();
    private static final Deque<StreamEvent> RECENT_GIFTS = new ArrayDeque<>();
    private static final Deque<FollowerEntry> RECENT_FOLLOWERS = new ArrayDeque<>();

    private static final int MAX_RECENT_CHATS = 80;
    private static final int MAX_RECENT_GIFTS = 40;
    private static final int MAX_RECENT_FOLLOWERS = 10;

    private LiveSessionStats() {}

    public static void onStreamConnected(StreamPlatform platform, String username, String title) {
        activePlatform = platform;
        activeUsername = username == null ? "" : username.replace("@", "").trim();
        liveTitle = (title == null || title.isBlank()) ? ("Live @" + activeUsername) : title.trim();
        connected = true;
    }

    public static void onStreamDisconnected(StreamPlatform platform) {
        if (activePlatform == platform) {
            connected = false;
            connectedHostAvatarUrl = "";
        }
    }

    public static void setConnectedHostAvatarUrl(String url) {
        connectedHostAvatarUrl = (url == null) ? "" : url.trim();
    }

    public static String getConnectedHostAvatarUrl() {
        return connectedHostAvatarUrl;
    }

    public static void recordUserAvatar(String username, String avatarUrl) {
        if (username == null || username.isBlank() || avatarUrl == null || avatarUrl.isBlank()) return;
        String k = username.trim().replace("@", "").toLowerCase(Locale.ROOT);
        if (!k.isEmpty()) USER_AVATARS.put(k, avatarUrl.trim());
    }

    public static String getUserAvatar(String username) {
        if (username == null || username.isBlank()) return "";
        String k = username.trim().replace("@", "").toLowerCase(Locale.ROOT);
        return USER_AVATARS.getOrDefault(k, "");
    }

    public static void updateLiveTitle(String title) {
        if (title != null && !title.isBlank()) {
            liveTitle = title.trim();
        }
    }

    public static void updateViewerCount(int viewers) {
        if (viewers >= 0) {
            CURRENT_VIEWERS.set(viewers);
        }
    }

    public static void recordEvent(StreamEvent ev) {
        if (ev == null) return;
        String key = (ev.username() == null || ev.username().isBlank())
            ? "viewer"
            : ev.username().trim().toLowerCase(Locale.ROOT);
        if (ev.nickname() != null && !ev.nickname().isBlank()) {
            USER_NICKNAMES.put(key, ev.nickname().trim());
        }
        if (ev.type() != StreamEvent.Type.DONATION && ev.mediaUrl() != null && !ev.mediaUrl().isBlank()) {
            USER_AVATARS.put(key, ev.mediaUrl().trim());
        }

        switch (ev.type()) {
            case CHAT -> {
                synchronized (RECENT_CHATS) {
                    RECENT_CHATS.addLast(ev);
                    while (RECENT_CHATS.size() > MAX_RECENT_CHATS) RECENT_CHATS.removeFirst();
                }
            }
            case FOLLOW -> {
                TOTAL_FOLLOWS.incrementAndGet();
                if (!key.isBlank()) {
                    SESSION_FOLLOWERS.add(key);
                }
                synchronized (RECENT_FOLLOWERS) {
                    RECENT_FOLLOWERS.removeIf(f -> f.username().equalsIgnoreCase(key));
                    RECENT_FOLLOWERS.addFirst(new FollowerEntry(ev.username(), ev.nickname(), ev.timestampMs()));
                    while (RECENT_FOLLOWERS.size() > MAX_RECENT_FOLLOWERS) RECENT_FOLLOWERS.removeLast();
                }
            }
            case SHARE -> TOTAL_SHARES.incrementAndGet();
            case JOIN -> TOTAL_VIEWER_JOINS.incrementAndGet();
            case LIKE -> {
                int inc = Math.max(1, ev.count());
                long prev = TOTAL_TAP_TAPS.get();
                long candidate = Math.max(prev + inc, ev.totalLikes());
                TOTAL_TAP_TAPS.set(candidate);
                USER_TAPS.merge(key, (long) inc, Long::sum);
            }
            case GIFT -> {
                int cnt = Math.max(1, ev.count());
                int unitCoin = Math.max(0, ev.coinValue());
                if (unitCoin == 0) {
                    UNKNOWN_PRICE_GIFTS.addAndGet(cnt);
                }
                long coins = (long) unitCoin * cnt;
                TOTAL_GIFTS_COUNT.addAndGet(cnt);
                TOTAL_GIFT_COINS.addAndGet(coins);
                if (coins > 0) {
                    USER_GIFT_COINS.merge(key, coins, Long::sum);
                }
                USER_GIFT_COUNT.merge(key, (long) cnt, Long::sum);
                synchronized (RECENT_GIFTS) {
                    RECENT_GIFTS.addFirst(ev);
                    while (RECENT_GIFTS.size() > MAX_RECENT_GIFTS) RECENT_GIFTS.removeLast();
                }
            }
            case DONATION -> {
                synchronized (RECENT_GIFTS) {
                    RECENT_GIFTS.addFirst(ev);
                    while (RECENT_GIFTS.size() > MAX_RECENT_GIFTS) RECENT_GIFTS.removeLast();
                }
            }
            default -> {}
        }
    }

    public static List<StreamEvent> getRecentChats() {
        synchronized (RECENT_CHATS) {
            return new ArrayList<>(RECENT_CHATS);
        }
    }

    public static List<StreamEvent> getRecentGifts() {
        synchronized (RECENT_GIFTS) {
            return new ArrayList<>(RECENT_GIFTS);
        }
    }

    public static List<FollowerEntry> getRecentFollowers() {
        synchronized (RECENT_FOLLOWERS) {
            return new ArrayList<>(RECENT_FOLLOWERS);
        }
    }

    public static List<LeaderboardEntry> getTopTapTaps(int limit) {
        return USER_TAPS.entrySet().stream()
            .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
            .limit(limit)
            .map(e -> new LeaderboardEntry(e.getKey(), USER_NICKNAMES.getOrDefault(e.getKey(), e.getKey()), e.getValue(), 0))
            .toList();
    }

    public static List<LeaderboardEntry> getTopGifters(int limit) {
        return USER_GIFT_COINS.entrySet().stream()
            .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()))
            .limit(limit)
            .map(e -> new LeaderboardEntry(
                e.getKey(),
                USER_NICKNAMES.getOrDefault(e.getKey(), e.getKey()),
                e.getValue(),
                USER_GIFT_COUNT.getOrDefault(e.getKey(), 1L)
            ))
            .toList();
    }

    public static boolean isKnownSessionFollower(String username) {
        if (username == null || username.isBlank()) return false;
        return SESSION_FOLLOWERS.contains(username.toLowerCase(Locale.ROOT));
    }

    public static void resetCounters() {
        CURRENT_VIEWERS.set(0);
        TOTAL_GIFTS_COUNT.set(0);
        TOTAL_GIFT_COINS.set(0);
        UNKNOWN_PRICE_GIFTS.set(0);
        TOTAL_TAP_TAPS.set(0);
        TOTAL_VIEWER_JOINS.set(0);
        TOTAL_FOLLOWS.set(0);
        TOTAL_SHARES.set(0);
        SESSION_FOLLOWERS.clear();
        USER_TAPS.clear();
        USER_GIFT_COINS.clear();
        USER_GIFT_COUNT.clear();
        USER_NICKNAMES.clear();
        synchronized (RECENT_CHATS) { RECENT_CHATS.clear(); }
        synchronized (RECENT_GIFTS) { RECENT_GIFTS.clear(); }
        synchronized (RECENT_FOLLOWERS) { RECENT_FOLLOWERS.clear(); }
    }

    public static boolean isConnected() { return connected; }
    public static StreamPlatform getActivePlatform() { return activePlatform; }
    public static String getActiveUsername() { return activeUsername; }
    public static String getLiveTitle() { return liveTitle; }
    public static int getCurrentViewers() { return CURRENT_VIEWERS.get(); }
    public static long getTotalGiftsCount() { return TOTAL_GIFTS_COUNT.get(); }
    public static long getTotalGiftCoins() { return TOTAL_GIFT_COINS.get(); }
    public static long getUnknownPriceGifts() { return UNKNOWN_PRICE_GIFTS.get(); }
    public static long getTotalTapTaps() { return TOTAL_TAP_TAPS.get(); }
    public static long getTotalViewerJoins() { return TOTAL_VIEWER_JOINS.get(); }
    public static long getTotalFollows() { return TOTAL_FOLLOWS.get(); }
    public static long getTotalShares() { return TOTAL_SHARES.get(); }
}
