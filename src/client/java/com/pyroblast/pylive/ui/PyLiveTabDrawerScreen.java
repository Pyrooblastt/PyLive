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

import com.mojang.blaze3d.platform.InputConstants;
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.music.YtDlpMusicManager;
import com.pyroblast.pylive.sound.PyLiveSoundManager;
import com.pyroblast.pylive.stream.GiftCatalog;
import com.pyroblast.pylive.stream.LiveSessionStats;
import com.pyroblast.pylive.stream.StreamEvent;
import com.pyroblast.pylive.stream.StreamEventBus;
import com.pyroblast.pylive.stream.StreamPlatform;
import com.pyroblast.pylive.util.McUiCompat;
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
import java.util.List;

/**
 * PyLive Top-Docked 4-Tab Liquid Glass Drawer (Tab Key or Top-Center Hover — Non-Pausing).
 * - Merged seamlessly to the top screen border (flat top edge, rounded bottom corners, crisp border)
 * - 4 tabs: Dashboard | Media | Performance | Simulasi (icon + label + glowing active underline)
 * - Single-pass GPU blur for smooth 60+ FPS animation with zero delay
 * - Simulasi tab: sample username, searchable TikTok gift dropdown with PNG icons, chat text,
 *   follow & share toggles, and bottom-right Test button firing all selected events at once.
 */
public final class PyLiveTabDrawerScreen extends Screen {
    public enum DrawerTab {
        DASHBOARD("Live", PyLiveFont.ICO_LIVE, 178),
        MEDIA("Music", PyLiveFont.ICO_MEDIA, 166),
        PERFORMANCE("Performance", PyLiveFont.ICO_PERF, 168),
        SIMULASI("Simulasi", PyLiveFont.ICO_BOLT, 198);

        public final String label;
        public final String icon;
        public final int preferredH;

        DrawerTab(String label, String icon, int preferredH) {
            this.label = label;
            this.icon = icon;
            this.preferredH = preferredH;
        }
    }

    private static DrawerTab lastTab = DrawerTab.DASHBOARD;
    private static long lastCloseMs = 0L;

    // Persistent simulation state across drawer re-opens
    private static String simUsername = "PyroTester";
    private static String simGiftQuery = "rose";
    private static GiftCatalog.GiftEntry simSelectedGift = GiftCatalog.POPULAR_GIFTS.get(0);
    private static int simGiftCount = 1;
    private static String simChatText = "Halo bang! GG banget 🔥";
    private static boolean simEnableGift = true;
    private static boolean simEnableChat = true;
    private static boolean simEnableFollow = false;
    private static boolean simEnableShare = false;

    private final Screen returnScreen;
    private DrawerTab activeTab = lastTab;
    /** False = Stage 1 (Interactive Dynamic Island + Quick Music Pills); True = Stage 2 (Full 4-Tab Drawer). */
    private boolean expandedToDrawer = false;
    private boolean closing = false;
    private float closeProgress = 0f;
    private float openProgress = 0f;
    private float drawerMorph = 0f;
    private final UiAnim.Spring shellW = new UiAnim.Spring(170f);
    private final UiAnim.Spring shellH = new UiAnim.Spring(28f);
    private final UiAnim.Spring shellR = new UiAnim.Spring(14f);
    private boolean springsInitialized = false;
    private int islandQuickScroll = 0;
    private int quickDropX, quickDropY, quickDropW, quickDropH;
    private int islandTitleHitX, islandTitleHitY, islandTitleHitW, islandTitleHitH;
    private EditBox islandSearchBox;
    private static String islandSearchQuery = "";
    private List<YtDlpMusicManager.SearchResult> islandSearchResults = List.of();
    private boolean islandSearching = false;
    private int islandSearchBgX, islandSearchBgY, islandSearchBgW, islandSearchBgH;
    private int islandSearchBtnX, islandSearchBtnY, islandSearchBtnW, islandSearchBtnH;
    private int islandPlayBtnX, islandPlayBtnY, islandPlayBtnW, islandPlayBtnH;
    private enum IslandSubTab { RECENT("Recent"), SEARCH("Search"), QUEUE("Queue"); final String label; IslandSubTab(String l) { this.label = l; } }
    private IslandSubTab islandSubTab = IslandSubTab.RECENT;
    private float islandSubTabIndicator = 0f;
    private int islandSubBarX, islandSubBarY, islandSubBarW, islandSubBarH;
    private static final String ICON_SEARCH_RES = "/assets/pylive/textures/ui/icon_search_white.png";
    private static final String ICON_MUSIC_RES = "/assets/pylive/textures/ui/icon_music_white.png";
    private final List<QuickPillHit> quickPillHits = new ArrayList<>();
    private record QuickPillHit(int x, int y, int w, int h, String title, String url, boolean enqueueOnly) {
        boolean hit(double mx, double my) { return mx >= x && mx <= x + w && my >= y && my <= y + h; }
    }

    private float tabIndicatorPos = lastTab.ordinal();
    private float currentH = lastTab.preferredH;
    private float tabSlideOffset = 0f;
    private long lastFrameNanos = System.nanoTime();
    private static float coverSpinRad = 0f;
    private static String lastSpinTrackKey = "";

    private int chatScrollFromBottom = 0;
    private int giftScroll = 0;
    private int queueScroll = 0;
    private int topTapScroll = 0;
    private int topGiftScroll = 0;
    private int recentFollowScroll = 0;

    // Simulation EditBoxes (active only when activeTab == SIMULASI)
    private EditBox simUserBox;
    private EditBox simGiftSearchBox;
    private EditBox simChatBox;
    private boolean simGiftDropdownOpen = false;
    private List<GiftCatalog.GiftEntry> simGiftMatches = List.of();
    private int simDropdownX, simDropdownY, simDropdownW, simDropdownH, simDropdownRowH = 22;

    // Layout bounds & hitboxes
    private int drawerX, drawerY, drawerW, drawerH;
    private int tabBarX, tabBarY, tabBarW, tabBarH;
    private int mediaAreaX, mediaAreaY, mediaAreaW, mediaAreaH;
    private int repBtnX, repBtnY, repBtnW, repBtnH;
    private int prevBtnX, prevBtnY, prevBtnW, prevBtnH;
    private int playBtnX, playBtnY, playBtnW, playBtnH;
    private int skipBtnX, skipBtnY, skipBtnW, skipBtnH;
    private int favBtnX, favBtnY, favBtnW, favBtnH;
    private long volOverlayUntilMs = 0L;

    private int chatBoxX, chatBoxY, chatBoxW, chatBoxH;
    private int giftBoxX, giftBoxY, giftBoxW, giftBoxH;
    private int queueBoxX, queueBoxY, queueBoxW, queueBoxH;
    private int tapBoxX, tapBoxY, tapBoxW, tapBoxH;
    private int topGiftBoxX, topGiftBoxY, topGiftBoxW, topGiftBoxH;
    private int followBoxX, followBoxY, followBoxW, followBoxH;

    // Simulasi button hitboxes
    private int simUserBgX, simUserBgY, simUserBgW, simUserBgH;
    private int simGiftBgX, simGiftBgY, simGiftBgW, simGiftBgH;
    private int simChatBgX, simChatBgY, simChatBgW, simChatBgH;
    private int simTogGiftX, simTogGiftY, simTogGiftW, simTogGiftH;
    private int simGiftCntX, simGiftCntY, simGiftCntW, simGiftCntH;
    private int simTogChatX, simTogChatY, simTogChatW, simTogChatH;
    private int simTogFollowX, simTogFollowY, simTogFollowW, simTogFollowH;
    private int simTogShareX, simTogShareY, simTogShareW, simTogShareH;
    private int simTestBtnX, simTestBtnY, simTestBtnW, simTestBtnH;

    public PyLiveTabDrawerScreen() {
        this(null);
    }

    public PyLiveTabDrawerScreen(Screen returnScreen) {
        super(Component.literal("PyLive Drawer"));
        this.returnScreen = returnScreen;
        PyLiveSoundManager.play(PyLiveSoundManager.UI_OPEN);
    }

    public static long getLastCloseMs() {
        return lastCloseMs;
    }

    @Override
    protected void init() {
        clearWidgets();
        simUserBox = null;
        simGiftSearchBox = null;
        simChatBox = null;
        islandSearchBox = null;

        if (!expandedToDrawer && islandSubTab == IslandSubTab.SEARCH) {
            int islandW = Math.min(284, Math.max(242, width - 28));
            int dropW = Math.min(islandW, 268);
            int dropX = (width - dropW) / 2;
            int searchY = Math.clamp(PyLiveConfig.get().notchOffsetY, 4, 14) + 56 + 6;
            islandSearchBox = new EditBox(font, dropX + 10, searchY + 7, Math.max(80, dropW - 60), 12, Component.empty());
            islandSearchBox.setBordered(false);
            islandSearchBox.setMaxLength(140);
            islandSearchBox.setValue(islandSearchQuery);
            islandSearchBox.setResponder(v -> {
                islandSearchQuery = v;
                if (v == null || v.isBlank()) {
                    islandSearchResults = List.of();
                    islandSearching = false;
                    islandQuickScroll = 0;
                }
            });
            addRenderableWidget(islandSearchBox);
        }

        if (expandedToDrawer && activeTab == DrawerTab.SIMULASI) {
            int dw = Math.max(360, Math.min(width - 24, 520));
            int dx = (width - dw) / 2;
            int cx = dx + 14;
            int cw = dw - 28;
            int topY = 44;

            simUserBox = new EditBox(font, cx + 6, topY + 15, Math.max(80, cw / 2 - 20), 12, Component.empty());
            simUserBox.setBordered(false);
            simUserBox.setMaxLength(32);
            simUserBox.setValue(simUsername);
            simUserBox.setResponder(v -> simUsername = v);
            addRenderableWidget(simUserBox);

            simGiftSearchBox = new EditBox(font, cx + cw / 2 + 12, topY + 15, Math.max(80, cw / 2 - 22), 12, Component.empty());
            simGiftSearchBox.setBordered(false);
            simGiftSearchBox.setMaxLength(48);
            simGiftSearchBox.setValue(simGiftQuery);
            simGiftSearchBox.setResponder(v -> {
                simGiftQuery = v;
                simGiftMatches = GiftCatalog.searchAll(v, 6);
                simGiftDropdownOpen = !v.isBlank() && !simGiftMatches.isEmpty();
            });
            addRenderableWidget(simGiftSearchBox);

            simChatBox = new EditBox(font, cx + 6, topY + 56, Math.max(120, cw - 20), 12, Component.empty());
            simChatBox.setBordered(false);
            simChatBox.setMaxLength(160);
            simChatBox.setValue(simChatText);
            simChatBox.setResponder(v -> simChatText = v);
            addRenderableWidget(simChatBox);

            simGiftMatches = GiftCatalog.searchAll(simGiftQuery, 6);
        }
    }

    private void switchTab(DrawerTab next) {
        if (next == activeTab) return;
        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
        tabSlideOffset = next.ordinal() > activeTab.ordinal() ? 1.0f : -1.0f;
        activeTab = next;
        lastTab = next;
        simGiftDropdownOpen = false;
        init();
    }

    private void triggerQuickSearch() {
        String q = islandSearchBox != null ? islandSearchBox.getValue().trim() : islandSearchQuery.trim();
        if (q.isEmpty()) {
            islandSearchResults = List.of();
            islandSearching = false;
            islandQuickScroll = 0;
            return;
        }
        islandSearching = true;
        islandQuickScroll = 0;
        YtDlpMusicManager.searchTracksAsync(q).thenAccept(res -> {
            if (minecraft != null) {
                minecraft.execute(() -> {
                    islandSearching = false;
                    islandSearchResults = res != null ? res : List.of();
                    islandQuickScroll = 0;
                });
            }
        });
    }

    private void finishCloseNow() {
        lastCloseMs = System.currentTimeMillis();
        if (minecraft != null) {
            McUiCompat.setScreen(minecraft, returnScreen);
        } else {
            super.onClose();
        }
    }

