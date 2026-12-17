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
import com.pyroblast.pylive.sound.PyLiveSoundManager;
import net.minecraft.client.gui.Font;
//? if >=26.2 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;*/
//?}

import java.util.Locale;

/**
 * Clean monochrome horizontal Audio EQ & Speed Sliders panel inside Audio Settings:
 * - Bass (0..100%)
 * - Sub (0..100%)
 * - Treble (0..100%)
 * - Speed (discrete: 0.5x, 1x, 1.5x, 2x)
 * - Reset Default button
 *
 * Neutral monochrome glass styling (no rainbow colors), pitched button-click feedback,
 * smooth thumb interpolation, and 500ms debounced config saving.
 */
public final class AudioSlidersPanel {
    public enum Slider {
        BASS("Bass"),
        SUB("Sub"),
        TREBLE("Treble"),
        SPEED("Speed");

        public final String label;
        Slider(String label) { this.label = label; }
    }

    private int x, y, w, h;
    private Slider dragging = null;
    private final float[] smoothFrac = {0f, 0f, 0f, 1.0f / 3.0f};
    private long lastFrameNanos = System.nanoTime();

    private int resetX, resetY, resetW, resetH;

    public void setBounds(int x, int y, int w, int h) {
        this.x = x;
        this.y = y;
        this.w = Math.max(104, w);
        this.h = Math.max(128, h);
        resetW = this.w - 12;
        resetH = 18;
        resetX = this.x + 6;
        resetY = this.y + this.h - resetH - 6;
    }

    public boolean contains(double mx, double my) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private int[] trackRect(int idx) {
        int topY = y + 20;
        int availH = Math.max(84, (resetY - 6) - topY);
        int rowH = Math.max(20, availH / 4);
        int ry = topY + idx * rowH;
        int tx = x + 8;
        int tw = Math.max(60, w - 16);
        int ty = ry + 11;
        return new int[]{tx, ty, tw, 5, ry, rowH};
    }

    private Slider hitSlider(double mx, double my) {
        Slider[] vals = Slider.values();
        for (int i = 0; i < vals.length; i++) {
            int[] r = trackRect(i);
            if (mx >= r[0] - 4 && mx <= r[0] + r[2] + 4 && my >= r[4] && my <= r[4] + r[5]) {
                return vals[i];
            }
        }
        return null;
    }

    private float fractionFor(Slider s, PyLiveConfig cfg) {
        return switch (s) {
            case BASS -> Math.clamp(cfg.audioBassPct, 0, 100) / 100.0f;
            case SUB -> Math.clamp(cfg.audioSubPct, 0, 100) / 100.0f;
            case TREBLE -> Math.clamp(cfg.audioTreblePct, 0, 100) / 100.0f;
            case SPEED -> {
                float sp = PyLiveConfig.snapAudioSpeed(cfg.audioSpeed);
                if (sp <= 0.6f) yield 0.0f;
                if (sp <= 1.2f) yield 1.0f / 3.0f;
                if (sp <= 1.7f) yield 2.0f / 3.0f;
                yield 1.0f;
            }
        };
    }

    private String valueLabel(Slider s, PyLiveConfig cfg) {
        return switch (s) {
            case BASS -> cfg.audioBassPct + "%";
            case SUB -> cfg.audioSubPct + "%";
            case TREBLE -> cfg.audioTreblePct + "%";
            case SPEED -> {
                float sp = PyLiveConfig.snapAudioSpeed(cfg.audioSpeed);
                yield Math.abs(sp - Math.round(sp)) < 0.01f
                    ? (Math.round(sp) + "x")
                    : String.format(Locale.ROOT, "%.1fx", sp);
            }
        };
    }

    private static float clickPitchForPct(int pct) {
        // Quantized 25-step pitch for button-click sound (0.65..1.75)
        int n = Math.round((Math.clamp(pct, 0, 100) / 100.0f) * 24.0f);
        return Math.clamp(0.65f + (n / 24.0f) * 1.10f, 0.5f, 2.0f);
    }

