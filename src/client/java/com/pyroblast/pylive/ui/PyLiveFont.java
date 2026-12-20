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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Multi-font native TTF (10 base FreeType faces: 5 families x Regular/Bold) with GPU-scaled
 * 5-level True Scale (1..5) + Monoline Icons + Bitmap Emoji for MC 1.21.11 / 26.2 / 26.3.
 * Cuts startup FreeType font loading by 83% (60 -> 10 TTF faces) while keeping identical visuals.
 */
public final class PyLiveFont {
    public static final String ICO_DASHBOARD = "\uE001";
    public static final String ICO_MEDIA     = "\uE002";
    public static final String ICO_PERF      = "\uE003";
    public static final String ICO_PLAY      = "\uE004";
    public static final String ICO_PAUSE     = "\uE005";
    public static final String ICO_SKIP      = "\uE006";
    public static final String ICO_VOL_HIGH  = "\uE007";
    public static final String ICO_VOL_MUTE  = "\uE008";
    public static final String ICO_SLIDERS   = "\uE009";
    public static final String ICO_GEAR      = "\uE00A";
    public static final String ICO_SHIELD    = "\uE00B";
    public static final String ICO_LIVE      = "\uE00C";
    public static final String ICO_BELL      = "\uE00D";
    public static final String ICO_BOLT      = "\uE00E";
    public static final String ICO_STAR      = "\uE00F";
    public static final String ICO_GIFT      = "\uE010";
    public static final String ICO_HEART     = "\uE011";
    public static final String ICO_USER      = "\uE012";
    public static final String ICO_CHAT      = "\uE013";
    public static final String ICO_LINK      = "\uE014";
    public static final String ICO_QUEUE     = "\uE015";
    public static final String ICO_SEARCH    = "\uE016";
    public static final String ICO_REFRESH   = "\uE017";
    public static final String ICO_SHARE     = "\uE018";
    public static final String ICO_EYE       = "\uE019";
    public static final String ICO_WIFI      = "\uE01A";
    public static final String ICO_CURVED_SHARE = "\uE01B";
    public static final String ICO_MEGAPHONE = "\uE01C";
    public static final String ICO_REPEAT    = "\uE01D";

    public static final int MAX_SCALE = 5;
    /** Fixed base scale for HUD overlays (1:1 native base TTF size, zero matrix scaling overhead). */
    public static final int HUD_BASE_SCALE = 3;

    /** Relative GPU scale multipliers for scale levels 1..5 normalized to base s3 (1.0f). */
    private static final float[] SCALE_FACTORS = { 0.70f, 0.84f, 1.00f, 1.18f, 1.36f };

    private static final Map<PyLiveConfig.FontFamily, Style> REGULAR_STYLES = new EnumMap<>(PyLiveConfig.FontFamily.class);
    private static final Map<PyLiveConfig.FontFamily, Style> BOLD_STYLES = new EnumMap<>(PyLiveConfig.FontFamily.class);
    private static final Style ICON_STYLE_LIGHT = Style.EMPTY.withFont(
        new FontDescription.Resource(Identifier.fromNamespaceAndPath("pylive", "icons_light"))
    );
    private static final Style ICON_STYLE_DARK = Style.EMPTY.withFont(
        new FontDescription.Resource(Identifier.fromNamespaceAndPath("pylive", "icons_dark"))
    );
    private static final Style EMOJI_STYLE = Style.EMPTY.withFont(
        new FontDescription.Resource(Identifier.fromNamespaceAndPath("pylive", "emoji"))
    ).withColor(0xFFFFFF);

    static {
        for (PyLiveConfig.FontFamily fam : PyLiveConfig.FontFamily.values()) {
            REGULAR_STYLES.put(fam, Style.EMPTY.withFont(new FontDescription.Resource(
                Identifier.fromNamespaceAndPath("pylive", fam.regularId)
            )));
            BOLD_STYLES.put(fam, Style.EMPTY.withFont(new FontDescription.Resource(
                Identifier.fromNamespaceAndPath("pylive", fam.boldId)
            )));
        }
    }

    private PyLiveFont() {}

