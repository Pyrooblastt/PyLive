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
import net.minecraft.client.gui.Font;
//? if >=26.2 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;*/
//?}

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * High-Performance 60 FPS Liquid-Glass Renderer for MC 26.3:
 * - Fast horizontal span chords (zero 1x1 pixel corner loops)
 * - Supports UiTheme (color palette) & PillStyle (shape/framing) across UI & Overlays
 * - Smooth animated hover/press interpolation for interactive GUI controls
 */
public final class GlassThemeRenderer {
    private record PendingGlass(int x, int y, int w, int h, int radius, float alphaMul, boolean darker) {}
    private static final List<PendingGlass> QUEUED = new ArrayList<>(16);

    private GlassThemeRenderer() {}

    public static void flushQueuedGlass() {
        if (QUEUED.isEmpty()) return;
        try {
            if (GlassBackdropRenderer.isAvailable() && GlassBackdropRenderer.beginFrame()) {
                try {
                    for (PendingGlass p : QUEUED) {
                        GlassBackdropRenderer.drawGlassPanelBatched(
                            p.x(), p.y(), p.w(), p.h(), p.radius(), p.alphaMul(), p.darker()
                        );
                    }
                } finally {
                    GlassBackdropRenderer.endFrame();
                }
            }
        } finally {
            QUEUED.clear();
        }
    }

    public static int pillRadiusFor(int h) {
        PyLiveConfig.PillStyle style = PyLiveConfig.get().pillStyle;
        int maxR = style != null ? style.maxRadius : 10;
        return Math.min(h / 2, maxR);
    }

    //? if >=26.2 {
    public static void drawGlassCard(GuiGraphicsExtractor g, int x, int y, int w, int h, float alphaMul) {
    //?} else {
    /*public static void drawGlassCard(GuiGraphics g, int x, int y, int w, int h, float alphaMul) {*/
    //?}
        drawGlassCard(g, x, y, w, h, 10, alphaMul, false);
    }

    //? if >=26.2 {
    public static void drawGlassCard(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, float alphaMul, boolean darker) {
    //?} else {
    /*public static void drawGlassCard(GuiGraphics g, int x, int y, int w, int h, int radius, float alphaMul, boolean darker) {*/
    //?}
        if (w <= 0 || h <= 0 || alphaMul <= 0.01f) return;
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveConfig.UiTheme theme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.PillStyle pStyle = cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
        boolean glassDesktop = false;
        int effRadius = pStyle == PyLiveConfig.PillStyle.SHARP_GLASS
            ? Math.min(radius, 5)
            : (glassDesktop ? Math.min(Math.min(w, h) / 2, Math.max(radius, 14)) : radius);

        if (glassDesktop) {
            // Soft outer drop shadow
            drawRoundedRect(g, x + 1, y + 3, w, h, effRadius, applyAlpha(0x2E000000, alphaMul));
        }

        if (GlassBackdropRenderer.isAvailable()) {
            QUEUED.add(new PendingGlass(x, y, w, h, effRadius, alphaMul, darker));
            if (glassDesktop) {
                int darkFill = applyAlpha(darker ? 0x460B0B14 : 0x360B0B14, alphaMul);
                int brightBorder = applyAlpha(0x52FFFFFF, alphaMul);
                drawRoundedRect(g, x, y, w, h, effRadius, darkFill);
                drawRoundedBorder(g, x, y, w, h, effRadius, brightBorder);
                if (w > effRadius * 2 + 4) {
                    g.fill(x + effRadius, y + 1, x + w - effRadius, y + 2, applyAlpha(0x48FFFFFF, alphaMul));
                }
                return;
            }
            int tintRgb = cfg.masterGlassColorRgb & 0x00FFFFFF;
            int tintOverlay = applyAlpha(((darker ? 0x22 : 0x14) << 24) | tintRgb, alphaMul);
            drawRoundedRect(g, x, y, w, h, effRadius, tintOverlay);
            return;
        }

        if (glassDesktop) {
            int fill = applyAlpha(darker ? 0x580B0B14 : 0x460B0B14, alphaMul);
            int borderCol = applyAlpha(0x56FFFFFF, alphaMul);
            drawRoundedRect(g, x, y, w, h, effRadius, fill);
            drawRoundedBorder(g, x, y, w, h, effRadius, borderCol);
            if (w > effRadius * 2 + 4) {
                g.fill(x + effRadius, y + 1, x + w - effRadius, y + 2, applyAlpha(0x4CFFFFFF, alphaMul));
            }
            return;
        }
        int fill = cfg.getGlassFillArgb(darker ? alphaMul * 1.45f : alphaMul * 1.20f);
        drawRoundedRect(g, x, y, w, h, effRadius, fill);
    }