    private void applyFromMouseX(Slider s, double mx) {
        int[] r = trackRect(s.ordinal());
        float frac = Math.clamp((float) ((mx - r[0]) / Math.max(1, r[2])), 0f, 1f);
        PyLiveConfig cfg = PyLiveConfig.get();
        boolean changed = false;
        float pitch = 1.0f;

        if (s == Slider.SPEED) {
            int idx = Math.clamp(Math.round(frac * (PyLiveConfig.VALID_SPEEDS.length - 1)), 0, PyLiveConfig.VALID_SPEEDS.length - 1);
            float next = PyLiveConfig.VALID_SPEEDS[idx];
            if (Math.abs(next - cfg.audioSpeed) > 0.01f) {
                cfg.audioSpeed = next;
                changed = true;
                pitch = Math.clamp(0.65f + idx * 0.35f, 0.5f, 2.0f);
            }
        } else {
            int next = Math.clamp(Math.round(frac * 100f), 0, 100);
            int old = switch (s) {
                case BASS -> cfg.audioBassPct;
                case SUB -> cfg.audioSubPct;
                case TREBLE -> cfg.audioTreblePct;
                default -> 0;
            };
            if (next != old) {
                switch (s) {
                    case BASS -> cfg.audioBassPct = next;
                    case SUB -> cfg.audioSubPct = next;
                    case TREBLE -> cfg.audioTreblePct = next;
                    default -> {}
                }
                changed = true;
                pitch = clickPitchForPct(next);
            }
        }

        if (changed) {
            PyLiveSoundManager.playRadialFeedback(pitch);
            PyLiveConfig.saveDebounced(500L);
        }
    }