    /** Returns the GPU scale multiplier for scale level 1..5 (level 3 = 1.0f). */
    public static float scaleFactor(int scaleLevel) {
        return SCALE_FACTORS[Math.clamp(scaleLevel, 1, MAX_SCALE) - 1];
    }

    /** Base font style (scale is applied via GPU matrix in drawScaled/drawComponentScaled). */
    public static Style styleScaled(boolean bold, int scaleLevel) {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!cfg.customFontEnabled) {
            return bold ? Style.EMPTY.withBold(true) : Style.EMPTY;
        }
        PyLiveConfig.FontFamily fam = cfg.fontFamily != null ? cfg.fontFamily : PyLiveConfig.FontFamily.POPPINS;
        return bold ? BOLD_STYLES.get(fam) : REGULAR_STYLES.get(fam);
    }

    public static Style style(boolean bold) {
        return styleScaled(bold, PyLiveConfig.get().uiScale);
    }

    public static Style styleForWorldLyric(PyLiveConfig.LyricsWorldFont wf, boolean bold, int scaleLevel) {
        if (wf == null || wf == PyLiveConfig.LyricsWorldFont.FOLLOW_UI) {
            return styleScaled(bold, scaleLevel);
        }
        if (wf == PyLiveConfig.LyricsWorldFont.MINECRAFT) {
            return bold ? Style.EMPTY.withBold(true) : Style.EMPTY;
        }
        PyLiveConfig.FontFamily fam = switch (wf) {
            case POPPINS -> PyLiveConfig.FontFamily.POPPINS;
            case INTER -> PyLiveConfig.FontFamily.INTER;
            case BARLOW -> PyLiveConfig.FontFamily.BARLOW_CONDENSED;
            case OSWALD -> PyLiveConfig.FontFamily.OSWALD;
            case ROBOTO -> PyLiveConfig.FontFamily.ROBOTO_CONDENSED;
            default -> PyLiveConfig.FontFamily.POPPINS;
        };
        return bold ? BOLD_STYLES.get(fam) : REGULAR_STYLES.get(fam);
    }

    public static MutableComponent componentForWorldLyric(String text, PyLiveConfig.LyricsWorldFont wf, boolean bold, int scaleLevel) {
        Style van = bold ? Style.EMPTY.withBold(true) : Style.EMPTY;
        if (wf == PyLiveConfig.LyricsWorldFont.MINECRAFT) {
            return buildWithFallback(text, van, van);
        }
        if (wf == null || wf == PyLiveConfig.LyricsWorldFont.FOLLOW_UI) {
            return buildWithFallback(text, styleScaled(bold, scaleLevel), van);
        }
        return buildWithFallback(text, styleForWorldLyric(wf, bold, scaleLevel), van);
    }

    public static int widthForWorldLyric(Font font, String text, PyLiveConfig.LyricsWorldFont wf, boolean bold, int scaleLevel) {
        if (text == null || text.isEmpty()) return 0;
        return font.width(componentForWorldLyric(text, wf, bold, scaleLevel));
    }

    private static boolean isPyLiveIconGlyph(int cp) {
        return cp >= 0xE000 && cp <= 0xE0FF;
    }

    private static boolean isSupportedCustomGlyph(int cp) {
        return (cp >= 0x0020 && cp <= 0x024F)
            || (cp >= 0x2000 && cp <= 0x206F)
            || (cp >= 0x20A0 && cp <= 0x20CF);
    }

    private static boolean isEmojiGlyph(int cp) {
        return (cp >= 0x1F000 && cp <= 0x1FAFF)
            || (cp >= 0x2600 && cp <= 0x27BF)
            || (cp >= 0x2300 && cp <= 0x23FF)
            || (cp >= 0x2B00 && cp <= 0x2BFF)
            || (cp >= 0x2190 && cp <= 0x21FF)
            || (cp >= 0x25A0 && cp <= 0x25FF)
            || cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049
            || cp == 0x2122 || cp == 0x2139 || cp == 0x24C2 || cp == 0x3030
            || cp == 0x303D || cp == 0x3297 || cp == 0x3299;
    }

    private static boolean isInvisibleEmojiModifier(int cp) {
        return cp == 0xFE0F || cp == 0xFE0E || cp == 0x200D || cp == 0x20E3
            || (cp >= 0x1F3FB && cp <= 0x1F3FF);
    }

    private static Style activeIconStyle() {
        return PyLiveConfig.get().iconTheme == PyLiveConfig.IconTheme.DARK ? ICON_STYLE_DARK : ICON_STYLE_LIGHT;
    }

    private static MutableComponent buildWithFallback(String text, Style customStyle, Style vanillaStyle) {
        if (text == null || text.isEmpty()) return Component.empty();
        boolean customOn = PyLiveConfig.get().customFontEnabled;
        boolean needsSplit = false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (isPyLiveIconGlyph(cp) || isEmojiGlyph(cp) || isInvisibleEmojiModifier(cp) || (customOn && !isSupportedCustomGlyph(cp))) {
                needsSplit = true;
                break;
            }
            i += Character.charCount(cp);
        }
        if (!needsSplit) {
            return Component.literal(text).withStyle(customStyle);
        }
        Style iconStyle = activeIconStyle();
        if (PyLiveConfig.get().iconTheme == PyLiveConfig.IconTheme.DARK) {
            iconStyle = iconStyle.withColor(0xFFFFFF);
        }
        MutableComponent out = Component.empty();
        StringBuilder run = new StringBuilder();
        int curKind = -1; // 0=custom, 1=vanilla, 2=icon, 3=emoji
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int cc = Character.charCount(cp);
            if (isInvisibleEmojiModifier(cp)) {
                i += cc;
                continue;
            }
            int kind;
            if (isPyLiveIconGlyph(cp)) kind = 2;
            else if (isEmojiGlyph(cp)) kind = 3;
            else if (customOn && isSupportedCustomGlyph(cp)) kind = 0;
            else kind = 1;

            if (run.length() > 0 && kind != curKind) {
                Style st = switch (curKind) {
                    case 2 -> iconStyle;
                    case 3 -> EMOJI_STYLE;
                    case 0 -> customStyle;
                    default -> vanillaStyle;
                };
                out.append(Component.literal(run.toString()).withStyle(st));
                run.setLength(0);
            }
            curKind = kind;
            run.append(text, i, i + cc);
            i += cc;
        }
        if (run.length() > 0) {
            Style st = switch (curKind) {
                case 2 -> iconStyle;
                case 3 -> EMOJI_STYLE;
                case 0 -> customStyle;
                default -> vanillaStyle;
            };
            out.append(Component.literal(run.toString()).withStyle(st));
        }
        return out;
    }

    public static MutableComponent component(String text, boolean bold) {
        return componentScaled(text, bold, PyLiveConfig.get().uiScale);
    }

    public static MutableComponent componentScaled(String text, boolean bold, int scaleLevel) {
        Style van = bold ? Style.EMPTY.withBold(true) : Style.EMPTY;
        return buildWithFallback(text, styleScaled(bold, scaleLevel), van);
    }

    public static MutableComponent colored(String text, int rgbColor, boolean bold) {
        return coloredScaled(text, rgbColor, bold, PyLiveConfig.get().uiScale);
    }

    public static MutableComponent coloredScaled(String text, int rgbColor, boolean bold, int scaleLevel) {
        int rgb = rgbColor & 0xFFFFFF;
        Style van = (bold ? Style.EMPTY.withBold(true) : Style.EMPTY).withColor(rgb);
        return buildWithFallback(text, styleScaled(bold, scaleLevel).withColor(rgb), van);
    }

    //? if >=26.2 {
    public static void drawIcon(GuiGraphicsExtractor g, Font font, String iconGlyph, int x, int y, int argb) {
    //?} else {
    /*public static void drawIcon(GuiGraphics g, Font font, String iconGlyph, int x, int y, int argb) {*/
    //?}
        if (iconGlyph == null || iconGlyph.isEmpty()) return;
        //? if >=26.2 {
        boolean darkIcons = PyLiveConfig.get().iconTheme == PyLiveConfig.IconTheme.DARK;
        Style icoStyle = darkIcons ? ICON_STYLE_DARK : ICON_STYLE_LIGHT;
        int effCol = darkIcons ? ((argb & 0xFF000000) | 0x00FFFFFF) : argb;
        g.text(font, Component.literal(iconGlyph).withStyle(icoStyle), x, y, effCol, false);
        //?} else {
        /*boolean darkIcons = PyLiveConfig.get().iconTheme == PyLiveConfig.IconTheme.DARK;
        Style icoStyle = darkIcons ? ICON_STYLE_DARK : ICON_STYLE_LIGHT;
        int effCol = darkIcons ? ((argb & 0xFF000000) | 0x00FFFFFF) : argb;
        g.drawString(font, Component.literal(iconGlyph).withStyle(icoStyle), x, y, effCol, false);*/
        //?}
    }

    /** Draws a monoline icon tinted to an exact ARGB color regardless of global light/dark icon setting. */
    //? if >=26.2 {
    public static void drawIconTinted(GuiGraphicsExtractor g, Font font, String iconGlyph, int x, int y, int argb) {
    //?} else {
    /*public static void drawIconTinted(GuiGraphics g, Font font, String iconGlyph, int x, int y, int argb) {*/
    //?}
        if (iconGlyph == null || iconGlyph.isEmpty()) return;
        //? if >=26.2 {
        g.text(font, Component.literal(iconGlyph).withStyle(ICON_STYLE_LIGHT), x, y, argb, false);
        //?} else {
        /*g.drawString(font, Component.literal(iconGlyph).withStyle(ICON_STYLE_LIGHT), x, y, argb, false);*/
        //?}
    }

    //? if >=26.2 {
    public static void draw(GuiGraphicsExtractor g, Font font, String text, int x, int y, int argb, boolean shadow) {
    //?} else {
    /*public static void draw(GuiGraphics g, Font font, String text, int x, int y, int argb, boolean shadow) {*/
    //?}
        draw(g, font, text, x, y, argb, shadow, false);
    }

    //? if >=26.2 {
    public static void draw(GuiGraphicsExtractor g, Font font, String text, int x, int y, int argb, boolean shadow, boolean bold) {
    //?} else {
    /*public static void draw(GuiGraphics g, Font font, String text, int x, int y, int argb, boolean shadow, boolean bold) {*/
    //?}
        if (text == null || text.isEmpty()) return;
        drawScaled(g, font, text, x, y, argb, shadow, bold, PyLiveConfig.get().uiScale);
    }

    /** Draw text at an explicit scale level (1..5), independent of Dashboard uiScale. */
    //? if >=26.2 {
    public static void drawScaled(GuiGraphicsExtractor g, Font font, String text, int x, int y, int argb, boolean shadow, boolean bold, int scaleLevel) {
    //?} else {
    /*public static void drawScaled(GuiGraphics g, Font font, String text, int x, int y, int argb, boolean shadow, boolean bold, int scaleLevel) {*/
    //?}
        if (text == null || text.isEmpty()) return;
        drawComponentScaled(g, font, componentScaled(text, bold, scaleLevel), x, y, argb, shadow, scaleLevel);
    }

    //? if >=26.2 {
    public static void drawComponent(GuiGraphicsExtractor g, Font font, Component comp, int x, int y, int argb, boolean shadow) {
    //?} else {
    /*public static void drawComponent(GuiGraphics g, Font font, Component comp, int x, int y, int argb, boolean shadow) {*/
    //?}
        drawComponentScaled(g, font, comp, x, y, argb, shadow, PyLiveConfig.get().uiScale);
    }

    /** Draw a pre-styled Component at an explicit scale level (1..5) using GPU matrix scaling. */
    //? if >=26.2 {
    public static void drawComponentScaled(GuiGraphicsExtractor g, Font font, Component comp, int x, int y, int argb, boolean shadow, int scaleLevel) {
    //?} else {
    /*public static void drawComponentScaled(GuiGraphics g, Font font, Component comp, int x, int y, int argb, boolean shadow, int scaleLevel) {*/
    //?}
        if (comp == null) return;
        int clamped = Math.clamp(scaleLevel, 1, MAX_SCALE);
        if (!PyLiveConfig.get().customFontEnabled || clamped == HUD_BASE_SCALE) {
            //? if >=26.2 {
            g.text(font, comp, x, y, argb, shadow);
            //?} else {
            /*g.drawString(font, comp, x, y, argb, shadow);*/
            //?}
            return;
        }
        float s = scaleFactor(clamped);
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(s, s);
        //? if >=26.2 {
        g.text(font, comp, 0, 0, argb, shadow);
        //?} else {
        /*g.drawString(font, comp, 0, 0, argb, shadow);*/
        //?}
        g.pose().popMatrix();
    }

    public static int width(Font font, String text, boolean bold) {
        if (text == null || text.isEmpty()) return 0;
        return widthScaled(font, text, bold, PyLiveConfig.get().uiScale);
    }

    public static int width(Font font, String text) {
        return width(font, text, false);
    }

    public static int widthScaled(Font font, String text, boolean bold, int scaleLevel) {
        if (text == null || text.isEmpty()) return 0;
        int baseW = font.width(componentScaled(text, bold, scaleLevel));
        int clamped = Math.clamp(scaleLevel, 1, MAX_SCALE);
        if (!PyLiveConfig.get().customFontEnabled || clamped == HUD_BASE_SCALE) {
            return baseW;
        }
        return Math.round(baseW * scaleFactor(clamped));
    }

    public static int lineHeight() {
        return lineHeightScaled(PyLiveConfig.get().uiScale);
    }

    public static int lineHeightScaled(int scaleLevel) {
        return switch (Math.clamp(scaleLevel, 1, MAX_SCALE)) {
            case 1 -> 8;
            case 2 -> 9;
            case 3 -> 10;
            case 4 -> 12;
            case 5 -> 14;
            default -> 10;
        };
    }

    /** Maps a resized HUD tile's width/height proportionally to a font scale level (1..5). */
    public static int scaleForTileSize(int w, int h, int baseW, int baseH) {
        float ratioW = baseW > 0 ? (float) w / baseW : 1f;
        float ratioH = baseH > 0 ? (float) h / baseH : 1f;
        float r = Math.min(ratioW, ratioH);
        if (r < 0.72f) return 1;
        if (r < 0.90f) return 2;
        if (r < 1.15f) return 3;
        if (r < 1.42f) return 4;
        return 5;
    }

    public static String clip(Font font, String text, int maxWidth, boolean bold) {
        return clipScaled(font, text, maxWidth, bold, PyLiveConfig.get().uiScale);
    }

    public static String clip(Font font, String text, int maxWidth) {
        return clipScaled(font, text, maxWidth, false, PyLiveConfig.get().uiScale);
    }

    /** Ensures a UTF-16 cut index never splits a supplementary-plane emoji surrogate pair. */
    private static int safeCutIndex(String s, int idx) {
        if (idx <= 0) return 0;
        if (idx >= s.length()) return s.length();
        if (Character.isLowSurrogate(s.charAt(idx))) {
            return idx - 1;
        }
        return idx;
    }

    public static String clipScaled(Font font, String text, int maxWidth, boolean bold, int scaleLevel) {
        if (text == null || text.isEmpty() || maxWidth <= 4) return "";
        if (widthScaled(font, text, bold, scaleLevel) <= maxWidth) return text;
        String ellipsis = "...";
        int ellW = widthScaled(font, ellipsis, bold, scaleLevel);
        int target = Math.max(0, maxWidth - ellW);
        int end = text.length();
        while (end > 0 && widthScaled(font, text.substring(0, end), bold, scaleLevel) > target) {
            end = safeCutIndex(text, end - 1);
        }
        end = safeCutIndex(text, end);
        return end > 0 ? text.substring(0, end) + ellipsis : "";
    }

    /**
     * Cleans control characters and invisible emoji joiners/modifiers while preserving
     * all Unicode emojis (rendered via pylive:emoji bitmap sheets) and international scripts.
     */
    public static String sanitizeForFont(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(text.length());
        int i = 0;
        int n = text.length();
        boolean lastWasPlaceholder = false;
        while (i < n) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            i += charCount;

            if (cp == '\n' || cp == '\r' || cp == '\t') {
                sb.append(' ');
                lastWasPlaceholder = false;
                continue;
            }
            // Strip zero-width joiners, variation selectors, keycap combiner, skin-tone modifiers & tag chars
            if (cp == 0x200D || cp == 0x20E3 || cp == 0xFE0E || cp == 0xFE0F
                || (cp >= 0x1F3FB && cp <= 0x1F3FF)
                || (cp >= 0xE0000 && cp <= 0xE01EF)) {
                continue;
            }
            // Drop ASCII / C1 control characters
            if (cp < 0x20 || (cp >= 0x7F && cp <= 0x9F)) {
                continue;
            }
            // Keep PyLive private icons, all standard BMP scripts/symbols, and full Unicode emoji planes
            boolean supported = (cp >= 0x20 && cp <= 0xD7FF)
                || (cp >= 0xE001 && cp <= 0xE020)
                || (cp >= 0xF900 && cp <= 0xFFFD)
                || (cp >= 0x1F000 && cp <= 0x1FAFF);
            if (supported) {
                sb.appendCodePoint(cp);
                lastWasPlaceholder = false;
            } else {
                if (!lastWasPlaceholder) {
                    sb.append("[?]");
                    lastWasPlaceholder = true;
                }
            }
        }
        return sb.toString();
    }

    /**
     * Wraps arbitrary text into lines fitting maxWidth at an explicit scaleLevel.
     * Guarantees hard-wrap for spaceless usernames/words without ever clipping mid-word or mid-emoji.
     */
    public static List<String> wrapLinesHard(Font font, String text, int maxWidth, boolean bold, int scaleLevel) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        int safeW = Math.max(24, maxWidth);
        String remaining = text.trim();
        while (!remaining.isEmpty()) {
            if (widthScaled(font, remaining, bold, scaleLevel) <= safeW) {
                out.add(remaining);
                break;
            }
            int lo = 1, hi = remaining.length(), fit = 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int check = safeCutIndex(remaining, mid);
                if (check <= 0) check = Character.charCount(remaining.codePointAt(0));
                if (widthScaled(font, remaining.substring(0, check), bold, scaleLevel) <= safeW) {
                    fit = check;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            int breakAt = remaining.lastIndexOf(' ', fit);
            if (breakAt > 0 && breakAt >= fit / 2) {
                out.add(remaining.substring(0, breakAt).trim());
                remaining = remaining.substring(breakAt + 1).trim();
            } else {
                // Hard-wrap long spaceless token (e.g. long username, URL, or emoji spam)
                int cut = safeCutIndex(remaining, fit);
                if (cut <= 0) cut = Character.charCount(remaining.codePointAt(0));
                out.add(remaining.substring(0, cut));
                remaining = remaining.substring(cut).trim();
            }
        }
        return out;
    }

    public static List<String> wrapText(Font font, String text, int maxWidth, int firstLineReservedPx, int maxLines) {
        return wrapTextScaled(font, text, maxWidth, firstLineReservedPx, maxLines, PyLiveConfig.get().uiScale);
    }

    public static List<String> wrapTextScaled(Font font, String text, int maxWidth, int firstLineReservedPx, int maxLines, int scaleLevel) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isEmpty() || maxLines <= 0) return lines;

        String remaining = text.trim();
        int lineIdx = 0;
        while (!remaining.isEmpty() && lineIdx < maxLines) {
            int avail = (lineIdx == 0) ? Math.max(16, maxWidth - firstLineReservedPx) : Math.max(16, maxWidth);
            if (widthScaled(font, remaining, false, scaleLevel) <= avail) {
                lines.add(remaining);
                remaining = "";
                break;
            }
            if (lineIdx == maxLines - 1) {
                lines.add(clipScaled(font, remaining, avail, false, scaleLevel));
                remaining = "";
                break;
            }
            int fit = remaining.length();
            while (fit > 1 && widthScaled(font, remaining.substring(0, fit), false, scaleLevel) > avail) {
                fit = safeCutIndex(remaining, fit - 1);
            }
            fit = safeCutIndex(remaining, fit);
            if (fit <= 0) fit = Character.charCount(remaining.codePointAt(0));
            int breakAt = remaining.lastIndexOf(' ', fit);
            if (breakAt > 0) {
                lines.add(remaining.substring(0, breakAt).trim());
                remaining = remaining.substring(breakAt + 1).trim();
            } else {
                lines.add(remaining.substring(0, fit));
                remaining = remaining.substring(fit).trim();
            }
            lineIdx++;
        }
        return lines;
    }

    /**
     * Draws text with smooth marquee scrolling and soft left/right edge alpha fade when text exceeds maxWidth.
     * If the text fits within maxWidth, draws it normally without scrolling.
     */
    //? if >=26.2 {
    public static void drawMarquee(GuiGraphicsExtractor g, Font font, String text, int x, int y, int maxWidth, int argb, boolean bold, boolean shadow, int scaleLevel) {
    //?} else {
    /*public static void drawMarquee(GuiGraphics g, Font font, String text, int x, int y, int maxWidth, int argb, boolean bold, boolean shadow, int scaleLevel) {*/
    //?}
        if (text == null || text.isEmpty() || maxWidth <= 6) return;
        int fullW = widthScaled(font, text, bold, scaleLevel);
        if (fullW <= maxWidth) {
            drawScaled(g, font, text, x, y, argb, bold, shadow, scaleLevel);
            return;
        }
        int baseAlpha = (argb >>> 24) & 0xFF;
        int rgb = argb & 0x00FFFFFF;
        if (baseAlpha <= 3) return;

        int overflow = fullW - maxWidth + 14;
        // Smooth ping-pong cycle with 1.4s pause at each end
        double cycleSec = Math.max(4.0, overflow / 24.0 + 2.8);
        double t = ((System.currentTimeMillis() % (long) (cycleSec * 2000.0)) / 1000.0);
        double half = cycleSec;
        double phase = (t <= half) ? t : (2.0 * half - t);
        double pause = 1.2;
        double moveDur = Math.max(0.5, half - 2.0 * pause);
        double frac = Math.clamp((phase - pause) / moveDur, 0.0, 1.0);
        // Smoothstep easing
        frac = frac * frac * (3.0 - 2.0 * frac);
        float scrollPx = (float) (frac * overflow);

        int fadeZone = Math.min(18, maxWidth / 4);
        int cursorX = x - Math.round(scrollPx);
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int cc = Character.charCount(cp);
            String ch = text.substring(i, i + cc);
            i += cc;
            int cw = widthScaled(font, ch, bold, scaleLevel);
            int chCenter = cursorX + cw / 2;
            if (cursorX + cw >= x && cursorX <= x + maxWidth) {
                float edgeMul = 1.0f;
                int distLeft = chCenter - x;
                int distRight = (x + maxWidth) - chCenter;
                if (distLeft < fadeZone) {
                    edgeMul = Math.min(edgeMul, Math.clamp(distLeft / (float) Math.max(1, fadeZone), 0.0f, 1.0f));
                }
                if (distRight < fadeZone) {
                    edgeMul = Math.min(edgeMul, Math.clamp(distRight / (float) Math.max(1, fadeZone), 0.0f, 1.0f));
                }
                int a = Math.round(baseAlpha * edgeMul);
                if (a > 6) {
                    drawScaled(g, font, ch, cursorX, y, (a << 24) | rgb, bold, shadow, scaleLevel);
                }
            }
            cursorX += cw;
        }
    }

    /**
     * Draws vertical stacked text (used by Glass Desktop Home Bento for "WELCOME" & player username).
     */
    //? if >=26.2 {
    public static void drawVertical(GuiGraphicsExtractor g, Font font, String text, int centerX, int startY, int maxH, int argb, boolean bold, float scaleFactor, int extraSpacing) {
    //?} else {
    /*public static void drawVertical(GuiGraphics g, Font font, String text, int centerX, int startY, int maxH, int argb, boolean bold, float scaleFactor, int extraSpacing) {*/
    //?}
        if (text == null || text.isEmpty() || maxH <= 8) return;
        int scaleLevel = Math.clamp(Math.round(scaleFactor * 2.5f), 1, MAX_SCALE);
        int stepY = Math.max(8, Math.round(9 * Math.clamp(scaleFactor, 0.55f, 1.9f)) + extraSpacing);
        int curY = startY;
        for (int i = 0; i < text.length(); ) {
            if (curY + stepY > startY + maxH) break;
            int cp = text.codePointAt(i);
            int cc = Character.charCount(cp);
            String ch = text.substring(i, i + cc);
            i += cc;
            int cw = widthScaled(font, ch, bold, scaleLevel);
            drawScaled(g, font, ch, centerX - cw / 2, curY, argb, bold, false, scaleLevel);
            curY += stepY;
        }
    }

}
