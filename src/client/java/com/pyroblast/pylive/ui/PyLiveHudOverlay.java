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

import com.pyroblast.pylive.util.McUiCompat;
import com.pyroblast.pylive.command.CommandTriggerManager;
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.music.LyricsManager;
import com.pyroblast.pylive.music.YtDlpMusicManager;
import com.pyroblast.pylive.stream.GiftCatalog;
import com.pyroblast.pylive.stream.LiveSessionStats;
import com.pyroblast.pylive.stream.StreamEvent;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
//? if >=26.2 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;*/
//?}
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * PyLive 60 FPS Liquid-Glass HUD Overlays:
 *  - Fully separated overlays: Chat, Join, Tap-Tap, Follow/Share, Gift, Walking Text, Multi-WebSocket, & Music Pill
 *  - Independent enable/disable toggles, positions/sizes, & per-overlay animations (Bounce, Slide Left/Right/Up, Fade)
 *  - Dynamic pill expansion & zero horizontal overflow at uiScale 1..5
 */
public final class PyLiveHudOverlay {
    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath("pylive", "hud_overlay");
    private static final Map<String, String> USER_AVATAR_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    private static String resolveAndCacheAvatar(StreamEvent ev) {
        if (ev == null) return "";
        String url = ev.mediaUrl() != null ? ev.mediaUrl().trim() : "";
        String uKey = ev.username() != null ? ev.username().trim().toLowerCase(java.util.Locale.ROOT) : "";
        String nKey = ev.nickname() != null ? ev.nickname().trim().toLowerCase(java.util.Locale.ROOT) : "";
        if (!url.isEmpty()) {
            if (USER_AVATAR_CACHE.size() > 1024) USER_AVATAR_CACHE.clear();
            if (!uKey.isEmpty()) USER_AVATAR_CACHE.put("u:" + uKey, url);
            if (!nKey.isEmpty()) USER_AVATAR_CACHE.put("n:" + nKey, url);
            return url;
        }
        if (!uKey.isEmpty()) {
            String cached = USER_AVATAR_CACHE.get("u:" + uKey);
            if (cached != null && !cached.isEmpty()) return cached;
        }
        if (!nKey.isEmpty()) {
            String cached = USER_AVATAR_CACHE.get("n:" + nKey);
            if (cached != null && !cached.isEmpty()) return cached;
        }
        return "";
    }

    private static final class FeedTile {
        final StreamEvent.Type type;
        final String roleTag;
        final int roleBgArgb;
        final int roleTextRgb;
        final String nickname;
        final int nickColor;
        final String body;
        final int bodyColor;
        final String stickerUrl;
        final String avatarUrl;
        final int accentRgb;
        final long createdMs;
        long updatedMs;
        // Bagian B: per-message wrap cache (invalidated only when width changes) & whole-message eviction fade
        int cachedWrapWidth = -1;
        int cachedWrapScale = -1;
        List<String> cachedWrapLines = null;
        long evictStartMs = 0L;

        FeedTile(StreamEvent ev, String roleTag, int roleBgArgb, int roleTextRgb,
                 String nickname, int nickColor, String body, int bodyColor, String stickerUrl, int accentRgb) {
            this.type = ev.type();
            this.roleTag = roleTag;
            this.roleBgArgb = roleBgArgb;
            this.roleTextRgb = roleTextRgb;
            this.nickname = nickname;
            this.nickColor = nickColor;
            this.body = body;
            this.bodyColor = bodyColor;
            this.stickerUrl = stickerUrl == null ? "" : stickerUrl;
            this.avatarUrl = resolveAndCacheAvatar(ev);
            this.accentRgb = accentRgb;
            this.createdMs = System.currentTimeMillis();
            this.updatedMs = this.createdMs;
        }
    }

    private static final class GiftTile {
        final String key;
        final String sender;
        final String giftName;
        int count;
        int coinValue;
        final long createdMs;
        long updatedMs;

        GiftTile(String key, String sender, String giftName, int count, int coinValue) {
            this.key = key;
            this.sender = sender;
            this.giftName = giftName;
            this.count = count;
            this.coinValue = coinValue;
            this.createdMs = System.currentTimeMillis();
            this.updatedMs = this.createdMs;
        }
    }

    private static final class WsAlertTile {
        final String source;
        final String donor;
        final String amount;
        final String message;
        final long createdMs;

        WsAlertTile(String source, String donor, String amount, String message) {
            this.source = source == null ? "Alert" : source;
            this.donor = donor == null ? "Supporter" : donor;
            this.amount = amount == null ? "" : amount;
            this.message = message == null ? "" : message;
            this.createdMs = System.currentTimeMillis();
        }
    }

    private static final Deque<FeedTile> CHAT_TILES = new ArrayDeque<>();
    private static final List<FeedTile> CHAT_HISTORY = new ArrayList<>();
    private static int chatHudScrollOffset = 0;
    private static float chatHudScrollSmoothY = 0f;
    private static float chatHudScrollWave = 0f;
    private static int chatHudScrollDir = 0;
    private static long lastChatHudScreenFrameNanos = System.nanoTime();
    private static final Deque<FeedTile> JOIN_TILES = new ArrayDeque<>();
    private static final Deque<FeedTile> TAP_TILES = new ArrayDeque<>();
    private static final Deque<FeedTile> FOLLOW_TILES = new ArrayDeque<>();
    private static final Deque<FeedTile> DEBUG_TILES = new ArrayDeque<>();
    private static final Map<String, GiftTile> GIFT_COMBOS = new LinkedHashMap<>();
    private static final Deque<GiftTile> GIFT_SPAM_TILES = new ArrayDeque<>();
    private static final Map<String, Deque<WsAlertTile>> WS_TILES = new HashMap<>();

    private static boolean overlaysVisible = true;
    private static boolean dynamicIslandOpen = false;
    private static boolean wasInExternalMenu = false;

    // Music pill smooth enter/exit animation state
    private static String lastMusicTrackId = "";
    private static float musicPresence = 0f;
    private static YtDlpMusicManager.Track lastRenderedTrack = null;
    private static long lastHudFrameNanos = System.nanoTime();

    // Walking / Slide text rotation state
    private static int walkingTextIndex = 0;
    private static int eventGiftCycleIndex = 0;
    private static long eventGiftCycleStartMs = System.currentTimeMillis();
    private static final long EVENT_GIFT_MARQUEE_EPOCH_MS = System.currentTimeMillis();
    private static long walkingTextCycleStartMs = System.currentTimeMillis();
    private static int lastLyricIndex = -1;
    private static long lyricLineChangeMs = 0L;

    private PyLiveHudOverlay() {}

    public static void register() {
        HudElementRegistry.attachElementAfter(
            VanillaHudElements.BOSS_BAR,
            HUD_ID,
            (graphics, deltaTracker) -> render(graphics)
        );
    }

    public static void toggleVisibility() {
        overlaysVisible = !overlaysVisible;
        PyLiveConfig.get().masterOverlayEnabled = overlaysVisible;
        PyLiveConfig.save();
    }

    public static boolean isOverlaysVisible() { return overlaysVisible && PyLiveConfig.get().masterOverlayEnabled; }
    public static void setDynamicIslandOpen(boolean open) { dynamicIslandOpen = open; }
    public static void toggleDynamicIsland() { dynamicIslandOpen = !dynamicIslandOpen; }
    public static boolean isDynamicIslandOpen() { return dynamicIslandOpen; }

    public static void pushEvent(StreamEvent ev) {
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveNotchHud.onStreamEvent(ev);

        if (ev.type() == StreamEvent.Type.DONATION) {
            if (!cfg.wsMasterOverlayEnabled) return;
            String targetId = ev.wsOverlayId();
            if (targetId.isEmpty() && cfg.wsOverlays != null && !cfg.wsOverlays.isEmpty()) {
                targetId = cfg.wsOverlays.get(0).id;
            }
            if (targetId.isEmpty()) return;
            Deque<WsAlertTile> dq = WS_TILES.computeIfAbsent(targetId, k -> new ArrayDeque<>());
            dq.addFirst(new WsAlertTile(ev.giftId(), ev.nickname(), ev.giftName(), ev.message()));
            int cap = Math.max(3, cfg.qualityPreset.maxVisibleTiles);
            while (dq.size() > cap) dq.removeLast();
            return;
        }

        if (ev.type() == StreamEvent.Type.GIFT) {
            if (!cfg.giftOverlayEnabled) return;
            String resolvedGift = resolveCustomGiftName(cfg, ev);
            if (cfg.giftDisplayMode == PyLiveConfig.GiftDisplayMode.COMBO_CARD) {
                GiftTile existing = GIFT_COMBOS.get(ev.comboGroupId());
                if (existing != null) {
                    existing.count += Math.max(1, ev.count());
                    existing.updatedMs = System.currentTimeMillis();
                } else {
                    GIFT_COMBOS.put(ev.comboGroupId(), new GiftTile(
                        ev.comboGroupId(), ev.nickname(), resolvedGift, ev.count(), ev.coinValue()
                    ));
                    while (GIFT_COMBOS.size() > cfg.qualityPreset.maxVisibleTiles) {
                        Iterator<String> first = GIFT_COMBOS.keySet().iterator();
                        if (first.hasNext()) { first.next(); first.remove(); } else break;
                    }
                }
            } else {
                if ((ev.coinValue() * Math.max(1, ev.count())) < cfg.spamTileThresholdCoins) return;
                GIFT_SPAM_TILES.addFirst(new GiftTile(
                    ev.comboGroupId(), ev.nickname(), resolvedGift, ev.count(), ev.coinValue()
                ));
                while (GIFT_SPAM_TILES.size() > cfg.qualityPreset.maxVisibleTiles) GIFT_SPAM_TILES.removeLast();
            }
            if (cfg.feedOverlayEnabled) {
                String giftWho = (ev.nickname() != null && !ev.nickname().isBlank()) ? ev.nickname() : ev.username();
                int cnt = Math.max(1, ev.count());
                String body = "mengirim " + (cnt > 1 ? (cnt + "x ") : "") + resolvedGift
                    + (ev.coinValue() > 0 ? (" (" + (ev.coinValue() * cnt) + " coin)") : "");
                String giftSticker = (resolvedGift != null && !resolvedGift.isBlank()) ? ("gift:" + resolvedGift) : null;
                FeedTile gt = new FeedTile(
                    ev, "★ GIFT", 0x55FF375F, 0xFFFFD6E0,
                    giftWho, 0xFFFF8FA3, body, 0xFFF5F5FA, giftSticker, 0xFF375F
                );
                CHAT_TILES.addLast(gt);
                appendChatHistory(gt);
                while (CHAT_TILES.size() > 24) CHAT_TILES.removeFirst();
            }
            return;
        }

        if (ev.type() == StreamEvent.Type.DONATION && cfg.feedOverlayEnabled) {
            String who = (ev.nickname() != null && !ev.nickname().isBlank()) ? ev.nickname() : ev.username();
            String amt = (ev.giftName() != null && !ev.giftName().isBlank()) ? ev.giftName() : "Donasi";
            String msg = (ev.message() != null && !ev.message().isBlank()) ? (" — " + ev.message().trim()) : "";
            FeedTile dtTile = new FeedTile(
                ev, "DONASI", 0x55FF9F0A, 0xFFFFF0C2,
                who, 0xFFFFD60A, amt + msg, 0xFFFFFFFF, null, 0xFF9F0A
            );
            CHAT_TILES.addLast(dtTile);
            appendChatHistory(dtTile);
            while (CHAT_TILES.size() > 24) CHAT_TILES.removeFirst();
        }

        int cap = cfg.qualityPreset.maxVisibleTiles + 3;

        if (ev.type() == StreamEvent.Type.JOIN) {
            if (!cfg.joinOverlayEnabled || !cfg.showJoinEvents) return;
            if (cfg.collapseJoinEvents) JOIN_TILES.clear();
            FeedTile tile = buildFeedTile(ev, cfg);
            if (tile != null) {
                JOIN_TILES.addFirst(tile);
                while (JOIN_TILES.size() > cap) JOIN_TILES.removeLast();
            }
            return;
        }

        if (ev.type() == StreamEvent.Type.LIKE) {
            if (!cfg.tapOverlayEnabled || !cfg.showTapTapsInFeed) return;
            if (cfg.collapseTapEvents) TAP_TILES.clear();
            FeedTile tile = buildFeedTile(ev, cfg);
            if (tile != null) {
                TAP_TILES.addFirst(tile);
                while (TAP_TILES.size() > cap) TAP_TILES.removeLast();
            }
            return;
        }

        if (ev.type() == StreamEvent.Type.FOLLOW || ev.type() == StreamEvent.Type.SHARE) {
            if (!cfg.followOverlayEnabled) return;
            if (ev.type() == StreamEvent.Type.FOLLOW && !cfg.showFollowEvents) return;
            if (ev.type() == StreamEvent.Type.SHARE && !cfg.showShareEvents) return;
            FeedTile tile = buildFeedTile(ev, cfg);
            if (tile != null) {
                FOLLOW_TILES.addFirst(tile);
                while (FOLLOW_TILES.size() > cap) FOLLOW_TILES.removeLast();
            }
            return;
        }

        // System / Debug logs go ONLY to separate Debug Overlay (never polluting Chat Overlay)
        if (ev.type() == StreamEvent.Type.SYSTEM) {
            if (!cfg.debugOverlayEnabled) return;
            FeedTile tile = buildFeedTile(ev, cfg);
            if (tile != null) {
                DEBUG_TILES.addFirst(tile);
                while (DEBUG_TILES.size() > cap) DEBUG_TILES.removeLast();
            }
            return;
        }

        // Pure Live Chat ONLY goes to Chat Overlay (newest at bottom, Bagian B)
        if (!cfg.feedOverlayEnabled) return;
        if (ev.type() == StreamEvent.Type.CHAT && !cfg.showChatEvents) return;
        FeedTile tile = buildFeedTile(ev, cfg);
        if (tile == null) return;
        CHAT_TILES.addLast(tile);
        appendChatHistory(tile);
        while (CHAT_TILES.size() > Math.max(12, cap * 2)) {
            CHAT_TILES.removeFirst();
        }
    }

    /** Appends to CHAT_HISTORY while keeping the user's scrolled view pinned (no incoming chat splicing). */
    private static void appendChatHistory(FeedTile tile) {
        CHAT_HISTORY.add(tile);
        if (chatHudScrollOffset > 0) {
            chatHudScrollOffset++;
        }
        while (CHAT_HISTORY.size() > 60) {
            CHAT_HISTORY.remove(0);
        }
        if (chatHudScrollOffset > Math.max(0, CHAT_HISTORY.size() - 1)) {
            chatHudScrollOffset = Math.max(0, CHAT_HISTORY.size() - 1);
        }
    }