    //? if >=26.2 {
    public static void drawInnerSurface(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int fillArgb, int borderArgb) {
    //?} else {
    /*public static void drawInnerSurface(GuiGraphics g, int x, int y, int w, int h, int radius, int fillArgb, int borderArgb) {*/
    //?}
        drawRoundedRect(g, x, y, w, h, radius, fillArgb);
        if ((borderArgb >>> 24) > 0) {
            drawRoundedBorder(g, x, y, w, h, radius, borderArgb);
        }
    }

    //? if >=26.2 {
    public static void drawSidebarItem(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, boolean hovered, boolean active) {
    //?} else {
    /*public static void drawSidebarItem(GuiGraphics g, Font font, int x, int y, int w, int h, String label, boolean hovered, boolean active) {*/
    //?}
        drawSidebarItem(g, font, x, y, w, h, label, hovered ? 1f : 0f, active);
    }

    //? if >=26.2 {
    public static void drawSidebarItem(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, float hoverProgress, boolean active) {
    //?} else {
    /*public static void drawSidebarItem(GuiGraphics g, Font font, int x, int y, int w, int h, String label, float hoverProgress, boolean active) {*/
    //?}
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveConfig.UiTheme theme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.PillStyle pStyle = cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
        int radius = Math.min(9, pStyle.maxRadius);
        float hp = Math.clamp(hoverProgress, 0f, 1f);

        if (active) {
            int fill = (0x3A << 24) | (theme.accentRgb & 0xFFFFFF);
            drawRoundedRect(g, x, y, w, h, radius, fill);
        } else if (hp > 0.02f) {
            int fill = applyAlpha(0x1EFFFFFF, hp);
            drawRoundedRect(g, x, y, w, h, radius, fill);
        }

        int textCol = active ? 0xFFFFFFFF : lerpArgb(0xFFB8B8C6, 0xFFF5F5FF, hp);
        int textShift = active ? 0 : Math.round(hp * 2f * cfg.guiAnimation.hoverScale);
        PyLiveFont.draw(g, font, PyLiveFont.clip(font, label, w - 16 - textShift, active),
            x + 10 + textShift, y + (h - 8) / 2, textCol, active, active);
    }

    public static void drawGlassPillButton(
        //? if >=26.2 {
        GuiGraphicsExtractor g, Font font,
        //?} else {
        /*GuiGraphics g, Font font,*/
        //?}
        int x, int y, int w, int h,
        String label, boolean hovered, boolean accented, boolean active
    ) {
        drawGlassPillButton(g, font, x, y, w, h, label, hovered ? 1f : 0f, 0f, accented, active);
    }

