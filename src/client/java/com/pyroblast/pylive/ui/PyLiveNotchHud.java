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

import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.music.YtDlpMusicManager;
import com.pyroblast.pylive.sound.PyLiveSoundManager;
import com.pyroblast.pylive.stream.LiveSessionStats;
import com.pyroblast.pylive.stream.StreamEvent;
import com.pyroblast.pylive.stream.StreamPlatform;
import com.pyroblast.pylive.util.McUiCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
//? if >=26.2 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;*/
//?}
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * PyLive 3-State Dynamic Island (Notch) HUD:
 *  - Follows the user's selected UI Theme & Liquid-Glass rendering settings (blur, opacity, tint, pill style).
 *  - State 1 (Compact Pill): Borderless frosted capsule with circular spinning Cover Art, marquee track title,
 *      and pulsing white music note icon synced to live audio energy (or centered Live/Clock status when idle).
 *  - State 2 (Hover Quick-Stretch on any free-mouse screen: Chat, Inventory, Chest, Pause, etc.):
 *      Clean floating vector music controls (Repeat / Prev / Play-Pause / Next / Favorite) with no pill backgrounds,
 *      plus scroll-wheel Music Volume with a clean borderless themed bar.
 *  - State 3 (Click on capsule body, or Tab key): Opens the 4-Tab Drawer (Live | Music | Performance | Simulasi).
 */
public final class PyLiveNotchHud {
    private static final DateTimeFormatter CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final String MUSIC_NOTE_PNG = "/assets/pylive/textures/gui/music_note_white.png";

    private record HitButton(int x, int y, int w, int h, Runnable onClick) {
        boolean hit(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private static final UiAnim.Spring WIDTH_SPRING = new UiAnim.Spring(156f);
    private static final UiAnim.Spring HEIGHT_SPRING = new UiAnim.Spring(26f);
    private static final UiAnim.Spring RADIUS_SPRING = new UiAnim.Spring(13f);

    private static float hoverProgress = 0f;
    private static float songChangePulse = 0f;
    private static float bubbleMergePulse = 0f;
    private static volatile long bubbleStartMs = 0L;
    private static volatile boolean bubbleSoundPlayed = false;
    private static final AtomicInteger ACTIVE_SONG_SEARCHES = new AtomicInteger(0);
    private static volatile long searchStartedMs = 0L;
    private static volatile long previewSearchUntilMs = 0L;
    private static volatile boolean previewSearchPendingComplete = false;
    private static float searchRingPhase = 0f;
    private static float searchBlend = 0f;
    private static float searchConnectedPulse = 0f;
    private static float vinylAngleRad = 0f;
    private static float smoothBeatPulse = 0f;
    private static String lastTrackKey = "";
    private static long volumeOverlayUntilMs = 0L;
    private static long lastHandledClickMs = 0L;
    /** True once the CURRENT physical press was handled by any path (Fabric event / mixin / render fallback). Reset on release. */
    private static boolean pressConsumed = false;
    private static int debugClickLogs = 0;
    private static final boolean DEBUG_ALWAYS = Boolean.getBoolean("pylive.debug.notch");
    private static boolean wasLeftMouseDown = false;

    private static long lastInteractiveRenderNanos = System.nanoTime();
    private static int lastBoxX = 0, lastBoxY = 0, lastBoxW = 156, lastBoxH = 26;
    private static boolean lastHoverStripOpen = false;
    private static final List<HitButton> HOVER_BUTTONS = new ArrayList<>();

    private PyLiveNotchHud() {}

    /** Gift & Donation events are routed to Live Chat HUD & separate Gift Overlay (not Dynamic Island). */
    public static void onStreamEvent(StreamEvent ev) {
        // Intentionally kept out of Dynamic Island so Notch stays clean for status & music.
    }

    /** Triggers a subtle song-change stretch preview pulse. */
    public static void triggerTestAlert() {
        songChangePulse = 1.0f;
    }

    /** Launches a liquid-glass merging bubble from Live Chat HUD into the Dynamic Island on !pyreq. */
    public static void triggerChatRequestBubble(String requester, String query) {
        bubbleStartMs = System.currentTimeMillis();
        bubbleSoundPlayed = false;
    }

    /** Marks a song lookup as active so Dynamic Island displays its rotating dashed border & pulse. */
    public static void beginSongSearch() {
        ACTIVE_SONG_SEARCHES.incrementAndGet();
        searchStartedMs = System.currentTimeMillis();
    }

    /** Marks a song lookup complete; triggers the connect/detected pulse when all lookups finish. */
    public static void endSongSearch(boolean found) {
        int remaining = ACTIVE_SONG_SEARCHES.updateAndGet(v -> Math.max(0, v - 1));
        if (remaining == 0 && found) {
            searchConnectedPulse = 1.0f;
            PyLiveSoundManager.play(PyLiveSoundManager.UI_OPEN);
        }
    }

    /** Preview helper triggered from Dynamic Island settings: launches bubble + 2.4s searching border. */
    public static void triggerChatRequestBubblePreview() {
        long now = System.currentTimeMillis();
        bubbleStartMs = now;
        bubbleSoundPlayed = false;
        previewSearchUntilMs = now + 2400L;
        previewSearchPendingComplete = true;
    }

    public static int getLastBoxX() { return lastBoxX; }
    public static int getLastBoxY() { return lastBoxY; }
    public static int getLastBoxW() { return lastBoxW; }
    public static int getLastBoxH() { return lastBoxH; }

    public static void resetInteractiveState() {
        hoverProgress = 0f;
        lastHoverStripOpen = false;
        wasLeftMouseDown = false;
        pressConsumed = false;
        HOVER_BUTTONS.clear();
    }

    /** True for any in-game free-mouse screen where Dynamic Island can attach (excludes PyLive's own screens & TitleScreen). */
    public static boolean isEligibleScreen(Screen screen) {
        if (screen == null) return false;
        if (screen instanceof PyLiveDashboardScreen) return false;
        if (screen instanceof PyLiveTabDrawerScreen) return false;
        if (screen instanceof PyLiveLayoutEditorScreen) return false;
        if (screen instanceof TitleScreen) return false;
        return true;
    }

    /** True if Dynamic Island should display its read-only compact pill on top of this screen. */
    public static boolean isInteractiveOn(Screen screen) {
        if (!isEligibleScreen(screen)) return false;
        PyLiveConfig cfg = PyLiveConfig.get();
        return cfg.notchEnabled && cfg.masterOverlayEnabled;
    }

    /** In-game HUD render (compact pill). Hidden automatically while PyLiveTabDrawerScreen is open so morph is seamless. */
    //? if >=26.2 {
    public static void render(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh, float dt) {
    //?} else {
    /*public static void render(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh, float dt) {*/
    //?}
        if (!cfg.notchEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        Screen cur = McUiCompat.getScreen(mc);
        if (cur instanceof PyLiveTabDrawerScreen || cur instanceof PyLiveDashboardScreen || cur instanceof PyLiveLayoutEditorScreen) return;
        if (isInteractiveOn(cur)) return;
        lastHoverStripOpen = false;
        wasLeftMouseDown = false;
        pressConsumed = false;
        HOVER_BUTTONS.clear();
        renderInternal(g, font, cfg, sw, sh, dt, false, false, -1, -1);
    }

    /** Clean read-only compact pill on Chat/Inventory/other screens (full interactive mode opens cleanly via Tab keybind). */
    //? if >=26.2 {
    public static void renderOnScreen(GuiGraphicsExtractor g, Screen screen, Font font, int mouseX, int mouseY) {
    //?} else {
    /*public static void renderOnScreen(GuiGraphics g, Screen screen, Font font, int mouseX, int mouseY) {*/
    //?}
        if (!isInteractiveOn(screen)) return;
        PyLiveConfig cfg = PyLiveConfig.get();
        long nowNanos = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0.001f, (nowNanos - lastInteractiveRenderNanos) / 1_000_000_000f));
        lastInteractiveRenderNanos = nowNanos;
        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        renderInternal(g, font, cfg, sw, sh, dt, false, false, -1, -1);
    }