    @Override
    public void onClose() {
        if (closing) return;
        closing = true;
        closeProgress = 0f;
        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLOSE);
        clearWidgets();
        islandSearchBox = null;
        simUserBox = null;
        simGiftSearchBox = null;
        simChatBox = null;
    }

    @Override
    //? if >=26.2 {
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
    //?} else {
    /*public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {*/
    //?}
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveConfig.UiTheme theme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.PillStyle pStyle = cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
        PyLiveConfig.GuiAnimationLevel animLvl = cfg.guiAnimation != null ? cfg.guiAnimation : PyLiveConfig.GuiAnimationLevel.BALANCED;

        long nowNanos = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0.001f, (nowNanos - lastFrameNanos) / 1_000_000_000f));
        lastFrameNanos = nowNanos;

        // Snappy, lag-free opening animation
        float openSpeed = animLvl == PyLiveConfig.GuiAnimationLevel.LIGHT ? 14f : 7.5f;
        openProgress = Math.min(1f, openProgress + dt * openSpeed);
        YtDlpMusicManager.Track spinTrack = YtDlpMusicManager.getCurrentTrack();
        String spinKey = spinTrack == null ? "" : (spinTrack.title() + "|" + spinTrack.pageUrl());
        if (!spinKey.equals(lastSpinTrackKey)) {
            lastSpinTrackKey = spinKey;
            coverSpinRad = 0f;
        }
        if (cfg.spinMusicCoverArt && spinTrack != null && !YtDlpMusicManager.isPaused()) {
            coverSpinRad = (float) ((coverSpinRad + dt * (Math.PI * 2.0 / 20.0)) % (Math.PI * 2.0));
        } else if (!cfg.spinMusicCoverArt) {
            coverSpinRad = 0f;
        }

        float alpha = GlassThemeRenderer.easeOutCubic(openProgress);
        if (animLvl == PyLiveConfig.GuiAnimationLevel.LIGHT) {
            tabIndicatorPos = activeTab.ordinal();
            tabSlideOffset = 0f;
        } else {
            tabIndicatorPos += (activeTab.ordinal() - tabIndicatorPos) * Math.min(1f, dt * 20f);
            tabSlideOffset += (0f - tabSlideOffset) * Math.min(1f, dt * 18f);
            if (Math.abs(tabSlideOffset) < 0.005f) tabSlideOffset = 0f;
        }

        int targetW = Math.min(width - 24, 520);
        int targetH = Math.min(height - 20, activeTab.preferredH);
        currentH += (targetH - currentH) * Math.min(1f, dt * 18f);

        PyLiveNotchHud.stepAudioVisuals(dt);
        if (!springsInitialized) {
            springsInitialized = true;
            shellW.snap(Math.max(120f, PyLiveNotchHud.getLastBoxW()));
            shellH.snap(Math.max(24f, PyLiveNotchHud.getLastBoxH()));
            shellR.snap(pStyle == PyLiveConfig.PillStyle.SHARP_GLASS ? 5f : Math.min(PyLiveNotchHud.getLastBoxH() * 0.5f, 14f));
        }

        int tintRgb = cfg.masterGlassColorRgb & 0xFFFFFF;
        int accentRgb = theme.accentRgb & 0xFFFFFF;
        int fullW = Math.max(360, targetW);
        int fullH = Math.max(146, Math.round(currentH));
        int islandW = Math.min(284, Math.max(242, width - 28));
        int islandH = 56;

        if (closing) {
            closeProgress = Math.min(1f, closeProgress + dt * 4.2f);
            if (closeProgress >= 1f) {
                finishCloseNow();
                return;
            }
        }
        float closeEase = closing ? (1f - (float) Math.pow(1f - closeProgress, 3.0)) : 0f;
        float closeFade = closing ? Math.max(0f, 1f - closeEase * 1.15f) : 1f;
        alpha *= closeFade;
        islandSubTabIndicator += (islandSubTab.ordinal() - islandSubTabIndicator) * Math.min(1f, dt * 18f);

        float compactW = Math.max(132f, PyLiveNotchHud.getLastBoxW());
        float compactH = Math.max(26f, PyLiveNotchHud.getLastBoxH());
        float compactR = pStyle == PyLiveConfig.PillStyle.SHARP_GLASS ? 5f : Math.min(compactH * 0.5f, 14f);

        float goalW = closing ? compactW : (expandedToDrawer ? fullW : islandW);
        float goalH = closing ? compactH : (expandedToDrawer ? fullH : islandH);
        float goalR = closing ? compactR : (pStyle == PyLiveConfig.PillStyle.SHARP_GLASS ? 6f : (expandedToDrawer ? 16f : 18f));

        // Critically damped silk spring for smooth Dynamic Island morph
        float stiff = closing ? 310f : 285f;
        float damp = closing ? 33f : 31f;
        float curW = shellW.step(goalW, stiff, damp, dt);
        float curH = shellH.step(goalH, stiff, damp, dt);
        float curR = shellR.step(goalR, stiff, damp, dt);

        drawerMorph = UiAnim.expDecay(drawerMorph, (expandedToDrawer && !closing) ? 1.0f : 0.0f, 15.0f, dt);

        drawerW = Math.max(120, Math.round(curW));
        drawerH = Math.max(26, Math.round(curH));
        drawerX = (width - drawerW) / 2;
        drawerY = Math.clamp(cfg.notchOffsetY, 4, 14);
        int curRad = Math.max(4, Math.round(curR));

        // Unified Liquid-Glass shell fading smoothly with open/close spring
        float shellAlpha = Math.clamp(openProgress * 1.8f, 0f, 1f) * closeFade;
        GlassThemeRenderer.drawGlassCard(g, drawerX, drawerY, drawerW, drawerH, curRad, Math.max(0.08f, shellAlpha), false);

        if (!expandedToDrawer || drawerMorph < 0.45f) {
            float islAlpha = Math.clamp(1.0f - drawerMorph * 2.2f, 0f, 1f) * Math.clamp(openProgress * 2.2f, 0f, 1f) * closeFade;
            if (islAlpha > 0.04f) {
                renderInteractiveIslandStage(g, cfg, theme, pStyle, drawerX, drawerY, drawerW, drawerH, mouseX, mouseY, islAlpha);
            }
            if (!closing && islandSearchBox != null && islandSubTab == IslandSubTab.SEARCH) {
                //? if >=26.2 {
                super.extractRenderState(g, mouseX, mouseY, partialTick);
                //?} else {
                /*super.render(g, mouseX, mouseY, partialTick);*/
                //?}
            }
            return;
        }
        alpha = Math.clamp((drawerMorph - 0.45f) / 0.55f, 0f, 1f);

        // Clean Borderless Top Tab Bar (matching Studio UI sidebar hover & active animation)
        tabBarH = 24;
        tabBarW = drawerW - 24;
        tabBarX = drawerX + 12;
        tabBarY = drawerY + 7;

        DrawerTab[] tabs = DrawerTab.values();
        int singleTabW = tabBarW / tabs.length;
        int tabPillR = Math.min(10, pStyle.maxRadius + 2);

        // Smooth hover pill per tab (just like Studio UI sidebar!)
        for (int i = 0; i < tabs.length; i++) {
            int tx = tabBarX + i * singleTabW;
            boolean isActive = (tabs[i] == activeTab);
            boolean hov = !isActive && hit(mouseX, mouseY, tx, tabBarY, singleTabW, tabBarH);
            float hp = UiAnim.smooth("drawer_tab_hov:" + i, hov ? 1.0f : 0.0f, 16.0f, dt);
            if (hp > 0.02f) {
                GlassThemeRenderer.drawRoundedRect(g, tx + 3, tabBarY + 3, singleTabW - 6, tabBarH - 6, tabPillR,
                    GlassThemeRenderer.applyAlpha(0x28FFFFFF, alpha * hp));
            }
        }

        // Smooth sliding borderless active pill
        int pillX = tabBarX + Math.round(tabIndicatorPos * singleTabW) + 3;
        GlassThemeRenderer.drawRoundedRect(g, pillX, tabBarY + 3, singleTabW - 6, tabBarH - 6, tabPillR,
            GlassThemeRenderer.applyAlpha((0x56 << 24) | accentRgb, alpha));

        for (int i = 0; i < tabs.length; i++) {
            DrawerTab t = tabs[i];
            int tx = tabBarX + i * singleTabW;
            boolean isActive = (t == activeTab);
            boolean hov = hit(mouseX, mouseY, tx, tabBarY, singleTabW, tabBarH);
            int col = isActive ? 0xFFFFFFFF : (hov ? 0xFFF2F2FF : 0xFFC2C6D8);
            int labelW = PyLiveFont.width(font, t.label, true);
            int startX = tx + Math.max(4, (singleTabW - (14 + labelW)) / 2);
            PyLiveFont.drawIcon(g, font, t.icon, startX, tabBarY + 7, GlassThemeRenderer.applyAlpha(col, alpha));
            PyLiveFont.draw(g, font, t.label, startX + 14, tabBarY + 8, GlassThemeRenderer.applyAlpha(col, alpha), true, true);
        }

        int contentX = drawerX + 14 + Math.round(tabSlideOffset * 20f * animLvl.slideScale);
        int contentY = tabBarY + tabBarH + 6;
        int contentW = drawerW - 28;
        int contentH = drawerH - (contentY - drawerY) - 8;
        float contentAlpha = alpha * Math.max(0.25f, 1f - Math.abs(tabSlideOffset) * 0.75f);

        switch (activeTab) {
            case DASHBOARD -> renderDashboardTab(g, contentX, contentY, contentW, contentH, contentAlpha, theme, pStyle, tintRgb);
            case MEDIA -> renderMediaTab(g, contentX, contentY, contentW, contentH, contentAlpha, mouseX, mouseY, theme, pStyle, tintRgb);
            case PERFORMANCE -> renderPerformanceTab(g, contentX, contentY, contentW, contentH, contentAlpha, theme, pStyle, tintRgb);
            case SIMULASI -> renderSimulasiTab(g, contentX, contentY, contentW, contentH, contentAlpha, mouseX, mouseY, theme, pStyle, tintRgb);
        }

        // Render EditBoxes (Simulasi tab) above backgrounds
        //? if >=26.2 {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        //?} else {
        /*super.render(g, mouseX, mouseY, partialTick);*/
        //?}

        // Render Gift Recommendation Dropdown LAST so it always floats cleanly above inputs & buttons
        if (activeTab == DrawerTab.SIMULASI && simGiftDropdownOpen && !simGiftMatches.isEmpty()) {
            renderGiftDropdown(g, mouseX, mouseY, alpha, theme);
        }
    }

    //? if >=26.2 {
    private void renderSimulasiTab(GuiGraphicsExtractor g, int x, int y, int w, int h, float a, int mouseX, int mouseY,
    //?} else {
    /*private void renderSimulasiTab(GuiGraphics g, int x, int y, int w, int h, float a, int mouseX, int mouseY,*/
    //?}
                                   PyLiveConfig.UiTheme theme, PyLiveConfig.PillStyle pStyle, int tintRgb) {
        int accentRgb = theme.accentRgb & 0xFFFFFF;
        int borderRgb = theme.borderAccentRgb & 0xFFFFFF;
        int halfW = (w - 8) / 2;

        // Row 1: Username Sample (left) + Gift Search (right)
        PyLiveFont.drawScaled(g, font, "Username Sample", x + 2, y, GlassThemeRenderer.applyAlpha(0xFFD4D6EA, a), false, true, 2);
        simUserBgX = x; simUserBgY = y + 11; simUserBgW = halfW; simUserBgH = 20;
        GlassThemeRenderer.drawRoundedRect(g, simUserBgX, simUserBgY, simUserBgW, simUserBgH, 7,
            GlassThemeRenderer.applyAlpha(0x28121420, a));
        if (simUserBox != null) {
            simUserBox.setX(simUserBgX + 6);
            simUserBox.setY(simUserBgY + 5);
            simUserBox.setWidth(Math.max(40, simUserBgW - 12));
        }

        String selGiftLabel = simSelectedGift != null ? ("Gift: " + simSelectedGift.name() + " (" + simSelectedGift.coins() + "c)") : "Cari Gift TikTok";
        PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, selGiftLabel, halfW - 4, true, 2),
            x + halfW + 10, y, GlassThemeRenderer.applyAlpha(0xFFFDE68A, a), false, true, 2);
        simGiftBgX = x + halfW + 8; simGiftBgY = y + 11; simGiftBgW = w - halfW - 8; simGiftBgH = 20;
        GlassThemeRenderer.drawRoundedRect(g, simGiftBgX, simGiftBgY, simGiftBgW, simGiftBgH, 7,
            GlassThemeRenderer.applyAlpha(simGiftDropdownOpen ? 0x3C121420 : 0x28121420, a));
        if (simGiftSearchBox != null) {
            simGiftSearchBox.setX(simGiftBgX + 6);
            simGiftSearchBox.setY(simGiftBgY + 5);
            simGiftSearchBox.setWidth(Math.max(40, simGiftBgW - 12));
        }

        // Row 2: Chat Input Text
        int row2Y = y + 40;
        PyLiveFont.drawScaled(g, font, "Teks Chat Sample (bisa ketik !pyreq juga)", x + 2, row2Y,
            GlassThemeRenderer.applyAlpha(0xFFD4D6EA, a), false, true, 2);
        simChatBgX = x; simChatBgY = row2Y + 11; simChatBgW = w; simChatBgH = 20;
        GlassThemeRenderer.drawRoundedRect(g, simChatBgX, simChatBgY, simChatBgW, simChatBgH, 7,
            GlassThemeRenderer.applyAlpha(0x28121420, a));
        if (simChatBox != null) {
            simChatBox.setX(simChatBgX + 6);
            simChatBox.setY(simChatBgY + 5);
            simChatBox.setWidth(Math.max(60, simChatBgW - 12));
        }

        // Row 3: Event Pick Toggles (Gift + Count, Chat, Follow, Share)
        int row3Y = row2Y + 40;
        PyLiveFont.drawScaled(g, font, "Pilih Event yang Akan Dites:", x + 2, row3Y,
            GlassThemeRenderer.applyAlpha(0xFFB8BCD0, a), false, false, 2);
        int pillY = row3Y + 12;
        int pillH = 20;
        int gap = 5;

        simTogGiftX = x; simTogGiftY = pillY; simTogGiftW = 64; simTogGiftH = pillH;
        simGiftCntX = simTogGiftX + simTogGiftW + 3; simGiftCntY = pillY; simGiftCntW = 34; simGiftCntH = pillH;
        simTogChatX = simGiftCntX + simGiftCntW + gap; simTogChatY = pillY; simTogChatW = 62; simTogChatH = pillH;
        simTogFollowX = simTogChatX + simTogChatW + gap; simTogFollowY = pillY; simTogFollowW = 72; simTogFollowH = pillH;
        simTogShareX = simTogFollowX + simTogFollowW + gap; simTogShareY = pillY; simTogShareW = 66; simTogShareH = pillH;

        drawSimTogglePill(g, simTogGiftX, simTogGiftY, simTogGiftW, simTogGiftH, "Gift", simEnableGift, mouseX, mouseY, a, accentRgb, borderRgb);
        boolean cntHov = hit(mouseX, mouseY, simGiftCntX, simGiftCntY, simGiftCntW, simGiftCntH);
        GlassThemeRenderer.drawRoundedRect(g, simGiftCntX, simGiftCntY, simGiftCntW, simGiftCntH, 9,
            GlassThemeRenderer.applyAlpha(cntHov ? 0x38FFFFFF : 0x1CFFFFFF, a));
        String cntStr = "x" + simGiftCount;
        int cw2 = PyLiveFont.widthScaled(font, cntStr, true, 2);
        PyLiveFont.drawScaled(g, font, cntStr, simGiftCntX + (simGiftCntW - cw2) / 2, simGiftCntY + 6,
            GlassThemeRenderer.applyAlpha(0xFFFDE68A, a), false, true, 2);

        drawSimTogglePill(g, simTogChatX, simTogChatY, simTogChatW, simTogChatH, "Chat", simEnableChat, mouseX, mouseY, a, accentRgb, borderRgb);
        drawSimTogglePill(g, simTogFollowX, simTogFollowY, simTogFollowW, simTogFollowH, "Follow", simEnableFollow, mouseX, mouseY, a, accentRgb, borderRgb);
        drawSimTogglePill(g, simTogShareX, simTogShareY, simTogShareW, simTogShareH, "Share", simEnableShare, mouseX, mouseY, a, accentRgb, borderRgb);

        // Bottom-Right Corner: Sleek Liquid-Glass Test Button
        simTestBtnW = 86;
        simTestBtnH = 22;
        simTestBtnX = x + w - simTestBtnW;
        simTestBtnY = y + h - simTestBtnH;
        boolean testHov = hit(mouseX, mouseY, simTestBtnX, simTestBtnY, simTestBtnW, simTestBtnH);
        int testFill = testHov ? ((0x58 << 24) | accentRgb) : ((0x32 << 24) | accentRgb);
        int testBorder = testHov ? 0xDDFFFFFF : ((0x96 << 24) | borderRgb);
        GlassThemeRenderer.drawInnerSurface(g, simTestBtnX, simTestBtnY, simTestBtnW, simTestBtnH, 11,
            GlassThemeRenderer.applyAlpha(testFill, a), GlassThemeRenderer.applyAlpha(testBorder, a));
        // Subtle top liquid-glass specular sheen
        g.fill(simTestBtnX + 10, simTestBtnY + 1, simTestBtnX + simTestBtnW - 10, simTestBtnY + 2,
            GlassThemeRenderer.applyAlpha(testHov ? 0x70FFFFFF : 0x42FFFFFF, a));
        String testLbl = "▶ Test";
        int tw = PyLiveFont.width(font, testLbl, true);
        PyLiveFont.draw(g, font, testLbl, simTestBtnX + (simTestBtnW - tw) / 2, simTestBtnY + 6,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), true, true);
    }

    //? if >=26.2 {
    private void drawSimTogglePill(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean on,
    //?} else {
    /*private void drawSimTogglePill(GuiGraphics g, int x, int y, int w, int h, String label, boolean on,*/
    //?}
                                   int mouseX, int mouseY, float a, int accentRgb, int borderRgb) {
        boolean hov = hit(mouseX, mouseY, x, y, w, h);
        int fill = on ? ((0x58 << 24) | accentRgb) : (hov ? 0x2EFFFFFF : 0x16FFFFFF);
        GlassThemeRenderer.drawRoundedRect(g, x, y, w, h, h / 2, GlassThemeRenderer.applyAlpha(fill, a));
        String txt = (on ? "✓ " : "") + label;
        int tw = PyLiveFont.widthScaled(font, txt, on, 2);
        PyLiveFont.drawScaled(g, font, txt, x + (w - tw) / 2, y + 6,
            GlassThemeRenderer.applyAlpha(on ? 0xFFFFFFFF : 0xFFC8CCD8, a), false, on, 2);
    }

    //? if >=26.2 {
    private void renderGiftDropdown(GuiGraphicsExtractor g, int mouseX, int mouseY, float a, PyLiveConfig.UiTheme theme) {
    //?} else {
    /*private void renderGiftDropdown(GuiGraphics g, int mouseX, int mouseY, float a, PyLiveConfig.UiTheme theme) {*/
    //?}
        int borderRgb = theme.borderAccentRgb & 0xFFFFFF;
        int count = Math.min(6, simGiftMatches.size());
        simDropdownRowH = 22;
        simDropdownW = Math.max(simGiftBgW, 210);
        simDropdownX = Math.min(simGiftBgX, width - simDropdownW - 8);
        simDropdownY = simGiftBgY + simGiftBgH + 3;
        simDropdownH = count * simDropdownRowH + 8;

        GlassThemeRenderer.drawRoundedRect(g, simDropdownX - 1, simDropdownY - 1, simDropdownW + 2, simDropdownH + 2, 10,
            GlassThemeRenderer.applyAlpha(0x70000000, a));
        GlassThemeRenderer.drawInnerSurface(g, simDropdownX, simDropdownY, simDropdownW, simDropdownH, 9,
            GlassThemeRenderer.applyAlpha(0xF2151822, a), GlassThemeRenderer.applyAlpha((0x88 << 24) | borderRgb, a));

        for (int i = 0; i < count; i++) {
            GiftCatalog.GiftEntry ge = simGiftMatches.get(i);
            int ry = simDropdownY + 4 + i * simDropdownRowH;
            boolean hov = hit(mouseX, mouseY, simDropdownX + 4, ry, simDropdownW - 8, simDropdownRowH - 2);
            boolean sel = simSelectedGift != null && simSelectedGift.name().equalsIgnoreCase(ge.name());
            if (hov || sel) {
                GlassThemeRenderer.drawRoundedRect(g, simDropdownX + 4, ry, simDropdownW - 8, simDropdownRowH - 2, 6,
                    GlassThemeRenderer.applyAlpha(hov ? 0x38FFFFFF : 0x24FFFFFF, a));
            }
            int iconX = simDropdownX + 8;
            int iconY = ry + 2;
            boolean queued = GiftIconManager.queueGiftIcon(ge.name(), iconX, iconY, 16, a);
            if (!queued) {
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_GIFT, iconX + 3, iconY + 3, GlassThemeRenderer.applyAlpha(ge.colorArgb(), a));
            }
            String idStr = "(id: " + ge.id() + ")";
            int idW = PyLiveFont.widthScaled(font, idStr, false, 1);
            int nameMaxW = Math.max(40, simDropdownW - 34 - idW - 8);
            PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, ge.name(), nameMaxW, true, 2),
                iconX + 20, ry + 2, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), false, true, 2);
            PyLiveFont.drawScaled(g, font, ge.coins() + " Coin", iconX + 20, ry + 11,
                GlassThemeRenderer.applyAlpha(0xFFFB923C, a), false, false, 1);
            PyLiveFont.drawScaled(g, font, idStr, simDropdownX + simDropdownW - idW - 8, ry + 10,
                GlassThemeRenderer.applyAlpha(0xFF94A3B8, a), false, false, 1);
        }
    }

    private void fireSimulationTest() {
        String user = (simUsername == null || simUsername.isBlank()) ? "PyroTester" : simUsername.trim();
        String handle = user.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9_.]", "");
        if (handle.isBlank()) handle = "pyrotester";
        boolean fired = false;

        if (simEnableGift && simSelectedGift != null) {
            StreamEventBus.publish(StreamEvent.gift(
                StreamPlatform.TIKTOK, handle, user,
                simSelectedGift.id(), simSelectedGift.name(),
                simGiftCount, Math.max(1, simSelectedGift.coins()),
                "sim:" + handle + ":" + simSelectedGift.id() + ":" + System.currentTimeMillis()
            ));
            fired = true;
        }
        if (simEnableChat) {
            String msg = (simChatText == null || simChatText.isBlank()) ? "Test chat dari Simulasi!" : simChatText.trim();
            StreamEventBus.publish(StreamEvent.chatWithAvatar(
                StreamPlatform.TIKTOK, handle, user, msg,
                true, true, true, "", ""
            ));
            fired = true;
        }
        if (simEnableFollow) {
            StreamEventBus.publish(StreamEvent.simple(StreamEvent.Type.FOLLOW, StreamPlatform.TIKTOK, handle, user));
            fired = true;
        }
        if (simEnableShare) {
            StreamEventBus.publish(StreamEvent.simple(StreamEvent.Type.SHARE, StreamPlatform.TIKTOK, handle, user));
            fired = true;
        }
        PyLiveSoundManager.play(fired ? PyLiveSoundManager.UI_CLICK : PyLiveSoundManager.UI_ERROR);
    }

    //? if >=26.2 {
    private void renderDashboardTab(GuiGraphicsExtractor g, int x, int y, int w, int h, float a,
    //?} else {
    /*private void renderDashboardTab(GuiGraphics g, int x, int y, int w, int h, float a,*/
    //?}
                                    PyLiveConfig.UiTheme theme, PyLiveConfig.PillStyle pStyle, int tintRgb) {
        int cardR = Math.min(11, pStyle.maxRadius + 1);
        int surfaceFill = (0x36 << 24) | tintRgb;
        int surfaceBorder = pStyle.neonOutline ? ((0x48 << 24) | (theme.borderAccentRgb & 0xFFFFFF)) : 0x2EFFFFFF;

        int statsH = 22;
        boolean live = LiveSessionStats.isConnected();
        int wifiCol = live ? 0xFF34C759 : 0xFFFF6961;
        String[] statIcons = {
            PyLiveFont.ICO_EYE, PyLiveFont.ICO_USER, PyLiveFont.ICO_GIFT,
            PyLiveFont.ICO_STAR, PyLiveFont.ICO_HEART, PyLiveFont.ICO_CURVED_SHARE
        };
        String[] vals = {
            compact(LiveSessionStats.getCurrentViewers()), compact(LiveSessionStats.getTotalViewerJoins()),
            compact(LiveSessionStats.getTotalGiftsCount()), compact(LiveSessionStats.getTotalGiftCoins()),
            compact(LiveSessionStats.getTotalTapTaps()), compact(LiveSessionStats.getTotalShares())
        };
        int[] accents = {
            0xFF60A5FA, 0xFF38BDF8, 0xFFFB7185, 0xFFFACC15,
            (0xFF << 24) | (theme.borderAccentRgb & 0xFFFFFF), 0xFFFB923C
        };

        int gap = 4;
        int wifiW = 24;
        PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_WIFI, x + (wifiW - 10) / 2, y + 6, GlassThemeRenderer.applyAlpha(wifiCol, a));

        int remX = x + wifiW + gap;
        int remW = w - wifiW - gap;
        int cardW = (remW - gap * (statIcons.length - 1)) / statIcons.length;
        for (int i = 0; i < statIcons.length; i++) {
            int cx = remX + i * (cardW + gap);
            String valStr = ": " + vals[i];
            int valW = PyLiveFont.widthScaled(font, valStr, true, 2);
            int totalW = 12 + valW;
            int sx = cx + Math.max(4, (cardW - totalW) / 2);
            PyLiveFont.drawIcon(g, font, statIcons[i], sx, y + 6, GlassThemeRenderer.applyAlpha(accents[i], a));
            PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, valStr, Math.max(12, cardW - 18), true, 2),
                sx + 12, y + 7, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), false, true, 2);
        }

        int bottomY = y + statsH + 6;
        int bottomH = Math.max(54, h - (bottomY - y));
        int leftW = Math.round(w * 0.62f) - 3;
        int rightW = w - leftW - 6;

        // Clean unified hairline dividers (matching Music tab)
        g.fill(x + 4, bottomY - 3, x + w - 4, bottomY - 2, GlassThemeRenderer.applyAlpha(0x28FFFFFF, a));
        g.fill(x + leftW + 3, bottomY + 4, x + leftW + 4, bottomY + bottomH - 4, GlassThemeRenderer.applyAlpha(0x28FFFFFF, a));

        chatBoxX = x; chatBoxY = bottomY; chatBoxW = leftW; chatBoxH = bottomH;
        giftBoxX = x + leftW + 6; giftBoxY = bottomY; giftBoxW = rightW; giftBoxH = bottomH;
        PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_CHAT, chatBoxX + 8, chatBoxY + 6,
            GlassThemeRenderer.applyAlpha((0xFF << 24) | (theme.borderAccentRgb & 0xFFFFFF), a));
        PyLiveFont.draw(g, font, "Recent Chat (terbaru di bawah)", chatBoxX + 22, chatBoxY + 7,
            GlassThemeRenderer.applyAlpha(0xFFE0DEFA, a), false, true);

        List<StreamEvent> chats = LiveSessionStats.getRecentChats();
        int lineH = Math.max(11, PyLiveFont.lineHeight() + 1);
        int visibleLines = Math.max(1, (chatBoxH - 24) / lineH);
        chatScrollFromBottom = Math.clamp(chatScrollFromBottom, 0, Math.max(0, chats.size() - visibleLines));

        if (chats.isEmpty()) {
            PyLiveFont.draw(g, font, "Belum ada chat masuk...", chatBoxX + 8, chatBoxY + 24,
                GlassThemeRenderer.applyAlpha(0xFFE0E0EE, a), false, false);
        } else {
            record ChatRow(String nick, int nickCol, String text, boolean isFirstLine, int nickW) {}
            List<ChatRow> rows = new ArrayList<>();
            int maxFirstW = Math.max(40, chatBoxW - 22);
            int maxContW = Math.max(40, chatBoxW - 20);
            for (StreamEvent ev : chats) {
                String nick = PyLiveFont.clip(font, ev.nickname(), 76, true);
                int nickCol = ev.isModAuthor() ? ((0xFF << 24) | (theme.borderAccentRgb & 0xFFFFFF))
                    : (ev.isModerator() ? 0xFF4ADE80 : 0xFF7DD3FC);
                int nw = PyLiveFont.width(font, nick, true);
                String rawMsg = ev.message() == null ? "" : ev.message().trim();
                List<String> wrapped = wrapChatWords(rawMsg, Math.max(30, maxFirstW - nw - 6), maxContW);
                for (int wi = 0; wi < wrapped.size(); wi++) {
                    rows.add(new ChatRow(nick, nickCol, wrapped.get(wi), wi == 0, nw));
                }
            }
            chatScrollFromBottom = Math.clamp(chatScrollFromBottom, 0, Math.max(0, rows.size() - visibleLines));
            int endIdx = rows.size() - chatScrollFromBottom;
            int startIdx = Math.max(0, endIdx - visibleLines);
            int count = endIdx - startIdx;
            int firstY = chatBoxY + chatBoxH - 6 - count * lineH;
            for (int i = 0; i < count; i++) {
                ChatRow cr = rows.get(startIdx + i);
                int ry = firstY + i * lineH;
                if (cr.isFirstLine()) {
                    PyLiveFont.draw(g, font, cr.nick(), chatBoxX + 8, ry, GlassThemeRenderer.applyAlpha(cr.nickCol(), a), false, true);
                    PyLiveFont.draw(g, font, cr.text(), chatBoxX + 13 + cr.nickW(), ry, GlassThemeRenderer.applyAlpha(0xFFECECF6, a), false, false);
                } else {
                    PyLiveFont.draw(g, font, cr.text(), chatBoxX + 12, ry, GlassThemeRenderer.applyAlpha(0xFFECECF6, a), false, false);
                }
            }
        }

        // Clean borderless gift column
        PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_GIFT, giftBoxX + 8, giftBoxY + 6, GlassThemeRenderer.applyAlpha(0xFFFB7185, a));
        PyLiveFont.draw(g, font, "Recent Gifts", giftBoxX + 22, giftBoxY + 7,
            GlassThemeRenderer.applyAlpha(0xFFE0DEFA, a), false, true);

        List<StreamEvent> gifts = LiveSessionStats.getRecentGifts();
        int giftRowH = 18;
        int visGifts = Math.max(1, (giftBoxH - 24) / giftRowH);
        giftScroll = Math.clamp(giftScroll, 0, Math.max(0, gifts.size() - visGifts));
        if (gifts.isEmpty()) {
            PyLiveFont.draw(g, font, "Belum ada gift/donasi...", giftBoxX + 8, giftBoxY + 24,
                GlassThemeRenderer.applyAlpha(0xFFE0E0EE, a), false, false);
        } else {
            for (int i = 0; i < Math.min(visGifts, gifts.size() - giftScroll); i++) {
                StreamEvent ge = gifts.get(giftScroll + i);
                int ry = giftBoxY + 22 + i * giftRowH;
                int iconX = giftBoxX + 8;
                int iconY = ry + 1;
                boolean queued = ge.type() != StreamEvent.Type.DONATION
                    && ge.giftName() != null && !ge.giftName().isBlank()
                    && GiftIconManager.queueGiftIcon(ge.giftName(), iconX, iconY, 14, a);
                if (!queued) {
                    PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_GIFT, iconX + 2, iconY + 2,
                        GlassThemeRenderer.applyAlpha(ge.type() == StreamEvent.Type.DONATION ? 0xFFFACC15 : 0xFFFB7185, a));
                }
                String label = ge.type() == StreamEvent.Type.DONATION
                    ? (ge.nickname() + " • " + ge.giftName())
                    : (ge.count() > 1 ? (ge.nickname() + " ×" + ge.count()) : ge.nickname());
                PyLiveFont.draw(g, font, PyLiveFont.clip(font, label, Math.max(24, giftBoxW - 32)), giftBoxX + 26, ry + 4,
                    GlassThemeRenderer.applyAlpha(0xFFFDE68A, a), false, true);
            }
        }
    }

    //? if >=26.2 {
    private void renderMediaTab(GuiGraphicsExtractor g, int x, int y, int w, int h, float a, int mouseX, int mouseY,
    //?} else {
    /*private void renderMediaTab(GuiGraphics g, int x, int y, int w, int h, float a, int mouseX, int mouseY,*/
    //?}
                                PyLiveConfig.UiTheme theme, PyLiveConfig.PillStyle pStyle, int tintRgb) {
        int accentRgb = theme.accentRgb & 0xFFFFFF;
        int borderRgb = theme.borderAccentRgb & 0xFFFFFF;

        int leftW = Math.round(w * 0.59f) - 3;
        int rightW = w - leftW - 6;
        int rx = x + leftW + 6;
        mediaAreaX = x; mediaAreaY = y; mediaAreaW = leftW; mediaAreaH = h;
        queueBoxX = rx; queueBoxY = y; queueBoxW = rightW; queueBoxH = h;

        long nowMs = System.currentTimeMillis();
        long volRem = volOverlayUntilMs - nowMs;
        float volBlurAmt = volRem > 0 ? Math.min(1f, volRem / 260f) : 0f;
        float contentAlpha = a * (1f - 0.55f * volBlurAmt);

        // Subtle vertical divider only (no boxed cards around Music player or Queue)
        g.fill(x + leftW + 2, y + 10, x + leftW + 3, y + h - 10, GlassThemeRenderer.applyAlpha(0x26FFFFFF, contentAlpha));

        // Clean Pinterest Liquid-Glass Music Player (square rounded cover art, top-right Heart, clean bar & controls)
        YtDlpMusicManager.Track track = YtDlpMusicManager.getCurrentTrack();
        int artSize = Math.min(72, Math.max(54, h - 22));
        int artX = x + 10;
        int artY = y + (h - artSize) / 2;

        // Soft glass frame around rounded-square album art (no radial equalizer or circular vinyl)
        GlassThemeRenderer.drawInnerSurface(g, artX - 1, artY - 1, artSize + 2, artSize + 2, 11,
            GlassThemeRenderer.applyAlpha((0x2C << 24) | accentRgb, contentAlpha),
            GlassThemeRenderer.applyAlpha(0x52FFFFFF, contentAlpha));
        if (track != null && track.thumbnailUrl() != null && !track.thumbnailUrl().isBlank()) {
            DynamicGlImageRenderer.queueUrlImage(track.thumbnailUrl(), artX, artY, artSize, artSize, 10f, contentAlpha, false, borderRgb, 0f);
        } else {
            GlassThemeRenderer.drawRoundedRect(g, artX, artY, artSize, artSize, 10,
                GlassThemeRenderer.applyAlpha((0x32 << 24) | accentRgb, contentAlpha));
            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, artX + artSize / 2 - 5, artY + artSize / 2 - 5,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, contentAlpha));
        }

        int infoX = artX + artSize + 12;
        int infoW = Math.max(90, (x + leftW) - infoX - 10);
        int topInfoY = artY + 1;

        // Top-right Heart (Love) favorite button aligned cleanly with title row
        favBtnW = 20;
        favBtnH = 18;
        favBtnX = infoX + infoW - favBtnW;
        favBtnY = topInfoY - 2;
        boolean favHov = hit(mouseX, mouseY, favBtnX, favBtnY, favBtnW, favBtnH);
        boolean liked = YtDlpMusicManager.isCurrentTrackLiked();
        int favCol = liked ? 0xFFFF4D7D : (favHov ? 0xFFFFFFFF : 0xCCCFD4E6);
        if (favHov) {
            GlassThemeRenderer.drawRoundedRect(g, favBtnX, favBtnY, favBtnW, favBtnH, 9,
                GlassThemeRenderer.applyAlpha(0x28FF4D7D, contentAlpha));
        }
        PyLiveNotchHud.drawHeartIcon(g, favBtnX + (favBtnW - 9) / 2, favBtnY + 5, liked,
            GlassThemeRenderer.applyAlpha(favCol, contentAlpha));

        int titleW = Math.max(50, infoW - favBtnW - 6);
        String tTitle = track == null ? "Tidak ada lagu diputar" : track.title();
        String tAuthor = track == null ? "Cari di menu J atau !pyreq" : track.author();
        String tReq = track == null ? "Scroll area ini untuk atur Volume" : ("Requested by @" + track.requester());

        PyLiveFont.drawMarquee(g, font, tTitle, infoX, topInfoY, titleW,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, contentAlpha), true, true, PyLiveConfig.get().uiScale);
        PyLiveFont.draw(g, font, PyLiveFont.clip(font, tAuthor, titleW), infoX, topInfoY + 12,
            GlassThemeRenderer.applyAlpha(0xDDE4E8F5, contentAlpha), true, false);
        PyLiveFont.draw(g, font, PyLiveFont.clip(font, tReq, infoW), infoX, topInfoY + 23,
            GlassThemeRenderer.applyAlpha(0xAAAEB8CC, contentAlpha), true, false);

        // Sleek horizontal progress bar
        int barY = topInfoY + 38;
        String elapsedStr = track == null ? "0:00" : YtDlpMusicManager.formatDuration(YtDlpMusicManager.getElapsedSeconds());
        String totalStr = track == null ? "0:00" : YtDlpMusicManager.formatDuration(track.durationSec());
        int elW = PyLiveFont.width(font, elapsedStr);
        int totW = PyLiveFont.width(font, totalStr);
        int pBarX = infoX + elW + 6;
        int pBarW = Math.max(36, infoW - elW - totW - 12);
        float prog = YtDlpMusicManager.getProgress();
        int fillW = Math.max(3, Math.round(pBarW * prog));

        PyLiveFont.draw(g, font, elapsedStr, infoX, barY - 3, GlassThemeRenderer.applyAlpha(0xCCDFE4F2, contentAlpha), false, false);
        PyLiveFont.draw(g, font, totalStr, pBarX + pBarW + 6, barY - 3, GlassThemeRenderer.applyAlpha(0xCCDFE4F2, contentAlpha), false, false);
        GlassThemeRenderer.drawRoundedRect(g, pBarX, barY, pBarW, 3, 2, GlassThemeRenderer.applyAlpha(0x30FFFFFF, contentAlpha));
        GlassThemeRenderer.drawRoundedRect(g, pBarX, barY, fillW, 3, 2, GlassThemeRenderer.applyAlpha(0xF0FFFFFF, contentAlpha));
        GlassThemeRenderer.drawRoundedRect(g, pBarX + fillW - 3, barY - 2, 6, 6, 3,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, contentAlpha));

        // 4 Clean Liquid-Glass Controls: Repeat | Prev | Play/Pause | Next
        int ctrlH = 22;
        int ctrlY = barY + 10;
        int btnW = 24;
        int playW = 26;
        int gap = Math.max(8, Math.min(18, (infoW - btnW * 3 - playW) / 3));
        int totalCtrlW = btnW * 3 + playW + gap * 3;
        int cxStart = infoX + Math.max(0, (infoW - totalCtrlW) / 2);

        repBtnX  = cxStart;                  repBtnY  = ctrlY; repBtnW  = btnW;  repBtnH  = ctrlH;
        prevBtnX = repBtnX + btnW + gap;     prevBtnY = ctrlY; prevBtnW = btnW;  prevBtnH = ctrlH;
        playBtnX = prevBtnX + btnW + gap;    playBtnY = ctrlY; playBtnW = playW; playBtnH = ctrlH;
        skipBtnX = playBtnX + playW + gap;   skipBtnY = ctrlY; skipBtnW = btnW;  skipBtnH = ctrlH;

        boolean repHov  = hit(mouseX, mouseY, repBtnX, repBtnY, repBtnW, repBtnH);
        boolean prevHov = hit(mouseX, mouseY, prevBtnX, prevBtnY, prevBtnW, prevBtnH);
        boolean playHov = hit(mouseX, mouseY, playBtnX, playBtnY, playBtnW, playBtnH);
        boolean skipHov = hit(mouseX, mouseY, skipBtnX, skipBtnY, skipBtnW, skipBtnH);

        int repMode = YtDlpMusicManager.getRepeatMode();
        int repCol = repMode == 1 ? 0xFFFDE047 : (repMode == 2 ? 0xFF7DD3FC : (repHov ? 0xFFFFFFFF : 0xCCCBD5E1));
        if (repHov) GlassThemeRenderer.drawRoundedRect(g, repBtnX, repBtnY, repBtnW, repBtnH, 11, GlassThemeRenderer.applyAlpha(0x22FFFFFF, contentAlpha));
        drawRepeatVectorIcon(g, repBtnX + (btnW - 10) / 2, repBtnY + 6, GlassThemeRenderer.applyAlpha(repCol, contentAlpha));
        if (repMode == 1) {
            PyLiveFont.draw(g, font, "1", repBtnX + btnW - 7, repBtnY + 12, GlassThemeRenderer.applyAlpha(0xFFFDE047, contentAlpha), false, true);
        } else if (repMode == 2) {
            PyLiveFont.draw(g, font, "∞", repBtnX + btnW - 8, repBtnY + 11, GlassThemeRenderer.applyAlpha(0xFF7DD3FC, contentAlpha), false, true);
        }

        if (prevHov) GlassThemeRenderer.drawRoundedRect(g, prevBtnX, prevBtnY, prevBtnW, prevBtnH, 11, GlassThemeRenderer.applyAlpha(0x22FFFFFF, contentAlpha));
        drawPrevIcon(g, prevBtnX + (btnW - 10) / 2, prevBtnY + 6, GlassThemeRenderer.applyAlpha(prevHov ? 0xFFFFFFFF : 0xE6E2E8F0, contentAlpha));

        // Center Liquid-Glass Pause/Play pill button
        GlassThemeRenderer.drawInnerSurface(g, playBtnX, playBtnY, playBtnW, ctrlH, ctrlH / 2,
            GlassThemeRenderer.applyAlpha(playHov ? 0x52FFFFFF : 0x34FFFFFF, contentAlpha),
            GlassThemeRenderer.applyAlpha(playHov ? 0xCCFFFFFF : 0x72FFFFFF, contentAlpha));
        drawPlayPauseVectorIcon(g, playBtnX + (playBtnW - 10) / 2, playBtnY + 6, YtDlpMusicManager.isPaused(),
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, contentAlpha));

        if (skipHov) GlassThemeRenderer.drawRoundedRect(g, skipBtnX, skipBtnY, skipBtnW, skipBtnH, 11, GlassThemeRenderer.applyAlpha(0x22FFFFFF, contentAlpha));
        drawNextIcon(g, skipBtnX + (btnW - 10) / 2, skipBtnY + 6, GlassThemeRenderer.applyAlpha(skipHov ? 0xFFFFFFFF : 0xE6E2E8F0, contentAlpha));

        // Borderless Queue list on right side
        PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_QUEUE, queueBoxX + 9, queueBoxY + 7,
            GlassThemeRenderer.applyAlpha((0xFF << 24) | borderRgb, contentAlpha));
        List<YtDlpMusicManager.Track> queue = YtDlpMusicManager.getQueueSnapshot();
        PyLiveFont.draw(g, font, "Antrean Lagu (" + queue.size() + ")", queueBoxX + 23, queueBoxY + 8,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, contentAlpha), false, true);

        int qRowH = 24;
        int visQ = Math.max(1, (queueBoxH - 26) / qRowH);
        queueScroll = Math.clamp(queueScroll, 0, Math.max(0, queue.size() - visQ));
        if (queue.isEmpty()) {
            PyLiveFont.draw(g, font, "Antrean kosong", queueBoxX + 10, queueBoxY + 30,
                GlassThemeRenderer.applyAlpha(0xFF9898B0, contentAlpha), false, false);
            PyLiveFont.draw(g, font, "Ketik !pyreq <lagu> di live", queueBoxX + 10, queueBoxY + 44,
                GlassThemeRenderer.applyAlpha(0xFF787892, contentAlpha), false, false);
        } else {
            for (int i = 0; i < Math.min(visQ, queue.size() - queueScroll); i++) {
                YtDlpMusicManager.Track qt = queue.get(queueScroll + i);
                int ry = queueBoxY + 24 + i * qRowH;
                int avSz = 16;
                drawMiniAvatar(g, qt.requester(), qt.requester(), queueBoxX + 10, ry + (qRowH - avSz) / 2, avSz, accentRgb, contentAlpha);
                int txQ = queueBoxX + 10 + avSz + 6;
                int availQ = Math.max(30, queueBoxW - (txQ - queueBoxX) - 10);
                PyLiveFont.draw(g, font, PyLiveFont.clip(font, (queueScroll + i + 1) + ". " + qt.title(), availQ, true),
                    txQ, ry + 2, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, contentAlpha), false, true);
                PyLiveFont.draw(g, font, PyLiveFont.clip(font, "by @" + qt.requester() + " • " + YtDlpMusicManager.formatDuration(qt.durationSec()), availQ),
                    txQ, ry + 13, GlassThemeRenderer.applyAlpha(0xFFA8A8C4, contentAlpha), false, false);
            }
        }

        // Scroll Volume Overlay: blurs both Media & Queue and displays crisp % readout
        if (volBlurAmt > 0.01f) {
            int blurFill = GlassThemeRenderer.applyAlpha(0xB810121E, a * volBlurAmt);
            GlassThemeRenderer.drawRoundedRect(g, x, y, w, h, 10, blurFill);

            int volPct = YtDlpMusicManager.isMuted() ? 0 : Math.round(PyLiveConfig.get().musicVolume * 100f);
            String pctText = volPct + "%";
            int cardW = 136;
            int cardH = 52;
            int vx = x + (w - cardW) / 2;
            int vy = y + (h - cardH) / 2;
            GlassThemeRenderer.drawInnerSurface(g, vx, vy, cardW, cardH, 14,
                GlassThemeRenderer.applyAlpha((0x68 << 24) | accentRgb, a * volBlurAmt),
                GlassThemeRenderer.applyAlpha((0xB4 << 24) | borderRgb, a * volBlurAmt));

            PyLiveFont.drawIcon(g, font, volPct == 0 ? PyLiveFont.ICO_VOL_MUTE : PyLiveFont.ICO_VOL_HIGH,
                vx + 18, vy + 14, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a * volBlurAmt));
            PyLiveFont.draw(g, font, "Volume  " + pctText, vx + 34, vy + 14,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a * volBlurAmt), false, true);

            int barW = cardW - 28;
            int barX = vx + 14;
            int barY2 = vy + 33;
            int vFill = Math.max(2, Math.round(barW * (volPct / 100f)));
            GlassThemeRenderer.drawRoundedRect(g, barX, barY2, barW, 5, 2, GlassThemeRenderer.applyAlpha(0x36FFFFFF, a * volBlurAmt));
            GlassThemeRenderer.drawRoundedRect(g, barX, barY2, vFill, 5, 2, GlassThemeRenderer.applyAlpha((0xFF << 24) | borderRgb, a * volBlurAmt));
        }
    }

    //? if >=26.2 {
    private static void drawPrevIcon(GuiGraphicsExtractor g, int x, int y, int col) {
    //?} else {
    /*private static void drawPrevIcon(GuiGraphics g, int x, int y, int col) {*/
    //?}
        g.fill(x + 1, y + 1, x + 3, y + 9, col);
        g.fill(x + 4, y + 4, x + 9, y + 6, col);
        g.fill(x + 5, y + 3, x + 9, y + 7, col);
        g.fill(x + 7, y + 2, x + 9, y + 8, col);
        g.fill(x + 8, y + 1, x + 9, y + 9, col);
    }

    //? if >=26.2 {
    private static void drawNextIcon(GuiGraphicsExtractor g, int x, int y, int col) {
    //?} else {
    /*private static void drawNextIcon(GuiGraphics g, int x, int y, int col) {*/
    //?}
        g.fill(x + 7, y + 1, x + 9, y + 9, col);
        g.fill(x + 1, y + 1, x + 2, y + 9, col);
        g.fill(x + 1, y + 2, x + 3, y + 8, col);
        g.fill(x + 1, y + 3, x + 5, y + 7, col);
        g.fill(x + 1, y + 4, x + 6, y + 6, col);
    }

    //? if >=26.2 {
    private static void drawPlayPauseVectorIcon(GuiGraphicsExtractor g, int x, int y, boolean paused, int col) {
    //?} else {
    /*private static void drawPlayPauseVectorIcon(GuiGraphics g, int x, int y, boolean paused, int col) {*/
    //?}
        if (paused) {
            g.fill(x + 2, y + 1, x + 3, y + 9, col);
            g.fill(x + 3, y + 2, x + 5, y + 8, col);
            g.fill(x + 5, y + 3, x + 7, y + 7, col);
            g.fill(x + 7, y + 4, x + 9, y + 6, col);
        } else {
            g.fill(x + 2, y + 2, x + 4, y + 8, col);
            g.fill(x + 6, y + 2, x + 8, y + 8, col);
        }
    }

    //? if >=26.2 {
    private static void drawRepeatVectorIcon(GuiGraphicsExtractor g, int x, int y, int col) {
    //?} else {
    /*private static void drawRepeatVectorIcon(GuiGraphics g, int x, int y, int col) {*/
    //?}
        // Top arrow ->
        g.fill(x + 1, y + 2, x + 8, y + 3, col);
        g.fill(x + 1, y + 3, x + 2, y + 5, col);
        g.fill(x + 6, y + 1, x + 7, y + 4, col);
        g.fill(x + 7, y + 2, x + 9, y + 3, col);
        // Bottom arrow <-
        g.fill(x + 2, y + 7, x + 9, y + 8, col);
        g.fill(x + 8, y + 5, x + 9, y + 7, col);
        g.fill(x + 3, y + 6, x + 4, y + 9, col);
        g.fill(x + 1, y + 7, x + 3, y + 8, col);
    }

    //? if >=26.2 {
    private static void drawStarVectorIcon(GuiGraphicsExtractor g, int x, int y, boolean filled, int col) {
    //?} else {
    /*private static void drawStarVectorIcon(GuiGraphics g, int x, int y, boolean filled, int col) {*/
    //?}
        if (filled) {
            g.fill(x + 4, y + 0, x + 6, y + 9, col);
            g.fill(x + 1, y + 3, x + 9, y + 5, col);
            g.fill(x + 2, y + 5, x + 8, y + 7, col);
            g.fill(x + 2, y + 7, x + 4, y + 9, col);
            g.fill(x + 6, y + 7, x + 8, y + 9, col);
        } else {
            g.fill(x + 4, y + 1, x + 6, y + 2, col);
            g.fill(x + 1, y + 3, x + 9, y + 4, col);
            g.fill(x + 2, y + 5, x + 3, y + 8, col);
            g.fill(x + 7, y + 5, x + 8, y + 8, col);
            g.fill(x + 3, y + 7, x + 4, y + 8, col);
            g.fill(x + 6, y + 7, x + 7, y + 8, col);
        }
    }

    private List<String> wrapChatWords(String text, int firstLineMaxW, int contLineMaxW) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            out.add("");
            return out;
        }
        String[] words = text.split(" ");
        StringBuilder cur = new StringBuilder();
        int limit = firstLineMaxW;
        for (String w : words) {
            if (cur.isEmpty()) {
                cur.append(w);
                continue;
            }
            String cand = cur + " " + w;
            if (PyLiveFont.width(font, cand) <= limit) {
                cur.append(' ').append(w);
            } else {
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(w);
                limit = contLineMaxW;
            }
        }
        if (!cur.isEmpty()) {
            out.add(cur.toString());
        }
        return out;
    }

    //? if >=26.2 {
    private void renderPerformanceTab(GuiGraphicsExtractor g, int x, int y, int w, int h, float a,
    //?} else {
    /*private void renderPerformanceTab(GuiGraphics g, int x, int y, int w, int h, float a,*/
    //?}
                                      PyLiveConfig.UiTheme theme, PyLiveConfig.PillStyle pStyle, int tintRgb) {
        int cardR = Math.min(11, pStyle.maxRadius + 1);
        int surfaceFill = (0x36 << 24) | tintRgb;
        int surfaceBorder = pStyle.neonOutline ? ((0x48 << 24) | (theme.borderAccentRgb & 0xFFFFFF)) : 0x2EFFFFFF;

        int gap = 6;
        int colW = (w - gap * 2) / 3;

        tapBoxX = x; tapBoxY = y; tapBoxW = colW; tapBoxH = h;
        topGiftBoxX = x + colW + gap; topGiftBoxY = y; topGiftBoxW = colW; topGiftBoxH = h;
        followBoxX = x + (colW + gap) * 2; followBoxY = y; followBoxW = w - (colW + gap) * 2; followBoxH = h;

        renderLeaderboardCard(g, tapBoxX, tapBoxY, tapBoxW, tapBoxH, a, cardR, surfaceFill, surfaceBorder,
            PyLiveFont.ICO_HEART, "Top 10 Tap-Tap", "Total: " + compact(LiveSessionStats.getTotalTapTaps()),
            (0xFF << 24) | (theme.borderAccentRgb & 0xFFFFFF), LiveSessionStats.getTopTapTaps(10), topTapScroll, "tap");

        renderLeaderboardCard(g, topGiftBoxX, topGiftBoxY, topGiftBoxW, topGiftBoxH, a, cardR, surfaceFill, surfaceBorder,
            PyLiveFont.ICO_GIFT, "Top 10 Gift", compact(LiveSessionStats.getTotalGiftCoins()) + " coins",
            0xFFFACC15, LiveSessionStats.getTopGifters(10), topGiftScroll, "coin");

        g.fill(topGiftBoxX - gap / 2, y + 4, topGiftBoxX - gap / 2 + 1, y + h - 4, GlassThemeRenderer.applyAlpha(0x28FFFFFF, a));
        g.fill(followBoxX - gap / 2, y + 4, followBoxX - gap / 2 + 1, y + h - 4, GlassThemeRenderer.applyAlpha(0x28FFFFFF, a));
        PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_USER, followBoxX + 8, followBoxY + 7, GlassThemeRenderer.applyAlpha(0xFF4ADE80, a));
        PyLiveFont.draw(g, font, "Recent Followers", followBoxX + 22, followBoxY + 7,
            GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), false, true);
        PyLiveFont.draw(g, font, "Total: " + compact(LiveSessionStats.getTotalFollows()) + " (Top 10)", followBoxX + 8, followBoxY + 19,
            GlassThemeRenderer.applyAlpha(0xFF86EFAC, a), false, false);

        List<LiveSessionStats.FollowerEntry> followers = LiveSessionStats.getRecentFollowers();
        int rowH = 16;
        int vis = Math.max(1, (followBoxH - 36) / rowH);
        recentFollowScroll = Math.clamp(recentFollowScroll, 0, Math.max(0, followers.size() - vis));
        if (followers.isEmpty()) {
            PyLiveFont.draw(g, font, "Belum ada follower baru", followBoxX + 8, followBoxY + 38,
                GlassThemeRenderer.applyAlpha(0xFF8C8CA6, a), false, false);
        } else {
            for (int i = 0; i < Math.min(vis, followers.size() - recentFollowScroll); i++) {
                LiveSessionStats.FollowerEntry fe = followers.get(recentFollowScroll + i);
                int ry = followBoxY + 34 + i * rowH;
                GlassThemeRenderer.drawRoundedRect(g, followBoxX + 6, ry, followBoxW - 12, rowH - 2, 5,
                    GlassThemeRenderer.applyAlpha(0x18FFFFFF, a));
                drawMiniAvatar(g, fe.username(), fe.nickname(), followBoxX + 9, ry + 1, 12, 0x4ADE80, a);
                PyLiveFont.draw(g, font, PyLiveFont.clip(font, (recentFollowScroll + i + 1) + ". " + fe.nickname(), Math.max(20, followBoxW - 36)),
                    followBoxX + 24, ry + 3, GlassThemeRenderer.applyAlpha(0xFFEAEAF5, a), false, false);
            }
        }
    }

    private void renderLeaderboardCard(
        //? if >=26.2 {
        GuiGraphicsExtractor g, int x, int y, int w, int h, float a, int cardR, int surfaceFill, int surfaceBorder,
        //?} else {
        /*GuiGraphics g, int x, int y, int w, int h, float a, int cardR, int surfaceFill, int surfaceBorder,*/
        //?}
        String icon, String title, String subtitle, int accentRgb,
        List<LiveSessionStats.LeaderboardEntry> entries, int scroll, String unit
    ) {
        // Clean borderless leaderboard column
        PyLiveFont.drawIcon(g, font, icon, x + 8, y + 7, GlassThemeRenderer.applyAlpha(accentRgb, a));
        PyLiveFont.draw(g, font, title, x + 22, y + 7, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), false, true);
        PyLiveFont.draw(g, font, subtitle, x + 8, y + 19, GlassThemeRenderer.applyAlpha(accentRgb, a), false, false);

        int rowH = 16;
        int vis = Math.max(1, (h - 36) / rowH);
        int safeScroll = Math.clamp(scroll, 0, Math.max(0, entries.size() - vis));
        if (entries.isEmpty()) {
            PyLiveFont.draw(g, font, "Belum ada data...", x + 8, y + 38,
                GlassThemeRenderer.applyAlpha(0xFF8C8CA6, a), false, false);
            return;
        }
        long topScore = Math.max(1L, entries.get(0).score());
        for (int i = 0; i < Math.min(vis, entries.size() - safeScroll); i++) {
            LiveSessionStats.LeaderboardEntry e = entries.get(safeScroll + i);
            int rank = safeScroll + i + 1;
            int ry = y + 34 + i * rowH;
            int innerW = w - 12;
            float ratio = Math.clamp(e.score() / (float) topScore, 0.08f, 1f);
            GlassThemeRenderer.drawRoundedRect(g, x + 6, ry, innerW, rowH - 2, 5,
                GlassThemeRenderer.applyAlpha(0x14FFFFFF, a));
            g.fill(x + 6, ry + rowH - 4, x + 6 + Math.round(innerW * ratio), ry + rowH - 2,
                GlassThemeRenderer.applyAlpha((0x88 << 24) | (accentRgb & 0xFFFFFF), a));

            String scoreStr = compact(e.score()) + " " + unit;
            int sw = PyLiveFont.width(font, scoreStr, true);
            drawMiniAvatar(g, e.username(), e.nickname(), x + 9, ry + 1, 12, accentRgb, a, rank <= 3, rank);
            PyLiveFont.draw(g, font, PyLiveFont.clip(font, rank + ". " + e.nickname(), Math.max(18, w - sw - 38)),
                x + 24, ry + 3, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), false, rank <= 3);
            PyLiveFont.draw(g, font, scoreStr, x + w - sw - 9, ry + 3,
                GlassThemeRenderer.applyAlpha(accentRgb, a), false, true);
        }
    }

    //? if >=26.2 {
    private void renderInteractiveIslandStage(GuiGraphicsExtractor g, PyLiveConfig cfg, PyLiveConfig.UiTheme theme,
                                              PyLiveConfig.PillStyle pStyle, int x, int y, int w, int h,
                                              int mx, int my, float a) {
    //?} else {
    /*private void renderInteractiveIslandStage(GuiGraphics g, PyLiveConfig cfg, PyLiveConfig.UiTheme theme,
                                              PyLiveConfig.PillStyle pStyle, int x, int y, int w, int h,
                                              int mx, int my, float a) {*/
    //?}
        int accentRgb = theme.borderAccentRgb & 0xFFFFFF;
        int accentArgb = (0xFF << 24) | accentRgb;
        YtDlpMusicManager.Track track = YtDlpMusicManager.getCurrentTrack();

        mediaAreaX = x; mediaAreaY = y; mediaAreaW = w; mediaAreaH = h;
        int centerLeftX = x + 12;
        int centerRightX = x + w - 12;

        if (track != null) {
            float artS = Math.min(34f, h - 14f);
            float artX = x + 11f;
            float artY = y + (h - artS) * 0.5f;
            if (track.thumbnailUrl() != null && !track.thumbnailUrl().isBlank()) {
                DynamicGlImageRenderer.queueUrlImage(track.thumbnailUrl(), artX, artY, artS, artS,
                    artS * 0.5f, a, true, accentRgb, PyLiveNotchHud.getVinylAngleRad());
            } else {
                int iS = Math.round(artS), iX = Math.round(artX), iY = Math.round(artY);
                GlassThemeRenderer.drawRoundedRect(g, iX, iY, iS, iS, iS / 2, GlassThemeRenderer.applyAlpha((0x44 << 24) | accentRgb, a));
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, iX + (iS - 10) / 2, iY + (iS - 10) / 2, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a));
            }

            float noteSlotW = 30f;
            PyLiveNotchHud.renderPulsingMusicNote(x + w - 11f - noteSlotW * 0.5f, y + h * 0.5f, 19.5f, 26.0f, YtDlpMusicManager.isPaused());

            centerLeftX = Math.round(artX + artS + 10f);
            centerRightX = Math.round(x + w - 11f - noteSlotW - 8f);
            int maxTextW = Math.max(36, centerRightX - centerLeftX);
            String title = (track.title() == null || track.title().isBlank()) ? "Music" : track.title();
            int tw = PyLiveFont.width(font, title, true);
            int titleY = y + 10;
            if (tw <= maxTextW) {
                PyLiveFont.draw(g, font, title, centerLeftX + (maxTextW - tw) / 2, titleY, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), false, true);
            } else {
                PyLiveFont.drawMarquee(g, font, title, centerLeftX, titleY, maxTextW, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), true, false, cfg.uiScale);
            }
        } else {
            boolean live = LiveSessionStats.isConnected();
            String hdr = live
                ? ("LIVE • " + compact(LiveSessionStats.getCurrentViewers()) + " viewers • Klik buka Tab")
                : "PyLive • Klik untuk buka 4-Tab";
            String clipped = PyLiveFont.clip(font, hdr, w - 28, true);
            int tw = PyLiveFont.width(font, clipped, true);
            int startHdrX = x + Math.max(8, (w - (12 + tw)) / 2);
            GlassThemeRenderer.drawRoundedRect(g, startHdrX, y + 11, 6, 6, 3, GlassThemeRenderer.applyAlpha(live ? 0xFF30D158 : accentArgb, a));
            PyLiveFont.draw(g, font, clipped, startHdrX + 12, y + 10, GlassThemeRenderer.applyAlpha(0xFFEFEFF8, a), false, true);
        }

        islandTitleHitX = x;
        islandTitleHitY = y;
        islandTitleHitW = w;
        islandTitleHitH = Math.max(22, h - 28);

        // 5 clean clickable floating vector music controls
        int btnY = y + h - 25;
        int btnH = 18;
        int btnW = 22;
        int gap = 7;
        int totalW = btnW * 5 + gap * 4;
        int centerSpan = Math.max(totalW, centerRightX - centerLeftX);
        int bx0 = centerLeftX + (centerSpan - totalW) / 2;

        int repMode = YtDlpMusicManager.getRepeatMode();
        boolean paused = YtDlpMusicManager.isPaused();
        boolean liked = YtDlpMusicManager.isCurrentTrackLiked();

        repBtnX = bx0; repBtnY = btnY; repBtnW = btnW; repBtnH = btnH;
        prevBtnX = bx0 + (btnW + gap); prevBtnY = btnY; prevBtnW = btnW; prevBtnH = btnH;
        playBtnX = bx0 + (btnW + gap) * 2; playBtnY = btnY; playBtnW = btnW; playBtnH = btnH;
        skipBtnX = bx0 + (btnW + gap) * 3; skipBtnY = btnY; skipBtnW = btnW; skipBtnH = btnH;
        favBtnX = bx0 + (btnW + gap) * 4; favBtnY = btnY; favBtnW = btnW; favBtnH = btnH;

        boolean h0 = hit(mx, my, repBtnX, repBtnY, repBtnW, repBtnH);
        boolean h1 = hit(mx, my, prevBtnX, prevBtnY, prevBtnW, prevBtnH);
        boolean h2 = hit(mx, my, playBtnX, playBtnY, playBtnW, playBtnH);
        boolean h3 = hit(mx, my, skipBtnX, skipBtnY, skipBtnW, skipBtnH);
        boolean h4 = hit(mx, my, favBtnX, favBtnY, favBtnW, favBtnH);

        int repCol = repMode == 1 ? 0xFFFDE047 : (repMode == 2 ? 0xFF7DD3FC : (h0 ? 0xFFFFFFFF : 0xCCCFD4E6));
        drawRepeatVectorIcon(g, repBtnX + (btnW - 10) / 2, btnY + 4, GlassThemeRenderer.applyAlpha(repCol, a));
        if (repMode == 1) {
            PyLiveFont.draw(g, font, "1", repBtnX + btnW - 6, btnY + 9, GlassThemeRenderer.applyAlpha(0xFFFDE047, a), false, true);
        } else if (repMode == 2) {
            PyLiveFont.draw(g, font, "∞", repBtnX + btnW - 7, btnY + 8, GlassThemeRenderer.applyAlpha(0xFF7DD3FC, a), false, true);
        }
        PyLiveNotchHud.drawPrevIcon(g, prevBtnX + (btnW - 10) / 2, btnY + 4, GlassThemeRenderer.applyAlpha(h1 ? 0xFFFFFFFF : 0xDDE6E8FA, a));
        PyLiveNotchHud.drawPlayPauseIcon(g, playBtnX + (btnW - 8) / 2, btnY + 4, paused, GlassThemeRenderer.applyAlpha(h2 ? accentArgb : 0xFFFFFFFF, a));
        PyLiveNotchHud.drawNextIcon(g, skipBtnX + (btnW - 10) / 2, btnY + 4, GlassThemeRenderer.applyAlpha(h3 ? 0xFFFFFFFF : 0xDDE6E8FA, a));
        PyLiveNotchHud.drawHeartIcon(g, favBtnX + (btnW - 9) / 2, btnY + 4, liked, GlassThemeRenderer.applyAlpha(liked ? 0xFFFF4D7D : (h4 ? 0xFFFFFFFF : 0xCCCFD4E6), a));

        // Volume bar on scroll (1% precision)
        int dropStartY = y + h + 6;
        long nowMs = System.currentTimeMillis();
        if (nowMs < volOverlayUntilMs) {
            float volAlpha = Math.clamp((volOverlayUntilMs - nowMs) / 350f, 0f, 1f) * a;
            int barW = Math.max(48, w - 44);
            int barX = x + 10;
            int barY = y + h + 5;
            GlassThemeRenderer.drawRoundedRect(g, barX, barY + 1, barW, 3, 1, GlassThemeRenderer.applyAlpha(0x40FFFFFF, volAlpha));
            int fillW = Math.round(barW * Math.clamp(cfg.musicVolume, 0f, 1f));
            if (fillW > 0) {
                GlassThemeRenderer.drawRoundedRect(g, barX, barY + 1, fillW, 3, 1, GlassThemeRenderer.applyAlpha(accentArgb, volAlpha));
            }
            PyLiveFont.draw(g, font, Math.round(cfg.musicVolume * 100f) + "%", barX + barW + 5, barY - 2,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, volAlpha), true, true);
            dropStartY = y + h + 16;
        }

        // Compact 3-Tab Pill Switcher right below Dynamic Island: Recent | Search | Queue
        int dropW = Math.min(w, 268);
        int dropX = (width - dropW) / 2;
        int pillR = pStyle == PyLiveConfig.PillStyle.SHARP_GLASS ? 5 : 11;
        islandSearchBgW = 0; islandSearchBgH = 0;
        quickPillHits.clear();
        quickDropW = 0; quickDropH = 0;

        if (a > 0.35f && !closing) {
            int tabBarH1 = 20;
            islandSubBarX = dropX;
            islandSubBarY = dropStartY;
            islandSubBarW = dropW;
            islandSubBarH = tabBarH1;
            GlassThemeRenderer.drawGlassCard(g, dropX, dropStartY, dropW, tabBarH1, pillR, a * 0.94f, false);

            IslandSubTab[] subTabs = IslandSubTab.values();
            int segW = dropW / subTabs.length;
            int actX = dropX + Math.round(islandSubTabIndicator * segW) + 2;
            GlassThemeRenderer.drawRoundedRect(g, actX, dropStartY + 2, segW - 4, tabBarH1 - 4, Math.max(4, pillR - 2),
                GlassThemeRenderer.applyAlpha((0x56 << 24) | accentRgb, a));

            for (int i = 0; i < subTabs.length; i++) {
                IslandSubTab st = subTabs[i];
                int sx = dropX + i * segW;
                boolean isAct = st == islandSubTab;
                boolean hov = hit(mx, my, sx, dropStartY, segW, tabBarH1);
                if (!isAct && hov) {
                    GlassThemeRenderer.drawRoundedRect(g, sx + 2, dropStartY + 2, segW - 4, tabBarH1 - 4, Math.max(4, pillR - 2),
                        GlassThemeRenderer.applyAlpha(0x22FFFFFF, a));
                }
                String lbl = st.label;
                int lw = PyLiveFont.width(font, lbl, isAct);
                int col = isAct ? 0xFFFFFFFF : (hov ? 0xFFF0F2FF : 0xCCBCC2D8);
                PyLiveFont.draw(g, font, lbl, sx + (segW - lw) / 2, dropStartY + 6, GlassThemeRenderer.applyAlpha(col, a), false, isAct);
            }
            dropStartY += tabBarH1 + 5;

            // Search input pill (shown ONLY in SEARCH tab)
            if (islandSubTab == IslandSubTab.SEARCH) {
                int searchPillH = 24;
                islandSearchBgX = dropX;
                islandSearchBgY = dropStartY;
                islandSearchBgW = dropW;
                islandSearchBgH = searchPillH;
                GlassThemeRenderer.drawGlassCard(g, dropX, dropStartY, dropW, searchPillH, pillR, a * 0.96f, false);
                if (islandSearchBox != null) {
                    islandSearchBox.setX(dropX + 10);
                    islandSearchBox.setY(dropStartY + 8);
                    islandSearchBox.setWidth(Math.max(70, dropW - 58));
                    islandSearchBox.setTextColor(0xFFFFFFFF);
                    if (islandSearchBox.getValue().isEmpty() && !islandSearchBox.isFocused()) {
                        PyLiveFont.draw(g, font, islandSearching ? "Mencari lagu..." : "Cari lagu / paste link YouTube...",
                            dropX + 10, dropStartY + 8, GlassThemeRenderer.applyAlpha(0xAAAEB6CC, a), false, false);
                    }
                }
                int btnSz = 20;
                islandPlayBtnX = dropX + dropW - btnSz - 4;
                islandPlayBtnY = dropStartY + (searchPillH - btnSz) / 2;
                islandPlayBtnW = btnSz;
                islandPlayBtnH = btnSz;

                islandSearchBtnX = islandPlayBtnX - btnSz - 2;
                islandSearchBtnY = islandPlayBtnY;
                islandSearchBtnW = btnSz;
                islandSearchBtnH = btnSz;

                boolean sHov = hit(mx, my, islandSearchBtnX, islandSearchBtnY, islandSearchBtnW, islandSearchBtnH);
                boolean pHov = hit(mx, my, islandPlayBtnX, islandPlayBtnY, islandPlayBtnW, islandPlayBtnH);
                if (sHov) {
                    GlassThemeRenderer.drawRoundedRect(g, islandSearchBtnX, islandSearchBtnY, btnSz, btnSz, 10,
                        GlassThemeRenderer.applyAlpha(0x28FFFFFF, a));
                }
                if (pHov) {
                    GlassThemeRenderer.drawRoundedRect(g, islandPlayBtnX, islandPlayBtnY, btnSz, btnSz, 10,
                        GlassThemeRenderer.applyAlpha(0x28FFFFFF, a));
                }
                DynamicGlImageRenderer.queueClasspathPng(ICON_SEARCH_RES,
                    islandSearchBtnX + 4f, islandSearchBtnY + 4f, 12f, 12f, 0f, a * (sHov ? 1.0f : 0.90f), false);
                DynamicGlImageRenderer.queueClasspathPng(ICON_MUSIC_RES,
                    islandPlayBtnX + 4f, islandPlayBtnY + 4f, 12f, 12f, 0f, a * (pHov ? 1.0f : 0.90f), false);

                dropStartY += searchPillH + 5;
            }

            // Build list strictly for the selected sub-tab
            List<String[]> quickItems = new ArrayList<>(); // [title, subtitle, url, thumb]
            if (islandSubTab == IslandSubTab.RECENT) {
                if (cfg.musicHistory != null) {
                    for (PyLiveConfig.PlaylistTrack ht : cfg.musicHistory) {
                        if (ht == null) continue;
                        String targetUrl = (ht.videoUrl != null && !ht.videoUrl.isBlank()) ? ht.videoUrl : ht.title;
                        if (targetUrl == null || targetUrl.isBlank()) continue;
                        quickItems.add(new String[]{ht.title, "Recent", targetUrl, ht.thumbnailUrl});
                        if (quickItems.size() >= 18) break;
                    }
                }
            } else if (islandSubTab == IslandSubTab.QUEUE) {
                for (YtDlpMusicManager.Track qt : YtDlpMusicManager.getQueueSnapshot()) {
                    quickItems.add(new String[]{qt.title(), "Queue", qt.pageUrl(), qt.thumbnailUrl()});
                }
            } else if (islandSubTab == IslandSubTab.SEARCH) {
                for (YtDlpMusicManager.SearchResult sr : islandSearchResults) {
                    if (sr == null) continue;
                    quickItems.add(new String[]{sr.title(), "Play", sr.videoUrl(), sr.thumbnailUrl()});
                    if (quickItems.size() >= 12) break;
                }
            }

            if (!quickItems.isEmpty()) {
                int maxVisible = Math.min(4, quickItems.size());
                int pillH = 26;
                int pillGap = 4;
                int totalDropH = maxVisible * pillH + (maxVisible - 1) * pillGap;
                quickDropX = dropX; quickDropY = dropStartY; quickDropW = dropW; quickDropH = totalDropH;

                int maxScroll = Math.max(0, quickItems.size() - maxVisible);
                islandQuickScroll = Math.clamp(islandQuickScroll, 0, maxScroll);

                boolean splitThreeBubbles = (islandSubTab == IslandSubTab.SEARCH || islandSubTab == IslandSubTab.RECENT);
                for (int i = 0; i < maxVisible; i++) {
                    String[] it = quickItems.get(islandQuickScroll + i);
                    int py = dropStartY + i * (pillH + pillGap);
                    String titleStr = (it[0] != null && !it[0].isBlank()) ? it[0] : "Track";
                    int icoS = 18;
                    int ix = dropX + 5;
                    int iy = py + (pillH - icoS) / 2;

                    if (splitThreeBubbles) {
                        int bGap = 3;
                        int playBW = 30;
                        int queueBW = 38;
                        int mainBW = Math.max(80, dropW - playBW - queueBW - bGap * 2);
                        int playBX = dropX + mainBW + bGap;
                        int queueBX = playBX + playBW + bGap;

                        boolean hovMain = hit(mx, my, dropX, py, mainBW, pillH);
                        boolean hovPlay = hit(mx, my, playBX, py, playBW, pillH);
                        boolean hovQueue = hit(mx, my, queueBX, py, queueBW, pillH);

                        // Bubble 1: Thumbnail + Marquee Title
                        GlassThemeRenderer.drawGlassCard(g, dropX, py, mainBW, pillH, pillR, a * 0.94f, false);
                        if (hovMain) {
                            GlassThemeRenderer.drawRoundedRect(g, dropX, py, mainBW, pillH, pillR, GlassThemeRenderer.applyAlpha(0x22FFFFFF, a));
                        }
                        if (it[3] != null && !it[3].isBlank()) {
                            DynamicGlImageRenderer.queueUrlImage(it[3], ix, iy, icoS, icoS, icoS / 2, a, true, 0, 0f);
                        } else {
                            GlassThemeRenderer.drawRoundedRect(g, ix, iy, icoS, icoS, icoS / 2, GlassThemeRenderer.applyAlpha((0x40 << 24) | accentRgb, a));
                            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, ix + 4, iy + 4, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a));
                        }
                        int textX = ix + icoS + 6;
                        int titleMaxW = Math.max(36, mainBW - icoS - 18);
                        int textCol = GlassThemeRenderer.applyAlpha(hovMain ? 0xFFFFFFFF : 0xFFE8EAF6, a);
                        int titleTw = PyLiveFont.width(font, titleStr, hovMain);
                        if (titleTw <= titleMaxW) {
                            PyLiveFont.draw(g, font, titleStr, textX, py + (pillH - 8) / 2, textCol, false, hovMain);
                        } else {
                            PyLiveFont.drawMarquee(g, font, titleStr, textX, py + (pillH - 8) / 2, titleMaxW, textCol, hovMain, false, cfg.uiScale);
                        }

                        // Bubble 2: Play
                        GlassThemeRenderer.drawGlassCard(g, playBX, py, playBW, pillH, pillR, a * 0.94f, false);
                        if (hovPlay) {
                            GlassThemeRenderer.drawRoundedRect(g, playBX, py, playBW, pillH, pillR, GlassThemeRenderer.applyAlpha((0x44 << 24) | accentRgb, a));
                        }
                        int pw = PyLiveFont.width(font, "Play", true);
                        PyLiveFont.draw(g, font, "Play", playBX + (playBW - pw) / 2, py + (pillH - 8) / 2,
                            GlassThemeRenderer.applyAlpha(hovPlay ? 0xFFFFFFFF : accentArgb, a), false, true);

                        // Bubble 3: Queue
                        GlassThemeRenderer.drawGlassCard(g, queueBX, py, queueBW, pillH, pillR, a * 0.94f, false);
                        if (hovQueue) {
                            GlassThemeRenderer.drawRoundedRect(g, queueBX, py, queueBW, pillH, pillR, GlassThemeRenderer.applyAlpha(0x28FFFFFF, a));
                        }
                        int qw = PyLiveFont.width(font, "Queue", false);
                        PyLiveFont.draw(g, font, "Queue", queueBX + (queueBW - qw) / 2, py + (pillH - 8) / 2,
                            GlassThemeRenderer.applyAlpha(hovQueue ? 0xFFFFFFFF : 0xCCDAE0F2, a), false, false);

                        quickPillHits.add(new QuickPillHit(dropX, py, mainBW, pillH, titleStr, it[2], false));
                        quickPillHits.add(new QuickPillHit(playBX, py, playBW, pillH, titleStr, it[2], false));
                        quickPillHits.add(new QuickPillHit(queueBX, py, queueBW, pillH, titleStr, it[2], true));
                    } else {
                        boolean hov = hit(mx, my, dropX, py, dropW, pillH);
                        GlassThemeRenderer.drawGlassCard(g, dropX, py, dropW, pillH, pillR, a * 0.94f, false);
                        if (hov) {
                            GlassThemeRenderer.drawRoundedRect(g, dropX, py, dropW, pillH, pillR, GlassThemeRenderer.applyAlpha(0x22FFFFFF, a));
                        }
                        if (it[3] != null && !it[3].isBlank()) {
                            DynamicGlImageRenderer.queueUrlImage(it[3], ix, iy, icoS, icoS, icoS / 2, a, true, 0, 0f);
                        } else {
                            GlassThemeRenderer.drawRoundedRect(g, ix, iy, icoS, icoS, icoS / 2, GlassThemeRenderer.applyAlpha((0x40 << 24) | accentRgb, a));
                            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, ix + 4, iy + 4, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a));
                        }
                        String tag = it[1];
                        int tagW = PyLiveFont.width(font, tag, false);
                        int titleMaxW = Math.max(40, dropW - icoS - tagW - 24);
                        int textCol = GlassThemeRenderer.applyAlpha(hov ? 0xFFFFFFFF : 0xFFE8EAF6, a);
                        int titleTw = PyLiveFont.width(font, titleStr, hov);
                        if (titleTw <= titleMaxW) {
                            PyLiveFont.draw(g, font, titleStr, ix + icoS + 7, py + (pillH - 8) / 2, textCol, false, hov);
                        } else {
                            PyLiveFont.drawMarquee(g, font, titleStr, ix + icoS + 7, py + (pillH - 8) / 2, titleMaxW, textCol, hov, false, cfg.uiScale);
                        }
                        int tagCol = ("Queue".equals(tag) || "Play".equals(tag)) ? accentArgb : 0x99C4CAE0;
                        PyLiveFont.draw(g, font, tag, dropX + dropW - tagW - 8, py + (pillH - 8) / 2,
                            GlassThemeRenderer.applyAlpha(tagCol, a), false, false);

                        quickPillHits.add(new QuickPillHit(dropX, py, dropW, pillH, titleStr, it[2], false));
                    }
                }
            } else if (islandSubTab == IslandSubTab.QUEUE) {
                GlassThemeRenderer.drawGlassCard(g, dropX, dropStartY, dropW, 24, pillR, a * 0.90f, false);
                PyLiveFont.draw(g, font, "Antrean kosong • ketik !pyreq <lagu> di live",
                    dropX + 12, dropStartY + 8, GlassThemeRenderer.applyAlpha(0xBBB0B8CE, a), false, false);
            } else if (islandSubTab == IslandSubTab.SEARCH && islandSearching) {
                GlassThemeRenderer.drawGlassCard(g, dropX, dropStartY, dropW, 24, pillR, a * 0.90f, false);
                PyLiveFont.draw(g, font, "Mencari di YouTube...",
                    dropX + 12, dropStartY + 8, GlassThemeRenderer.applyAlpha(0xDDE4EAFA, a), false, false);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            double mx = click.x();
            double my = click.y();

            // Stage 1: Interactive Dynamic Island + Quick Music Pill Dropdown
            if (closing) return true;
            if (!expandedToDrawer) {
                if (islandSubBarW > 0 && hit(mx, my, islandSubBarX, islandSubBarY, islandSubBarW, islandSubBarH)) {
                    IslandSubTab[] subTabs = IslandSubTab.values();
                    int segW = islandSubBarW / subTabs.length;
                    int idx = Math.clamp((int) ((mx - islandSubBarX) / segW), 0, subTabs.length - 1);
                    IslandSubTab nextSub = subTabs[idx];
                    if (nextSub != islandSubTab) {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                        islandSubTab = nextSub;
                        islandQuickScroll = 0;
                        init();
                        if (islandSubTab == IslandSubTab.SEARCH && islandSearchBox != null) {
                            setFocused(islandSearchBox);
                            islandSearchBox.setFocused(true);
                        }
                    }
                    return true;
                }
                if (islandSearchBgW > 0 && hit(mx, my, islandSearchBtnX, islandSearchBtnY, islandSearchBtnW, islandSearchBtnH)) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    triggerQuickSearch();
                    return true;
                }
                if (islandSearchBgW > 0 && hit(mx, my, islandPlayBtnX, islandPlayBtnY, islandPlayBtnW, islandPlayBtnH)) {
                    PyLiveSoundManager.play(PyLiveSoundManager.MUSIC_REQUEST);
                    String q = islandSearchBox != null ? islandSearchBox.getValue().trim() : islandSearchQuery.trim();
                    if (!q.isEmpty()) {
                        YtDlpMusicManager.playNowAsync(q, "Streamer");
                        if (islandSearchBox != null) islandSearchBox.setValue("");
                        islandSearchQuery = "";
                        islandSearchResults = List.of();
                    } else if (!islandSearchResults.isEmpty()) {
                        islandSearchResults = List.of();
                        islandQuickScroll = 0;
                    }
                    return true;
                }
                if (islandSearchBgW > 0 && hit(mx, my, islandSearchBgX, islandSearchBgY, islandSearchBgW, islandSearchBgH)) {
                    if (islandSearchBox != null) {
                        setFocused(islandSearchBox);
                        islandSearchBox.setFocused(true);
                    }
                    return super.mouseClicked(click, doubled);
                }
                for (QuickPillHit qp : quickPillHits) {
                    if (qp.hit(mx, my)) {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                        if (qp.url() != null && !qp.url().isBlank()) {
                            if (qp.enqueueOnly()) {
                                YtDlpMusicManager.enqueueAsync(qp.url(), "Streamer");
                            } else {
                                YtDlpMusicManager.playNowAsync(qp.url(), "Streamer");
                            }
                        }
                        return true;
                    }
                }
                if (hit(mx, my, repBtnX - 2, repBtnY - 3, repBtnW + 4, repBtnH + 6)) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    YtDlpMusicManager.toggleRepeat();
                    return true;
                }
                if (hit(mx, my, prevBtnX - 2, prevBtnY - 3, prevBtnW + 4, prevBtnH + 6)) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    YtDlpMusicManager.playPrevious();
                    return true;
                }
                if (hit(mx, my, playBtnX - 2, playBtnY - 3, playBtnW + 4, playBtnH + 6)) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    YtDlpMusicManager.togglePause();
                    return true;
                }
                if (hit(mx, my, skipBtnX - 2, skipBtnY - 3, skipBtnW + 4, skipBtnH + 6)) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    YtDlpMusicManager.skipCurrent();
                    return true;
                }
                if (hit(mx, my, favBtnX - 2, favBtnY - 3, favBtnW + 4, favBtnH + 6)) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    YtDlpMusicManager.toggleLikeCurrentTrack();
                    return true;
                }
                if (hit(mx, my, drawerX, drawerY, drawerW, drawerH)) {
                    // Clicking Dynamic Island body smoothly morphs into Full 4-Tab Drawer!
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    expandedToDrawer = true;
                    init();
                    return true;
                }
                onClose();
                return true;
            }

            // 1. Handle Gift Dropdown click first (it can extend below drawer bottom)
            if (activeTab == DrawerTab.SIMULASI && simGiftDropdownOpen && !simGiftMatches.isEmpty()) {
                if (hit(mx, my, simDropdownX, simDropdownY, simDropdownW, simDropdownH)) {
                    int idx = (int) ((my - (simDropdownY + 4)) / simDropdownRowH);
                    if (idx >= 0 && idx < Math.min(6, simGiftMatches.size())) {
                        simSelectedGift = simGiftMatches.get(idx);
                        simGiftQuery = simSelectedGift.name();
                        if (simGiftSearchBox != null) simGiftSearchBox.setValue(simGiftQuery);
                        simEnableGift = true;
                        simGiftDropdownOpen = false;
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    }
                    return true;
                }
                if (!hit(mx, my, simGiftBgX, simGiftBgY, simGiftBgW, simGiftBgH)) {
                    simGiftDropdownOpen = false;
                }
            }

            if (!hit(mx, my, drawerX, drawerY, drawerW, drawerH)) {
                onClose();
                return true;
            }
            if (hit(mx, my, tabBarX, tabBarY, tabBarW, tabBarH)) {
                int count = DrawerTab.values().length;
                int idx = Math.clamp((int) ((mx - tabBarX) / Math.max(1, tabBarW / count)), 0, count - 1);
                switchTab(DrawerTab.values()[idx]);
                return true;
            }
            if (activeTab == DrawerTab.MEDIA) {
                if (hit(mx, my, repBtnX, repBtnY, repBtnW, repBtnH)) {
                    YtDlpMusicManager.toggleRepeat();
                    return true;
                }
                if (hit(mx, my, prevBtnX, prevBtnY, prevBtnW, prevBtnH)) {
                    YtDlpMusicManager.playPrevious();
                    return true;
                }
                if (hit(mx, my, playBtnX, playBtnY, playBtnW, playBtnH)) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    YtDlpMusicManager.togglePause();
                    return true;
                }
                if (hit(mx, my, skipBtnX, skipBtnY, skipBtnW, skipBtnH)) {
                    YtDlpMusicManager.skipCurrent();
                    return true;
                }
                if (hit(mx, my, favBtnX, favBtnY, favBtnW, favBtnH)) {
                    YtDlpMusicManager.toggleLikeCurrentTrack();
                    return true;
                }
            } else if (activeTab == DrawerTab.SIMULASI) {
                if (hit(mx, my, simGiftBgX, simGiftBgY, simGiftBgW, simGiftBgH)) {
                    simGiftMatches = GiftCatalog.searchAll(simGiftQuery, 6);
                    simGiftDropdownOpen = !simGiftMatches.isEmpty();
                }
                if (hit(mx, my, simTogGiftX, simTogGiftY, simTogGiftW, simTogGiftH)) {
                    simEnableGift = !simEnableGift;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    return true;
                }
                if (hit(mx, my, simGiftCntX, simGiftCntY, simGiftCntW, simGiftCntH)) {
                    simGiftCount = simGiftCount < 5 ? 5 : (simGiftCount < 10 ? 10 : (simGiftCount < 50 ? 50 : (simGiftCount < 99 ? 99 : 1)));
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    return true;
                }
                if (hit(mx, my, simTogChatX, simTogChatY, simTogChatW, simTogChatH)) {
                    simEnableChat = !simEnableChat;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    return true;
                }
                if (hit(mx, my, simTogFollowX, simTogFollowY, simTogFollowW, simTogFollowH)) {
                    simEnableFollow = !simEnableFollow;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    return true;
                }
                if (hit(mx, my, simTogShareX, simTogShareY, simTogShareW, simTogShareH)) {
                    simEnableShare = !simEnableShare;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    return true;
                }
                if (hit(mx, my, simTestBtnX, simTestBtnY, simTestBtnW, simTestBtnH)) {
                    fireSimulationTest();
                    return true;
                }
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int dir = verticalAmount > 0 ? -1 : 1;

        if (!expandedToDrawer) {
            if (quickDropW > 0 && hit(mouseX, mouseY, quickDropX, quickDropY, quickDropW, quickDropH)) {
                islandQuickScroll = Math.max(0, islandQuickScroll + dir);
                return true;
            }
            if (hit(mouseX, mouseY, drawerX - 8, drawerY - 4, drawerW + 16, drawerH + 14)) {
                PyLiveConfig cfg = PyLiveConfig.get();
                int pct = Math.round(cfg.musicVolume * 100f);
                int delta = verticalAmount > 0 ? 1 : -1;
                pct = Math.clamp(pct + delta, 0, 100);
                cfg.musicVolume = pct / 100f;
                cfg.audioVolumePct = pct;
                PyLiveConfig.save();
                volOverlayUntilMs = System.currentTimeMillis() + 1400L;
                return true;
            }
            return true;
        }

        if (activeTab == DrawerTab.DASHBOARD) {
            if (hit(mouseX, mouseY, chatBoxX, chatBoxY, chatBoxW, chatBoxH)) {
                chatScrollFromBottom = Math.max(0, chatScrollFromBottom - dir);
                return true;
            }
            if (hit(mouseX, mouseY, giftBoxX, giftBoxY, giftBoxW, giftBoxH)) {
                giftScroll = Math.max(0, giftScroll + dir);
                return true;
            }
        } else if (activeTab == DrawerTab.MEDIA) {
            if (hit(mouseX, mouseY, queueBoxX, queueBoxY, queueBoxW, queueBoxH)) {
                queueScroll = Math.max(0, queueScroll + dir);
                return true;
            }
            if (hit(mouseX, mouseY, mediaAreaX, mediaAreaY, mediaAreaW, mediaAreaH)) {
                PyLiveConfig cfg = PyLiveConfig.get();
                int pct = Math.round(cfg.musicVolume * 100f);
                int delta = verticalAmount > 0 ? 1 : -1;
                pct = Math.clamp(pct + delta, 0, 100);
                cfg.musicVolume = pct / 100f;
                cfg.audioVolumePct = pct;
                PyLiveConfig.save();
                volOverlayUntilMs = System.currentTimeMillis() + 1300L;
                return true;
            }
        } else if (activeTab == DrawerTab.PERFORMANCE) {
            if (hit(mouseX, mouseY, tapBoxX, tapBoxY, tapBoxW, tapBoxH)) {
                topTapScroll = Math.max(0, topTapScroll + dir);
                return true;
            }
            if (hit(mouseX, mouseY, topGiftBoxX, topGiftBoxY, topGiftBoxW, topGiftBoxH)) {
                topGiftScroll = Math.max(0, topGiftScroll + dir);
                return true;
            }
            if (hit(mouseX, mouseY, followBoxX, followBoxY, followBoxW, followBoxH)) {
                recentFollowScroll = Math.max(0, recentFollowScroll + dir);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (islandSearchBox != null && islandSearchBox.isFocused()
                && (event.key() == InputConstants.KEY_RETURN || event.key() == 335)) {
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
            triggerQuickSearch();
            return true;
        }
        boolean typing = (simUserBox != null && simUserBox.isFocused())
            || (simGiftSearchBox != null && simGiftSearchBox.isFocused())
            || (simChatBox != null && simChatBox.isFocused())
            || (islandSearchBox != null && islandSearchBox.isFocused());
        if (event.key() == InputConstants.KEY_TAB && !typing) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    //? if >=26.2 {
    public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {}
    //?} else {
    /*public void renderBackground(GuiGraphics context, int mouseX, int mouseY, float delta) {}*/
    //?}

    @Override
    public boolean isPauseScreen() { return false; }

    //? if >=26.2 {
    private void drawMiniAvatar(GuiGraphicsExtractor g, String username, String displayName, int x, int y, int sz, int accentRgb, float a) {
    //?} else {
    /*private void drawMiniAvatar(GuiGraphics g, String username, String displayName, int x, int y, int sz, int accentRgb, float a) {*/
    //?}
        drawMiniAvatar(g, username, displayName, x, y, sz, accentRgb, a, false, 0);
    }

    //? if >=26.2 {
    private void drawMiniAvatar(GuiGraphicsExtractor g, String username, String displayName, int x, int y, int sz, int accentRgb, float a, boolean pulse, int rank) {
    //?} else {
    /*private void drawMiniAvatar(GuiGraphics g, String username, String displayName, int x, int y, int sz, int accentRgb, float a, boolean pulse, int rank) {*/
    //?}
        String avUrl = LiveSessionStats.getUserAvatar(username);
        if ((avUrl == null || avUrl.isBlank()) && displayName != null && !displayName.isBlank()) {
            avUrl = LiveSessionStats.getUserAvatar(displayName);
        }
        float scale = 1.0f;
        if (pulse) {
            double t = System.nanoTime() / 1_000_000_000.0;
            float wave = 0.5f + 0.5f * (float) Math.sin(t * 4.4 + rank * 0.85);
            scale = 1.0f + 0.14f * wave;
        }
        float fsz = sz * scale;
        float fx = x + (sz - fsz) * 0.5f;
        float fy = y + (sz - fsz) * 0.5f;

        if (avUrl != null && !avUrl.isBlank()) {
            // Pure circular PNG avatar without any colored ring/border
            DynamicGlImageRenderer.queueUrlImage(avUrl, fx, fy, fsz, fsz, fsz * 0.5f, a, true, 0, 0f);
        } else {
            int ix = Math.round(fx);
            int iy = Math.round(fy);
            int isz = Math.max(8, Math.round(fsz));
            int r = isz / 2;
            GlassThemeRenderer.drawRoundedRect(g, ix, iy, isz, isz, r, GlassThemeRenderer.applyAlpha(0x6640465E, a));
            String src = (displayName != null && !displayName.isBlank()) ? displayName : (username != null ? username : "?");
            String cleanSrc = src.replace("@", "").trim();
            String init = cleanSrc.isEmpty() ? "?" : cleanSrc.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
            int iw = PyLiveFont.widthScaled(font, init, true, 1);
            int ih = PyLiveFont.lineHeightScaled(1);
            PyLiveFont.drawScaled(g, font, init, ix + (isz - iw) / 2, iy + (isz - ih) / 2, GlassThemeRenderer.applyAlpha(0xFFFFFFFF, a), false, true, 1);
        }
    }

    private static boolean hit(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private static String compact(long n) {
        if (n >= 1_000_000) return String.format(java.util.Locale.ROOT, "%.1fM", n / 1_000_000.0);
        if (n >= 1_000) return String.format(java.util.Locale.ROOT, "%.1fK", n / 1_000.0);
        return String.valueOf(n);
    }
}