    public static void drawGlassPillButton(
        //? if >=26.2 {
        GuiGraphicsExtractor g, Font font,
        //?} else {
        /*GuiGraphics g, Font font,*/
        //?}
        int x, int y, int w, int h,
        String label, float hoverProgress, float pressProgress, boolean accented, boolean active
    ) {
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveConfig.UiTheme theme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.PillStyle pStyle = cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
        PyLiveConfig.GuiAnimationLevel animLvl = cfg.guiAnimation != null ? cfg.guiAnimation : PyLiveConfig.GuiAnimationLevel.BALANCED;

        float hp = Math.clamp(hoverProgress, 0f, 1f);
        float pp = Math.clamp(pressProgress, 0f, 1f);
        int liftY = animLvl == PyLiveConfig.GuiAnimationLevel.LIGHT ? 0
            : (Math.round(pp * 1.4f) - Math.round(hp * (animLvl == PyLiveConfig.GuiAnimationLevel.ULTRA ? 1.5f : 0.8f)));
        int dy = y + liftY;
        int radius = pillRadiusFor(h);

        int baseFill, hoverFill, baseBorder, hoverBorder;
        if (accented) {
            int pRgb = theme.primaryRgb & 0xFFFFFF;
            baseFill = ((pStyle.neonOutline ? 0x34 : 0x4E) << 24) | pRgb;
            hoverFill = ((pStyle.neonOutline ? 0x52 : 0x6C) << 24) | pRgb;
            baseBorder = ((pStyle.neonOutline ? 0xB8 : 0x8E) << 24) | pRgb;
            hoverBorder = (0xDA << 24) | pRgb;
        } else if (active) {
            int aRgb = theme.accentRgb & 0xFFFFFF;
            int bRgb = theme.borderAccentRgb & 0xFFFFFF;
            baseFill = ((pStyle.neonOutline ? 0x32 : 0x4E) << 24) | aRgb;
            hoverFill = ((pStyle.neonOutline ? 0x4E : 0x68) << 24) | aRgb;
            baseBorder = ((pStyle.neonOutline ? 0xB4 : 0x8C) << 24) | bRgb;
            hoverBorder = (0xD4 << 24) | bRgb;
        } else {
            int bRgb = theme.borderAccentRgb & 0xFFFFFF;
            baseFill = pStyle.neonOutline ? 0x1EFFFFFF : 0x2CFFFFFF;
            hoverFill = pStyle.neonOutline ? 0x36FFFFFF : 0x44FFFFFF;
            baseBorder = pStyle.neonOutline ? ((0x68 << 24) | bRgb) : 0x4EFFFFFF;
            hoverBorder = ((pStyle.neonOutline ? 0xA8 : 0x84) << 24) | bRgb;
        }

        int fill = lerpArgb(baseFill, hoverFill, hp);
        int border = lerpArgb(baseBorder, hoverBorder, hp);

        // Clean borderless frosted-glass pill body (no harsh white outline)
        int visualY = dy;
        int visualH = h;
        int visualR = pillRadiusFor(visualH);
        boolean isToggleOn = label != null && label.endsWith(": ON");
        boolean isToggleOff = label != null && label.endsWith(": OFF");
        boolean isToggle = (isToggleOn || isToggleOff) && w >= 88 && h >= 18;

        int cleanFill = isToggle
            ? lerpArgb(0x28101420, 0x3C1A2034, hp)
            : fill;
        drawRoundedRect(g, x, visualY, w, visualH, visualR, cleanFill);

        if (isToggle) {
            String titlePart = isToggleOn
                ? label.substring(0, label.length() - 4).trim()
                : label.substring(0, label.length() - 5).trim();

            // Sleek borderless animated macOS/iOS toggle switch
            int swW = 24;
            int swH = 12;
            int swX = x + w - swW - 8;
            int swY = visualY + (visualH - swH) / 2;
            float anim = UiAnim.smooth("sw:" + titlePart + ":" + x, isToggleOn ? 1.0f : 0.0f, 18.0f, 1.0f / 60.0f);
            int trackCol = UiAnim.lerpArgb(0x52222634, 0x8A34C759, anim);
            drawRoundedRect(g, swX, swY, swW, swH, 6, trackCol);

            int thumbSize = 8;
            int minThumbX = swX + 2;
            int maxThumbX = swX + swW - thumbSize - 2;
            int thumbX = Math.round(minThumbX + (maxThumbX - minThumbX) * anim);
            int thumbY = swY + 2;
            drawRoundedRect(g, thumbX, thumbY, thumbSize, thumbSize, 4, 0xF0FFFFFF);

            // Auto-marquee scrolling text if label is longer than available width
            int availW = Math.max(24, w - swW - 22);
            int textW = PyLiveFont.width(font, titlePart, true);
            int textY = visualY + (visualH - 8) / 2;
            if (textW > availW) {
                PyLiveFont.drawMarquee(g, font, titlePart, x + 10, textY, availW, 0xFFF2F4FF, true, false, cfg.uiScale);
            } else {
                PyLiveFont.draw(g, font, titlePart, x + 10, textY, 0xFFF2F4FF, false, true);
            }
        } else {
            int availW = Math.max(16, w - 10);
            int tw = PyLiveFont.width(font, label, true);
            int textY = visualY + (visualH - 8) / 2;
            if (tw > availW && w >= 72) {
                PyLiveFont.drawMarquee(g, font, label, x + 5, textY, availW, 0xFFFFFFFF, true, false, cfg.uiScale);
            } else {
                String clipped = PyLiveFont.clip(font, label, availW, true);
                int cw = PyLiveFont.width(font, clipped, true);
                PyLiveFont.draw(g, font, clipped, x + (w - cw) / 2, textY, 0xFFFFFFFF, false, true);
            }
        }
    }