    /** Backwards-compatible entry (kept for any caller that still uses the 4-arg form). */
    public static boolean handleScreenClick(Screen screen, double mouseX, double mouseY, int button) {
        return handleScreenClick(screen, mouseX, mouseY, button, "legacy");
    }

    /**
     * Handles mouse click on any free-mouse screen (Chat, Inventory, Chest, etc.).
     * Every input path (Fabric event, Chat/Container mixins, render fallback) funnels into this one method.
     * Returns true when the click is consumed by the island (so the vanilla screen must NOT see it).
     */
    public static boolean handleScreenClick(Screen screen, double mouseX, double mouseY, int button, String source) {
        boolean interactive = isInteractiveOn(screen);
        boolean insideBox = mouseX >= lastBoxX - 2 && mouseX <= lastBoxX + lastBoxW + 2
            && mouseY >= lastBoxY - 2 && mouseY <= lastBoxY + lastBoxH + 2;

        if (button != 0 || !interactive || !insideBox) {
            if (insideBox || DEBUG_ALWAYS) {
                logClick(source, screen, mouseX, mouseY, button, "IGNORED btn=" + button + " interactive=" + interactive + " inside=" + insideBox);
            }
            return false;
        }

        // Same physical press already handled by another path -> just swallow it, never run the action twice.
        long nowMs = System.currentTimeMillis();
        if (pressConsumed && nowMs - lastHandledClickMs < 350L) {
            logClick(source, screen, mouseX, mouseY, button, "DUPLICATE (already handled this press)");
            return true;
        }
        pressConsumed = true;
        lastHandledClickMs = nowMs;

        // Quick music controls. Use the strip if it is open OR visibly expanding (hoverProgress), not only the 1-frame flag.
        if (lastHoverStripOpen || hoverProgress > 0.35f) {
            for (int i = HOVER_BUTTONS.size() - 1; i >= 0; i--) {
                HitButton btn = HOVER_BUTTONS.get(i);
                if (btn.hit(mouseX, mouseY)) {
                    logClick(source, screen, mouseX, mouseY, button, "BUTTON #" + i);
                    try {
                        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    } catch (Throwable ignored) {
                        // a sound problem must never block the actual control action
                    }
                    try {
                        btn.onClick().run();
                    } catch (Throwable t) {
                        System.err.println("[PyLive/Notch] button #" + i + " action failed: " + t);
                        t.printStackTrace();
                    }
                    return true;
                }
            }
            // Expanded strip: clicks on the gaps / control row must NOT open the drawer by accident.
            // Only the title area (top part of the island) opens the drawer.
            int controlsTop = lastBoxY + lastBoxH - 27;
            if (lastHoverStripOpen && mouseY >= controlsTop) {
                logClick(source, screen, mouseX, mouseY, button, "STRIP-GAP (swallowed)");
                return true;
            }
        }

        // Clicking Dynamic Island body opens the full 4-Tab Drawer (Live | Music | Performance | Simulasi)
        logClick(source, screen, mouseX, mouseY, button, "BODY -> open drawer");
        PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
        resetInteractiveState();
        pressConsumed = true; // resetInteractiveState cleared it; keep the opening press consumed
        McUiCompat.setScreen(Minecraft.getInstance(), new PyLiveTabDrawerScreen(screen));
        return true;
    }

    /** Logs the first 25 island clicks of a session (or all of them with -Dpylive.debug.notch=true) so the input path is visible in latest.log. */
    private static void logClick(String source, Screen screen, double mx, double my, int button, String result) {
        if (!DEBUG_ALWAYS && debugClickLogs >= 25) return;
        debugClickLogs++;
        System.out.println("[PyLive/Notch] click src=" + source
            + " screen=" + (screen == null ? "null" : screen.getClass().getSimpleName())
            + " at=(" + String.format(Locale.ROOT, "%.1f,%.1f", mx, my) + ")"
            + " box=(" + lastBoxX + "," + lastBoxY + "," + lastBoxW + "x" + lastBoxH + ")"
            + " strip=" + lastHoverStripOpen + " hp=" + String.format(Locale.ROOT, "%.2f", hoverProgress)
            + " buttons=" + HOVER_BUTTONS.size() + " -> " + result);
    }

    /** Scroll wheel over Dynamic Island adjusts Music Volume directly (no volume icon needed). */
    public static boolean handleScreenScroll(Screen screen, double mouseX, double mouseY, double verticalAmount) {
        if (verticalAmount == 0 || !isInteractiveOn(screen)) return false;

        boolean insideBox = mouseX >= lastBoxX - 8 && mouseX <= lastBoxX + lastBoxW + 8
            && mouseY >= lastBoxY - 4 && mouseY <= lastBoxY + lastBoxH + 12;
        if (!insideBox) return false;

        PyLiveConfig cfg = PyLiveConfig.get();
        float step = verticalAmount > 0 ? 0.01f : -0.01f;
        cfg.musicVolume = Math.clamp(Math.round((cfg.musicVolume + step) * 100f) / 100f, 0.0f, 1.0f);
        PyLiveConfig.save();
        volumeOverlayUntilMs = System.currentTimeMillis() + 1500L;
        return true;
    }