    private static FeedTile buildFeedTile(StreamEvent ev, PyLiveConfig cfg) {
        return switch (ev.type()) {
            case CHAT -> {
                String body = ev.message() == null ? "" : ev.message().trim();
                if (body.isEmpty() && (ev.stickerUrl() == null || ev.stickerUrl().isBlank())) yield null;

                String tag = "";
                int tagBg = 0;
                int tagFg = 0xFFFFFFFF;
                int nickColor = resolveChatNicknameColor(ev, cfg);
                int accent = 0xFF9F0A;

                String hostClean = cfg.tiktokUsername == null ? "" : cfg.tiktokUsername.replace("@", "").trim();
                String userClean = ev.username() == null ? "" : ev.username().replace("@", "").trim();
                boolean isOwner = !hostClean.isEmpty() && hostClean.equalsIgnoreCase(userClean);

                if (ev.isModAuthor()) {
                    tag = "⚡ DEV";
                    tagBg = 0x4CA896FF;
                    tagFg = 0xFFEAE2FF;
                    nickColor = 0xD8CCFF;
                    accent = 0xC4B5FD;
                } else if (isOwner) {
                    tag = "★ OWNER";
                    tagBg = 0x48FFB84D;
                    tagFg = 0xFFFFE7A8;
                    nickColor = 0xFFE08A;
                    accent = 0xFFD166;
                } else if (ev.isModerator()) {
                    tag = "🛡 MOD";
                    tagBg = 0x4430D158;
                    tagFg = 0xFF98F5B0;
                    accent = 0x30D158;
                } else if (ev.isSubscriber()) {
                    tag = "💎 VIP";
                    tagBg = 0x44BF5AF2;
                    tagFg = 0xFFE8B8FF;
                    accent = 0xE879F9;
                } else if (ev.isFollower() || LiveSessionStats.isKnownSessionFollower(ev.username())) {
                    tag = "♥ FOLLOWER";
                    tagBg = 0x405AC8FA;
                    tagFg = 0xFFB8E8FF;
                    accent = 0x5AC8FA;
                }

                yield new FeedTile(ev, tag, tagBg, tagFg, ev.nickname(), nickColor, body, 0xFFF5F5FA, ev.stickerUrl(), accent);
            }
            case FOLLOW -> new FeedTile(ev, "FOLLOW", 0x4430D158, 0xFF98F5B0,
                ev.nickname(), 0xFFFFFFFF, "mengikutimu", 0xFFD0F5DC, "", 0x30D158);
            case SHARE -> new FeedTile(ev, "SHARE", 0x44FF9F0A, 0xFFFFD898,
                ev.nickname(), 0xFFFFFFFF, "membagikan live", 0xFFFFE8C4, "", 0xFF9F0A);
            case JOIN -> new FeedTile(ev, "JOIN", 0x385AC8FA, 0xFFB8E8FF,
                ev.nickname(), 0xFFE5F2FF, "bergabung", 0xFFB8D4E8, "", 0x5AC8FA);
            case LIKE -> new FeedTile(ev, "TAP", 0x44BF5AF2, 0xFFE8B8FF,
                ev.nickname(), 0xFFFFFFFF, "+" + ev.count() + " tap-tap", 0xFFE0CCF8, "", 0xBF5AF2);
            case SYSTEM -> new FeedTile(ev, "SYS", 0x3CFFFFFF, 0xFFD8D8E4,
                "PyLive", 0xFFD8D8E4, ev.message(), 0xFFEAEAF5, "", 0xC4B5FD);
            default -> null;
        };
    }

    private static int resolveChatNicknameColor(StreamEvent ev, PyLiveConfig cfg) {
        if (ev.isModerator()) return cfg.chatColorModeratorRgb;
        if (ev.isSubscriber()) return cfg.chatColorSubscriberRgb;
        if (ev.isFollower() || LiveSessionStats.isKnownSessionFollower(ev.username())) return cfg.chatColorFollowerRgb;
        return cfg.chatColorNonFollowerRgb;
    }

    private static String resolveCustomGiftName(PyLiveConfig cfg, StreamEvent ev) {
        if (ev.giftId() != null && !ev.giftId().isBlank()) {
            for (PyLiveConfig.CommandRule r : cfg.commandRules) {
                if ("GIFT".equals(r.triggerType) && r.giftId != null && r.giftId.equalsIgnoreCase(ev.giftId().trim())
                    && r.giftName != null && !r.giftName.isBlank()) {
                    return r.giftName.trim();
                }
            }
        }
        return GiftCatalog.resolveDisplayName(ev.giftId(), ev.giftName(), null);
    }

    /** Shared per-overlay animation transform: returns int[2]{offsetX, offsetY} for enter (inP) & exit (outP). */
    private static int[] animOffsets(PyLiveConfig.OverlayAnimation anim, float inP, float outP) {
        PyLiveConfig.OverlayAnimation a = anim != null ? anim : PyLiveConfig.OverlayAnimation.SPRING_POP;
        float exitInv = 1f - Math.clamp(outP, 0f, 1f);
        return switch (a) {
            case SPRING_POP -> new int[]{
                0,
                Math.round((1f - GlassThemeRenderer.easeOutBack(inP)) * 9f - exitInv * 6f)
            };
            case ZOOM_POP -> new int[]{
                0,
                Math.round((1f - GlassThemeRenderer.easeOutBack(inP)) * 5f + exitInv * 4f)
            };
            case SLIDE_LEFT -> new int[]{
                -Math.round((1f - GlassThemeRenderer.easeOutCubic(inP)) * 22f + exitInv * 18f),
                0
            };
            case SLIDE_RIGHT -> new int[]{
                Math.round((1f - GlassThemeRenderer.easeOutCubic(inP)) * 22f + exitInv * 18f),
                0
            };
            case SLIDE_UP -> new int[]{
                0,
                Math.round((1f - GlassThemeRenderer.easeOutCubic(inP)) * 16f - exitInv * 14f)
            };
            case SLIDE_DOWN -> new int[]{
                0,
                -Math.round((1f - GlassThemeRenderer.easeOutCubic(inP)) * 16f - exitInv * 14f)
            };
            case BLUR_LEFT -> new int[]{
                -Math.round((1f - GlassThemeRenderer.easeOutCubic(inP)) * 14f + exitInv * 12f),
                0
            };
            case BLUR_RIGHT -> new int[]{
                Math.round((1f - GlassThemeRenderer.easeOutCubic(inP)) * 14f + exitInv * 12f),
                0
            };
            case BLUR_FADE, FADE -> new int[]{0, 0};
        };
    }

    /** Computes alpha with extra frosted-blur dissolve curve for BLUR_* animations. */
    private static float animAlpha(PyLiveConfig.OverlayAnimation anim, float inP, float outP) {
        float base = GlassThemeRenderer.easeOutCubic(Math.clamp(inP, 0f, 1f)) * Math.clamp(outP, 0f, 1f);
        if (anim == PyLiveConfig.OverlayAnimation.BLUR_LEFT
            || anim == PyLiveConfig.OverlayAnimation.BLUR_RIGHT
            || anim == PyLiveConfig.OverlayAnimation.BLUR_FADE) {
            return base * base; // smoother glass dissolve curve
        }
        return base;
    }

    /** Aligns an item of width itemW inside a box [boxX, boxX + boxW] according to OverlayAlignment. */
    private static int alignX(int boxX, int boxW, int itemW, PyLiveConfig.OverlayAlignment align) {
        PyLiveConfig.OverlayAlignment a = align != null ? align : PyLiveConfig.OverlayAlignment.LEFT;
        return switch (a) {
            case CENTER -> boxX + Math.max(0, (boxW - itemW) / 2);
            case RIGHT -> boxX + Math.max(0, boxW - itemW);
            case LEFT -> boxX;
        };
    }

