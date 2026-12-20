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
import com.mojang.blaze3d.platform.InputConstants;
import com.pyroblast.pylive.PyLiveClient;
import com.pyroblast.pylive.command.CommandTriggerManager;
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.config.ScenePresetManager;
import com.pyroblast.pylive.util.PlatformEnv;
import com.pyroblast.pylive.music.VoiceDuckingManager;
import com.pyroblast.pylive.music.YtDlpMusicManager;
import com.pyroblast.pylive.sound.PyLiveSoundManager;
import com.pyroblast.pylive.stream.GiftCatalog;
import com.pyroblast.pylive.stream.LiveSessionStats;
import com.pyroblast.pylive.stream.StreamEvent;
import com.pyroblast.pylive.stream.StreamEventBus;
import com.pyroblast.pylive.stream.StreamPlatform;
import com.pyroblast.pylive.stream.TikTokLiveClient;
import com.pyroblast.pylive.stream.TikTokProfileFetcher;
import com.pyroblast.pylive.stream.YouTubeLiveClient;
import net.minecraft.client.Minecraft;
//? if >=26.2 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;*/
//?}
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * PyLive Pre-Release 1.0.1 Liquid-Glass Dashboard:
 * - 4-Category far-left pill (Live Menu, Overlay, Music, Credits)
 * - Separated Theme & Overlay pages, Multi-WebSocket Overlays, per-overlay animations
 * - RowLayout helper + content scroll to prevent overlap on small screens / Android Zalith / Scale 4
 * - Smooth interactive GUI animations (Light / Balanced / Ultra)
 */
public final class PyLiveDashboardScreen extends Screen {
    public enum Category {
        HOME("Home", PyLiveFont.ICO_DASHBOARD),
        APPEARANCE("Appearance", PyLiveFont.ICO_SLIDERS),
        CONTENT("Content", PyLiveFont.ICO_MEDIA),
        STREAMING("Streaming", PyLiveFont.ICO_BOLT),
        CONNECTIONS("Connections", PyLiveFont.ICO_WIFI);

        public final String label;
        public final String icon;
        Category(String label, String icon) {
            this.label = label;
            this.icon = icon;
        }
    }

    private static final int EVENT_TILE_H = 64;
    private static final int WS_TILE_H = 64;

    public enum Page {
        HOME_BENTO(Category.HOME, "Home", PyLiveFont.ICO_DASHBOARD, "home overview bento dashboard live status"),
        THEME_SETTINGS(Category.APPEARANCE, "Theme & Glass", PyLiveFont.ICO_SLIDERS, "theme glass blur opacity color accent font scale animation"),
        NOTCH_SETTINGS(Category.APPEARANCE, "Notch", PyLiveFont.ICO_STAR, "notch dynamic island chat inventory hover music specs alert peek"),
        OVERLAY_CHAT(Category.APPEARANCE, "Chat Overlay", PyLiveFont.ICO_CHAT, "chat live comment feed overlay color font"),
        OVERLAY_GIFT(Category.APPEARANCE, "Gift Overlay", PyLiveFont.ICO_GIFT, "gift popup combo coin icon overlay"),
        OVERLAY_EVENT_GIFT(Category.APPEARANCE, "Event Gift Overlay", PyLiveFont.ICO_GIFT, "event gift hud alert trigger overlay"),
        OVERLAY_JOIN(Category.APPEARANCE, "Join Overlay", PyLiveFont.ICO_USER, "join viewer enter notification overlay"),
        OVERLAY_TAP(Category.APPEARANCE, "Tap-Tap Overlay", PyLiveFont.ICO_HEART, "like tap heart milestone overlay"),
        OVERLAY_FOLLOW(Category.APPEARANCE, "Follow Overlay", PyLiveFont.ICO_SHARE, "follow subscriber new follower overlay"),
        OVERLAY_WALKING_TEXT(Category.APPEARANCE, "Walking Text", PyLiveFont.ICO_STAR, "walking text ticker marquee running text"),
        OVERLAY_LYRICS(Category.APPEARANCE, "Lyrics Overlay", PyLiveFont.ICO_STAR, "lyrics 3d world 2d synced karaoke"),
        OVERLAY_SAWERIA(Category.APPEARANCE, "Saweria Overlay", PyLiveFont.ICO_GIFT, "saweria donation overlay theme preview"),
        OVERLAY_SOCIABUZZ(Category.APPEARANCE, "SociaBuzz Overlay", PyLiveFont.ICO_GIFT, "sociabuzz donation overlay theme preview"),
        OVERLAY_DEBUG(Category.APPEARANCE, "Debug Overlay", PyLiveFont.ICO_GEAR, "debug log status overlay"),
        MUSIC_SEARCH(Category.CONTENT, "Search & Player", PyLiveFont.ICO_SEARCH, "music search youtube play song player"),
        MUSIC_QUEUE(Category.CONTENT, "Queue", PyLiveFont.ICO_QUEUE, "queue playlist antrean lagu"),
        MUSIC_PLAYLISTS(Category.CONTENT, "Playlists", PyLiveFont.ICO_MEDIA, "playlist saved songs collection"),
        MUSIC_SETTINGS(Category.CONTENT, "Audio & DSP", PyLiveFont.ICO_GEAR, "audio volume eq reverb ducking mic voice"),
        SOUND_SETTINGS(Category.CONTENT, "Sound & Notif", PyLiveFont.ICO_BELL, "sound sfx notification chime alert"),
        EVENT_BINDS(Category.STREAMING, "Event Binds", PyLiveFont.ICO_BOLT, "event bind command trigger gift action pyro"),
        BLACKLISTS(Category.STREAMING, "Blacklists", PyLiveFont.ICO_SHIELD, "blacklist filter block word song user"),
        CREDITS_TUTORIAL(Category.STREAMING, "Tutorial & Guide", PyLiveFont.ICO_EYE, "tutorial guide help keybinds shortcut"),
        LIVE_CONNECT(Category.CONNECTIONS, "TikTok Live", PyLiveFont.ICO_LIVE, "tiktok live username connect cookie session"),
        YOUTUBE_CONNECT(Category.CONNECTIONS, "YouTube Live", PyLiveFont.ICO_WIFI, "youtube live channel video url connect"),
        OVERLAY_WEBSOCKET(Category.CONNECTIONS, "Donation & WS", PyLiveFont.ICO_LINK, "donation saweria sociabuzz tikfinity websocket alert"),
        CREDITS_MAIN(Category.CONNECTIONS, "PyLive Creator", PyLiveFont.ICO_STAR, "pylive creator profile credits about");

        public final Category category;
        public final String label;
        public final String icon;
        public final String keywords;
        Page(Category category, String label, String icon, String keywords) {
            this.category = category;
            this.label = label;
            this.icon = icon;
            this.keywords = keywords;
        }

        public boolean matchesSearch(String q) {
            if (q == null || q.isBlank()) return true;
            String needle = q.trim().toLowerCase(Locale.ROOT);
            return label.toLowerCase(Locale.ROOT).contains(needle)
                || category.label.toLowerCase(Locale.ROOT).contains(needle)
                || keywords.contains(needle);
        }
    }

    private record GlassAction(
        String animKey, int x, int y, int w, int h, String label,
        boolean primaryGreen, boolean active, boolean isSidebar, boolean danger,
        boolean scrollable, Runnable onClick
    ) {
        boolean hit(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record FieldWrapper(int x, int y, int w, int h, EditBox box, boolean scrollable) {
        boolean hit(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record PageLabel(int x, int y, String text, int color, boolean bold) {}

    /** Unified row layout helper that computes column bounds from content width (cw) and tracks scroll height. */
    private final class RowLayout {
        final int cx;
        final int cw;
        final int topY;
        final int bottomY;
        int curY;

        RowLayout(int cx, int topY, int cw, int bottomY, int scrollOffset) {
            this.cx = cx;
            this.topY = topY;
            this.cw = cw;
            this.bottomY = bottomY;
            this.curY = topY - scrollOffset;
        }

        boolean visible(int y, int h) {
            return y >= topY - 2 && (y + h) <= bottomY + 2;
        }

        void sectionLabel(String text) {
            if (visible(curY, 12)) {
                pageLabels.add(new PageLabel(cx, curY + 2, text, 0xFFE5E5F2, true));
            }
            curY += 16;
        }

        void hintLabel(String text) {
            if (visible(curY, 11)) {
                pageLabels.add(new PageLabel(cx, curY + 1, text, 0xFFA4A4BA, false));
            }
            curY += 13;
        }

        void gap(int px) { curY += px; }

        int totalContentHeight(int scrollOffset) {
            return (curY + scrollOffset) - topY;
        }

        void buttonRow(int h, int gap, RowBtn... btns) {
            int n = btns.length;
            if (n == 0) return;
            int colW = (cw - gap * (n - 1)) / n;
            if (visible(curY, h)) {
                for (int i = 0; i < n; i++) {
                    int bx = cx + i * (colW + gap);
                    int bw = (i == n - 1) ? (cw - i * (colW + gap)) : colW;
                    RowBtn b = btns[i];
                    actions.add(new GlassAction(
                        "row:" + activePage.name() + ":" + curY + ":" + i,
                        bx, curY, bw, h, b.label, b.primary, b.active, false, b.danger, true, b.onClick
                    ));
                }
            }
            curY += h + 7;
        }

        void addCustom(int h, java.util.function.IntConsumer builder) {
            if (visible(curY, h)) {
                builder.accept(curY);
            }
            curY += h + 7;
        }
    }

    private record RowBtn(String label, boolean primary, boolean active, boolean danger, Runnable onClick) {}

    private static final int[] ROLE_COLOR_PRESETS = {
        0x30D158, 0x5AC8FA, 0xE5E5EA, 0xBF5AF2, 0xFFD60A, 0xFF9F0A, 0xFF375F, 0x64D2FF
    };

    private static final String[] TRIGGER_TYPES = {
        "FOLLOW", "SHARE", "JOIN", "GIFT", "MIN_GIFT", "USER_TAP_MILESTONE", "LIVE_TAP_MILESTONE"
    };

    private final Screen parent;
    private final TikTokLiveClient tikTokClient;
    private final YouTubeLiveClient youTubeClient;
    private final List<GlassAction> actions = new ArrayList<>();
    private final List<FieldWrapper> fieldWrappers = new ArrayList<>();
    private final List<PageLabel> pageLabels = new ArrayList<>();

    private Category activeCategory = Category.HOME;
    private Page activePage = Page.HOME_BENTO;
    private volatile String statusBanner = "Ready";

    // Draft inputs preserved across rebuilds
    private String draftTikTok;
    private String draftYouTube;
    private String draftSignApiKey;
    private String draftSessionId;
    private String draftTargetIdc;
    private String draftHex;
    private boolean showAdvancedCookies = false;

    // Music search state
    private String draftMusicQuery = "";
    private volatile List<YtDlpMusicManager.SearchResult> searchResults = List.of();
    private volatile boolean searchingMusic = false;

    // Event Bind editor state
    private int editingRuleIndex = -1;
    private int ebGiftDdX, ebGiftDdY, ebGiftDdW, ebGiftDdRowH = 22, ebGiftDdMaxRows = 5;
    private List<GiftCatalog.GiftEntry> ebGiftDdItems = List.of();
    private boolean giftDropdownOpen = false;
    private boolean pyroEventDropdownOpen = false;
    private int pyroEventDropdownScroll = 0;
    private int pyroGridX = 0, pyroGridY = 0, pyroGridW = 0, pyroGridBot = 0, pyroGridCols = 5, pyroGridGap = 7, pyroGridCardW = 56, pyroGridCardH = 74;
    private int mtGiftDdX, mtGiftDdY, mtGiftDdW, mtGiftDdRowH = 22, mtGiftDdMaxRows = 5;
    private List<GiftCatalog.GiftEntry> mtGiftDdItems = List.of();
    private int musicGiftDropdownMode = 0; // 0 = closed, 1 = Fast-Track Gift, 2 = Direct Play Gift
    private int musicFastTrackDropdownScroll = 0;
    private String draftMusicFastTrackSearch = "";
    private boolean musicScrollClampPass = false;
    private String draftRuleTitle = "";
    private String draftRuleTrigger = "FOLLOW";
    private String draftRuleGiftId = "5655";
    private String draftRuleGiftName = "Rose";
    private String draftRuleThreshold = "1";
    private boolean draftRuleAllowSpam = true;
    private boolean draftRuleOncePerUser = false;
    private String draftRuleCommand = "";
    private String draftRuleActionMode = "COMMAND";
    private String draftRuleTokioAction = "METEOR";
    private String draftRulePyroEvent = "MLG";
    private String draftRulePopup = "";
    private String draftGiftSearch = "";

    // Multi-WebSocket Overlay editor state
    private int editingWsIndex = -1;
    private String draftWsName = "";
    private String draftWsUrl = "";
    private boolean draftWsAutoPause = true;
    private boolean draftWsPlayAudio = true;
    private PyLiveConfig.OverlayAnimation draftWsAnim = PyLiveConfig.OverlayAnimation.SPRING_POP;
    private float draftWsDuration = 8.5f;
    private int draftWsAccent = 0xFF9F0A;
    private int draftWsScale = 3;

    // Scroll offsets
    private int pageScroll = 0;
    private int sidebarScroll = 0;
    private int maxSidebarScroll = 0;
    private EditBox studioSearchField;
    private String draftStudioSearch = "";
    private boolean refocusStudioSearch = false;
    private int inspectorX = 0, inspectorY = 0, inspectorW = 0, inspectorH = 0;
    private int maxPageScroll = 0;
    private int eventScroll = 0;
    private int wsScroll = 0;
    private int giftDropdownScroll = 0;
    private int queueScroll = 0;
    private int soundScroll = 0;
    private int musicHistoryScroll = 0;

    // Active text widgets
    private EditBox tiktokField, youtubeField, signApiKeyField, sessionIdField, targetIdcField, colorHexField;
    private EditBox musicSearchField;
    private EditBox ruleTitleField, ruleCommandField, rulePopupField, ruleThresholdField, ruleGiftIdField, ruleGiftNameField, giftSearchField, musicFastTrackSearchField;
    private EditBox wsNameField, wsUrlField, browserNameField, browserUrlField, blacklistSongField, blacklistWordField, playlistNameField;
    private String draftBrowserName = "SociaBuzz Alert", draftBrowserUrl = "";
    private final List<EditBox> walkingTextLineFields = new ArrayList<>();
    private final List<Integer> walkingTextLineIndices = new ArrayList<>();
    private String draftPlaylistName = "";
    private int selectedPlaylistIdx = 0;
    private String draftBlacklistSong = "";
    private String draftBlacklistWord = "";

    private float miniVinylAngleRad = 0f;
    private long lastBentoSpinNanos = System.nanoTime();

    // Interactive GUI animation states
    private float openProgress = 0f;
    private float pageTransition = 1f;
    private float catIndicatorY = -1f;
    private float sideIndicatorY = -1f;
    private long lastFrameNanos = System.nanoTime();
    private final Map<String, Float> hoverStates = new HashMap<>();
    private final Map<String, Float> pressStates = new HashMap<>();

    // Bottom dock interactive volume bar
    private int volBarX, volBarY, volBarW;
    private final AudioSlidersPanel audioSliders = new AudioSlidersPanel();
    private int radialCardX, radialCardY, radialCardW, radialCardH;
    private int lastMouseX, lastMouseY;
    private int chatPreviewX, chatPreviewY, chatPreviewW, chatPreviewH, chatPreviewClipTop, chatPreviewClipBot;
    private int donationPreviewX, donationPreviewY, donationPreviewW, donationPreviewH;
    private boolean langPopupOpen = false;
    private float langPopupAnim = 0f;
    private int langBtnX, langBtnY, langBtnW, langBtnH;
    private int ovPreviewX, ovPreviewY, ovPreviewW, ovPreviewH, ovPreviewClipTop, ovPreviewClipBot;
    private int musicSettingsSubTab = 0; // 0 = Audio Engine & FX, 1 = Commands & Permissions

    private boolean shiftHeld = false;

    private boolean isShiftDown() {
        return shiftHeld;
    }

    private static boolean isPageHidden(Page p) {
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_LSHIFT || event.key() == InputConstants.KEY_RSHIFT) {
            shiftHeld = true;
        }
        if (event.key() == InputConstants.KEY_RETURN || event.key() == 335) {
            if (activePage == Page.MUSIC_SEARCH && musicSearchField != null && musicSearchField.isFocused()) {
                triggerMusicSearch();
                return true;
            }
            if (activePage == Page.LIVE_CONNECT && tiktokField != null && tiktokField.isFocused()) {
                triggerTikTokConnect();
                return true;
            }
            if (activePage == Page.YOUTUBE_CONNECT && youtubeField != null && youtubeField.isFocused()) {
                triggerYouTubeConnect();
                return true;
            }
        }
        return super.keyPressed(event);
    }

    private void triggerMusicSearch() {
        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
        syncDrafts();
        if (draftMusicQuery.isBlank()) return;
        searchingMusic = true;
        statusBanner = "Mencari musik: " + draftMusicQuery + "...";
        init();
        YtDlpMusicManager.searchTracksAsync(draftMusicQuery).thenAccept(list -> {
            searchResults = list;
            searchingMusic = false;
            statusBanner = list.isEmpty() ? "Tidak ditemukan hasil lagu" : ("Ditemukan " + list.size() + " lagu");
            Minecraft.getInstance().execute(this::init);
        });
    }

    private void triggerTikTokConnect() {
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
        syncDrafts();
        saveLiveDrafts(cfg);
        if (tikTokClient.isConnected() || tikTokClient.isConnecting()) {
            boolean wasConnecting = tikTokClient.isConnecting();
            tikTokClient.disconnect();
            statusBanner = wasConnecting ? "Koneksi TikTok dibatalkan" : "TikTok disconnected";
            init();
        } else {
            statusBanner = "Menghubungkan TikTok @" + cfg.tiktokUsername.replace("@", "") + "...";
            tikTokClient.connect(cfg.tiktokUsername).thenAccept(ok -> {
                statusBanner = ok ? "TikTok Connected!" : ("Failed: " + tikTokClient.getLastError());
                if (!ok) PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                Minecraft.getInstance().execute(this::init);
            });
            init();
        }
    }

    private void triggerYouTubeConnect() {
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
        syncDrafts();
        saveLiveDrafts(cfg);
        if (youTubeClient.isConnected() || youTubeClient.isConnecting()) {
            boolean wasConnecting = youTubeClient.isConnecting();
            youTubeClient.disconnect();
            statusBanner = wasConnecting ? "Koneksi YouTube dibatalkan" : "YouTube disconnected";
            init();
        } else {
            statusBanner = "Menghubungkan YouTube...";
            youTubeClient.connect(cfg.youtubeTarget).thenAccept(ok -> {
                statusBanner = ok ? "YouTube Connected!" : "YouTube offline or chat disabled";
                if (!ok) PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                Minecraft.getInstance().execute(this::init);
            });
            init();
        }
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == InputConstants.KEY_LSHIFT || event.key() == InputConstants.KEY_RSHIFT) {
            shiftHeld = false;
        }
        return super.keyReleased(event);
    }

    public PyLiveDashboardScreen(TikTokLiveClient tikTokClient, YouTubeLiveClient youTubeClient) {
        this(null, tikTokClient, youTubeClient);
    }

    public PyLiveDashboardScreen(Screen parent, TikTokLiveClient tikTokClient, YouTubeLiveClient youTubeClient) {
        super(Component.literal("PyLive Dashboard"));
        this.parent = parent;
        this.tikTokClient = tikTokClient;
        this.youTubeClient = youTubeClient;
        PyLiveConfig cfg = PyLiveConfig.get();
        Page restored = Page.HOME_BENTO;
        if (cfg.lastDashboardPage != null && !cfg.lastDashboardPage.isBlank()) {
            try {
                Page parsed = Page.valueOf(cfg.lastDashboardPage.trim());
                if (!isPageHidden(parsed)) restored = parsed;
            } catch (IllegalArgumentException ignored) {}
        }
        this.activePage = restored;
        this.activeCategory = restored.category;
        this.draftTikTok = cfg.tiktokUsername;
        this.draftYouTube = cfg.youtubeTarget;
        this.draftSignApiKey = cfg.tiktokSignApiKey;
        this.draftSessionId = cfg.tiktokSessionId;
        this.draftTargetIdc = cfg.tiktokTargetIdc;
        this.draftHex = String.format("#%06X", cfg.masterGlassColorRgb & 0xFFFFFF);
        TikTokProfileFetcher.refreshAsync(false);
    }

    private boolean showInspector(PyLiveConfig cfg) {
        return false; // Live Inspector moved to Dynamic Island Performance tab
    }
    // Bottom-right corner GUI resize handle state (available on every tab)
    private boolean resizingWindow = false;
    private double resizeStartX = 0, resizeStartY = 0;
    private float resizeStartScale = 1.0f;
    private int lastResizedW = 0, lastResizedH = 0;
    private int resizeHandleX = 0, resizeHandleY = 0;
    private static final int RESIZE_HANDLE_SIZE = 18;
    private float resizeMorphAnim = 0f;
    private float resizeRippleProg = -1f;

    private int winW() {
        PyLiveConfig cfg = PyLiveConfig.get();
        int maxW = showInspector(cfg) ? 688 : 596;
        int base = Math.min(maxW, Math.max(320, width - 74));
        float sc = Math.clamp(cfg.dashboardScale, 0.72f, 1.25f);
        return Math.clamp(Math.round(base * sc), 340, Math.max(340, width - 58));
    }
    private int winH() {
        PyLiveConfig cfg = PyLiveConfig.get();
        int base = Math.min(354, Math.max(255, height - 70));
        float sc = Math.clamp(cfg.dashboardScale, 0.72f, 1.25f);
        return Math.clamp(Math.round(base * sc), 235, Math.max(235, height - 46));
    }
    private int sidebarWidthFor(boolean hideInnerSidebar, int ww) {
        return hideInnerSidebar ? 0 : Math.clamp(Math.round(ww * 0.238f), 112, 148);
    }
    private int winX() { return (width - winW()) / 2 + 16; }
    private int winY() { return (height - winH()) / 2 - 8; }

    private void syncDrafts() {
        if (studioSearchField != null) draftStudioSearch = studioSearchField.getValue();
        if (tiktokField != null) draftTikTok = tiktokField.getValue();
        if (youtubeField != null) draftYouTube = youtubeField.getValue();
        if (signApiKeyField != null) draftSignApiKey = signApiKeyField.getValue();
        if (sessionIdField != null) draftSessionId = sessionIdField.getValue();
        if (targetIdcField != null) draftTargetIdc = targetIdcField.getValue();
        if (colorHexField != null) draftHex = colorHexField.getValue();
        if (musicSearchField != null) draftMusicQuery = musicSearchField.getValue();
        if (ruleCommandField != null) draftRuleCommand = ruleCommandField.getValue();
        if (rulePopupField != null) draftRulePopup = rulePopupField.getValue();
        if (ruleThresholdField != null) draftRuleThreshold = ruleThresholdField.getValue();
        if (ruleGiftIdField != null) draftRuleGiftId = ruleGiftIdField.getValue();
        if (ruleGiftNameField != null) draftRuleGiftName = ruleGiftNameField.getValue();
        if (giftSearchField != null) draftGiftSearch = giftSearchField.getValue();
        if (musicFastTrackSearchField != null) draftMusicFastTrackSearch = musicFastTrackSearchField.getValue();
        if (ruleTitleField != null) draftRuleTitle = ruleTitleField.getValue();
        if (wsNameField != null) draftWsName = wsNameField.getValue();
        if (wsUrlField != null) draftWsUrl = wsUrlField.getValue();
        if (browserNameField != null) draftBrowserName = browserNameField.getValue();
        if (browserUrlField != null) draftBrowserUrl = browserUrlField.getValue();
        if (blacklistSongField != null) draftBlacklistSong = blacklistSongField.getValue();
        if (blacklistWordField != null) draftBlacklistWord = blacklistWordField.getValue();
        if (playlistNameField != null) draftPlaylistName = playlistNameField.getValue();
        if (!walkingTextLineFields.isEmpty()) {
            PyLiveConfig cfg = PyLiveConfig.get();
            if (cfg.walkingTextLines != null) {
                for (int i = 0; i < walkingTextLineFields.size(); i++) {
                    int idx = walkingTextLineIndices.get(i);
                    if (idx >= 0 && idx < cfg.walkingTextLines.size()) {
                        cfg.walkingTextLines.set(idx, walkingTextLineFields.get(i).getValue());
                    }
                }
            }
        }
    }

    private void selectCategory(Category cat) {
        if (activeCategory != cat) {
            pageTransition = 0f;
            sideIndicatorY = -1f;
        }
        activeCategory = cat;
        editingRuleIndex = -1;
        editingWsIndex = -1;
        giftDropdownOpen = false;
        pyroEventDropdownOpen = false;
        pageScroll = 0;
        sidebarScroll = 0;
        draftStudioSearch = "";
        activePage = switch (cat) {
            case HOME -> Page.HOME_BENTO;
            case APPEARANCE -> Page.THEME_SETTINGS;
            case CONTENT -> Page.MUSIC_SEARCH;
            case STREAMING -> Page.EVENT_BINDS;
            case CONNECTIONS -> Page.LIVE_CONNECT;
        };
        PyLiveConfig cfg = PyLiveConfig.get();
        cfg.lastDashboardPage = activePage.name();
        PyLiveConfig.save();
        init();
    }

    private void selectPage(Page p) {
        if (activePage != p) {
            pageTransition = 0f;
        }
        activePage = p;
        activeCategory = p.category;
        editingRuleIndex = -1;
        editingWsIndex = -1;
        giftDropdownOpen = false;
        pyroEventDropdownOpen = false;
        pageScroll = 0;
        PyLiveConfig cfg = PyLiveConfig.get();
        cfg.lastDashboardPage = p.name();
        PyLiveConfig.save();
        init();
    }

    private EditBox createInput(int x, int y, int w, int h, String initial, int maxLen) {
        return createInput(x, y, w, h, initial, maxLen, false);
    }

    private EditBox createInput(int x, int y, int w, int h, String initial, int maxLen, boolean scrollable) {
        EditBox box = new EditBox(font, x + 7, y + Math.max(3, (h - 10) / 2), w - 14, 12, Component.empty());
        box.setBordered(false);
        box.setMaxLength(maxLen);
        box.setValue(initial == null ? "" : initial);
        addRenderableWidget(box);
        fieldWrappers.add(new FieldWrapper(x, y, w, h, box, scrollable));
        return box;
    }

    @Override
    protected void init() {
        syncDrafts();
        clearWidgets();
        actions.clear();
        ovPreviewX = ovPreviewY = ovPreviewW = ovPreviewH = 0;
        fieldWrappers.clear();
        pageLabels.clear();
        maxPageScroll = 0;
        studioSearchField = null;
        tiktokField = youtubeField = signApiKeyField = sessionIdField = targetIdcField = colorHexField = null;
        musicSearchField = null;
        ruleTitleField = ruleCommandField = rulePopupField = ruleThresholdField = ruleGiftIdField = ruleGiftNameField = giftSearchField = musicFastTrackSearchField = null;
        wsNameField = wsUrlField = browserNameField = browserUrlField = blacklistSongField = blacklistWordField = playlistNameField = null;
        walkingTextLineFields.clear();
        walkingTextLineIndices.clear();

        int wx = winX(), wy = winY(), ww = winW(), wh = winH();
        PyLiveConfig cfg = PyLiveConfig.get();
        boolean hideInnerSidebar = activePage == Page.HOME_BENTO;
        boolean hasInspector = showInspector(cfg);
        int sidebarW = sidebarWidthFor(hideInnerSidebar, ww);
        int inspW = hasInspector ? 156 : 0;
        int contentX = hideInnerSidebar ? (wx + 16) : (wx + sidebarW + 14);
        int contentW = hideInnerSidebar ? (ww - 32) : (ww - sidebarW - inspW - (hasInspector ? 28 : 26));
        int pageWy = wy;
        int pageWh = wh;
        lastResizedW = ww;
        lastResizedH = wh;

        inspectorX = hasInspector ? (wx + ww - inspW - 8) : 0;
        inspectorY = wy + 38;
        inspectorW = hasInspector ? (inspW - 2) : 0;
        inspectorH = hasInspector ? (wh - 70) : 0;

        // 1. Far-left floating vertical Icon Rail (5 Studio categories)
        Category[] cats = Category.values();
        int pillH = cats.length * 30 + 14;
        int pillBarX = wx - 44;
        int pillBarY = wy + (wh - pillH) / 2;
        int iy = pillBarY + 7;
        for (Category cat : cats) {
            actions.add(new GlassAction(
                "cat:" + cat.name(), pillBarX + 5, iy, 28, 28, cat.icon,
                false, activeCategory == cat, false, false, false, () -> {
                    langPopupOpen = false;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    selectCategory(cat);
                }
            ));
            iy += 30;
        }

        // Language Switcher Icon — ONLY on Home Bento, compact & clean, with smooth staggered open/close dropdown
        if (!hideInnerSidebar) {
            langPopupOpen = false;
            langPopupAnim = 0f;
        } else {
            langBtnW = 20;
            langBtnH = 20;
            langBtnX = wx + 22;
            langBtnY = wy + 18;
            String langShort = "en".equalsIgnoreCase(cfg.uiLanguage) ? "EN" : "ID";
            actions.add(new GlassAction(
                "lang:toggle", langBtnX, langBtnY, langBtnW, langBtnH, langShort,
                false, langPopupOpen, false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    langPopupOpen = !langPopupOpen;
                }
            ));
            int popW = 78;
            int popH = 20;
            int popX = langBtnX;
            int popIdY = langBtnY + langBtnH + 5;
            int popEnY = popIdY + popH + 4;
            boolean isId = !"en".equalsIgnoreCase(cfg.uiLanguage);
            actions.add(new GlassAction(
                "lang:id", popX, popIdY, popW, popH, "Indonesia",
                false, isId, false, false, false, () -> {
                    if (!langPopupOpen && langPopupAnim < 0.25f) return;
                    cfg.uiLanguage = "id";
                    PyLiveConfig.save();
                    langPopupOpen = false;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    statusBanner = "Bahasa diubah ke Indonesia";
                }
            ));
            actions.add(new GlassAction(
                "lang:en", popX, popEnY, popW, popH, "English",
                false, !isId, false, false, false, () -> {
                    if (!langPopupOpen && langPopupAnim < 0.25f) return;
                    cfg.uiLanguage = "en";
                    PyLiveConfig.save();
                    langPopupOpen = false;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    statusBanner = "Language switched to English";
                }
            ));
        }

        // 2. Sub-Sidebar with live "Search settings..." box + filtered/category page list
        maxSidebarScroll = 0;
        if (!hideInnerSidebar) {
            int searchY = wy + 44;
            studioSearchField = createInput(wx + 9, searchY, sidebarW - 18, 19, draftStudioSearch, 40, false);
            studioSearchField.setHint(Component.literal(PyLiveI18n.tr("Search settings...")));
            studioSearchField.setResponder(val -> {
                if (!val.equals(draftStudioSearch)) {
                    draftStudioSearch = val;
                    sidebarScroll = 0;
                    refocusStudioSearch = true;
                    init();
                }
            });
            if (refocusStudioSearch) {
                refocusStudioSearch = false;
                setFocused(studioSearchField);
                studioSearchField.setFocused(true);
            }

            List<Page> visiblePages = getSidebarPages();
            int listTop = wy + 70;
            int listBot = wy + wh - 32;
            int sideStep = 22;
            int sideBtnH = 19;
            int totalH = visiblePages.size() * sideStep;
            maxSidebarScroll = Math.max(0, totalH - (listBot - listTop));
            sidebarScroll = Math.clamp(sidebarScroll, 0, maxSidebarScroll);

            int ty = listTop - sidebarScroll;
            for (Page p : visiblePages) {
                if (ty >= listTop - 2 && ty + sideBtnH <= listBot + 2) {
                    actions.add(new GlassAction(
                        "side:" + p.name(), wx + 9, ty, sidebarW - 18, sideBtnH, p.icon + "  " + p.label,
                        false, activePage == p, true, false, false, () -> {
                            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                            selectPage(p);
                        }
                    ));
                }
                ty += sideStep;
            }
        }

        // Live Inspector moved to Dynamic Island Performance tab
        if (hasInspector) {
            initInspectorActions(inspectorX, inspectorY, inspectorW, inspectorH, cfg);
        }

        // 3. Page Content Controls
        switch (activePage) {
            case HOME_BENTO -> initHomeBento(contentX, wy, contentW, wh, cfg);
            case LIVE_CONNECT -> initLiveConnect(contentX, pageWy, contentW, pageWh, cfg);
            case YOUTUBE_CONNECT -> initYouTubeConnect(contentX, pageWy, contentW, pageWh, cfg);
            case THEME_SETTINGS -> initThemeSettings(contentX, pageWy, contentW, pageWh, cfg);
            case NOTCH_SETTINGS -> initNotchSettings(contentX, pageWy, contentW, pageWh, cfg);

            case SOUND_SETTINGS -> initSoundSettings(contentX, pageWy, contentW, pageWh, cfg);
            case EVENT_BINDS -> initEventBinds(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_CHAT -> initOverlayChat(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_JOIN -> initOverlayJoin(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_TAP -> initOverlayTap(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_FOLLOW -> initOverlayFollow(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_SAWERIA -> initOverlayDonation(contentX, pageWy, contentW, pageWh, cfg, false);
            case OVERLAY_SOCIABUZZ -> initOverlayDonation(contentX, pageWy, contentW, pageWh, cfg, true);
            case OVERLAY_DEBUG -> initOverlayDebug(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_GIFT -> initOverlayGift(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_EVENT_GIFT -> initOverlayEventGift(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_WALKING_TEXT -> initOverlayWalkingText(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_WEBSOCKET -> initOverlayWebSocket(contentX, pageWy, contentW, pageWh, cfg);
            case OVERLAY_LYRICS -> initOverlayLyrics(contentX, pageWy, contentW, pageWh, cfg);
            case MUSIC_SEARCH -> initMusicSearch(contentX, pageWy, contentW, pageWh);
            case MUSIC_QUEUE -> initMusicQueue(contentX, pageWy, contentW, pageWh);
            case MUSIC_PLAYLISTS -> initMusicPlaylists(contentX, pageWy, contentW, pageWh, cfg);
            case MUSIC_SETTINGS -> initMusicSettings(contentX, pageWy, contentW, pageWh, cfg);
            case BLACKLISTS -> initBlacklists(contentX, pageWy, contentW, pageWh, cfg);
            case CREDITS_MAIN -> initCredits(contentX, pageWy, contentW, pageWh);
            case CREDITS_TUTORIAL -> initTutorial(contentX, pageWy, contentW, pageWh);
        }

        // 4. Bottom Floating Music Dock (hidden on HOME_BENTO to avoid duplicating Slot 3)
        if (activePage == Page.HOME_BENTO) return;
        int dockW = Math.min(420, ww - 24);
        int dockX = wx + (ww - dockW) / 2;
        int dockY = wy + wh - 20;
        int centerX = dockX + dockW / 2;

        actions.add(new GlassAction("dock:mute", centerX - 36, dockY + 6, 22, 22,
            YtDlpMusicManager.isMuted() ? PyLiveFont.ICO_VOL_MUTE : PyLiveFont.ICO_VOL_HIGH,
            false, YtDlpMusicManager.isMuted(), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                YtDlpMusicManager.toggleMute();
                init();
            }));
        actions.add(new GlassAction("dock:play", centerX - 11, dockY + 6, 22, 22,
            YtDlpMusicManager.isPaused() ? PyLiveFont.ICO_PLAY : PyLiveFont.ICO_PAUSE,
            true, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                YtDlpMusicManager.togglePause();
                init();
            }));
        actions.add(new GlassAction("dock:skip", centerX + 14, dockY + 6, 22, 22, PyLiveFont.ICO_SKIP,
            false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.MUSIC_SKIP);
                YtDlpMusicManager.skipCurrent();
            }));

        volBarX = dockX + dockW - 84;
        volBarY = dockY + 10;
        volBarW = 72;
    }

    private List<Page> getSidebarPages() {
        List<Page> list = new ArrayList<>();
        boolean searching = draftStudioSearch != null && !draftStudioSearch.isBlank();
        for (Page p : Page.values()) {
            if (isPageHidden(p)) continue;
            if (searching) {
                if (p != Page.HOME_BENTO && p.matchesSearch(draftStudioSearch)) list.add(p);
            } else {
                if (p.category == activeCategory) list.add(p);
            }
        }
        return list;
    }

    private void initInspectorActions(int ix, int iy, int iw, int ih, PyLiveConfig cfg) {
        int cardPad = 8;
        int bw = iw - cardPad * 2;
        // Card 2: Dynamic Island Quick Controls (y = iy + 64)
        int notchCardY = iy + 64;
        int halfW = (bw - 4) / 2;
        actions.add(new GlassAction(
            "insp:notchToggle", ix + cardPad, notchCardY + 46, halfW, 17,
            cfg.notchEnabled ? "Notch ON" : "Notch OFF",
            false, cfg.notchEnabled, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchEnabled = !cfg.notchEnabled;
                PyLiveConfig.save();
                init();
            }
        ));
        actions.add(new GlassAction(
            "insp:notchTest", ix + cardPad + halfW + 4, notchCardY + 46, bw - halfW - 4, 17,
            "Test Alert",
            true, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                PyLiveNotchHud.triggerTestAlert();
                statusBanner = "Dynamic Island test alert dikirim!";
            }
        ));

        // Card 3: Active Scene Preset Quick Controls (y = iy + 138)
        int sceneCardY = iy + 138;
        actions.add(new GlassAction(
            "insp:sceneNext", ix + cardPad, sceneCardY + 32, halfW, 17,
            "Next Scene",
            false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                String next = ScenePresetManager.cycleNextScene();
                statusBanner = "Scene aktif: " + next;
                init();
            }
        ));
        actions.add(new GlassAction(
            "insp:editHud", ix + cardPad + halfW + 4, sceneCardY + 32, bw - halfW - 4, 17,
            "Edit HUD",
            false, true, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            }
        ));
    }

    //? if >=26.2 {
    private void renderInspector(GuiGraphicsExtractor g, int ix, int iy, int iw, int ih, float alpha, PyLiveConfig cfg) {
    //?} else {
    /*private void renderInspector(GuiGraphics g, int ix, int iy, int iw, int ih, float alpha, PyLiveConfig cfg) {*/
    //?}
        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        // Inspector column subtle separator & backdrop
        g.fill(ix - 5, iy - 24, ix - 4, iy + ih + 2, 0x24FFFFFF);
        PyLiveFont.draw(g, font, "LIVE INSPECTOR", ix + 2, iy - 12, 0x99FFFFFF, false, true);

        // Card 1: Stream Live Status (height 58)
        boolean ttLive = tikTokClient.isConnected();
        boolean ytLive = youTubeClient.isConnected();
        boolean anyLive = ttLive || ytLive;
        GlassThemeRenderer.drawInnerSurface(g, ix, iy, iw, 58, 10, 0x22101420,
            anyLive ? 0x6630D158 : 0x28FFFFFF);
        int dotCol = anyLive ? 0xFF30D158 : 0xFFFF5A6E;
        GlassThemeRenderer.drawRoundedRect(g, ix + 8, iy + 9, 6, 6, 3, dotCol);
        String liveHdr = anyLive
            ? (ttLive ? "TikTok LIVE" : "YouTube LIVE")
            : "Stream Offline";
        PyLiveFont.draw(g, font, liveHdr, ix + 18, iy + 8, 0xFFFFFFFF, true, true);
        String line1 = "Viewers: " + LiveSessionStats.getCurrentViewers()
            + "   Likes: " + LiveSessionStats.getTotalTapTaps();
        String line2 = "Gifts: " + LiveSessionStats.getTotalGiftsCount()
            + " (" + LiveSessionStats.getTotalGiftCoins() + "c)";
        PyLiveFont.draw(g, font, PyLiveFont.clip(font, line1, iw - 14, false), ix + 8, iy + 24, 0xFFCCD0E2, false, false);
        PyLiveFont.draw(g, font, PyLiveFont.clip(font, line2, iw - 14, false), ix + 8, iy + 37, 0xFFA4A8BE, false, false);

        // Card 2: Dynamic Island Live Mini-Preview (y = iy + 64, height 68)
        int ny = iy + 64;
        GlassThemeRenderer.drawInnerSurface(g, ix, ny, iw, 68, 10, 0x22101420, 0x28FFFFFF);
        PyLiveFont.draw(g, font, "Dynamic Island", ix + 8, ny + 7, 0xFFE8EAFF, false, true);
        // Miniature Notch capsule preview
        int capW = iw - 20;
        int capX = ix + 10;
        int capY = ny + 21;
        GlassThemeRenderer.drawRoundedRect(g, capX, capY, capW, 18, 9, cfg.notchEnabled ? 0xD80A0D16 : 0x5512141C);
        GlassThemeRenderer.drawRoundedBorder(g, capX, capY, capW, 18, 9,
            cfg.notchEnabled ? ((0x99 << 24) | (uiTheme.borderAccentRgb & 0xFFFFFF)) : 0x28FFFFFF);
        GlassThemeRenderer.drawRoundedRect(g, capX + 7, capY + 6, 6, 6, 3, cfg.notchEnabled ? 0xFF30D158 : 0xFF666A78);
        String capTxt = cfg.notchEnabled
            ? ("PyLive • " + Minecraft.getInstance().getFps() + " FPS")
            : "Notch Disabled";
        PyLiveFont.draw(g, font, PyLiveFont.clip(font, capTxt, capW - 22, true), capX + 17, capY + 5, 0xFFF2F4FF, true, true);

        // Card 3: Active Scene Preset (y = iy + 138, height 56)
        int sy = iy + 138;
        GlassThemeRenderer.drawInnerSurface(g, ix, sy, iw, 56, 10, 0x22101420, 0x28FFFFFF);
        PyLiveFont.draw(g, font, "Active Scene", ix + 8, sy + 7, 0xFFAAB0C8, false, false);
        String scName = (cfg.activeSceneName == null || cfg.activeSceneName.isBlank()) ? "Live Full" : cfg.activeSceneName;
        PyLiveFont.draw(g, font, PyLiveFont.clip(font, scName, iw - 16, true), ix + 8, sy + 18, 0xFFFFFFFF, true, true);

        // Card 4: Theme & Audio Summary (y = iy + 200, fits remaining height)
        int ty = iy + 200;
        int remH = Math.max(40, ih - 200);
        if (remH >= 42) {
            GlassThemeRenderer.drawInnerSurface(g, ix, ty, iw, remH, 10, 0x22101420, 0x28FFFFFF);
            PyLiveFont.draw(g, font, "Theme: " + uiTheme.label, ix + 8, ty + 8, 0xFFE5E8FA, false, true);
            String blurInfo = "Blur " + Math.round(cfg.blurIntensity * 100f) + "%"
                + " • Opacity " + Math.round(cfg.masterGlassOpacity * 100f) + "%";
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, blurInfo, iw - 14, false), ix + 8, ty + 21, 0xFFAAB0C8, false, false);
            if (remH >= 56) {
                YtDlpMusicManager.Track tr = YtDlpMusicManager.getCurrentTrack();
                String song = tr != null ? tr.title() : "Music idle";
                PyLiveFont.draw(g, font, PyLiveFont.clip(font, "♪ " + song, iw - 14, false), ix + 8, ty + 35, 0xFFD0C4FF, false, false);
            }
        }
    }