    /** Renders a live preview of the Dynamic Island inside PyLiveLayoutEditorScreen. */
    //? if >=26.2 {
    public static void renderPreview(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh) {
    //?} else {
    /*public static void renderPreview(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh) {*/
    //?}
        renderInternal(g, font, cfg, sw, sh, 1.0f / 60.0f, false, false, -1, -1);
    }

    //? if >=26.2 {
    private static void renderInternal(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg, int sw, int sh,
    //?} else {
    /*private static void renderInternal(GuiGraphics g, Font font, PyLiveConfig cfg, int sw, int sh,*/
    //?}
                                       float dt, boolean interactive, boolean hoverStretch, int mouseX, int mouseY) {
        long nowMs = System.currentTimeMillis();
        PyLiveConfig.UiTheme theme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        int accentRgb = theme.borderAccentRgb & 0x00FFFFFF;
        int accentArgb = (0xFF << 24) | accentRgb;

        YtDlpMusicManager.Track track = cfg.notchShowMusic ? YtDlpMusicManager.getCurrentTrack() : null;
        boolean hasMusic = track != null;
        boolean playing = hasMusic && !YtDlpMusicManager.isPaused();
        if (playing) {
            vinylAngleRad = (vinylAngleRad + dt * 0.72f) % ((float) (Math.PI * 2.0));
        }

        // Smooth audio-reactive heartbeat pulse for the white music note icon (besar-kecil-besar-kecil)
        float targetBeat = 0f;
        if (playing) {
            float[] bands = YtDlpMusicManager.getVisualizerBands();
            float bass = 0f;
            if (bands != null && bands.length > 0) {
                int bassCount = Math.min(4, bands.length);
                for (int i = 0; i < bassCount; i++) bass += Math.clamp(bands[i], 0f, 1f);
                bass /= bassCount;
            }
            // Smooth organic double-beat breathing curve blended gently with bass energy
            double phase = (nowMs * 0.0048) % (Math.PI * 2.0);
            float softWave = 0.5f - 0.5f * (float) Math.cos(phase);
            softWave = softWave * softWave * (3f - 2f * softWave); // smoothstep for silky turnaround
            targetBeat = Math.clamp(softWave * 0.68f + bass * 0.55f, 0f, 1f);
        }
        float beatRate = targetBeat > smoothBeatPulse ? 10.5f : 5.5f;
        smoothBeatPulse = UiAnim.expDecay(smoothBeatPulse, targetBeat, beatRate, dt);

        // Detect track change for brief smooth stretch pulse (kept compact!)
        String curKey = track != null ? safe(track.title(), "") : "";
        if (!curKey.isEmpty() && !curKey.equals(lastTrackKey)) {
            if (!lastTrackKey.isEmpty()) {
                songChangePulse = 1.0f;
            }
            lastTrackKey = curKey;
        }
        songChangePulse = UiAnim.expDecay(songChangePulse, 0.0f, 3.2f, dt);
        bubbleMergePulse = UiAnim.expDecay(bubbleMergePulse, 0.0f, 4.2f, dt);
        searchConnectedPulse = UiAnim.expDecay(searchConnectedPulse, 0.0f, 3.8f, dt);

        // Auto-clear stuck search flag after 35s safety timeout
        if (ACTIVE_SONG_SEARCHES.get() > 0 && searchStartedMs > 0L && (nowMs - searchStartedMs) > 35_000L) {
            ACTIVE_SONG_SEARCHES.set(0);
        }
        if (previewSearchPendingComplete && previewSearchUntilMs > 0L && nowMs >= previewSearchUntilMs) {
            previewSearchPendingComplete = false;
            previewSearchUntilMs = 0L;
            searchConnectedPulse = 1.0f;
            PyLiveSoundManager.play(PyLiveSoundManager.UI_OPEN);
        }
        boolean searching = ACTIVE_SONG_SEARCHES.get() > 0 || (previewSearchUntilMs > nowMs);
        searchBlend = UiAnim.expDecay(searchBlend, searching ? 1.0f : 0.0f, searching ? 9.0f : 6.5f, dt);
        if (searchBlend > 0.01f) {
            searchRingPhase = (searchRingPhase + dt * 0.85f) % 1.0f;
        }

        // Update liquid merging bubble flight from live Chat Overlay position -> Dynamic Island
        long bubbleFlightMs = Math.clamp(cfg.notchBubbleDurationMs <= 0 ? 900 : cfg.notchBubbleDurationMs, 400, 2200);
        float bubbleT = -1f;
        if (bubbleStartMs > 0L) {
            long elapsed = nowMs - bubbleStartMs;
            if (elapsed < bubbleFlightMs) {
                bubbleT = elapsed / (float) bubbleFlightMs;
                if (bubbleT >= 0.86f && !bubbleSoundPlayed) {
                    bubbleSoundPlayed = true;
                    bubbleMergePulse = 1.0f;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_OPEN);
                }
            } else {
                if (!bubbleSoundPlayed) {
                    bubbleSoundPlayed = true;
                    bubbleMergePulse = 1.0f;
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_OPEN);
                }
                bubbleStartMs = 0L;
            }
        }

        // Gentle rhythmic throb ("kedut-kedut") while searching + clean connect expansion when detected
        float searchThrob = 0f;
        if (searchBlend > 0.01f) {
            float wave = 0.5f - 0.5f * (float) Math.cos(nowMs * 0.0115);
            searchThrob = searchBlend * (wave * wave);
        }

        float nScale = PyLiveConfig.notchScaleFactor(cfg.notchScale);
        int pulseBonusW = Math.round((songChangePulse * 12f + bubbleMergePulse * 22f + searchThrob * 8f + searchConnectedPulse * 14f) * nScale);
        int pulseBonusH = Math.round((bubbleMergePulse * 4f + searchThrob * 2.6f + searchConnectedPulse * 3.5f) * nScale);
        int targetW;
        int targetH;

        if (interactive && hoverStretch) {
            targetW = Math.min(Math.round(272 * nScale), Math.max(220, sw - 28));
            targetH = Math.round(54 * nScale);
        } else if (hasMusic) {
            int baseMusicW = Math.round(Math.max(162, cfg.notchIdleWidth + 14) * nScale);
            targetW = Math.clamp(baseMusicW + pulseBonusW, 132, Math.min(280, sw - 28));
            targetH = Math.clamp(Math.round(28 * nScale) + pulseBonusH, 20, 44);
        } else {
            int baseIdleW = Math.round(cfg.notchIdleWidth * nScale);
            int baseIdleH = Math.round(cfg.notchIdleHeight * nScale);
            targetW = Math.clamp(baseIdleW + pulseBonusW, 102, Math.min(264, sw - 28));
            targetH = Math.clamp(baseIdleH + pulseBonusH, 18, 42);
        }