    //? if >=26.2 {
    private static void render(GuiGraphicsExtractor g) {
    //?} else {
    /*private static void render(GuiGraphics g) {*/
    //?}
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;

        var currentScreen = McUiCompat.getScreen(mc);
        if (currentScreen instanceof PyLiveDashboardScreen
            || currentScreen instanceof PyLiveLayoutEditorScreen
            || currentScreen instanceof PyLiveTabDrawerScreen) {
            return;
        }
        if (currentScreen != null) {
            wasInExternalMenu = true;
            return;
        } else if (wasInExternalMenu) {
            wasInExternalMenu = false;
            GlassBackdropRenderer.markDirtyAfterMenu();
            resetChatHudScroll();
        } else if (chatHudScrollOffset != 0) {
            resetChatHudScroll();
        }

        PyLiveConfig cfg = PyLiveConfig.get();
        if (!overlaysVisible || !cfg.masterOverlayEnabled) return;

        long nowNanos = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0.001f, (nowNanos - lastHudFrameNanos) / 1_000_000_000f));
        lastHudFrameNanos = nowNanos;

        Font font = mc.font;
        long now = System.currentTimeMillis();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        if (cfg.feedOverlayEnabled && !(McUiCompat.getScreen(mc) instanceof net.minecraft.client.gui.screens.ChatScreen)) {
            int[] cr = cfg.getWidgetLayout("chat").toRect(sw, sh);
            CHAT_WIDGET.render(g, font, new HudWidget.Rect(cr[0], cr[1], cr[2], cr[3]));
        }
        if (cfg.joinOverlayEnabled) {
            int[] jr = cfg.getWidgetLayout("join").toRect(sw, sh);
            PyLiveConfig.PillStyle jStyle = cfg.joinFollowGlobalTheme ? cfg.pillStyle : cfg.joinPillStyle;
            renderTileStreamOverlay(g, font, cfg, now, JOIN_TILES,
                jr[0], jr[1], jr[2], jr[3],
                cfg.joinFadeSeconds, cfg.joinAnimation,
                Math.clamp(cfg.joinOverlayScale, 1, 5), jStyle, cfg.joinGlassOpacity);
        }
        if (cfg.tapOverlayEnabled) {
            int[] tr = cfg.getWidgetLayout("tap").toRect(sw, sh);
            PyLiveConfig.PillStyle tStyle = cfg.tapFollowGlobalTheme ? cfg.pillStyle : cfg.tapPillStyle;
            renderTileStreamOverlay(g, font, cfg, now, TAP_TILES,
                tr[0], tr[1], tr[2], tr[3],
                cfg.tapFadeSeconds, cfg.tapAnimation,
                Math.clamp(cfg.tapOverlayScale, 1, 5), tStyle, cfg.tapGlassOpacity);
        }
        if (cfg.followOverlayEnabled) {
            int[] fr = cfg.getWidgetLayout("follow").toRect(sw, sh);
            PyLiveConfig.PillStyle fStyle = cfg.followFollowGlobalTheme ? cfg.pillStyle : cfg.followPillStyle;
            renderTileStreamOverlay(g, font, cfg, now, FOLLOW_TILES,
                fr[0], fr[1], fr[2], fr[3],
                cfg.followFadeSeconds, cfg.followAnimation,
                Math.clamp(cfg.followOverlayScale, 1, 5), fStyle, cfg.followGlassOpacity);
        }
        if (cfg.debugOverlayEnabled) {
            int[] dr = cfg.getWidgetLayout("debug").toRect(sw, sh);
            renderTileStreamOverlay(g, font, cfg, now, DEBUG_TILES,
                dr[0], dr[1], dr[2], dr[3],
                5.5f, cfg.debugAnimation,
                Math.clamp(cfg.debugOverlayScale, 1, 5), cfg.pillStyle, cfg.chatGlassOpacity);
        }
        if (cfg.giftOverlayEnabled) {
            renderGiftOverlay(g, font, cfg, sw, sh, now);
        }
        if (cfg.walkingTextEnabled) {
            renderWalkingTextOverlay(g, font, cfg, sw, sh, now);
        }
        if (cfg.eventGiftOverlayEnabled) {
            renderEventGiftOverlay(g, font, cfg, sw, sh, now);
        }
        if (cfg.lyricsOverlayEnabled) {
            renderLyricsOverlay(g, font, cfg, sw, sh, now);
        }
        renderBrowserOverlays(g, cfg, sw, sh);
        if (cfg.wsMasterOverlayEnabled && cfg.wsOverlays != null && !cfg.wsOverlays.isEmpty()) {
            renderWebSocketOverlays(g, font, cfg, sw, sh, now);
        }
        // Standalone Music Overlay removed — Music is now handled cleanly by Dynamic Island
        if (cfg.notchEnabled) {
            PyLiveNotchHud.render(g, font, cfg, sw, sh, dt);
        }
        renderRespawnWaitBadge(g, font);
    }

    /**
     * Displays a sleek amber Liquid-Glass WAIT pill whenever incoming gifts/events are held
     * while the player is dead (DeathScreen) or during the brief post-respawn grace window.
     */
    //? if >=26.2 {
    public static void renderRespawnWaitBadge(GuiGraphicsExtractor g, Font font) {
    //?} else {
    /*public static void renderRespawnWaitBadge(GuiGraphics g, Font font) {*/
    //?}
        if (!CommandTriggerManager.isWaitingForRespawn()) return;
        int count = CommandTriggerManager.getPendingWaitCount();
        if (count <= 0) return;

        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth();
        boolean deadNow = CommandTriggerManager.isPlayerDead(mc);
        String msg = deadNow
            ? PyLiveI18n.tr("WAIT • " + count + " Event menunggu respawn")
            : PyLiveI18n.tr("WAIT • Menjalankan " + count + " Event saat spawn...");

        int tw = PyLiveFont.widthScaled(font, msg, true, 2);
        int pillW = tw + 26;
        int pillH = 20;
        int px = (sw - pillW) / 2;
        int py = 46;
        GlassThemeRenderer.drawInnerSurface(g, px, py, pillW, pillH, 10, 0xCC2A1C08, 0xFFF59E0B);
        PyLiveFont.drawIconTinted(g, font, PyLiveFont.ICO_BOLT, px + 8, py + 6, 0xFFFBBF24);
        PyLiveFont.drawScaled(g, font, msg, px + 20, py + 6, 0xFFFEF3C7, true, true, 2);
    }

    /** Resets on-screen Chat HUD scroll offset and animation state when returning to gameplay. */
    public static void resetChatHudScroll() {
        chatHudScrollOffset = 0;
        chatHudScrollSmoothY = 0f;
        chatHudScrollWave = 0f;
        chatHudScrollDir = 0;
    }

    /**
     * Computes the maximum scroll offset so scrolling to the very top keeps the chat box
     * filled with the oldest messages instead of leaving 1 message and blank space below.
     */
    private static int computeMaxChatHudScroll(Font font, int rw, int rh, int scale, int gap) {
        int total = CHAT_HISTORY.size();
        if (total <= 1) return 0;
        int usedH = 0;
        int topFitCount = 0;
        for (int i = 0; i < total; i++) {
            int est = ChatHudWidget.estimateTileHeight(CHAT_HISTORY.get(i), font, rw, scale) + gap;
            if (usedH + est > rh && topFitCount > 0) break;
            usedH += est;
            topFitCount++;
        }
        return Math.max(0, total - Math.max(1, topFitCount));
    }

    /** Renders the scrollable Live Chat HUD while ChatScreen / Inventory / Container screens are open. */
    //? if >=26.2 {
    public static void renderChatHudInChatScreen(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
    //?} else {
    /*public static void renderChatHudInChatScreen(GuiGraphics g, Font font, int mouseX, int mouseY) {*/
    //?}
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!overlaysVisible || !cfg.masterOverlayEnabled || !cfg.feedOverlayEnabled) return;
        if (CHAT_HISTORY.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int[] cr = cfg.getWidgetLayout("chat").toRect(sw, sh);
        int rx = cr[0], ry = cr[1], rw = cr[2], rh = Math.max(60, cr[3]);
        int scale = Math.clamp(cfg.feedOverlayScale, 1, 5);
        int gap = Math.max(2, scPx(5, scale));

        long nowNanos = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0.001f, (nowNanos - lastChatHudScreenFrameNanos) / 1_000_000_000f));
        lastChatHudScreenFrameNanos = nowNanos;
        long now = System.currentTimeMillis();

        // Smooth exponential decay for scroll glide & wave impulse
        chatHudScrollSmoothY *= (float) Math.exp(-13.0 * dt);
        if (Math.abs(chatHudScrollSmoothY) < 0.25f) chatHudScrollSmoothY = 0f;
        chatHudScrollWave *= (float) Math.exp(-9.5 * dt);
        if (chatHudScrollWave < 0.01f) chatHudScrollWave = 0f;

        boolean hovered = mouseX >= rx - 4 && mouseX <= rx + rw + 4 && mouseY >= ry - 4 && mouseY <= ry + rh + 4;
        if (hovered || chatHudScrollOffset > 0) {
            GlassThemeRenderer.drawRoundedRect(g, rx - 4, ry - 4, rw + 8, rh + 8, 10, 0x260A0D16);
        }

        int total = CHAT_HISTORY.size();
        int maxScroll = computeMaxChatHudScroll(font, rw, rh, scale, gap);
        chatHudScrollOffset = Math.clamp(chatHudScrollOffset, 0, maxScroll);
        int endIdx = total - 1 - chatHudScrollOffset;

        // Collect tiles from bottom (newest visible) upward to fit inside rect height
        List<FeedTile> visible = new ArrayList<>();
        int usedH = 0;
        for (int i = endIdx; i >= 0; i--) {
            FeedTile t = CHAT_HISTORY.get(i);
            int est = ChatHudWidget.estimateTileHeight(t, font, rw, scale) + gap;
            if (usedH + est > rh && !visible.isEmpty()) break;
            visible.add(0, t);
            usedH += est;
        }

        int curY = ry;
        int maxBottomY = ry + rh;
        int count = visible.size();
        PyLiveConfig.OverlayAnimation feedAnim = cfg.feedAnimation != null ? cfg.feedAnimation : PyLiveConfig.OverlayAnimation.SPRING_POP;
        int waveDirX = (feedAnim == PyLiveConfig.OverlayAnimation.SLIDE_RIGHT || feedAnim == PyLiveConfig.OverlayAnimation.BLUR_RIGHT) ? 1
            : (feedAnim == PyLiveConfig.OverlayAnimation.SLIDE_LEFT || feedAnim == PyLiveConfig.OverlayAnimation.BLUR_LEFT) ? -1 : 1;

        g.enableScissor(Math.max(0, rx - 8), Math.max(0, ry - 4), Math.min(sw, rx + rw + 8), Math.min(sh, ry + rh + 4));
        int idx = 0;
        for (FeedTile tile : visible) {
            float ageSec = Math.max(0f, (now - tile.createdMs) / 1000f);
            float inProgress = Math.min(1f, ageSec / 0.28f);
            float alpha = animAlpha(feedAnim, inProgress, 1.0f);
            int[] animOff = animOffsets(feedAnim, inProgress, 1.0f);

            // Staggered smooth wave glide during scroll so cards flow smoothly instead of snapping
            float stagger = chatHudScrollDir > 0
                ? ((float) idx / Math.max(1, count))
                : ((float) (count - 1 - idx) / Math.max(1, count));
            int scrollYOff = Math.round(chatHudScrollSmoothY * (0.65f + 0.55f * stagger));
            int waveXOff = chatHudScrollWave > 0.01f
                ? Math.round(waveDirX * chatHudScrollWave * (float) Math.sin((stagger * 0.85f + 0.15f) * Math.PI) * 5.0f)
                : 0;

            int drawX = rx + animOff[0] + waveXOff;
            int drawY = curY + animOff[1] + scrollYOff;
            int availH = Math.max(40, (maxBottomY - curY) + 24);

            int drawnH = renderStyledChatCard(
                g, font, cfg,
                drawX, drawY, rw, availH,
                tile.nickname, tile.roleTag, tile.body, tile.avatarUrl, tile.stickerUrl,
                tile.accentRgb, tile.nickColor, tile.bodyColor, tile.roleBgArgb, tile.roleTextRgb,
                scale, Math.max(0.05f, alpha), inProgress, idx++
            );
            if (drawnH <= 0) break;
            curY += drawnH + gap;
        }
        g.disableScissor();

        if (chatHudScrollOffset > 0) {
            String badge = "Recent +" + chatHudScrollOffset + " (scroll)";
            int bw = PyLiveFont.width(font, badge, true) + 12;
            int bx = rx + Math.max(0, (rw - bw) / 2);
            int by = Math.max(2, ry - 15);
            GlassThemeRenderer.drawRoundedRect(g, bx, by, bw, 13, 6, 0xCC121524);
            PyLiveFont.draw(g, font, badge, bx + 6, by + 3, 0xFFD8CCFF, false, true);
        }
    }

    /** Handles mouse scroll over the Live Chat HUD when ChatScreen / Inventory / Container screens are open. */
    public static boolean handleChatHudScroll(double mouseX, double mouseY, double verticalAmount) {
        if (verticalAmount == 0) return false;
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!overlaysVisible || !cfg.masterOverlayEnabled || !cfg.feedOverlayEnabled) return false;
        if (CHAT_HISTORY.isEmpty()) return false;

        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int[] cr = cfg.getWidgetLayout("chat").toRect(sw, sh);
        int rx = cr[0], ry = cr[1], rw = cr[2], rh = Math.max(60, cr[3]);
        int scale = Math.clamp(cfg.feedOverlayScale, 1, 5);
        int gap = Math.max(2, scPx(5, scale));

        if (mouseX >= rx - 8 && mouseX <= rx + rw + 8 && mouseY >= ry - 8 && mouseY <= ry + rh + 8) {
            int delta = verticalAmount > 0 ? 1 : -1; // scroll up = older recent messages
            int maxScroll = computeMaxChatHudScroll(mc.font, rw, rh, scale, gap);
            int oldOffset = chatHudScrollOffset;
            chatHudScrollOffset = Math.clamp(chatHudScrollOffset + delta, 0, maxScroll);
            if (chatHudScrollOffset != oldOffset) {
                int stepPx = Math.max(16, scPx(24, scale));
                chatHudScrollSmoothY = Math.clamp(
                    chatHudScrollSmoothY + (delta > 0 ? -stepPx : stepPx),
                    -rh * 0.45f,
                    rh * 0.45f
                );
                chatHudScrollWave = 1.0f;
                chatHudScrollDir = delta;
            }
            return true;
        }
        return false;
    }

    public static final HudWidget CHAT_WIDGET = new ChatHudWidget();

    /** Proportional UI scale multiplier for HUD overlays (1=compact 58%, 3=normal 100%, 5=large 138%). */
    public static float overlayScaleFactor(int scale) {
        return switch (Math.clamp(scale, 1, 5)) {
            case 1 -> 0.58f;
            case 2 -> 0.78f;
            case 3 -> 1.00f;
            case 4 -> 1.18f;
            case 5 -> 1.38f;
            default -> 1.00f;
        };
    }

    private static int scPx(int basePx, int scale) {
        return Math.max(1, Math.round(basePx * overlayScaleFactor(scale)));
    }

    /**
     * Live preview helper for Edit Mode (PyLiveLayoutEditorScreen) so users can see
     * chat reflow & true proportional UI scaling while resizing or changing scale.
     */
    //? if >=26.2 {
    public static void renderChatPreview(GuiGraphicsExtractor g, Font font, HudWidget.Rect rect) {
    //?} else {
    /*public static void renderChatPreview(GuiGraphics g, Font font, HudWidget.Rect rect) {*/
    //?}
        if (!CHAT_TILES.isEmpty()) {
            CHAT_WIDGET.render(g, font, rect);
            return;
        }
        renderAnimatedChatSample(g, font, rect.x(), rect.y(), rect.w(), rect.h(), false);
    }

    /**
     * Animated sample chat preview for Chat Overlay Settings (and static preview for Edit Mode).
     * Mirrors the exact active ChatTheme, OverlayAnimation, scale, avatar, and opacity settings.
     */
    //? if >=26.2 {
    public static void renderAnimatedChatSample(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, boolean animate) {
    //?} else {
    /*public static void renderAnimatedChatSample(GuiGraphics g, Font font, int x, int y, int w, int h, boolean animate) {*/
    //?}
        PyLiveConfig cfg = PyLiveConfig.get();
        int scale = Math.clamp(cfg.feedOverlayScale, 1, 5);
        int gap = Math.max(2, scPx(5, scale));
        long now = System.currentTimeMillis();
        String[][] samples = {
            {"Pyrooblastt", "★ OWNER", "Halo guys! Selamat datang di live ✨", "FFD166", "0"},
            {"Nadia_MC", "♥ FOLLOWER", "!pyreq lofi chill beats 🎵", "5AC8FA", "1"},
            {"Mod_Raka", "🛡 MOD", "Jangan lupa follow & tap-tap ya!", "30D158", "2"}
        };

        int curY = y;
        int maxBottom = y + h;
        for (int idx = 0; idx < samples.length; idx++) {
            String[] s = samples[idx];
            float inP = 1f;
            float outP = 1f;
            if (animate) {
                long cycleMs = 4600L;
                long phase = (now + idx * 900L) % cycleMs;
                inP = Math.min(1f, phase / 380f);
                outP = phase > (cycleMs - 550L) ? Math.max(0f, (cycleMs - phase) / 550f) : 1f;
            }
            float alpha = animate ? animAlpha(cfg.feedAnimation, inP, outP) : 1f;
            if (alpha <= 0.03f) {
                curY += Math.max(14, scPx(28, scale));
                continue;
            }
            int[] off = animate ? animOffsets(cfg.feedAnimation, inP, outP) : new int[]{0, 0};
            int accent = Integer.parseInt(s[3], 16);
            int drawnH = renderStyledChatCard(
                g, font, cfg,
                x + off[0], curY + off[1], w, maxBottom - curY,
                s[0], s[1], s[2], "", "",
                accent, (0xFF << 24) | accent, 0xFFFFFFFF,
                0x44000000 | accent, 0xFFFFFFFF,
                scale, alpha, inP, idx
            );
            if (drawnH <= 0) break;
            curY += drawnH + gap;
        }
    }

    /**
     * Unified renderer for all 13 ChatTheme styles with true proportional scaling
     * (font, avatar, padding, badge, corner radius, sticker, and card width all scale together).
     */
    //? if >=26.2 {
    private static int renderStyledChatCard(
        GuiGraphicsExtractor g, Font font, PyLiveConfig cfg,
    //?} else {
    /*private static int renderStyledChatCard(
        GuiGraphics g, Font font, PyLiveConfig cfg,*/
    //?}
        int boxX, int boxY, int boxW, int availH,
        String rawNick, String roleTag, String rawBody, String avatarUrl, String stickerUrl,
        int accentRgb, int nickColor, int bodyColor, int roleBgArgb, int roleTextRgb,
        int scale, float alpha, float inProgress, int indexHint
    ) {
        PyLiveConfig.ChatTheme theme = cfg.chatTheme != null ? cfg.chatTheme : PyLiveConfig.ChatTheme.SOFT_FROSTED;
        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;

        int lineH = Math.max(7, PyLiveFont.lineHeightScaled(scale) + (scale <= 1 ? 1 : 2));
        boolean showAvatar = cfg.chatShowAvatar && theme != PyLiveConfig.ChatTheme.CREATOR_CARD;
        int avatarSz = showAvatar ? Math.max(10, scPx(18, scale)) : 0;
        int overlap = (showAvatar && theme == PyLiveConfig.ChatTheme.SOFT_FROSTED) ? (avatarSz / 2) : 0;
        int padX = Math.max(4, scPx(8, scale));
        int padY = Math.max(2, scPx(5, scale));
        boolean hasSticker = stickerUrl != null && !stickerUrl.isBlank();
        int stickerSz = hasSticker ? Math.max(10, scPx(16, scale)) : 0;
        int stickerSpace = hasSticker ? (stickerSz + scPx(5, scale)) : 0;
        int minCardW = Math.max(52, scPx(86, scale));

        String safeNick = PyLiveFont.sanitizeForFont(rawNick == null ? "Viewer" : rawNick);
        String safeBody = PyLiveFont.sanitizeForFont(rawBody == null ? "" : rawBody);
        boolean isLightCard = (theme == PyLiveConfig.ChatTheme.CLEAN_PILL || theme == PyLiveConfig.ChatTheme.LIQUID_CLEAR);
        boolean isSingleLine = (theme == PyLiveConfig.ChatTheme.CLEAN_PILL);
        boolean isCreatorCard = (theme == PyLiveConfig.ChatTheme.CREATOR_CARD);
        boolean isNeon = (theme == PyLiveConfig.ChatTheme.CYBER_NEON);

        // Staggered subtle indent for Creator Card (RVTIK/LIVE/PRO style)
        int staggerX = isCreatorCard ? ((indexHint % 3 == 1) ? scPx(12, scale) : 0) : 0;
        int effBoxW = Math.max(minCardW, boxW - staggerX);
        int panelXBase = boxX + staggerX + overlap;
        int maxPanelW = Math.max(minCardW, effBoxW - overlap);
        int avatarInlineSpace = (showAvatar && overlap == 0) ? (avatarSz + scPx(5, scale)) : 0;
        int contentLeftPad = (overlap > 0 ? (overlap + scPx(5, scale)) : (padX + avatarInlineSpace))
            + (theme == PyLiveConfig.ChatTheme.MINIMAL_NEON ? scPx(4, scale) : 0);
        int maxTextW = Math.max(30, maxPanelW - contentLeftPad - padX - stickerSpace);

        int badgeScale = Math.max(1, scale - 1);
        boolean hasBadge = roleTag != null && !roleTag.isBlank() && !isCreatorCard;
        int badgeW = hasBadge ? (PyLiveFont.widthScaled(font, roleTag, true, badgeScale) + scPx(7, scale)) : 0;
        String displayNick = isNeon ? safeNick.toUpperCase(java.util.Locale.ROOT) : safeNick;
        int nickW = PyLiveFont.widthScaled(font, displayNick, true, scale);

        List<String> msgLines;
        int panelW;
        int cardH;

        if (isSingleLine) {
            String combined = displayNick + "  " + safeBody;
            msgLines = PyLiveFont.wrapLinesHard(font, combined, maxTextW, false, scale);
            if (msgLines.isEmpty()) msgLines = List.of("");
            int widest = 0;
            for (String ml : msgLines) widest = Math.max(widest, PyLiveFont.widthScaled(font, ml, false, scale));
            panelW = Math.min(maxPanelW, Math.max(minCardW, widest + contentLeftPad + padX + stickerSpace + scPx(6, scale)));
            cardH = Math.max(avatarSz + padY * 2, padY * 2 + msgLines.size() * lineH);
        } else {
            msgLines = PyLiveFont.wrapLinesHard(font, safeBody, maxTextW, isCreatorCard, scale);
            if (msgLines.isEmpty()) msgLines = List.of("");
            int headerW = nickW + (hasBadge ? (scPx(5, scale) + badgeW) : 0);
            int widestMsg = 0;
            for (String ml : msgLines) widestMsg = Math.max(widestMsg, PyLiveFont.widthScaled(font, ml, isCreatorCard, scale));
            panelW = Math.min(maxPanelW, Math.max(minCardW, Math.max(headerW, widestMsg) + contentLeftPad + padX + stickerSpace));
            int headerLineH = isCreatorCard ? Math.max(6, PyLiveFont.lineHeightScaled(badgeScale) + 1) : lineH;
            cardH = Math.max(avatarSz + scPx(6, scale), padY * 2 + headerLineH + scPx(2, scale) + msgLines.size() * lineH);
        }

        if (cardH > availH && availH > 0) return -1;

        int panelX = alignX(panelXBase, maxPanelW, panelW, cfg.feedAlignment);
        int avatarX = (overlap > 0) ? (panelX - overlap) : (panelX + padX);
        float easeIn = GlassThemeRenderer.easeOutBack(inProgress);
        int drawY = boxY + Math.round((1f - easeIn) * scPx(3, scale));

        int maxR = Math.max(2, Math.min(panelW, cardH) / 2);
        int radius = switch (theme) {
            case BLOCKY_MC -> 0;
            case CYBER_NEON, MINIMAL_NEON -> Math.min(maxR, Math.max(3, scPx(5, scale)));
            case CLEAN_PILL -> maxR;
            case LIQUID_CLEAR, LIQUID_AURORA, LIQUID_SMOKE -> Math.min(maxR, Math.max(6, scPx(12, scale)));
            case CREATOR_CARD -> Math.min(maxR, Math.max(6, scPx(10, scale)));
            case BUBBLE_GLASS -> Math.min(maxR, Math.max(5, scPx(10, scale)));
            case CLASSIC_GLASS -> Math.min(maxR, Math.max(4, scPx(7, scale)));
            case SOFT_FROSTED, EMBER_GLASS, CAELESTIA_PILL -> Math.min(maxR, Math.max(5, scPx(10, scale)));
        };

        float glassOp = Math.clamp(cfg.chatGlassOpacity, 0.25f, 1.0f);
        int bgRgb = cfg.chatGlassBgRgb & 0xFFFFFF;
        int borderRgb = cfg.chatGlassBorderRgb & 0xFFFFFF;
        float glowBoost = 1f + (1f - inProgress) * 0.35f;

        // 1. Background & border per ChatTheme
        switch (theme) {
            case SOFT_FROSTED -> {
                GlassThemeRenderer.drawRoundedRect(g, panelX - 1, drawY + 1, panelW + 2, cardH + 1, radius + 1,
                    GlassThemeRenderer.applyAlpha(0x26000000, alpha));
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha * glassOp, false);
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius,
                    GlassThemeRenderer.applyAlpha((0x84 << 24) | bgRgb, alpha * glassOp));
                GlassThemeRenderer.drawRoundedRect(g, panelX + 2, drawY + 1, Math.max(4, panelW - 4), Math.max(2, cardH / 3), Math.max(2, radius - 2),
                    GlassThemeRenderer.applyAlpha(0x18FFFFFF, alpha));
                GlassThemeRenderer.drawRoundedBorder(g, panelX, drawY, panelW, cardH, radius,
                    GlassThemeRenderer.applyAlpha((0x92 << 24) | borderRgb, Math.min(1f, alpha * glowBoost)));
            }
            case BUBBLE_GLASS -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha * glassOp, false);
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius,
                    GlassThemeRenderer.applyAlpha(0xC6281E46, alpha * glassOp));
                GlassThemeRenderer.drawRoundedBorder(g, panelX, drawY, panelW, cardH, radius,
                    GlassThemeRenderer.applyAlpha(0x78C4B5FD, alpha));
            }
            case BLOCKY_MC -> {
                // Hard Minecraft pixel drop-shadow, #111 border, #2B2B2B fill, #555 top-left bevel
                int shOff = Math.max(2, scPx(3, scale));
                g.fill(panelX + shOff, drawY + shOff, panelX + panelW + shOff, drawY + cardH + shOff, GlassThemeRenderer.applyAlpha(0x66000000, alpha));
                g.fill(panelX, drawY, panelX + panelW, drawY + cardH, GlassThemeRenderer.applyAlpha(0xEE111111, alpha));
                g.fill(panelX + 2, drawY + 2, panelX + panelW - 2, drawY + cardH - 2, GlassThemeRenderer.applyAlpha(0xF02B2B2B, alpha));
                g.fill(panelX + 2, drawY + 2, panelX + panelW - 2, drawY + 4, GlassThemeRenderer.applyAlpha(0xCC555555, alpha));
                g.fill(panelX + 2, drawY + 2, panelX + 4, drawY + cardH - 2, GlassThemeRenderer.applyAlpha(0xCC555555, alpha));
            }
            case CLEAN_PILL -> {
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY + 1, panelW, cardH + 1, radius, GlassThemeRenderer.applyAlpha(0x28000000, alpha));
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0xF5FFFFFF, alpha));
                GlassThemeRenderer.drawRoundedBorder(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0x40CBD5E1, alpha));
            }
            case CYBER_NEON -> {
                GlassThemeRenderer.drawRoundedRect(g, panelX - 2, drawY - 2, panelW + 4, cardH + 4, radius + 2, GlassThemeRenderer.applyAlpha(0x3022D3EE, alpha));
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0xE809090F, alpha));
                GlassThemeRenderer.drawRoundedBorder(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0xF022D3EE, alpha));
            }
            case LIQUID_CLEAR -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha, false);
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0x90F8FAFC, alpha));
            }
            case LIQUID_AURORA -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha, false);
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0x2A4C1D95, alpha * glassOp));
            }
            case LIQUID_SMOKE -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha, false);
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0x2818181B, alpha * glassOp));
            }
            case CREATOR_CARD -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha, false);
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0x24161420, alpha));
            }
            case EMBER_GLASS -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha, false);
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0x2218100A, alpha));
            }
            case CAELESTIA_PILL -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha, false);
                GlassThemeRenderer.drawRoundedRect(g, panelX, drawY, panelW, cardH, radius, GlassThemeRenderer.applyAlpha(0x20141224, alpha));
            }
            case MINIMAL_NEON -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha, false);
                GlassThemeRenderer.drawAccentBar(g, panelX + 3, drawY + 3, Math.max(4, cardH - 6), (0xFF << 24) | (accentRgb & 0xFFFFFF), alpha);
            }
            case CLASSIC_GLASS -> {
                GlassThemeRenderer.drawGlassCard(g, panelX, drawY, panelW, cardH, radius, alpha, false);
            }
        }

        // 2. Avatar (circular, proportionally scaled)
        if (showAvatar && avatarSz > 0) {
            int avY = drawY + (cardH - avatarSz) / 2;
            int ringRgb = accentRgb != 0 ? (accentRgb & 0xFFFFFF) : borderRgb;
            GlassThemeRenderer.drawRoundedRect(g, avatarX, avY, avatarSz, avatarSz, avatarSz / 2,
                GlassThemeRenderer.applyAlpha((0xCC << 24) | ringRgb, alpha));
            String initial = safeNick.isEmpty() ? "?" : safeNick.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            int iw = PyLiveFont.widthScaled(font, initial, true, badgeScale);
            int ih = PyLiveFont.lineHeightScaled(badgeScale);
            PyLiveFont.drawScaled(g, font, initial, avatarX + (avatarSz - iw) / 2, avY + (avatarSz - ih) / 2,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, true, badgeScale);
            if (avatarUrl != null && !avatarUrl.isBlank()) {
                DynamicGlImageRenderer.queueUrlImage(avatarUrl, avatarX, avY, avatarSz, avatarSz,
                    avatarSz / 2, alpha, true, ringRgb);
            }
            GlassThemeRenderer.drawRoundedBorder(g, avatarX, avY, avatarSz, avatarSz, avatarSz / 2,
                GlassThemeRenderer.applyAlpha((0xE0 << 24) | ringRgb, alpha));
        }

        // 3. Text colors tuned per theme for guaranteed readability
        int effNickCol = switch (theme) {
            case CLEAN_PILL -> 0xFF0369A1;
            case LIQUID_CLEAR -> 0xFF1E3A8A;
            case LIQUID_AURORA -> 0xFFA5F3FC;
            case LIQUID_SMOKE -> 0xFFFCD34D;
            case CREATOR_CARD -> 0xFFFACC15;
            case CYBER_NEON -> 0xFF7DD3FC;
            default -> (0xFF << 24) | (nickColor & 0xFFFFFF);
        };
        int effBodyCol = isLightCard ? 0xFF0F172A : ((0xFF << 24) | (bodyColor & 0xFFFFFF));
        boolean textShadow = !isLightCard;

        int tx = panelX + contentLeftPad;
        int ty = drawY + padY;

        if (isSingleLine) {
            for (int i = 0; i < msgLines.size(); i++) {
                String ln = msgLines.get(i);
                if (i == 0 && ln.startsWith(displayNick)) {
                    MutableComponent comp = PyLiveFont.coloredScaled(displayNick, effNickCol & 0xFFFFFF, true, scale);
                    comp.append(PyLiveFont.coloredScaled(ln.substring(displayNick.length()), effBodyCol & 0xFFFFFF, false, scale));
                    PyLiveFont.drawComponentScaled(g, font, comp, tx, ty, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), textShadow, scale);
                } else {
                    PyLiveFont.drawScaled(g, font, ln, tx, ty + i * lineH,
                        GlassThemeRenderer.applyAlpha(effBodyCol, alpha), textShadow, false, scale);
                }
            }
        } else {
            int nickScale = isCreatorCard ? badgeScale : scale;
            String headerText = isCreatorCard ? displayNick.toUpperCase(java.util.Locale.ROOT) : displayNick;
            int clippedNickMax = Math.max(24, maxTextW - (hasBadge ? (badgeW + scPx(5, scale)) : 0));
            String clippedNick = PyLiveFont.clipScaled(font, headerText, clippedNickMax, true, nickScale);
            int clippedNickW = PyLiveFont.widthScaled(font, clippedNick, true, nickScale);
            PyLiveFont.drawScaled(g, font, clippedNick, tx, ty,
                GlassThemeRenderer.applyAlpha(effNickCol, alpha), textShadow, true, nickScale);

            if (hasBadge) {
                int bx = tx + clippedNickW + scPx(5, scale);
                int bh = Math.max(8, lineH - 1);
                int br = bh / 2;
                if (bx + badgeW <= panelX + panelW - padX) {
                    GlassThemeRenderer.drawRoundedRect(g, bx, ty - 1, badgeW, bh, br,
                        GlassThemeRenderer.applyAlpha(roleBgArgb != 0 ? roleBgArgb : ((0x44 << 24) | (accentRgb & 0xFFFFFF)), alpha));
                    GlassThemeRenderer.drawRoundedBorder(g, bx, ty - 1, badgeW, bh, br,
                        GlassThemeRenderer.applyAlpha((0xA8 << 24) | (accentRgb & 0xFFFFFF), alpha));
                    int badgeTextW = PyLiveFont.widthScaled(font, roleTag, true, badgeScale);
                    int badgeTextH = PyLiveFont.lineHeightScaled(badgeScale);
                    int badgeTextX = bx + Math.max(1, (badgeW - badgeTextW) / 2);
                    int badgeTextY = (ty - 1) + Math.max(0, (bh - badgeTextH) / 2);
                    PyLiveFont.drawScaled(g, font, roleTag, badgeTextX, badgeTextY,
                        GlassThemeRenderer.applyAlpha(roleTextRgb, alpha), false, true, badgeScale);
                }
            }

            int headerLineH = isCreatorCard ? Math.max(6, PyLiveFont.lineHeightScaled(badgeScale) + 1) : lineH;
            int msgStartY = ty + headerLineH + scPx(2, scale);
            for (int i = 0; i < msgLines.size(); i++) {
                PyLiveFont.drawScaled(g, font, msgLines.get(i), tx, msgStartY + i * lineH,
                    GlassThemeRenderer.applyAlpha(effBodyCol, alpha), textShadow, isCreatorCard, scale);
            }
        }

        if (hasSticker && stickerSz > 0) {
            int sx = panelX + panelW - stickerSz - padX;
            int sy = drawY + (cardH - stickerSz) / 2;
            if (stickerUrl.startsWith("gift:")) {
                String gName = stickerUrl.substring(5);
                GiftIconManager.queueGiftIcon(gName, sx, sy, stickerSz, alpha);
            } else {
                DynamicGlImageRenderer.queueUrlImage(stickerUrl, sx, sy,
                    stickerSz, stickerSz, Math.max(2, scPx(4, scale)), alpha, false, 0);
            }
        }

        return cardH;
    }

    /** Bagian B: Reflowing Chat Widget with proportional scaling across all 13 ChatTheme styles. */
    private static final class ChatHudWidget implements HudWidget {
        private static final long EVICT_FADE_MS = 260L;

        @Override
        public String id() { return "chat"; }

        static int estimateTileHeight(FeedTile tile, Font font, int boxW, int scale) {
            PyLiveConfig cfg = PyLiveConfig.get();
            int lineH = Math.max(7, PyLiveFont.lineHeightScaled(scale) + (scale <= 1 ? 1 : 2));
            int padX = Math.max(4, scPx(8, scale));
            int padY = Math.max(2, scPx(5, scale));
            int avatarSz = cfg.chatShowAvatar ? Math.max(10, scPx(18, scale)) : 0;
            int innerW = Math.max(30, boxW - padX * 2 - avatarSz);
            String safeBody = PyLiveFont.sanitizeForFont(tile.body == null ? "" : tile.body);
            List<String> lines = PyLiveFont.wrapLinesHard(font, safeBody, innerW, false, scale);
            return Math.max(avatarSz + scPx(6, scale), padY * 2 + lineH + scPx(2, scale) + Math.max(1, lines.size()) * lineH);
        }

        @Override
        public int measure(Font font, int width) {
            int scale = Math.clamp(PyLiveConfig.get().feedOverlayScale, 1, 5);
            int gap = Math.max(2, scPx(5, scale));
            int totalH = 0;
            for (FeedTile t : CHAT_TILES) {
                if (t.evictStartMs > 0L) continue;
                totalH += estimateTileHeight(t, font, width, scale) + gap;
            }
            return totalH;
        }

        @Override
        //? if >=26.2 {
        public void render(GuiGraphicsExtractor g, Font font, Rect rect) {
        //?} else {
        /*public void render(GuiGraphics g, Font font, Rect rect) {*/
        //?}
            PyLiveConfig cfg = PyLiveConfig.get();
            long now = System.currentTimeMillis();
            boolean alwaysShow = cfg.feedFadeSeconds <= 0f;
            long maxAgeMs = alwaysShow ? Long.MAX_VALUE : Math.max(1500L, (long) (cfg.feedFadeSeconds * 1000f));
            CHAT_TILES.removeIf(t -> (!alwaysShow && (now - t.updatedMs > maxAgeMs))
                || (t.evictStartMs > 0L && (now - t.evictStartMs) >= EVICT_FADE_MS));
            if (CHAT_TILES.isEmpty()) return;

            Minecraft mc = Minecraft.getInstance();
            int sh = mc.getWindow().getGuiScaledHeight();
            int scale = Math.clamp(cfg.feedOverlayScale, 1, 5);
            int gap = Math.max(2, scPx(5, scale));
            int maxAllowedH = Math.max(24, Math.min(rect.h(), sh - rect.y() - 6));

            // Evict oldest messages WHOLE (never mid-message) if total height exceeds maxAllowedH
            int activeH = 0;
            List<FeedTile> active = new ArrayList<>();
            for (FeedTile t : CHAT_TILES) {
                if (t.evictStartMs == 0L) {
                    activeH += estimateTileHeight(t, font, rect.w(), scale) + gap;
                    active.add(t);
                }
            }
            int evictIdx = 0;
            while (activeH > maxAllowedH && evictIdx < active.size() - 1) {
                FeedTile oldest = active.get(evictIdx++);
                oldest.evictStartMs = now;
                activeH -= (estimateTileHeight(oldest, font, rect.w(), scale) + gap);
            }

            int curY = rect.y();
            int maxBottomY = rect.y() + maxAllowedH;
            int idx = 0;

            for (FeedTile tile : CHAT_TILES) {
                float age = (now - tile.createdMs) / 1000f;
                float remaining = alwaysShow ? 999f : (maxAgeMs - (now - tile.updatedMs)) / 1000f;
                float inProgress = Math.min(1f, age / 0.28f);
                float outAlpha = remaining < 0.7f ? Math.max(0f, remaining / 0.7f) : 1f;
                if (tile.evictStartMs > 0L) {
                    float evictProg = Math.clamp((now - tile.evictStartMs) / (float) EVICT_FADE_MS, 0f, 1f);
                    outAlpha *= (1f - evictProg);
                }
                float alpha = animAlpha(cfg.feedAnimation, inProgress, outAlpha);
                if (alpha <= 0.02f) continue;

                int[] off = animOffsets(cfg.feedAnimation, inProgress, outAlpha);
                int drawnH = renderStyledChatCard(
                    g, font, cfg,
                    rect.x() + off[0], curY + off[1], rect.w(), maxBottomY - curY,
                    tile.nickname, tile.roleTag, tile.body, tile.avatarUrl, tile.stickerUrl,
                    tile.accentRgb, tile.nickColor, tile.bodyColor, tile.roleBgArgb, tile.roleTextRgb,
                    scale, alpha, inProgress, idx++
                );
                if (drawnH <= 0) break;
                curY += drawnH + gap;
            }
        }
    }

    private static void renderTileStreamOverlay(
        //? if >=26.2 {
        GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, long now,
        //?} else {
        /*GuiGraphics g, Font font, PyLiveConfig cfg, long now,*/
        //?}
        Deque<FeedTile> tiles, int boxX, int boxY, int boxW, int boxH,
        float fadeSeconds, PyLiveConfig.OverlayAnimation anim, int tileScale,
        PyLiveConfig.PillStyle ovPillStyle, float ovOpacity
    ) {
        long maxAgeMs = Math.max(1500L, (long) (fadeSeconds * 1000f));
        tiles.removeIf(t -> now - t.updatedMs > maxAgeMs);
        if (tiles.isEmpty()) return;

        int baseX = boxX;
        int curY = boxY;
        int maxW = Math.max(100, boxW);
        int maxBottomY = boxY + Math.max(24, boxH);
        int lineH = Math.max(7, PyLiveFont.lineHeightScaled(tileScale) + (tileScale <= 1 ? 1 : 2));
        int padX = Math.max(3, scPx(7, tileScale));
        int padY = Math.max(2, scPx(4, tileScale));
        PyLiveConfig.ChatTheme theme = cfg.chatTheme != null ? cfg.chatTheme : PyLiveConfig.ChatTheme.EMBER_GLASS;
        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;

        for (FeedTile tile : tiles) {
            float age = (now - tile.createdMs) / 1000f;
            float remaining = (maxAgeMs - (now - tile.updatedMs)) / 1000f;
            float inProgress = Math.min(1f, age / 0.28f);
            float outAlpha = remaining < 0.7f ? Math.max(0f, remaining / 0.7f) : 1f;
            float alpha = GlassThemeRenderer.easeOutCubic(inProgress) * outAlpha;
            if (alpha <= 0.02f) continue;

            int[] off = animOffsets(anim, inProgress, outAlpha);

            boolean hasSticker = tile.stickerUrl != null && !tile.stickerUrl.isBlank();
            int stickerSpace = hasSticker ? 22 : 0;
            int innerMaxW = Math.max(60, maxW - padX * 2 - stickerSpace);

            boolean hasTag = tile.roleTag != null && !tile.roleTag.isEmpty();
            int tagW = hasTag ? (PyLiveFont.widthScaled(font, tile.roleTag, true, tileScale) + 8) : 0;
            int maxNickW = Math.max(36, (int) (innerMaxW * 0.44f));
            String safeNick = PyLiveFont.clipScaled(font, tile.nickname, maxNickW, true, tileScale);
            int nickW = PyLiveFont.widthScaled(font, safeNick, true, tileScale);
            String sep = (theme == PyLiveConfig.ChatTheme.EMBER_GLASS || theme == PyLiveConfig.ChatTheme.CAELESTIA_PILL) ? " · " : "  ";
            int sepW = PyLiveFont.widthScaled(font, sep, false, tileScale);
            int prefixPx = (hasTag ? tagW + 4 : 0) + nickW + sepW;

            int firstLineReserve = Math.min(prefixPx, Math.max(20, innerMaxW - 28));
            List<String> lines = PyLiveFont.wrapTextScaled(font, tile.body, innerMaxW, firstLineReserve, 5, tileScale);
            if (lines.isEmpty() && !hasSticker) lines = List.of("");

            int firstLineW = prefixPx + (lines.isEmpty() ? 0 : PyLiveFont.widthScaled(font, lines.get(0), false, tileScale));
            int widest = firstLineW;
            for (int i = 1; i < lines.size(); i++) {
                widest = Math.max(widest, PyLiveFont.widthScaled(font, lines.get(i), false, tileScale));
            }
            int tileW = Math.min(maxW, Math.max(82, widest + padX * 2 + stickerSpace));
            int tileH = Math.max(hasSticker ? 24 : (padY * 2 + lineH), padY * 2 + Math.max(1, lines.size()) * lineH);
            if (curY + tileH > maxBottomY) break;

            int drawX = baseX + off[0];
            int drawY = curY + off[1];
            int maxCornerR = Math.max(2, Math.min(tileW, tileH) / 2);
            PyLiveConfig.PillStyle effPill = ovPillStyle != null ? ovPillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
            int radius = Math.min(maxCornerR, Math.min(effPill.maxRadius, switch (theme) {
                case BLOCKY_MC -> 0;
                case CLEAN_PILL -> tileH / 2;
                case CYBER_NEON, MINIMAL_NEON -> Math.max(3, scPx(5, tileScale));
                case CLASSIC_GLASS -> Math.min(scPx(8, tileScale), GlassThemeRenderer.pillRadiusFor(tileH));
                default -> Math.min(tileH / 2, Math.max(4, scPx(9, tileScale)));
            }));
            float effCardAlpha = alpha * Math.clamp(ovOpacity / 0.68f, 0.35f, 1.35f);

            // Unified Liquid-Glass rendering respecting per-overlay style & opacity
            GlassThemeRenderer.drawGlassCard(g, drawX, drawY, tileW, tileH, radius, Math.min(1f, effCardAlpha), effPill.neonOutline);
            if (theme == PyLiveConfig.ChatTheme.BLOCKY_MC) {
                g.fill(drawX, drawY, drawX + tileW, drawY + tileH, GlassThemeRenderer.applyAlpha(0xEE111111, alpha));
                g.fill(drawX + 2, drawY + 2, drawX + tileW - 2, drawY + tileH - 2, GlassThemeRenderer.applyAlpha(0xF02B2B2B, alpha));
            } else if (theme == PyLiveConfig.ChatTheme.MINIMAL_NEON) {
                GlassThemeRenderer.drawAccentBar(g, drawX + 3, drawY + 4, tileH - 8,
                    (0xFF << 24) | (tile.accentRgb & 0xFFFFFF), alpha);
            }

            int textX = drawX + padX + (theme == PyLiveConfig.ChatTheme.MINIMAL_NEON ? 4 : 0);
            int textY = drawY + padY;
            if (hasTag) {
                int tagH = Math.max(9, lineH - 1);
                GlassThemeRenderer.drawRoundedRect(g, textX, textY - 1, tagW, tagH, 4,
                    GlassThemeRenderer.applyAlpha(tile.roleBgArgb, alpha));
                PyLiveFont.drawScaled(g, font, tile.roleTag, textX + 4, textY,
                    GlassThemeRenderer.applyAlpha(tile.roleTextRgb, alpha), false, true, tileScale);
                textX += tagW + 4;
            }

            int availFirstLineText = Math.max(12, (drawX + tileW - padX - stickerSpace) - textX);
            MutableComponent line0 = PyLiveFont.coloredScaled(safeNick, tile.nickColor, true, tileScale);
            line0.append(PyLiveFont.coloredScaled(sep, 0x8E8E9E, false, tileScale));
            if (!lines.isEmpty()) {
                int usedPrefix = nickW + sepW;
                String safeBody0 = PyLiveFont.clipScaled(font, lines.get(0), Math.max(10, availFirstLineText - usedPrefix), false, tileScale);
                line0.append(PyLiveFont.coloredScaled(safeBody0, tile.bodyColor, false, tileScale));
            }
            PyLiveFont.drawComponentScaled(g, font, line0, textX, textY, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, tileScale);

            int bodyLeftX = drawX + padX + (theme == PyLiveConfig.ChatTheme.MINIMAL_NEON ? 4 : 0);
            int availLineW = tileW - (bodyLeftX - drawX) - padX - stickerSpace;
            for (int i = 1; i < lines.size(); i++) {
                PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, lines.get(i), availLineW, false, tileScale),
                    bodyLeftX, textY + i * lineH, GlassThemeRenderer.applyAlpha(tile.bodyColor, alpha), true, false, tileScale);
            }

            if (hasSticker) {
                DynamicGlImageRenderer.queueUrlImage(tile.stickerUrl, drawX + tileW - 22, drawY + (tileH - 16) / 2,
                    16, 16, 4, alpha, false, 0);
            }

            curY += tileH + 4;
        }
    }

    /** Single-line dynamic-width pill overlay cycling through user-configured walking text lines. */
    //? if >=26.2 {
    private static void renderWalkingTextOverlay(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {
    //?} else {
    /*private static void renderWalkingTextOverlay(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {*/
    //?}
        if (cfg.walkingTextLines == null || cfg.walkingTextLines.isEmpty()) return;
        List<String> validLines = new ArrayList<>();
        for (String line : cfg.walkingTextLines) {
            if (line != null && !line.isBlank()) validLines.add(line.trim());
        }
        if (validLines.isEmpty()) return;

        long intervalMs = Math.max(2000L, (long) (cfg.walkingTextIntervalSeconds * 1000f));
        long elapsed = now - walkingTextCycleStartMs;
        if (elapsed < 0) {
            walkingTextCycleStartMs = now;
            elapsed = 0;
        }
        if (validLines.size() > 1 && elapsed >= intervalMs) {
            walkingTextIndex = (walkingTextIndex + 1) % validLines.size();
            walkingTextCycleStartMs = now;
            elapsed = 0;
        } else if (walkingTextIndex >= validLines.size()) {
            walkingTextIndex = 0;
        }

        String text = validLines.get(walkingTextIndex);
        float inP = Math.min(1f, elapsed / 320f);
        float outP = 1f;
        if (validLines.size() > 1) {
            long rem = intervalMs - elapsed;
            if (rem < 320L) outP = Math.max(0f, rem / 320f);
        }
        float alpha = animAlpha(cfg.walkingTextAnimation, inP, outP);
        if (alpha <= 0.02f) return;

        int[] off = animOffsets(cfg.walkingTextAnimation, inP, outP);

        int[] wr = cfg.getWidgetLayout("walking_text").toRect(sw, sh);
        int wtScale = Math.clamp(cfg.walkingTextScale, 1, 5);
        int padX = wtScale <= 1 ? 7 : (wtScale == 2 ? 9 : 11);
        int padY = wtScale <= 1 ? 3 : (wtScale == 2 ? 4 : 6);
        int maxW = Math.max(100, wr[2]);
        String clipped = PyLiveFont.clipScaled(font, text, maxW - padX * 2, true, wtScale);
        int textW = PyLiveFont.widthScaled(font, clipped, true, wtScale);
        int pillW = Math.min(maxW, Math.max(48, textW + padX * 2));
        int pillH = Math.min(wr[3], Math.max(18, padY * 2 + PyLiveFont.lineHeightScaled(wtScale)));

        int baseX = alignX(wr[0], wr[2], pillW, cfg.walkingTextAlignment);
        int baseY = wr[1];
        int drawX = baseX + off[0];
        int drawY = baseY + off[1];

        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.PillStyle style = cfg.walkingTextFollowMainTheme
            ? (cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL)
            : (cfg.walkingTextCustomPillStyle != null ? cfg.walkingTextCustomPillStyle : PyLiveConfig.PillStyle.SOFT_PILL);
        int accentRgb = cfg.walkingTextFollowMainTheme
            ? (uiTheme.borderAccentRgb & 0xFFFFFF)
            : (cfg.walkingTextCustomAccentRgb & 0xFFFFFF);
        int textRgb = cfg.walkingTextFollowMainTheme
            ? 0xFFFFFF
            : (cfg.walkingTextCustomTextRgb & 0xFFFFFF);

        int radius = switch (style) {
            case SOFT_PILL -> Math.max(6, pillH / 2);
            case ROUNDED_CARD, NEON_OUTLINE, SHARP_GLASS -> Math.min(style.maxRadius, Math.max(2, pillH / 2));
        };

        GlassThemeRenderer.drawGlassCard(g, drawX, drawY, pillW, pillH, radius, alpha, true);
        int borderAlpha = style.neonOutline ? 0xD8 : 0x8A;
        GlassThemeRenderer.drawRoundedBorder(g, drawX, drawY, pillW, pillH, radius,
            GlassThemeRenderer.applyAlpha((borderAlpha << 24) | accentRgb, alpha));

        int tx = drawX + (pillW - textW) / 2;
        int ty = drawY + (pillH - PyLiveFont.lineHeightScaled(wtScale)) / 2;
        PyLiveFont.drawScaled(g, font, clipped, tx, ty, GlassThemeRenderer.applyAlpha((0xFF << 24) | textRgb, alpha), true, true, wtScale);
    }

    /**
     * Synced Lyrics Overlay (DangoMusic-inspired Karaoke + Walking Text Pill mode).
     * Automatically tracks PCM audio playback position (including Speed 0.5x..2x).
     */
    //? if >=26.2 {
    private static void renderLyricsOverlay(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {
    //?} else {
    /*private static void renderLyricsOverlay(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {*/
    //?}
        if (PyLiveConfig.get().lyricsDisplayStyle == PyLiveConfig.LyricsDisplayStyle.FLOATING_3D) return;
        LyricsManager.ActiveSnapshot snap = LyricsManager.getActiveSnapshot();
        if (snap == null || snap.current() == null) return;

        if (snap.activeIndex() != lastLyricIndex) {
            lastLyricIndex = snap.activeIndex();
            lyricLineChangeMs = now;
        }

        float inP = Math.min(1f, (now - lyricLineChangeMs) / 280f);
        float outP = 1f;
        long lineRem = snap.current().endMs() - snap.posMs();
        if (lineRem > 0L && lineRem < 240L) {
            outP = Math.clamp(lineRem / 240f, 0.25f, 1f);
        }
        float alpha = animAlpha(cfg.lyricsAnimation, inP, outP);
        if (alpha <= 0.02f) return;

        int[] off = animOffsets(cfg.lyricsAnimation, inP, outP);
        int[] lr = cfg.getWidgetLayout("lyrics").toRect(sw, sh);
        int scale = Math.clamp(cfg.lyricsOverlayScale, 1, 5);
        int lh = PyLiveFont.lineHeightScaled(scale);
        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.PillStyle style = cfg.lyricsFollowMainTheme
            ? (cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL)
            : (cfg.lyricsCustomPillStyle != null ? cfg.lyricsCustomPillStyle : PyLiveConfig.PillStyle.SOFT_PILL);
        int accentRgb = cfg.lyricsFollowMainTheme
            ? (uiTheme.borderAccentRgb & 0xFFFFFF)
            : (cfg.lyricsCustomAccentRgb & 0xFFFFFF);
        int textRgb = cfg.lyricsFollowMainTheme
            ? 0xFFFFFF
            : (cfg.lyricsCustomTextRgb & 0xFFFFFF);

        boolean noPill = cfg.lyricsDisablePill
            || cfg.lyricsDisplayStyle == PyLiveConfig.LyricsDisplayStyle.FLOATING_3D
            || cfg.lyricsDisplayStyle == PyLiveConfig.LyricsDisplayStyle.COCKPIT;
        boolean glowActive = isLyricGlowActive(cfg);
        int glowRgb = cfg.lyricsCustomGlowColor ? (cfg.lyricsGlowColorRgb & 0xFFFFFF) : accentRgb;

        if (cfg.lyricsDisplayStyle == PyLiveConfig.LyricsDisplayStyle.PILL) {
            int padX = scale <= 1 ? 10 : (scale == 2 ? 14 : 18);
            int padY = scale <= 1 ? 5 : (scale == 2 ? 6 : 8);
            int maxW = Math.max(220, lr[2]);
            String lineText = PyLiveFont.sanitizeForFont(snap.current().text());
            String clipped = PyLiveFont.clipScaled(font, lineText, maxW - padX * 2, true, scale);
            int textW = PyLiveFont.widthScaled(font, clipped, true, scale);
            int pillW = Math.min(maxW, Math.max(120, textW + padX * 2 + 8));
            int pillH = Math.max(24, padY * 2 + lh);

            int baseX = alignX(lr[0], Math.max(lr[2], pillW), pillW, cfg.lyricsAlignment);
            int drawX = baseX + off[0];
            int drawY = lr[1] + off[1];
            int radius = switch (style) {
                case SOFT_PILL -> Math.max(8, pillH / 2);
                case ROUNDED_CARD, NEON_OUTLINE, SHARP_GLASS -> Math.min(style.maxRadius, Math.max(3, pillH / 2));
            };

            if (!noPill) {
                GlassThemeRenderer.drawGlassCard(g, drawX, drawY, pillW, pillH, radius, alpha, true);
                int borderAlpha = style.neonOutline ? 0xD8 : 0x8A;
                GlassThemeRenderer.drawRoundedBorder(g, drawX, drawY, pillW, pillH, radius,
                    GlassThemeRenderer.applyAlpha((borderAlpha << 24) | accentRgb, alpha));
            }

            int tx = drawX + (pillW - textW) / 2;
            int ty = drawY + (pillH - lh) / 2;
            drawLyricLineText(g, font, snap.current(), snap.posMs(), clipped, tx, ty, scale,
                textRgb, accentRgb, glowRgb, glowActive, cfg, inP, now, alpha);
        } else {
            boolean floating3d = (cfg.lyricsDisplayStyle == PyLiveConfig.LyricsDisplayStyle.FLOATING_3D);
            boolean cockpit = (cfg.lyricsDisplayStyle == PyLiveConfig.LyricsDisplayStyle.COCKPIT);
            int padX = (floating3d || cockpit) ? 6 : 12;
            int padY = (floating3d || cockpit) ? 4 : 8;
            int w = cockpit ? Math.min(Math.max(220, sw / 3), Math.max(220, lr[2])) : Math.max(200, lr[2]);
            int ctxScale = Math.max(1, scale - 1);
            int ctxLh = PyLiveFont.lineHeightScaled(ctxScale);
            int totalH = padY * 2 + lh + 8 + (snap.prev() != null ? ctxLh + 5 : 0) + (snap.next() != null ? ctxLh + 5 : 0);
            int cardH = Math.max(32, totalH);
            int drawX = cockpit ? (cfg.lyricsCockpitRight ? (sw - w - 24) : 24) + off[0] : lr[0] + off[0];
            int drawY = cockpit ? ((sh - cardH) / 2) + off[1] : lr[1] + off[1];
            PyLiveConfig.OverlayAlignment align = cockpit
                ? (cfg.lyricsCockpitRight ? PyLiveConfig.OverlayAlignment.RIGHT : PyLiveConfig.OverlayAlignment.LEFT)
                : cfg.lyricsAlignment;
            int radius = Math.min(style.maxRadius, Math.max(6, cardH / 4));

            if (!noPill) {
                GlassThemeRenderer.drawGlassCard(g, drawX, drawY, w, cardH, radius, alpha * 0.88f, true);
                GlassThemeRenderer.drawRoundedBorder(g, drawX, drawY, w, cardH, radius,
                    GlassThemeRenderer.applyAlpha((0x68 << 24) | accentRgb, alpha));
            }

            int curY = drawY + padY;
            int innerW = Math.max(80, w - padX * 2);

            if (snap.prev() != null) {
                String prevTxt = PyLiveFont.clipScaled(font, PyLiveFont.sanitizeForFont(snap.prev().text()), innerW, false, ctxScale);
                int px = alignX(drawX + padX, innerW, PyLiveFont.widthScaled(font, prevTxt, false, ctxScale), align);
                int prevColor = resolveLyricTintRgb(cfg, textRgb, accentRgb, now, 0);
                PyLiveFont.drawScaled(g, font, prevTxt, px, curY,
                    GlassThemeRenderer.applyAlpha((0x78 << 24) | prevColor, alpha), floating3d || cockpit, false, ctxScale);
                curY += ctxLh + 5;
            }

            String curTxt = PyLiveFont.clipScaled(font, PyLiveFont.sanitizeForFont(snap.current().text()), innerW, true, scale);
            int curW = PyLiveFont.widthScaled(font, curTxt, true, scale);
            int cx = alignX(drawX + padX, innerW, curW, align);
            int floatLift = floating3d ? Math.round((float) Math.sin(now / 360.0) * 1.4f) : 0;
            if (floating3d) {
                PyLiveFont.drawScaled(g, font, curTxt, cx + 1, curY + 2 + floatLift,
                    GlassThemeRenderer.applyAlpha(0x70000000, alpha), false, true, scale);
            }
            drawLyricLineText(g, font, snap.current(), snap.posMs(), curTxt, cx, curY + floatLift, scale,
                textRgb, accentRgb, glowRgb, glowActive, cfg, inP, now, alpha);
            curY += lh + 6;

            if (snap.next() != null) {
                String nextTxt = PyLiveFont.clipScaled(font, PyLiveFont.sanitizeForFont(snap.next().text()), innerW, false, ctxScale);
                int nx = alignX(drawX + padX, innerW, PyLiveFont.widthScaled(font, nextTxt, false, ctxScale), align);
                int nextColor = resolveLyricTintRgb(cfg, textRgb, accentRgb, now, 24);
                PyLiveFont.drawScaled(g, font, nextTxt, nx, curY,
                    GlassThemeRenderer.applyAlpha((0x68 << 24) | nextColor, alpha), floating3d || cockpit, false, ctxScale);
            }
        }
    }

    private static boolean isLyricGlowActive(PyLiveConfig cfg) {
        if (!cfg.lyricsGlowEnabled) return false;
        if (!cfg.lyricsGlowNightOnly) return true;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return true;
        return mc.level.getSkyDarken() >= 4;
    }

    private static int resolveLyricTintRgb(PyLiveConfig cfg, int textRgb, int accentRgb, long now, int charIdx) {
        PyLiveConfig.LyricsColorMode mode = cfg.lyricsColorMode != null ? cfg.lyricsColorMode : PyLiveConfig.LyricsColorMode.THEME;
        return switch (mode) {
            case CUSTOM -> cfg.lyricsCustomTextRgb & 0xFFFFFF;
            case THEME -> textRgb & 0xFFFFFF;
            case RAINBOW -> {
                float hue = ((now / 3200f) + (charIdx * 0.035f)) % 1.0f;
                if (hue < 0f) hue += 1f;
                yield hsvToRgb(hue, 0.72f, 1.0f);
            }
            case AURORA -> {
                float t = 0.5f + 0.5f * (float) Math.sin((now / 1400.0) + charIdx * 0.22);
                int a = accentRgb & 0xFFFFFF;
                int b = ((a ^ 0x48A0F0) & 0xFFFFFF) | 0x404040;
                yield lerpRgb(a, b, t);
            }
        };
    }

    private static int hsvToRgb(float h, float s, float v) {
        float c = v * s;
        float x = c * (1f - Math.abs(((h * 6f) % 2f) - 1f));
        float m = v - c;
        float r, g, b;
        int seg = (int) Math.floor(h * 6f) % 6;
        switch (seg) {
            case 0 -> { r = c; g = x; b = 0f; }
            case 1 -> { r = x; g = c; b = 0f; }
            case 2 -> { r = 0f; g = c; b = x; }
            case 3 -> { r = 0f; g = x; b = c; }
            case 4 -> { r = x; g = 0f; b = c; }
            default -> { r = c; g = 0f; b = x; }
        }
        int ri = Math.clamp(Math.round((r + m) * 255f), 0, 255);
        int gi = Math.clamp(Math.round((g + m) * 255f), 0, 255);
        int bi = Math.clamp(Math.round((b + m) * 255f), 0, 255);
        return (ri << 16) | (gi << 8) | bi;
    }

    private static int lerpRgb(int c1, int c2, float t) {
        int r1 = (c1 >> 16) & 0xFF, g1 = (c1 >> 8) & 0xFF, b1 = c1 & 0xFF;
        int r2 = (c2 >> 16) & 0xFF, g2 = (c2 >> 8) & 0xFF, b2 = c2 & 0xFF;
        int r = Math.clamp(Math.round(r1 + (r2 - r1) * t), 0, 255);
        int g = Math.clamp(Math.round(g1 + (g2 - g1) * t), 0, 255);
        int b = Math.clamp(Math.round(b1 + (b2 - b1) * t), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    /** Renders a lyric line with Dango-style Deep Glow halo, wiggle, text flash, and word-sync karaoke pop. */
    private static void drawLyricLineText(
        //? if >=26.2 {
        GuiGraphicsExtractor g, Font font, LyricsManager.LyricLine line, long posMs,
        //?} else {
        /*GuiGraphics g, Font font, LyricsManager.LyricLine line, long posMs,*/
        //?}
        String fallbackClipped, int x, int y, int scale, int textRgb, int accentRgb, int glowRgb,
        boolean glowActive, PyLiveConfig cfg, float inP, long now, float alpha
    ) {
        float flashBoost = (cfg.lyricsTextFlash && inP < 0.35f) ? (1f - inP / 0.35f) * 0.45f : 0f;
        int flashLift = (cfg.lyricsTextFlash && inP < 0.25f) ? -Math.round((1f - inP / 0.25f) * 2.0f) : 0;
        PyLiveConfig.LyricsWiggleMode wiggleMode = cfg.lyricsWiggleMode != null
            ? cfg.lyricsWiggleMode
            : (cfg.lyricsWiggleEnabled ? PyLiveConfig.LyricsWiggleMode.ALL : PyLiveConfig.LyricsWiggleMode.OFF);
        boolean wiggleOn = wiggleMode != PyLiveConfig.LyricsWiggleMode.OFF;
        boolean perCharMode = wiggleOn
            || cfg.lyricsColorMode == PyLiveConfig.LyricsColorMode.RAINBOW
            || cfg.lyricsColorMode == PyLiveConfig.LyricsColorMode.AURORA;

        if (!cfg.lyricsWordSyncHighlight || !line.hasWords()) {
            if (glowActive) {
                drawLyricGlowHalo(g, font, fallbackClipped, x, y + flashLift, scale, glowRgb,
                    cfg.lyricsGlowRadius, cfg.lyricsGlowStrength + flashBoost, alpha);
            }
            if (!perCharMode) {
                int mainRgb = resolveLyricTintRgb(cfg, textRgb, accentRgb, now, 0);
                PyLiveFont.drawScaled(g, font, fallbackClipped, x, y + flashLift,
                    GlassThemeRenderer.applyAlpha((0xFF << 24) | mainRgb, alpha), true, true, scale);
            } else {
                drawPerCharStyled(g, font, fallbackClipped, x, y + flashLift, scale, textRgb, accentRgb, cfg, now, alpha, 0xFF, wiggleOn);
            }
            return;
        }

        int curX = x;
        int charCounter = 0;
        for (LyricsManager.LyricWord w : line.words()) {
            String wt = PyLiveFont.sanitizeForFont(w.text());
            if (wt.isEmpty()) continue;
            int wWidth = PyLiveFont.widthScaled(font, wt, true, scale);
            long wStart = w.startMs();
            long wEnd = wStart + Math.max(80L, w.durMs());
            int wordAlpha = 0xFF;
            int liftY = flashLift;
            boolean activeWord = false;
            if (posMs >= wEnd) {
                wordAlpha = 0xFF;
            } else if (posMs >= wStart) {
                activeWord = true;
                if (cfg.lyricsWordPop) {
                    float p = Math.clamp((posMs - wStart) / (float) Math.max(80L, w.durMs()), 0f, 1f);
                    liftY -= (int) Math.round(Math.sin(p * Math.PI) * 1.8);
                }
            } else {
                wordAlpha = 0x78;
            }
            if (glowActive && (posMs >= wStart)) {
                int wGlowRgb = cfg.lyricsCustomGlowColor ? glowRgb : (activeWord ? accentRgb : glowRgb);
                drawLyricGlowHalo(g, font, wt, curX, y + liftY, scale, wGlowRgb,
                    cfg.lyricsGlowRadius, cfg.lyricsGlowStrength + (activeWord ? 0.35f : 0f) + flashBoost, alpha);
            }
            if (perCharMode) {
                int baseRgb = activeWord ? accentRgb : textRgb;
                boolean wordWiggle = wiggleMode == PyLiveConfig.LyricsWiggleMode.ALL
                    || (wiggleMode == PyLiveConfig.LyricsWiggleMode.ACTIVE_ONLY && activeWord);
                drawPerCharStyled(g, font, wt, curX, y + liftY, scale, baseRgb, accentRgb, cfg, now, alpha, wordAlpha, wordWiggle);
            } else {
                int colRgb = activeWord ? accentRgb : resolveLyricTintRgb(cfg, textRgb, accentRgb, now, charCounter);
                PyLiveFont.drawScaled(g, font, wt, curX, y + liftY,
                    GlassThemeRenderer.applyAlpha((wordAlpha << 24) | colRgb, alpha), true, true, scale);
            }
            curX += wWidth;
            charCounter += wt.length();
        }
    }

    private static void drawLyricGlowHalo(
        //? if >=26.2 {
        GuiGraphicsExtractor g, Font font,
        //?} else {
        /*GuiGraphics g, Font font,*/
        //?}
        String text, int x, int y, int scale, int glowRgb, int radius, float strength, float alpha
    ) {
        int r = Math.clamp(radius, 1, 3);
        float s = Math.clamp(strength, 0.1f, 2.5f);
        int outerA = Math.clamp(Math.round(42 * s), 10, 140);
        int innerA = Math.clamp(Math.round(78 * s), 18, 190);
        int outerCol = GlassThemeRenderer.applyAlpha((outerA << 24) | (glowRgb & 0xFFFFFF), alpha);
        int innerCol = GlassThemeRenderer.applyAlpha((innerA << 24) | (glowRgb & 0xFFFFFF), alpha);
        if (r >= 2) {
            PyLiveFont.drawScaled(g, font, text, x - r, y, outerCol, false, true, scale);
            PyLiveFont.drawScaled(g, font, text, x + r, y, outerCol, false, true, scale);
            PyLiveFont.drawScaled(g, font, text, x, y - r, outerCol, false, true, scale);
            PyLiveFont.drawScaled(g, font, text, x, y + r, outerCol, false, true, scale);
        }
        PyLiveFont.drawScaled(g, font, text, x - 1, y - 1, innerCol, false, true, scale);
        PyLiveFont.drawScaled(g, font, text, x + 1, y - 1, innerCol, false, true, scale);
        PyLiveFont.drawScaled(g, font, text, x - 1, y + 1, innerCol, false, true, scale);
        PyLiveFont.drawScaled(g, font, text, x + 1, y + 1, innerCol, false, true, scale);
    }

    private static void drawPerCharStyled(
        //? if >=26.2 {
        GuiGraphicsExtractor g, Font font,
        //?} else {
        /*GuiGraphics g, Font font,*/
        //?}
        String text, int x, int y, int scale, int textRgb, int accentRgb, PyLiveConfig cfg, long now, float alpha, int baseAlpha, boolean applyWiggle
    ) {
        int curX = x;
        long frameBucket = applyWiggle ? (now * Math.clamp(cfg.lyricsWiggleFps, 4, 24) / 1000L) : 0L;
        for (int i = 0; i < text.length(); i++) {
            String ch = text.substring(i, i + 1);
            int w = PyLiveFont.widthScaled(font, ch, true, scale);
            int dx = 0, dy = 0;
            if (applyWiggle) {
                long h = (frameBucket * 2654435761L) ^ (i * 2246822519L);
                float amt = Math.clamp(cfg.lyricsWiggleAmount, 0.2f, 2.0f);
                dx = Math.round((((h & 0xFF) / 255f) - 0.5f) * 2f * amt);
                dy = Math.round(((((h >> 8) & 0xFF) / 255f) - 0.5f) * 2f * amt);
            }
            int colRgb = resolveLyricTintRgb(cfg, textRgb, accentRgb, now, i);
            PyLiveFont.drawScaled(g, font, ch, curX + dx, y + dy,
                GlassThemeRenderer.applyAlpha((baseAlpha << 24) | colRgb, alpha), true, true, scale);
            curX += w;
        }
    }

    //? if >=26.2 {
    private static void renderGiftOverlay(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {
    //?} else {
    /*private static void renderGiftOverlay(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {*/
    //?}
        long comboWinMs = (long) (cfg.giftComboWindowSeconds * 1000f);
        int[] gr = cfg.getWidgetLayout("gift").toRect(sw, sh);
        int baseX = gr[0];
        int curY = gr[1];
        int maxW = Math.max(130, gr[2]);
        int maxBottomY = gr[1] + Math.max(36, gr[3]);
        int gScale = Math.clamp(cfg.giftOverlayScale, 1, 5);
        int lineH = PyLiveFont.lineHeightScaled(gScale) + 1;
        int radius = GlassThemeRenderer.pillRadiusFor(lineH + 18);

        if (cfg.giftDisplayMode == PyLiveConfig.GiftDisplayMode.COMBO_CARD) {
            GIFT_COMBOS.values().removeIf(t -> now - t.updatedMs > comboWinMs);
            for (GiftTile tile : GIFT_COMBOS.values()) {
                float remRatio = Math.clamp(1f - ((now - tile.updatedMs) / (float) comboWinMs), 0f, 1f);
                float inP = Math.min(1f, (now - tile.createdMs) / 260f);
                float outP = remRatio < 0.16f ? (remRatio / 0.16f) : 1f;
                float alpha = animAlpha(cfg.giftAnimation, inP, outP);
                if (alpha <= 0.02f) continue;

                int iconS = Math.max(16, lineH + 6);
                int h = Math.max(lineH + 18, iconS + 12);
                if (curY + h > maxBottomY) break;

                boolean hasPng = cfg.giftShowPngIcons && GiftIconManager.resolveResourcePath(tile.giftName) != null;
                int iconPad = hasPng ? (iconS + 6) : 0;
                String rawLabel = hasPng
                    ? (tile.sender + " " + tile.count + "x")
                    : (tile.sender + " " + tile.count + "x " + tile.giftName);
                String header = PyLiveFont.clipScaled(font, rawLabel, maxW - 18 - iconPad, true, gScale);
                int headerW = PyLiveFont.widthScaled(font, header, true, gScale);
                int cardW = Math.min(maxW, Math.max(96, headerW + 20 + iconPad));
                int[] off = animOffsets(cfg.giftAnimation, inP, outP);
                int dx = alignX(baseX, maxW, cardW, cfg.giftAlignment) + off[0];
                int dy = curY + off[1];
                GlassThemeRenderer.drawGlassCard(g, dx, dy, cardW, h, radius, alpha, true);
                GlassThemeRenderer.drawRoundedBorder(g, dx, dy, cardW, h, radius, GlassThemeRenderer.applyAlpha(0x78FF4F8A, alpha));

                int startX = alignX(dx + 8, cardW - 16, headerW + iconPad, cfg.giftAlignment);
                if (hasPng) {
                    GiftIconManager.queueGiftIcon(tile.giftName, startX, dy + (h - 6 - iconS) / 2, iconS, alpha);
                }
                PyLiveFont.drawScaled(g, font, header, startX + iconPad, dy + (h - 6 - lineH) / 2,
                    GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, true, gScale);

                int barY = dy + h - 6;
                g.fill(dx + 8, barY, dx + cardW - 8, barY + 3, GlassThemeRenderer.applyAlpha(0x28FFFFFF, alpha));
                g.fill(dx + 8, barY, dx + 8 + Math.round((cardW - 16) * remRatio), barY + 3,
                    GlassThemeRenderer.applyAlpha(0xFFFF375F, alpha));

                curY += h + 5;
            }
        } else {
            GIFT_SPAM_TILES.removeIf(t -> now - t.createdMs > 5000L);
            for (GiftTile tile : GIFT_SPAM_TILES) {
                int h = lineH + 12;
                if (curY + h > maxBottomY) break;
                float inP = Math.min(1f, (now - tile.createdMs) / 220f);
                float rem = (5000L - (now - tile.createdMs)) / 1000f;
                float outP = rem < 0.6f ? Math.max(0f, rem / 0.6f) : 1f;
                float alpha = animAlpha(cfg.giftAnimation, inP, outP);
                if (alpha <= 0.02f) continue;

                int iconS = Math.max(14, lineH + 4);
                h = Math.max(h, iconS + 8);
                boolean hasPng = cfg.giftShowPngIcons && GiftIconManager.resolveResourcePath(tile.giftName) != null;
                int iconPad = hasPng ? (iconS + 5) : 0;
                String rawLabel = hasPng
                    ? (tile.sender + " " + tile.count + "x")
                    : (tile.sender + " " + tile.count + "x " + tile.giftName);
                String header = PyLiveFont.clipScaled(font, rawLabel, maxW - 18 - iconPad, true, gScale);
                int headerW = PyLiveFont.widthScaled(font, header, true, gScale);
                int cardW = Math.min(maxW, Math.max(88, headerW + 20 + iconPad));
                int[] off = animOffsets(cfg.giftAnimation, inP, outP);
                int dx = alignX(baseX, maxW, cardW, cfg.giftAlignment) + off[0];
                int dy = curY + off[1];
                GlassThemeRenderer.drawGlassCard(g, dx, dy, cardW, h, radius, alpha, true);
                int startX = alignX(dx + 8, cardW - 16, headerW + iconPad, cfg.giftAlignment);
                if (hasPng) {
                    GiftIconManager.queueGiftIcon(tile.giftName, startX, dy + (h - iconS) / 2, iconS, alpha);
                }
                PyLiveFont.drawScaled(g, font, header, startX + iconPad, dy + (h - lineH) / 2,
                    GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, true, gScale);
                curY += h + 4;
            }
        }
    }

    public static DonationTheme resolveDonationTheme(PyLiveConfig cfg, PyLiveConfig.WebSocketOverlayConfig ov, String source) {
        String lowSrc = source == null ? "" : source.toLowerCase(Locale.ROOT);
        String lowUrl = (ov != null && ov.url != null) ? ov.url.toLowerCase(Locale.ROOT) : "";
        String lowName = (ov != null && ov.name != null) ? ov.name.toLowerCase(Locale.ROOT) : "";
        if (lowSrc.contains("saweria") || lowUrl.contains("saweria") || lowName.contains("saweria")) {
            return DonationTheme.byName(cfg.saweriaTheme);
        }
        if (lowSrc.contains("sociabuzz") || lowUrl.contains("sociabuzz") || lowName.contains("sociabuzz")) {
            return DonationTheme.byName(cfg.sociabuzzTheme);
        }
        return DonationTheme.byName(ov != null ? ov.donationTheme : "AMBER");
    }

    //? if >=26.2 {
    public static int renderDonationGlassCard(GuiGraphicsExtractor g, Font font, int dx, int dy, int maxW,
                                              DonationTheme t, String donor, String amount, String message,
                                              float remRatio, float alpha, int wsScale) {
    //?} else {
    /*public static int renderDonationGlassCard(GuiGraphics g, Font font, int dx, int dy, int maxW,
                                              DonationTheme t, String donor, String amount, String message,
                                              float remRatio, float alpha, int wsScale) {*/
    //?}
        int lineH = PyLiveFont.lineHeightScaled(wsScale) + 1;
        int iconS = Math.max(24, Math.min(34, lineH + 16));
        int textX = dx + 9 + iconS + 9;
        int availW = Math.max(60, maxW - (textX - dx) - 10);

        String cleanMsg = (message == null) ? "" : message.trim();
        List<String> msgLines = cleanMsg.isEmpty() ? List.of() : PyLiveFont.wrapLinesHard(font, cleanMsg, availW, false, wsScale);
        int shownLines = Math.min(2, msgLines.size());
        int h = Math.max(iconS + 18, 28 + shownLines * lineH + 12);
        int radius = 9;

        // Glass body using DonationTheme colors
        GlassThemeRenderer.drawInnerSurface(g, dx, dy, maxW, h, radius,
            GlassThemeRenderer.applyAlpha(t.fill, alpha),
            GlassThemeRenderer.applyAlpha(t.edge, alpha));
        g.fill(dx + 9, dy + 1, dx + maxW - 9, dy + 2, GlassThemeRenderer.applyAlpha(t.shine, alpha));

        // Left Gift Icon Tile
        int tileY = dy + 8;
        GlassThemeRenderer.drawInnerSurface(g, dx + 9, tileY, iconS, iconS, 7,
            GlassThemeRenderer.applyAlpha(t.chip, alpha),
            GlassThemeRenderer.applyAlpha(t.edge, alpha));
        drawPixelGiftIcon(g, dx + 9 + (iconS - 16) / 2, tileY + (iconS - 16) / 2, GlassThemeRenderer.applyAlpha(t.text, alpha));

        // Right Amount Chip
        String amtStr = (amount == null || amount.isBlank()) ? "Support" : amount;
        int amtW = PyLiveFont.widthScaled(font, amtStr, true, wsScale) + 10;
        int chipH = Math.max(14, lineH + 5);
        int chipX = dx + maxW - 9 - amtW;
        int chipY = dy + 7;
        GlassThemeRenderer.drawInnerSurface(g, chipX, chipY, amtW, chipH, 5,
            GlassThemeRenderer.applyAlpha(t.chip, alpha),
            GlassThemeRenderer.applyAlpha(t.edge, alpha));
        PyLiveFont.drawScaled(g, font, amtStr, chipX + 5, chipY + (chipH - lineH) / 2 + 1,
            GlassThemeRenderer.applyAlpha(t.accent, alpha), false, true, wsScale);

        // Donor Name (trimmed so it never overlaps amount chip)
        int nameMaxW = Math.max(30, chipX - textX - 6);
        String safeDonor = (donor == null || donor.isBlank()) ? "Supporter" : donor;
        PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, safeDonor, nameMaxW, true, wsScale),
            textX, chipY + (chipH - lineH) / 2 + 1, GlassThemeRenderer.applyAlpha(t.text, alpha), false, true, wsScale);

        // Message lines
        for (int li = 0; li < shownLines; li++) {
            PyLiveFont.drawScaled(g, font, msgLines.get(li),
                textX, chipY + chipH + 4 + li * lineH, GlassThemeRenderer.applyAlpha(t.text, alpha * 0.92f), false, false, wsScale);
        }

        // Bottom Timer Bar
        int barW = maxW - 20;
        int barY = dy + h - 5;
        g.fill(dx + 10, barY, dx + 10 + barW, barY + 2, GlassThemeRenderer.applyAlpha(t.chip, alpha));
        g.fill(dx + 10, barY, dx + 10 + Math.round(barW * Math.clamp(remRatio, 0f, 1f)), barY + 2,
            GlassThemeRenderer.applyAlpha(t.accent, alpha));

        return h;
    }

    //? if >=26.2 {
    private static void drawPixelGiftIcon(GuiGraphicsExtractor g, int x, int y, int color) {
    //?} else {
    /*private static void drawPixelGiftIcon(GuiGraphics g, int x, int y, int color) {*/
    //?}
        g.fill(x + 3, y, x + 6, y + 2, color);
        g.fill(x + 10, y, x + 13, y + 2, color);
        g.fill(x + 5, y + 2, x + 11, y + 4, color);
        g.fill(x, y + 4, x + 7, y + 7, color);
        g.fill(x + 9, y + 4, x + 16, y + 7, color);
        g.fill(x + 1, y + 8, x + 7, y + 16, color);
        g.fill(x + 9, y + 8, x + 15, y + 16, color);
    }

    //? if >=26.2 {
    private static void renderWebSocketOverlays(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {
    //?} else {
    /*private static void renderWebSocketOverlays(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {*/
    //?}
        for (PyLiveConfig.WebSocketOverlayConfig ov : cfg.wsOverlays) {
            if (ov == null || !ov.enabled) continue;
            Deque<WsAlertTile> dq = WS_TILES.get(ov.id);
            if (dq == null || dq.isEmpty()) continue;

            long durMs = Math.max(2000L, (long) (ov.displaySeconds * 1000f));
            dq.removeIf(t -> now - t.createdMs > durMs);

            // Use WidgetLayout so dragging in Layout Editor (K) moves Saweria & SociaBuzz immediately!
            int[] rect = cfg.getWidgetLayout("ws:" + ov.id).toRect(sw, sh);
            int baseX = rect[0];
            int curY = rect[1];
            int maxW = Math.max(160, rect[2]);
            int maxBottomY = rect[1] + Math.max(54, rect[3]);
            int wsScale = Math.clamp(ov.scale, 1, 5);

            for (WsAlertTile tile : dq) {
                float remRatio = Math.clamp(1f - ((now - tile.createdMs) / (float) durMs), 0f, 1f);
                float inP = Math.min(1f, (now - tile.createdMs) / 280f);
                float outP = remRatio < 0.14f ? (remRatio / 0.14f) : 1f;
                float alpha = GlassThemeRenderer.easeOutCubic(inP) * outP;
                if (alpha <= 0.02f) continue;

                int[] off = animOffsets(ov.animation, inP, outP);
                int dx = baseX + off[0];
                int dy = curY + off[1];

                DonationTheme theme = resolveDonationTheme(cfg, ov, tile.source);
                int h = renderDonationGlassCard(g, font, dx, dy, maxW, theme, tile.donor, tile.amount, tile.message, remRatio, alpha, wsScale);
                if (curY + h > maxBottomY && curY > rect[1]) break;
                curY += h + 5;
            }
        }
    }

    //? if >=26.2 {
    private static void renderMusicPill(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh, float dt) {
    //?} else {
    /*private static void renderMusicPill(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh, float dt) {*/
    //?}
        YtDlpMusicManager.Track track = YtDlpMusicManager.getCurrentTrack();
        if (track != null) {
            String tid = track.title() + "|" + track.requester();
            if (!tid.equals(lastMusicTrackId)) {
                lastMusicTrackId = tid;
                musicPresence = Math.min(musicPresence, 0.15f);
            }
            lastRenderedTrack = track;
            musicPresence = Math.min(1f, musicPresence + dt * 4.2f);
        } else {
            musicPresence = Math.max(0f, musicPresence - dt * 4.0f);
            if (musicPresence <= 0.02f) {
                lastRenderedTrack = null;
                lastMusicTrackId = "";
                return;
            }
        }

        YtDlpMusicManager.Track shown = track != null ? track : lastRenderedTrack;
        if (shown == null || musicPresence <= 0.02f) return;

        float inP = track != null ? musicPresence : 1f;
        float outP = track != null ? 1f : musicPresence;
        float alpha = GlassThemeRenderer.easeOutCubic(musicPresence);
        int[] off = animOffsets(cfg.musicAnimation, inP, outP);

        int[] mr = cfg.getWidgetLayout("music").toRect(sw, sh);
        int w = mr[2];
        int h = mr[3];
        int x = mr[0] + off[0];
        int y = mr[1] + off[1];
        float[] bands = YtDlpMusicManager.getVisualizerBands();
        float prog = YtDlpMusicManager.getProgress();
        drawStyledMusicPill(g, font, cfg, x, y, w, h, alpha, shown.title(), "req: @" + shown.requester(),
            shown.thumbnailUrl(), prog, bands);
    }

    //? if >=26.2 {
    public static void renderMusicPillSample(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int x, int y, int w, int h) {
    //?} else {
    /*public static void renderMusicPillSample(GuiGraphics g, Font font, PyLiveConfig cfg, int x, int y, int w, int h) {*/
    //?}
        long now = System.currentTimeMillis();
        float[] sampleBands = new float[16];
        for (int i = 0; i < sampleBands.length; i++) {
            sampleBands[i] = 0.25f + 0.65f * (0.5f + 0.5f * (float) Math.sin(now / 150.0 + i * 0.65));
        }
        float sampleProg = (float) ((now % 9000L) / 9000.0);
        YtDlpMusicManager.Track cur = YtDlpMusicManager.getCurrentTrack();
        String title = cur != null ? cur.title() : "Often — The Weeknd";
        String sub = cur != null ? ("req: @" + cur.requester()) : "PyLive Audio • " + (cfg.musicPillStyle != null ? cfg.musicPillStyle.label : "Frosted Capsule");
        String thumb = cur != null ? cur.thumbnailUrl() : null;
        drawStyledMusicPill(g, font, cfg, x, y, w, h, 1.0f, title, sub, thumb, sampleProg, sampleBands);
    }

    //? if >=26.2 {
    private static void drawStyledMusicPill(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int x, int y, int w, int h,
                                            float alpha, String title, String subtitle, String thumbUrl, float prog, float[] bands) {
    //?} else {
    /*private static void drawStyledMusicPill(GuiGraphics g, Font font, PyLiveConfig cfg, int x, int y, int w, int h,
                                            float alpha, String title, String subtitle, String thumbUrl, float prog, float[] bands) {*/
    //?}
        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.MusicPillStyle style = cfg.musicPillStyle != null ? cfg.musicPillStyle : PyLiveConfig.MusicPillStyle.FROSTED_CAPSULE;
        int accentRgb = uiTheme.accentRgb & 0xFFFFFF;
        int borderRgb = uiTheme.borderAccentRgb & 0xFFFFFF;
        int mScale = Math.clamp(cfg.musicOverlayScale, 1, 5);
        int lh = PyLiveFont.lineHeightScaled(mScale);

        int radius = switch (style) {
            case FROSTED_CAPSULE -> Math.min(Math.min(w, h) / 2, Math.max(12, h / 2));
            case MINIMAL_BAR -> 6;
            case COMPACT_MINI -> Math.min(10, h / 2);
            case NEON_GLOW -> 12;
            case CINEMATIC_DARK -> 9;
        };

        switch (style) {
            case FROSTED_CAPSULE -> {
                GlassThemeRenderer.drawGlassCard(g, x, y, w, h, radius, alpha, true);
                GlassThemeRenderer.drawInnerSurface(g, x, y, w, h, radius,
                    GlassThemeRenderer.applyAlpha(0xC81C1B24, alpha),
                    GlassThemeRenderer.applyAlpha(0x44FFFFFF, alpha));
            }
            case MINIMAL_BAR -> {
                GlassThemeRenderer.drawInnerSurface(g, x, y, w, h, radius,
                    GlassThemeRenderer.applyAlpha(0xD4141620, alpha),
                    GlassThemeRenderer.applyAlpha(0x28FFFFFF, alpha));
                g.fill(x + 6, y + h - 2, x + w - 6, y + h - 1,
                    GlassThemeRenderer.applyAlpha((0xAA << 24) | borderRgb, alpha));
            }
            case COMPACT_MINI -> {
                GlassThemeRenderer.drawInnerSurface(g, x, y, w, h, radius,
                    GlassThemeRenderer.applyAlpha((0xD0 << 24) | (accentRgb & 0x3F3F3F), alpha),
                    GlassThemeRenderer.applyAlpha((0x70 << 24) | borderRgb, alpha));
            }
            case NEON_GLOW -> {
                GlassThemeRenderer.drawGlassCard(g, x, y, w, h, radius, alpha, true);
                GlassThemeRenderer.drawInnerSurface(g, x, y, w, h, radius,
                    GlassThemeRenderer.applyAlpha(0xD60D0F18, alpha),
                    GlassThemeRenderer.applyAlpha((0xCC << 24) | borderRgb, alpha));
            }
            case CINEMATIC_DARK -> {
                GlassThemeRenderer.drawInnerSurface(g, x, y, w, h, radius,
                    GlassThemeRenderer.applyAlpha(0xE60B0B10, alpha),
                    GlassThemeRenderer.applyAlpha(0x36FFFFFF, alpha));
            }
        }

        int pad = style == PyLiveConfig.MusicPillStyle.COMPACT_MINI ? 5 : 7;
        int artS = Math.max(16, h - pad * 2);
        int artR = style == PyLiveConfig.MusicPillStyle.FROSTED_CAPSULE ? Math.min(8, artS / 2) : 6;
        int artX = x + pad + (style == PyLiveConfig.MusicPillStyle.FROSTED_CAPSULE ? 2 : 0);
        int artY = y + (h - artS) / 2;

        GlassThemeRenderer.drawInnerSurface(g, artX, artY, artS, artS, artR,
            GlassThemeRenderer.applyAlpha((0x34 << 24) | accentRgb, alpha),
            GlassThemeRenderer.applyAlpha((0x48 << 24) | borderRgb, alpha));
        if (thumbUrl != null && !thumbUrl.isBlank()) {
            DynamicGlImageRenderer.queueUrlImage(thumbUrl, artX, artY, artS, artS, artR, alpha, false, 0);
        } else {
            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, artX + (artS - 10) / 2, artY + (artS - 10) / 2,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha));
        }

        int tx = artX + artS + 8;
        int visW = style == PyLiveConfig.MusicPillStyle.COMPACT_MINI
            ? Math.max(24, Math.min(44, Math.round(w * 0.16f)))
            : Math.max(32, Math.min(72, Math.round(w * 0.22f)));
        int tw = Math.max(36, w - (tx - x) - visW - 12);
        int textTopY = h >= lh * 2 + 12 ? y + Math.max(4, (h - lh * 2 - 5) / 2) : y + (h - lh) / 2;
        PyLiveFont.drawMarquee(g, font, title, tx, textTopY, tw,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, true, mScale);
        if (h >= lh * 2 + 12) {
            PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, subtitle, tw, false, mScale),
                tx, textTopY + lh + 1, GlassThemeRenderer.applyAlpha(0xFFB8B8CC, alpha), false, false, mScale);
        }

        if (style != PyLiveConfig.MusicPillStyle.MINIMAL_BAR) {
            int barY = y + h - 6;
            g.fill(tx, barY, tx + tw, barY + 2, GlassThemeRenderer.applyAlpha(0x30FFFFFF, alpha));
            int fillCol = style == PyLiveConfig.MusicPillStyle.NEON_GLOW ? (0xFF << 24) | borderRgb : 0xFFEAEAF5;
            g.fill(tx, barY, tx + Math.max(3, Math.round(tw * Math.clamp(prog, 0f, 1f))), barY + 2,
                GlassThemeRenderer.applyAlpha(fillCol, alpha));
        }

        GlassThemeRenderer.drawAudioVisualizer(g, x + w - visW - 8, y + 7, visW, h - 14,
            bands, 0.96f * alpha);
    }


    /** Event Gift Showcase Overlay: synced with active Gift Event Binds (icon + interaction name), marquee or cycling. */
    //? if >=26.2 {
    private static void renderEventGiftOverlay(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {
    //?} else {
    /*private static void renderEventGiftOverlay(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh, long now) {*/
    //?}
        if (cfg.commandRules == null || cfg.commandRules.isEmpty()) return;
        List<PyLiveConfig.CommandRule> giftRules = new ArrayList<>();
        for (PyLiveConfig.CommandRule r : cfg.commandRules) {
            if (r != null && r.enabled && "GIFT".equalsIgnoreCase(r.triggerType)) {
                giftRules.add(r);
            }
        }
        if (giftRules.isEmpty()) return;

        int[] rect = cfg.getWidgetLayout("event_gift").toRect(sw, sh);
        int bx = rect[0], by = rect[1], bw = Math.max(120, rect[2]), bh = Math.max(22, rect[3]);
        int scale = Math.clamp(cfg.eventGiftOverlayScale, 1, 5);
        int lh = Math.max(8, PyLiveFont.lineHeightScaled(scale));
        int iconSz = Math.max(11, scPx(16, scale));
        int padX = Math.max(5, scPx(8, scale));
        int padY = Math.max(3, scPx(5, scale));
        int itemH = Math.max(iconSz + padY * 2, lh + padY * 2);
        int itemGap = Math.max(5, scPx(8, scale));

        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.MIDNIGHT_COBALT;
        PyLiveConfig.EventGiftStyle style = cfg.eventGiftStyle != null ? cfg.eventGiftStyle : PyLiveConfig.EventGiftStyle.GLASS_PILL;
        PyLiveConfig.EventGiftAnimation anim = cfg.eventGiftAnimation != null ? cfg.eventGiftAnimation : PyLiveConfig.EventGiftAnimation.MARQUEE_LEFT;
        int accentRgb = uiTheme.accentRgb & 0xFFFFFF;
        int borderRgb = uiTheme.borderAccentRgb & 0xFFFFFF;

        if (anim == PyLiveConfig.EventGiftAnimation.MARQUEE_LEFT || anim == PyLiveConfig.EventGiftAnimation.MARQUEE_RIGHT) {
            // Compute dynamic widths for every Gift Event Bind item
            int n = giftRules.size();
            int[] itemWs = new int[n];
            String[] labels = new String[n];
            int totalStripW = 0;
            for (int i = 0; i < n; i++) {
                PyLiveConfig.CommandRule r = giftRules.get(i);
                String lbl = (r.title != null && !r.title.isBlank()) ? r.title.trim() : (r.giftName != null ? r.giftName : "Gift Event");
                labels[i] = lbl;
                int tw = PyLiveFont.widthScaled(font, lbl, true, scale);
                itemWs[i] = padX + iconSz + scPx(5, scale) + tw + padX;
                totalStripW += itemWs[i] + itemGap;
            }
            if (totalStripW <= 0) return;

            // Speed derived from eventGiftIntervalSeconds (lower seconds = faster marquee)
            // Use double + relative epoch to avoid 32-bit float precision freeze on epoch millis
            double pxPerSec = Math.clamp(160.0 / Math.max(1.5, cfg.eventGiftIntervalSeconds), 18.0, 110.0);
            double elapsedSec = Math.max(0.0, (now - EVENT_GIFT_MARQUEE_EPOCH_MS) / 1000.0);
            double travel = elapsedSec * pxPerSec;
            double offset = travel % totalStripW;
            int offsetPx = (int) Math.floor(offset);
            int drawY = by + Math.max(0, (bh - itemH) / 2);

            // Render seamless copies spanning [bx, bx + bw]
            int copies = Math.max(2, (bw / Math.max(1, totalStripW)) + 3);
            for (int copy = 0; copy < copies; copy++) {
                int cursor = (anim == PyLiveConfig.EventGiftAnimation.MARQUEE_LEFT)
                    ? (bx + copy * totalStripW - offsetPx)
                    : (bx + (copy - 1) * totalStripW + offsetPx);
                for (int i = 0; i < n; i++) {
                    int iw = itemWs[i];
                    int ix = cursor;
                    cursor += iw + itemGap;
                    // Soft fade near left/right bounds of the widget box
                    if (ix + iw <= bx || ix >= bx + bw) continue;
                    float edgeFade = 1.0f;
                    if (ix < bx + 14) edgeFade = Math.min(edgeFade, Math.clamp((ix + iw - bx) / (float) Math.max(14, iw), 0f, 1f));
                    if (ix + iw > bx + bw - 14) edgeFade = Math.min(edgeFade, Math.clamp((bx + bw - ix) / (float) Math.max(14, iw), 0f, 1f));
                    if (edgeFade <= 0.05f) continue;
                    drawEventGiftChip(g, font, style, ix, drawY, iw, itemH, iconSz, padX, scale,
                        giftRules.get(i).giftName, labels[i], accentRgb, borderRgb, edgeFade);
                }
            }
        } else {
            // Cycling modes (Slide / Fade / Bounce) like Walking Text Overlay
            long intervalMs = Math.max(1500L, (long) (cfg.eventGiftIntervalSeconds * 1000f));
            long elapsed = now - eventGiftCycleStartMs;
            if (elapsed < 0L) { eventGiftCycleStartMs = now; elapsed = 0L; }
            if (giftRules.size() > 1 && elapsed >= intervalMs) {
                eventGiftCycleIndex = (eventGiftCycleIndex + 1) % giftRules.size();
                eventGiftCycleStartMs = now;
                elapsed = 0L;
            } else if (eventGiftCycleIndex >= giftRules.size()) {
                eventGiftCycleIndex = 0;
            }
            PyLiveConfig.CommandRule cur = giftRules.get(eventGiftCycleIndex);
            String lbl = (cur.title != null && !cur.title.isBlank()) ? cur.title.trim() : (cur.giftName != null ? cur.giftName : "Gift Event");

            float inP = Math.min(1f, elapsed / 300f);
            float outP = 1f;
            if (giftRules.size() > 1) {
                long rem = intervalMs - elapsed;
                if (rem < 320L) outP = Math.max(0f, rem / 320f);
            }
            PyLiveConfig.OverlayAnimation mappedAnim = switch (anim) {
                case CYCLE_SLIDE -> PyLiveConfig.OverlayAnimation.SLIDE_UP;
                case CYCLE_BOUNCE -> PyLiveConfig.OverlayAnimation.SPRING_POP;
                default -> PyLiveConfig.OverlayAnimation.FADE;
            };
            float alpha = animAlpha(mappedAnim, inP, outP);
            if (alpha <= 0.02f) return;
            int[] off = animOffsets(mappedAnim, inP, outP);

            int maxTextW = Math.max(40, bw - padX * 2 - iconSz - scPx(6, scale));
            String clipped = PyLiveFont.clipScaled(font, lbl, maxTextW, true, scale);
            int tw = PyLiveFont.widthScaled(font, clipped, true, scale);
            int chipW = Math.min(bw, padX + iconSz + scPx(5, scale) + tw + padX);
            int drawX = bx + (bw - chipW) / 2 + off[0];
            int drawY = by + Math.max(0, (bh - itemH) / 2) + off[1];
            drawEventGiftChip(g, font, style, drawX, drawY, chipW, itemH, iconSz, padX, scale,
                cur.giftName, clipped, accentRgb, borderRgb, alpha);
        }
    }

    //? if >=26.2 {
    private static void drawEventGiftChip(GuiGraphicsExtractor g, Font font, PyLiveConfig.EventGiftStyle style,
    //?} else {
    /*private static void drawEventGiftChip(GuiGraphics g, Font font, PyLiveConfig.EventGiftStyle style,*/
    //?}
        int x, int y, int w, int h, int iconSz, int padX, int scale,
        String giftName, String label, int accentRgb, int borderRgb, float alpha
    ) {
        int r = switch (style) {
            case GLASS_PILL, COMPACT_BADGE -> h / 2;
            case NEON_STRIP -> Math.min(6, h / 2);
            case DARK_CARD -> Math.min(9, h / 2);
            case MINIMAL_CLEAN -> Math.min(8, h / 2);
        };
        boolean lightText = style != PyLiveConfig.EventGiftStyle.MINIMAL_CLEAN;
        switch (style) {
            case GLASS_PILL -> {
                GlassThemeRenderer.drawGlassCard(g, x, y, w, h, r, alpha, true);
                GlassThemeRenderer.drawRoundedRect(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha((0x48 << 24) | accentRgb, alpha * 0.5f));
                GlassThemeRenderer.drawRoundedBorder(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha((0x96 << 24) | borderRgb, alpha));
            }
            case COMPACT_BADGE -> {
                GlassThemeRenderer.drawRoundedRect(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha(0xD8121622, alpha));
                GlassThemeRenderer.drawRoundedBorder(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha((0xB4 << 24) | borderRgb, alpha));
            }
            case NEON_STRIP -> {
                GlassThemeRenderer.drawRoundedRect(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha(0xE0090B12, alpha));
                GlassThemeRenderer.drawAccentBar(g, x + 2, y + 3, Math.max(4, h - 6), (0xFF << 24) | borderRgb, alpha);
                GlassThemeRenderer.drawRoundedBorder(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha((0xCC << 24) | borderRgb, alpha));
            }
            case DARK_CARD -> {
                GlassThemeRenderer.drawRoundedRect(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha(0xE6181A24, alpha));
                GlassThemeRenderer.drawRoundedBorder(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha(0x42FFFFFF, alpha));
            }
            case MINIMAL_CLEAN -> {
                GlassThemeRenderer.drawRoundedRect(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha(0xECFFFFFF, alpha));
                GlassThemeRenderer.drawRoundedBorder(g, x, y, w, h, r, GlassThemeRenderer.applyAlpha(0x44CBD5E1, alpha));
            }
        }
        int ix = x + padX + (style == PyLiveConfig.EventGiftStyle.NEON_STRIP ? 3 : 0);
        int iy = y + (h - iconSz) / 2;
        boolean queued = GiftIconManager.queueGiftIcon(giftName, ix, iy, iconSz, alpha);
        if (!queued) {
            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_GIFT, ix + Math.max(0, (iconSz - 10) / 2), iy + Math.max(0, (iconSz - 10) / 2),
                GlassThemeRenderer.applyAlpha((0xFF << 24) | borderRgb, alpha));
        }
        int tx = ix + iconSz + scPx(5, scale);
        int ty = y + (h - PyLiveFont.lineHeightScaled(scale)) / 2;
        PyLiveFont.drawScaled(g, font, label, tx, ty,
            GlassThemeRenderer.applyAlpha(lightText ? 0xFFFFFFFF : 0xFF0F172A, alpha), lightText, true, scale);
    }

    //? if >=26.2 {
    private static void renderBrowserOverlays(GuiGraphicsExtractor g, PyLiveConfig cfg, int sw, int sh) {
    //?} else {
    /*private static void renderBrowserOverlays(GuiGraphics g, PyLiveConfig cfg, int sw, int sh) {*/
    //?}
        if (cfg.browserOverlays == null || cfg.browserOverlays.isEmpty() || !BrowserOverlayManager.isMcefInstalled()) return;
        for (PyLiveConfig.BrowserOverlayConfig slot : cfg.browserOverlays) {
            if (slot == null || !slot.enabled || slot.url == null || slot.url.isBlank()) continue;
            int texId = BrowserOverlayManager.getGlTextureId(slot.id);
            if (texId > 0) {
                int[] br = cfg.getWidgetLayout("browser:" + slot.id).toRect(sw, sh);
                DynamicGlImageRenderer.queueExternalTexture(texId, br[0], br[1], Math.max(80, br[2]), Math.max(50, br[3]), 8, 1.0f);
            }
        }
    }

}
