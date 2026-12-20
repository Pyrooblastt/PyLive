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
package com.pyroblast.pylive.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public final class PyLiveConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("pylive.json");

    public enum FontFamily {
        INTER("Inter", "inter", "inter_bold"),
        POPPINS("Poppins", "poppins", "poppins_bold"),
        BARLOW_CONDENSED("Barlow Condensed", "barlow_condensed", "barlow_condensed_bold"),
        ROBOTO_CONDENSED("Roboto Condensed", "roboto_condensed", "roboto_condensed_bold"),
        OSWALD("Oswald", "oswald", "oswald_bold");

        public final String label;
        public final String regularId;
        public final String boldId;

        FontFamily(String label, String regularId, String boldId) {
            this.label = label;
            this.regularId = regularId;
            this.boldId = boldId;
        }

        public FontFamily next() {
            FontFamily[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum ChatTheme {
        SOFT_FROSTED("Soft Frosted Glass"),
        BUBBLE_GLASS("Glass Bubble"),
        BLOCKY_MC("Blocky Minecraft"),
        CLEAN_PILL("Clean Pill"),
        CYBER_NEON("Neon Cyber"),
        LIQUID_CLEAR("Liquid Clear"),
        LIQUID_AURORA("Liquid Aurora"),
        LIQUID_SMOKE("Liquid Smoke"),
        CREATOR_CARD("Creator Card"),
        EMBER_GLASS("Ember Glass"),
        CAELESTIA_PILL("Caelestia Pill"),
        CLASSIC_GLASS("Classic Glass"),
        MINIMAL_NEON("Minimal Neon");

        public final String label;
        ChatTheme(String label) { this.label = label; }
        public ChatTheme next() {
            ChatTheme[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum EventGiftStyle {
        GLASS_PILL("Glass Pill"),
        COMPACT_BADGE("Compact Badge"),
        NEON_STRIP("Neon Strip"),
        DARK_CARD("Dark Card"),
        MINIMAL_CLEAN("Minimal Clean");

        public final String label;
        EventGiftStyle(String label) { this.label = label; }
        public EventGiftStyle next() {
            EventGiftStyle[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum EventGiftAnimation {
        MARQUEE_LEFT("Walking Kiri ←"),
        MARQUEE_RIGHT("Walking Kanan →"),
        CYCLE_SLIDE("Slide Bergantian"),
        CYCLE_FADE("Fade Bergantian"),
        CYCLE_BOUNCE("Bounce Bergantian");

        public final String label;
        EventGiftAnimation(String label) { this.label = label; }
        public EventGiftAnimation next() {
            EventGiftAnimation[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    /** UI & Pill color theme applied to glass windows, pills, active accents, and HUD overlays (excluding Event Bind trigger tiles). */
    public enum UiTheme {
        LIQUID_LAVENDER("Liquid Lavender", 0x151422, 0xA896FF, 0xD8CEFF, 0x2AB06A),
        FROSTED_OBSIDIAN("Frosted Obsidian", 0x111216, 0x64D2FF, 0xB8ECFF, 0x30D158),
        AURORA_EMERALD("Aurora Emerald", 0x0F1C18, 0x34D399, 0xA7F3D0, 0x10B981),
        CRIMSON_EMBER("Crimson Ember", 0x1E1216, 0xFB7185, 0xFECDD3, 0xF59E0B),
        OCEAN_CYAN("Ocean Cyan", 0x0E1824, 0x38BDF8, 0xBAE6FD, 0x2DD4BF),
        CRYSTAL_MINIMAL("Crystal Minimal", 0x18181F, 0xE5E5EA, 0xFFFFFF, 0x34C759),
        LIQUID_ICE("Liquid Ice", 0x101C28, 0x7DD3FC, 0xE0F2FE, 0x38BDF8),
        LIQUID_ROSE("Liquid Rose", 0x221220, 0xF472B6, 0xFCE7F3, 0xEC4899),
        LIQUID_GRAY("Liquid Glass Gray", 0x1E2026, 0xB4BCC8, 0xE2E8F0, 0x94A3B8),
        SMOKE_GRAPHITE("Smoke Graphite", 0x15171C, 0x8E95A2, 0xCBD5E1, 0x64748B),
        FROSTED_PEARL("Frosted Pearl", 0x262832, 0xE8ECF4, 0xFFFFFF, 0xCBD5E1),
        MIDNIGHT_COBALT("Midnight Cobalt", 0x0E1528, 0x60A5FA, 0xBFDBFE, 0x3B82F6),
        AMBER_GOLD("Amber Gold", 0x1F1810, 0xFBBF24, 0xFDE68A, 0xF59E0B),
        SAKURA_MIST("Sakura Mist", 0x241620, 0xF9A8D4, 0xFCE7F3, 0xEC4899);

        public final String label;
        public final int defaultTintRgb;
        public final int accentRgb;
        public final int borderAccentRgb;
        public final int primaryRgb;

        UiTheme(String label, int defaultTintRgb, int accentRgb, int borderAccentRgb, int primaryRgb) {
            this.label = label;
            this.defaultTintRgb = defaultTintRgb;
            this.accentRgb = accentRgb;
            this.borderAccentRgb = borderAccentRgb;
            this.primaryRgb = primaryRgb;
        }

        public UiTheme next() {
            UiTheme[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    /** Shape & framing style for UI pills and overlay cards (excluding Event Bind tiles). */
    public enum IconTheme {
        LIGHT("Light Icons"),
        DARK("Dark Icons");

        public final String label;
        IconTheme(String label) { this.label = label; }
        public IconTheme next() { return this == LIGHT ? DARK : LIGHT; }
    }

    public enum MusicPillStyle {
        FROSTED_CAPSULE("Frosted Capsule"),
        MINIMAL_BAR("Minimal Bar"),
        COMPACT_MINI("Compact Mini"),
        NEON_GLOW("Neon Glow"),
        CINEMATIC_DARK("Cinematic Dark");

        public final String label;
        MusicPillStyle(String label) { this.label = label; }
        public MusicPillStyle next() {
            MusicPillStyle[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum PillStyle {
        SOFT_PILL("Soft Pill", 10, false),
        ROUNDED_CARD("Rounded Card", 6, false),
        NEON_OUTLINE("Neon Outline", 8, true),
        SHARP_GLASS("Sharp Glass", 3, false);

        public final String label;
        public final int maxRadius;
        public final boolean neonOutline;

        PillStyle(String label, int maxRadius, boolean neonOutline) {
            this.label = label;
            this.maxRadius = maxRadius;
            this.neonOutline = neonOutline;
        }

        public PillStyle next() {
            PillStyle[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    /** Animation intensity preset for main GUI interactions. */
    public enum GuiAnimationLevel {
        LIGHT("Light", 9.5f, 0.0f, 0.35f, false),
        BALANCED("Balanced", 6.2f, 1.0f, 1.0f, false),
        ULTRA("Ultra", 5.2f, 1.45f, 1.45f, true);

        public final String label;
        public final float speedMul;
        public final float slideScale;
        public final float hoverScale;
        public final boolean springOvershoot;

        GuiAnimationLevel(String label, float speedMul, float slideScale, float hoverScale, boolean springOvershoot) {
            this.label = label;
            this.speedMul = speedMul;
            this.slideScale = slideScale;
            this.hoverScale = hoverScale;
            this.springOvershoot = springOvershoot;
        }

        public GuiAnimationLevel next() {
            GuiAnimationLevel[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum OverlayAnimation {
        SPRING_POP("Bounce"),
        SLIDE_LEFT("Slide Left"),
        SLIDE_RIGHT("Slide Right"),
        SLIDE_UP("Slide Up"),
        SLIDE_DOWN("Slide Down"),
        BLUR_LEFT("Blur Left"),
        BLUR_RIGHT("Blur Right"),
        BLUR_FADE("Blur Fade"),
        ZOOM_POP("Zoom Pop"),
        FADE("Fade In/Out");

        public final String label;
        OverlayAnimation(String label) { this.label = label; }
        public OverlayAnimation next() {
            OverlayAnimation[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum OverlayAlignment {
        LEFT("Left"),
        CENTER("Center"),
        RIGHT("Right");

        public final String label;
        OverlayAlignment(String label) { this.label = label; }
        public OverlayAlignment next() {
            OverlayAlignment[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum ClickSfxMode {
        MULTIPLE("Multiple"),
        MONO("Mono");

        public final String label;
        ClickSfxMode(String label) { this.label = label; }
        public ClickSfxMode next() {
            return this == MULTIPLE ? MONO : MULTIPLE;
        }
    }

    public enum LyricsDisplayStyle {
        PILL("Pill (Walking Text)"),
        KARAOKE("Karaoke (Dango HUD)"),
        FLOATING_3D("3D Floating (Text Only)"),
        COCKPIT("Cockpit Side (Dango Glow)");

        public final String label;
        LyricsDisplayStyle(String label) { this.label = label; }
        public LyricsDisplayStyle next() {
            LyricsDisplayStyle[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum LyricsWorldFont {
        FOLLOW_UI("Ikuti Font UI"),
        MINECRAFT("Minecraft Pixel"),
        POPPINS("Poppins"),
        INTER("Inter"),
        BARLOW("Barlow Condensed"),
        OSWALD("Oswald"),
        ROBOTO("Roboto Condensed");

        public final String label;
        LyricsWorldFont(String label) { this.label = label; }
        public LyricsWorldFont next() {
            LyricsWorldFont[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum LyricsWorldLayout {
        UNIFIED("Satu Tempat"),
        PER_WORD("Per Kata (1-per-1)"),
        SCATTERED("Pecah Sebaris");

        public final String label;
        LyricsWorldLayout(String label) { this.label = label; }
        public LyricsWorldLayout next() {
            LyricsWorldLayout[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum LyricsWorldAnim {
        SMOOTH("Smooth Rise"),
        DROP("Drop Fall"),
        DROP_COLLAPSE("Drop Fade (Runtuh)"),
        BLUR("Blur Fade"),
        BOUNCE("Bounce Pop"),
        SLIDE("Slide Side"),
        ZOOM("Zoom Burst");

        public final String label;
        LyricsWorldAnim(String label) { this.label = label; }
        public LyricsWorldAnim next() {
            LyricsWorldAnim[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum LyricsWiggleMode {
        OFF("OFF"),
        ALL("Seluruh Lirik"),
        ACTIVE_ONLY("Kata Aktif Saja");

        public final String label;
        LyricsWiggleMode(String label) { this.label = label; }
        public LyricsWiggleMode next() {
            LyricsWiggleMode[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum LyricsColorMode {
        THEME("Theme / Accent"),
        CUSTOM("Custom Color"),
        RAINBOW("Rainbow Flow"),
        AURORA("Aurora Glow");

        public final String label;
        LyricsColorMode(String label) { this.label = label; }
        public LyricsColorMode next() {
            LyricsColorMode[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum TikTokBridgeMode {
        AUTO("Auto (Smart)"),
        DIRECT_JAVA("Direct Native Java"),
        EULER_JAVA("EulerStream Java"),
        NODE_JS("Node.js Bridge (PC)"),
        PYTHON_BRIDGE("Python / TikFinity");

        public final String label;
        TikTokBridgeMode(String label) { this.label = label; }
        public TikTokBridgeMode next() {
            TikTokBridgeMode[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum VoiceDuckMode {
        OFF("Off"),
        AUTO_MIC("Auto (Mic)"),
        HOLD_HOTKEY("Hold (Hotkey)");

        public final String label;
        VoiceDuckMode(String label) { this.label = label; }
        public VoiceDuckMode next() {
            VoiceDuckMode[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public static class BrowserOverlayConfig {
        public String id = UUID.randomUUID().toString();
        public String name = "Browser Source";
        public String url = "";
        public boolean enabled = true;
        public boolean muted = false;
        public float volume = 1.0f;
        public int x = 24;
        public int y = 24;
        public int width = 260;
        public int height = 150;
        public int virtualWidth = 1280;
        public int virtualHeight = 720;
        public int scale = 3;
        public String donationTheme = "AMBER";

        public BrowserOverlayConfig() {}
        public BrowserOverlayConfig(String name, String url, int x, int y) {
            this.name = name;
            this.url = url;
            this.x = x;
            this.y = y;
        }
    }

    public enum GiftDisplayMode {
        COMBO_CARD("Combo Overlay"),
        SPAM_TILES("Spam Tiling");

        public final String label;
        GiftDisplayMode(String label) { this.label = label; }
        public GiftDisplayMode next() {
            return this == COMBO_CARD ? SPAM_TILES : COMBO_CARD;
        }
    }

    public enum MusicPlaybackMode {
        AUTO("Auto (Smart)"),
        NEWPIPE("NewPipe Pure-Java"),
        YTDLP_PIPE("yt-dlp Pipe"),
        FFMPEG_URL("FFmpeg URL"),
        PURE_JAVA("Native Java");

        public final String label;
        MusicPlaybackMode(String label) { this.label = label; }
        public MusicPlaybackMode next() {
            MusicPlaybackMode[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public enum PermissionRole {
        EVERYONE("Everyone"),
        FOLLOWER("Follower"),
        SUBSCRIBER("Subscriber / Member"),
        MODERATOR("Moderator"),
        HOST_ONLY("Streamer Only");

        public final String label;
        PermissionRole(String label) { this.label = label; }
        public PermissionRole next() {
            PermissionRole[] v = values();
            return v[(ordinal() + 1) % v.length];
        }
    }

    public static class WebSocketOverlayConfig {
        public String donationTheme = "AMBER";
        public String id = UUID.randomUUID().toString();
        public String name = "WebSocket Alert";
        public String url = "";
        public boolean enabled = true;
        public boolean autoPauseMusic = true;
        public boolean playAudio = true;
        public OverlayAnimation animation = OverlayAnimation.SPRING_POP;
        public int x = 280;
        public int y = 14;
        public int width = 230;
        public int height = 74;
        public float displaySeconds = 8.5f;
        public int accentColorRgb = 0xFF9F0A;
        public int scale = 3;

        public WebSocketOverlayConfig() {}

        public WebSocketOverlayConfig(String name, String url, boolean enabled, boolean autoPauseMusic,
                                      boolean playAudio, OverlayAnimation animation, int x, int y) {
            this.name = (name == null || name.isBlank()) ? "WebSocket Alert" : name.trim();
            this.url = url == null ? "" : url.trim();
            this.enabled = enabled;
            this.autoPauseMusic = autoPauseMusic;
            this.playAudio = playAudio;
            this.animation = animation == null ? OverlayAnimation.SPRING_POP : animation;
            this.x = x;
            this.y = y;
        }
    }

    /** Resolution-independent HUD widget layout saved in screen percentages (0..1). */
    public static class WidgetLayout {
        public String id = "chat";
        public float xPct = 0.02f;
        public float yPct = 0.04f;
        public float wPct = 0.34f;
        public float hPct = 0.42f;
        public String anchor = "TOP_LEFT";
        public int minW = 120;
        public int minH = 32;
        public int maxW = 540;
        public int maxH = 380;

        public WidgetLayout() {}

        public WidgetLayout(String id, float xPct, float yPct, float wPct, float hPct,
                            String anchor, int minW, int minH, int maxW, int maxH) {
            this.id = id;
            this.xPct = xPct;
            this.yPct = yPct;
            this.wPct = wPct;
            this.hPct = hPct;
            this.anchor = anchor == null ? "TOP_LEFT" : anchor;
            this.minW = minW;
            this.minH = minH;
            this.maxW = maxW;
            this.maxH = maxH;
        }

        public int[] toRect(int sw, int sh) {
            int safeSw = Math.max(320, sw);
            int safeSh = Math.max(200, sh);
            int effMaxW = Math.max(minW, Math.min(maxW, safeSw - 8));
            int effMaxH = Math.max(minH, Math.min(maxH, safeSh - 8));
            int w = Math.clamp(Math.round(wPct * safeSw), minW, effMaxW);
            int h = Math.clamp(Math.round(hPct * safeSh), minH, effMaxH);
            int x = Math.clamp(Math.round(xPct * safeSw), 2, Math.max(2, safeSw - w - 2));
            int y = Math.clamp(Math.round(yPct * safeSh), 2, Math.max(2, safeSh - h - 2));
            return new int[]{x, y, w, h};
        }

        public void updateFromRect(int x, int y, int w, int h, int sw, int sh) {
            int safeSw = Math.max(320, sw);
            int safeSh = Math.max(200, sh);
            int effMaxW = Math.max(minW, Math.min(maxW, safeSw - 8));
            int effMaxH = Math.max(minH, Math.min(maxH, safeSh - 8));
            int cw = Math.clamp(w, minW, effMaxW);
            int ch = Math.clamp(h, minH, effMaxH);
            int cx = Math.clamp(x, 2, Math.max(2, safeSw - cw - 2));
            int cy = Math.clamp(y, 2, Math.max(2, safeSh - ch - 2));
            this.xPct = (float) cx / safeSw;
            this.yPct = (float) cy / safeSh;
            this.wPct = (float) cw / safeSw;
            this.hPct = (float) ch / safeSh;
        }

        public void sanitize() {
            if (id == null || id.isBlank()) id = "chat";
            if (anchor == null || anchor.isBlank()) anchor = "TOP_LEFT";
            if (minW < 60) minW = 60;
            if (minH < 20) minH = 20;
            if (maxW < minW) maxW = Math.max(minW + 40, 480);
            if (maxH < minH) maxH = Math.max(minH + 40, 340);
            if (!Float.isFinite(xPct)) xPct = 0.02f;
            if (!Float.isFinite(yPct)) yPct = 0.04f;
            if (!Float.isFinite(wPct)) wPct = 0.30f;
            if (!Float.isFinite(hPct)) hPct = 0.25f;
            xPct = Math.clamp(xPct, 0.0f, 0.96f);
            yPct = Math.clamp(yPct, 0.0f, 0.96f);
            wPct = Math.clamp(wPct, 0.08f, 0.98f);
            hPct = Math.clamp(hPct, 0.05f, 0.98f);
        }
    }

    public static class CommandRule {
        public String id = UUID.randomUUID().toString();
        public String title = "New Interaction";
        public boolean enabled = true;
        /** FOLLOW, SHARE, JOIN, GIFT, USER_TAP_MILESTONE, LIVE_TAP_MILESTONE */
        public String triggerType = "FOLLOW";
        public String giftId = "ANY";
        public String giftName = "Any Gift";
        public int threshold = 1;
        public boolean repeatEveryThreshold = true;
        public boolean allowSpam = true;
        public boolean oncePerUser = false;
        public String minecraftCommand = "give @p minecraft:totem_of_undying 1";
        public String popupTitle = "{nickname} triggered an event!";
        /** "COMMAND" (custom Minecraft command), "TOKIO" (Tokio hazard/morph preset), or "PYROEVENT" (native Singleplayer PyroEvent). */
        public String actionMode = "COMMAND";
        public String tokioAction = "METEOR";
        public String pyroEvent = "MLG";

        public CommandRule() {}

        public CommandRule(String title, String triggerType, String giftId, String giftName,
                           int threshold, boolean repeat, boolean allowSpam, String command, String popupTitle) {
            this.title = title;
            this.triggerType = triggerType;
            this.giftId = giftId;
            this.giftName = giftName;
            this.threshold = threshold;
            this.repeatEveryThreshold = repeat;
            this.allowSpam = allowSpam;
            this.minecraftCommand = command;
            this.popupTitle = popupTitle;
        }
    }

    public static class PlaylistTrack {
        public String title = "";
        public String author = "";
        public String videoUrl = "";
        public int durationSec = 0;
        public String thumbnailUrl = "";

        public PlaylistTrack() {}

        public PlaylistTrack(String title, String author, String videoUrl, int durationSec, String thumbnailUrl) {
            this.title = title == null ? "" : title;
            this.author = author == null ? "" : author;
            this.videoUrl = videoUrl == null ? "" : videoUrl;
            this.durationSec = durationSec;
            this.thumbnailUrl = thumbnailUrl == null ? "" : thumbnailUrl;
        }
    }

    public static class MusicPlaylist {
        public String id = UUID.randomUUID().toString();
        public String name = "My Playlist";
        public List<PlaylistTrack> tracks = new ArrayList<>();

        public MusicPlaylist() {}
        public MusicPlaylist(String name) {
            this.name = (name == null || name.isBlank()) ? "My Playlist" : name.trim();
        }
    }

    // 1. Stream Connection
    public String tiktokUsername = "";
    public String tiktokSessionId = "";
    public String tiktokTargetIdc = "";
    public String tiktokSignApiKey = "";
    public boolean tiktokUseNativeFirst = true;
    public TikTokBridgeMode tiktokBridgeMode = TikTokBridgeMode.AUTO;
    public String tiktokRawCookie = "";

    // Glass Desktop & Player Head settings (backward-compatible defaults)
    public String welcomeText = "WELCOME";
    public float welcomeScale = 1.0f;
    public float usernameScale = 1.0f;
    public boolean showHead = true;
    public boolean debugOverlayEnabled = false;
    public int debugOverlayScale = 2;
    public OverlayAnimation debugAnimation = OverlayAnimation.FADE;
    public IconTheme iconTheme = IconTheme.LIGHT;

    // Lyrics pill disable toggle & Gift PNG icons toggle
    public boolean lyricsDisablePill = false;
    public boolean giftShowPngIcons = true;

    // Voice Ducking (Auto-Mic / Hold Hotkey / Off)
    public VoiceDuckMode voiceDuckMode = VoiceDuckMode.OFF;
    public String voiceDuckMicDevice = "Default";
    public float voiceDuckThresholdDb = -35.0f;
    public float voiceDuckVolume = 0.30f;
    public int voiceDuckHoldMs = 600;
    public int voiceDuckAttackMs = 100;
    public int voiceDuckReleaseMs = 500;

    // Multi-Slot Web Browser Overlays (OBS Browser Source / Media Share)
    public List<BrowserOverlayConfig> browserOverlays = new ArrayList<>();
    public int tiktokBridgePort = 8765;
    public String youtubeTarget = "";

    // 1b. Legacy single External WebSocket fields (auto-migrated to wsOverlays on load)
    public boolean externalWsEnabled = false;
    public String externalWsUrl = "";
    public boolean externalWsAutoPauseMusic = true;
    public boolean externalWsPlayAudio = true;

    // 1c. Multi-WebSocket Overlays (each with independent position, size, animation, & connection)
    public boolean wsMasterOverlayEnabled = true;
    public List<WebSocketOverlayConfig> wsOverlays = new ArrayList<>();

    // 2. Global Liquid-Glass Theme, Pill Style, Animation Preset, Font & True Scale (1..5)
    public boolean customFontEnabled = true;
    public FontFamily fontFamily = FontFamily.POPPINS;
    public int uiScale = 2;
    public UiTheme uiTheme = UiTheme.MIDNIGHT_COBALT;
    public PillStyle pillStyle = PillStyle.SOFT_PILL;
    public GuiAnimationLevel guiAnimation = GuiAnimationLevel.BALANCED;
    public ChatTheme chatTheme = ChatTheme.SOFT_FROSTED;
    public int chatGlassBgRgb = 0x161826;
    public int chatGlassBorderRgb = 0xB8A8FF;
    public float chatGlassOpacity = 0.72f;
    public boolean chatShowAvatar = true;
    public int masterGlassColorRgb = 0x0E1528;
    public float masterGlassOpacity = 0.36f;
    public float blurIntensity = 0.78f;
    /** Use Minecraft's own menu background blur behind the J dashboard (follows Video Settings > Menu Background Blur). */
    public boolean vanillaMenuBlur = true;
    public QualityPreset qualityPreset = QualityPreset.BALANCED;

    // 3. Master & Per-Overlay Enable/Disable Toggles + Chat/Feed Overlay
    public boolean masterOverlayEnabled = true;
    public boolean feedOverlayEnabled = true;
    public int feedOverlayX = 14;
    public int feedOverlayY = 14;
    public int feedOverlayWidth = 250;
    public int feedOverlayHeight = 165;
    public float feedFadeSeconds = 8.5f;
    public boolean showChatEvents = true;
    public boolean showFollowEvents = true;
    public boolean showShareEvents = true;
    public boolean showJoinEvents = true;
    public boolean collapseJoinEvents = true;
    public boolean showTapTapsInFeed = true;
    public OverlayAnimation feedAnimation = OverlayAnimation.SPRING_POP;
    public int feedOverlayScale = 2;
    public OverlayAlignment feedAlignment = OverlayAlignment.LEFT;

    // Chat nickname colors by viewer role
    public int chatColorModeratorRgb = 0x30D158;
    public int chatColorFollowerRgb = 0x5AC8FA;
    public int chatColorNonFollowerRgb = 0xE5E5EA;
    public int chatColorSubscriberRgb = 0xBF5AF2;

    // 3b. Separate Join Overlay
    public boolean joinOverlayEnabled = true;
    public int joinOverlayX = 14;
    public int joinOverlayY = 186;
    public int joinOverlayWidth = 210;
    public int joinOverlayHeight = 40;
    public float joinFadeSeconds = 5.0f;
    public OverlayAnimation joinAnimation = OverlayAnimation.SLIDE_LEFT;
    public int joinOverlayScale = 2;

    // 3c. Separate Tap-Tap (Like) Overlay
    public boolean tapOverlayEnabled = true;
    public int tapOverlayX = 276;
    public int tapOverlayY = 14;
    public int tapOverlayWidth = 210;
    public int tapOverlayHeight = 40;
    public float tapFadeSeconds = 5.0f;
    public boolean collapseTapEvents = true;
    public OverlayAnimation tapAnimation = OverlayAnimation.SPRING_POP;
    public int tapOverlayScale = 2;

    // 3d. Separate Follow & Share Overlay
    public boolean followOverlayEnabled = true;
    public int followOverlayX = 276;
    public int followOverlayY = 62;
    public int followOverlayWidth = 220;
    public int followOverlayHeight = 68;
    public float followFadeSeconds = 7.0f;
    public OverlayAnimation followAnimation = OverlayAnimation.SLIDE_RIGHT;
    public int followOverlayScale = 2;

    // 4. Separate Incoming Gift Overlay
    public boolean giftOverlayEnabled = true;
    public int giftOverlayX = 14;
    public int giftOverlayY = 234;
    public int giftOverlayWidth = 220;
    public int giftOverlayHeight = 88;
    public GiftDisplayMode giftDisplayMode = GiftDisplayMode.COMBO_CARD;
    public float giftComboWindowSeconds = 5.0f;
    public int spamTileThresholdCoins = 1;
    public OverlayAnimation giftAnimation = OverlayAnimation.SPRING_POP;
    public int giftOverlayScale = 2;
    public OverlayAlignment giftAlignment = OverlayAlignment.LEFT;

    // 4b. Walking / Slide Text Overlay (single-line dynamic-width pill cycling through custom lines)
    public boolean walkingTextEnabled = false;
    public int walkingTextX = -1;
    public int walkingTextY = 36;
    public int walkingTextMaxWidth = 300;
    public int walkingTextHeight = 26;
    public float walkingTextIntervalSeconds = 6.0f;
    public OverlayAnimation walkingTextAnimation = OverlayAnimation.SPRING_POP;
    public boolean walkingTextFollowMainTheme = true;
    public PillStyle walkingTextCustomPillStyle = PillStyle.SOFT_PILL;
    public float walkingTextGlassOpacity = 0.68f;

    // Per-overlay theme / style / opacity overrides (Tahap A12)
    public boolean giftFollowGlobalTheme = true;
    public PillStyle giftPillStyle = PillStyle.SOFT_PILL;
    public float giftGlassOpacity = 0.68f;
    public boolean eventGiftFollowGlobalTheme = true;
    public float eventGiftGlassOpacity = 0.68f;
    public boolean joinFollowGlobalTheme = true;
    public PillStyle joinPillStyle = PillStyle.SOFT_PILL;
    public float joinGlassOpacity = 0.68f;
    public boolean tapFollowGlobalTheme = true;
    public PillStyle tapPillStyle = PillStyle.SOFT_PILL;
    public float tapGlassOpacity = 0.68f;
    public boolean followFollowGlobalTheme = true;
    public PillStyle followPillStyle = PillStyle.SOFT_PILL;
    public float followGlassOpacity = 0.68f;
    public boolean reduceAnimations = false;
    public int walkingTextCustomAccentRgb = 0x5AC8FA;
    public int walkingTextCustomTextRgb = 0xFFFFFF;
    public List<String> walkingTextLines = defaultWalkingTextLines();
    public int walkingTextScale = 2;

    // 3g. Event Gift Showcase Overlay (synced with active Gift Event Binds)
    public boolean eventGiftOverlayEnabled = false;
    public int eventGiftOverlayScale = 2;
    public EventGiftStyle eventGiftStyle = EventGiftStyle.GLASS_PILL;
    public EventGiftAnimation eventGiftAnimation = EventGiftAnimation.MARQUEE_LEFT;
    public float eventGiftIntervalSeconds = 4.0f;
    public OverlayAlignment walkingTextAlignment = OverlayAlignment.CENTER;

    // 4c. Synced Lyrics Overlay (Dango-style Karaoke + Walking Text Pill mode)
    public boolean lyricsOverlayEnabled = true;
    public LyricsDisplayStyle lyricsDisplayStyle = LyricsDisplayStyle.PILL;
    public OverlayAnimation lyricsAnimation = OverlayAnimation.BLUR_FADE;
    public OverlayAlignment lyricsAlignment = OverlayAlignment.CENTER;
    public int lyricsOverlayScale = 2;
    public boolean lyricsWordSyncHighlight = true;
    public boolean lyricsFollowMainTheme = true;
    public PillStyle lyricsCustomPillStyle = PillStyle.SOFT_PILL;
    public int lyricsCustomAccentRgb = 0xA896FF;
    public int lyricsCustomTextRgb = 0xFFFFFF;
    public long lyricsOffsetMs = 0L;
    // DangoMusic-adapted lyric glow, color, and animation settings
    public boolean lyricsGlowEnabled = true;
    public boolean lyricsGlowNightOnly = false;
    public boolean lyricsCustomGlowColor = false;
    public int lyricsGlowColorRgb = 0xA896FF;
    public float lyricsGlowStrength = 0.65f;
    public int lyricsGlowRadius = 2;
    public LyricsColorMode lyricsColorMode = LyricsColorMode.THEME;
    public boolean lyricsWiggleEnabled = false;
    public LyricsWiggleMode lyricsWiggleMode = LyricsWiggleMode.OFF;
    public int lyricsWiggleFps = 8;
    public float lyricsWiggleAmount = 0.8f;
    public boolean lyricsWordPop = true;
    public boolean lyricsTextFlash = false;
    public boolean lyricsCockpitRight = false;
    // True 3D World-Space Lyrics (DangoMusic-style terrain/sky floating lyrics)
    public LyricsWorldFont lyricsWorldFont = LyricsWorldFont.FOLLOW_UI;
    public LyricsWorldLayout lyricsWorldLayout = LyricsWorldLayout.UNIFIED;
    public LyricsWorldAnim lyricsWorldAnim = LyricsWorldAnim.SMOOTH;
    /** How long (in seconds) previous 3D lyric/word stays visible before starting exit animation. */
    public float lyricsWorldPrevHoldSec = 0.0f;
    public float lyricsWorldDistance = 6.5f;
    public float lyricsWorldScale = 1.0f;
    public float lyricsWorldSpread = 22.0f;
    public boolean lyricsWorldFacePlayer = true;
    public boolean lyricsWorldStayOnScreen = true;
    public boolean lyricsWorldAboveGround = true;
    public boolean lyricsWorldKeepAway = true;

    // 5. Tab 3-Panel Drawer (Toggle by default)
    public boolean dynamicIslandEnabled = true;
    public int dynamicIslandX = -1;
    public int dynamicIslandY = -1;
    public int dynamicIslandWidth = 340;
    public int dynamicIslandHeight = 160;
    public boolean dynamicIslandToggleMode = true;

    // Floating Music Pill Overlay
    public boolean musicPillEnabled = true;
    public int musicPillX = -1;
    public int musicPillY = -1;
    public int musicPillWidth = 240;
    public int musicPillHeight = 42;
    public MusicPillStyle musicPillStyle = MusicPillStyle.FROSTED_CAPSULE;
    public OverlayAnimation musicAnimation = OverlayAnimation.SLIDE_UP;
    public String lastDashboardPage = "HOME_BENTO";
    public int musicOverlayScale = 2;

    // 6. Music System (!pyreq, !pyskip, !pause, !unpause, yt-dlp, Underwater/Sleep DSP, Named Playlists)
    public boolean musicEnabled = true;
    public boolean musicAutoplay = false;
    public int musicRepeatMode = 0; // 0 = OFF, 1 = REPEAT ONE, 2 = REPEAT ALL
    public String saweriaTheme = "AMBER";
    public String sociabuzzTheme = "MIDNIGHT";
    public String uiLanguage = "id"; // "id" = Indonesia, "en" = English
    public List<PlaylistTrack> musicHistory = new ArrayList<>();
    public MusicPlaybackMode musicPlaybackMode = MusicPlaybackMode.NEWPIPE;
    public String reqPrefix = "!pyreq";
    public String skipPrefix = "!pyskip";
    public String pausePrefix = "!pause";
    public String unpausePrefix = "!unpause";
    public PermissionRole reqPermission = PermissionRole.EVERYONE;
    public PermissionRole skipPermission = PermissionRole.MODERATOR;
    public PermissionRole pausePermission = PermissionRole.MODERATOR;
    public int voteSkipRequired = 3;
    public int reqCooldownSeconds = 15;
    public int maxSongDurationSeconds = 600;
    public int maxQueueSize = 25;
    public boolean musicFastTrackEnabled = false;
    public String musicFastTrackGiftId = "5655";
    public String musicFastTrackGiftName = "Rose";
    public boolean musicFastTrackDirectPlay = false;
    public String musicDirectPlayGiftId = "7934";
    public String musicDirectPlayGiftName = "Heart Me";
    public float musicVolume = 0.70f;
    // Radial Audio Controls (Bagian C & E & F)
    public int audioVolumePct = 70;     // 0..100 (default 70%)
    public int audioBassPct = 0;        // 0..100 (default 0%)
    public int audioSubPct = 0;         // 0..100 (default 0%)
    public int audioTreblePct = 0;      // 0..100 (default 0%)
    public int audioPitchPct = 50;      // 0..100 (default 50% = neutral)
    public float audioSpeed = 1.0f;     // discrete: 0.5, 1.0, 1.5, 2.0 (default 1x)
    // 8D Stereo Auto-Panning (L <-> R)
    public boolean audio8dPanning = false;
    public boolean spinMusicCoverArt = true;
    public float audio8dSpeed = 0.22f;
    // Resolution-independent HUD Widget Layouts (Bagian A & F)
    public Map<String, WidgetLayout> widgetLayouts = defaultWidgetLayouts();

    // 5c. Dynamic Island (Notch) & Scene Presets (Fase 1 UI Redesign)
    public boolean notchEnabled = true;
    public int notchOffsetX = 0;
    public int notchOffsetY = 6;
    public int notchIdleWidth = 148;
    public int notchIdleHeight = 24;
    public int notchPeekMs = 4500;
    public int notchScale = 3; // 1..5 (3 = 100%, scroll-to-scale in Layout Editor)
    public int notchBubbleDurationMs = 900; // 400..2200 ms (!pyreq bubble flight duration)
    public int notchBubbleSmoothness = 3;   // 1..5 (easing smoothness curve)
    public float dashboardScale = 1.0f;     // 0.72f..1.25f (bottom-right corner resize scale)
    public boolean notchShowMusic = true;
    public boolean notchShowStats = true;
    public boolean notchShowAlerts = true;
    public boolean notchShowClockOffline = true;
    public boolean notchShowInChat = true;
    public boolean notchExpandOnHoverInChat = true;
    public boolean notchShowInInventory = true;
    public boolean studioShowInspector = true;
    public String activeSceneName = "Live Full";
    public boolean underwaterAudioMuffle = true;
    public boolean sleepAudioFade = true;
    public boolean menuAudioMuffle = true;
    public boolean caveAudioReverb = true;
    public boolean lavaPowderSnowAudioMuffle = true;
    public boolean lowHealthAudioEffect = true;
    public boolean damageAudioDuck = true;
    public boolean potionAudioEffects = true;
    public boolean weatherAudioEffect = true;
    public boolean dimensionAudioReverb = true;
    public boolean deathAudioEffect = true;
    public boolean elytraAltitudeAudioReverb = true;
    public String customYtDlpPath = "";
    public boolean autoDownloadYtDlp = false;
    public String customFfmpegPath = "";
    public boolean normalizeAudio = true;
    public boolean ingameChatCommands = true;
    public List<MusicPlaylist> playlists = defaultPlaylists();

    // 6b. Blacklists
    public List<String> blacklistedSongs = new ArrayList<>();
    public List<String> blacklistedWords = new ArrayList<>();

    // 7. Command Integration & Event Bind Tiles
    public boolean commandTriggersEnabled = true;
    public int maxCommandsPerTick = 20;
    public List<CommandRule> commandRules = defaultCommandRules();

    // 8. Sound Effects
    public boolean sfxEnabled = true;
    public float sfxVolume = 0.75f;
    public long sfxCooldownMs = 150L;

    public boolean sfxUiEnabled = true;
    public ClickSfxMode sfxClickMode = ClickSfxMode.MULTIPLE;
    public String sfxClickMonoSound = "ui.click.1";
    public List<String> sfxClickMultiPool = defaultClickMultiPool();
    public boolean sfxChatEnabled = true;
    public boolean sfxFollowEnabled = true;
    public boolean sfxJoinEnabled = false;
    public boolean sfxShareEnabled = true;
    public boolean sfxGiftEnabled = true;
    public boolean sfxMilestoneEnabled = true;
    public boolean sfxMusicEnabled = true;

    public String sfxSoundChat = "event.chat";
    public String sfxSoundFollow = "event.follow";
    public String sfxSoundJoin = "event.join";
    public String sfxSoundShare = "event.share";
    public String sfxSoundGift = "event.gift_combo";
    public String sfxSoundMilestone = "event.milestone";

    private static PyLiveConfig instance = new PyLiveConfig();
    private static final ScheduledExecutorService SAVE_SCHED = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "PyLive-ConfigSave");
        t.setDaemon(true);
        return t;
    });
    private static ScheduledFuture<?> pendingSaveTask;

    public static final float[] VALID_SPEEDS = {0.5f, 1.0f, 1.5f, 2.0f};

    public static float snapAudioSpeed(float raw) {
        if (!Float.isFinite(raw)) return 1.0f;
        float best = VALID_SPEEDS[0];
        float bestDist = Math.abs(raw - best);
        for (float v : VALID_SPEEDS) {
            float d = Math.abs(raw - v);
            if (d < bestDist) {
                bestDist = d;
                best = v;
            }
        }
        return best;
    }

    public static Map<String, WidgetLayout> defaultWidgetLayouts() {
        Map<String, WidgetLayout> map = new LinkedHashMap<>();
        map.put("chat",         new WidgetLayout("chat",         0.02f, 0.04f, 0.34f, 0.44f, "TOP_LEFT",     110, 48, 560, 420));
        map.put("join",         new WidgetLayout("join",         0.02f, 0.50f, 0.28f, 0.11f, "TOP_LEFT",     110, 26, 460, 180));
        map.put("tap",          new WidgetLayout("tap",          0.38f, 0.04f, 0.28f, 0.11f, "TOP_LEFT",     110, 26, 460, 180));
        map.put("follow",       new WidgetLayout("follow",       0.38f, 0.17f, 0.30f, 0.18f, "TOP_LEFT",     120, 32, 480, 220));
        map.put("debug",        new WidgetLayout("debug",        0.02f, 0.72f, 0.30f, 0.18f, "TOP_LEFT",     120, 32, 500, 240));
        map.put("gift",         new WidgetLayout("gift",         0.02f, 0.64f, 0.30f, 0.24f, "TOP_LEFT",     130, 36, 500, 280));
        map.put("walking_text", new WidgetLayout("walking_text", 0.30f, 0.09f, 0.40f, 0.08f, "TOP_CENTER",   120, 22, 600, 96));
        map.put("event_gift",   new WidgetLayout("event_gift",   0.25f, 0.16f, 0.50f, 0.09f, "TOP_CENTER",   140, 24, 680, 110));
        map.put("music",        new WidgetLayout("music",        0.66f, 0.84f, 0.32f, 0.12f, "BOTTOM_RIGHT", 150, 32, 480, 140));
        map.put("lyrics",       new WidgetLayout("lyrics",       0.22f, 0.78f, 0.56f, 0.14f, "BOTTOM_CENTER", 140, 24, 680, 180));
        return map;
    }

    public WidgetLayout getWidgetLayout(String id) {
        if (widgetLayouts == null) widgetLayouts = defaultWidgetLayouts();
        WidgetLayout wl = widgetLayouts.get(id);
        if (wl == null) {
            Map<String, WidgetLayout> defs = defaultWidgetLayouts();
            wl = defs.getOrDefault(id, new WidgetLayout(id, 0.38f, 0.04f, 0.32f, 0.20f, "TOP_LEFT", 120, 40, 500, 260));
            widgetLayouts.put(id, wl);
        }
        wl.sanitize();
        return wl;
    }

    public synchronized static void saveDebounced(long delayMs) {
        if (pendingSaveTask != null) {
            pendingSaveTask.cancel(false);
        }
        pendingSaveTask = SAVE_SCHED.schedule(PyLiveConfig::save, Math.max(100L, delayMs), TimeUnit.MILLISECONDS);
    }

    public static List<String> defaultClickMultiPool() {
        List<String> pool = new ArrayList<>();
        pool.add("ui.click.1");
        pool.add("ui.click.2");
        pool.add("ui.click.3");
        return pool;
    }

    public static List<String> defaultWalkingTextLines() {
        List<String> lines = new ArrayList<>();
        lines.add("Jangan lupa follow & tap-tap!");
        lines.add("!pyreq <judul lagu> untuk request musik");
        return lines;
    }

    public static List<MusicPlaylist> defaultPlaylists() {
        List<MusicPlaylist> list = new ArrayList<>();
        list.add(new MusicPlaylist("Liked Music"));
        list.add(new MusicPlaylist("Stream Chill"));
        return list;
    }

    public static List<CommandRule> defaultCommandRules() {
        List<CommandRule> rules = new ArrayList<>();
        rules.add(new CommandRule(
            "Follow", "FOLLOW", "", "", 1, true, true,
            "give @p minecraft:totem_of_undying 1",
            "{nickname} baru saja follow!"
        ));
        rules.add(new CommandRule(
            "Share", "SHARE", "", "", 1, true, true,
            "give @p minecraft:golden_apple 1",
            "{nickname} baru saja share live!"
        ));
        rules.add(new CommandRule(
            "Gift: Rose", "GIFT", "5655", "Rose", 1, true, true,
            "summon minecraft:zombie ~ ~1 ~",
            "{nickname} baru saja memberikan {gift_name}"
        ));
        rules.add(new CommandRule(
            "Gift: Heart Me", "GIFT", "7934", "Heart Me", 1, true, true,
            "effect give @p minecraft:regeneration 5 1",
            "{nickname} baru saja memberikan {gift_name}"
        ));
        rules.add(new CommandRule(
            "Tap-Tap Milestone", "LIVE_TAP_MILESTONE", "", "", 100, true, true,
            "give @p minecraft:cooked_beef 4",
            "Live mencapai {total_taps} tap-tap!"
        ));
        return rules;
    }

    public static PyLiveConfig get() {
        return instance;
    }

    /** True scale multiplier for pill heights, padding, and icons matching font scale 1..5. */
    public float getUiScaleFactor() {
        return switch (Math.clamp(uiScale, 1, 5)) {
            case 1 -> 0.62f;
            case 2 -> 0.74f;
            case 3 -> 0.88f;
            case 4 -> 1.02f;
            case 5 -> 1.16f;
            default -> 0.88f;
        };
    }

    public int getGlassFillArgb(float alphaScale) {
        int a = Math.clamp(Math.round(masterGlassOpacity * alphaScale * 255f), 0, 255);
        return (a << 24) | (masterGlassColorRgb & 0x00FFFFFF);
    }

    public int getGlassBorderArgb() {
        int r = Math.min(255, ((masterGlassColorRgb >> 16) & 0xFF) + 105);
        int g = Math.min(255, ((masterGlassColorRgb >> 8) & 0xFF) + 105);
        int b = Math.min(255, (masterGlassColorRgb & 0xFF) + 105);
        return (0x52 << 24) | (r << 16) | (g << 8) | b;
    }

    public boolean isWordBlacklisted(String text) {
        if (text == null || text.isBlank() || blacklistedWords == null || blacklistedWords.isEmpty()) return false;
        String lower = text.toLowerCase(java.util.Locale.ROOT);
        for (String w : blacklistedWords) {
            if (w != null && !w.isBlank() && lower.contains(w.trim().toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public boolean isSongBlacklisted(String titleOrUrl) {
        if (titleOrUrl == null || titleOrUrl.isBlank() || blacklistedSongs == null || blacklistedSongs.isEmpty()) return false;
        String lower = titleOrUrl.toLowerCase(java.util.Locale.ROOT);
        for (String s : blacklistedSongs) {
            if (s != null && !s.isBlank() && lower.contains(s.trim().toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public WebSocketOverlayConfig findWsOverlay(String id) {
        if (id == null || id.isBlank() || wsOverlays == null) return null;
        for (WebSocketOverlayConfig w : wsOverlays) {
            if (id.equals(w.id)) return w;
        }
        return null;
    }

    public void resetOverlayPositions() {
        feedOverlayX = 14;
        feedOverlayY = 14;
        feedOverlayWidth = 250;
        feedOverlayHeight = 165;
        joinOverlayX = 14;
        joinOverlayY = 186;
        joinOverlayWidth = 210;
        joinOverlayHeight = 40;
        tapOverlayX = 276;
        tapOverlayY = 14;
        tapOverlayWidth = 210;
        tapOverlayHeight = 40;
        followOverlayX = 276;
        followOverlayY = 62;
        followOverlayWidth = 220;
        followOverlayHeight = 68;
        giftOverlayX = 14;
        giftOverlayY = 234;
        giftOverlayWidth = 220;
        giftOverlayHeight = 88;
        walkingTextX = -1;
        walkingTextY = 36;
        walkingTextMaxWidth = 300;
        walkingTextHeight = 26;
        musicPillX = -1;
        musicPillY = -1;
        musicPillWidth = 240;
        musicPillHeight = 42;
        if (wsOverlays != null) {
            for (int i = 0; i < wsOverlays.size(); i++) {
                WebSocketOverlayConfig w = wsOverlays.get(i);
                w.x = 280;
                w.y = 14 + i * 82;
                w.width = 230;
                w.height = 74;
            }
        }
        notchScale = 3;
        widgetLayouts = defaultWidgetLayouts();
        save();
    }

    public static void load() {
        if (!Files.exists(CONFIG_PATH)) {
            instance = new PyLiveConfig();
            save();
            return;
        }
        try {
            String json = Files.readString(CONFIG_PATH);
            // Map legacy FADE_BLUR enum name safely to FADE
            json = json.replace("\"FADE_BLUR\"", "\"FADE\"");
            PyLiveConfig loaded = GSON.fromJson(json, PyLiveConfig.class);
            instance = (loaded != null) ? loaded : new PyLiveConfig();
            if (instance.qualityPreset == null) instance.qualityPreset = QualityPreset.BALANCED;
            if (instance.fontFamily == null) instance.fontFamily = FontFamily.POPPINS;
            if (instance.uiTheme == null) instance.uiTheme = UiTheme.MIDNIGHT_COBALT;
            if (instance.pillStyle == null) instance.pillStyle = PillStyle.SOFT_PILL;
            if (instance.guiAnimation == null) instance.guiAnimation = GuiAnimationLevel.BALANCED;
            if (instance.chatTheme == null) instance.chatTheme = ChatTheme.SOFT_FROSTED;
            if (instance.chatGlassBgRgb == 0) instance.chatGlassBgRgb = 0x161826;
            if (instance.chatGlassBorderRgb == 0) instance.chatGlassBorderRgb = 0xB8A8FF;
            if (instance.chatGlassOpacity <= 0.05f || instance.chatGlassOpacity > 1.0f) instance.chatGlassOpacity = 0.72f;
            instance.uiScale = Math.clamp(instance.uiScale <= 0 ? 2 : instance.uiScale, 1, 5);
            if (instance.maxSongDurationSeconds <= 0 || instance.maxSongDurationSeconds > 600) {
                instance.maxSongDurationSeconds = 600;
            }
            if (instance.feedOverlayWidth < 120) instance.feedOverlayWidth = 250;
            if (instance.joinOverlayWidth < 120) instance.joinOverlayWidth = 210;
            if (instance.tapOverlayWidth < 120) instance.tapOverlayWidth = 210;
            if (instance.followOverlayWidth < 120) instance.followOverlayWidth = 220;
            if (instance.giftOverlayWidth < 140) instance.giftOverlayWidth = 220;
            if (instance.walkingTextMaxWidth < 120) instance.walkingTextMaxWidth = 300;
            if (instance.musicPillWidth < 160) instance.musicPillWidth = 240;
            if (instance.feedOverlayHeight < 48) instance.feedOverlayHeight = 165;
            if (instance.joinOverlayHeight < 28) instance.joinOverlayHeight = 40;
            if (instance.tapOverlayHeight < 28) instance.tapOverlayHeight = 40;
            if (instance.followOverlayHeight < 34) instance.followOverlayHeight = 68;
            if (instance.giftOverlayHeight < 36) instance.giftOverlayHeight = 88;
            if (instance.walkingTextHeight < 22) instance.walkingTextHeight = 26;
            if (instance.musicPillHeight < 32) instance.musicPillHeight = 42;
            if (instance.joinFadeSeconds < 2.0f) instance.joinFadeSeconds = 5.0f;
            if (instance.tapFadeSeconds < 2.0f) instance.tapFadeSeconds = 5.0f;
            if (instance.followFadeSeconds < 2.0f) instance.followFadeSeconds = 7.0f;
            if (instance.walkingTextIntervalSeconds < 2.0f) instance.walkingTextIntervalSeconds = 6.0f;
            if (instance.feedAnimation == null) instance.feedAnimation = OverlayAnimation.SPRING_POP;
            if (instance.joinAnimation == null) instance.joinAnimation = OverlayAnimation.SLIDE_LEFT;
            if (instance.tapAnimation == null) instance.tapAnimation = OverlayAnimation.SPRING_POP;
            if (instance.followAnimation == null) instance.followAnimation = OverlayAnimation.SLIDE_RIGHT;
            if (instance.giftAnimation == null) instance.giftAnimation = OverlayAnimation.SPRING_POP;
            if (instance.walkingTextAnimation == null) instance.walkingTextAnimation = OverlayAnimation.SPRING_POP;
            if (instance.walkingTextCustomPillStyle == null) instance.walkingTextCustomPillStyle = PillStyle.SOFT_PILL;
            if (instance.walkingTextGlassOpacity <= 0.04f || instance.walkingTextGlassOpacity > 1.0f) instance.walkingTextGlassOpacity = 0.68f;
            if (instance.giftPillStyle == null) instance.giftPillStyle = PillStyle.SOFT_PILL;
            if (instance.giftGlassOpacity <= 0.04f || instance.giftGlassOpacity > 1.0f) instance.giftGlassOpacity = 0.68f;
            if (instance.eventGiftGlassOpacity <= 0.04f || instance.eventGiftGlassOpacity > 1.0f) instance.eventGiftGlassOpacity = 0.68f;
            if (instance.joinPillStyle == null) instance.joinPillStyle = PillStyle.SOFT_PILL;
            if (instance.joinGlassOpacity <= 0.04f || instance.joinGlassOpacity > 1.0f) instance.joinGlassOpacity = 0.68f;
            if (instance.tapPillStyle == null) instance.tapPillStyle = PillStyle.SOFT_PILL;
            if (instance.tapGlassOpacity <= 0.04f || instance.tapGlassOpacity > 1.0f) instance.tapGlassOpacity = 0.68f;
            if (instance.followPillStyle == null) instance.followPillStyle = PillStyle.SOFT_PILL;
            if (instance.followGlassOpacity <= 0.04f || instance.followGlassOpacity > 1.0f) instance.followGlassOpacity = 0.68f;
            if (instance.reqPrefix == null || instance.reqPrefix.isBlank() || instance.reqPrefix.trim().equalsIgnoreCase("!req")) {
                instance.reqPrefix = "!pyreq";
            } else {
                instance.reqPrefix = instance.reqPrefix.trim();
            }
            if (instance.walkingTextCustomAccentRgb == 0) instance.walkingTextCustomAccentRgb = 0x5AC8FA;
            if (instance.walkingTextCustomTextRgb == 0) instance.walkingTextCustomTextRgb = 0xFFFFFF;
            if (instance.walkingTextLines == null) instance.walkingTextLines = defaultWalkingTextLines();
            if (instance.musicAnimation == null) instance.musicAnimation = OverlayAnimation.SLIDE_UP;
            instance.feedOverlayScale = Math.clamp(instance.feedOverlayScale <= 0 ? 2 : instance.feedOverlayScale, 1, 5);
            instance.joinOverlayScale = Math.clamp(instance.joinOverlayScale <= 0 ? 2 : instance.joinOverlayScale, 1, 5);
            instance.tapOverlayScale = Math.clamp(instance.tapOverlayScale <= 0 ? 2 : instance.tapOverlayScale, 1, 5);
            instance.followOverlayScale = Math.clamp(instance.followOverlayScale <= 0 ? 2 : instance.followOverlayScale, 1, 5);
            instance.giftOverlayScale = Math.clamp(instance.giftOverlayScale <= 0 ? 2 : instance.giftOverlayScale, 1, 5);
            instance.walkingTextScale = Math.clamp(instance.walkingTextScale <= 0 ? 2 : instance.walkingTextScale, 1, 5);
            instance.eventGiftOverlayScale = Math.clamp(instance.eventGiftOverlayScale <= 0 ? 2 : instance.eventGiftOverlayScale, 1, 5);
            if (instance.eventGiftStyle == null) instance.eventGiftStyle = EventGiftStyle.GLASS_PILL;
            if (instance.eventGiftAnimation == null) instance.eventGiftAnimation = EventGiftAnimation.MARQUEE_LEFT;
            if (!Float.isFinite(instance.eventGiftIntervalSeconds) || instance.eventGiftIntervalSeconds < 1.5f || instance.eventGiftIntervalSeconds > 20f) {
                instance.eventGiftIntervalSeconds = 4.0f;
            }
            instance.musicOverlayScale = Math.clamp(instance.musicOverlayScale <= 0 ? 2 : instance.musicOverlayScale, 1, 5);
            instance.lyricsOverlayScale = Math.clamp(instance.lyricsOverlayScale <= 0 ? 2 : instance.lyricsOverlayScale, 1, 5);
            if (instance.feedAlignment == null) instance.feedAlignment = OverlayAlignment.LEFT;
            if (instance.walkingTextAlignment == null) instance.walkingTextAlignment = OverlayAlignment.CENTER;
            if (instance.giftAlignment == null) instance.giftAlignment = OverlayAlignment.LEFT;
            if (instance.lyricsAlignment == null) instance.lyricsAlignment = OverlayAlignment.CENTER;
            if (instance.lyricsDisplayStyle == null) instance.lyricsDisplayStyle = LyricsDisplayStyle.PILL;
            if (instance.iconTheme == null) instance.iconTheme = IconTheme.LIGHT;
            if (instance.debugAnimation == null) instance.debugAnimation = OverlayAnimation.FADE;
            instance.debugOverlayScale = Math.clamp(instance.debugOverlayScale <= 0 ? 2 : instance.debugOverlayScale, 1, 5);
            if (instance.tiktokBridgeMode == null) instance.tiktokBridgeMode = TikTokBridgeMode.AUTO;
            if (instance.tiktokRawCookie == null) instance.tiktokRawCookie = "";
            if (instance.welcomeText == null || instance.welcomeText.isBlank()) instance.welcomeText = "WELCOME";
            if (!Float.isFinite(instance.welcomeScale) || instance.welcomeScale < 0.5f || instance.welcomeScale > 2.0f) instance.welcomeScale = 1.0f;
            if (!Float.isFinite(instance.usernameScale) || instance.usernameScale < 0.5f || instance.usernameScale > 2.0f) instance.usernameScale = 1.0f;
            if (instance.voiceDuckMode == null) instance.voiceDuckMode = VoiceDuckMode.OFF;
            if (instance.voiceDuckMicDevice == null || instance.voiceDuckMicDevice.isBlank()) instance.voiceDuckMicDevice = "Default";
            instance.voiceDuckThresholdDb = Math.clamp(instance.voiceDuckThresholdDb, -60.0f, -10.0f);
            instance.voiceDuckVolume = Math.clamp(instance.voiceDuckVolume, 0.05f, 0.90f);
            instance.voiceDuckHoldMs = Math.clamp(instance.voiceDuckHoldMs <= 0 ? 600 : instance.voiceDuckHoldMs, 100, 3000);
            instance.voiceDuckAttackMs = Math.clamp(instance.voiceDuckAttackMs <= 0 ? 100 : instance.voiceDuckAttackMs, 20, 1000);
            instance.voiceDuckReleaseMs = Math.clamp(instance.voiceDuckReleaseMs <= 0 ? 500 : instance.voiceDuckReleaseMs, 50, 2500);
            if (instance.browserOverlays == null) instance.browserOverlays = new ArrayList<>();
            for (int i = 0; i < instance.browserOverlays.size(); i++) {
                BrowserOverlayConfig b = instance.browserOverlays.get(i);
                if (b.id == null || b.id.isBlank()) b.id = UUID.randomUUID().toString();
                if (b.name == null || b.name.isBlank()) b.name = "Browser " + (i + 1);
                if (b.url == null) b.url = "";
                if (b.width < 120) b.width = 260;
                if (b.height < 80) b.height = 150;
                if (b.virtualWidth < 320) b.virtualWidth = 1280;
                if (b.virtualHeight < 180) b.virtualHeight = 720;
                b.scale = Math.clamp(b.scale <= 0 ? 3 : b.scale, 1, 5);
            }
            if (instance.lyricsAnimation == null) instance.lyricsAnimation = OverlayAnimation.BLUR_FADE;
            if (instance.lyricsCustomPillStyle == null) instance.lyricsCustomPillStyle = PillStyle.SOFT_PILL;
            if (instance.lyricsCustomAccentRgb == 0) instance.lyricsCustomAccentRgb = 0xA896FF;
            if (instance.lyricsCustomTextRgb == 0) instance.lyricsCustomTextRgb = 0xFFFFFF;
            instance.lyricsOffsetMs = Math.clamp(instance.lyricsOffsetMs, -5000L, 5000L);
            if (instance.lyricsColorMode == null) instance.lyricsColorMode = LyricsColorMode.THEME;
            if (instance.lyricsWorldFont == null) instance.lyricsWorldFont = LyricsWorldFont.FOLLOW_UI;
            if (instance.lyricsWorldLayout == null) instance.lyricsWorldLayout = LyricsWorldLayout.UNIFIED;
            if (instance.lyricsWorldAnim == null) instance.lyricsWorldAnim = LyricsWorldAnim.SMOOTH;
            if (!Float.isFinite(instance.lyricsWorldPrevHoldSec) || instance.lyricsWorldPrevHoldSec < 0f || instance.lyricsWorldPrevHoldSec > 10.0f) instance.lyricsWorldPrevHoldSec = 0.0f;
            if (instance.lyricsWiggleMode == null) {
                instance.lyricsWiggleMode = instance.lyricsWiggleEnabled ? LyricsWiggleMode.ALL : LyricsWiggleMode.OFF;
            }
            instance.lyricsWiggleEnabled = (instance.lyricsWiggleMode != LyricsWiggleMode.OFF);
            if (instance.lyricsWorldDistance < 2.5f || instance.lyricsWorldDistance > 16.0f) instance.lyricsWorldDistance = 6.5f;
            if (instance.lyricsWorldScale < 0.4f || instance.lyricsWorldScale > 2.5f) instance.lyricsWorldScale = 1.0f;
            if (instance.lyricsWorldSpread < 0f || instance.lyricsWorldSpread > 60f) instance.lyricsWorldSpread = 22.0f;
            if (instance.lyricsGlowColorRgb == 0) instance.lyricsGlowColorRgb = 0xA896FF;
            if (!Float.isFinite(instance.lyricsGlowStrength) || instance.lyricsGlowStrength < 0.1f || instance.lyricsGlowStrength > 2.0f) instance.lyricsGlowStrength = 0.65f;
            instance.lyricsGlowRadius = Math.clamp(instance.lyricsGlowRadius <= 0 ? 2 : instance.lyricsGlowRadius, 1, 3);
            instance.lyricsWiggleFps = Math.clamp(instance.lyricsWiggleFps <= 0 ? 8 : instance.lyricsWiggleFps, 4, 24);
            if (!Float.isFinite(instance.lyricsWiggleAmount) || instance.lyricsWiggleAmount < 0.2f || instance.lyricsWiggleAmount > 2.0f) instance.lyricsWiggleAmount = 0.8f;
            if (instance.sfxClickMode == null) instance.sfxClickMode = ClickSfxMode.MULTIPLE;
            if (instance.sfxClickMonoSound == null || instance.sfxClickMonoSound.isBlank()) instance.sfxClickMonoSound = "ui.click.1";
            if (instance.sfxClickMultiPool == null || instance.sfxClickMultiPool.isEmpty()) instance.sfxClickMultiPool = defaultClickMultiPool();
            if (instance.giftDisplayMode == null) instance.giftDisplayMode = GiftDisplayMode.COMBO_CARD;
            instance.musicPlaybackMode = MusicPlaybackMode.NEWPIPE;
            instance.autoDownloadYtDlp = false;
            if (instance.reqPermission == null) instance.reqPermission = PermissionRole.EVERYONE;
            if (instance.skipPermission == null) instance.skipPermission = PermissionRole.MODERATOR;
            if (instance.pausePermission == null) instance.pausePermission = PermissionRole.MODERATOR;
            if (instance.pausePrefix == null || instance.pausePrefix.isBlank()) instance.pausePrefix = "!pause";
            if (instance.unpausePrefix == null || instance.unpausePrefix.isBlank()) instance.unpausePrefix = "!unpause";
            if (instance.blacklistedSongs == null) instance.blacklistedSongs = new ArrayList<>();
            if (instance.blacklistedWords == null) instance.blacklistedWords = new ArrayList<>();
            if (instance.musicHistory == null) instance.musicHistory = new ArrayList<>();
            if (instance.musicPillStyle == null) instance.musicPillStyle = MusicPillStyle.FROSTED_CAPSULE;
            if (instance.lastDashboardPage == null || instance.lastDashboardPage.isBlank()) instance.lastDashboardPage = "HOME_BENTO";
            while (instance.musicHistory.size() > 18) instance.musicHistory.remove(instance.musicHistory.size() - 1);
            if (instance.playlists == null || instance.playlists.isEmpty()) instance.playlists = defaultPlaylists();
            boolean hasLiked = false;
            for (MusicPlaylist pl : instance.playlists) {
                if ("Liked Music".equalsIgnoreCase(pl.name)) hasLiked = true;
            }
            if (!hasLiked) {
                instance.playlists.add(0, new MusicPlaylist("Liked Music"));
            }
            for (MusicPlaylist pl : instance.playlists) {
                if (pl.id == null || pl.id.isBlank()) pl.id = UUID.randomUUID().toString();
                if (pl.name == null || pl.name.isBlank()) pl.name = "Playlist";
                if (pl.tracks == null) pl.tracks = new ArrayList<>();
            }
            if (instance.tiktokSignApiKey == null) instance.tiktokSignApiKey = "";
            if (instance.externalWsUrl == null) instance.externalWsUrl = "";
            if (instance.wsOverlays == null) instance.wsOverlays = new ArrayList<>();
            // Migrate legacy single externalWsUrl to multi wsOverlays once
            if (instance.wsOverlays.isEmpty() && !instance.externalWsUrl.isBlank()) {
                instance.wsOverlays.add(new WebSocketOverlayConfig(
                    "Main Alert WS",
                    instance.externalWsUrl,
                    instance.externalWsEnabled,
                    instance.externalWsAutoPauseMusic,
                    instance.externalWsPlayAudio,
                    OverlayAnimation.SPRING_POP,
                    280, 14
                ));
                instance.externalWsUrl = "";
                instance.externalWsEnabled = false;
            }
            for (int i = 0; i < instance.wsOverlays.size(); i++) {
                WebSocketOverlayConfig w = instance.wsOverlays.get(i);
                if (w.id == null || w.id.isBlank()) w.id = UUID.randomUUID().toString();
                if (w.name == null || w.name.isBlank()) w.name = "WS Overlay " + (i + 1);
                if (w.url == null) w.url = "";
                if (w.animation == null) w.animation = OverlayAnimation.SPRING_POP;
                if (w.width < 130) w.width = 230;
                if (w.height < 44) w.height = 74;
                if (w.displaySeconds < 2.0f) w.displaySeconds = 8.5f;
                if (w.accentColorRgb == 0) w.accentColorRgb = 0xFF9F0A;
                w.scale = Math.clamp(w.scale <= 0 ? 3 : w.scale, 1, 5);
            }
            if (instance.sfxSoundChat == null || instance.sfxSoundChat.isBlank()) instance.sfxSoundChat = "event.chat";
            if (instance.sfxSoundFollow == null || instance.sfxSoundFollow.isBlank()) instance.sfxSoundFollow = "event.follow";
            if (instance.sfxSoundJoin == null || instance.sfxSoundJoin.isBlank()) instance.sfxSoundJoin = "event.join";
            if (instance.sfxSoundShare == null || instance.sfxSoundShare.isBlank()) instance.sfxSoundShare = "event.share";
            if (instance.sfxSoundGift == null || instance.sfxSoundGift.isBlank()) instance.sfxSoundGift = "event.gift_combo";
            if (instance.sfxSoundMilestone == null || instance.sfxSoundMilestone.isBlank()) instance.sfxSoundMilestone = "event.milestone";
            // Validate radial audio values & sync volume
            instance.audioVolumePct = Math.clamp(instance.audioVolumePct, 0, 100);
            instance.audioBassPct = Math.clamp(instance.audioBassPct, 0, 100);
            instance.audioSubPct = Math.clamp(instance.audioSubPct, 0, 100);
            instance.audioTreblePct = Math.clamp(instance.audioTreblePct, 0, 100);
            instance.audioPitchPct = Math.clamp(instance.audioPitchPct, 0, 100);
            instance.audioSpeed = snapAudioSpeed(instance.audioSpeed);
            instance.musicVolume = instance.audioVolumePct / 100.0f;
            if (!Float.isFinite(instance.audio8dSpeed) || instance.audio8dSpeed < 0.05f || instance.audio8dSpeed > 2.0f) {
                instance.audio8dSpeed = 0.22f;
            }
            // Validate Dynamic Island (Notch) & Scene Preset fields
            instance.notchIdleWidth = Math.clamp(instance.notchIdleWidth <= 0 ? 148 : instance.notchIdleWidth, 108, 240);
            instance.notchIdleHeight = Math.clamp(instance.notchIdleHeight <= 0 ? 24 : instance.notchIdleHeight, 20, 32);
            instance.notchPeekMs = Math.clamp(instance.notchPeekMs <= 0 ? 4500 : instance.notchPeekMs, 1500, 15000);
            instance.notchScale = Math.clamp(instance.notchScale <= 0 ? 3 : instance.notchScale, 1, 5);
            instance.notchBubbleDurationMs = Math.clamp(instance.notchBubbleDurationMs <= 0 ? 900 : instance.notchBubbleDurationMs, 400, 2200);
            instance.notchBubbleSmoothness = Math.clamp(instance.notchBubbleSmoothness <= 0 ? 3 : instance.notchBubbleSmoothness, 1, 5);
            if (!Float.isFinite(instance.dashboardScale) || instance.dashboardScale < 0.72f || instance.dashboardScale > 1.25f) {
                instance.dashboardScale = 1.0f;
            }
            if (instance.activeSceneName == null || instance.activeSceneName.isBlank()) {
                instance.activeSceneName = "Live Full";
            }
            // Validate & populate percentage-based HUD widget layouts
            if (instance.widgetLayouts == null) {
                instance.widgetLayouts = defaultWidgetLayouts();
            } else {
                Map<String, WidgetLayout> defs = defaultWidgetLayouts();
                for (Map.Entry<String, WidgetLayout> e : defs.entrySet()) {
                    instance.widgetLayouts.putIfAbsent(e.getKey(), e.getValue());
                }
                for (WidgetLayout wl : instance.widgetLayouts.values()) {
                    if (wl != null) wl.sanitize();
                }
            }
            if (instance.commandRules == null || instance.commandRules.isEmpty()) {
                instance.commandRules = defaultCommandRules();
            }
            for (CommandRule r : instance.commandRules) {
                if (r.id == null || r.id.isBlank()) r.id = UUID.randomUUID().toString();
                if (r.title == null || r.title.isBlank()) r.title = r.triggerType;
                if (r.giftId == null) r.giftId = "ANY";
                if (r.giftName == null) r.giftName = "Gift";
            }
        } catch (Exception e) {
            System.err.println("[PyLive] Corrupt config, resetting to defaults: " + e.getMessage());
            instance = new PyLiveConfig();
            save();
        }
    }

    public static float notchScaleFactor(int scale) {
        return switch (Math.clamp(scale, 1, 5)) {
            case 1 -> 0.80f;
            case 2 -> 0.90f;
            case 3 -> 1.00f;
            case 4 -> 1.12f;
            case 5 -> 1.24f;
            default -> 1.00f;
        };
    }

    public static void save() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(instance));
        } catch (IOException e) {
            System.err.println("[PyLive] Failed to save config: " + e.getMessage());
        }
    }
}