    private void initNotchSettings(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.sectionLabel("Dynamic Island (Notch) Controls");
        lay.hintLabel("Tekan Tab (bisa diubah di Controls) untuk buka Dynamic Island interaktif -> klik judul untuk expand 4-Tab.");

        lay.buttonRow(22, 6,
            new RowBtn("Dynamic Island: " + (cfg.notchEnabled ? "ON" : "OFF"), false, cfg.notchEnabled, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchEnabled = !cfg.notchEnabled;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Test Dynamic Island Pulse", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                PyLiveNotchHud.triggerTestAlert();
                statusBanner = "Test pulse Dynamic Island dikirim!";
            })
        );

        lay.sectionLabel("Konten & Modul Dynamic Island");
        lay.buttonRow(22, 6,
            new RowBtn("Tampilkan Musik: " + (cfg.notchShowMusic ? "ON" : "OFF"), false, cfg.notchShowMusic, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchShowMusic = !cfg.notchShowMusic;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Alert Gift & Donasi: " + (cfg.notchShowAlerts ? "ON" : "OFF"), false, cfg.notchShowAlerts, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchShowAlerts = !cfg.notchShowAlerts;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(22, 6,
            new RowBtn("Stats Live (Viewer/Like): " + (cfg.notchShowStats ? "ON" : "OFF"), false, cfg.notchShowStats, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchShowStats = !cfg.notchShowStats;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Jam & FPS saat Offline: " + (cfg.notchShowClockOffline ? "ON" : "OFF"), false, cfg.notchShowClockOffline, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchShowClockOffline = !cfg.notchShowClockOffline;
                PyLiveConfig.save();
                init();
            })
        );

        lay.sectionLabel("Ukuran, Posisi & Durasi Peek");
        lay.buttonRow(20, 6,
            new RowBtn("Lebar Idle -", false, false, false, () -> {
                cfg.notchIdleWidth = Math.clamp(cfg.notchIdleWidth - 10, 108, 240);
                PyLiveConfig.save(); init();
            }),
            new RowBtn("Lebar: " + cfg.notchIdleWidth + "px", false, true, false, () -> {}),
            new RowBtn("Lebar Idle +", false, false, false, () -> {
                cfg.notchIdleWidth = Math.clamp(cfg.notchIdleWidth + 10, 108, 240);
                PyLiveConfig.save(); init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Offset Y -", false, false, false, () -> {
                cfg.notchOffsetY = Math.clamp(cfg.notchOffsetY - 2, 2, 60);
                PyLiveConfig.save(); init();
            }),
            new RowBtn("Y: " + cfg.notchOffsetY + "px  |  Peek: " + (cfg.notchPeekMs / 1000.0f) + "s", false, true, false, () -> {}),
            new RowBtn("Offset Y +", false, false, false, () -> {
                cfg.notchOffsetY = Math.clamp(cfg.notchOffsetY + 2, 2, 60);
                PyLiveConfig.save(); init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Durasi Peek -0.5s", false, false, false, () -> {
                cfg.notchPeekMs = Math.clamp(cfg.notchPeekMs - 500, 1500, 15000);
                PyLiveConfig.save(); init();
            }),
            new RowBtn("Durasi Peek +0.5s", false, false, false, () -> {
                cfg.notchPeekMs = Math.clamp(cfg.notchPeekMs + 500, 1500, 15000);
                PyLiveConfig.save(); init();
            })
        );