        // Smooth spring morph animation
        float w = WIDTH_SPRING.step(targetW, 270f, 26f, dt);
        float h = HEIGHT_SPRING.step(targetH, 270f, 26f, dt);
        PyLiveConfig.PillStyle pStyle = cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
        float maxR = pStyle == PyLiveConfig.PillStyle.SHARP_GLASS ? 5f : Math.min(h * 0.5f, 14f);
        float targetR = (interactive && hoverStretch) ? Math.min(14f, maxR) : maxR;
        float r = RADIUS_SPRING.step(targetR, 250f, 25f, dt);
        hoverProgress = UiAnim.expDecay(hoverProgress, (interactive && hoverStretch) ? 1.0f : 0.0f, 15f, dt);

        int boxW = Math.max(96, Math.round(w));
        int boxH = Math.max(18, Math.round(h));
        int boxR = Math.max(4, Math.round(r));
        int x = Math.clamp((sw - boxW) / 2 + cfg.notchOffsetX, 4, Math.max(4, sw - boxW - 4));
        int y = Math.clamp(cfg.notchOffsetY, 2, Math.max(2, sh - boxH - 4));

        lastBoxX = x;
        lastBoxY = y;
        lastBoxW = boxW;
        lastBoxH = boxH;

        // Follows user's UI Theme, blur intensity, glass opacity & pill style
        // Render gliding liquid-glass bubble arcing flexibly from live Chat Overlay rect into Dynamic Island
        if (bubbleT >= 0f && bubbleT <= 1f) {
            float ease = evalBubbleEase(bubbleT, cfg.notchBubbleSmoothness);
            int[] chatRect = cfg.getWidgetLayout("chat").toRect(sw, sh);
            float islandCx = x + boxW * 0.5f;
            float chatCx = chatRect[0] + chatRect[2] * 0.5f;
            float chatCy = chatRect[1] + Math.min(chatRect[3] * 0.35f, 34f);
            boolean fromRight = chatCx > islandCx;
            float sx = Math.clamp(fromRight ? (chatRect[0] + Math.min(26f, chatRect[2] * 0.25f)) : (chatRect[0] + Math.max(chatRect[2] - 26f, chatRect[2] * 0.75f)), 12f, sw - 12f);
            float sy = Math.clamp(chatCy, 12f, sh - 12f);
            float ex = fromRight ? (x + boxW * 0.78f) : (x + boxW * 0.22f);
            float ey = y + boxH * 0.5f;
            float arcLift = Math.min(54f, Math.abs(sy - ey) * 0.30f + 20f);
            float ctrlX = (sx + ex) * 0.5f + (fromRight ? -18f : 18f);
            float ctrlY = Math.max(8f, Math.min(sy, ey) - arcLift);
            float inv = 1f - ease;
            float bx = inv * inv * sx + 2f * inv * ease * ctrlX + ease * ease * ex;
            float by = inv * inv * sy + 2f * inv * ease * ctrlY + ease * ease * ey;
            float stretch = 1f + 0.42f * (float) Math.sin(ease * Math.PI);
            float shrinkNearMerge = ease > 0.78f ? Math.max(0.25f, 1f - (ease - 0.78f) / 0.22f) : 1f;
            int bw = Math.max(8, Math.round(16f * stretch * shrinkNearMerge * nScale));
            int bh = Math.max(8, Math.round(13f * shrinkNearMerge * nScale));
            int bAlpha = Math.clamp(Math.round(shrinkNearMerge * 225f), 0, 255);
            GlassThemeRenderer.drawGlassCard(g, Math.round(bx - bw * 0.5f), Math.round(by - bh * 0.5f), bw, bh, bh / 2, shrinkNearMerge, false);
            GlassThemeRenderer.drawRoundedRect(g, Math.round(bx - bw * 0.5f), Math.round(by - bh * 0.5f), bw, bh, bh / 2,
                ((bAlpha / 3) << 24) | accentRgb);
            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, Math.round(bx - 4f), Math.round(by - 4f),
                (bAlpha << 24) | 0xFFFFFF);
        }

        GlassThemeRenderer.drawGlassCard(g, x, y, boxW, boxH, boxR, 1.0f, false);

        // Rotating broken/dashed white line around Dynamic Island while searching a requested song
        if (searchBlend > 0.01f) {
            drawRotatingDashedPillBorder(g, x, y, boxW, boxH, boxR, searchRingPhase, searchBlend);
        }
        // Clean completion flash ring when song is detected / connected
        if (searchConnectedPulse > 0.02f) {
            drawCompletionPillRing(g, x, y, boxW, boxH, boxR, searchConnectedPulse, accentRgb);
        }

        HOVER_BUTTONS.clear();
        if (interactive && hoverProgress > 0.55f && boxH >= 38) {
            renderHoverQuickStrip(g, font, cfg, accentRgb, accentArgb, x, y, boxW, boxH, track, mouseX, mouseY);
        } else if (hasMusic) {
            renderCompactMusic(g, font, cfg, accentRgb, accentArgb, x, y, boxW, boxH, track);
        } else {
            renderIdleContent(g, font, cfg, accentArgb, x, y, boxW, boxH, nowMs);
        }

        // Clean background-less scroll-volume bar following active UI theme (auto-fades after 1.5s)
        if (nowMs < volumeOverlayUntilMs) {
            float volAlpha = Math.clamp((volumeOverlayUntilMs - nowMs) / 350f, 0f, 1f);
            int barW = Math.max(44, boxW - 42);
            int barX = x + 10;
            int barY = y + boxH + 5;
            GlassThemeRenderer.drawRoundedRect(g, barX, barY + 1, barW, 3, 1,
                GlassThemeRenderer.applyAlpha(0x40FFFFFF, volAlpha));
            int fillW = Math.round(barW * Math.clamp(cfg.musicVolume, 0f, 1f));
            if (fillW > 0) {
                GlassThemeRenderer.drawRoundedRect(g, barX, barY + 1, fillW, 3, 1,
                    GlassThemeRenderer.applyAlpha(accentArgb, volAlpha));
            }
            String pct = Math.round(cfg.musicVolume * 100f) + "%";
            PyLiveFont.draw(g, font, pct, barX + barW + 5, barY - 2,
                GlassThemeRenderer.applyAlpha(0xFFFFFFFF, volAlpha), true, true);
        }
    }

    public static float getVinylAngleRad() { return vinylAngleRad; }
    public static void stepAudioVisuals(float dt) {
        YtDlpMusicManager.Track track = YtDlpMusicManager.getCurrentTrack();
        boolean playing = track != null && !YtDlpMusicManager.isPaused();
        if (playing) {
            vinylAngleRad = (vinylAngleRad + dt * 0.72f) % ((float) (Math.PI * 2.0));
        }
        float targetBeat = 0f;
        if (playing) {
            float[] bands = YtDlpMusicManager.getVisualizerBands();
            float bass = 0f;
            if (bands != null && bands.length > 0) {
                int bassCount = Math.min(4, bands.length);
                for (int i = 0; i < bassCount; i++) bass += Math.clamp(bands[i], 0f, 1f);
                bass /= bassCount;
            }
            double phase = (System.currentTimeMillis() * 0.0048) % (Math.PI * 2.0);
            float softWave = 0.5f - 0.5f * (float) Math.cos(phase);
            softWave = softWave * softWave * (3f - 2f * softWave);
            targetBeat = Math.clamp(softWave * 0.68f + bass * 0.55f, 0f, 1f);
        }
        float beatRate = targetBeat > smoothBeatPulse ? 10.5f : 5.5f;
        smoothBeatPulse = UiAnim.expDecay(smoothBeatPulse, targetBeat, beatRate, dt);
    }

    /** Renders the user's white music note PNG pulsing smoothly with sub-pixel GPU float precision. */
    public static void renderPulsingMusicNote(float centerX, float centerY, float baseSize, float maxSize, boolean paused) {
        float size = paused
            ? Math.max(9.0f, baseSize - 1.0f)
            : (baseSize + (maxSize - baseSize) * smoothBeatPulse);
        float alpha = paused ? 0.45f : (0.82f + 0.18f * smoothBeatPulse);
        float nx = centerX - size * 0.5f;
        float ny = centerY - size * 0.5f;
        DynamicGlImageRenderer.queueClasspathPng(MUSIC_NOTE_PNG, nx, ny, size, size, 0f, alpha, false);
    }

    //? if >=26.2 {
    private static void renderCompactMusic(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg,
    //?} else {
    /*private static void renderCompactMusic(GuiGraphics g, Font font, PyLiveConfig cfg,*/
    //?}
                                           int accentRgb, int accentArgb,
                                           int x, int y, int w, int h, YtDlpMusicManager.Track track) {
        // Left: Circular Album Cover Art PNG (gentle vinyl spin while playing)
        float nScale = PyLiveConfig.notchScaleFactor(cfg.notchScale);
        int artS = Math.max(12, Math.min(Math.round(18 * nScale), h - 6));
        int artX = x + Math.max(5, Math.round(7 * nScale));
        int artY = y + (h - artS) / 2;
        if (track.thumbnailUrl() != null && !track.thumbnailUrl().isBlank()) {
            DynamicGlImageRenderer.queueUrlImage(track.thumbnailUrl(), artX, artY, artS, artS,
                artS / 2, 1.0f, true, accentRgb, vinylAngleRad);
        } else {
            GlassThemeRenderer.drawRoundedRect(g, artX, artY, artS, artS, artS / 2, (0x44 << 24) | accentRgb);
            PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, artX + (artS - 10) / 2, artY + (artS - 10) / 2, 0xFFFFFFFF);
        }

        // Right: Pulsing white music note icon (symmetric spacing with cover art on left, smooth sub-pixel scale)
        int noteSlotW = Math.max(14, Math.round(18 * nScale));
        float noteCenterX = x + w - Math.max(5f, 7f * nScale) - noteSlotW * 0.5f;
        float noteCenterY = y + h * 0.5f;
        renderPulsingMusicNote(noteCenterX, noteCenterY, 11.5f * nScale, 15.5f * nScale, YtDlpMusicManager.isPaused());

        // Center: Smooth marquee track title (perfectly centered vertically)
        int textX = artX + artS + 7;
        int maxTextW = Math.max(24, (x + w - 7 - noteSlotW - 5) - textX);
        String title = safe(track.title(), "Music");
        int tw = PyLiveFont.width(font, title, true);
        int textY = y + (h - 8) / 2;
        if (tw <= maxTextW) {
            PyLiveFont.draw(g, font, title, textX + (maxTextW - tw) / 2, textY, 0xFFF5F5FA, false, true);
        } else {
            PyLiveFont.drawMarquee(g, font, title, textX, textY, maxTextW, 0xFFF5F5FA, true, false, cfg.uiScale);
        }

        // Ultra-slim themed progress bar along bottom edge
        float prog = Math.clamp(YtDlpMusicManager.getProgress(), 0.0f, 1.0f);
        int barMax = Math.max(12, w - 28);
        int barFill = Math.round(barMax * prog);
        g.fill(x + 14, y + h - 2, x + 14 + barMax, y + h - 1, 0x24FFFFFF);
        if (barFill > 0) {
            g.fill(x + 14, y + h - 2, x + 14 + barFill, y + h - 1, (0xCC << 24) | accentRgb);
        }
    }

    //? if >=26.2 {
    private static void renderHoverQuickStrip(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg,
    //?} else {
    /*private static void renderHoverQuickStrip(GuiGraphics g, Font font, PyLiveConfig cfg,*/
    //?}
                                              int accentRgb, int accentArgb,
                                              int x, int y, int w, int h, YtDlpMusicManager.Track track,
                                              int mx, int my) {
        // Expanded Dynamic Island layout:
        // Left: Large circular spinning cover art centered vertically across full island height
        // Right: Large pulsing white music note centered vertically across full island height
        // Center: Title on top + 5 clean floating music controls right below
        float hp = Math.clamp(hoverProgress, 0f, 1f);
        int centerLeftX = x + 12;
        int centerRightX = x + w - 12;

        if (track != null) {
            float artS = 18.0f + 16.0f * hp; // smoothly grows 18px -> 34px, vertically centered
            float artX = x + 11.0f;
            float artY = y + (h - artS) * 0.5f;
            if (track.thumbnailUrl() != null && !track.thumbnailUrl().isBlank()) {
                DynamicGlImageRenderer.queueUrlImage(track.thumbnailUrl(), artX, artY, artS, artS,
                    artS * 0.5f, 1.0f, true, accentRgb, vinylAngleRad);
            } else {
                int iArtS = Math.round(artS);
                int iArtX = Math.round(artX);
                int iArtY = Math.round(artY);
                GlassThemeRenderer.drawRoundedRect(g, iArtX, iArtY, iArtS, iArtS, iArtS / 2, (0x44 << 24) | accentRgb);
                PyLiveFont.drawIcon(g, font, PyLiveFont.ICO_MEDIA, iArtX + (iArtS - 10) / 2, iArtY + (iArtS - 10) / 2, 0xFFFFFFFF);
            }

            float noteSlotW = 30.0f;
            float noteCenterX = x + w - 11.0f - noteSlotW * 0.5f;
            float noteCenterY = y + h * 0.5f;
            float noteBase = 11.5f + 8.0f * hp; // 11.5 -> 19.5
            float noteMax = 15.5f + 10.5f * hp; // 15.5 -> 26.0
            renderPulsingMusicNote(noteCenterX, noteCenterY, noteBase, noteMax, YtDlpMusicManager.isPaused());

            centerLeftX = Math.round(artX + artS + 10.0f);
            centerRightX = Math.round(x + w - 11.0f - noteSlotW - 8.0f);
            int maxTextW = Math.max(36, centerRightX - centerLeftX);
            String title = safe(track.title(), "Music");
            int tw = PyLiveFont.width(font, title, true);
            int titleY = y + 10;
            if (tw <= maxTextW) {
                PyLiveFont.draw(g, font, title, centerLeftX + (maxTextW - tw) / 2, titleY, 0xFFFFFFFF, false, true);
            } else {
                PyLiveFont.drawMarquee(g, font, title, centerLeftX, titleY, maxTextW, 0xFFFFFFFF, true, false, cfg.uiScale);
            }
        } else {
            boolean live = LiveSessionStats.isConnected();
            String hdr = live
                ? ("LIVE • " + formatCompact(LiveSessionStats.getCurrentViewers()) + " viewers")
                : "PyLive • Klik untuk buka 4-Tab";
            String clipped = PyLiveFont.clip(font, hdr, w - 28, true);
            int tw = PyLiveFont.width(font, clipped, true);
            int totalContentW = 6 + 6 + tw;
            int startHdrX = x + Math.max(8, (w - totalContentW) / 2);
            GlassThemeRenderer.drawRoundedRect(g, startHdrX, y + 11, 6, 6, 3, live ? 0xFF30D158 : accentArgb);
            PyLiveFont.draw(g, font, clipped, startHdrX + 12, y + 10, 0xFFEFEFF8, false, true);
        }

        // Bottom center row: 5 clean background-less floating vector music controls
        // [Repeat] [Prev] [Play/Pause] [Next] [Favorite]
        int btnY = y + h - 24;
        int btnH = 18;
        int btnW = 20;
        int gap = 8;
        int totalW = btnW * 5 + gap * 4;
        int centerSpan = Math.max(totalW, centerRightX - centerLeftX);
        int startX = centerLeftX + (centerSpan - totalW) / 2;

        int repMode = YtDlpMusicManager.getRepeatMode();
        boolean paused = YtDlpMusicManager.isPaused();
        boolean liked = YtDlpMusicManager.isCurrentTrackLiked();

        // 1. Repeat
        int x0 = startX;
        boolean h0 = registerIconHit(x0, btnY, btnW, btnH, mx, my, YtDlpMusicManager::toggleRepeat);
        int repCol = repMode == 1 ? 0xFFFDE047 : (repMode == 2 ? 0xFF7DD3FC : (h0 ? 0xFFFFFFFF : 0xCCCFD4E6));
        drawRepeatIcon(g, x0 + (btnW - 10) / 2, btnY + 4, repCol);
        if (repMode == 1) {
            PyLiveFont.draw(g, font, "1", x0 + btnW - 6, btnY + 9, 0xFFFDE047, false, true);
        } else if (repMode == 2) {
            PyLiveFont.draw(g, font, "∞", x0 + btnW - 7, btnY + 8, 0xFF7DD3FC, false, true);
        }

        // 2. Prev
        int x1 = startX + (btnW + gap);
        boolean h1 = registerIconHit(x1, btnY, btnW, btnH, mx, my, YtDlpMusicManager::playPrevious);
        drawPrevIcon(g, x1 + (btnW - 10) / 2, btnY + 4, h1 ? 0xFFFFFFFF : 0xDDE6E8FA);

        // 3. Play / Pause
        int x2 = startX + (btnW + gap) * 2;
        boolean h2 = registerIconHit(x2, btnY, btnW, btnH, mx, my, YtDlpMusicManager::togglePause);
        drawPlayPauseIcon(g, x2 + (btnW - 8) / 2, btnY + 4, paused, h2 ? accentArgb : 0xFFFFFFFF);

        // 4. Next
        int x3 = startX + (btnW + gap) * 3;
        boolean h3 = registerIconHit(x3, btnY, btnW, btnH, mx, my, YtDlpMusicManager::skipCurrent);
        drawNextIcon(g, x3 + (btnW - 10) / 2, btnY + 4, h3 ? 0xFFFFFFFF : 0xDDE6E8FA);

        // 5. Favorite / Heart
        int x4 = startX + (btnW + gap) * 4;
        boolean h4 = registerIconHit(x4, btnY, btnW, btnH, mx, my, YtDlpMusicManager::toggleLikeCurrentTrack);
        drawHeartIcon(g, x4 + (btnW - 9) / 2, btnY + 4, liked, liked ? 0xFFFF4D7D : (h4 ? 0xFFFFFFFF : 0xCCCFD4E6));
    }

    private static boolean registerIconHit(int x, int y, int w, int h, int mx, int my, Runnable action) {
        // 4px padding each side => adjacent buttons (pitch 28px) touch with no dead zone
        HOVER_BUTTONS.add(new HitButton(x - 4, y - 4, w + 8, h + 8, action));
        return mx >= x - 4 && mx <= x + w + 4 && my >= y - 4 && my <= y + h + 4;
    }

    //? if >=26.2 {
    public static void drawPrevIcon(GuiGraphicsExtractor g, int x, int y, int col) {
    //?} else {
    /*public static void drawPrevIcon(GuiGraphics g, int x, int y, int col) {*/
    //?}
        g.fill(x, y + 1, x + 2, y + 9, col);
        for (int i = 0; i < 5; i++) {
            g.fill(x + 3 + i, y + 5 - i, x + 4 + i, y + 5 + i, col);
        }
    }

    //? if >=26.2 {
    public static void drawNextIcon(GuiGraphicsExtractor g, int x, int y, int col) {
    //?} else {
    /*public static void drawNextIcon(GuiGraphics g, int x, int y, int col) {*/
    //?}
        for (int i = 0; i < 5; i++) {
            g.fill(x + i, y + 1 + i, x + 1 + i, y + 9 - i, col);
        }
        g.fill(x + 7, y + 1, x + 9, y + 9, col);
    }

    //? if >=26.2 {
    public static void drawPlayPauseIcon(GuiGraphicsExtractor g, int x, int y, boolean paused, int col) {
    //?} else {
    /*public static void drawPlayPauseIcon(GuiGraphics g, int x, int y, boolean paused, int col) {*/
    //?}
        if (paused) {
            for (int i = 0; i < 5; i++) {
                g.fill(x + 1 + i, y + 1 + i, x + 2 + i, y + 9 - i, col);
            }
        } else {
            g.fill(x + 1, y + 1, x + 3, y + 9, col);
            g.fill(x + 5, y + 1, x + 7, y + 9, col);
        }
    }

    //? if >=26.2 {
    public static void drawRepeatIcon(GuiGraphicsExtractor g, int x, int y, int col) {
    //?} else {
    /*public static void drawRepeatIcon(GuiGraphics g, int x, int y, int col) {*/
    //?}
        g.fill(x + 1, y + 2, x + 8, y + 3, col);
        g.fill(x + 7, y + 1, x + 9, y + 4, col);
        g.fill(x + 1, y + 2, x + 2, y + 5, col);
        g.fill(x + 2, y + 7, x + 9, y + 8, col);
        g.fill(x + 1, y + 6, x + 3, y + 9, col);
        g.fill(x + 8, y + 5, x + 9, y + 8, col);
    }

    //? if >=26.2 {
    public static void drawHeartIcon(GuiGraphicsExtractor g, int x, int y, boolean filled, int col) {
    //?} else {
    /*public static void drawHeartIcon(GuiGraphics g, int x, int y, boolean filled, int col) {*/
    //?}
        if (filled) {
            g.fill(x + 1, y,     x + 4, y + 1, col);
            g.fill(x + 5, y,     x + 8, y + 1, col);
            g.fill(x,     y + 1, x + 9, y + 4, col);
            g.fill(x + 1, y + 4, x + 8, y + 5, col);
            g.fill(x + 2, y + 5, x + 7, y + 6, col);
            g.fill(x + 3, y + 6, x + 6, y + 7, col);
            g.fill(x + 4, y + 7, x + 5, y + 8, col);
        } else {
            g.fill(x + 1, y,     x + 4, y + 1, col);
            g.fill(x + 5, y,     x + 8, y + 1, col);
            g.fill(x,     y + 1, x + 1, y + 4, col);
            g.fill(x + 8, y + 1, x + 9, y + 4, col);
            g.fill(x + 4, y + 1, x + 5, y + 2, col);
            g.fill(x + 1, y + 4, x + 2, y + 5, col);
            g.fill(x + 7, y + 4, x + 8, y + 5, col);
            g.fill(x + 2, y + 5, x + 3, y + 6, col);
            g.fill(x + 6, y + 5, x + 7, y + 6, col);
            g.fill(x + 3, y + 6, x + 4, y + 7, col);
            g.fill(x + 5, y + 6, x + 6, y + 7, col);
            g.fill(x + 4, y + 7, x + 5, y + 8, col);
        }
    }

    //? if >=26.2 {
    public static void drawStarIcon(GuiGraphicsExtractor g, int x, int y, boolean filled, int col) {
    //?} else {
    /*public static void drawStarIcon(GuiGraphics g, int x, int y, boolean filled, int col) {*/
    //?}
        if (filled) {
            g.fill(x + 4, y + 1, x + 5, y + 3, col);
            g.fill(x + 1, y + 3, x + 8, y + 5, col);
            g.fill(x + 2, y + 5, x + 7, y + 7, col);
            g.fill(x + 1, y + 7, x + 3, y + 9, col);
            g.fill(x + 6, y + 7, x + 8, y + 9, col);
        } else {
            g.fill(x + 4, y + 1, x + 5, y + 3, col);
            g.fill(x + 1, y + 3, x + 4, y + 4, col);
            g.fill(x + 5, y + 3, x + 8, y + 4, col);
            g.fill(x + 2, y + 4, x + 3, y + 6, col);
            g.fill(x + 6, y + 4, x + 7, y + 6, col);
            g.fill(x + 1, y + 6, x + 3, y + 8, col);
            g.fill(x + 6, y + 6, x + 8, y + 8, col);
            g.fill(x + 3, y + 6, x + 6, y + 7, col);
        }
    }

    //? if >=26.2 {
    private static void renderIdleContent(GuiGraphicsExtractor g, Font font, PyLiveConfig cfg,
    //?} else {
    /*private static void renderIdleContent(GuiGraphics g, Font font, PyLiveConfig cfg,*/
    //?}
                                          int accentArgb, int x, int y, int w, int h, long nowMs) {
        boolean live = LiveSessionStats.isConnected();
        float pulse = 0.65f + 0.35f * (float) Math.sin(nowMs * 0.005);
        int dotCol = live ? UiAnim.withAlpha(0xFFFF375F, pulse) : UiAnim.withAlpha(accentArgb, 0.85f);

        String text;
        if (live && cfg.notchShowStats) {
            StreamPlatform plat = LiveSessionStats.getActivePlatform();
            String tag = plat == StreamPlatform.YOUTUBE ? "YT" : "TT";
            text = tag + " LIVE  •  " + formatCompact(LiveSessionStats.getCurrentViewers())
                + "  •  " + formatCompact(LiveSessionStats.getTotalTapTaps()) + " ♥";
        } else if (cfg.notchShowClockOffline) {
            int fps = Minecraft.getInstance().getFps();
            text = "PyLive  •  " + LocalTime.now().format(CLOCK_FMT) + "  •  " + fps + " FPS";
        } else {
            text = "PyLive Ready";
        }

        int maxW = Math.max(20, w - 26);
        String clipped = PyLiveFont.clip(font, text, maxW, true);
        int textW = PyLiveFont.width(font, clipped, true);
        int dotSize = 6;
        int dotGap = 6;
        int totalW = dotSize + dotGap + textW;
        int startX = x + Math.max(8, (w - totalW) / 2);

        int dotY = y + (h - dotSize) / 2;
        GlassThemeRenderer.drawRoundedRect(g, startX, dotY, dotSize, dotSize, 3, dotCol);
        PyLiveFont.draw(g, font, clipped, startX + dotSize + dotGap, y + (h - 8) / 2, 0xFFEFEFF6, false, true);
    }

    private static float evalBubbleEase(float t, int smoothness) {
        t = Math.clamp(t, 0f, 1f);
        return switch (Math.clamp(smoothness, 1, 5)) {
            case 1 -> 1f - (float) Math.pow(1f - t, 2.2); // Snappy
            case 2 -> 1f - (float) Math.pow(1f - t, 3.0); // Smooth
            case 3 -> { // Silky (blended ease-in-out cubic)
                float inOut = t < 0.5f ? (4f * t * t * t) : (1f - (float) Math.pow(-2f * t + 2f, 3.0) * 0.5f);
                float out = 1f - (float) Math.pow(1f - t, 3.0);
                yield inOut * 0.7f + out * 0.3f;
            }
            case 4 -> t < 0.5f ? (8f * t * t * t * t) : (1f - (float) Math.pow(-2f * t + 2f, 4.0) * 0.5f); // Fluid
            case 5 -> t * t * t * (t * (t * 6f - 15f) + 10f); // Ultra Silk (smootherstep)
            default -> 1f - (float) Math.pow(1f - t, 3.0);
        };
    }

    /** Samples a point at arc distance s along a rounded-rectangle perimeter (clockwise from top-left). */
    private static void sampleRoundedRectPerimeter(float x, float y, float w, float h, float r, float s, float[] outXY) {
        float cr = Math.max(1f, Math.min(r, Math.min(w * 0.5f, h * 0.5f)));
        float topLen = Math.max(0f, w - 2f * cr);
        float sideLen = Math.max(0f, h - 2f * cr);
        float arcLen = (float) (Math.PI * 0.5 * cr);
        float perim = 2f * (topLen + sideLen) + 4f * arcLen;
        if (perim <= 0.001f) { outXY[0] = x; outXY[1] = y; return; }
        float d = ((s % perim) + perim) % perim;

        // 1. Top edge (left -> right)
        if (d <= topLen) { outXY[0] = x + cr + d; outXY[1] = y; return; }
        d -= topLen;
        // 2. Top-right arc (-PI/2 -> 0)
        if (d <= arcLen) {
            float a = -((float) Math.PI * 0.5f) + (d / arcLen) * ((float) Math.PI * 0.5f);
            outXY[0] = x + w - cr + (float) Math.cos(a) * cr;
            outXY[1] = y + cr + (float) Math.sin(a) * cr;
            return;
        }
        d -= arcLen;
        // 3. Right edge (top -> bottom)
        if (d <= sideLen) { outXY[0] = x + w; outXY[1] = y + cr + d; return; }
        d -= sideLen;
        // 4. Bottom-right arc (0 -> PI/2)
        if (d <= arcLen) {
            float a = (d / arcLen) * ((float) Math.PI * 0.5f);
            outXY[0] = x + w - cr + (float) Math.cos(a) * cr;
            outXY[1] = y + h - cr + (float) Math.sin(a) * cr;
            return;
        }
        d -= arcLen;
        // 5. Bottom edge (right -> left)
        if (d <= topLen) { outXY[0] = x + w - cr - d; outXY[1] = y + h; return; }
        d -= topLen;
        // 6. Bottom-left arc (PI/2 -> PI)
        if (d <= arcLen) {
            float a = ((float) Math.PI * 0.5f) + (d / arcLen) * ((float) Math.PI * 0.5f);
            outXY[0] = x + cr + (float) Math.cos(a) * cr;
            outXY[1] = y + h - cr + (float) Math.sin(a) * cr;
            return;
        }
        d -= arcLen;
        // 7. Left edge (bottom -> top)
        if (d <= sideLen) { outXY[0] = x; outXY[1] = y + h - cr - d; return; }
        d -= sideLen;
        // 8. Top-left arc (PI -> 3PI/2)
        float a = (float) Math.PI + Math.min(1f, d / Math.max(0.001f, arcLen)) * ((float) Math.PI * 0.5f);
        outXY[0] = x + cr + (float) Math.cos(a) * cr;
        outXY[1] = y + cr + (float) Math.sin(a) * cr;
    }

    /** Draws 2 opposing broken/dashed white comet lines orbiting smoothly around the Dynamic Island pill. */
    //? if >=26.2 {
    private static void drawRotatingDashedPillBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, float phase, float alpha) {
    //?} else {
    /*private static void drawRotatingDashedPillBorder(GuiGraphics g, int x, int y, int w, int h, int r, float phase, float alpha) {*/
    //?}
        float cr = Math.max(1f, Math.min(r, Math.min(w * 0.5f, h * 0.5f)));
        float perim = 2f * (Math.max(0f, w - 2f * cr) + Math.max(0f, h - 2f * cr)) + 2f * (float) Math.PI * cr;
        if (perim < 16f) return;

        float[] pt = new float[2];
        int dashes = 2;
        float dashFrac = 0.28f; // silky smooth orbiting loading arcs hugging the pill contour
        float dashLen = perim * dashFrac;
        int steps = Math.max(48, Math.round(dashLen * 1.45f));

        for (int seg = 0; seg < dashes; seg++) {
            float baseS = ((phase + seg * (1.0f / dashes)) % 1.0f) * perim;
            for (int i = 0; i <= steps; i++) {
                float u = i / (float) steps; // 0 = soft tail, 1 = smooth leading tip
                float s = baseS + u * dashLen;
                sampleRoundedRectPerimeter(x, y, w - 1, h - 1, cr, s, pt);
                // Silky asymmetrical bell curve: long gentle tail -> bright soft head -> feathered tip
                float headTaper = u > 0.82f ? (1f - (u - 0.82f) / 0.18f) : 1f;
                float smoothFade = (float) Math.pow(u, 1.6) * (0.25f + 0.75f * headTaper);
                float strength = smoothFade * alpha;
                int aHalo = Math.clamp(Math.round(strength * 58f), 0, 255);
                int aCore = Math.clamp(Math.round(strength * 195f), 0, 255);
                if (aCore < 6) continue;
                int px = Math.round(pt[0]);
                int py = Math.round(pt[1]);
                if (aHalo >= 4) {
                    g.fill(px - 1, py - 1, px + 2, py + 2, (aHalo << 24) | 0xFFFFFF);
                }
                g.fill(px, py, px + 1, py + 1, (aCore << 24) | 0xFFFFFF);
            }
        }
    }

    /** Brief smooth completion glow ring when a requested song is found/connected. */
    //? if >=26.2 {
    private static void drawCompletionPillRing(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, float pulse, int accentRgb) {
    //?} else {
    /*private static void drawCompletionPillRing(GuiGraphics g, int x, int y, int w, int h, int r, float pulse, int accentRgb) {*/
    //?}
        int a = Math.clamp(Math.round(pulse * 190f), 0, 255);
        if (a < 8) return;
        GlassThemeRenderer.drawRoundedBorder(g, x, y, w, h, r, (a << 24) | 0xFFFFFF);
        int a2 = Math.clamp(Math.round(pulse * 95f), 0, 255);
        if (a2 >= 8) {
            GlassThemeRenderer.drawRoundedBorder(g, x - 1, y - 1, w + 2, h + 2, Math.min(r + 1, (h + 2) / 2), (a2 << 24) | (accentRgb & 0xFFFFFF));
        }
    }

    private static String safe(String s, String fallback) {
        return (s == null || s.isBlank()) ? fallback : s.trim();
    }

    private static String formatCompact(long n) {
        if (n >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", n / 1_000_000.0);
        if (n >= 1_000L) return String.format(Locale.ROOT, "%.1fK", n / 1_000.0);
        return Long.toString(Math.max(0L, n));
    }
}