    //? if >=26.2 {
    public static void drawDangerButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, boolean hovered) {
    //?} else {
    /*public static void drawDangerButton(GuiGraphics g, Font font, int x, int y, int w, int h, String label, boolean hovered) {*/
    //?}
        drawDangerButton(g, font, x, y, w, h, label, hovered ? 1f : 0f, 0f);
    }

    //? if >=26.2 {
    public static void drawDangerButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, float hoverProgress, float pressProgress) {
    //?} else {
    /*public static void drawDangerButton(GuiGraphics g, Font font, int x, int y, int w, int h, String label, float hoverProgress, float pressProgress) {*/
    //?}
        // Toggle switches in OFF state must still render as clean animated iOS switches (never red danger boxes!)
        if (label != null && (label.endsWith(": ON") || label.endsWith(": OFF")) && w >= 88 && h >= 18) {
            drawGlassPillButton(g, font, x, y, w, h, label, hoverProgress, pressProgress, false, false);
            return;
        }
        float hp = Math.clamp(hoverProgress, 0f, 1f);
        float pp = Math.clamp(pressProgress, 0f, 1f);
        int dy = y + Math.round(pp * 1.2f);
        int visualY = dy;
        int visualH = h;
        int visualR = pillRadiusFor(visualH);
        int fill = lerpArgb(0x46FF3B30, 0x6EFF453A, hp);
        drawRoundedRect(g, x, visualY, w, visualH, visualR, fill);
        String clipped = PyLiveFont.clip(font, label, w - 8, true);
        int tw = PyLiveFont.width(font, clipped, true);
        PyLiveFont.draw(g, font, clipped, x + (w - tw) / 2, visualY + (visualH - 8) / 2, 0xFFFFEFEF, false, true);
    }

    //? if >=26.2 {
    public static void drawGlassInputBox(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean focused) {
    //?} else {
    /*public static void drawGlassInputBox(GuiGraphics g, int x, int y, int w, int h, boolean focused) {*/
    //?}
        PyLiveConfig cfg = PyLiveConfig.get();
        PyLiveConfig.UiTheme theme = cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        PyLiveConfig.PillStyle pStyle = cfg.pillStyle != null ? cfg.pillStyle : PyLiveConfig.PillStyle.SOFT_PILL;
        int r = Math.min(8, pStyle.maxRadius);
        int fill = focused ? 0x44101422 : 0x26101422;
        drawRoundedRect(g, x, y, w, h, r, fill);
        if (focused) {
            drawRoundedRect(g, x, y, w, h, r, (0x1A << 24) | (theme.borderAccentRgb & 0xFFFFFF));
        }
    }

    /**
     * Ultra-fast 16-band real-time FFT audio visualizer (1 fill per bar = max 16 draws total, 60 FPS).
     */
    //? if >=26.2 {
    public static void drawAudioVisualizer(GuiGraphicsExtractor g, int x, int y, int w, int h, float[] bands, float alphaMul) {
    //?} else {
    /*public static void drawAudioVisualizer(GuiGraphics g, int x, int y, int w, int h, float[] bands, float alphaMul) {*/
    //?}
        if (bands == null || bands.length == 0 || w <= 8 || h <= 6) return;
        PyLiveConfig.UiTheme theme = PyLiveConfig.get().uiTheme != null
            ? PyLiveConfig.get().uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        int srcCount = bands.length;
        int gap = 2;
        int minBar = 2;
        int count = Math.max(4, Math.min(srcCount, (w + gap) / (minBar + gap)));
        int barW = Math.max(minBar, (w - (count - 1) * gap) / count);
        int totalW = count * barW + (count - 1) * gap;
        int startX = x + (w - totalW) / 2;

        int r1 = (theme.accentRgb >> 16) & 0xFF;
        int g1 = (theme.accentRgb >> 8) & 0xFF;
        int b1 = theme.accentRgb & 0xFF;
        int r2 = (theme.borderAccentRgb >> 16) & 0xFF;
        int g2 = (theme.borderAccentRgb >> 8) & 0xFF;
        int b2 = theme.borderAccentRgb & 0xFF;

        for (int i = 0; i < count; i++) {
            int from = i * srcCount / count;
            int to = Math.max(from + 1, (i + 1) * srcCount / count);
            float peak = 0f;
            for (int k = from; k < Math.min(to, srcCount); k++) peak = Math.max(peak, bands[k]);
            float lvl = Math.clamp(peak, 0.06f, 1.0f);
            int bh = Math.max(3, Math.round(h * lvl));
            int bx = startX + i * (barW + gap);
            int by = y + h - bh;

            float t = i / (float) Math.max(1, count - 1);
            int r = Math.round(r1 * (1f - t) + r2 * t);
            int gr = Math.round(g1 * (1f - t) + g2 * t);
            int b = Math.round(b1 * (1f - t) + b2 * t);
            int a = Math.clamp(Math.round((0.62f + 0.35f * lvl) * alphaMul * 255f), 0, 255);
            int col = (a << 24) | (r << 16) | (gr << 8) | b;
            g.fill(bx, by, bx + barW, by + bh, col);
        }
    }


    /**
     * Caelestia-inspired circular radial FFT audio visualizer surrounding album cover art.
     * Renders 60 dense, evenly-spaced bars around a smooth circular base with linear FFT interpolation.
     */
    private static final float[] RADIAL_SMOOTH = new float[36];
    private static long lastRadialNanos = 0L;

    public static void drawRadialAudioVisualizer(
        //? if >=26.2 {
        GuiGraphicsExtractor g, int cx, int cy, int innerR, int maxBarLen, float[] bands, float alphaMul
        //?} else {
        /*GuiGraphics g, int cx, int cy, int innerR, int maxBarLen, float[] bands, float alphaMul*/
        //?}
    ) {
        if (alphaMul <= 0.02f) return;
        PyLiveConfig.UiTheme theme = PyLiveConfig.get().uiTheme != null
            ? PyLiveConfig.get().uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER;
        int r1 = (theme.accentRgb >> 16) & 0xFF;
        int g1 = (theme.accentRgb >> 8) & 0xFF;
        int b1 = theme.accentRgb & 0xFF;
        int r2 = (theme.borderAccentRgb >> 16) & 0xFF;
        int g2 = (theme.borderAccentRgb >> 8) & 0xFF;
        int b2 = theme.borderAccentRgb & 0xFF;

        long now = System.nanoTime();
        float dt = lastRadialNanos == 0L ? 0.016f : Math.min(0.05f, Math.max(0.001f, (now - lastRadialNanos) / 1_000_000_000f));
        lastRadialNanos = now;

        int barCount = RADIAL_SMOOTH.length;
        int srcCount = (bands != null && bands.length > 0) ? bands.length : 16;
        double phaseShift = (System.currentTimeMillis() % 22000L) / 22000.0 * (Math.PI * 2.0);

        float energySum = 0f;
        for (int b = 0; b < srcCount; b++) {
            energySum += (bands != null && b < bands.length) ? bands[b] : 0f;
        }
        float avgEnergy = energySum / Math.max(1, srcCount);
        boolean active = avgEnergy > 0.02f;

        float[] target = new float[barCount];
        for (int i = 0; i < barCount; i++) {
            double theta = i * (2.0 * Math.PI / barCount);
            double folded = Math.abs(Math.sin(theta * 2.0 + phaseShift));
            float fIdx = (float) (folded * (srcCount - 1));
            int b0 = Math.min(srcCount - 1, (int) Math.floor(fIdx));
            int b1i = Math.min(srcCount - 1, b0 + 1);
            float frac = fIdx - b0;
            float v0 = (bands != null && b0 < bands.length) ? bands[b0] : 0f;
            float v1 = (bands != null && b1i < bands.length) ? bands[b1i] : 0f;
            float val = v0 + (v1 - v0) * frac;
            target[i] = active ? Math.clamp((float) Math.pow(val, 1.25), 0.0f, 1.0f) : 0.0f;
        }

        // Gentle circular + temporal smoothing so rays glide silky-smooth without jagged flicker
        float followUp = 1f - (float) Math.exp(-18.0f * dt);
        float followDown = 1f - (float) Math.exp(-9.5f * dt);
        for (int i = 0; i < barCount; i++) {
            float p1 = target[(i - 1 + barCount) % barCount];
            float c = target[i];
            float n1 = target[(i + 1) % barCount];
            float spatial = p1 * 0.24f + c * 0.52f + n1 * 0.24f;
            float k = spatial > RADIAL_SMOOTH[i] ? followUp : followDown;
            RADIAL_SMOOTH[i] += (spatial - RADIAL_SMOOTH[i]) * k;
        }

        // Delicate thin circular baseline ring
        int ringSteps = 72;
        int ringAlpha = Math.clamp(Math.round((0.18f + 0.16f * avgEnergy) * alphaMul * 255f), 0, 255);
        int ringCol = (ringAlpha << 24) | (r2 << 16) | (g2 << 8) | b2;
        for (int i = 0; i < ringSteps; i++) {
            double a = i * (2.0 * Math.PI / ringSteps);
            int rx = cx + (int) Math.round(Math.cos(a) * (innerR - 1));
            int ry = cy + (int) Math.round(Math.sin(a) * (innerR - 1));
            g.fill(rx, ry, rx + 1, ry + 1, ringCol);
        }

        // 36 crisp, spaced 1px tapered rays (zero chunky 2x2 pixel blobs)
        for (int i = 0; i < barCount; i++) {
            float lvl = RADIAL_SMOOTH[i];
            double angle = (i * (2.0 * Math.PI / barCount)) - (Math.PI / 2.0);
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);

            float fLen = lvl < 0.04f ? 1.0f : (1.5f + maxBarLen * 0.88f * lvl);
            float t = (float) (0.5 + 0.5 * Math.sin(angle + phaseShift));
            int rr = Math.round(r1 * (1f - t) + r2 * t);
            int gg = Math.round(g1 * (1f - t) + g2 * t);
            int bb = Math.round(b1 * (1f - t) + b2 * t);

            int steps = Math.max(1, (int) Math.ceil(fLen * 1.6f));
            for (int s = 0; s <= steps; s++) {
                float u = steps == 0 ? 0f : (s / (float) steps);
                double dist = innerR + u * fLen;
                int px = cx + (int) Math.round(cos * dist);
                int py = cy + (int) Math.round(sin * dist);
                float tipFade = 1.0f - 0.68f * (u * u);
                int aa = Math.clamp(Math.round((0.36f + 0.48f * lvl) * tipFade * alphaMul * 255f), 0, 255);
                if (aa <= 6) continue;
                g.fill(px, py, px + 1, py + 1, (aa << 24) | (rr << 16) | (gg << 8) | bb);
            }
        }
    }

    // ---- Ultra-fast span-based rounded shapes (ZERO 1x1 pixel loops -> 60 FPS) ------------
    private static final Map<Integer, int[]> INSET_CACHE = new HashMap<>();

    private static synchronized int[] insetsFor(int r) {
        int[] arr = INSET_CACHE.get(r);
        if (arr == null) {
            arr = new int[r];
            float rf = r;
            for (int dy = 0; dy < r; dy++) {
                float yCenter = rf - (dy + 0.5f);
                float chord = (float) Math.sqrt(Math.max(0f, rf * rf - yCenter * yCenter));
                arr[dy] = Math.max(0, Math.round(rf - chord));
            }
            INSET_CACHE.put(r, arr);
        }
        return arr;
    }

    //? if >=26.2 {
    public static void drawRoundedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int argb) {
    //?} else {
    /*public static void drawRoundedRect(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {*/
    //?}
        if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        if (r <= 1) {
            g.fill(x, y, x + w, y + h, argb);
            return;
        }
        int[] insets = insetsFor(r);
        g.fill(x, y + r, x + w, y + h - r, argb);
        for (int dy = 0; dy < r; dy++) {
            int dx = insets[dy];
            int lx = x + dx;
            int rx = x + w - dx;
            if (rx > lx) {
                g.fill(lx, y + dy, rx, y + dy + 1, argb);
                g.fill(lx, y + h - 1 - dy, rx, y + h - dy, argb);
            }
        }
    }

    /** Fast docked panel fill: flat on attached screen edge (0=TOP, 1=BOTTOM, 2=LEFT, 3=RIGHT), rounded on inner corners. */
    //? if >=26.2 {
    public static void drawDockedRect(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int edge, int argb) {
    //?} else {
    /*public static void drawDockedRect(GuiGraphics g, int x, int y, int w, int h, int radius, int edge, int argb) {*/
    //?}
        if (w <= 0 || h <= 0 || (argb >>> 24) == 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        if (r <= 1) {
            g.fill(x, y, x + w, y + h, argb);
            return;
        }
        int[] insets = insetsFor(r);
        boolean roundTL = (edge != 0 && edge != 2);
        boolean roundTR = (edge != 0 && edge != 3);
        boolean roundBL = (edge != 1 && edge != 2);
        boolean roundBR = (edge != 1 && edge != 3);
        g.fill(x, y + r, x + w, y + h - r, argb);
        for (int dy = 0; dy < r; dy++) {
            int dx = insets[dy];
            int tlx = roundTL ? (x + dx) : x;
            int trx = roundTR ? (x + w - dx) : (x + w);
            if (trx > tlx) g.fill(tlx, y + dy, trx, y + dy + 1, argb);
            int blx = roundBL ? (x + dx) : x;
            int brx = roundBR ? (x + w - dx) : (x + w);
            if (brx > blx) g.fill(blx, y + h - 1 - dy, brx, y + h - dy, argb);
        }
    }

    /** Fast docked panel border: skips the attached screen edge so the panel merges seamlessly with the screen border. */
    //? if >=26.2 {
    public static void drawDockedBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int edge, int argb) {
    //?} else {
    /*public static void drawDockedBorder(GuiGraphics g, int x, int y, int w, int h, int radius, int edge, int argb) {*/
    //?}
        if (w <= 2 || h <= 2 || (argb >>> 24) == 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        boolean roundTL = (edge != 0 && edge != 2);
        boolean roundTR = (edge != 0 && edge != 3);
        boolean roundBL = (edge != 1 && edge != 2);
        boolean roundBR = (edge != 1 && edge != 3);
        if (edge != 0) g.fill(x + (roundTL ? r : 0), y, x + w - (roundTR ? r : 0), y + 1, argb);
        if (edge != 1) g.fill(x + (roundBL ? r : 0), y + h - 1, x + w - (roundBR ? r : 0), y + h, argb);
        if (edge != 2) g.fill(x, y + (roundTL ? r : 0), x + 1, y + h - (roundBL ? r : 0), argb);
        if (edge != 3) g.fill(x + w - 1, y + (roundTR ? r : 0), x + w, y + h - (roundBR ? r : 0), argb);
        if (r <= 1) return;
        int[] insets = insetsFor(r);
        for (int dy = 0; dy < r; dy++) {
            int dx = insets[dy];
            int nextDx = (dy + 1 < r) ? insets[dy + 1] : 0;
            int span = Math.max(1, dx - nextDx);
            int lx = x + dx - span + 1;
            int rx = x + w - dx - 1;
            int yt = y + dy;
            int yb = y + h - 1 - dy;
            if (roundTL) g.fill(lx, yt, lx + span, yt + 1, argb);
            if (roundTR) g.fill(rx, yt, rx + span, yt + 1, argb);
            if (roundBL) g.fill(lx, yb, lx + span, yb + 1, argb);
            if (roundBR) g.fill(rx, yb, rx + span, yb + 1, argb);
        }
    }

    //? if >=26.2 {
    public static void drawRoundedBorder(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int argb) {
    //?} else {
    /*public static void drawRoundedBorder(GuiGraphics g, int x, int y, int w, int h, int radius, int argb) {*/
    //?}
        if (w <= 2 || h <= 2 || (argb >>> 24) == 0) return;
        int r = Math.max(0, Math.min(radius, Math.min(w, h) / 2));
        g.fill(x, y + r, x + 1, y + h - r, argb);
        g.fill(x + w - 1, y + r, x + w, y + h - r, argb);
        g.fill(x + r, y, x + w - r, y + 1, argb);
        g.fill(x + r, y + h - 1, x + w - r, y + h, argb);
        if (r <= 1) return;

        int[] insets = insetsFor(r);
        for (int dy = 0; dy < r; dy++) {
            int dx = insets[dy];
            int nextDx = (dy + 1 < r) ? insets[dy + 1] : 0;
            int span = Math.max(1, dx - nextDx);
            int lx = x + dx - span + 1;
            int rx = x + w - dx - 1;
            int yt = y + dy;
            int yb = y + h - 1 - dy;
            g.fill(lx, yt, lx + span, yt + 1, argb);
            g.fill(rx, yt, rx + span, yt + 1, argb);
            g.fill(lx, yb, lx + span, yb + 1, argb);
            g.fill(rx, yb, rx + span, yb + 1, argb);
        }
    }

    //? if >=26.2 {
    public static void drawAccentBar(GuiGraphicsExtractor g, int x, int y, int h, int accentArgb, float alphaMul) {
    //?} else {
    /*public static void drawAccentBar(GuiGraphics g, int x, int y, int h, int accentArgb, float alphaMul) {*/
    //?}
        g.fill(x, y, x + 2, y + h, applyAlpha(accentArgb, alphaMul));
    }

    public static float easeOutBack(float t) {
        float clamped = Math.clamp(t, 0f, 1f);
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        float tm1 = clamped - 1f;
        return 1f + c3 * tm1 * tm1 * tm1 + c1 * tm1 * tm1;
    }

    public static float easeOutCubic(float t) {
        float inv = 1f - Math.clamp(t, 0f, 1f);
        return 1f - inv * inv * inv;
    }

    public static int lerpArgb(int c1, int c2, float t) {
        float cl = Math.clamp(t, 0f, 1f);
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a2 = (c2 >>> 24) & 0xFF, r2 = (c2 >>> 16) & 0xFF, g2 = (c2 >>> 8) & 0xFF, b2 = c2 & 0xFF;
        int a = Math.round(a1 + (a2 - a1) * cl);
        int r = Math.round(r1 + (r2 - r1) * cl);
        int g = Math.round(g1 + (g2 - g1) * cl);
        int b = Math.round(b1 + (b2 - b1) * cl);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static int applyAlpha(int argb, float alphaMul) {
        int a = (argb >>> 24) & 0xFF;
        int newA = Math.clamp(Math.round(a * alphaMul), 0, 255);
        return (newA << 24) | (argb & 0x00FFFFFF);
    }

    private static final float[] SMOOTH_WAVE = {0.26f, 0.54f, 0.86f, 0.48f, 0.72f, 0.30f};
    private static long lastWaveNanos = System.nanoTime();

    /**
     * 6-bar centered symmetric white pill waveform with silky attack/release smoothing
     * inspired by PyLive's smooth audio visualizer (liquid-smooth glide without jitter).
     */
    //? if >=26.2 {
    public static void drawPillWaveform(GuiGraphicsExtractor g, int x, int y, int w, int h, float[] bands, float alpha) {
    //?} else {
    /*public static void drawPillWaveform(GuiGraphics g, int x, int y, int w, int h, float[] bands, float alpha) {*/
    //?}
        if (w <= 0 || h <= 0 || alpha <= 0.02f) return;
        final int barCount = 6;
        final float[] baseProfile = {0.30f, 0.64f, 1.00f, 0.56f, 0.82f, 0.36f};
        int gap = Math.max(1, w >= 22 ? 2 : 1);
        int barW = Math.max(2, (w - gap * (barCount - 1)) / barCount);
        int totalW = barW * barCount + gap * (barCount - 1);
        int startX = x + Math.max(0, (w - totalW) / 2);
        int centerY = y + h / 2;
        int col = applyAlpha(0xF5FFFFFF, alpha);

        long nowNanos = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0.001f, (nowNanos - lastWaveNanos) / 1_000_000_000f));
        lastWaveNanos = nowNanos;
        double t = nowNanos * 1e-9;

        for (int i = 0; i < barCount; i++) {
            float target;
            if (bands != null && bands.length > 0) {
                int idx = Math.min(bands.length - 1, (i * bands.length) / barCount);
                float raw = Math.clamp(bands[idx], 0.0f, 1.0f);
                float breath = 0.24f + 0.18f * (float) Math.sin(t * 3.4 + i * 0.95);
                target = Math.clamp(baseProfile[i] * (0.26f + 0.74f * Math.max(raw, breath)), 0.18f, 1.0f);
            } else {
                // Idle / paused gentle resting profile
                target = Math.clamp(baseProfile[i] * 0.38f, 0.16f, 0.52f);
            }
            float rate = target > SMOOTH_WAVE[i] ? 13.5f : 6.8f;
            SMOOTH_WAVE[i] = UiAnim.expDecay(SMOOTH_WAVE[i], target, rate, dt);

            int bh = Math.max(barW + 1, Math.round(h * SMOOTH_WAVE[i]));
            int bx = startX + i * (barW + gap);
            int by = centerY - bh / 2;
            drawRoundedRect(g, bx, by, barW, bh, Math.max(1, barW / 2), col);
        }
    }
}