        lay.sectionLabel("Animasi Bubble Request (!pyreq)");
        lay.hintLabel("Atur kecepatan & kelancaran bubble request lagu (posisi asal otomatis ikut Chat Overlay).");
        String smoothLabel = switch (Math.clamp(cfg.notchBubbleSmoothness, 1, 5)) {
            case 1 -> "Snappy";
            case 2 -> "Smooth";
            case 3 -> "Silky";
            case 4 -> "Fluid";
            case 5 -> "Ultra Silk";
            default -> "Silky";
        };
        lay.buttonRow(20, 6,
            new RowBtn("Durasi Bubble -", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchBubbleDurationMs = Math.clamp(cfg.notchBubbleDurationMs - 100, 400, 2200);
                PyLiveConfig.save(); init();
            }),
            new RowBtn(String.format(Locale.ROOT, "Durasi: %.2fs", cfg.notchBubbleDurationMs / 1000.0f), false, true, false, () -> {}),
            new RowBtn("Durasi Bubble +", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchBubbleDurationMs = Math.clamp(cfg.notchBubbleDurationMs + 100, 400, 2200);
                PyLiveConfig.save(); init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Smoothness -", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchBubbleSmoothness = Math.clamp(cfg.notchBubbleSmoothness - 1, 1, 5);
                PyLiveConfig.save(); init();
            }),
            new RowBtn("Smooth: " + smoothLabel + " (" + cfg.notchBubbleSmoothness + "/5)", false, true, false, () -> {}),
            new RowBtn("Smoothness +", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.notchBubbleSmoothness = Math.clamp(cfg.notchBubbleSmoothness + 1, 1, 5);
                PyLiveConfig.save(); init();
            })
        );
        lay.buttonRow(22, 6,
            new RowBtn("Test Bubble & Loading", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                PyLiveNotchHud.triggerChatRequestBubblePreview();
                statusBanner = "Preview bubble !pyreq + animasi searching dikirim ke Notch!";
            })
        );
        lay.hintLabel("Tip: Skala & posisi Notch bisa diatur langsung dari Layout Editor (tombol K).");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initScenePresets(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.sectionLabel("Scene & Layout Presets");
        lay.hintLabel("Ganti susunan HUD dalam 1 klik. Scene aktif: " + (cfg.activeSceneName == null ? "Live Full" : cfg.activeSceneName));

        List<ScenePresetManager.ScenePreset> scenes = ScenePresetManager.getScenes();
        for (int i = 0; i < scenes.size(); i += 2) {
            ScenePresetManager.ScenePreset s1 = scenes.get(i);
            boolean a1 = s1.name.equalsIgnoreCase(cfg.activeSceneName);
            if (i + 1 < scenes.size()) {
                ScenePresetManager.ScenePreset s2 = scenes.get(i + 1);
                boolean a2 = s2.name.equalsIgnoreCase(cfg.activeSceneName);
                lay.buttonRow(24, 6,
                    new RowBtn(s1.name + (a1 ? " • Aktif" : ""), false, a1, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                        ScenePresetManager.applyScene(s1.name);
                        statusBanner = "Scene diterapkan: " + s1.name;
                        init();
                    }),
                    new RowBtn(s2.name + (a2 ? " • Aktif" : ""), false, a2, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                        ScenePresetManager.applyScene(s2.name);
                        statusBanner = "Scene diterapkan: " + s2.name;
                        init();
                    })
                );
            } else {
                lay.buttonRow(24, 6,
                    new RowBtn(s1.name + (a1 ? " • Aktif" : ""), false, a1, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                        ScenePresetManager.applyScene(s1.name);
                        statusBanner = "Scene diterapkan: " + s1.name;
                        init();
                    })
                );
            }
        }

        lay.gap(6);
        lay.sectionLabel("Kelola Layout HUD");
        lay.buttonRow(22, 6,
            new RowBtn("Simpan Layout ke Scene Aktif", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                String target = (cfg.activeSceneName == null || cfg.activeSceneName.isBlank()) ? "Live Full" : cfg.activeSceneName;
                ScenePresetManager.saveCurrentAs(target);
                statusBanner = "Layout saat ini disimpan ke scene: " + target;
                init();
            }),
            new RowBtn("Buka HUD Layout Editor (K)", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initHomeBento(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        final int GAP = 10;
        final int PAD = 12;
        int topY = wy + PAD;
        int availH = wh - PAD * 2;
        int leftW = Math.max(132, Math.round(cw * 0.35f));
        int rightX = cx + leftW + GAP;
        int rightW = cw - leftW - GAP;
        int botRightH = 66;
        int topRightH = Math.max(96, availH - botRightH - GAP);
        int botRightY = topY + topRightH + GAP;

        // Clickable Bento Platform Cards inside Slot 2
        int cardY1 = topY + 34;
        int cardH = Math.max(30, (topRightH - 34 - PAD - GAP) / 2);
        actions.add(new GlassAction("bento:tt", rightX + PAD, cardY1, rightW - PAD * 2, cardH, "",
            false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                activeCategory = Category.CONNECTIONS;
                selectPage(Page.LIVE_CONNECT);
            }));
        actions.add(new GlassAction("bento:yt", rightX + PAD, cardY1 + cardH + GAP, rightW - PAD * 2, cardH, "",
            false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                activeCategory = Category.CONNECTIONS;
                selectPage(Page.YOUTUBE_CONNECT);
            }));

        // Compact single-row Mini Music Player controls inside Slot 3
        int covS = 44;
        int miX = rightX + PAD + covS + 10;
        int ctlY = botRightY + botRightH - 22;
        actions.add(new GlassAction("bento:play", miX, ctlY, 26, 16,
            YtDlpMusicManager.isPaused() ? PyLiveFont.ICO_PLAY : PyLiveFont.ICO_PAUSE,
            false, true, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                YtDlpMusicManager.togglePause();
                init();
            }));
        actions.add(new GlassAction("bento:skip", miX + 30, ctlY, 26, 16, PyLiveFont.ICO_SKIP,
            false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                YtDlpMusicManager.skipCurrent();
            }));
        actions.add(new GlassAction("bento:music", rightX + rightW - PAD - 60, ctlY, 60, 16, "Music ->",
            false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                activeCategory = Category.CONTENT;
                selectPage(Page.MUSIC_SEARCH);
            }));
    }

    private void initLiveConnect(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.sectionLabel("TikTok Live Connection (Pure Java Native)");
        lay.addCustom(22, rowY -> {
            tiktokField = createInput(cx, rowY, cw - 144, 21, draftTikTok, 64, true);
            actions.add(new GlassAction("tt:check", cx + cw - 138, rowY, 60, 21, "Check", false, false, false, false, true, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                saveLiveDrafts(cfg);
                statusBanner = "Checking TikTok @" + cfg.tiktokUsername + "...";
                tikTokClient.checkUsername(cfg.tiktokUsername).thenAccept(res -> {
                    statusBanner = "TikTok: " + res.status().label + " (" + res.detail() + ")";
                    if (res.status() == TikTokLiveClient.CheckStatus.NOT_FOUND || res.status() == TikTokLiveClient.CheckStatus.ERROR) {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                    }
                });
            }));

            boolean ttConn = tikTokClient.isConnected();
            boolean ttLoading = !ttConn && tikTokClient.isConnecting();
            String ttLabel = ttConn ? "Disconnect" : (ttLoading ? "Connecting..." : "Connect");
            actions.add(new GlassAction("tt:conn", cx + cw - 74, rowY, 74, 21,
                ttLabel, !ttConn && !ttLoading, ttConn || ttLoading, false, false, true, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    saveLiveDrafts(cfg);
                    if (tikTokClient.isConnected() || tikTokClient.isConnecting()) {
                        boolean wasConnecting = tikTokClient.isConnecting();
                        tikTokClient.disconnect();
                        statusBanner = wasConnecting ? "Koneksi TikTok dibatalkan" : "TikTok disconnected";
                        init();
                    } else {
                        statusBanner = "Menghubungkan TikTok @" + cfg.tiktokUsername.replace("@", "") + "...";
                        tikTokClient.connect(cfg.tiktokUsername).thenAccept(ok -> {
                            statusBanner = ok ? "TikTok Connected!" : ("Failed: " + tikTokClient.getLastError());
                            if (!ok) PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                            Minecraft.getInstance().execute(this::init);
                        });
                        init();
                    }
                }));
        });

        PyLiveConfig.TikTokBridgeMode rawMode = cfg.tiktokBridgeMode != null ? cfg.tiktokBridgeMode : PyLiveConfig.TikTokBridgeMode.AUTO;
        PyLiveConfig.TikTokBridgeMode bMode = (rawMode == PyLiveConfig.TikTokBridgeMode.NODE_JS || rawMode == PyLiveConfig.TikTokBridgeMode.PYTHON_BRIDGE)
            ? PyLiveConfig.TikTokBridgeMode.AUTO
            : rawMode;
        lay.buttonRow(20, 6,
            new RowBtn("Mode: " + bMode.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                PyLiveConfig.TikTokBridgeMode nextMode = switch (bMode) {
                    case AUTO -> PyLiveConfig.TikTokBridgeMode.DIRECT_JAVA;
                    case DIRECT_JAVA -> PyLiveConfig.TikTokBridgeMode.EULER_JAVA;
                    default -> PyLiveConfig.TikTokBridgeMode.AUTO;
                };
                cfg.tiktokBridgeMode = nextMode;
                PyLiveConfig.save();
                statusBanner = "TikTok Mode -> " + cfg.tiktokBridgeMode.label;
                init();
            }),
            new RowBtn(showAdvancedCookies ? "▲ Hide Cookie & Key" : "▼ Cookie & API Key (Anti-403)", false, showAdvancedCookies, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                showAdvancedCookies = !showAdvancedCookies;
                init();
            })
        );

        if (showAdvancedCookies) {
            lay.sectionLabel("Opsional Anti-403: EulerStream Key / Cookie Browser (sessionid + tt-target-idc)");
            lay.addCustom(20, rowY -> {
                signApiKeyField = createInput(cx, rowY, cw - 74, 19, draftSignApiKey, 160, true);
                actions.add(new GlassAction("tt:savekey", cx + cw - 70, rowY, 70, 19, "Simpan", true, false, false, false, true, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    saveLiveDrafts(cfg);
                    statusBanner = "Cookie & EulerStream API Key disimpan!";
                }));
            });
            lay.addCustom(20, rowY -> {
                int half = (cw - 8) / 2;
                sessionIdField = createInput(cx, rowY, half, 19, draftSessionId, 260, true);
                targetIdcField = createInput(cx + half + 8, rowY, half, 19, draftTargetIdc, 64, true);
            });
            lay.hintLabel("Tips: Boleh paste langsung string Cookie (sessionid=...; tt-target-idc=...) di kotak kiri.");
        }

        lay.hintLabel("Pure Java Native (Windows, Linux & Android) — otomatis Direct + EulerStream tanpa Python/Node.js.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initYouTubeConnect(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.sectionLabel("YouTube Live Chat (@Handle, Video ID, atau Live URL)");
        lay.addCustom(22, rowY -> {
            youtubeField = createInput(cx, rowY, cw - 144, 21, draftYouTube, 160, true);
            actions.add(new GlassAction("yt:check", cx + cw - 138, rowY, 60, 21, "Check", false, false, false, false, true, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                saveLiveDrafts(cfg);
                statusBanner = "Checking YouTube...";
                youTubeClient.checkTarget(cfg.youtubeTarget).thenAccept(res ->
                    statusBanner = "YouTube: " + res.status().label + " (" + res.detail() + ")"
                );
            }));

            boolean ytConn = youTubeClient.isConnected();
            boolean ytLoading = !ytConn && youTubeClient.isConnecting();
            String ytLabel = ytConn ? "Disconnect" : (ytLoading ? "Connecting..." : "Connect");
            actions.add(new GlassAction("yt:conn", cx + cw - 74, rowY, 74, 21,
                ytLabel, !ytConn && !ytLoading, ytConn || ytLoading, false, false, true, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    saveLiveDrafts(cfg);
                    if (youTubeClient.isConnected() || youTubeClient.isConnecting()) {
                        boolean wasConnecting = youTubeClient.isConnecting();
                        youTubeClient.disconnect();
                        statusBanner = wasConnecting ? "Koneksi YouTube dibatalkan" : "YouTube disconnected";
                        init();
                    } else {
                        statusBanner = "Menghubungkan YouTube...";
                        youTubeClient.connect(cfg.youtubeTarget).thenAccept(ok -> {
                            statusBanner = ok ? "YouTube Connected!" : "YouTube offline or chat disabled";
                            if (!ok) PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                            Minecraft.getInstance().execute(this::init);
                        });
                        init();
                    }
                }));
        });

        lay.hintLabel("Auto CONSENT + SOCS cookies aktif. Gunakan @handle, watch?v=ID, atau /live/ID.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayBrowser(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.sectionLabel("Web Browser Overlay (OBS Browser Source / Media Share)");
        lay.hintLabel("Engine: " + BrowserOverlayManager.getEngineStatusLabel());

        lay.addCustom(21, rowY -> {
            int nameW = Math.min(115, cw / 3);
            browserNameField = createInput(cx, rowY, nameW, 20, draftBrowserName, 40, true);
            browserUrlField = createInput(cx + nameW + 4, rowY, cw - nameW - 72, 20, draftBrowserUrl, 260, true);
            actions.add(new GlassAction("br:add", cx + cw - 64, rowY, 64, 20, "+ Add", true, false, false, false, true, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                String nm = browserNameField != null ? browserNameField.getValue().trim() : draftBrowserName;
                String u = browserUrlField != null ? browserUrlField.getValue().trim() : draftBrowserUrl;
                if (!u.isBlank()) {
                    if (nm.isBlank()) nm = "Browser " + (cfg.browserOverlays.size() + 1);
                    cfg.browserOverlays.add(new PyLiveConfig.BrowserOverlayConfig(nm, u, 24, 24));
                    PyLiveConfig.save();
                    BrowserOverlayManager.syncAll(cfg.browserOverlays);
                    draftBrowserUrl = "";
                    statusBanner = "Browser Source ditambahkan: " + nm;
                    init();
                } else {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                    statusBanner = "Masukkan URL Browser Source (SociaBuzz/Saweria/Media Share)";
                }
            }));
        });

        if (cfg.browserOverlays != null && !cfg.browserOverlays.isEmpty()) {
            lay.sectionLabel("Active Browser Sources (" + cfg.browserOverlays.size() + ")");
            for (int i = 0; i < cfg.browserOverlays.size(); i++) {
                final int idx = i;
                PyLiveConfig.BrowserOverlayConfig slot = cfg.browserOverlays.get(i);
                lay.buttonRow(20, 4,
                    new RowBtn((slot.enabled ? "[ON] " : "[OFF] ") + slot.name, false, slot.enabled, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                        slot.enabled = !slot.enabled;
                        PyLiveConfig.save();
                        BrowserOverlayManager.syncAll(cfg.browserOverlays);
                        init();
                    }),
                    new RowBtn("Reload", false, false, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                        BrowserOverlayManager.reloadSlot(slot.id);
                        statusBanner = "Reloaded " + slot.name;
                    }),
                    new RowBtn("Hapus", false, false, true, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                        BrowserOverlayManager.closeSlot(slot.id);
                        cfg.browserOverlays.remove(idx);
                        PyLiveConfig.save();
                        init();
                    })
                );
            }
        }

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void saveLiveDrafts(PyLiveConfig cfg) {
        syncDrafts();
        cfg.tiktokUsername = draftTikTok.trim();
        cfg.youtubeTarget = draftYouTube.trim();
        cfg.tiktokSignApiKey = draftSignApiKey.trim();
        cfg.tiktokSessionId = draftSessionId.trim();
        cfg.tiktokTargetIdc = draftTargetIdc.trim();
        PyLiveConfig.save();
    }

    private void initThemeSettings(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.sectionLabel("UI & Pill Theme (tidak mengubah warna tile Event Binds)");
        lay.buttonRow(20, 6,
            new RowBtn("UI Theme: " + cfg.uiTheme.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.uiTheme = cfg.uiTheme.next();
                cfg.masterGlassColorRgb = cfg.uiTheme.defaultTintRgb;
                draftHex = String.format("#%06X", cfg.masterGlassColorRgb & 0xFFFFFF);
                PyLiveConfig.save();
                statusBanner = "Theme -> " + cfg.uiTheme.label;
                init();
            }),
            new RowBtn("Pill Style: " + cfg.pillStyle.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.pillStyle = cfg.pillStyle.next();
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Reduce Animations: " + (cfg.reduceAnimations ? "ON" : "OFF"),
                cfg.reduceAnimations, !cfg.reduceAnimations, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.reduceAnimations = !cfg.reduceAnimations;
                    cfg.guiAnimation = cfg.reduceAnimations
                        ? PyLiveConfig.GuiAnimationLevel.LIGHT
                        : PyLiveConfig.GuiAnimationLevel.BALANCED;
                    PyLiveConfig.save();
                    statusBanner = cfg.reduceAnimations
                        ? "Reduce Animations: ON (transisi instan & ringan)"
                        : "Reduce Animations: OFF (animasi halus aktif)";
                    init();
                }),
            new RowBtn("Menu Blur: " + (cfg.vanillaMenuBlur ? "ON" : "OFF"),
                false, cfg.vanillaMenuBlur, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.vanillaMenuBlur = !cfg.vanillaMenuBlur;
                    PyLiveConfig.save();
                    init();
                })
        );

        lay.sectionLabel("Typography, Scale & Glass Tint");
        lay.buttonRow(20, 6,
            new RowBtn("Font: " + (cfg.customFontEnabled ? cfg.fontFamily.label : "Default"), false, cfg.customFontEnabled, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                if (!cfg.customFontEnabled) {
                    cfg.customFontEnabled = true;
                    cfg.fontFamily = PyLiveConfig.FontFamily.POPPINS;
                } else if (cfg.fontFamily == PyLiveConfig.FontFamily.OSWALD) {
                    cfg.customFontEnabled = false;
                } else {
                    cfg.fontFamily = cfg.fontFamily.next();
                }
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("UI Scale: " + cfg.uiScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.uiScale = (cfg.uiScale % 5) + 1;
                PyLiveConfig.save();
                init();
            })
        );

        lay.addCustom(20, rowY -> {
            colorHexField = createInput(cx, rowY, 86, 20, draftHex, 10, true);
            actions.add(new GlassAction("theme:tint", cx + 90, rowY, 82, 20, "Apply Tint", false, false, false, false, true, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                syncDrafts();
                String hex = draftHex.replace("#", "").trim();
                if (hex.matches("[0-9a-fA-F]{6}")) {
                    cfg.masterGlassColorRgb = Integer.parseInt(hex, 16);
                    PyLiveConfig.save();
                    statusBanner = "Glass tint updated to #" + hex.toUpperCase();
                } else {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                    statusBanner = "Invalid hex (6 digits, e.g. #151422)";
                }
            }));
            int remW = Math.max(90, cw - 176);
            actions.add(new GlassAction("theme:glassop", cx + 176, rowY, remW, 20,
                "Glass Opacity: " + Math.round(cfg.masterGlassOpacity * 100) + "%", false, true, false, false, true, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    int pct = Math.round(cfg.masterGlassOpacity * 100) + 5;
                    if (pct > 45) pct = 5;
                    cfg.masterGlassOpacity = pct / 100.0f;
                    PyLiveConfig.save();
                    statusBanner = "Glass Opacity -> " + pct + "% (5%..45%)";
                    init();
                }));
        });

        lay.sectionLabel("Blur, Icon Theme & Home Profile");
        PyLiveConfig.IconTheme icoTheme = cfg.iconTheme != null ? cfg.iconTheme : PyLiveConfig.IconTheme.LIGHT;
        lay.buttonRow(20, 6,
            new RowBtn("Blur Strength: " + Math.round(cfg.blurIntensity * 100) + "%", false, cfg.blurIntensity > 0.04f, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                int pct = Math.round(cfg.blurIntensity * 100);
                int nextPct = pct < 25 ? (pct + 5) : (pct >= 100 ? 0 : Math.min(100, pct + 10));
                cfg.blurIntensity = nextPct / 100.0f;
                PyLiveConfig.save();
                statusBanner = "Blur Strength -> " + nextPct + "%";
                init();
            }),
            new RowBtn("Icon Theme: " + icoTheme.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.iconTheme = icoTheme.next();
                PyLiveConfig.save();
                statusBanner = "Icon Theme -> " + cfg.iconTheme.label;
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Player Head: " + (cfg.showHead ? "ON" : "OFF"), false, cfg.showHead, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.showHead = !cfg.showHead;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Welcome Scale: " + Math.round(cfg.welcomeScale * 100) + "%", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                float next = cfg.welcomeScale + 0.25f;
                cfg.welcomeScale = next > 2.01f ? 0.5f : next;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Username Scale: " + Math.round(cfg.usernameScale * 100) + "%", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                float next = cfg.usernameScale + 0.25f;
                cfg.usernameScale = next > 2.01f ? 0.5f : next;
                PyLiveConfig.save();
                init();
            })
        );

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayChat(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("✦ Edit Overlay Positions", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            }),
            new RowBtn("Master Overlay: " + (cfg.masterOverlayEnabled ? "ON" : "OFF"),
                cfg.masterOverlayEnabled, false, !cfg.masterOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.masterOverlayEnabled = !cfg.masterOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                })
        );

        lay.sectionLabel("Chat Overlay Controls & Animation");
        lay.buttonRow(20, 6,
            new RowBtn("Chat Overlay: " + (cfg.feedOverlayEnabled ? "ON" : "OFF"),
                cfg.feedOverlayEnabled, false, !cfg.feedOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.feedOverlayEnabled = !cfg.feedOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("Animasi: " + cfg.feedAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.feedAnimation = cfg.feedAnimation.next();
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Durasi Tampil: " + (cfg.feedFadeSeconds <= 0f ? "Selalu Tampil" : String.format(Locale.ROOT, "%.1fs", cfg.feedFadeSeconds)), false, cfg.feedFadeSeconds <= 0f, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                if (cfg.feedFadeSeconds <= 0f) cfg.feedFadeSeconds = 5.0f;
                else if (cfg.feedFadeSeconds < 6f) cfg.feedFadeSeconds = 8.5f;
                else if (cfg.feedFadeSeconds < 10f) cfg.feedFadeSeconds = 12.0f;
                else if (cfg.feedFadeSeconds < 16f) cfg.feedFadeSeconds = 20.0f;
                else cfg.feedFadeSeconds = 0f; // Always Visible / Selalu Tampil
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Tampilkan Chat: " + (cfg.showChatEvents ? "ON" : "OFF"), false, cfg.showChatEvents, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.showChatEvents = !cfg.showChatEvents;
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Scale: " + cfg.feedOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.feedOverlayScale = (cfg.feedOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Align: " + cfg.feedAlignment.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.feedAlignment = cfg.feedAlignment.next();
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Chat Avatar: " + (cfg.chatShowAvatar ? "ON" : "OFF"), cfg.chatShowAvatar, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.chatShowAvatar = !cfg.chatShowAvatar;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Opacity: " + Math.round(cfg.chatGlassOpacity * 100f) + "%", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.chatGlassOpacity = cfg.chatGlassOpacity < 0.65f ? 0.72f : (cfg.chatGlassOpacity < 0.80f ? 0.85f : 0.58f);
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Color: " + chatColorPresetName(cfg), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cycleChatColorPreset(cfg);
                PyLiveConfig.save();
                init();
            })
        );

        lay.sectionLabel("Preview Animasi Chat Overlay (" + (cfg.chatTheme != null ? cfg.chatTheme.label : "Soft Frosted Glass") + ")");
        chatPreviewX = cx;
        chatPreviewY = lay.curY;
        chatPreviewW = cw;
        chatPreviewH = 104;
        chatPreviewClipTop = topY;
        chatPreviewClipBot = bottomY;
        lay.gap(chatPreviewH + 8);

        lay.sectionLabel("Pilih Gaya Chat Overlay (13 Opsi)");
        PyLiveConfig.ChatTheme[] allThemes = PyLiveConfig.ChatTheme.values();
        for (int i = 0; i < allThemes.length; i += 3) {
            int rem = Math.min(3, allThemes.length - i);
            RowBtn[] rowBtns = new RowBtn[rem];
            for (int j = 0; j < rem; j++) {
                PyLiveConfig.ChatTheme ct = allThemes[i + j];
                boolean isSel = (cfg.chatTheme == ct);
                rowBtns[j] = new RowBtn((isSel ? "• " : "") + ct.label, isSel, !isSel, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.chatTheme = ct;
                    PyLiveConfig.save();
                    init();
                });
            }
            lay.buttonRow(20, 5, rowBtns);
        }

        lay.sectionLabel("Chat Nickname Role Colors (klik untuk ganti)");
        lay.buttonRow(20, 6,
            new RowBtn("Moderator: #" + String.format("%06X", cfg.chatColorModeratorRgb), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.chatColorModeratorRgb = nextColorPreset(cfg.chatColorModeratorRgb);
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Follower: #" + String.format("%06X", cfg.chatColorFollowerRgb), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.chatColorFollowerRgb = nextColorPreset(cfg.chatColorFollowerRgb);
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Non-Follower: #" + String.format("%06X", cfg.chatColorNonFollowerRgb), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.chatColorNonFollowerRgb = nextColorPreset(cfg.chatColorNonFollowerRgb);
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Subscriber: #" + String.format("%06X", cfg.chatColorSubscriberRgb), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.chatColorSubscriberRgb = nextColorPreset(cfg.chatColorSubscriberRgb);
                PyLiveConfig.save();
                init();
            })
        );
        lay.hintLabel("Join, Tap-Tap, Follow/Share, Gift, Walking Text, & Lyrics punya kotak, gaya, dan preview sendiri.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayEventGift(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Event Gift Overlay: " + (cfg.eventGiftOverlayEnabled ? "ON" : "OFF"),
                cfg.eventGiftOverlayEnabled, false, !cfg.eventGiftOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.eventGiftOverlayEnabled = !cfg.eventGiftOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Preset Model, Animasi & Skala Event Gift");
        lay.buttonRow(20, 6,
            new RowBtn("Model: " + (cfg.eventGiftStyle != null ? cfg.eventGiftStyle.label : "Glass Pill"), false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                PyLiveConfig.EventGiftStyle cur = cfg.eventGiftStyle != null ? cfg.eventGiftStyle : PyLiveConfig.EventGiftStyle.GLASS_PILL;
                cfg.eventGiftStyle = cur.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Animasi: " + (cfg.eventGiftAnimation != null ? cfg.eventGiftAnimation.label : "Walking Kiri ←"), false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                PyLiveConfig.EventGiftAnimation cur = cfg.eventGiftAnimation != null ? cfg.eventGiftAnimation : PyLiveConfig.EventGiftAnimation.MARQUEE_LEFT;
                cfg.eventGiftAnimation = cur.next();
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Scale: " + cfg.eventGiftOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.eventGiftOverlayScale = (cfg.eventGiftOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Kecepatan / Interval: " + String.format(Locale.ROOT, "%.1fs", cfg.eventGiftIntervalSeconds), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.eventGiftIntervalSeconds = cfg.eventGiftIntervalSeconds < 3f ? 4.0f : (cfg.eventGiftIntervalSeconds < 5.5f ? 6.5f : (cfg.eventGiftIntervalSeconds < 8f ? 10.0f : 2.0f));
                PyLiveConfig.save();
                init();
            })
        );

        int activeGiftBinds = 0;
        if (cfg.commandRules != null) {
            for (PyLiveConfig.CommandRule r : cfg.commandRules) {
                if (r != null && r.enabled && "GIFT".equalsIgnoreCase(r.triggerType)) activeGiftBinds++;
            }
        }
        lay.buttonRow(20, 6,
            new RowBtn("Follow Global Theme: " + (cfg.eventGiftFollowGlobalTheme ? "ON" : "OFF"),
                cfg.eventGiftFollowGlobalTheme, !cfg.eventGiftFollowGlobalTheme, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.eventGiftFollowGlobalTheme = !cfg.eventGiftFollowGlobalTheme;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("Opacity: " + Math.round(cfg.eventGiftGlassOpacity * 100f) + "%", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                int pct = Math.round(cfg.eventGiftGlassOpacity * 100f) + 10;
                if (pct > 95) pct = 25;
                cfg.eventGiftGlassOpacity = pct / 100.0f;
                PyLiveConfig.save();
                init();
            })
        );
        lay.sectionLabel("Live Preview Event Gift Overlay");
        reserveOvPreview(lay, cx, cw, topY, bottomY, 68);
        lay.hintLabel("Terhubung otomatis ke " + activeGiftBinds + " Gift Event Bind aktif (menampilkan [Ikon Gift] + [Nama Interaksi]).");
        lay.hintLabel("Mode Walking Kiri/Kanan mengalirkan semua Gift Event Bind secara dinamis sesuai jumlah event yang kamu buat.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayJoin(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Join Overlay: " + (cfg.joinOverlayEnabled ? "ON" : "OFF"),
                cfg.joinOverlayEnabled, false, !cfg.joinOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.joinOverlayEnabled = !cfg.joinOverlayEnabled;
                    cfg.showJoinEvents = cfg.joinOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Animasi & Pengaturan Join Overlay");
        lay.buttonRow(20, 6,
            new RowBtn("Animasi: " + cfg.joinAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.joinAnimation = cfg.joinAnimation.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Durasi: " + String.format(Locale.ROOT, "%.1fs", cfg.joinFadeSeconds), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.joinFadeSeconds = cfg.joinFadeSeconds < 4f ? 5.0f : (cfg.joinFadeSeconds < 7f ? 8.0f : (cfg.joinFadeSeconds < 11f ? 12.0f : 3.0f));
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Collapse Join (1 Baris): " + (cfg.collapseJoinEvents ? "ON" : "OFF"), false, cfg.collapseJoinEvents, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.collapseJoinEvents = !cfg.collapseJoinEvents;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Scale: " + cfg.joinOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.joinOverlayScale = (cfg.joinOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Follow Global Theme: " + (cfg.joinFollowGlobalTheme ? "ON" : "OFF"),
                cfg.joinFollowGlobalTheme, !cfg.joinFollowGlobalTheme, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.joinFollowGlobalTheme = !cfg.joinFollowGlobalTheme;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("Style: " + (cfg.joinFollowGlobalTheme ? "Global" : cfg.joinPillStyle.label), false, !cfg.joinFollowGlobalTheme, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.joinFollowGlobalTheme = false;
                cfg.joinPillStyle = cfg.joinPillStyle.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Opacity: " + Math.round(cfg.joinGlassOpacity * 100f) + "%", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                int pct = Math.round(cfg.joinGlassOpacity * 100f) + 10;
                if (pct > 95) pct = 25;
                cfg.joinGlassOpacity = pct / 100.0f;
                PyLiveConfig.save();
                init();
            })
        );
        lay.sectionLabel("Overview & Preview Join Overlay");
        reserveOvPreview(lay, cx, cw, topY, bottomY, 64);
        lay.hintLabel("Menampilkan notifikasi viewer yang bergabung di kotak HUD terpisah.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayTap(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Tap-Tap Overlay: " + (cfg.tapOverlayEnabled ? "ON" : "OFF"),
                cfg.tapOverlayEnabled, false, !cfg.tapOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.tapOverlayEnabled = !cfg.tapOverlayEnabled;
                    cfg.showTapTapsInFeed = cfg.tapOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Animasi & Pengaturan Tap-Tap Overlay");
        lay.buttonRow(20, 6,
            new RowBtn("Animasi: " + cfg.tapAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.tapAnimation = cfg.tapAnimation.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Durasi: " + String.format(Locale.ROOT, "%.1fs", cfg.tapFadeSeconds), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.tapFadeSeconds = cfg.tapFadeSeconds < 4f ? 5.0f : (cfg.tapFadeSeconds < 7f ? 8.0f : (cfg.tapFadeSeconds < 11f ? 12.0f : 3.0f));
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Collapse Tap (1 Baris): " + (cfg.collapseTapEvents ? "ON" : "OFF"), false, cfg.collapseTapEvents, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.collapseTapEvents = !cfg.collapseTapEvents;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Scale: " + cfg.tapOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.tapOverlayScale = (cfg.tapOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Follow Global Theme: " + (cfg.tapFollowGlobalTheme ? "ON" : "OFF"),
                cfg.tapFollowGlobalTheme, !cfg.tapFollowGlobalTheme, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.tapFollowGlobalTheme = !cfg.tapFollowGlobalTheme;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("Style: " + (cfg.tapFollowGlobalTheme ? "Global" : cfg.tapPillStyle.label), false, !cfg.tapFollowGlobalTheme, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.tapFollowGlobalTheme = false;
                cfg.tapPillStyle = cfg.tapPillStyle.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Opacity: " + Math.round(cfg.tapGlassOpacity * 100f) + "%", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                int pct = Math.round(cfg.tapGlassOpacity * 100f) + 10;
                if (pct > 95) pct = 25;
                cfg.tapGlassOpacity = pct / 100.0f;
                PyLiveConfig.save();
                init();
            })
        );
        lay.sectionLabel("Overview & Preview Tap-Tap Overlay");
        reserveOvPreview(lay, cx, cw, topY, bottomY, 64);
        lay.hintLabel("Menampilkan notifikasi like / tap-tap secara terpisah dari Chat Overlay.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayFollow(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Follow Overlay: " + (cfg.followOverlayEnabled ? "ON" : "OFF"),
                cfg.followOverlayEnabled, false, !cfg.followOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.followOverlayEnabled = !cfg.followOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Animasi & Filter Follow / Share");
        lay.buttonRow(20, 6,
            new RowBtn("Animasi: " + cfg.followAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.followAnimation = cfg.followAnimation.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Durasi: " + String.format(Locale.ROOT, "%.1fs", cfg.followFadeSeconds), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.followFadeSeconds = cfg.followFadeSeconds < 5f ? 7.0f : (cfg.followFadeSeconds < 9f ? 10.0f : (cfg.followFadeSeconds < 13f ? 15.0f : 4.0f));
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Event Follow: " + (cfg.showFollowEvents ? "ON" : "OFF"), false, cfg.showFollowEvents, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.showFollowEvents = !cfg.showFollowEvents;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Event Share: " + (cfg.showShareEvents ? "ON" : "OFF"), false, cfg.showShareEvents, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.showShareEvents = !cfg.showShareEvents;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Scale: " + cfg.followOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.followOverlayScale = (cfg.followOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Follow Global Theme: " + (cfg.followFollowGlobalTheme ? "ON" : "OFF"),
                cfg.followFollowGlobalTheme, !cfg.followFollowGlobalTheme, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.followFollowGlobalTheme = !cfg.followFollowGlobalTheme;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("Style: " + (cfg.followFollowGlobalTheme ? "Global" : cfg.followPillStyle.label), false, !cfg.followFollowGlobalTheme, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.followFollowGlobalTheme = false;
                cfg.followPillStyle = cfg.followPillStyle.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Opacity: " + Math.round(cfg.followGlassOpacity * 100f) + "%", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                int pct = Math.round(cfg.followGlassOpacity * 100f) + 10;
                if (pct > 95) pct = 25;
                cfg.followGlassOpacity = pct / 100.0f;
                PyLiveConfig.save();
                init();
            })
        );
        lay.sectionLabel("Overview & Preview Follow / Share Overlay");
        reserveOvPreview(lay, cx, cw, topY, bottomY, 64);
        lay.hintLabel("Notifikasi Follow & Share tampil terpisah dengan animasi, skala, dan posisi sendiri.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private static boolean isDonationProviderConnected(PyLiveConfig cfg, boolean isSociaBuzz) {
        if (cfg.wsOverlays == null) return false;
        String needle = isSociaBuzz ? "sociabuzz" : "saweria";
        for (PyLiveConfig.WebSocketOverlayConfig ov : cfg.wsOverlays) {
            if (ov == null) continue;
            String u = ov.url == null ? "" : ov.url.toLowerCase(Locale.ROOT);
            String n = ov.name == null ? "" : ov.name.toLowerCase(Locale.ROOT);
            if ((u.contains(needle) || n.contains(needle)) && PyLiveClient.EXTERNAL_WS.isConnected(ov.id)) {
                return true;
            }
        }
        return false;
    }

    private void initOverlayDonation(int cx, int wy, int cw, int wh, PyLiveConfig cfg, boolean isSociaBuzz) {
        String provider = isSociaBuzz ? "SociaBuzz" : "Saweria";
        boolean connected = isDonationProviderConnected(cfg, isSociaBuzz);
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        // 1. Top connection banner + direct jump button to Donation & WS
        if (connected) {
            lay.sectionLabel("Status: Terhubung ke " + provider);
        } else {
            lay.sectionLabel("Belum terhubung ke " + provider + "?");
        }
        lay.buttonRow(20, 6,
            new RowBtn(connected ? ("Kelola Koneksi " + provider + " ->") : ("Hubungkan ke " + provider + " ->"),
                !connected, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    activeCategory = Category.CONNECTIONS;
                    activePage = Page.OVERLAY_WEBSOCKET;
                    pageScroll = 0;
                    init();
                }),
            new RowBtn("Edit Posisi Overlay", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );
        lay.gap(4);

        // 2. Live Preview Section
        DonationTheme activeTheme = DonationTheme.byName(isSociaBuzz ? cfg.sociabuzzTheme : cfg.saweriaTheme);
        lay.sectionLabel("Preview UI " + provider + " (" + activeTheme.label + ")");
        donationPreviewX = cx;
        donationPreviewY = lay.curY;
        donationPreviewW = cw;
        donationPreviewH = 74;
        lay.gap(78);

        // 3. 6 Glass Theme Picker Buttons (2 rows x 3 cols)
        lay.sectionLabel("Pilih Gaya UI Donasi (6 Tema Glass)");
        DonationTheme[] themes = DonationTheme.values();
        for (int i = 0; i < themes.length; i += 3) {
            List<RowBtn> row = new ArrayList<>();
            for (int j = i; j < Math.min(i + 3, themes.length); j++) {
                final DonationTheme dt = themes[j];
                boolean selected = dt == activeTheme;
                row.add(new RowBtn((selected ? "● " : "") + dt.label, selected, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    if (isSociaBuzz) cfg.sociabuzzTheme = dt.name();
                    else cfg.saweriaTheme = dt.name();
                    PyLiveConfig.save();
                    init();
                }));
            }
            lay.buttonRow(20, 6, row.toArray(new RowBtn[0]));
        }

        lay.gap(2);
        lay.buttonRow(20, 6,
            new RowBtn("WS Overlay Master: " + (cfg.wsMasterOverlayEnabled ? "ON" : "OFF"),
                cfg.wsMasterOverlayEnabled, false, false, () -> {
                    cfg.wsMasterOverlayEnabled = !cfg.wsMasterOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("Test Preview Alert", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.EVENT_GIFT);
                String targetId = (cfg.wsOverlays != null && !cfg.wsOverlays.isEmpty()) ? cfg.wsOverlays.get(0).id : "";
                StreamEventBus.publish(StreamEvent.donation(targetId, provider, "PyroFan", "Rp 25.000", "Semangat live-nya bang!", ""));
                statusBanner = "Test alert " + provider + " dikirim ke HUD!";
            })
        );
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - (bottomY - topY));
    }

    private void initOverlayDebug(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Debug [SYS] Overlay: " + (cfg.debugOverlayEnabled ? "ON" : "OFF"),
                cfg.debugOverlayEnabled, false, !cfg.debugOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.debugOverlayEnabled = !cfg.debugOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Tampilan & Test Log [SYS]");
        lay.buttonRow(20, 6,
            new RowBtn("Animasi: " + cfg.debugAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.debugAnimation = cfg.debugAnimation.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Scale: " + cfg.debugOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.debugOverlayScale = (cfg.debugOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Test Log [SYS]", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                if (!cfg.debugOverlayEnabled) {
                    cfg.debugOverlayEnabled = true;
                    PyLiveConfig.save();
                }
                StreamEventBus.publish(StreamEvent.system(StreamPlatform.TIKTOK, "Debug Overlay aktif — log koneksi & !pyreq muncul di sini"));
                init();
            })
        );
        lay.sectionLabel("Overview & Preview Debug [SYS]");
        reserveOvPreview(lay, cx, cw, topY, bottomY, 64);
        lay.hintLabel("Kolom Chat Overlay sekarang khusus chat live saja. Log [SYS] (koneksi, reconnect, pencarian !pyreq) dipisah ke Debug Overlay ini.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayWalkingText(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        if (cfg.walkingTextLines == null) cfg.walkingTextLines = PyLiveConfig.defaultWalkingTextLines();
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Walking Text: " + (cfg.walkingTextEnabled ? "ON" : "OFF"),
                cfg.walkingTextEnabled, false, !cfg.walkingTextEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    syncDrafts();
                    cfg.walkingTextEnabled = !cfg.walkingTextEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                syncDrafts();
                PyLiveConfig.save();
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Animasi & Tema Walking Text (1 Baris Dinamis)");
        lay.buttonRow(20, 6,
            new RowBtn("Animasi: " + cfg.walkingTextAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                cfg.walkingTextAnimation = cfg.walkingTextAnimation.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Interval: " + String.format(Locale.ROOT, "%.0fs", cfg.walkingTextIntervalSeconds), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                cfg.walkingTextIntervalSeconds = cfg.walkingTextIntervalSeconds < 5f ? 6f
                    : (cfg.walkingTextIntervalSeconds < 8f ? 10f : (cfg.walkingTextIntervalSeconds < 12f ? 15f : 4f));
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Scale: " + cfg.walkingTextScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                cfg.walkingTextScale = (cfg.walkingTextScale % 5) + 1;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Align: " + cfg.walkingTextAlignment.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                cfg.walkingTextAlignment = cfg.walkingTextAlignment.next();
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Gaya: " + (cfg.walkingTextFollowMainTheme ? "Ikut Tema Utama" : "Custom"),
                false, cfg.walkingTextFollowMainTheme, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    syncDrafts();
                    cfg.walkingTextFollowMainTheme = !cfg.walkingTextFollowMainTheme;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("+ Add New Line", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                syncDrafts();
                cfg.walkingTextLines.add("");
                PyLiveConfig.save();
                statusBanner = "Baris baru #" + cfg.walkingTextLines.size() + " ditambahkan!";
                init();
            })
        );

        if (!cfg.walkingTextFollowMainTheme) {
            lay.buttonRow(20, 6,
                new RowBtn("Pill: " + cfg.walkingTextCustomPillStyle.label, false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    syncDrafts();
                    cfg.walkingTextCustomPillStyle = cfg.walkingTextCustomPillStyle.next();
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("Aksen: #" + String.format("%06X", cfg.walkingTextCustomAccentRgb & 0xFFFFFF), false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    syncDrafts();
                    cfg.walkingTextCustomAccentRgb = nextColorPreset(cfg.walkingTextCustomAccentRgb);
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("Teks: #" + String.format("%06X", cfg.walkingTextCustomTextRgb & 0xFFFFFF), false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    syncDrafts();
                    cfg.walkingTextCustomTextRgb = nextColorPreset(cfg.walkingTextCustomTextRgb);
                    PyLiveConfig.save();
                    init();
                })
            );
        }

        lay.buttonRow(20, 6,
            new RowBtn("Opacity: " + Math.round(cfg.walkingTextGlassOpacity * 100f) + "%", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                int pct = Math.round(cfg.walkingTextGlassOpacity * 100f) + 10;
                if (pct > 95) pct = 25;
                cfg.walkingTextGlassOpacity = pct / 100.0f;
                PyLiveConfig.save();
                init();
            })
        );
        lay.sectionLabel("Live Preview Walking Text");
        reserveOvPreview(lay, cx, cw, topY, bottomY, 58);
        lay.sectionLabel("Daftar Baris Teks (lebar pill otomatis mengikuti panjang kata)");
        for (int i = 0; i < cfg.walkingTextLines.size(); i++) {
            final int lineIdx = i;
            String val = cfg.walkingTextLines.get(i);
            lay.addCustom(20, rowY -> {
                pageLabels.add(new PageLabel(cx, rowY + 6, "#" + (lineIdx + 1), 0xFFA4A4BA, true));
                EditBox box = createInput(cx + 22, rowY, cw - 48, 20, val == null ? "" : val, 140, true);
                box.setResponder(text -> {
                    if (lineIdx < cfg.walkingTextLines.size()) {
                        cfg.walkingTextLines.set(lineIdx, text);
                    }
                });
                walkingTextLineFields.add(box);
                walkingTextLineIndices.add(lineIdx);
                actions.add(new GlassAction("wt:del:" + lineIdx, cx + cw - 22, rowY, 22, 20, "×",
                    false, false, false, true, true, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                        syncDrafts();
                        if (lineIdx < cfg.walkingTextLines.size()) {
                            cfg.walkingTextLines.remove(lineIdx);
                            PyLiveConfig.save();
                            init();
                        }
                    }));
            });
        }

        lay.buttonRow(20, 6,
            new RowBtn("Simpan Semua Line", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                syncDrafts();
                PyLiveConfig.save();
                statusBanner = "Walking Text disimpan (" + cfg.walkingTextLines.size() + " baris)!";
            })
        );

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayGift(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Gift Overlay: " + (cfg.giftOverlayEnabled ? "ON" : "OFF"),
                cfg.giftOverlayEnabled, false, !cfg.giftOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.giftOverlayEnabled = !cfg.giftOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Gaya & Animasi Gift Overlay");
        lay.buttonRow(20, 6,
            new RowBtn("Animasi: " + cfg.giftAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.giftAnimation = cfg.giftAnimation.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Mode: " + cfg.giftDisplayMode.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.giftDisplayMode = cfg.giftDisplayMode.next();
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Combo Window: " + String.format(Locale.ROOT, "%.0fs", cfg.giftComboWindowSeconds), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.giftComboWindowSeconds = cfg.giftComboWindowSeconds < 4f ? 5f : (cfg.giftComboWindowSeconds < 7f ? 8f : 3f);
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Min Coins (Spam): " + cfg.spamTileThresholdCoins, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.spamTileThresholdCoins = cfg.spamTileThresholdCoins == 1 ? 5 : (cfg.spamTileThresholdCoins == 5 ? 10 : (cfg.spamTileThresholdCoins == 10 ? 50 : 1));
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Scale: " + cfg.giftOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.giftOverlayScale = (cfg.giftOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Align: " + cfg.giftAlignment.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.giftAlignment = cfg.giftAlignment.next();
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Gift PNG Icons: " + (cfg.giftShowPngIcons ? "ON ({icon} user Nx)" : "OFF (Text)"), false, cfg.giftShowPngIcons, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.giftShowPngIcons = !cfg.giftShowPngIcons;
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Follow Global Theme: " + (cfg.giftFollowGlobalTheme ? "ON" : "OFF"),
                cfg.giftFollowGlobalTheme, !cfg.giftFollowGlobalTheme, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.giftFollowGlobalTheme = !cfg.giftFollowGlobalTheme;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("Style: " + (cfg.giftFollowGlobalTheme ? "Global" : cfg.giftPillStyle.label), false, !cfg.giftFollowGlobalTheme, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.giftFollowGlobalTheme = false;
                cfg.giftPillStyle = cfg.giftPillStyle.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Opacity: " + Math.round(cfg.giftGlassOpacity * 100f) + "%", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                int pct = Math.round(cfg.giftGlassOpacity * 100f) + 10;
                if (pct > 95) pct = 25;
                cfg.giftGlassOpacity = pct / 100.0f;
                PyLiveConfig.save();
                init();
            })
        );
        lay.sectionLabel("Live Preview Gift Overlay");
        reserveOvPreview(lay, cx, cw, topY, bottomY, 68);
        lay.hintLabel("Donasi Saweria / SociaBuzz kini tampil di kotak WebSocket Overlay tersendiri.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initOverlayWebSocket(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        if (editingWsIndex >= 0 && editingWsIndex < cfg.wsOverlays.size()) {
            initWsOverlayEditor(cx, wy, cw, wh, cfg);
            return;
        }

        int topY = wy + 44;
        int btnW1 = 128;
        int btnW3 = 72;
        int btnW2 = cw - btnW1 - btnW3 - 10;
        actions.add(new GlassAction("ws:add", cx, topY, btnW1, 20, "+ Tambah WS Overlay", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            int idx = cfg.wsOverlays.size();
            PyLiveConfig.WebSocketOverlayConfig ov = new PyLiveConfig.WebSocketOverlayConfig(
                "WS Alert #" + (idx + 1), "", true, true, true,
                PyLiveConfig.OverlayAnimation.SPRING_POP, 280, 14 + idx * 82
            );
            cfg.wsOverlays.add(ov);
            PyLiveConfig.save();
            openWsEditor(cfg.wsOverlays.size() - 1);
        }));
        actions.add(new GlassAction("ws:master", cx + btnW1 + 5, topY, btnW2, 20,
            "WS Overlay: " + (cfg.wsMasterOverlayEnabled ? "ON" : "OFF"),
            cfg.wsMasterOverlayEnabled, false, false, !cfg.wsMasterOverlayEnabled, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.wsMasterOverlayEnabled = !cfg.wsMasterOverlayEnabled;
                PyLiveConfig.save();
                init();
            }));
        actions.add(new GlassAction("ws:layout", cx + btnW1 + btnW2 + 10, topY, btnW3, 20, "✦ Posisi",
            false, true, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            }));

        int gridTop = topY + 28;
        int tileGap = 6;
        int tileW = (cw - tileGap) / 2;
        int tileH = WS_TILE_H;
        int maxRows = Math.max(2, (wh - 94) / (tileH + tileGap));
        int totalRows = (cfg.wsOverlays.size() + 1) / 2;
        wsScroll = Math.clamp(wsScroll, 0, Math.max(0, totalRows - maxRows));

        int startIdx = wsScroll * 2;
        int endIdx = Math.min(cfg.wsOverlays.size(), startIdx + maxRows * 2);
        for (int i = startIdx; i < endIdx; i++) {
            int local = i - startIdx;
            int col = local % 2;
            int row = local / 2;
            int tx = cx + col * (tileW + tileGap);
            int ty = gridTop + row * (tileH + tileGap);
            final int ovIdx = i;
            PyLiveConfig.WebSocketOverlayConfig ov = cfg.wsOverlays.get(i);

            actions.add(new GlassAction("ws:tog:" + ov.id, tx + 6, ty + tileH - 21, 42, 16, ov.enabled ? "ON" : "OFF",
                ov.enabled, false, false, !ov.enabled, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    ov.enabled = !ov.enabled;
                    PyLiveConfig.save();
                    PyLiveClient.EXTERNAL_WS.syncAll(cfg.wsOverlays);
                    init();
                }));
            actions.add(new GlassAction("ws:edit:" + ov.id, tx + 52, ty + tileH - 21, tileW - 82, 16, "Edit",
                false, false, false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    openWsEditor(ovIdx);
                }));
            actions.add(new GlassAction("ws:del:" + ov.id, tx + tileW - 26, ty + tileH - 21, 20, 16, "×",
                false, false, false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    if (ovIdx < cfg.wsOverlays.size()) {
                        String removedId = cfg.wsOverlays.get(ovIdx).id;
                        cfg.wsOverlays.remove(ovIdx);
                        PyLiveClient.EXTERNAL_WS.disconnectOverlay(removedId);
                        PyLiveConfig.save();
                        init();
                    }
                }));
        }
    }

    private void openWsEditor(int idx) {
        PyLiveConfig.WebSocketOverlayConfig ov = PyLiveConfig.get().wsOverlays.get(idx);
        editingWsIndex = idx;
        draftWsName = ov.name;
        draftWsUrl = ov.url;
        draftWsAutoPause = ov.autoPauseMusic;
        draftWsPlayAudio = ov.playAudio;
        draftWsAnim = ov.animation != null ? ov.animation : PyLiveConfig.OverlayAnimation.SPRING_POP;
        draftWsDuration = ov.displaySeconds;
        draftWsAccent = ov.accentColorRgb;
        draftWsScale = Math.clamp(ov.scale, 1, 5);
        init();
    }

    private void initWsOverlayEditor(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int y = wy + 44;
        int half = (cw - 6) / 2;

        pageLabels.add(new PageLabel(cx, y, "Nama WebSocket Overlay (misal: Saweria / SociaBuzz)", 0xFFE5E5F2, true));
        wsNameField = createInput(cx, y + 11, cw, 19, draftWsName, 40);

        int urlY = y + 36;
        pageLabels.add(new PageLabel(cx, urlY, "WebSocket URL / Saweria Stream Key / Overlay Link", 0xFFE5E5F2, true));
        wsUrlField = createInput(cx, urlY + 11, cw, 19, draftWsUrl, 300);

        int opt1Y = urlY + 38;
        actions.add(new GlassAction("wse:anim", cx, opt1Y, half, 20, "Animasi: " + draftWsAnim.label, false, true, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
            syncDrafts();
            draftWsAnim = draftWsAnim.next();
            init();
        }));
        actions.add(new GlassAction("wse:dur", cx + half + 6, opt1Y, half, 20,
            "Durasi: " + String.format(Locale.ROOT, "%.1fs", draftWsDuration), false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                draftWsDuration = draftWsDuration < 6f ? 8.5f : (draftWsDuration < 10f ? 12.0f : 5.0f);
                init();
            }));

        int opt2Y = opt1Y + 26;
        actions.add(new GlassAction("wse:pause", cx, opt2Y, half, 20,
            "Auto-Pause Music: " + (draftWsAutoPause ? "ON" : "OFF"), false, draftWsAutoPause, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                draftWsAutoPause = !draftWsAutoPause;
                init();
            }));
        actions.add(new GlassAction("wse:audio", cx + half + 6, opt2Y, half, 20,
            "Play Audio/TTS: " + (draftWsPlayAudio ? "ON" : "OFF"), false, draftWsPlayAudio, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                draftWsPlayAudio = !draftWsPlayAudio;
                init();
            }));

        int opt3Y = opt2Y + 26;
        actions.add(new GlassAction("wse:col", cx, opt3Y, half, 20,
            "Accent: #" + String.format("%06X", draftWsAccent & 0xFFFFFF), false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                draftWsAccent = nextColorPreset(draftWsAccent);
                init();
            }));
        actions.add(new GlassAction("wse:scale", cx + half + 6, opt3Y, half, 20,
            "Scale: " + draftWsScale + "/5", false, true, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                draftWsScale = (draftWsScale % 5) + 1;
                init();
            }));

        int saveY = opt3Y + 28;
        actions.add(new GlassAction("wse:save", cx, saveY, half, 20, "Simpan & Hubungkan", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            syncDrafts();
            PyLiveConfig.WebSocketOverlayConfig ov = cfg.wsOverlays.get(editingWsIndex);
            ov.name = draftWsName.isBlank() ? ("WS Alert #" + (editingWsIndex + 1)) : draftWsName.trim();
            ov.url = draftWsUrl.trim();
            ov.autoPauseMusic = draftWsAutoPause;
            ov.playAudio = draftWsPlayAudio;
            ov.animation = draftWsAnim;
            ov.displaySeconds = draftWsDuration;
            ov.accentColorRgb = draftWsAccent;
            ov.scale = Math.clamp(draftWsScale, 1, 5);
            PyLiveConfig.save();
            PyLiveClient.EXTERNAL_WS.syncAll(cfg.wsOverlays);
            editingWsIndex = -1;
            statusBanner = "WebSocket Overlay '" + ov.name + "' disimpan!";
            init();
        }));
        actions.add(new GlassAction("wse:cancel", cx + half + 6, saveY, half, 20, "Batal", false, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            editingWsIndex = -1;
            init();
        }));

        int presetY = saveY + 26;
        actions.add(new GlassAction("wse:sb_preset", cx, presetY, cw, 20,
            "Preset: SociaBuzz Local Webhook (:21580)", false, true, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                draftWsName = "SociaBuzz";
                draftWsUrl = "webhook://21580";
                if (wsNameField != null) wsNameField.setValue(draftWsName);
                if (wsUrlField != null) wsUrlField.setValue(draftWsUrl);
                statusBanner = "Diisi: webhook://21580 -> klik Simpan & Hubungkan, lalu arahkan Webhook SociaBuzz ke port 21580.";
                init();
            }));
        pageLabels.add(new PageLabel(cx, presetY + 25,
            "Link alert1/v3 SociaBuzz (HTML) -> pakai Content > Browser Overlay. Untuk Event Binds -> Webhook :21580.",
            0xFFA8B0C8, false));
    }

    private void initOverlayMusic(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Music Overlay: " + (cfg.musicPillEnabled ? "ON" : "OFF"),
                cfg.musicPillEnabled, false, !cfg.musicPillEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.musicPillEnabled = !cfg.musicPillEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Gaya, Animasi & Skala Music Overlay");
        lay.buttonRow(20, 6,
            new RowBtn("Gaya: " + (cfg.musicPillStyle != null ? cfg.musicPillStyle.label : "Frosted Capsule"), false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.musicPillStyle = (cfg.musicPillStyle != null ? cfg.musicPillStyle : PyLiveConfig.MusicPillStyle.FROSTED_CAPSULE).next();
                PyLiveConfig.save();
                statusBanner = "Music Overlay Style -> " + cfg.musicPillStyle.label;
                init();
            }),
            new RowBtn("Animasi: " + cfg.musicAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.musicAnimation = cfg.musicAnimation.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Scale: " + cfg.musicOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.musicOverlayScale = (cfg.musicOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            })
        );

        lay.sectionLabel("Overview & Preview Music Overlay");
        reserveOvPreview(lay, cx, cw, topY, bottomY, 68);
        lay.hintLabel("Music Overlay tampil otomatis saat lagu diputar dengan cover art & visualizer 16-band.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }


    private void initOverlayLyrics(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Lyrics Overlay: " + (cfg.lyricsOverlayEnabled ? "ON" : "OFF"),
                cfg.lyricsOverlayEnabled, false, !cfg.lyricsOverlayEnabled, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.lyricsOverlayEnabled = !cfg.lyricsOverlayEnabled;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("✦ Edit Posisi Overlay", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        lay.sectionLabel("Gaya Lirik (Dango Karaoke / Cockpit / Walking Pill)");
        lay.buttonRow(20, 6,
            new RowBtn("Mode: " + cfg.lyricsDisplayStyle.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsDisplayStyle = cfg.lyricsDisplayStyle.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Animasi: " + cfg.lyricsAnimation.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsAnimation = cfg.lyricsAnimation.next();
                PyLiveConfig.save();
                init();
            })
        );

        if (cfg.lyricsDisplayStyle == PyLiveConfig.LyricsDisplayStyle.COCKPIT) {
            lay.buttonRow(20, 6,
                new RowBtn("Cockpit Side: " + (cfg.lyricsCockpitRight ? "Kanan (Right)" : "Kiri (Left)"), false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.lyricsCockpitRight = !cfg.lyricsCockpitRight;
                    PyLiveConfig.save();
                    init();
                })
            );
        }

        lay.sectionLabel("3D World Lyrics (Muncul di Terrain / Langit)");
        lay.buttonRow(20, 6,
            new RowBtn("3D Layout: " + cfg.lyricsWorldLayout.label, false, cfg.lyricsWorldLayout != PyLiveConfig.LyricsWorldLayout.UNIFIED, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWorldLayout = cfg.lyricsWorldLayout.next();
                PyLiveConfig.save();
                statusBanner = "3D Lyrics Layout -> " + cfg.lyricsWorldLayout.label;
                init();
            }),
            new RowBtn("3D Anim: " + cfg.lyricsWorldAnim.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWorldAnim = cfg.lyricsWorldAnim.next();
                PyLiveConfig.save();
                statusBanner = "3D Lyrics Anim -> " + cfg.lyricsWorldAnim.label;
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("3D Font: " + cfg.lyricsWorldFont.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWorldFont = cfg.lyricsWorldFont.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Jarak: " + String.format(java.util.Locale.ROOT, "%.1fm", cfg.lyricsWorldDistance), false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                float nextD = cfg.lyricsWorldDistance < 4.5f ? 6.5f : (cfg.lyricsWorldDistance < 7.5f ? 8.5f : (cfg.lyricsWorldDistance < 10.0f ? 11.0f : 4.0f));
                cfg.lyricsWorldDistance = nextD;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Skala 3D: " + String.format(java.util.Locale.ROOT, "%.1fx", cfg.lyricsWorldScale), false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                float nextS = cfg.lyricsWorldScale < 0.85f ? 1.0f : (cfg.lyricsWorldScale < 1.15f ? 1.3f : (cfg.lyricsWorldScale < 1.45f ? 1.6f : 0.75f));
                cfg.lyricsWorldScale = nextS;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Sebaran: " + Math.round(cfg.lyricsWorldSpread) + " deg", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                float sp = cfg.lyricsWorldSpread;
                cfg.lyricsWorldSpread = sp < 5f ? 12f : (sp < 18f ? 22f : (sp < 30f ? 35f : (sp < 44f ? 48f : 0f)));
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Hadap Pemain: " + (cfg.lyricsWorldFacePlayer ? "ON" : "OFF"), false, cfg.lyricsWorldFacePlayer, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWorldFacePlayer = !cfg.lyricsWorldFacePlayer;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Tetap di Layar: " + (cfg.lyricsWorldStayOnScreen ? "ON" : "OFF"), false, cfg.lyricsWorldStayOnScreen, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWorldStayOnScreen = !cfg.lyricsWorldStayOnScreen;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Di Atas Tanah: " + (cfg.lyricsWorldAboveGround ? "ON" : "OFF"), false, cfg.lyricsWorldAboveGround, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWorldAboveGround = !cfg.lyricsWorldAboveGround;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Jaga Jarak: " + (cfg.lyricsWorldKeepAway ? "ON" : "OFF"), false, cfg.lyricsWorldKeepAway, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWorldKeepAway = !cfg.lyricsWorldKeepAway;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Tahan Lirik: " + (cfg.lyricsWorldPrevHoldSec <= 0.01f ? "OFF" : String.format(java.util.Locale.ROOT, "%.1fs", cfg.lyricsWorldPrevHoldSec)), false, cfg.lyricsWorldPrevHoldSec > 0.01f, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                float h = cfg.lyricsWorldPrevHoldSec;
                cfg.lyricsWorldPrevHoldSec = h < 0.25f ? 0.5f : (h < 0.75f ? 1.0f : (h < 1.25f ? 1.5f : (h < 1.75f ? 2.0f : (h < 2.5f ? 3.0f : (h < 4.0f ? 5.0f : 0.0f)))));
                PyLiveConfig.save();
                statusBanner = "Tahan Lirik Sebelumnya -> " + (cfg.lyricsWorldPrevHoldSec <= 0.01f ? "OFF (Langsung Hilang)" : String.format(java.util.Locale.ROOT, "%.1f detik", cfg.lyricsWorldPrevHoldSec));
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Color: " + cfg.lyricsColorMode.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsColorMode = cfg.lyricsColorMode.next();
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Scale: " + cfg.lyricsOverlayScale + "/5", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsOverlayScale = (cfg.lyricsOverlayScale % 5) + 1;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Align: " + cfg.lyricsAlignment.label, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsAlignment = cfg.lyricsAlignment.next();
                PyLiveConfig.save();
                init();
            })
        );

        lay.sectionLabel("Dango Deep Glow & Halo");
        lay.buttonRow(20, 6,
            new RowBtn("Deep Glow: " + (cfg.lyricsGlowEnabled ? "ON" : "OFF"), false, cfg.lyricsGlowEnabled, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsGlowEnabled = !cfg.lyricsGlowEnabled;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Night Glow Only: " + (cfg.lyricsGlowNightOnly ? "ON" : "OFF"), false, cfg.lyricsGlowNightOnly, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsGlowNightOnly = !cfg.lyricsGlowNightOnly;
                PyLiveConfig.save();
                init();
            })
        );

        if (cfg.lyricsGlowEnabled) {
            lay.buttonRow(20, 6,
                new RowBtn("Glow Strength: " + String.format(java.util.Locale.ROOT, "%.2fx", cfg.lyricsGlowStrength), false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    float nextS = cfg.lyricsGlowStrength + 0.35f;
                    cfg.lyricsGlowStrength = nextS > 2.0f ? 0.30f : Math.round(nextS * 100f) / 100f;
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("Glow Radius: " + cfg.lyricsGlowRadius + "px", false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.lyricsGlowRadius = (cfg.lyricsGlowRadius % 3) + 1;
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn(cfg.lyricsCustomGlowColor ? ("Glow: #" + String.format("%06X", cfg.lyricsGlowColorRgb & 0xFFFFFF)) : "Glow: Ikut Aksen",
                    false, cfg.lyricsCustomGlowColor, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                        if (!cfg.lyricsCustomGlowColor) {
                            cfg.lyricsCustomGlowColor = true;
                        } else {
                            int curClean = cfg.lyricsGlowColorRgb & 0xFFFFFF;
                            int lastPreset = ROLE_COLOR_PRESETS[ROLE_COLOR_PRESETS.length - 1] & 0xFFFFFF;
                            if (curClean == lastPreset) {
                                cfg.lyricsCustomGlowColor = false;
                            } else {
                                cfg.lyricsGlowColorRgb = nextColorPreset(cfg.lyricsGlowColorRgb);
                            }
                        }
                        PyLiveConfig.save();
                        init();
                    })
            );
        }

        lay.sectionLabel("Dango Text Effects & Karaoke Sync");
        lay.buttonRow(20, 6,
            new RowBtn("Word-Sync: " + (cfg.lyricsWordSyncHighlight ? "ON" : "OFF"), false, cfg.lyricsWordSyncHighlight, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWordSyncHighlight = !cfg.lyricsWordSyncHighlight;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Word Pop: " + (cfg.lyricsWordPop ? "ON" : "OFF"), false, cfg.lyricsWordPop, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWordPop = !cfg.lyricsWordPop;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Text Flash: " + (cfg.lyricsTextFlash ? "ON" : "OFF"), false, cfg.lyricsTextFlash, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsTextFlash = !cfg.lyricsTextFlash;
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Wiggle: " + (cfg.lyricsWiggleMode != null ? cfg.lyricsWiggleMode.label : "OFF"), false, cfg.lyricsWiggleMode != null && cfg.lyricsWiggleMode != PyLiveConfig.LyricsWiggleMode.OFF, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                PyLiveConfig.LyricsWiggleMode cur = cfg.lyricsWiggleMode != null ? cfg.lyricsWiggleMode : PyLiveConfig.LyricsWiggleMode.OFF;
                cfg.lyricsWiggleMode = cur.next();
                cfg.lyricsWiggleEnabled = (cfg.lyricsWiggleMode != PyLiveConfig.LyricsWiggleMode.OFF);
                PyLiveConfig.save();
                statusBanner = "Wiggle Mode -> " + cfg.lyricsWiggleMode.label;
                init();
            }),
            new RowBtn("Wiggle FPS: " + cfg.lyricsWiggleFps, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsWiggleFps = cfg.lyricsWiggleFps < 8 ? 8 : (cfg.lyricsWiggleFps < 12 ? 12 : (cfg.lyricsWiggleFps < 20 ? 20 : 4));
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Offset: " + (cfg.lyricsOffsetMs >= 0 ? "+" : "") + cfg.lyricsOffsetMs + "ms", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsOffsetMs = cfg.lyricsOffsetMs < -250 ? -250 : (cfg.lyricsOffsetMs < 0 ? 0 : (cfg.lyricsOffsetMs < 250 ? 250 : (cfg.lyricsOffsetMs < 500 ? 500 : -500)));
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Tema: " + (cfg.lyricsFollowMainTheme ? "Ikut Tema Utama" : "Custom"),
                false, cfg.lyricsFollowMainTheme, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.lyricsFollowMainTheme = !cfg.lyricsFollowMainTheme;
                    PyLiveConfig.save();
                    init();
                }),
            new RowBtn("Disable Pill Box: " + (cfg.lyricsDisablePill ? "ON (Text Only)" : "OFF"), false, cfg.lyricsDisablePill, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lyricsDisablePill = !cfg.lyricsDisablePill;
                PyLiveConfig.save();
                init();
            })
        );

        if (!cfg.lyricsFollowMainTheme) {
            lay.buttonRow(20, 6,
                new RowBtn("Pill: " + cfg.lyricsCustomPillStyle.label, false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.lyricsCustomPillStyle = cfg.lyricsCustomPillStyle.next();
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("Aksen: #" + String.format("%06X", cfg.lyricsCustomAccentRgb & 0xFFFFFF), false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.lyricsCustomAccentRgb = nextColorPreset(cfg.lyricsCustomAccentRgb);
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("Teks: #" + String.format("%06X", cfg.lyricsCustomTextRgb & 0xFFFFFF), false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.lyricsCustomTextRgb = nextColorPreset(cfg.lyricsCustomTextRgb);
                    PyLiveConfig.save();
                    init();
                })
            );
        }

        lay.hintLabel("Sumber lirik: Unison (word-sync) -> LRCLIB (LRC) + cache lokal. Gaya Glow & Cockpit diadaptasi dari DangoMusic.");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initSoundSettings(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int sy = wy + 46;
        int third = (cw - 8) / 3;

        actions.add(new GlassAction("sfx:master", cx, sy, third, 20, "SFX: " + (cfg.sfxEnabled ? "ON" : "OFF"),
            cfg.sfxEnabled, false, false, !cfg.sfxEnabled, false, () -> {
                cfg.sfxEnabled = !cfg.sfxEnabled;
                PyLiveConfig.save();
                if (cfg.sfxEnabled) PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                init();
            }));
        actions.add(new GlassAction("sfx:vol", cx + third + 4, sy, third, 20, "Vol: " + Math.round(cfg.sfxVolume * 100) + "%",
            false, true, false, false, false, () -> {
                cfg.sfxVolume = cfg.sfxVolume >= 0.99f ? 0.1f : Math.min(1.0f, Math.round((cfg.sfxVolume + 0.15f) * 100f) / 100f);
                PyLiveConfig.save();
                PyLiveSoundManager.preview(PyLiveSoundManager.UI_CLICK);
                init();
            }));
        actions.add(new GlassAction("sfx:delay", cx + (third + 4) * 2, sy, cw - (third + 4) * 2, 20, "Delay: " + cfg.sfxCooldownMs + "ms",
            false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.sfxCooldownMs = cfg.sfxCooldownMs == 0 ? 150 : (cfg.sfxCooldownMs == 150 ? 300 : (cfg.sfxCooldownMs == 300 ? 500 : 0));
                PyLiveConfig.save();
                init();
            }));

        int half2 = (cw - 4) / 2;
        actions.add(new GlassAction("sfx:ui", cx, sy + 24, half2, 18, "UI Click (Paten): " + (cfg.sfxUiEnabled ? "ON" : "OFF"),
            false, cfg.sfxUiEnabled, false, false, false, () -> {
                cfg.sfxUiEnabled = !cfg.sfxUiEnabled;
                PyLiveConfig.save();
                if (cfg.sfxUiEnabled) PyLiveSoundManager.preview(PyLiveSoundManager.UI_CLICK);
                init();
            }));
        actions.add(new GlassAction("sfx:mus", cx + half2 + 4, sy + 24, cw - half2 - 4, 18,
            "Music Notif: " + (cfg.sfxMusicEnabled ? "ON" : "OFF"),
            false, cfg.sfxMusicEnabled, false, false, false, () -> {
                cfg.sfxMusicEnabled = !cfg.sfxMusicEnabled;
                PyLiveConfig.save();
                if (cfg.sfxMusicEnabled) PyLiveSoundManager.preview(PyLiveSoundManager.MUSIC_REQUEST);
                init();
            }));
        // Patented UI sound preview chips (Velvet Drop & Bubble Pop); Incoming Notif below stays customizable
        actions.add(new GlassAction("sfx:pat1", cx, sy + 46, half2, 18, "▶ UI Open / Click (Velvet Drop)",
            false, true, false, false, false, () -> PyLiveSoundManager.preview(PyLiveSoundManager.UI_OPEN)));
        actions.add(new GlassAction("sfx:pat2", cx + half2 + 4, sy + 46, cw - half2 - 4, 18, "▶ UI Close / Toggle (Bubble Pop)",
            false, true, false, false, false, () -> PyLiveSoundManager.preview(PyLiveSoundManager.UI_CLOSE)));
        int listY = sy + 70;
        int rowH = 24;
        int maxRows = Math.max(3, (wh - 124) / rowH);
        String[] labels = {"Chat", "Follow", "Join", "Share", "Gift", "Milestone"};
        soundScroll = Math.clamp(soundScroll, 0, Math.max(0, labels.length - maxRows));

        for (int i = soundScroll; i < Math.min(labels.length, soundScroll + maxRows); i++) {
            final int idx = i;
            int ry = listY + (i - soundScroll) * rowH;
            boolean enabled = switch (idx) {
                case 0 -> cfg.sfxChatEnabled;
                case 1 -> cfg.sfxFollowEnabled;
                case 2 -> cfg.sfxJoinEnabled;
                case 3 -> cfg.sfxShareEnabled;
                case 4 -> cfg.sfxGiftEnabled;
                default -> cfg.sfxMilestoneEnabled;
            };
            String soundKey = switch (idx) {
                case 0 -> cfg.sfxSoundChat;
                case 1 -> cfg.sfxSoundFollow;
                case 2 -> cfg.sfxSoundJoin;
                case 3 -> cfg.sfxSoundShare;
                case 4 -> cfg.sfxSoundGift;
                default -> cfg.sfxSoundMilestone;
            };

            actions.add(new GlassAction("sfx:en:" + idx, cx + 70, ry + 2, 38, 18, enabled ? "ON" : "OFF",
                enabled, false, false, !enabled, false, () -> {
                    switch (idx) {
                        case 0 -> cfg.sfxChatEnabled = !cfg.sfxChatEnabled;
                        case 1 -> cfg.sfxFollowEnabled = !cfg.sfxFollowEnabled;
                        case 2 -> cfg.sfxJoinEnabled = !cfg.sfxJoinEnabled;
                        case 3 -> cfg.sfxShareEnabled = !cfg.sfxShareEnabled;
                        case 4 -> cfg.sfxGiftEnabled = !cfg.sfxGiftEnabled;
                        default -> cfg.sfxMilestoneEnabled = !cfg.sfxMilestoneEnabled;
                    }
                    PyLiveConfig.save();
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    init();
                }));

            actions.add(new GlassAction("sfx:pick:" + idx, cx + 112, ry + 2, cw - 144, 18, PyLiveSoundManager.labelFor(soundKey),
                false, false, false, false, false, () -> {
                    String next = PyLiveSoundManager.nextNotifSound(soundKey);
                    switch (idx) {
                        case 0 -> cfg.sfxSoundChat = next;
                        case 1 -> cfg.sfxSoundFollow = next;
                        case 2 -> cfg.sfxSoundJoin = next;
                        case 3 -> cfg.sfxSoundShare = next;
                        case 4 -> cfg.sfxSoundGift = next;
                        default -> cfg.sfxSoundMilestone = next;
                    }
                    PyLiveConfig.save();
                    PyLiveSoundManager.preview(next);
                    statusBanner = labels[idx] + " sound -> " + PyLiveSoundManager.labelFor(next);
                    init();
                }));

            actions.add(new GlassAction("sfx:play:" + idx, cx + cw - 28, ry + 2, 26, 18, "▶",
                true, false, false, false, false, () -> {
                    PyLiveSoundManager.preview(soundKey);
                    statusBanner = "Testing: " + PyLiveSoundManager.labelFor(soundKey);
                }));
        }
    }

    private void initEventBinds(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        if (editingRuleIndex >= 0 && editingRuleIndex < cfg.commandRules.size()) {
            initRuleEditor(cx, wy, cw, wh, cfg);
            return;
        }

        int topY = wy + 44;
        boolean paused = CommandTriggerManager.isPanicPaused();
        actions.add(new GlassAction("ev:add", cx, topY, 128, 20, "+ Tambah Interaksi", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            PyLiveConfig.CommandRule r = new PyLiveConfig.CommandRule(
                "Interaksi Baru", "GIFT", "5655", "Rose", 1, true, true,
                "give @p minecraft:diamond 1",
                "{nickname} baru saja memberikan {gift_name}"
            );
            cfg.commandRules.add(r);
            PyLiveConfig.save();
            openRuleEditor(cfg.commandRules.size() - 1);
        }));

        actions.add(new GlassAction("ev:pause", cx + 134, topY, cw - 134, 20,
            paused ? "Triggers: PAUSED" : "Triggers: ACTIVE (F8)", false, !paused, false, paused, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                CommandTriggerManager.togglePanicPause();
                init();
            }));

        int gridTop = topY + 28;
        int tileGap = 6;
        int tileW = (cw - tileGap) / 2;
        int tileH = EVENT_TILE_H;
        int maxRows = Math.max(2, (wh - 94) / (tileH + tileGap));
        int totalRows = (cfg.commandRules.size() + 1) / 2;
        eventScroll = Math.clamp(eventScroll, 0, Math.max(0, totalRows - maxRows));

        int startIdx = eventScroll * 2;
        int endIdx = Math.min(cfg.commandRules.size(), startIdx + maxRows * 2);
        for (int i = startIdx; i < endIdx; i++) {
            int local = i - startIdx;
            int col = local % 2;
            int row = local / 2;
            int tx = cx + col * (tileW + tileGap);
            int ty = gridTop + row * (tileH + tileGap);
            final int ruleIdx = i;
            PyLiveConfig.CommandRule rule = cfg.commandRules.get(i);

            actions.add(new GlassAction("ev:tog:" + rule.id, tx + 6, ty + tileH - 21, 42, 16, rule.enabled ? "ON" : "OFF",
                rule.enabled, false, false, !rule.enabled, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    rule.enabled = !rule.enabled;
                    PyLiveConfig.save();
                    init();
                }));
            actions.add(new GlassAction("ev:edit:" + rule.id, tx + 52, ty + tileH - 21, tileW - 82, 16, "Edit",
                false, false, false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    openRuleEditor(ruleIdx);
                }));
            actions.add(new GlassAction("ev:del:" + rule.id, tx + tileW - 26, ty + tileH - 21, 20, 16, "×",
                false, false, false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    if (ruleIdx < cfg.commandRules.size()) {
                        cfg.commandRules.remove(ruleIdx);
                        PyLiveConfig.save();
                        init();
                    }
                }));
        }
    }

    private void openRuleEditor(int idx) {
        PyLiveConfig.CommandRule r = PyLiveConfig.get().commandRules.get(idx);
        editingRuleIndex = idx;
        giftDropdownOpen = false;
        pyroEventDropdownOpen = false;
        draftRuleTitle = r.title;
        draftRuleTrigger = r.triggerType;
        draftRuleGiftId = r.giftId;
        draftRuleGiftName = r.giftName;
        draftRuleThreshold = String.valueOf(r.threshold);
        draftRuleAllowSpam = r.allowSpam;
        draftRuleOncePerUser = r.oncePerUser;
        draftRuleCommand = r.minecraftCommand != null ? r.minecraftCommand : "";
        draftRuleActionMode = (r.actionMode == null || r.actionMode.isBlank()) ? "COMMAND" : r.actionMode;
        draftRuleTokioAction = (r.tokioAction == null || r.tokioAction.isBlank()) ? "METEOR" : r.tokioAction;
        draftRulePyroEvent = (r.pyroEvent == null || r.pyroEvent.isBlank()) ? "MLG" : r.pyroEvent;
        draftRulePopup = r.popupTitle != null ? r.popupTitle : "";
        draftGiftSearch = "";
        init();
    }

    private void initRuleEditor(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int y = wy + 44;
        int half = (cw - 6) / 2;

        int spamW = 84;
        int onceW = 84;
        int trigW = draftRuleOncePerUser
            ? Math.max(100, cw - onceW - 5)
            : Math.max(100, cw - spamW - onceW - 10);
        actions.add(new GlassAction("re:trig", cx, y, trigW, 20, "Trigger: " + triggerLabel(draftRuleTrigger), false, true, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
            syncDrafts();
            draftRuleTrigger = nextTriggerType(draftRuleTrigger);
            giftDropdownOpen = false;
            pyroEventDropdownOpen = false;
            init();
        }));
        if (!draftRuleOncePerUser) {
            actions.add(new GlassAction("re:spam", cx + trigW + 5, y, spamW, 20, "Spam: " + (draftRuleAllowSpam ? "ON" : "OFF"), false, draftRuleAllowSpam, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                draftRuleAllowSpam = !draftRuleAllowSpam;
                init();
            }));
        }
        int onceX = draftRuleOncePerUser ? (cx + trigW + 5) : (cx + trigW + spamW + 10);
        actions.add(new GlassAction("re:once", onceX, y, onceW, 20, "1x/User: " + (draftRuleOncePerUser ? "ON" : "OFF"), draftRuleOncePerUser, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
            syncDrafts();
            draftRuleOncePerUser = !draftRuleOncePerUser;
            if (draftRuleOncePerUser) {
                draftRuleAllowSpam = false;
            }
            init();
        }));

        int nextY = y + 26;
        pageLabels.add(new PageLabel(cx, nextY, "Nama Interaksi (bebas, misal: Follow Petir / Coffee Curse)", 0xFFE5E5F2, true));
        ruleTitleField = createInput(cx, nextY + 10, cw, 19, draftRuleTitle, 48);
        nextY += 34;

        if ("GIFT".equals(draftRuleTrigger)) {
            actions.add(new GlassAction("re:giftdd", cx, nextY, cw, 19,
                (giftDropdownOpen ? "▲ " : "▼ ") + "Gift: " + draftRuleGiftName + " (id: " + draftRuleGiftId + ")",
                false, giftDropdownOpen, false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    syncDrafts();
                    giftDropdownOpen = !giftDropdownOpen;
                    if (giftDropdownOpen) pyroEventDropdownOpen = false;
                    init();
                }));
            if (giftDropdownOpen) {
                giftSearchField = createInput(cx, nextY + 23, cw, 18, draftGiftSearch, 40);
                giftSearchField.setHint(Component.literal(PyLiveI18n.tr("Tulis nama gift...")));
                giftSearchField.setResponder(v -> {
                    draftGiftSearch = v;
                    giftDropdownScroll = 0;
                    ebGiftDdItems = GiftCatalog.searchAll(v, 40);
                });
                ebGiftDdItems = GiftCatalog.searchAll(draftGiftSearch, 40);
                ebGiftDdX = cx;
                ebGiftDdY = nextY + 45;
                ebGiftDdW = cw;
                ebGiftDdRowH = 22;
                ebGiftDdMaxRows = Math.max(3, Math.min(6, (wh - 180) / ebGiftDdRowH));
                giftDropdownScroll = Math.clamp(giftDropdownScroll, 0, Math.max(0, ebGiftDdItems.size() - ebGiftDdMaxRows));
                for (int i = 0; i < ebGiftDdMaxRows; i++) {
                    final int slotIdx = i;
                    int ry = ebGiftDdY + i * ebGiftDdRowH;
                    actions.add(new GlassAction("re:gslot:" + i, ebGiftDdX, ry, ebGiftDdW, ebGiftDdRowH - 2, "", false, false, false, false, false, () -> {
                        int realIdx = giftDropdownScroll + slotIdx;
                        if (realIdx >= 0 && realIdx < ebGiftDdItems.size()) {
                            GiftCatalog.GiftEntry ge = ebGiftDdItems.get(realIdx);
                            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                            draftRuleGiftId = ge.id();
                            draftRuleGiftName = ge.name();
                            giftDropdownOpen = false;
            pyroEventDropdownOpen = false;
                            init();
                        }
                    }));
                }
                return;
            }
            int idW = 96;
            int nameW = Math.max(100, cw - idW - 6);
            pageLabels.add(new PageLabel(cx, nextY + 22, "Gift ID", 0xFFAEAEB8, false));
            pageLabels.add(new PageLabel(cx + idW + 6, nextY + 22, "Nama Gift", 0xFFAEAEB8, false));
            ruleGiftIdField = createInput(cx, nextY + 32, idW, 18, draftRuleGiftId, 24);
            ruleGiftNameField = createInput(cx + idW + 6, nextY + 32, nameW, 18, draftRuleGiftName, 40);
            nextY += 56;
        } else if ("MIN_GIFT".equals(draftRuleTrigger)) {
            pageLabels.add(new PageLabel(cx, nextY, "Nominal Minimum Gift (Coins)", 0xFFAEAEB8, false));
            ruleThresholdField = createInput(cx, nextY + 10, 140, 18, draftRuleThreshold, 12);
            nextY += 34;
        } else if ("USER_TAP_MILESTONE".equals(draftRuleTrigger) || "LIVE_TAP_MILESTONE".equals(draftRuleTrigger)) {
            pageLabels.add(new PageLabel(cx, nextY, "Target Milestone Tap-Tap", 0xFFAEAEB8, false));
            ruleThresholdField = createInput(cx, nextY + 10, 120, 18, draftRuleThreshold, 12);
            nextY += 34;
        }

        if ("TOKIO".equalsIgnoreCase(draftRuleActionMode)) {
            draftRuleActionMode = "PYROEVENT";
            draftRulePyroEvent = CommandTriggerManager.mapLegacyTokioToPyroEvent(draftRuleTokioAction);
        }
        boolean isPyroEvent = "PYROEVENT".equalsIgnoreCase(draftRuleActionMode);
        boolean isPyroRandom = "PYRORANDOM".equalsIgnoreCase(draftRuleActionMode);
        String modeLabel = isPyroRandom ? "PyroRandom Event" : (isPyroEvent ? "PyroEvent" : "Command");
        actions.add(new GlassAction("re:amode", cx, nextY, isPyroRandom ? cw : half, 19,
            "Mode: " + modeLabel, false, isPyroEvent || isPyroRandom, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                syncDrafts();
                pyroEventDropdownOpen = false;
                if ("COMMAND".equalsIgnoreCase(draftRuleActionMode)) {
                    draftRuleActionMode = "PYROEVENT";
                } else if ("PYROEVENT".equalsIgnoreCase(draftRuleActionMode)) {
                    draftRuleActionMode = "PYRORANDOM";
                } else {
                    draftRuleActionMode = "COMMAND";
                }
                init();
            }));
        if (isPyroRandom) {
            pageLabels.add(new PageLabel(cx, nextY + 22, "Gacha 3x PyroEvent acak otomatis (animasi 2 dtk -> jeda 5 dtk, Singleplayer)", 0xFFFBBF24, false));
            nextY += 36;
        } else if (isPyroEvent) {
            actions.add(new GlassAction("re:pyroev", cx + half + 6, nextY, half, 19,
                (pyroEventDropdownOpen ? "▲ " : "▼ ") + "Event: " + pyroEventLabel(draftRulePyroEvent),
                false, true, false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    syncDrafts();
                    pyroEventDropdownOpen = !pyroEventDropdownOpen;
                    if (pyroEventDropdownOpen) giftDropdownOpen = false;
                    init();
                }));
            if (pyroEventDropdownOpen) {
                pyroGridX = cx;
                pyroGridY = nextY + 24;
                pyroGridW = cw;
                pyroGridBot = wy + wh - 32;
                pyroGridCols = cw >= 310 ? 5 : 4;
                pyroGridGap = 7;
                pyroGridCardW = Math.max(46, (cw - pyroGridGap * (pyroGridCols - 1)) / pyroGridCols);
                pyroGridCardH = pyroGridCardW + 16;
                int totalItems = PYRO_EVENT_KEYS.length;
                int totalRows = (totalItems + pyroGridCols - 1) / pyroGridCols;
                int visRows = Math.max(1, (pyroGridBot - pyroGridY + pyroGridGap) / (pyroGridCardH + pyroGridGap));
                pyroEventDropdownScroll = Math.clamp(pyroEventDropdownScroll, 0, Math.max(0, totalRows - visRows));
                for (int i = pyroEventDropdownScroll * pyroGridCols; i < totalItems; i++) {
                    final String evKey = PYRO_EVENT_KEYS[i];
                    int col = i % pyroGridCols;
                    int row = (i / pyroGridCols) - pyroEventDropdownScroll;
                    int hx = pyroGridX + col * (pyroGridCardW + pyroGridGap);
                    int hy = pyroGridY + row * (pyroGridCardH + pyroGridGap);
                    if (hy + pyroGridCardH > pyroGridBot) break;
                    boolean selected = evKey.equalsIgnoreCase(draftRulePyroEvent);
                    actions.add(new GlassAction("re:pyrocard:" + i, hx, hy, pyroGridCardW, pyroGridCardH, "",
                        false, selected, false, false, false, () -> {
                            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                            draftRulePyroEvent = evKey;
                            pyroEventDropdownOpen = false;
                            init();
                        }));
                }
                return;
            }
            pageLabels.add(new PageLabel(cx, nextY + 22, "Khusus Singleplayer • Klik Event untuk pilih dari grid ikon • Totem tanpa rename", 0xFFFBBF24, false));
            nextY += 36;
        } else {
            nextY += 23;
            pageLabels.add(new PageLabel(cx, nextY, "Command Link (otomatis dieksekusi, tanpa /)", 0xFFE5E5F2, true));
            ruleCommandField = createInput(cx, nextY + 10, cw, 19, draftRuleCommand, 220);
            nextY += 34;
        }

        pageLabels.add(new PageLabel(cx, nextY, "Teks Notif ({nickname}, {gift_name}, {total_taps})", 0xFFE5E5F2, true));
        rulePopupField = createInput(cx, nextY + 10, cw, 19, draftRulePopup, 160);
        nextY += 35;

        actions.add(new GlassAction("re:save", cx, nextY, half, 20, "Simpan Interaksi", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            syncDrafts();
            PyLiveConfig.CommandRule r = (editingRuleIndex >= 0 && editingRuleIndex < cfg.commandRules.size())
                ? cfg.commandRules.get(editingRuleIndex)
                : new PyLiveConfig.CommandRule();
            r.title = draftRuleTitle.isBlank() ? triggerLabel(draftRuleTrigger) : draftRuleTitle.trim();
            r.triggerType = draftRuleTrigger;
            r.oncePerUser = draftRuleOncePerUser;
            r.allowSpam = !draftRuleOncePerUser && draftRuleAllowSpam;
            if ("MIN_GIFT".equals(draftRuleTrigger)) {
                r.giftId = "ANY";
                r.giftName = "Minimum Gift";
            } else {
                r.giftId = draftRuleGiftId.isBlank() ? "ANY" : draftRuleGiftId.trim();
                r.giftName = draftRuleGiftName.isBlank() ? "Gift" : draftRuleGiftName.trim();
            }
            try { r.threshold = Math.max(1, Integer.parseInt(draftRuleThreshold.trim())); } catch (Exception ignored) { r.threshold = 1; }
            r.actionMode = "PYRORANDOM".equalsIgnoreCase(draftRuleActionMode)
                ? "PYRORANDOM"
                : ("PYROEVENT".equalsIgnoreCase(draftRuleActionMode)
                    ? "PYROEVENT"
                    : ("TOKIO".equalsIgnoreCase(draftRuleActionMode) ? "TOKIO" : "COMMAND"));
            r.tokioAction = (draftRuleTokioAction == null || draftRuleTokioAction.isBlank()) ? "METEOR" : draftRuleTokioAction;
            r.pyroEvent = (draftRulePyroEvent == null || draftRulePyroEvent.isBlank()) ? "MLG" : draftRulePyroEvent;
            r.minecraftCommand = draftRuleCommand.trim();
            r.popupTitle = draftRulePopup.trim();
            if (editingRuleIndex < 0 || editingRuleIndex >= cfg.commandRules.size()) {
                cfg.commandRules.add(r);
            }
            PyLiveConfig.save();
            editingRuleIndex = -1;
            statusBanner = "Interaksi '" + r.title + "' disimpan!";
            init();
        }));
        actions.add(new GlassAction("re:cancel", cx + half + 6, nextY, half, 20, "Batal", false, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            editingRuleIndex = -1;
            giftDropdownOpen = false;
            pyroEventDropdownOpen = false;
            init();
        }));
    }

    private static final int[][] CHAT_GLASS_PRESETS = {
        {0x161826, 0xB8A8FF}, // Lavender Frost
        {0x202228, 0xCBD5E1}, // Liquid Gray
        {0x2A2D36, 0xF1F5F9}, // Frosted Pearl
        {0x0E1D2A, 0x5CE1E6}, // Cyber Cyan
        {0x241422, 0xFF8EC7}, // Rose Quartz
        {0x10221C, 0x4ADE80}, // Emerald Mist
        {0x1C1712, 0xFFD166}, // Obsidian Gold
        {0x182230, 0xDDEEFF}  // Arctic Ice
    };
    private static final String[] CHAT_GLASS_NAMES = {
        "Lavender Frost", "Liquid Gray", "Frosted Pearl", "Cyber Cyan", "Rose Quartz", "Emerald Mist", "Obsidian Gold", "Arctic Ice"
    };

    private void reserveOvPreview(RowLayout lay, int cx, int cw, int topY, int bottomY, int h) {
        ovPreviewX = cx;
        ovPreviewY = lay.curY;
        ovPreviewW = cw;
        ovPreviewH = h;
        ovPreviewClipTop = topY;
        ovPreviewClipBot = bottomY;
        lay.gap(h + 6);
    }

    //? if >=26.2 {
    private void renderOverlayOverviewBox(GuiGraphicsExtractor g, PyLiveConfig cfg) {
    //?} else {
    /*private void renderOverlayOverviewBox(GuiGraphics g, PyLiveConfig cfg) {*/
    //?}
        if (ovPreviewW <= 40 || ovPreviewH <= 28) return;
        if (ovPreviewY + ovPreviewH <= ovPreviewClipTop || ovPreviewY >= ovPreviewClipBot) return;
        int py = Math.max(ovPreviewClipTop, ovPreviewY);
        int pb = Math.min(ovPreviewClipBot, ovPreviewY + ovPreviewH);
        int visH = pb - py;
        if (visH < 28) return;

        GlassThemeRenderer.drawInnerSurface(g, ovPreviewX, py, ovPreviewW, visH, 10, 0x42141824, 0x38FFFFFF);
        PyLiveConfig.UiTheme theme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        int accent = theme.accentRgb & 0xFFFFFF;
        int border = theme.borderAccentRgb & 0xFFFFFF;
        int cardX = ovPreviewX + 12;
        int cardY = py + 10;
        int cardW = Math.min(ovPreviewW - 24, 240);
        int cardH = Math.min(visH - 20, 44);

        PyLiveConfig.PillStyle globalPill = cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
        switch (activePage) {
            case OVERLAY_GIFT -> {
                PyLiveConfig.PillStyle ps = cfg.giftFollowGlobalTheme ? globalPill : cfg.giftPillStyle;
                int rad = Math.min(12, ps.maxRadius);
                int fillA = Math.clamp(Math.round(cfg.giftGlassOpacity * 210f), 40, 230);
                GlassThemeRenderer.drawInnerSurface(g, cardX, cardY, cardW, cardH, rad, (fillA << 24) | accent, (0xAA << 24) | border);
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_GIFT, cardX + 10, cardY + 11, 0xFFFDE047);
                PyLiveFont.draw(g, font, "Pyrooblastt kirim Rose x5", cardX + 26, cardY + 10, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, cfg.giftDisplayMode.label + " • " + ps.label + " • " + Math.round(cfg.giftGlassOpacity * 100f) + "%",
                    cardX + 26, cardY + 24, 0xFFE2E6F5, false, false);
            }
            case OVERLAY_EVENT_GIFT -> {
                int fillA = Math.clamp(Math.round(cfg.eventGiftGlassOpacity * 210f), 40, 230);
                int rad = (cfg.eventGiftStyle == PyLiveConfig.EventGiftStyle.NEON_STRIP || cfg.eventGiftStyle == PyLiveConfig.EventGiftStyle.DARK_CARD) ? 6 : 11;
                int egTint = cfg.eventGiftFollowGlobalTheme ? accent : 0x1E2235;
                GlassThemeRenderer.drawInnerSurface(g, cardX, cardY, cardW, cardH, rad, (fillA << 24) | egTint, (0xAA << 24) | border);
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_GIFT, cardX + 10, cardY + 11, 0xFFFB923C);
                PyLiveFont.draw(g, font, "[Rose] Spawn TNT • [TikTok] Heal", cardX + 26, cardY + 10, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, (cfg.eventGiftStyle != null ? cfg.eventGiftStyle.label : "Glass Pill") + " • "
                    + (cfg.eventGiftFollowGlobalTheme ? "Global" : "Custom") + " • " + Math.round(cfg.eventGiftGlassOpacity * 100f) + "%",
                    cardX + 26, cardY + 24, 0xFFE2E6F5, false, false);
            }
            case OVERLAY_WALKING_TEXT -> {
                PyLiveConfig.PillStyle ps = cfg.walkingTextFollowMainTheme ? globalPill : cfg.walkingTextCustomPillStyle;
                int wtAcc = cfg.walkingTextFollowMainTheme ? accent : (cfg.walkingTextCustomAccentRgb & 0xFFFFFF);
                int wtTxt = cfg.walkingTextFollowMainTheme ? 0xFFFFFFFF : ((0xFF << 24) | (cfg.walkingTextCustomTextRgb & 0xFFFFFF));
                int rad = Math.min(12, ps.maxRadius);
                int fillA = Math.clamp(Math.round(cfg.walkingTextGlassOpacity * 210f), 40, 230);
                String sample = (cfg.walkingTextLines != null && !cfg.walkingTextLines.isEmpty() && !cfg.walkingTextLines.get(0).isBlank())
                    ? cfg.walkingTextLines.get(0) : "Selamat datang di Live Pyrooblastt!";
                GlassThemeRenderer.drawInnerSurface(g, cardX, cardY, Math.min(ovPreviewW - 24, 280), Math.min(cardH, 36), rad,
                    (fillA << 24) | wtAcc, (0xAA << 24) | border);
                PyLiveFont.draw(g, font, PyLiveFont.clip(font, sample, Math.min(ovPreviewW - 44, 260), true),
                    cardX + 10, cardY + 13, wtTxt, false, true);
            }
            case OVERLAY_JOIN -> {
                PyLiveConfig.PillStyle ps = cfg.joinFollowGlobalTheme ? globalPill : cfg.joinPillStyle;
                int rad = Math.min(12, ps.maxRadius);
                int fillA = Math.clamp(Math.round(cfg.joinGlassOpacity * 200f), 40, 225);
                GlassThemeRenderer.drawInnerSurface(g, cardX, cardY, cardW, cardH, rad, (fillA << 24) | accent, (0x96 << 24) | border);
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_USER, cardX + 10, cardY + 11, 0xFF7DD3FC);
                PyLiveFont.draw(g, font, "Pyrooblastt bergabung", cardX + 26, cardY + 11, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, ps.label + " • " + cfg.joinAnimation.label + " • " + Math.round(cfg.joinGlassOpacity * 100f) + "%",
                    cardX + 26, cardY + 24, 0xFFD0D0E4, false, false);
            }
            case OVERLAY_TAP -> {
                PyLiveConfig.PillStyle ps = cfg.tapFollowGlobalTheme ? globalPill : cfg.tapPillStyle;
                int rad = Math.min(12, ps.maxRadius);
                int fillA = Math.clamp(Math.round(cfg.tapGlassOpacity * 200f), 40, 225);
                GlassThemeRenderer.drawInnerSurface(g, cardX, cardY, cardW, cardH, rad, (fillA << 24) | accent, (0x96 << 24) | border);
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_HEART, cardX + 10, cardY + 11, 0xFFF472B6);
                PyLiveFont.draw(g, font, "Viewer +25 tap-tap!", cardX + 26, cardY + 11, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, ps.label + " • " + cfg.tapAnimation.label + " • " + Math.round(cfg.tapGlassOpacity * 100f) + "%",
                    cardX + 26, cardY + 24, 0xFFD0D0E4, false, false);
            }
            case OVERLAY_FOLLOW -> {
                PyLiveConfig.PillStyle ps = cfg.followFollowGlobalTheme ? globalPill : cfg.followPillStyle;
                int rad = Math.min(12, ps.maxRadius);
                int fillA = Math.clamp(Math.round(cfg.followGlassOpacity * 200f), 40, 225);
                GlassThemeRenderer.drawInnerSurface(g, cardX, cardY, cardW, cardH, rad, (fillA << 24) | accent, (0x96 << 24) | border);
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_SHARE, cardX + 10, cardY + 11, 0xFF4ADE80);
                PyLiveFont.draw(g, font, "Pyrooblastt mengikutimu", cardX + 26, cardY + 11, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, ps.label + " • " + cfg.followAnimation.label + " • " + Math.round(cfg.followGlassOpacity * 100f) + "%",
                    cardX + 26, cardY + 24, 0xFFD0D0E4, false, false);
            }
            case OVERLAY_DEBUG -> {
                GlassThemeRenderer.drawInnerSurface(g, cardX, cardY, cardW, cardH, 10, 0x60101824, 0x6038BDF8);
                PyLiveFont.draw(g, font, "[SYS] TikTok Live Connected", cardX + 10, cardY + 10, 0xFF7DD3FC, false, true);
                PyLiveFont.draw(g, font, "Animasi: " + cfg.debugAnimation.label + " • Scale " + cfg.debugOverlayScale + "/5",
                    cardX + 10, cardY + 23, 0xFFB8C4D8, false, false);
            }
            default -> {}
        }
    }

    private static String chatColorPresetName(PyLiveConfig cfg) {
        for (int i = 0; i < CHAT_GLASS_PRESETS.length; i++) {
            if ((cfg.chatGlassBgRgb & 0xFFFFFF) == CHAT_GLASS_PRESETS[i][0]
                && (cfg.chatGlassBorderRgb & 0xFFFFFF) == CHAT_GLASS_PRESETS[i][1]) {
                return CHAT_GLASS_NAMES[i];
            }
        }
        return "Custom";
    }

    private static void cycleChatColorPreset(PyLiveConfig cfg) {
        int next = 0;
        for (int i = 0; i < CHAT_GLASS_PRESETS.length; i++) {
            if ((cfg.chatGlassBgRgb & 0xFFFFFF) == CHAT_GLASS_PRESETS[i][0]
                && (cfg.chatGlassBorderRgb & 0xFFFFFF) == CHAT_GLASS_PRESETS[i][1]) {
                next = (i + 1) % CHAT_GLASS_PRESETS.length;
                break;
            }
        }
        cfg.chatGlassBgRgb = CHAT_GLASS_PRESETS[next][0];
        cfg.chatGlassBorderRgb = CHAT_GLASS_PRESETS[next][1];
    }

    private void initMusicSearch(int cx, int wy, int cw, int wh) {
        PyLiveConfig cfg = PyLiveConfig.get();
        int my = wy + 46;
        int autoBtnW = 74;
        int searchBtnW = 50;
        int playBtnW = 46;
        int inputW = Math.max(80, cw - (searchBtnW + playBtnW + autoBtnW + 12));
        musicSearchField = createInput(cx, my, inputW, 22, draftMusicQuery, 160);

        int bx = cx + inputW + 4;
        actions.add(new GlassAction("ms:search", bx, my, searchBtnW, 22, searchingMusic ? "..." : "Search", false, true, false, false, false, this::triggerMusicSearch));

        bx += searchBtnW + 4;
        actions.add(new GlassAction("ms:play", bx, my, playBtnW, 22, "Play", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.MUSIC_REQUEST);
            syncDrafts();
            if (draftMusicQuery.isBlank()) return;
            statusBanner = "Memutar: " + draftMusicQuery;
            YtDlpMusicManager.playNowAsync(draftMusicQuery, "Streamer");
        }));

        bx += playBtnW + 4;
        actions.add(new GlassAction("ms:autoplay", bx, my, autoBtnW, 22, "Auto: " + (cfg.musicAutoplay ? "ON" : "OFF"), cfg.musicAutoplay, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
            cfg.musicAutoplay = !cfg.musicAutoplay;
            PyLiveConfig.save();
            statusBanner = "Music Autoplay: " + (cfg.musicAutoplay ? "ON (otomatis lanjut lagu sejenis)" : "OFF");
            init();
        }));

        int listY = my + 30;
        int rowH = 30;
        int maxRows = Math.max(3, (wh - 102) / rowH);
        List<YtDlpMusicManager.SearchResult> results = searchResults;
        for (int i = 0; i < Math.min(results.size(), maxRows); i++) {
            YtDlpMusicManager.SearchResult sr = results.get(i);
            int ry = listY + i * rowH;
            actions.add(new GlassAction("ms:rplay:" + i, cx + cw - 92, ry + 5, 42, 18, "Play", true, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.MUSIC_REQUEST);
                statusBanner = "Memutar: " + sr.title();
                YtDlpMusicManager.playNowAsync(sr.videoUrl(), "Streamer");
            }));
            actions.add(new GlassAction("ms:rq:" + i, cx + cw - 46, ry + 5, 46, 18, "+Queue", false, false, false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                statusBanner = "Ditambahkan ke antrean: " + sr.title();
                YtDlpMusicManager.enqueueAsync(sr.videoUrl(), "Streamer");
            }));
        }
        if (results.isEmpty() && cfg.musicHistory != null && !cfg.musicHistory.isEmpty()) {
            int histY = listY + 18;
            int histBot = wy + wh - 28;
            int cols = 5;
            int gap = 8;
            int cardW = (cw - gap * (cols - 1)) / cols;
            int imgH = cardW; // 1:1 Dango-style square album cover (auto object-fit: cover cropped)
            int cardH = imgH + 18;
            int totalItems = Math.min(25, cfg.musicHistory.size());
            int totalRows = (totalItems + cols - 1) / cols;
            int visRows = Math.max(1, (histBot - histY + gap) / (cardH + gap));
            musicHistoryScroll = Math.clamp(musicHistoryScroll, 0, Math.max(0, totalRows - visRows));
            for (int i = musicHistoryScroll * cols; i < totalItems; i++) {
                PyLiveConfig.PlaylistTrack ht = cfg.musicHistory.get(i);
                int col = i % cols;
                int row = (i / cols) - musicHistoryScroll;
                int hx = cx + col * (cardW + gap);
                int hy = histY + row * (cardH + gap);
                if (hy + cardH > histBot) break;
                actions.add(new GlassAction("ms:hist:" + i, hx, hy, cardW, cardH, "", false, false, false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.MUSIC_REQUEST);
                    statusBanner = "Memutar dari History: " + ht.title;
                    String target = (ht.videoUrl != null && !ht.videoUrl.isBlank()) ? ht.videoUrl : ht.title;
                    YtDlpMusicManager.playNowAsync(target, "Streamer");
                }));
            }
        }
    }

    private void initMusicQueue(int cx, int wy, int cw, int wh) {
        int qy = wy + 46;
        actions.add(new GlassAction("mq:skip", cx, qy, 96, 20, "Skip Active", true, false, false, false, false, () -> {
            YtDlpMusicManager.skipCurrent();
            init();
        }));
        actions.add(new GlassAction("mq:clear", cx + 102, qy, 96, 20, "Clear Queue", false, false, false, true, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            YtDlpMusicManager.clearQueue();
            statusBanner = "Antrean musik dikosongkan";
            init();
        }));

        List<YtDlpMusicManager.Track> queue = YtDlpMusicManager.getQueueSnapshot();
        int rowH = 22;
        int listY = qy + 38;
        int maxRows = Math.max(3, (wh - 110) / rowH);
        queueScroll = Math.clamp(queueScroll, 0, Math.max(0, queue.size() - maxRows));
        for (int i = queueScroll; i < Math.min(queue.size(), queueScroll + maxRows); i++) {
            final int idx = i;
            int ry = listY + (i - queueScroll) * rowH;
            actions.add(new GlassAction("mq:rm:" + i, cx + cw - 24, ry + 2, 22, 16, "×", false, false, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                YtDlpMusicManager.removeFromQueue(idx);
                init();
            }));
        }
    }

    private void initMusicPlaylists(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int topY = wy + 46;
        playlistNameField = createInput(cx, topY, cw - 110, 20, draftPlaylistName, 48);
        actions.add(new GlassAction("pl:add", cx + cw - 104, topY, 104, 20, "+ Buat Playlist", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            syncDrafts();
            String nm = draftPlaylistName.trim();
            if (nm.isEmpty()) nm = "Playlist " + (cfg.playlists.size() + 1);
            cfg.playlists.add(new PyLiveConfig.MusicPlaylist(nm));
            selectedPlaylistIdx = cfg.playlists.size() - 1;
            draftPlaylistName = "";
            PyLiveConfig.save();
            statusBanner = "Playlist '" + nm + "' dibuat!";
            init();
        }));

        if (cfg.playlists.isEmpty()) return;
        selectedPlaylistIdx = Math.clamp(selectedPlaylistIdx, 0, cfg.playlists.size() - 1);
        PyLiveConfig.MusicPlaylist activePl = cfg.playlists.get(selectedPlaylistIdx);

        int listW = 134;
        int listY = topY + 28;
        for (int i = 0; i < Math.min(cfg.playlists.size(), 6); i++) {
            final int idx = i;
            PyLiveConfig.MusicPlaylist pl = cfg.playlists.get(i);
            int ry = listY + i * 22;
            actions.add(new GlassAction("pl:sel:" + i, cx, ry, listW - 22, 19, pl.name + " (" + pl.tracks.size() + ")",
                false, idx == selectedPlaylistIdx, false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    selectedPlaylistIdx = idx;
                    init();
                }));
            if (cfg.playlists.size() > 1) {
                actions.add(new GlassAction("pl:del:" + i, cx + listW - 20, ry, 20, 19, "×", false, false, false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    cfg.playlists.remove(idx);
                    selectedPlaylistIdx = Math.max(0, selectedPlaylistIdx - 1);
                    PyLiveConfig.save();
                    init();
                }));
            }
        }

        int rx = cx + listW + 8;
        int rw = cw - listW - 8;
        int halfR = (rw - 4) / 2;
        actions.add(new GlassAction("pl:play", rx, listY, halfR, 20, PyLiveFont.ICO_PLAY + " Play Playlist", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            YtDlpMusicManager.enqueuePlaylist(activePl);
            statusBanner = "Memutar playlist: " + activePl.name;
        }));
        actions.add(new GlassAction("pl:savecur", rx + halfR + 4, listY, halfR, 20, "+ Lagu Aktif", false, true, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            YtDlpMusicManager.Track cur = YtDlpMusicManager.getCurrentTrack();
            if (cur == null) {
                statusBanner = "Belum ada lagu aktif untuk disimpan";
                return;
            }
            activePl.tracks.add(new PyLiveConfig.PlaylistTrack(cur.title(), cur.author(), cur.pageUrl(), cur.durationSec(), cur.thumbnailUrl()));
            PyLiveConfig.save();
            statusBanner = "Disimpan ke " + activePl.name + ": " + cur.title();
            init();
        }));

        for (int i = 0; i < Math.min(activePl.tracks.size(), 5); i++) {
            final int tidx = i;
            int ry = listY + 26 + i * 20;
            actions.add(new GlassAction("pl:trm:" + i, rx + rw - 20, ry + 1, 20, 16, "×", false, false, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                activePl.tracks.remove(tidx);
                PyLiveConfig.save();
                init();
            }));
        }
    }

    private void initMusicSettings(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int subY = wy + 44;
        int tabW = (cw - 6) / 2;
        actions.add(new GlassAction("ms:tab0", cx, subY, tabW, 20, "Audio Engine & FX", false, musicSettingsSubTab == 0, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            musicSettingsSubTab = 0;
            pageScroll = 0;
            init();
        }));
        actions.add(new GlassAction("ms:tab1", cx + tabW + 6, subY, tabW, 20, "Commands & Permissions", false, musicSettingsSubTab == 1, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            musicSettingsSubTab = 1;
            pageScroll = 0;
            init();
        }));

        int topY = subY + 26;
        int bottomY = wy + wh - 34;

        if (musicSettingsSubTab == 1) {
            // Sub-tab 2: Commands & Permissions (full width, clean separation from DSP engine)
            radialCardX = radialCardY = radialCardW = radialCardH = 0;
            audioSliders.setBounds(0, 0, 0, 0);
            RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

            lay.sectionLabel("Music System & Chat Commands");
            lay.buttonRow(20, 6,
                new RowBtn("Music System: " + (cfg.musicEnabled ? "ON" : "OFF"),
                    cfg.musicEnabled, false, !cfg.musicEnabled, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                        cfg.musicEnabled = !cfg.musicEnabled;
                        PyLiveConfig.save();
                        init();
                    }),
                new RowBtn("In-Game !pyreq: " + (cfg.ingameChatCommands ? "ON" : "OFF"),
                    false, cfg.ingameChatCommands, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                        cfg.ingameChatCommands = !cfg.ingameChatCommands;
                        PyLiveConfig.save();
                        init();
                    })
            );

            lay.sectionLabel("Permissions Role (!pyreq / !pyskip / !pause)");
            lay.buttonRow(20, 6,
                new RowBtn("!pyreq: " + cfg.reqPermission.label, false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.reqPermission = cfg.reqPermission.next();
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("!pyskip: " + cfg.skipPermission.label, false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.skipPermission = cfg.skipPermission.next();
                    PyLiveConfig.save();
                    init();
                })
            );
            lay.buttonRow(20, 6,
                new RowBtn("!pause / !unpause: " + cfg.pausePermission.label, false, true, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.pausePermission = cfg.pausePermission.next();
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("Vote Skip Req: " + cfg.voteSkipRequired + " orang", false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.voteSkipRequired = cfg.voteSkipRequired >= 5 ? 1 : cfg.voteSkipRequired + 1;
                    PyLiveConfig.save();
                    init();
                })
            );

            lay.sectionLabel("Batas Antrean, Durasi & Playback Rules");
            lay.buttonRow(20, 6,
                new RowBtn("Max Durasi: " + (cfg.maxSongDurationSeconds / 60) + " Menit", false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.maxSongDurationSeconds = cfg.maxSongDurationSeconds == 600 ? 300 : (cfg.maxSongDurationSeconds == 300 ? 180 : 600);
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("Cooldown Req: " + cfg.reqCooldownSeconds + "s", false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.reqCooldownSeconds = cfg.reqCooldownSeconds == 0 ? 15 : (cfg.reqCooldownSeconds == 15 ? 30 : (cfg.reqCooldownSeconds == 30 ? 60 : 0));
                    PyLiveConfig.save();
                    init();
                })
            );
            String repStr = cfg.musicRepeatMode == 1 ? "Repeat 1" : (cfg.musicRepeatMode == 2 ? "Repeat All" : "OFF");
            lay.buttonRow(20, 6,
                new RowBtn("Max Queue: " + cfg.maxQueueSize + " lagu", false, false, false, () -> {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    cfg.maxQueueSize = cfg.maxQueueSize >= 50 ? 10 : cfg.maxQueueSize + 10;
                    PyLiveConfig.save();
                    init();
                }),
                new RowBtn("Repeat Mode: " + repStr, cfg.musicRepeatMode > 0, false, false, () -> {
                    YtDlpMusicManager.toggleRepeat();
                    init();
                })
            );
            lay.hintLabel("Command chat live: !pyreq <judul/link>, !pyskip, !pause, !unpause.");

            lay.gap(4);
            lay.sectionLabel("Fast-Track Musik (Prioritas Gift)");
            lay.buttonRow(20, 6,
                new RowBtn("Fast-Track Gift: " + (cfg.musicFastTrackEnabled ? "ON" : "OFF"),
                    cfg.musicFastTrackEnabled, false, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                        syncDrafts();
                        cfg.musicFastTrackEnabled = !cfg.musicFastTrackEnabled;
                        if (!cfg.musicFastTrackEnabled && musicGiftDropdownMode == 1) {
                            musicGiftDropdownMode = 0;
                        }
                        PyLiveConfig.save();
                        init();
                    }),
                new RowBtn("Direct Play: " + (cfg.musicFastTrackDirectPlay ? "ON" : "OFF"),
                    false, cfg.musicFastTrackDirectPlay, false, () -> {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                        syncDrafts();
                        cfg.musicFastTrackDirectPlay = !cfg.musicFastTrackDirectPlay;
                        if (!cfg.musicFastTrackDirectPlay && musicGiftDropdownMode == 2) {
                            musicGiftDropdownMode = 0;
                        }
                        PyLiveConfig.save();
                        init();
                    })
            );

            String ftGiftName = (cfg.musicFastTrackGiftName == null || cfg.musicFastTrackGiftName.isBlank()) ? "Rose" : cfg.musicFastTrackGiftName;
            String ftGiftId = (cfg.musicFastTrackGiftId == null || cfg.musicFastTrackGiftId.isBlank()) ? "5655" : cfg.musicFastTrackGiftId;
            String dpGiftName = (cfg.musicDirectPlayGiftName == null || cfg.musicDirectPlayGiftName.isBlank()) ? "Heart Me" : cfg.musicDirectPlayGiftName;
            String dpGiftId = (cfg.musicDirectPlayGiftId == null || cfg.musicDirectPlayGiftId.isBlank()) ? "7934" : cfg.musicDirectPlayGiftId;

            String ftBtnLabel = cfg.musicFastTrackEnabled
                ? ((musicGiftDropdownMode == 1 ? "▲ " : "▼ ") + "Fast-Track: " + ftGiftName + " (" + ftGiftId + ")")
                : ("▼ Fast-Track: " + ftGiftName + " (OFF)");
            String dpBtnLabel = cfg.musicFastTrackDirectPlay
                ? ((musicGiftDropdownMode == 2 ? "▲ " : "▼ ") + "Direct Play: " + dpGiftName + " (" + dpGiftId + ")")
                : ("▼ Direct Play: " + dpGiftName + " (OFF)");

            lay.buttonRow(20, 6,
                new RowBtn(ftBtnLabel, false, cfg.musicFastTrackEnabled && musicGiftDropdownMode == 1, false, () -> {
                    if (!cfg.musicFastTrackEnabled) {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                        statusBanner = PyLiveI18n.tr("Aktifkan Fast-Track untuk memilih gift");
                        return;
                    }
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    syncDrafts();
                    musicGiftDropdownMode = (musicGiftDropdownMode == 1) ? 0 : 1;
                    musicFastTrackDropdownScroll = 0;
                    if (musicGiftDropdownMode != 0) {
                        pageScroll = 9999; // auto-clamped cleanly below
                    }
                    init();
                }),
                new RowBtn(dpBtnLabel, false, cfg.musicFastTrackDirectPlay && musicGiftDropdownMode == 2, false, () -> {
                    if (!cfg.musicFastTrackDirectPlay) {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_ERROR);
                        statusBanner = PyLiveI18n.tr("Aktifkan Direct Play untuk memilih gift");
                        return;
                    }
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    syncDrafts();
                    musicGiftDropdownMode = (musicGiftDropdownMode == 2) ? 0 : 2;
                    musicFastTrackDropdownScroll = 0;
                    if (musicGiftDropdownMode != 0) {
                        pageScroll = 9999; // auto-clamped cleanly below
                    }
                    init();
                })
            );

            boolean ddActive = (musicGiftDropdownMode == 1 && cfg.musicFastTrackEnabled)
                || (musicGiftDropdownMode == 2 && cfg.musicFastTrackDirectPlay);
            mtGiftDdX = mtGiftDdY = mtGiftDdW = 0;
            if (ddActive) {
                final int activeMode = musicGiftDropdownMode;
                mtGiftDdItems = GiftCatalog.searchAll(draftMusicFastTrackSearch, 40);
                mtGiftDdRowH = 22;
                mtGiftDdMaxRows = 5;
                musicFastTrackDropdownScroll = Math.clamp(musicFastTrackDropdownScroll, 0, Math.max(0, mtGiftDdItems.size() - mtGiftDdMaxRows));

                lay.addCustom(18, sy -> {
                    musicFastTrackSearchField = createInput(cx, sy, cw, 18, draftMusicFastTrackSearch, 40, false);
                    musicFastTrackSearchField.setHint(Component.literal(PyLiveI18n.tr("Tulis nama gift...")));
                    musicFastTrackSearchField.setResponder(v -> {
                        draftMusicFastTrackSearch = v;
                        musicFastTrackDropdownScroll = 0;
                        mtGiftDdItems = GiftCatalog.searchAll(v, 40);
                    });
                });

                int ddStartY = lay.curY;
                mtGiftDdX = cx;
                mtGiftDdY = ddStartY;
                mtGiftDdW = cw;
                for (int i = 0; i < mtGiftDdMaxRows; i++) {
                    final int slotIdx = i;
                    int ry = ddStartY + i * mtGiftDdRowH;
                    if (lay.visible(ry, mtGiftDdRowH - 2)) {
                        actions.add(new GlassAction("ms:ftslot:" + i, mtGiftDdX, ry, mtGiftDdW, mtGiftDdRowH - 2, "", false, false, false, false, false, () -> {
                            int realIdx = musicFastTrackDropdownScroll + slotIdx;
                            if (realIdx >= 0 && realIdx < mtGiftDdItems.size()) {
                                GiftCatalog.GiftEntry ge = mtGiftDdItems.get(realIdx);
                                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                                if (activeMode == 2) {
                                    cfg.musicDirectPlayGiftId = ge.id();
                                    cfg.musicDirectPlayGiftName = ge.name();
                                } else {
                                    cfg.musicFastTrackGiftId = ge.id();
                                    cfg.musicFastTrackGiftName = ge.name();
                                }
                                PyLiveConfig.save();
                                musicGiftDropdownMode = 0;
                                init();
                            }
                        }));
                    }
                }
                lay.curY += mtGiftDdMaxRows * mtGiftDdRowH + 4;
            } else {
                lay.hintLabel("Gift terpilih -> lagu request masuk langsung ke Next Music (urutan #1).");
                lay.hintLabel("Gift terpilih -> langsung putar lagu, lalu lagu sebelumnya & antrean lanjut setelahnya.");
            }

            int viewH = bottomY - topY;
            maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
            int clampedScroll = Math.clamp(pageScroll, 0, maxPageScroll);
            if (clampedScroll != pageScroll && !musicScrollClampPass) {
                pageScroll = clampedScroll;
                musicScrollClampPass = true;
                try {
                    init();
                } finally {
                    musicScrollClampPass = false;
                }
                return;
            }
            pageScroll = clampedScroll;
            return;
        }

        // Sub-tab 1: Audio Engine, Equalizer & DSP Effects
        int radialW = Math.clamp(cw / 3 + 10, 118, 152);
        int leftW = Math.max(156, cw - radialW - 10);
        radialCardX = cx + leftW + 8;
        radialCardY = topY;
        radialCardW = cw - leftW - 8;
        radialCardH = Math.min(bottomY - topY, 180);
        audioSliders.setBounds(radialCardX, radialCardY, radialCardW, radialCardH);
        RowLayout lay = new RowLayout(cx, topY, leftW, bottomY, pageScroll);

        lay.buttonRow(20, 6,
            new RowBtn("Player Mode: NewPipe Pure-Java (Lazy)", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                cfg.musicPlaybackMode = PyLiveConfig.MusicPlaybackMode.NEWPIPE;
                cfg.autoDownloadYtDlp = false;
                PyLiveConfig.save();
                statusBanner = "Lazy NewPipe Pure-Java aktif (YouTube + SoundCloud, zero setup).";
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Normalize Audio: " + (cfg.normalizeAudio ? "ON" : "OFF"), false, cfg.normalizeAudio, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.normalizeAudio = !cfg.normalizeAudio;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Music Volume: " + cfg.audioVolumePct + "%", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.audioVolumePct = cfg.audioVolumePct >= 100 ? 0 : Math.min(100, cfg.audioVolumePct + 10);
                cfg.musicVolume = cfg.audioVolumePct / 100.0f;
                PyLiveConfig.save();
                init();
            })
        );

        lay.sectionLabel("Audio DSP Environment Effects");
        lay.buttonRow(20, 6,
            new RowBtn("Underwater Muffle: " + (cfg.underwaterAudioMuffle ? "ON" : "OFF"), false, cfg.underwaterAudioMuffle, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.underwaterAudioMuffle = !cfg.underwaterAudioMuffle;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Sleep Fade In/Out: " + (cfg.sleepAudioFade ? "ON" : "OFF"), false, cfg.sleepAudioFade, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.sleepAudioFade = !cfg.sleepAudioFade;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Menu Muffle: " + (cfg.menuAudioMuffle ? "ON" : "OFF"), false, cfg.menuAudioMuffle, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.menuAudioMuffle = !cfg.menuAudioMuffle;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Cave Reverb: " + (cfg.caveAudioReverb ? "ON" : "OFF"), false, cfg.caveAudioReverb, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.caveAudioReverb = !cfg.caveAudioReverb;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Lava/Snow Muffle: " + (cfg.lavaPowderSnowAudioMuffle ? "ON" : "OFF"), false, cfg.lavaPowderSnowAudioMuffle, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lavaPowderSnowAudioMuffle = !cfg.lavaPowderSnowAudioMuffle;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Low HP Muffle: " + (cfg.lowHealthAudioEffect ? "ON" : "OFF"), false, cfg.lowHealthAudioEffect, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.lowHealthAudioEffect = !cfg.lowHealthAudioEffect;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Damage Duck: " + (cfg.damageAudioDuck ? "ON" : "OFF"), false, cfg.damageAudioDuck, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.damageAudioDuck = !cfg.damageAudioDuck;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Potion Effects: " + (cfg.potionAudioEffects ? "ON" : "OFF"), false, cfg.potionAudioEffects, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.potionAudioEffects = !cfg.potionAudioEffects;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Rain/Thunder FX: " + (cfg.weatherAudioEffect ? "ON" : "OFF"), false, cfg.weatherAudioEffect, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.weatherAudioEffect = !cfg.weatherAudioEffect;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Dimension Reverb: " + (cfg.dimensionAudioReverb ? "ON" : "OFF"), false, cfg.dimensionAudioReverb, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.dimensionAudioReverb = !cfg.dimensionAudioReverb;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Death Audio FX: " + (cfg.deathAudioEffect ? "ON" : "OFF"), false, cfg.deathAudioEffect, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.deathAudioEffect = !cfg.deathAudioEffect;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Elytra/Sky Reverb: " + (cfg.elytraAltitudeAudioReverb ? "ON" : "OFF"), false, cfg.elytraAltitudeAudioReverb, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.elytraAltitudeAudioReverb = !cfg.elytraAltitudeAudioReverb;
                PyLiveConfig.save();
                init();
            })
        );

        lay.buttonRow(20, 6,
            new RowBtn("Spin Cover: " + (cfg.spinMusicCoverArt ? "ON" : "OFF"), false, cfg.spinMusicCoverArt, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.spinMusicCoverArt = !cfg.spinMusicCoverArt;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("8D Speed: " + String.format(Locale.ROOT, "%.2fHz", cfg.audio8dSpeed), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.audio8dSpeed = cfg.audio8dSpeed < 0.18f ? 0.22f : (cfg.audio8dSpeed < 0.35f ? 0.40f : 0.12f);
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("8D Pan (L<->R): " + (cfg.audio8dPanning ? "ON" : "OFF"), false, cfg.audio8dPanning, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.audio8dPanning = !cfg.audio8dPanning;
                PyLiveConfig.save();
                init();
            })
        );

        lay.sectionLabel("Voice Ducking (Auto-Mic / Hold Hotkey ` / Off)");
        PyLiveConfig.VoiceDuckMode vdMode = cfg.voiceDuckMode != null ? cfg.voiceDuckMode : PyLiveConfig.VoiceDuckMode.OFF;
        lay.buttonRow(20, 6,
            new RowBtn("Voice Duck: " + vdMode.label, false, vdMode != PyLiveConfig.VoiceDuckMode.OFF, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                cfg.voiceDuckMode = vdMode.next();
                PyLiveConfig.save();
                statusBanner = "Voice Ducking -> " + cfg.voiceDuckMode.label;
                init();
            }),
            new RowBtn("Duck Vol: " + Math.round(cfg.voiceDuckVolume * 100) + "%", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                int pct = Math.round(cfg.voiceDuckVolume * 100) + 10;
                cfg.voiceDuckVolume = (pct > 80 ? 10 : pct) / 100.0f;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Mic Thresh: " + Math.round(cfg.voiceDuckThresholdDb) + " dB", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                float next = cfg.voiceDuckThresholdDb + 5f;
                cfg.voiceDuckThresholdDb = next > -10f ? -60f : next;
                PyLiveConfig.save();
                init();
            }),
            new RowBtn("Hold Time: " + cfg.voiceDuckHoldMs + "ms", false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                int next = cfg.voiceDuckHoldMs + 200;
                cfg.voiceDuckHoldMs = next > 2000 ? 200 : next;
                PyLiveConfig.save();
                init();
            })
        );
        lay.buttonRow(20, 6,
            new RowBtn("Mic: " + PyLiveFont.clip(font, cfg.voiceDuckMicDevice, cw - 36), false, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                List<String> devs = VoiceDuckingManager.listMicDevices();
                int idx = Math.max(0, devs.indexOf(cfg.voiceDuckMicDevice));
                cfg.voiceDuckMicDevice = devs.get((idx + 1) % devs.size());
                PyLiveConfig.save();
                init();
            })
        );
        lay.hintLabel("Voice Status: " + VoiceDuckingManager.getStatusText()
            + " | Level: " + Math.round(VoiceDuckingManager.getCurrentDbfs()) + " dBFS");

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private void initBlacklists(int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
        int half = (cw - 8) / 2;
        int topY = wy + 60;

        blacklistSongField = createInput(cx, topY, half - 46, 20, draftBlacklistSong, 80);
        actions.add(new GlassAction("bl:sadd", cx + half - 42, topY, 42, 20, "+Add", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            syncDrafts();
            String v = draftBlacklistSong.trim();
            if (!v.isEmpty() && !cfg.blacklistedSongs.contains(v)) {
                cfg.blacklistedSongs.add(v);
                draftBlacklistSong = "";
                PyLiveConfig.save();
                statusBanner = "Lagu diblokir: " + v;
                init();
            }
        }));
        for (int i = 0; i < Math.min(cfg.blacklistedSongs.size(), 6); i++) {
            final int idx = i;
            int ry = topY + 26 + i * 20;
            actions.add(new GlassAction("bl:srm:" + i, cx + half - 22, ry + 1, 20, 16, "×", false, false, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                cfg.blacklistedSongs.remove(idx);
                PyLiveConfig.save();
                init();
            }));
        }

        int rx = cx + half + 8;
        blacklistWordField = createInput(rx, topY, half - 46, 20, draftBlacklistWord, 60);
        actions.add(new GlassAction("bl:wadd", rx + half - 42, topY, 42, 20, "+Add", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            syncDrafts();
            String v = draftBlacklistWord.trim();
            if (!v.isEmpty() && !cfg.blacklistedWords.contains(v)) {
                cfg.blacklistedWords.add(v);
                draftBlacklistWord = "";
                PyLiveConfig.save();
                statusBanner = "Kata diblokir: " + v;
                init();
            }
        }));
        for (int i = 0; i < Math.min(cfg.blacklistedWords.size(), 6); i++) {
            final int idx = i;
            int ry = topY + 26 + i * 20;
            actions.add(new GlassAction("bl:wrm:" + i, rx + half - 22, ry + 1, 20, 16, "×", false, false, false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                cfg.blacklistedWords.remove(idx);
                PyLiveConfig.save();
                init();
            }));
        }
    }

    private void initCredits(int cx, int wy, int cw, int wh) {
        int cardY = wy + 46;
        int btnY = cardY + 104;
        int gap = 6;
        int btnW = (cw - 24 - gap * 3) / 4;
        actions.add(new GlassAction("cr:tt", cx + 12, btnY, btnW, 20, "TikTok", false, true, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            openBrowser("https://www.tiktok.com/@pyrooblastt");
        }));
        actions.add(new GlassAction("cr:yt", cx + 12 + (btnW + gap), btnY, btnW, 20, "YouTube", false, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            openBrowser("https://www.youtube.com/@Pyrooblastt");
        }));
        actions.add(new GlassAction("cr:dc", cx + 12 + (btnW + gap) * 2, btnY, btnW, 20, "Discord", false, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            openBrowser("https://discord.com/invite/6QVuzrruaM");
        }));
        actions.add(new GlassAction("cr:sp", cx + 12 + (btnW + gap) * 3, btnY, btnW, 20, "Support", true, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            openBrowser("https://sociabuzz.com/pyroblast/tribe");
        }));

        actions.add(new GlassAction("cr:sync", cx + cw - 68, cardY + 12, 56, 18, PyLiveFont.ICO_REFRESH + " Sync", false, false, false, false, false, () -> {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            TikTokProfileFetcher.refreshAsync(true);
            statusBanner = "Menyinkronkan profil & PP TikTok @pyrooblastt...";
        }));
    }

    private void initTutorial(int cx, int wy, int cw, int wh) {
        int topY = wy + 44;
        int bottomY = wy + wh - 34;
        RowLayout lay = new RowLayout(cx, topY, cw, bottomY, pageScroll);

        lay.sectionLabel("1. Setup Cepat (Windows, Linux & Android Pojav/Zalith)");
        lay.hintLabel("• TikTok Live: Buka Live Menu -> TikTok Live, masukkan @username lalu klik Connect (Pure Java, tanpa Python/Node).");
        lay.hintLabel("• Anti-403 / Chat Macet: Buka 'Cookie & API Key' di TikTok Live, tempel sessionid + tt-target-idc atau EulerStream Key.");
        lay.hintLabel("• YouTube Live Chat: Buka YouTube Live, masukkan @handle / watch?v=ID / URL live, klik Connect.");
        lay.hintLabel("• Android (Pojav/Zalith): Semua fitur inti berjalan Pure-Java (OpenAL/JavaSound & TikTokLiveJava) dalam 1 JAR.");
        lay.gap(4);

        lay.sectionLabel("2. Daftar Lengkap Fitur PyLive Mod");
        lay.hintLabel("• Home (Bento): Ringkasan status live, musik aktif, kontrol cepat, dan statistik sesi.");
        lay.hintLabel("• Live Menu -> TikTok & YouTube Live: Koneksi real-time Chat, Gift, Join, Like, Share, Follow + auto-reconnect.");
        lay.hintLabel("• Theme: Kustomisasi tema Liquid Glass, warna role chat, gaya pill, opacity, blur, dan tema ikon.");
        lay.hintLabel("• Sound & Notif: Atur SFX klik & ringtone notifikasi per-event (Crystal Ding, Soft Pulse, Breeze Chime, Coin Spark, dll).");
        lay.hintLabel("• Event Binds: Mapping aksi otomatis (Chat/Gift/Join/Follow/Share/Like) -> Command MC, Spawn Mob, Sound, & Filter Kata.");
        lay.hintLabel("• Overlay (12 Modul): Chat, Join, Tap-Tap, Follow, Debug, Gift, Event Gift, Walking Text, WebSocket, Browser, Music, Lyrics.");
        lay.hintLabel("• Layout Editor: Klik 'Edit Posisi Overlay' untuk geser/resize bebas semua widget HUD langsung di layar.");
        lay.hintLabel("• Lyrics Overlay (Dango Style): Pill, Karaoke, 3D Floating, Cockpit Side + Deep Glow, Rainbow/Aurora, Wiggle, Word Pop.");
        lay.hintLabel("• Music Player: Search & Play YouTube/Audius, Queue, Playlists, Autoplay, Audio Settings (Voice Ducking), & Blacklists.");
        lay.hintLabel("• Command Chat Musik: !pyreq <judul/url>, !pyskip, !pause, !unpause, !lyrics, dan !pymusictest (diagnosa audio).");
        lay.gap(4);

        lay.sectionLabel("3. Masalah Umum & Cara Mengatasinya (Troubleshooting)");
        lay.hintLabel("• TikTok Join masuk tapi Chat/Komentar hilang atau error 403:");
        lay.hintLabel("  -> Isi Cookie browser (sessionid=...; tt-target-idc=...) atau EulerStream API Key, lalu Connect ulang.");
        lay.hintLabel("• Lagu YouTube lambat mulai atau muncul '403 Forbidden':");
        lay.hintLabel("  -> Gunakan Player Mode 'Auto (Smart)' atau 'Native Java' di Audio Settings agar langsung pakai InnerTube Pure-Java.");
        lay.hintLabel("• Lagu tidak bunyi / putus di tengah jalan:");
        lay.hintLabel("  -> Ketik !pymusictest di chat MC untuk cek OpenAL, resolver lagu, dan stream; mod otomatis reopen audio jika device reset.");
        lay.hintLabel("• Voice Ducking (auto kecilkan lagu saat bicara) tidak jalan di Android:");
        lay.hintLabel("  -> Di Android fitur mic dinonaktifkan otomatis agar tidak bentrok dengan launcher; gunakan di PC (Auto Mic / Hold Hotkey).");
        lay.hintLabel("• Overlay tidak terlihat di layar:");
        lay.hintLabel("  -> Pastikan toggle Overlay = ON di tab masing-masing, lalu cek posisi via 'Edit Posisi Overlay'.");
        lay.gap(4);

        lay.sectionLabel("4. Daftar Keybinds PyLive (Shortcut Keyboard)");
        lay.hintLabel("• [ J ]  Buka / Tutup PyLive Dashboard (kembali ke halaman terakhir).");
        lay.hintLabel("• [ Tab ]  Dynamic Island Media Drawer (atur musik, repeat, favorite, history).");
        lay.hintLabel("• [ O ]  Toggle Tampilkan / Sembunyikan semua Overlay HUD.");
        lay.hintLabel("• [ ] ]  Skip lagu yang sedang diputar ke antrean berikutnya.");
        lay.hintLabel("• [ F8 ]  Panic Pause (jeda semua musik & antrean event seketika).");
        lay.hintLabel("• [ K ]  Buka Layout Editor untuk geser & resize posisi Overlay HUD.");
        lay.hintLabel("• [ ` ]  Hold Voice Ducking (kecilkan musik otomatis saat kamu bicara).");
        lay.gap(6);

        lay.buttonRow(20, 6,
            new RowBtn("Test Audio & Stream (!pymusictest)", true, false, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                YtDlpMusicManager.handleLocalChat("!pymusictest");
                statusBanner = "Menjalankan diagnosa audio !pymusictest...";
            }),
            new RowBtn("Buka Edit Posisi Overlay", false, true, false, () -> {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveLayoutEditorScreen(this));
            })
        );

        int viewH = bottomY - topY;
        maxPageScroll = Math.max(0, lay.totalContentHeight(pageScroll) - viewH);
        pageScroll = Math.clamp(pageScroll, 0, maxPageScroll);
    }

    private static void openBrowser(String url) {
        Thread t = new Thread(() -> {
            try {
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                ProcessBuilder pb;
                if (os.contains("win")) {
                    pb = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url);
                } else if (os.contains("mac")) {
                    pb = new ProcessBuilder("open", url);
                } else {
                    pb = new ProcessBuilder("xdg-open", url);
                }
                pb.start();
            } catch (Exception ignored) {}
        }, "PyLive-OpenBrowser");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (activePage == Page.MUSIC_SETTINGS && audioSliders.contains(mouseX, mouseY)) {
            if (audioSliders.mouseScrolled(mouseX, mouseY, verticalAmount, isShiftDown())) {
                return true;
            }
        }
        int dir = verticalAmount > 0 ? -1 : 1;
        int wx = winX();
        boolean overSidebar = activePage != Page.HOME_BENTO && mouseX >= wx && mouseX < wx + 148;
        if (overSidebar) {
            if (maxSidebarScroll > 0) {
                int nextSide = Math.clamp(sidebarScroll + dir * 22, 0, maxSidebarScroll);
                if (nextSide != sidebarScroll) {
                    sidebarScroll = nextSide;
                    init();
                }
            }
            return true; // Isolate sidebar scroll so right pane never scrolls together
        }
        if (activePage == Page.MUSIC_SETTINGS && musicSettingsSubTab == 1 && musicGiftDropdownMode != 0
            && mtGiftDdW > 0 && mouseX >= mtGiftDdX && mouseX <= mtGiftDdX + mtGiftDdW
            && mouseY >= mtGiftDdY && mouseY <= mtGiftDdY + mtGiftDdMaxRows * mtGiftDdRowH) {
            musicFastTrackDropdownScroll = Math.clamp(musicFastTrackDropdownScroll + dir, 0, Math.max(0, mtGiftDdItems.size() - mtGiftDdMaxRows));
            init();
            return true;
        }
        if (maxPageScroll > 0) {
            int next = Math.clamp(pageScroll + dir * 22, 0, maxPageScroll);
            if (next != pageScroll) {
                pageScroll = next;
                init();
                return true;
            }
        }
        if (activePage == Page.EVENT_BINDS) {
            if (giftDropdownOpen) {
                giftDropdownScroll = Math.max(0, giftDropdownScroll + dir);
                init();
                return true;
            } else if (pyroEventDropdownOpen) {
                pyroEventDropdownScroll = Math.max(0, pyroEventDropdownScroll + dir);
                init();
                return true;
            } else if (editingRuleIndex < 0) {
                eventScroll = Math.max(0, eventScroll + dir);
                init();
                return true;
            }
        } else if (activePage == Page.OVERLAY_WEBSOCKET && editingWsIndex < 0) {
            wsScroll = Math.max(0, wsScroll + dir);
            init();
            return true;
        } else if (activePage == Page.MUSIC_QUEUE) {
            queueScroll = Math.max(0, queueScroll + dir);
            init();
            return true;
        } else if (activePage == Page.SOUND_SETTINGS) {
            soundScroll = Math.max(0, soundScroll + dir);
            init();
            return true;
        } else if (activePage == Page.MUSIC_SEARCH && searchResults.isEmpty()) {
            musicHistoryScroll = Math.max(0, musicHistoryScroll + dir);
            init();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    private boolean hitResizeHandle(double mx, double my) {
        return resizeHandleX > 0
            && mx >= resizeHandleX - 2 && mx <= resizeHandleX + RESIZE_HANDLE_SIZE + 2
            && my >= resizeHandleY - 2 && my <= resizeHandleY + RESIZE_HANDLE_SIZE + 2;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        double mx = click.x();
        double my = click.y();
        // Right-click or double-click on bottom-right corner handle resets GUI scale to 100%
        if (hitResizeHandle(mx, my) && (click.button() == InputConstants.MOUSE_BUTTON_RIGHT || (click.button() == InputConstants.MOUSE_BUTTON_LEFT && doubled))) {
            PyLiveConfig cfg = PyLiveConfig.get();
            cfg.dashboardScale = 1.0f;
            resizeRippleProg = 0f;
            PyLiveConfig.save();
            PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
            init();
            return true;
        }
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (hitResizeHandle(mx, my)) {
                resizingWindow = true;
                resizeRippleProg = 0f;
                resizeStartX = mx;
                resizeStartY = my;
                resizeStartScale = PyLiveConfig.get().dashboardScale;
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                return true;
            }
            if (activePage == Page.MUSIC_SETTINGS && audioSliders.mouseClicked(mx, my)) {
                init();
                return true;
            }

            if (mx >= volBarX - 4 && mx <= volBarX + volBarW + 4 && my >= volBarY && my <= volBarY + 14) {
                float ratio = Math.clamp((float) ((mx - volBarX) / volBarW), 0f, 1f);
                PyLiveConfig.get().musicVolume = ratio;
                PyLiveConfig.save();
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                return true;
            }

            for (FieldWrapper fw : fieldWrappers) {
                if (fw.hit(mx, my)) {
                    setFocused(fw.box());
                    fw.box().setFocused(true);
                    super.mouseClicked(click, doubled);
                    return true;
                }
            }

            for (GlassAction act : actions) {
                if (act.hit(mx, my)) {
                    pressStates.put(act.animKey(), 1.0f);
                    act.onClick().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (resizingWindow && click.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            double dx = click.x() - resizeStartX;
            double dy = click.y() - resizeStartY;
            // Diagonal drag outward enlarges, inward shrinks proportionally without breaking layout
            float deltaScale = (float) ((dx * 0.65 + dy * 0.95) / 360.0);
            PyLiveConfig cfg = PyLiveConfig.get();
            float nextScale = Math.clamp(Math.round((resizeStartScale + deltaScale) * 100f) / 100f, 0.72f, 1.25f);
            if (Math.abs(nextScale - cfg.dashboardScale) >= 0.005f) {
                cfg.dashboardScale = nextScale;
                int nw = winW();
                int nh = winH();
                if (Math.abs(nw - lastResizedW) >= 2 || Math.abs(nh - lastResizedH) >= 2) {
                    init();
                }
            }
            return true;
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (resizingWindow) {
            resizingWindow = false;
            PyLiveConfig.save();
            init();
            return true;
        }
        return super.mouseReleased(click);
    }

    @Override
    //? if >=26.2 {
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
    //?} else {
    /*public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {*/
    //?}
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveConfig.GuiAnimationLevel animLvl = cfg.guiAnimation != null ? cfg.guiAnimation : PyLiveConfig.GuiAnimationLevel.BALANCED;
        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;

        long nowNanos = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0.001f, (nowNanos - lastFrameNanos) / 1_000_000_000f));
        lastFrameNanos = nowNanos;

        openProgress = Math.min(1f, openProgress + dt * animLvl.speedMul);
        pageTransition = Math.min(1f, pageTransition + dt * (animLvl.speedMul * 1.15f));

        float alpha = UiAnim.easeOutCubic(openProgress);
        float openEase = animLvl.springOvershoot ? UiAnim.easeOutBack(openProgress) : UiAnim.easeOutCubic(openProgress);
        float zoomScale = 0.92f + 0.08f * openEase;
        int baseW = winW(), baseH = winH();
        int ww = Math.round(baseW * zoomScale);
        int wh = Math.round(baseH * zoomScale);
        int bounceY = Math.round((1f - openEase) * 10f * animLvl.slideScale);
        int pageSlideY = Math.round((1f - UiAnim.easeOutCubic(pageTransition)) * 8f * animLvl.slideScale);

        int wx = winX() + (baseW - ww) / 2;
        int wy = winY() + (baseH - wh) / 2 + bounceY;
        boolean hideInnerSidebar = activePage == Page.HOME_BENTO;
        boolean hasInspector = showInspector(cfg);
        int sidebarW = sidebarWidthFor(hideInnerSidebar, ww);
        int inspW = hasInspector ? 156 : 0;
        int contentX = hideInnerSidebar ? (wx + 16) : (wx + sidebarW + 14);
        int contentW = hideInnerSidebar ? (ww - 32) : (ww - sidebarW - inspW - (hasInspector ? 28 : 26));
        int pageWy = wy;
        int pageWh = wh;

        // 1. Far-left Floating Vertical Icon Rail (5 Studio categories)
        Category[] cats = Category.values();
        int pillH = cats.length * 30 + 14;
        int pillBarX = wx - 44;
        int pillBarY = wy + (wh - pillH) / 2;
        GlassThemeRenderer.drawGlassCard(g, pillBarX, pillBarY, 38, pillH, 18, alpha, true);

        // Smooth sliding category accent bar
        float targetCatY = pillBarY + 7 + activeCategory.ordinal() * 30 + 6;
        if (catIndicatorY < 0f || animLvl == PyLiveConfig.GuiAnimationLevel.LIGHT) {
            catIndicatorY = targetCatY;
        } else {
            catIndicatorY += (targetCatY - catIndicatorY) * Math.min(1f, dt * 16f);
        }
        GlassThemeRenderer.drawRoundedRect(g, pillBarX + 2, Math.round(catIndicatorY), 2, 16, 1,
            GlassThemeRenderer.applyAlpha((0xFF << 24) | (uiTheme.borderAccentRgb & 0xFFFFFF), alpha));

        // 2. Main Unified Liquid-Glass Studio Window
        GlassThemeRenderer.drawGlassCard(g, wx, wy, ww, wh, 16, alpha, true);
        if (!hideInnerSidebar) {
            GlassThemeRenderer.drawInnerSurface(g, wx + 1, wy + 1, sidebarW - 1, wh - 2, 13, 0x1A000000, 0);
            g.fill(wx + sidebarW, wy + 12, wx + sidebarW + 1, wy + wh - 12, 0x10FFFFFF);

            int titleScale = Math.min(5, Math.max(4, cfg.uiScale + 1));
            PyLiveFont.drawScaled(g, font, "PyLive", wx + 13, wy + 10, 0xFFFFFFFF, true, true, titleScale);
            boolean searching = draftStudioSearch != null && !draftStudioSearch.isBlank();
            String subHdr = PyLiveI18n.tr(searching ? "SEARCH RESULTS" : activeCategory.label).toUpperCase(Locale.ROOT);
            PyLiveFont.draw(g, font, subHdr, wx + 13, wy + 29,
                (0xCC << 24) | (uiTheme.borderAccentRgb & 0xFFFFFF), false, true);

            List<Page> visPages = getSidebarPages();
            int pageIdxInList = visPages.indexOf(activePage);
            if (pageIdxInList >= 0) {
                int listTop = wy + 70;
                int listBot = wy + wh - 32;
                float targetSideY = listTop - sidebarScroll + pageIdxInList * 22 + 3;
                if (targetSideY >= listTop && targetSideY <= listBot - 14) {
                    if (sideIndicatorY < 0f || animLvl == PyLiveConfig.GuiAnimationLevel.LIGHT) {
                        sideIndicatorY = targetSideY;
                    } else {
                        sideIndicatorY += (targetSideY - sideIndicatorY) * Math.min(1f, dt * 16f);
                    }
                    GlassThemeRenderer.drawRoundedRect(g, wx + 4, Math.round(sideIndicatorY), 2, 13, 1,
                        GlassThemeRenderer.applyAlpha((0xFF << 24) | (uiTheme.borderAccentRgb & 0xFFFFFF), alpha));
                }
            }
        }
        if (hasInspector) {
            renderInspector(g, inspectorX, inspectorY + bounceY, inspectorW, inspectorH, alpha, cfg);
        }

        // Content Header (skip on HOME_BENTO since Bento has its own PyLive header)
        if (activePage != Page.HOME_BENTO) {
            PyLiveFont.draw(g, font, PyLiveI18n.tr(activePage.label), contentX, wy + 12, 0xFFFFFFFF, true, true);
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, PyLiveI18n.tr(statusBanner), contentW - 104), contentX, wy + 25, 0xFFD8D8E6, false, false);

            // Top-right Live Status Pill (green pulsing when connected, red when offline)
            boolean anyLive = tikTokClient.isConnected() || youTubeClient.isConnected();
            String pillTxt = anyLive ? "LIVE" : PyLiveI18n.tr("Offline");
            int spW = PyLiveFont.width(font, pillTxt, true) + 24;
            int spX = wx + ww - spW - 14;
            int spY = wy + 11;
            GlassThemeRenderer.drawInnerSurface(g, spX, spY, spW, 18, 9,
                GlassThemeRenderer.applyAlpha(0x32FFFFFF, alpha),
                GlassThemeRenderer.applyAlpha(0x55FFFFFF, alpha));
            float pulse = anyLive ? (0.65f + 0.35f * (float) Math.sin(System.currentTimeMillis() / 260.0)) : 1.0f;
            int dotCol = anyLive ? GlassThemeRenderer.applyAlpha(0xFF6EE7A0, alpha * pulse) : GlassThemeRenderer.applyAlpha(0xFFFF7B8A, alpha);
            GlassThemeRenderer.drawRoundedRect(g, spX + 7, spY + 6, 6, 6, 3, dotCol);
            PyLiveFont.draw(g, font, pillTxt, spX + 17, spY + 5, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, false);
        }

        int dockClipBot = activePage == Page.HOME_BENTO ? (wy + wh - 6) : (wy + wh - 30);
        int clipTop = activePage == Page.HOME_BENTO ? (wy + 4) : (wy + 38);
        g.enableScissor(contentX - 4, clipTop, contentX + contentW + 6, dockClipBot);

        // Render unified RowLayout labels
        for (PageLabel pl : pageLabels) {
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, PyLiveI18n.tr(pl.text()), contentW, pl.bold()),
                pl.x(), pl.y() + bounceY + pageSlideY, pl.color(), false, pl.bold());
        }

        // Render page-specific surfaces & custom lists
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        renderPageContent(g, contentX, pageWy + pageSlideY, contentW, pageWh, cfg, mouseX, mouseY, dt);

        // Render scrollable buttons & input boxes INSIDE scissor before the Music Dock
        float hoverRate = animLvl == PyLiveConfig.GuiAnimationLevel.LIGHT ? 24f : 14f;
        for (GlassAction act : actions) {
            if (!act.scrollable()) continue;
            boolean hovered = act.hit(mouseX, mouseY) && mouseY >= clipTop && mouseY <= dockClipBot;
            float curH = hoverStates.getOrDefault(act.animKey(), 0f);
            float targetH = hovered ? 1f : 0f;
            curH += (targetH - curH) * Math.min(1f, dt * hoverRate);
            if (curH < 0.005f) hoverStates.remove(act.animKey());
            else hoverStates.put(act.animKey(), curH);

            float curP = pressStates.getOrDefault(act.animKey(), 0f);
            if (curP > 0f) {
                curP = Math.max(0f, curP - dt * 10f);
                if (curP <= 0.005f) pressStates.remove(act.animKey());
                else pressStates.put(act.animKey(), curP);
            }

            int ay = act.y() + bounceY + pageSlideY;
            String dispLbl = PyLiveI18n.tr(act.label());
            if (act.danger()) {
                GlassThemeRenderer.drawDangerButton(g, font, act.x(), ay, act.w(), act.h(), dispLbl, curH, curP);
            } else {
                GlassThemeRenderer.drawGlassPillButton(g, font, act.x(), ay, act.w(), act.h(),
                    dispLbl, curH, curP, act.primaryGreen(), act.active());
            }
        }
        for (FieldWrapper fw : fieldWrappers) {
            if (!fw.scrollable()) continue;
            int fy = fw.y() + bounceY + pageSlideY;
            GlassThemeRenderer.drawGlassInputBox(g, fw.x(), fy, fw.w(), fw.h(), fw.box().isFocused());
        }
        g.disableScissor();

        // Scroll indicator bar if page overflows
        if (maxPageScroll > 0) {
            int trackTop = wy + 44;
            int trackH = Math.max(24, dockClipBot - trackTop - 6);
            int thumbH = Math.max(20, Math.round(trackH * (trackH / (float) (trackH + maxPageScroll))));
            int thumbY = trackTop + Math.round((trackH - thumbH) * (pageScroll / (float) maxPageScroll));
            GlassThemeRenderer.drawRoundedRect(g, wx + ww - 8, trackTop, 3, trackH, 1, 0x22FFFFFF);
            GlassThemeRenderer.drawRoundedRect(g, wx + ww - 8, thumbY, 3, thumbH, 1,
                (0xB8 << 24) | (uiTheme.borderAccentRgb & 0xFFFFFF));
        }

        // 2b. Single-pass smooth traveling flag-like wave from bottom-right corner -> top-left corner
        if (resizeRippleProg >= 0f && !cfg.reduceAnimations) {
            resizeRippleProg += dt * 1.15f;
            if (resizeRippleProg > 1.25f) {
                resizeRippleProg = -1f; // single smooth pass only
            }
            if (resizeRippleProg >= 0f) {
                int rRad = 14;
                float edgeH = Math.max(20f, wh - rRad * 2);
                float edgeW = Math.max(20f, ww - rRad * 2);
                float totalLen = edgeH + edgeW;
                // Smooth cubic ease-out travel progress
                float tNorm = Math.clamp(resizeRippleProg / 1.15f, 0f, 1f);
                float head = 1f - (float) Math.pow(1f - tNorm, 2.2);
                float waveSpan = 0.28f;
                int waveRgb = uiTheme.borderAccentRgb & 0xFFFFFF;
                float envFade = (resizeRippleProg < 0.12f ? (resizeRippleProg / 0.12f) : 1f)
                    * (resizeRippleProg > 0.88f ? Math.max(0f, 1f - (resizeRippleProg - 0.88f) / 0.37f) : 1f);
                int steps = 110;
                for (int s = 0; s < steps; s++) {
                    float u = (float) s / (steps - 1); // 0 = tail, 1 = leading edge
                    float pos = head - (1f - u) * waveSpan;
                    if (pos < 0f || pos > 1f) continue;
                    // Smooth bell-shaped ribbon envelope (soft tail & soft tip, bright center crest)
                    float bell = (float) Math.sin(u * Math.PI);
                    float intensity = (float) Math.pow(bell, 1.35) * envFade * alpha;
                    if (intensity <= 0.015f) continue;
                    // Subtle flag-like sinusoidal undulation inward from the glass edge
                    float flagOffset = (float) Math.sin((u * 2.5 - resizeRippleProg * 4.0) * Math.PI) * 2.2f * bell;
                    int aCore = Math.clamp(Math.round(intensity * 210f), 0, 255);
                    int aGlow = Math.clamp(Math.round(intensity * 68f), 0, 255);
                    int coreRgb = GlassThemeRenderer.lerpArgb(waveRgb, 0xFFFFFF, Math.min(1f, bell * 0.72f)) & 0xFFFFFF;
                    int colCore = (aCore << 24) | coreRgb;
                    int colGlow = (aGlow << 24) | waveRgb;
                    float dist = pos * totalLen;

                    // Path A: Bottom-Right -> UP Right Edge -> LEFT Top Edge
                    int ax, ay;
                    if (dist <= edgeH) {
                        ax = Math.round((wx + ww - 3) - Math.abs(flagOffset));
                        ay = Math.round((wy + wh - rRad) - dist);
                    } else {
                        float topD = dist - edgeH;
                        ax = Math.round((wx + ww - rRad) - topD);
                        ay = Math.round((wy + 2) + Math.abs(flagOffset));
                    }
                    g.fill(ax - 1, ay - 1, ax + 2, ay + 2, colGlow);
                    g.fill(ax, ay, ax + 1, ay + 1, colCore);

                    // Path B: Bottom-Right -> LEFT Bottom Edge -> UP Left Edge
                    int bx, by;
                    if (dist <= edgeW) {
                        bx = Math.round((wx + ww - rRad) - dist);
                        by = Math.round((wy + wh - 3) - Math.abs(flagOffset));
                    } else {
                        float leftD = dist - edgeW;
                        bx = Math.round((wx + 2) + Math.abs(flagOffset));
                        by = Math.round((wy + wh - rRad) - leftD);
                    }
                    g.fill(bx - 1, by - 1, bx + 2, by + 2, colGlow);
                    g.fill(bx, by, bx + 1, by + 1, colCore);
                }
                // Soft convergence ripple flash at top-left corner when both waves meet
                if (resizeRippleProg >= 0.90f && resizeRippleProg <= 1.25f) {
                    float cf = 1f - Math.abs((resizeRippleProg - 1.02f) / 0.23f);
                    if (cf > 0.04f) {
                        int cr = 4 + Math.round((resizeRippleProg - 0.90f) * 26f);
                        int ca = Math.clamp(Math.round(cf * 150f * alpha), 0, 255);
                        GlassThemeRenderer.drawRoundedRect(g, wx + 6 - cr / 2, wy + 6 - cr / 2, cr, cr, cr / 2, (ca << 24) | waveRgb);
                    }
                }
            }
        }

        // 3. Bottom Floating Music Dock (hidden on HOME_BENTO so Slot 3 is the single music player)
        if (activePage != Page.HOME_BENTO) {
            int dockW = Math.min(420, ww - 24);
            int dockX = wx + (ww - dockW) / 2;
            int dockY = wy + wh - 20;
            int dockH = 34;
            PyLiveConfig.PillStyle pStyle = cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
            int dockRadius = pStyle == PyLiveConfig.PillStyle.SHARP_GLASS ? 5 : 17;

            // Sleek borderless Liquid-Glass dock matching Dynamic Island
            GlassThemeRenderer.drawGlassCard(g, dockX, dockY, dockW, dockH, dockRadius, alpha, false);

            YtDlpMusicManager.Track track = YtDlpMusicManager.getCurrentTrack();
            if (track != null && !YtDlpMusicManager.isPaused()) {
                miniVinylAngleRad = (miniVinylAngleRad + dt * 0.72f) % ((float) (Math.PI * 2.0));
            }
            int artS = 24;
            int artX = dockX + 7;
            int artY = dockY + (dockH - artS) / 2;
            if (track != null && track.thumbnailUrl() != null && !track.thumbnailUrl().isBlank()) {
                DynamicGlImageRenderer.queueUrlImage(track.thumbnailUrl(), artX, artY, artS, artS,
                    artS / 2, alpha, true, uiTheme.borderAccentRgb & 0xFFFFFF, miniVinylAngleRad);
            } else {
                GlassThemeRenderer.drawRoundedRect(g, artX, artY, artS, artS, artS / 2,
                    GlassThemeRenderer.applyAlpha((0x44 << 24) | (uiTheme.accentRgb & 0xFFFFFF), alpha));
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, artX + 7, artY + 7, 0xFFFFFFFF);
            }

            String trackLabel = track == null ? PyLiveI18n.tr("Not playing") : track.title();
            int maxTitleW = Math.max(48, (dockW / 2) - 82);
            PyLiveFont.drawMarquee(g, font, trackLabel, dockX + 37, dockY + (dockH - 8) / 2, maxTitleW, 0xFFFFFFFF, true, false, cfg.uiScale);

            // Clean thin themed volume bar (no dark box)
            GlassThemeRenderer.drawRoundedRect(g, volBarX, volBarY + 5, volBarW, 3, 1, 0x38FFFFFF);
            float shownVol = YtDlpMusicManager.isMuted() ? 0f : cfg.musicVolume;
            int fillV = Math.round(volBarW * shownVol);
            if (fillV > 0) {
                GlassThemeRenderer.drawRoundedRect(g, volBarX, volBarY + 5, fillV, 3, 1,
                    (0xFF << 24) | (uiTheme.borderAccentRgb & 0xFFFFFF));
            }
        }

        // 4. Render non-scrollable buttons, dock buttons & sidebar items
        for (GlassAction act : actions) {
            if (act.scrollable()) continue;
            boolean hovered = act.hit(mouseX, mouseY);
            float curH = hoverStates.getOrDefault(act.animKey(), 0f);
            float targetH = hovered ? 1f : 0f;
            curH += (targetH - curH) * Math.min(1f, dt * hoverRate);
            if (curH < 0.005f) hoverStates.remove(act.animKey());
            else hoverStates.put(act.animKey(), curH);

            float curP = pressStates.getOrDefault(act.animKey(), 0f);
            if (curP > 0f) {
                curP = Math.max(0f, curP - dt * 10f);
                if (curP <= 0.005f) pressStates.remove(act.animKey());
                else pressStates.put(act.animKey(), curP);
            }

            int ay = act.y() + bounceY;
            if (act.animKey().equals("bento:tt") || act.animKey().equals("bento:yt")) {
                // Keep Home Bento platform cards clean without white pill overlay; show subtle hover tint only
                if (curH > 0.02f) {
                    GlassThemeRenderer.drawRoundedRect(g, act.x(), ay, act.w(), act.h(), Math.min(14, act.h() / 2),
                        GlassThemeRenderer.applyAlpha(0x16FFFFFF, curH * alpha));
                }
            } else if (act.animKey().startsWith("dock:")) {
                // Clean background-less floating icons for mini-player dock (matching Dynamic Island)
                int icoCol = act.primaryGreen()
                    ? ((0xFF << 24) | (uiTheme.borderAccentRgb & 0xFFFFFF))
                    : GlassThemeRenderer.lerpArgb(0xCCD8DCEE, 0xFFFFFFFF, curH);
                int iw = PyLiveFont.width(font, act.label(), true);
                PyLiveFont.draw(g, font, act.label(), act.x() + (act.w() - iw) / 2, ay + (act.h() - 8) / 2, icoCol, false, true);
            } else if (act.animKey().equals("lang:toggle")) {
                float targetLang = langPopupOpen ? 1f : 0f;
                if (cfg.reduceAnimations) langPopupAnim = targetLang;
                else langPopupAnim += (targetLang - langPopupAnim) * Math.min(1f, dt * 13f);
                if (Math.abs(langPopupAnim - targetLang) < 0.005f) langPopupAnim = targetLang;
                // Clean borderless globe icon — subtle soft tint only on hover/open
                float tintA = Math.max(curH * 0.16f, langPopupAnim * 0.20f);
                if (tintA > 0.01f) {
                    GlassThemeRenderer.drawRoundedRect(g, act.x(), ay, act.w(), act.h(), act.w() / 2,
                        GlassThemeRenderer.applyAlpha(0xFFFFFFFF, tintA * alpha));
                }
                int icoS = 12;
                DynamicGlImageRenderer.queueClasspathPng("/assets/pylive/textures/ui/icon_language_white.png",
                    act.x() + (act.w() - icoS) / 2, ay + (act.h() - icoS) / 2, icoS, icoS, 0,
                    Math.min(1f, (0.78f + 0.22f * Math.max(curH, langPopupAnim)) * alpha), false);
            } else if (act.animKey().equals("lang:id") || act.animKey().equals("lang:en")) {
                boolean isSecond = act.animKey().equals("lang:en");
                // Staggered open & close: Indonesia first, English follows smoothly
                float localProg = isSecond
                    ? Math.clamp((langPopupAnim - 0.22f) / 0.78f, 0f, 1f)
                    : Math.clamp(langPopupAnim / 0.78f, 0f, 1f);
                float popEase = GlassThemeRenderer.easeOutCubic(localProg);
                int slideOff = Math.round((1f - popEase) * (isSecond ? -12f : -7f));
                float popA = alpha * popEase;
                int py = ay + slideOff;
                if (popA > 0.03f) {
                    boolean selected = isSecond
                        ? "en".equalsIgnoreCase(cfg.uiLanguage)
                        : !"en".equalsIgnoreCase(cfg.uiLanguage);
                    // Clean borderless frosted glass matching Home Bento (no outline)
                    int fill = selected
                        ? GlassThemeRenderer.applyAlpha(0x36FFFFFF, popA)
                        : GlassThemeRenderer.applyAlpha(0x520C0E18, popA);
                    GlassThemeRenderer.drawRoundedRect(g, act.x(), py, act.w(), act.h(), 10, fill);
                    if (curH > 0.02f) {
                        GlassThemeRenderer.drawRoundedRect(g, act.x(), py, act.w(), act.h(), 10,
                            GlassThemeRenderer.applyAlpha(0x22FFFFFF, curH * popA));
                    }
                    String lbl = act.label();
                    int lw = PyLiveFont.width(font, lbl, selected);
                    int txtCol = selected
                        ? GlassThemeRenderer.applyAlpha(0xFFFFFFFF, popA)
                        : GlassThemeRenderer.applyAlpha(0xCCD8DCEE, popA);
                    PyLiveFont.draw(g, font, lbl, act.x() + (act.w() - lw) / 2, py + (act.h() - 8) / 2,
                        txtCol, false, selected);
                }
            } else if (act.isSidebar()) {
                GlassThemeRenderer.drawSidebarItem(g, font, act.x(), ay, act.w(), act.h(), PyLiveI18n.tr(act.label()), curH, act.active());
            } else if (act.danger()) {
                GlassThemeRenderer.drawDangerButton(g, font, act.x(), ay, act.w(), act.h(), PyLiveI18n.tr(act.label()), curH, curP);
            } else {
                GlassThemeRenderer.drawGlassPillButton(g, font, act.x(), ay, act.w(), act.h(),
                    PyLiveI18n.tr(act.label()), curH, curP, act.primaryGreen(), act.active());
            }
        }

        // Render glass frames behind non-scrollable EditBoxes
        for (FieldWrapper fw : fieldWrappers) {
            if (fw.scrollable()) continue;
            int fy = fw.y() + bounceY;
            GlassThemeRenderer.drawGlassInputBox(g, fw.x(), fy, fw.w(), fw.h(), fw.box().isFocused());
        }

        // 5. Layered Curved Corner Arc resize handle -> morphs into glowing dot on press/drag
        resizeHandleX = wx + ww - RESIZE_HANDLE_SIZE - 2;
        resizeHandleY = wy + wh - RESIZE_HANDLE_SIZE - 2;
        boolean rHov = hitResizeHandle(mouseX, mouseY) || resizingWindow;
        float targetMorph = resizingWindow ? 1f : 0f;
        if (cfg.reduceAnimations) {
            resizeMorphAnim = targetMorph;
        } else {
            resizeMorphAnim += (targetMorph - resizeMorphAnim) * Math.min(1f, dt * 15f);
        }
        int accentRgb = uiTheme.borderAccentRgb & 0xFFFFFF;
        float arcAlpha = (1f - resizeMorphAnim) * alpha;
        if (arcAlpha > 0.04f) {
            // 2-layer curved quarter-circle arc hugging the bottom-right rounded corner
            double arcCx = wx + ww - 14.0;
            double arcCy = wy + wh - 14.0;
            int outerCol = GlassThemeRenderer.applyAlpha(rHov ? 0xFFFFFFFF : 0xB8DDE2F8, arcAlpha);
            int innerCol = GlassThemeRenderer.applyAlpha(rHov ? ((0xE8 << 24) | accentRgb) : 0x64CBD5F0, arcAlpha);
            int steps = 22;
            for (int i = 0; i <= steps; i++) {
                double ang = Math.toRadians(10.0 + (70.0 * i / steps));
                double ca = Math.cos(ang);
                double sa = Math.sin(ang);
                // Outer curved layer (r = 10.2)
                int ox = (int) Math.round(arcCx + ca * 10.2);
                int oy = (int) Math.round(arcCy + sa * 10.2);
                g.fill(ox, oy, ox + 2, oy + 2, outerCol);
                // Inner softer curved layer (r = 6.8)
                if (i >= 3 && i <= steps - 3) {
                    int ix = (int) Math.round(arcCx + ca * 6.8);
                    int iy = (int) Math.round(arcCy + sa * 6.8);
                    g.fill(ix, iy, ix + 1, iy + 1, innerCol);
                }
            }
        }
        if (resizeMorphAnim > 0.04f) {
            // Glowing circular dot with soft halo when clicked/dragged
            int dotCx = resizeHandleX + RESIZE_HANDLE_SIZE - 7;
            int dotCy = resizeHandleY + RESIZE_HANDLE_SIZE - 7;
            float da = resizeMorphAnim * alpha;
            int haloSize = 12;
            int coreSize = 6;
            GlassThemeRenderer.drawRoundedRect(g, dotCx - haloSize / 2, dotCy - haloSize / 2, haloSize, haloSize, haloSize / 2,
                GlassThemeRenderer.applyAlpha((0x58 << 24) | accentRgb, da));
            GlassThemeRenderer.drawRoundedRect(g, dotCx - coreSize / 2, dotCy - coreSize / 2, coreSize, coreSize, coreSize / 2,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, da));
        }
        if (rHov) {
            String tip = resizingWindow
                ? ("GUI " + Math.round(cfg.dashboardScale * 100f) + "%")
                : ("Resize " + Math.round(cfg.dashboardScale * 100f) + "% • Klik kanan reset");
            int tw = PyLiveFont.width(font, tip, false) + 10;
            int tx = Math.max(wx + 8, resizeHandleX - tw - 4);
            int ty = resizeHandleY + 2;
            GlassThemeRenderer.drawRoundedRect(g, tx, ty, tw, 14, 7, GlassThemeRenderer.applyAlpha(0xCC101420, alpha));
            PyLiveFont.draw(g, font, tip, tx + 5, ty + 3, GlassThemeRenderer.applyAlpha(0xFFF0F4FF, alpha), false, false);
        }

        //? if >=26.2 {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        //?} else {
        /*super.render(g, mouseX, mouseY, partialTick);*/
        //?}
    }

    //? if >=26.2 {
    private void renderPageContent(GuiGraphicsExtractor g, int cx, int wy, int cw, int wh, PyLiveConfig cfg, int mouseX, int mouseY, float dt) {
    //?} else {
    /*private void renderPageContent(GuiGraphics g, int cx, int wy, int cw, int wh, PyLiveConfig cfg, int mouseX, int mouseY, float dt) {*/
    //?}
        switch (activePage) {
            case HOME_BENTO -> renderHomeBento(g, cx, wy, cw, wh, cfg);
            case YOUTUBE_CONNECT -> {}
            case OVERLAY_SAWERIA, OVERLAY_SOCIABUZZ -> {
                boolean isSB = activePage == Page.OVERLAY_SOCIABUZZ;
                DonationTheme theme = DonationTheme.byName(isSB ? cfg.sociabuzzTheme : cfg.saweriaTheme);
                if (donationPreviewW > 40 && donationPreviewH > 30) {
                    GlassThemeRenderer.drawInnerSurface(g, donationPreviewX, donationPreviewY, donationPreviewW, donationPreviewH, 10,
                        0x38121622, 0x34FFFFFF);
                    int cardW = Math.min(246, donationPreviewW - 20);
                    int cardX = donationPreviewX + (donationPreviewW - cardW) / 2;
                    int cardY = donationPreviewY + 8;
                    float animRem = 1f - ((System.currentTimeMillis() % 6000L) / 6000f);
                    PyLiveHudOverlay.renderDonationGlassCard(g, font, cardX, cardY, cardW, theme,
                        isSB ? "SociaFan" : "SaweriaFan",
                        "Rp 50.000",
                        "Semangat terus live-nya! Keren banget mod-nya!",
                        animRem, 1.0f, 3);
                }
            }
            case LIVE_CONNECT, NOTCH_SETTINGS -> {}
            case OVERLAY_GIFT, OVERLAY_EVENT_GIFT, OVERLAY_WALKING_TEXT, OVERLAY_JOIN, OVERLAY_TAP, OVERLAY_FOLLOW, OVERLAY_DEBUG -> renderOverlayOverviewBox(g, cfg);
            case OVERLAY_CHAT -> {
                if (chatPreviewW > 40 && chatPreviewH > 30
                    && chatPreviewY + chatPreviewH > chatPreviewClipTop
                    && chatPreviewY < chatPreviewClipBot) {
                    int py = Math.max(chatPreviewClipTop, chatPreviewY);
                    int pb = Math.min(chatPreviewClipBot, chatPreviewY + chatPreviewH);
                    if (pb - py >= 20) {
                        int visH = pb - py;
                        GlassThemeRenderer.drawInnerSurface(g, chatPreviewX, py, chatPreviewW, visH, 10,
                            0x42141824, 0x38FFFFFF);
                        if (visH >= 36) {
                            PyLiveHudOverlay.renderAnimatedChatSample(g, font,
                                chatPreviewX + 10, py + 6, chatPreviewW - 20, visH - 12, true);
                        }
                    }
                }
            }
            case SOUND_SETTINGS -> {
                int listY = wy + 46 + 70;
                int rowH = 24;
                int maxRows = Math.max(3, (wh - 124) / rowH);
                String[] labels = {"Chat", "Follow", "Join", "Share", "Gift", "Milestone"};
                for (int i = soundScroll; i < Math.min(labels.length, soundScroll + maxRows); i++) {
                    int ry = listY + (i - soundScroll) * rowH;
                    GlassThemeRenderer.drawInnerSurface(g, cx, ry, cw, rowH - 2, 8, 0x16FFFFFF, 0x24FFFFFF);
                    PyLiveFont.draw(g, font, labels[i], cx + 10, ry + 7, 0xFFFFFFFF, false, true);
                }
            }
            case EVENT_BINDS -> {
                if (editingRuleIndex < 0) {
                    renderEventBindTiles(g, cx, wy, cw, wh, cfg);
                } else if (giftDropdownOpen && ebGiftDdItems != null && !ebGiftDdItems.isEmpty()) {
                    int vis = Math.min(ebGiftDdMaxRows, Math.max(0, ebGiftDdItems.size() - giftDropdownScroll));
                    for (int i = 0; i < vis; i++) {
                        GiftCatalog.GiftEntry ge = ebGiftDdItems.get(giftDropdownScroll + i);
                        int ry = ebGiftDdY + i * ebGiftDdRowH;
                        int iconX = ebGiftDdX + 6;
                        int iconY = ry + 2;
                        boolean queued = GiftIconManager.queueGiftIcon(ge.name(), iconX, iconY, 16, 1.0f);
                        if (!queued) {
                            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_GIFT, iconX + 3, iconY + 3, ge.colorArgb());
                        }
                        String idStr = "(id: " + ge.id() + ")";
                        int idW = PyLiveFont.widthScaled(font, idStr, false, 1);
                        int nameMaxW = Math.max(40, ebGiftDdW - 34 - idW - 8);
                        PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, ge.name(), nameMaxW, true, 2),
                            iconX + 20, ry + 2, 0xFFFFFFFF, false, true, 2);
                        PyLiveFont.drawScaled(g, font, ge.coins() + " Coin", iconX + 20, ry + 11,
                            0xFFFB923C, false, false, 1);
                        PyLiveFont.drawScaled(g, font, idStr, ebGiftDdX + ebGiftDdW - idW - 8, ry + 10,
                            0xFF94A3B8, false, false, 1);
                    }
                } else if (pyroEventDropdownOpen) {
                    int accentRgb = ((cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER).accentRgb) & 0xFFFFFF;
                    int totalItems = PYRO_EVENT_KEYS.length;
                    int totalRows = (totalItems + pyroGridCols - 1) / pyroGridCols;
                    int visRows = Math.max(1, (pyroGridBot - pyroGridY + pyroGridGap) / (pyroGridCardH + pyroGridGap));
                    int startRow = Math.clamp(pyroEventDropdownScroll, 0, Math.max(0, totalRows - visRows));
                    for (int i = startRow * pyroGridCols; i < totalItems; i++) {
                        String evKey = PYRO_EVENT_KEYS[i];
                        int col = i % pyroGridCols;
                        int row = (i / pyroGridCols) - startRow;
                        int hx = pyroGridX + col * (pyroGridCardW + pyroGridGap);
                        int hy = pyroGridY + row * (pyroGridCardH + pyroGridGap);
                        if (hy + pyroGridCardH > pyroGridBot) break;
                        boolean selected = evKey.equalsIgnoreCase(draftRulePyroEvent);
                        boolean hovered = mouseX >= hx && mouseX <= hx + pyroGridCardW && mouseY >= hy && mouseY <= hy + pyroGridCardH;
                        float hAnim = UiAnim.smooth("pyro_card:" + i, hovered ? 1f : 0f, 18f, dt);
                        float liftY = hAnim * 2.0f;
                        float grow = hAnim * 1.5f;
                        float drawX = hx - grow;
                        float drawY = hy - liftY - grow;
                        float drawS = pyroGridCardW + grow * 2f;
                        if (selected || hAnim > 0.1f) {
                            int borderCol = selected ? (0xEE000000 | accentRgb) : GlassThemeRenderer.applyAlpha(0xCCFFFFFF, hAnim);
                            GlassThemeRenderer.drawRoundedRect(g, Math.round(drawX) - 1, Math.round(drawY) - 1,
                                Math.round(drawS) + 2, Math.round(drawS) + 2, 10, borderCol);
                        }
                        boolean queued = PyroEventIconManager.queueEventIcon(evKey, drawX, drawY, drawS, 9f, 1.0f);
                        if (!queued) {
                            GlassThemeRenderer.drawRoundedRect(g, Math.round(drawX), Math.round(drawY),
                                Math.round(drawS), Math.round(drawS), 9, 0x30A896FF);
                            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_BOLT, hx + pyroGridCardW / 2 - 4,
                                Math.round(hy - liftY) + pyroGridCardW / 2 - 4, 0xFFFFFFFF);
                        }
                        String lbl = pyroEventLabel(evKey);
                        String clipped = PyLiveFont.clipScaled(font, lbl, pyroGridCardW - 2, hovered || selected, 1);
                        int tw = PyLiveFont.widthScaled(font, clipped, hovered || selected, 1);
                        PyLiveFont.drawScaled(g, font, clipped,
                            hx + Math.max(1, (pyroGridCardW - tw) / 2),
                            Math.round(hy + pyroGridCardW + 4 - liftY * 0.35f),
                            selected ? (0xFF000000 | accentRgb) : (hovered ? 0xFFFFFFFF : 0xFFEAEAF5),
                            false, hovered || selected, 1);
                    }
                }
            }
            case OVERLAY_WEBSOCKET -> {
                if (editingWsIndex < 0) {
                    renderWsOverlayTiles(g, cx, wy, cw, wh, cfg);
                }
            }
            case MUSIC_SEARCH -> {
                YtDlpMusicManager.Track curT = YtDlpMusicManager.getCurrentTrack();
                if (curT != null) {
                    GlassThemeRenderer.drawAudioVisualizer(g, cx + cw - 92, wy + 12, 90, 22,
                        YtDlpMusicManager.getVisualizerBands(), 0.92f);
                }
                int listY = wy + 46 + 30;
                int rowH = 30;
                int maxRows = Math.max(3, (wh - 102) / rowH);
                List<YtDlpMusicManager.SearchResult> results = searchResults;
                if (results.isEmpty()) {
                    if (cfg.musicHistory != null && !cfg.musicHistory.isEmpty()) {
                        int totalItems = Math.min(25, cfg.musicHistory.size());
                        PyLiveFont.draw(g, font, PyLiveI18n.tr("Recently Played (" + totalItems + ") • Scroll"), cx, listY + 2, 0xFFFFFFFF, false, true);
                        int histY = listY + 18;
                        int histBot = wy + wh - 28;
                        int cols = 5;
                        int gap = 8;
                        int cardW = (cw - gap * (cols - 1)) / cols;
                        int imgH = cardW; // 1:1 Dango-style square album cover (auto object-fit: cover cropped)
                        int cardH = imgH + 18;
                        int totalRows = (totalItems + cols - 1) / cols;
                        int visRows = Math.max(1, (histBot - histY + gap) / (cardH + gap));
                        int startRow = Math.clamp(musicHistoryScroll, 0, Math.max(0, totalRows - visRows));
                        int accentRgb = ((cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER).accentRgb) & 0xFFFFFF;
                        for (int i = startRow * cols; i < totalItems; i++) {
                            PyLiveConfig.PlaylistTrack ht = cfg.musicHistory.get(i);
                            int col = i % cols;
                            int row = (i / cols) - startRow;
                            int hx = cx + col * (cardW + gap);
                            int hy = histY + row * (cardH + gap);
                            if (hy + cardH > histBot) break;
                            boolean hovered = mouseX >= hx && mouseX <= hx + cardW && mouseY >= hy && mouseY <= hy + cardH;
                            float hAnim = UiAnim.smooth("hist_card:" + i, hovered ? 1f : 0f, 18f, dt);
                            float liftY = hAnim * 2.0f;
                            float grow = hAnim * 1.5f;
                            float drawX = hx - grow;
                            float drawY = hy - liftY - grow;
                            float drawS = cardW + grow * 2f;
                            if (ht.thumbnailUrl != null && !ht.thumbnailUrl.isBlank()) {
                                DynamicGlImageRenderer.queueUrlImage(ht.thumbnailUrl, drawX, drawY, drawS, drawS, 9f, 1f, false, hAnim > 0.1f ? accentRgb : 0, 0f);
                            } else {
                                GlassThemeRenderer.drawRoundedRect(g, Math.round(drawX), Math.round(drawY), Math.round(drawS), Math.round(drawS), 9, 0x28A896FF);
                                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, hx + cardW / 2 - 5, Math.round(hy - liftY) + imgH / 2 - 4, 0xFFFFFFFF);
                            }
                            if (hAnim > 0.08f) {
                                int badgeS = 20;
                                int bx = Math.round(drawX + drawS - badgeS - 5);
                                int by = Math.round(drawY + drawS - badgeS - 5 + (1f - hAnim) * 4f);
                                GlassThemeRenderer.drawRoundedRect(g, bx, by, badgeS, badgeS, badgeS / 2,
                                    GlassThemeRenderer.applyAlpha((0xEE << 24) | accentRgb, hAnim));
                                PyLiveNotchHud.drawPlayPauseIcon(g, bx + 6, by + 5, true,
                                    GlassThemeRenderer.applyAlpha(0xFFFFFFFF, hAnim));
                            }
                            PyLiveFont.draw(g, font, PyLiveFont.clip(font, ht.title, cardW - 2, hovered),
                                hx + 1, Math.round(hy + imgH + 4 - liftY * 0.35f),
                                hovered ? 0xFFFFFFFF : 0xFFEAEAF5, false, hovered);
                        }
                    } else {
                        GlassThemeRenderer.drawInnerSurface(g, cx, listY, cw, 56, 10, 0x14FFFFFF, 0x22FFFFFF);
                        PyLiveFont.draw(g, font, "Cari judul lagu atau paste link YouTube di atas (tekan Enter)", cx + 12, listY + 14, 0xFFE5E5EA, false, true);
                        PyLiveFont.draw(g, font, "Klik Search untuk daftar lagu, Play untuk langsung putar, atau Auto untuk Autoplay.", cx + 12, listY + 30, 0xFFAEAEB2, false, false);
                    }
                } else {
                    for (int i = 0; i < Math.min(results.size(), maxRows); i++) {
                        YtDlpMusicManager.SearchResult sr = results.get(i);
                        int ry = listY + i * rowH;
                        GlassThemeRenderer.drawInnerSurface(g, cx, ry, cw, rowH - 3, 8, 0x16FFFFFF, 0x24FFFFFF);
                        // Music cover thumbnail (PNG/JPG) on the left of each search row
                        int thumbX = cx + 5;
                        int thumbY = ry + 3;
                        int thumbSz = 21;
                        GlassThemeRenderer.drawRoundedRect(g, thumbX, thumbY, thumbSz, thumbSz, 5, 0x30A896FF);
                        GlassThemeRenderer.drawRoundedBorder(g, thumbX, thumbY, thumbSz, thumbSz, 5, 0x48FFFFFF);
                        if (sr.thumbnailUrl() != null && !sr.thumbnailUrl().isBlank()) {
                            DynamicGlImageRenderer.queueUrlImage(sr.thumbnailUrl(), thumbX, thumbY, thumbSz, thumbSz, 5, 1f, false, 0);
                        }
                        int textX = thumbX + thumbSz + 7;
                        int textMaxW = Math.max(40, cw - 134);
                        PyLiveFont.draw(g, font, PyLiveFont.clip(font, sr.title(), textMaxW, true), textX, ry + 5, 0xFFFFFFFF, false, true);
                        PyLiveFont.draw(g, font, PyLiveFont.clip(font, sr.author() + " • " + YtDlpMusicManager.formatDuration(sr.durationSec()), textMaxW),
                            textX, ry + 16, 0xFFAEAEB2, false, false);
                    }
                }
            }
            case MUSIC_PLAYLISTS -> {
                if (cfg.playlists.isEmpty()) break;
                int idx = Math.clamp(selectedPlaylistIdx, 0, cfg.playlists.size() - 1);
                PyLiveConfig.MusicPlaylist pl = cfg.playlists.get(idx);
                int listW = 134;
                int rx = cx + listW + 8;
                int rw = cw - listW - 8;
                int listY = wy + 74;
                if (pl.tracks.isEmpty()) {
                    PyLiveFont.draw(g, font, "Playlist '" + pl.name + "' masih kosong.", rx, listY + 32, 0xFFA4A4BA, false, false);
                    PyLiveFont.draw(g, font, "Putar lagu lalu klik '+ Lagu Aktif' untuk menambah.", rx, listY + 46, 0xFF8888A0, false, false);
                } else {
                    for (int i = 0; i < Math.min(pl.tracks.size(), 5); i++) {
                        PyLiveConfig.PlaylistTrack pt = pl.tracks.get(i);
                        int ry = listY + 26 + i * 20;
                        GlassThemeRenderer.drawInnerSurface(g, rx, ry, rw - 24, 18, 6, 0x1AFFFFFF, 0x24FFFFFF);
                        PyLiveFont.draw(g, font, PyLiveFont.clip(font, (i + 1) + ". " + pt.title, rw - 34), rx + 6, ry + 5, 0xFFFFFFFF, false, false);
                    }
                }
            }
            case MUSIC_QUEUE -> {
                int qy = wy + 46;
                YtDlpMusicManager.Track cur = YtDlpMusicManager.getCurrentTrack();
                PyLiveFont.draw(g, font, cur == null ? "Now Playing: -" : ("Now Playing: " + PyLiveFont.clip(font, cur.title(), cw - 80, true)),
                    cx, qy + 25, 0xFF1ED760, false, true);
                List<YtDlpMusicManager.Track> queue = YtDlpMusicManager.getQueueSnapshot();
                int rowH = 22;
                int listY = qy + 38;
                int maxRows = Math.max(3, (wh - 110) / rowH);
                if (queue.isEmpty()) {
                    PyLiveFont.draw(g, font, "Antrean kosong. Cari lagu di tab Search & Player atau lewat !pyreq.", cx, listY + 8, 0xFFAEAEB2, false, false);
                } else {
                    for (int i = queueScroll; i < Math.min(queue.size(), queueScroll + maxRows); i++) {
                        YtDlpMusicManager.Track t = queue.get(i);
                        int ry = listY + (i - queueScroll) * rowH;
                        GlassThemeRenderer.drawInnerSurface(g, cx, ry, cw - 28, rowH - 3, 7, 0x14FFFFFF, 0x22FFFFFF);
                        PyLiveFont.draw(g, font, PyLiveFont.clip(font, (i + 1) + ". " + t.title() + " (" + t.requester() + ")", cw - 42),
                            cx + 8, ry + 5, 0xFFFFFFFF, false, false);
                    }
                }
            }
            case MUSIC_SETTINGS -> {
                if (musicSettingsSubTab == 0 && radialCardW > 0) {
                    audioSliders.render(g, font, lastMouseX, lastMouseY);
                } else if (musicSettingsSubTab == 1 && ((musicGiftDropdownMode == 1 && cfg.musicFastTrackEnabled) || (musicGiftDropdownMode == 2 && cfg.musicFastTrackDirectPlay))
                    && mtGiftDdW > 0 && mtGiftDdItems != null && !mtGiftDdItems.isEmpty()) {
                    int vis = Math.min(mtGiftDdMaxRows, Math.max(0, mtGiftDdItems.size() - musicFastTrackDropdownScroll));
                    int minVisY = wy + 68;
                    int maxVisY = wy + wh - 34;
                    for (int i = 0; i < vis; i++) {
                        GiftCatalog.GiftEntry ge = mtGiftDdItems.get(musicFastTrackDropdownScroll + i);
                        int ry = mtGiftDdY + i * mtGiftDdRowH;
                        if (ry < minVisY || ry + mtGiftDdRowH - 2 > maxVisY) continue;
                        int iconX = mtGiftDdX + 6;
                        int iconY = ry + 2;
                        boolean queued = GiftIconManager.queueGiftIcon(ge.name(), iconX, iconY, 16, 1.0f);
                        if (!queued) {
                            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_GIFT, iconX + 3, iconY + 3, ge.colorArgb());
                        }
                        String idStr = "(id: " + ge.id() + ")";
                        int idW = PyLiveFont.widthScaled(font, idStr, false, 1);
                        int nameMaxW = Math.max(40, mtGiftDdW - 34 - idW - 8);
                        PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, ge.name(), nameMaxW, true, 2),
                            iconX + 20, ry + 2, 0xFFFFFFFF, false, true, 2);
                        PyLiveFont.drawScaled(g, font, ge.coins() + " Coin", iconX + 20, ry + 11,
                            0xFFFB923C, false, false, 1);
                        PyLiveFont.drawScaled(g, font, idStr, mtGiftDdX + mtGiftDdW - idW - 8, ry + 10,
                            0xFF94A3B8, false, false, 1);
                    }
                }
            }
            case BLACKLISTS -> {
                int half = (cw - 8) / 2;
                int topY = wy + 48;
                PyLiveFont.draw(g, font, "Song Blacklist (" + cfg.blacklistedSongs.size() + ")", cx, topY, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, "Chat Word Blacklist (" + cfg.blacklistedWords.size() + ")", cx + half + 8, topY, 0xFFFFFFFF, false, true);

                for (int i = 0; i < Math.min(cfg.blacklistedSongs.size(), 6); i++) {
                    int ry = topY + 38 + i * 20;
                    GlassThemeRenderer.drawInnerSurface(g, cx, ry, half - 26, 18, 6, 0x1CFFFFFF, 0x26FFFFFF);
                    PyLiveFont.draw(g, font, PyLiveFont.clip(font, cfg.blacklistedSongs.get(i), half - 36), cx + 6, ry + 5, 0xFFEAEAF5, false, false);
                }
                int rx = cx + half + 8;
                for (int i = 0; i < Math.min(cfg.blacklistedWords.size(), 6); i++) {
                    int ry = topY + 38 + i * 20;
                    GlassThemeRenderer.drawInnerSurface(g, rx, ry, half - 26, 18, 6, 0x1CFFFFFF, 0x26FFFFFF);
                    PyLiveFont.draw(g, font, PyLiveFont.clip(font, cfg.blacklistedWords.get(i), half - 36), rx + 6, ry + 5, 0xFFEAEAF5, false, false);
                }
            }
            case CREDITS_MAIN -> {
                int cardY = wy + 46;
                int cardH = 136;
                // Clean Bento-style glass card matching Home Dashboard (no license text)
                GlassThemeRenderer.drawInnerSurface(g, cx, cardY, cw, cardH, 16, 0x2610131C, 0x38FFFFFF);

                TikTokProfileFetcher.CreatorProfile prof = TikTokProfileFetcher.getProfile();
                int avSize = 54;
                int avX = cx + 14;
                int avY = cardY + 14;
                GlassThemeRenderer.drawInnerSurface(g, avX, avY, avSize, avSize, avSize / 2, 0x2EFFFFFF, 0x55FFFFFF);
                boolean hasAvatar = DynamicGlImageRenderer.queueCreatorAvatar(avX + 1, avY + 1, avSize - 2, 1.0f, 0xFFFFFF);
                if (!hasAvatar) {
                    PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_USER, avX + 21, avY + 21, 0xFFFFFFFF);
                }

                int infoX = avX + avSize + 14;
                PyLiveFont.draw(g, font, prof.nickname.toUpperCase(Locale.ROOT), infoX, cardY + 15, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, prof.handle + "  •  PyLive " + PyLiveClient.getDisplayVersion(),
                    infoX, cardY + 27, 0xAAAEB6CC, false, false);

                int statY = cardY + 44;
                PyLiveFont.draw(g, font, prof.followers, infoX, statY, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, "Followers", infoX, statY + 10, 0x88AEB6CC, false, false);

                PyLiveFont.draw(g, font, prof.following, infoX + 68, statY, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, "Following", infoX + 68, statY + 10, 0x88AEB6CC, false, false);

                PyLiveFont.draw(g, font, prof.likes, infoX + 136, statY, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, "Likes", infoX + 136, statY + 10, 0x88AEB6CC, false, false);

                PyLiveFont.draw(g, font, PyLiveFont.clip(font, prof.bio, cw - 28), cx + 14, cardY + 80, 0xDDDCE0F0, false, false);

                // Clean Keybinds Bento card
                int kbY = cardY + cardH + 10;
                GlassThemeRenderer.drawInnerSurface(g, cx, kbY, cw, 58, 14, 0x2210131C, 0x2EFFFFFF);
                PyLiveFont.draw(g, font, "PyLive Keybinds", cx + 14, kbY + 10, 0xFFFFFFFF, false, true);
                PyLiveFont.draw(g, font, "[J] Dashboard   •   [Tab] Media Drawer   •   [O] Toggle HUD   •   []] Skip Lagu",
                    cx + 14, kbY + 26, 0xCCD8D6EC, false, false);
                PyLiveFont.draw(g, font, "[F8] Panic Pause   •   [K] Edit Posisi Overlay   •   [`] Hold Voice Ducking",
                    cx + 14, kbY + 40, 0x99B8B8CC, false, false);
            }
            default -> {}
        }
    }

    //? if >=26.2 {
    private void renderWsOverlayTiles(GuiGraphicsExtractor g, int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
    //?} else {
    /*private void renderWsOverlayTiles(GuiGraphics g, int cx, int wy, int cw, int wh, PyLiveConfig cfg) {*/
    //?}
        int gridTop = wy + 44 + 28;
        if (cfg.wsOverlays == null || cfg.wsOverlays.isEmpty()) {
            GlassThemeRenderer.drawInnerSurface(g, cx, gridTop, cw, 58, 10, 0x16FFFFFF, 0x26FFFFFF);
            PyLiveFont.draw(g, font, "Belum ada WebSocket Overlay.", cx + 12, gridTop + 14, 0xFFFFFFFF, false, true);
            PyLiveFont.draw(g, font, "Klik '+ Tambah WS Overlay' untuk menambah Saweria, SociaBuzz, Trakteer, atau Custom WS.",
                cx + 12, gridTop + 30, 0xFFAEAEB8, false, false);
            return;
        }

        int tileGap = 6;
        int tileW = (cw - tileGap) / 2;
        int tileH = WS_TILE_H;
        int maxRows = Math.max(2, (wh - 94) / (tileH + tileGap));
        int startIdx = wsScroll * 2;
        int endIdx = Math.min(cfg.wsOverlays.size(), startIdx + maxRows * 2);

        for (int i = startIdx; i < endIdx; i++) {
            int local = i - startIdx;
            int col = local % 2;
            int row = local / 2;
            int tx = cx + col * (tileW + tileGap);
            int ty = gridTop + row * (tileH + tileGap);
            PyLiveConfig.WebSocketOverlayConfig ov = cfg.wsOverlays.get(i);

            int accent = ov.accentColorRgb & 0xFFFFFF;
            int tileFill = ov.enabled ? ((0x26 << 24) | accent) : 0x14000000;
            int tileBorder = ov.enabled ? ((0x64 << 24) | accent) : 0x24FFFFFF;
            GlassThemeRenderer.drawInnerSurface(g, tx, ty, tileW, tileH, 10, tileFill, tileBorder);

            boolean conn = PyLiveClient.EXTERNAL_WS.isConnected(ov.id);
            String st = PyLiveClient.EXTERNAL_WS.getStatus(ov.id);
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, ov.name, tileW - 22, true), tx + 10, ty + 5, 0xFFFFFFFF, false, true);
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, (conn ? "• " : "- ") + st, tileW - 22),
                tx + 10, ty + 17, conn ? 0xFF34C759 : 0xFFFFB86C, false, false);
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, "Anim: " + ov.animation.label + " • " + ov.width + "×" + ov.height, tileW - 22),
                tx + 10, ty + 29, 0xFFB8B8CC, false, false);
        }
    }

    //? if >=26.2 {
    private void renderEventBindTiles(GuiGraphicsExtractor g, int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
    //?} else {
    /*private void renderEventBindTiles(GuiGraphics g, int cx, int wy, int cw, int wh, PyLiveConfig cfg) {*/
    //?}
        int gridTop = wy + 44 + 28;
        int tileGap = 6;
        int tileW = (cw - tileGap) / 2;
        int tileH = EVENT_TILE_H;
        int maxRows = Math.max(2, (wh - 94) / (tileH + tileGap));
        int startIdx = eventScroll * 2;
        int endIdx = Math.min(cfg.commandRules.size(), startIdx + maxRows * 2);

        for (int i = startIdx; i < endIdx; i++) {
            int local = i - startIdx;
            int col = local % 2;
            int row = local / 2;
            int tx = cx + col * (tileW + tileGap);
            int ty = gridTop + row * (tileH + tileGap);
            PyLiveConfig.CommandRule r = cfg.commandRules.get(i);

            // Event Bind tiles preserve per-trigger accent colors (not overridden by UI pill theme)
            int accent = switch (r.triggerType) {
                case "FOLLOW" -> 0xFF34C759;
                case "SHARE" -> 0xFFFF9F0A;
                case "JOIN" -> 0xFF5AC8FA;
                case "GIFT" -> 0xFFFF2D55;
                case "MIN_GIFT" -> 0xFFF59E0B;
                default -> 0xFFBF5AF2;
            };
            int tileFill = r.enabled ? ((0x2A << 24) | (accent & 0xFFFFFF)) : 0x14000000;
            int tileBorder = r.enabled ? ((0x62 << 24) | (accent & 0xFFFFFF)) : 0x24FFFFFF;
            GlassThemeRenderer.drawInnerSurface(g, tx, ty, tileW, tileH, 10, tileFill, tileBorder);

            // Show Gift PNG icon on the right side (aligned with title & gift line) for specific GIFT rules only (not MIN_GIFT)
            boolean showGiftIcon = false;
            int iconSize = 26;
            if ("GIFT".equals(r.triggerType)) {
                String gid = r.giftId == null ? "" : r.giftId.trim();
                boolean isAnyGift = gid.isEmpty() || "ANY".equalsIgnoreCase(gid);
                if (!isAnyGift) {
                    int iconX = tx + tileW - iconSize - 8;
                    int iconY = ty + 7;
                    float iconAlpha = r.enabled ? 1.0f : 0.45f;
                    showGiftIcon = GiftIconManager.queueGiftIcon(r.giftName, iconX, iconY, iconSize, iconAlpha);
                    if (!showGiftIcon) {
                        String resolved = GiftCatalog.resolveDisplayName(r.giftId, r.giftName, null);
                        if (resolved != null && !resolved.isBlank()) {
                            showGiftIcon = GiftIconManager.queueGiftIcon(resolved, iconX, iconY, iconSize, iconAlpha);
                        }
                    }
                }
            }
            int textMaxW = showGiftIcon ? Math.max(40, tileW - iconSize - 24) : (tileW - 22);

            String head = r.title;
            String sub = switch (r.triggerType) {
                case "GIFT" -> "Gift: " + r.giftName + " (id:" + r.giftId + ")";
                case "MIN_GIFT" -> "Min Gift: >= " + Math.max(1, r.threshold) + " Coins";
                case "USER_TAP_MILESTONE" -> "Tap Individu: " + r.threshold;
                case "LIVE_TAP_MILESTONE" -> "Akumulasi Live: " + r.threshold;
                default -> "Trigger: " + triggerLabel(r.triggerType);
            };
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, head, textMaxW, true), tx + 11, ty + 5, 0xFFFFFFFF, false, true);
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, sub, textMaxW), tx + 11, ty + 17, 0xFFD1D1D6, false, false);
            String actionPreview = "PYRORANDOM".equalsIgnoreCase(r.actionMode)
                ? "PyroRandom: 3x Gacha"
                : ("PYROEVENT".equalsIgnoreCase(r.actionMode)
                    ? ("PyroEvent: " + pyroEventLabel(r.pyroEvent))
                    : ("TOKIO".equalsIgnoreCase(r.actionMode)
                        ? ("Tokio: " + tokioActionLabel(r.tokioAction))
                        : ("/" + r.minecraftCommand)));
            int previewCol = ("PYROEVENT".equalsIgnoreCase(r.actionMode) || "PYRORANDOM".equalsIgnoreCase(r.actionMode))
                ? 0xFFFBBF24
                : ("TOKIO".equalsIgnoreCase(r.actionMode) ? 0xFF7DD3FC : 0xFF9898A6);
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, actionPreview, textMaxW), tx + 11, ty + 29, previewCol, false, false);
        }
    }

    private static final String[] PYRO_EVENT_KEYS = {
        "MLG", "ITEMS", "FROST", "FOLLOW_RAIN", "WHITE_FOX", "HEAL_ALLAY", "BETRAYAL", "RANDOM_CHEST", "BLADE_RAIN", "TOTEM",
        "METEOR", "METEOR_5", "LASER", "SUPER_LASER", "SPAWN_CREEPER", "SPAWN_WARDEN", "SPAWN_BLAZE", "SPAWN_GHAST"
    };

    private static String pyroEventLabel(String key) {
        if (key == null) return "MLG Water Bucket";
        return switch (key.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "ITEMS" -> "Items Robbery";
            case "FROST" -> "Frost Freeze";
            case "FOLLOW_RAIN" -> "Items Rain (5s)";
            case "WHITE_FOX" -> "White Fox Guardian";
            case "HEAL_ALLAY" -> "Healing Allay";
            case "BETRAYAL" -> "Betrayal (30s)";
            case "RANDOM_CHEST" -> "Random Chest";
            case "BLADE_RAIN" -> "Blade Rain";
            case "TOTEM" -> "Totem of Undying";
            case "METEOR" -> "Nuclear Meteor (1x)";
            case "METEOR_5" -> "Nuclear Barrage (5x)";
            case "LASER" -> "Orbital Laser";
            case "SUPER_LASER" -> "Super Laser";
            case "SPAWN_CREEPER" -> "Spawn Creeper (Gifter)";
            case "SPAWN_WARDEN" -> "Spawn Warden (Gifter)";
            case "SPAWN_BLAZE" -> "Spawn Blaze (Gifter)";
            case "SPAWN_GHAST" -> "Spawn Ghast (Gifter)";
            default -> "MLG Water Bucket";
        };
    }

    private static String nextPyroEvent(String cur) {
        String[] all = PYRO_EVENT_KEYS;
        for (int i = 0; i < all.length; i++) {
            if (all[i].equalsIgnoreCase(cur)) return all[(i + 1) % all.length];
        }
        return all[0];
    }

    private static String tokioActionLabel(String key) {
        if (key == null) return "Meteor (1x)";
        return switch (key.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "METEOR_5" -> "Meteor Shower (5x)";
            case "LASER" -> "Laser";
            case "SUPER_LASER" -> "Super Laser";
            case "SUPER_DUPER_LASER" -> "Super Duper Laser";
            case "MORPH_CREEPER" -> "Morph: Creeper (30s)";
            case "MORPH_WARDEN" -> "Morph: Warden (30s)";
            case "MORPH_BLAZE" -> "Morph: Blaze (30s)";
            case "MORPH_GHAST" -> "Morph: Ghast (30s)";
            case "UNMORPH" -> "Unmorph";
            default -> "Meteor (1x)";
        };
    }

    private static String nextTokioAction(String cur) {
        String[] order = {
            "METEOR", "METEOR_5", "LASER", "SUPER_LASER", "SUPER_DUPER_LASER",
            "MORPH_CREEPER", "MORPH_WARDEN", "MORPH_BLAZE", "MORPH_GHAST", "UNMORPH"
        };
        String k = cur == null ? "METEOR" : cur.trim().toUpperCase(java.util.Locale.ROOT);
        for (int i = 0; i < order.length; i++) {
            if (order[i].equals(k)) return order[(i + 1) % order.length];
        }
        return order[0];
    }

    private static String triggerLabel(String t) {
        return switch (t) {
            case "FOLLOW" -> "Follow";
            case "SHARE" -> "Share";
            case "JOIN" -> "Viewer Join";
            case "GIFT" -> "Gift";
            case "MIN_GIFT" -> "Minimum Gift";
            case "USER_TAP_MILESTONE" -> "Tap-Tap Individu";
            case "LIVE_TAP_MILESTONE" -> "Tap-Tap Live";
            default -> t;
        };
    }

    private static String nextTriggerType(String current) {
        for (int i = 0; i < TRIGGER_TYPES.length; i++) {
            if (TRIGGER_TYPES[i].equals(current)) {
                return TRIGGER_TYPES[(i + 1) % TRIGGER_TYPES.length];
            }
        }
        return TRIGGER_TYPES[0];
    }

    private static int nextColorPreset(int currentRgb) {
        int clean = currentRgb & 0xFFFFFF;
        for (int i = 0; i < ROLE_COLOR_PRESETS.length; i++) {
            if (ROLE_COLOR_PRESETS[i] == clean) {
                return ROLE_COLOR_PRESETS[(i + 1) % ROLE_COLOR_PRESETS.length];
            }
        }
        return ROLE_COLOR_PRESETS[0];
    }

    @Override
    public void onClose() {
        syncDrafts();
        if (parent != null) {
            McUiCompat.setScreen(Minecraft.getInstance(), parent);
        } else {
            super.onClose();
        }
    }

    @Override
    //? if >=26.2 {
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    //?} else {
    /*public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float delta) {*/
    //?}
        // Vanilla menu blur (same as Options/Pause screens); respects the player's "Menu Background Blur" setting.
        if (PyLiveConfig.get().vanillaMenuBlur) {
            //? if >=26.2 {
            super.extractBackground(context, mouseX, mouseY, delta);
            //?} else {
            /*super.renderBackground(context, mouseX, mouseY, delta);*/
            //?}
        }
        // else: world stays sharp behind the floating liquid-glass window
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    //? if >=26.2 {
    private void renderHomeBento(GuiGraphicsExtractor g, int cx, int wy, int cw, int wh, PyLiveConfig cfg) {
    //?} else {
    /*private void renderHomeBento(GuiGraphics g, int cx, int wy, int cw, int wh, PyLiveConfig cfg) {*/
    //?}
        PyLiveConfig.UiTheme uiTheme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.GuiAnimationLevel animLvl = cfg.guiAnimation != null ? cfg.guiAnimation : PyLiveConfig.GuiAnimationLevel.BALANCED;
        float alpha = GlassThemeRenderer.easeOutCubic(openProgress);
        final int GAP = 10;
        final int PAD = 12;
        int topY = wy + PAD;
        int availH = wh - PAD * 2;
        int leftW = Math.max(132, Math.round(cw * 0.35f));
        int rightX = cx + leftW + GAP;
        int rightW = cw - leftW - GAP;
        int botRightH = 66;
        int topRightH = Math.max(96, availH - botRightH - GAP);
        int botRightY = topY + topRightH + GAP;

        // Clean borderless Liquid-Glass slot surface (no pixelated outer borders)
        int slotFill = GlassThemeRenderer.applyAlpha(0x360C0E18, alpha);
        int slotBorder = 0;

        // Slot 1 (Left tall card): Centered group (55% width head + top-aligned vertical WELCOME & username)
        GlassThemeRenderer.drawInnerSurface(g, cx, topY, leftW, availH, 18, slotFill, slotBorder);

        long now = System.currentTimeMillis();
        float floatY = animLvl == PyLiveConfig.GuiAnimationLevel.LIGHT ? 0f : (float) Math.sin(now / 650.0) * 3.0f;
        float paraX = animLvl == PyLiveConfig.GuiAnimationLevel.ULTRA ? Math.clamp((lastMouseX - (cx + leftW / 2f)) / 42f, -3.0f, 3.0f) : 0f;
        float paraY = animLvl == PyLiveConfig.GuiAnimationLevel.ULTRA ? Math.clamp((lastMouseY - (topY + availH / 2f)) / 42f, -3.0f, 3.0f) : 0f;

        String welcome = (cfg.welcomeText == null || cfg.welcomeText.isBlank()) ? "WELCOME" : cfg.welcomeText;
        boolean tiktokConnected = LiveSessionStats.isConnected()
            && LiveSessionStats.getActivePlatform() == StreamPlatform.TIKTOK;
        String connectedAvatarUrl = tiktokConnected ? LiveSessionStats.getConnectedHostAvatarUrl() : "";
        String playerName = (tiktokConnected && !LiveSessionStats.getActiveUsername().isBlank())
            ? ("@" + LiveSessionStats.getActiveUsername())
            : PlayerHeadRenderer.getLocalPlayerName();

        if (cfg.showHead) {
            int headS = Math.min(Math.round(leftW * 0.56f), Math.min(availH - PAD * 2, 108));
            int textGroupW = 30;
            int groupW = headS + 8 + textGroupW;
            int groupX = cx + Math.max(PAD, (leftW - groupW) / 2);
            int hx = groupX + Math.round(paraX);
            int hy = topY + Math.max(PAD, (availH - headS) / 2) + Math.round(floatY + paraY);
            int headR = Math.round(headS * 0.30f);

            GlassThemeRenderer.drawRoundedRect(g, hx + 1, hy + 3, headS, headS, headS / 2,
                GlassThemeRenderer.applyAlpha(0x3E000000, alpha));
            boolean avatarDrawn = false;
            if (tiktokConnected && connectedAvatarUrl != null && !connectedAvatarUrl.isBlank()) {
                avatarDrawn = DynamicGlImageRenderer.queueUrlImage(connectedAvatarUrl, hx, hy, headS, headS,
                    headR, alpha, true, uiTheme.borderAccentRgb & 0xFFFFFF);
            }
            if (!avatarDrawn) {
                PlayerHeadRenderer.queueHead(hx, hy, headS, alpha, uiTheme.borderAccentRgb & 0xFFFFFF);
            }

            // Align both vertical texts cleanly with the top of the head
            int textTopY = hy + 2;
            int textMaxH = Math.max(headS, availH - (textTopY - topY) - PAD);
            int textBaseX = hx + headS + 10;
            PyLiveFont.drawVertical(g, font, welcome.toUpperCase(Locale.ROOT), textBaseX, textTopY, textMaxH,
                GlassThemeRenderer.applyAlpha(0xFFE0E0EE, alpha), false, cfg.welcomeScale * 0.72f, 2);
            PyLiveFont.drawVertical(g, font, playerName, textBaseX + 14, textTopY, textMaxH,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, cfg.usernameScale * 0.90f, 2);
        } else {
            PyLiveFont.drawVertical(g, font, welcome.toUpperCase(Locale.ROOT), cx + leftW / 2 - 10, topY + 24, availH - 48,
                GlassThemeRenderer.applyAlpha(0xFFE0E0EE, alpha), false, cfg.welcomeScale * 0.8f, 3);
            PyLiveFont.drawVertical(g, font, playerName, cx + leftW / 2 + 10, topY + 24, availH - 48,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, cfg.usernameScale, 2);
        }

        // Slot 2 (Top-right bento): "PyLive" title left-aligned + version cleanly right-aligned (never overlaps)
        GlassThemeRenderer.drawInnerSurface(g, rightX, topY, rightW, topRightH, 16, slotFill, slotBorder);
        int homeTitleScale = Math.min(5, Math.max(4, cfg.uiScale + 1));
        PyLiveFont.drawScaled(g, font, "PyLive", rightX + PAD, topY + 9,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, true, homeTitleScale);
        String verLabel = PyLiveClient.getDisplayVersion();
        int verW = PyLiveFont.width(font, verLabel, false);
        PyLiveFont.draw(g, font, verLabel, rightX + rightW - PAD - verW, topY + 12,
            GlassThemeRenderer.applyAlpha(0xB8D8DCEE, alpha), false, false);

        int cardY1 = topY + 34;
        int cardH = Math.max(30, (topRightH - 34 - PAD - GAP) / 2);
        String ttUser = (tikTokClient.getActiveUsername() != null && !tikTokClient.getActiveUsername().isBlank())
            ? ("@" + tikTokClient.getActiveUsername())
            : (cfg.tiktokUsername.isBlank() ? "@tiktok_user" : "@" + cfg.tiktokUsername.replace("@", ""));
        String ttTitle = tikTokClient.isConnected()
            ? (tikTokClient.getActiveLiveTitle().isBlank() ? "TikTok Live Connected" : tikTokClient.getActiveLiveTitle())
            : "Offline — klik untuk konek TikTok";
        drawBentoPlatformCard(g, rightX + PAD, cardY1, rightW - PAD * 2, cardH, "♪", ttUser, ttTitle, tikTokClient.isConnected(), alpha, cfg);

        String ytUser = (youTubeClient.getActiveTarget() != null && !youTubeClient.getActiveTarget().isBlank())
            ? youTubeClient.getActiveTarget()
            : (cfg.youtubeTarget.isBlank() ? "YouTube Channel" : cfg.youtubeTarget);
        String ytTitle = youTubeClient.isConnected()
            ? (youTubeClient.getActiveTitle().isBlank() ? "YouTube Live Connected" : youTubeClient.getActiveTitle())
            : "Offline — klik untuk konek YouTube";
        drawBentoPlatformCard(g, rightX + PAD, cardY1 + cardH + GAP, rightW - PAD * 2, cardH, "▶", ytUser, ytTitle, youTubeClient.isConnected(), alpha, cfg);

        // Slot 3 (Bottom-right): Tight single-row Mini Music Player (cover left, text+progress+controls right)
        GlassThemeRenderer.drawInnerSurface(g, rightX, botRightY, rightW, botRightH, 16, slotFill, slotBorder);

        YtDlpMusicManager.Track track = YtDlpMusicManager.getCurrentTrack();
        int covS = 44;
        int covX = rightX + PAD;
        int covY = botRightY + (botRightH - covS) / 2;
        GlassThemeRenderer.drawInnerSurface(g, covX, covY, covS, covS, covS / 2,
            GlassThemeRenderer.applyAlpha((0x38 << 24) | (uiTheme.accentRgb & 0xFFFFFF), alpha), 0);
        long spinNow = System.nanoTime();
        float spinDt = Math.min(0.05f, Math.max(0.001f, (spinNow - lastBentoSpinNanos) / 1_000_000_000f));
        lastBentoSpinNanos = spinNow;
        if (track != null && !YtDlpMusicManager.isPaused()) {
            miniVinylAngleRad = (miniVinylAngleRad + spinDt * 0.72f) % ((float) (Math.PI * 2.0));
        }
        if (track != null && track.thumbnailUrl() != null && !track.thumbnailUrl().isBlank()) {
            DynamicGlImageRenderer.queueUrlImage(track.thumbnailUrl(), covX, covY, covS, covS, covS / 2, alpha, true, uiTheme.borderAccentRgb & 0xFFFFFF, miniVinylAngleRad);
        } else {
            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, covX + (covS - 10) / 2, covY + (covS - 10) / 2,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha));
        }

        int miX = covX + covS + 10;
        int miW = Math.max(60, rightX + rightW - miX - PAD);
        String songTitle = track == null ? "Tidak ada lagu diputar" : track.title();
        String songSub = track == null ? "PyLive Audio" : ("Requested by @" + track.requester());
        PyLiveFont.drawMarquee(g, font, songTitle, miX, botRightY + 9, miW,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, true, cfg.uiScale);
        PyLiveFont.drawMarquee(g, font, songSub, miX, botRightY + 21, miW,
            GlassThemeRenderer.applyAlpha(0xFFE0E0EE, alpha), false, true, Math.max(1, cfg.uiScale - 1));

        int pbY = botRightY + 34;
        GlassThemeRenderer.drawRoundedRect(g, miX, pbY, miW, 4, 2, GlassThemeRenderer.applyAlpha(0x36FFFFFF, alpha));
        GlassThemeRenderer.drawRoundedRect(g, miX, pbY, Math.max(2, Math.round(miW * YtDlpMusicManager.getProgress())), 4, 2,
            GlassThemeRenderer.applyAlpha((0xFF << 24) | (uiTheme.accentRgb & 0xFFFFFF), alpha));
    }

    //? if >=26.2 {
    private void drawBentoPlatformCard(GuiGraphicsExtractor g, int x, int y, int w, int h, String logoGlyph, String username, String liveTitle, boolean live, float alpha, PyLiveConfig cfg) {
    //?} else {
    /*private void drawBentoPlatformCard(GuiGraphics g, int x, int y, int w, int h, String logoGlyph, String username, String liveTitle, boolean live, float alpha, PyLiveConfig cfg) {*/
    //?}
        int r = Math.min(14, h / 2);
        GlassThemeRenderer.drawInnerSurface(g, x, y, w, h, r,
            GlassThemeRenderer.applyAlpha(live ? 0x3A14291E : 0x280E111D, alpha), 0);

        int logoS = Math.min(26, h - 8);
        int lx = x + 10;
        int ly = y + (h - logoS) / 2;
        boolean darkIco = cfg.iconTheme == PyLiveConfig.IconTheme.DARK;
        int badgeFill = darkIco ? 0xCCF2F2F8 : 0x44000000;
        GlassThemeRenderer.drawInnerSurface(g, lx, ly, logoS, logoS, logoS / 2,
            GlassThemeRenderer.applyAlpha(badgeFill, alpha), 0);
        String platformKey = "♪".equals(logoGlyph) ? "tiktok" : "youtube";
        String pngPath = "/assets/pylive/textures/icons/" + platformKey + (darkIco ? "_dark.png" : "_light.png");
        int icoPad = 5;
        boolean queuedPng = DynamicGlImageRenderer.queueClasspathPng(
            pngPath, lx + icoPad, ly + icoPad, logoS - icoPad * 2, logoS - icoPad * 2, 2, alpha, false
        );
        if (!queuedPng) {
            int gw = PyLiveFont.width(font, logoGlyph, true);
            PyLiveFont.draw(g, font, logoGlyph, lx + (logoS - gw) / 2, ly + (logoS - 8) / 2,
                GlassThemeRenderer.applyAlpha(darkIco ? 0xFF1A1A24 : 0xFFFFFFFF, alpha), !darkIco, false);
        }

        int tx = lx + logoS + 8;
        int tw = Math.max(40, x + w - tx - 20);
        PyLiveFont.drawMarquee(g, font, username, tx, y + Math.max(4, h / 2 - 10), tw,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, alpha), true, true, cfg.uiScale);
        PyLiveFont.drawMarquee(g, font, liveTitle, tx, y + Math.max(15, h / 2 + 1), tw,
            GlassThemeRenderer.applyAlpha(0xFFE0E0EE, alpha), false, true, Math.max(1, cfg.uiScale - 1));

        float pulse = live ? (0.65f + 0.35f * (float) Math.sin(System.currentTimeMillis() / 260.0)) : 1.0f;
        int dotCol = live ? GlassThemeRenderer.applyAlpha(0xFF6EE7A0, alpha * pulse) : GlassThemeRenderer.applyAlpha(0xFFFF7B8A, alpha);
        GlassThemeRenderer.drawRoundedRect(g, x + w - 13, y + (h - 6) / 2, 6, 6, 3, dotCol);
    }
}