    public boolean mouseClicked(double mx, double my) {
        if (!contains(mx, my)) return false;
        if (mx >= resetX && mx <= resetX + resetW && my >= resetY && my <= resetY + resetH) {
            PyLiveConfig cfg = PyLiveConfig.get();
            cfg.audioBassPct = 0;
            cfg.audioSubPct = 0;
            cfg.audioTreblePct = 0;
            cfg.audioPitchPct = 50;
            cfg.audioSpeed = 1.0f;
            cfg.audioVolumePct = 70;
            cfg.musicVolume = 0.70f;
            cfg.audio8dPanning = false;
            cfg.audio8dSpeed = 0.22f;
            PyLiveConfig.save();
            PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK, 1.0f);
            return true;
        }
        Slider hit = hitSlider(mx, my);
        if (hit != null) {
            dragging = hit;
            applyFromMouseX(hit, mx);
            return true;
        }
        return false;
    }

    public boolean mouseDragged(double mx, double my) {
        if (dragging != null) {
            applyFromMouseX(dragging, mx);
            return true;
        }
        return false;
    }

    public boolean mouseReleased() {
        if (dragging != null) {
            dragging = null;
            PyLiveConfig.save();
            return true;
        }
        return false;
    }

    public boolean mouseScrolled(double mx, double my, double verticalAmount, boolean shiftDown) {
        if (!contains(mx, my) || Math.abs(verticalAmount) < 1e-4) return false;
        Slider hit = hitSlider(mx, my);
        if (hit == null) return false;

        PyLiveConfig cfg = PyLiveConfig.get();
        int dir = verticalAmount > 0 ? 1 : -1;
        boolean changed = false;
        float pitch = 1.0f;

        if (hit == Slider.SPEED) {
            float cur = PyLiveConfig.snapAudioSpeed(cfg.audioSpeed);
            int curIdx = 1;
            for (int i = 0; i < PyLiveConfig.VALID_SPEEDS.length; i++) {
                if (Math.abs(PyLiveConfig.VALID_SPEEDS[i] - cur) < 0.01f) {
                    curIdx = i;
                    break;
                }
            }
            int nextIdx = Math.clamp(curIdx + dir, 0, PyLiveConfig.VALID_SPEEDS.length - 1);
            if (nextIdx != curIdx) {
                cfg.audioSpeed = PyLiveConfig.VALID_SPEEDS[nextIdx];
                changed = true;
                pitch = Math.clamp(0.65f + nextIdx * 0.35f, 0.5f, 2.0f);
            }
        } else {
            int step = shiftDown ? 1 : 5;
            int old = switch (hit) {
                case BASS -> cfg.audioBassPct;
                case SUB -> cfg.audioSubPct;
                case TREBLE -> cfg.audioTreblePct;
                default -> 0;
            };
            int next = Math.clamp(old + dir * step, 0, 100);
            if (next != old) {
                switch (hit) {
                    case BASS -> cfg.audioBassPct = next;
                    case SUB -> cfg.audioSubPct = next;
                    case TREBLE -> cfg.audioTreblePct = next;
                    default -> {}
                }
                changed = true;
                pitch = clickPitchForPct(next);
            }
        }

        if (changed) {
            PyLiveSoundManager.playRadialFeedback(pitch);
            PyLiveConfig.saveDebounced(500L);
        }
        return true;
    }

    //? if >=26.2 {
    public void render(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
    //?} else {
    /*public void render(GuiGraphics g, Font font, int mouseX, int mouseY) {*/
    //?}
        PyLiveConfig cfg = PyLiveConfig.get();
        long now = System.nanoTime();
        float dt = Math.min(0.05f, Math.max(0.001f, (now - lastFrameNanos) / 1_000_000_000f));
        lastFrameNanos = now;

        GlassThemeRenderer.drawInnerSurface(g, x, y, w, h, 10, 0x26121220, 0x44FFFFFF);
        String hdr = "Audio EQ & Speed";
        int hw = PyLiveFont.widthScaled(font, hdr, true, 2);
        PyLiveFont.drawScaled(g, font, hdr, x + (w - hw) / 2, y + 6, 0xFFEFEFF8, true, true, 2);

        Slider hovered = dragging != null ? dragging : hitSlider(mouseX, mouseY);
        Slider[] vals = Slider.values();
        for (int i = 0; i < vals.length; i++) {
            Slider s = vals[i];
            float target = fractionFor(s, cfg);
            smoothFrac[i] += (target - smoothFrac[i]) * Math.min(1f, dt * 18f);

            int[] r = trackRect(i);
            int tx = r[0], ty = r[1], tw = r[2], th = r[3], ry = r[4];
            boolean isHov = (s == hovered);

            // Monochrome neutral labels & values
            PyLiveFont.drawScaled(g, font, s.label, tx, ry + 1,
                isHov ? 0xFFFFFFFF : 0xFFC2C2D4, isHov, isHov, 2);
            String vTxt = valueLabel(s, cfg);
            int vw = PyLiveFont.widthScaled(font, vTxt, true, 2);
            PyLiveFont.drawScaled(g, font, vTxt, tx + tw - vw, ry + 1,
                isHov ? 0xFFFFFFFF : 0xFFDCDCE8, isHov, true, 2);

            // Monochrome glass track
            GlassThemeRenderer.drawRoundedRect(g, tx, ty, tw, th, 2, 0x34FFFFFF);

            // Monochrome silver/white fill
            int fillW = Math.max(3, Math.round(tw * Math.clamp(smoothFrac[i], 0f, 1f)));
            GlassThemeRenderer.drawRoundedRect(g, tx, ty, fillW, th, 2,
                isHov ? 0xF2FFFFFF : 0xB8E4E4EE);

            // Discrete notch ticks for Speed (0.5x, 1x, 1.5x, 2x)
            if (s == Slider.SPEED) {
                for (int k = 0; k < 4; k++) {
                    int nx = tx + Math.round(tw * (k / 3.0f));
                    g.fill(nx, ty + th + 1, nx + 1, ty + th + 3, 0x58FFFFFF);
                }
            }

            // Clean neutral white thumb knob
            int knobX = tx + Math.round(tw * Math.clamp(smoothFrac[i], 0f, 1f));
            int knobR = isHov ? 5 : 4;
            GlassThemeRenderer.drawRoundedRect(g, knobX - knobR, ty + th / 2 - knobR, knobR * 2, knobR * 2, knobR, 0xFFFFFFFF);
            GlassThemeRenderer.drawRoundedBorder(g, knobX - knobR, ty + th / 2 - knobR, knobR * 2, knobR * 2, knobR,
                isHov ? 0xFFFFFFFF : 0x88CCCCCC);
        }

        // Reset Default button at bottom
        boolean resetHov = mouseX >= resetX && mouseX <= resetX + resetW && mouseY >= resetY && mouseY <= resetY + resetH;
        GlassThemeRenderer.drawGlassPillButton(g, font, resetX, resetY, resetW, resetH, "Reset Default", resetHov, false, false);
    }
}
