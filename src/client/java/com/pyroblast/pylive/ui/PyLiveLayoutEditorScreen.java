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
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.config.ScenePresetManager;
import com.pyroblast.pylive.sound.PyLiveSoundManager;
//? if >=26.2 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;*/
//?}
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Resolution-independent HUD Edit Mode + Scene Switcher + Dynamic Island Preview:
 * - All widgets backed by WidgetLayout (% of screen), converted to pixels dynamically.
 * - Drag body = move; drag bottom-right (or any corner/edge handle) = resize.
 * - 4px grid snapping, strict screen clamping, min/max clamping, Shift = lock aspect ratio.
 * - Top Scene Preset bar (switch scenes live, toggle Dynamic Island Notch, test Notch alert).
 * - Saves config only on mouse release or Save button (never per frame).
 */
public final class PyLiveLayoutEditorScreen extends Screen {
    private enum Handle { NONE, MOVE, NW, NE, SW, SE, E, S }

    private record TargetItem(String id, String label, int accentArgb) {}
    private record ToolbarBtn(String id, String label, int x, int y, int w, int h, boolean active, boolean accent) {}

    private static final int GRID = 4;
    private static final int HANDLE_HIT_R = 8;

    private final Screen parent;
    private String activeId = null;
    private String selectedId = "chat";
    private Handle activeHandle = Handle.NONE;
    private int startMouseX, startMouseY;
    private int startX, startY, startW, startH;
    private boolean dirty = false;
    private boolean shiftHeld = false;

    private final List<ToolbarBtn> sceneButtons = new ArrayList<>();
    private int btnNotchToggleX, btnNotchToggleY, btnNotchToggleW, btnNotchToggleH;
    private int btnTestNotchX, btnTestNotchY, btnTestNotchW, btnTestNotchH;

    private int btnScaleDownX, btnScaleDownY, btnScaleDownW, btnScaleDownH;
    private int btnScaleUpX, btnScaleUpY, btnScaleUpW, btnScaleUpH;
    private int btnResetX, btnResetY, btnResetW, btnResetH;
    private int btnSaveX, btnSaveY, btnSaveW, btnSaveH;

    public PyLiveLayoutEditorScreen(Screen parent) {
        super(Component.literal("PyLive HUD Edit Mode"));
        this.parent = parent;
    }

    private boolean isShiftDown() {
        return shiftHeld;
    }

    @Override
    protected void init() {
        rebuildSceneToolbar();

        btnScaleDownW = 68;
        btnScaleDownH = 22;
        btnScaleUpW = 68;
        btnScaleUpH = 22;
        btnResetW = 98;
        btnResetH = 22;
        btnSaveW = 76;
        btnSaveH = 22;
        int gap = 6;
        int totalW = btnScaleDownW + gap + btnScaleUpW + gap + btnResetW + gap + btnSaveW;
        btnScaleDownX = (width - totalW) / 2;
        btnScaleDownY = height - 34;
        btnScaleUpX = btnScaleDownX + btnScaleDownW + gap;
        btnScaleUpY = btnScaleDownY;
        btnResetX = btnScaleUpX + btnScaleUpW + gap;
        btnResetY = btnScaleDownY;
        btnSaveX = btnResetX + btnResetW + gap;
        btnSaveY = btnScaleDownY;
    }

    private void rebuildSceneToolbar() {
        sceneButtons.clear();
        List<ScenePresetManager.ScenePreset> presets = ScenePresetManager.getScenes();
        String activeScene = PyLiveConfig.get().activeSceneName;
        int gap = 5;
        int barY = 52;
        int btnH = 20;

        List<String> labels = new ArrayList<>();
        List<Integer> widths = new ArrayList<>();
        int totalW = 0;
        for (ScenePresetManager.ScenePreset sp : presets) {
            if (sp == null || sp.name == null) continue;
            int w = Math.max(66, PyLiveFont.width(font, sp.name, true) + 16);
            labels.add(sp.name);
            widths.add(w);
            totalW += w + gap;
        }
        btnNotchToggleW = 78;
        btnNotchToggleH = btnH;
        btnTestNotchW = 78;
        btnTestNotchH = btnH;
        totalW += btnNotchToggleW + gap + btnTestNotchW;

        int cx = Math.max(8, (width - totalW) / 2);
        for (int i = 0; i < labels.size(); i++) {
            String name = labels.get(i);
            int w = widths.get(i);
            boolean isAct = name.equalsIgnoreCase(activeScene);
            sceneButtons.add(new ToolbarBtn("scene:" + name, name, cx, barY, w, btnH, isAct, false));
            cx += w + gap;
        }
        btnNotchToggleX = cx;
        btnNotchToggleY = barY;
        cx += btnNotchToggleW + gap;

        btnTestNotchX = cx;
        btnTestNotchY = barY;
    }

    private static int getOverlayScale(PyLiveConfig cfg, String id) {
        if (id == null) return cfg.feedOverlayScale;
        if (id.startsWith("ws:")) {
            PyLiveConfig.WebSocketOverlayConfig ov = cfg.findWsOverlay(id.substring(3));
            if (ov != null) return Math.clamp(ov.scale, 1, 5);
        }
        return switch (id) {
            case "chat" -> cfg.feedOverlayScale;
            case "join" -> cfg.joinOverlayScale;
            case "tap" -> cfg.tapOverlayScale;
            case "follow" -> cfg.followOverlayScale;
            case "debug" -> cfg.debugOverlayScale;
            case "gift" -> cfg.giftOverlayScale;
            case "music" -> cfg.musicOverlayScale;
            case "lyrics" -> cfg.lyricsOverlayScale;
            case "walking_text" -> cfg.walkingTextScale;
            case "event_gift" -> cfg.eventGiftOverlayScale;
            case "notch" -> cfg.notchScale;
            default -> cfg.feedOverlayScale;
        };
    }

    private static void setOverlayScale(PyLiveConfig cfg, String id, int nextScale) {
        int s = Math.clamp(nextScale, 1, 5);
        if (id == null) return;
        if (id.startsWith("ws:")) {
            PyLiveConfig.WebSocketOverlayConfig ov = cfg.findWsOverlay(id.substring(3));
            if (ov != null) ov.scale = s;
            return;
        }
        switch (id) {
            case "chat" -> cfg.feedOverlayScale = s;
            case "join" -> cfg.joinOverlayScale = s;
            case "tap" -> cfg.tapOverlayScale = s;
            case "follow" -> cfg.followOverlayScale = s;
            case "debug" -> cfg.debugOverlayScale = s;
            case "gift" -> cfg.giftOverlayScale = s;
            case "music" -> cfg.musicOverlayScale = s;
            case "lyrics" -> cfg.lyricsOverlayScale = s;
            case "walking_text" -> cfg.walkingTextScale = s;
            case "event_gift" -> cfg.eventGiftOverlayScale = s;
            case "notch" -> cfg.notchScale = s;
            default -> {}
        }
    }

    private List<TargetItem> allTargets(PyLiveConfig cfg) {
        List<TargetItem> list = new ArrayList<>();
        if (cfg.feedOverlayEnabled) list.add(new TargetItem("chat", "Chat Overlay (Reflow)", 0xFFA896FF));
        if (cfg.joinOverlayEnabled) list.add(new TargetItem("join", "Join Overlay", 0xFF64D2FF));
        if (cfg.tapOverlayEnabled) list.add(new TargetItem("tap", "Tap-Tap Overlay", 0xFFFF375F));
        if (cfg.followOverlayEnabled) list.add(new TargetItem("follow", "Follow & Share", 0xFF30D158));
        if (cfg.debugOverlayEnabled) list.add(new TargetItem("debug", "Debug [SYS] Overlay", 0xFFC4B5FD));
        if (cfg.giftOverlayEnabled) list.add(new TargetItem("gift", "Gift Overlay", 0xFFFF9F0A));
        if (cfg.walkingTextEnabled) list.add(new TargetItem("walking_text", "Walking Text", 0xFF5AC8FA));
        if (cfg.eventGiftOverlayEnabled) list.add(new TargetItem("event_gift", "Event Gift Overlay", 0xFFFACC15));
        if (cfg.lyricsOverlayEnabled) list.add(new TargetItem("lyrics", "Lyrics Overlay", 0xFFBF5AF2));
        if (cfg.wsMasterOverlayEnabled && cfg.wsOverlays != null) {
            for (PyLiveConfig.WebSocketOverlayConfig w : cfg.wsOverlays) {
                if (w != null && w.enabled) {
                    list.add(new TargetItem("ws:" + w.id, "WS: " + w.name, (0xFF << 24) | (w.accentColorRgb & 0xFFFFFF)));
                }
            }
        }
        if (cfg.browserOverlays != null) {
            for (PyLiveConfig.BrowserOverlayConfig b : cfg.browserOverlays) {
                if (b != null && b.enabled) {
                    list.add(new TargetItem("browser:" + b.id, "Web: " + b.name, 0xFF38BDF8));
                }
            }
        }
        return list;
    }

    private static int snap(int v) {
        return Math.round(v / (float) GRID) * GRID;
    }

    private static boolean near(int mx, int my, int cx, int cy) {
        return Math.abs(mx - cx) <= HANDLE_HIT_R && Math.abs(my - cy) <= HANDLE_HIT_R;
    }

    private static Handle hitHandle(int mx, int my, int x, int y, int w, int h) {
        if (near(mx, my, x + w, y + h)) return Handle.SE;
        if (near(mx, my, x, y)) return Handle.NW;
        if (near(mx, my, x + w, y)) return Handle.NE;
        if (near(mx, my, x, y + h)) return Handle.SW;
        if (Math.abs(mx - (x + w)) <= 6 && my >= y + 8 && my <= y + h - 8) return Handle.E;
        if (Math.abs(my - (y + h)) <= 6 && mx >= x + 8 && mx <= x + w - 8) return Handle.S;
        if (mx >= x && mx <= x + w && my >= y && my <= y + h) return Handle.MOVE;
        return Handle.NONE;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_LSHIFT || event.key() == InputConstants.KEY_RSHIFT) {
            shiftHeld = true;
        }
        if (event.key() == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == InputConstants.KEY_LSHIFT || event.key() == InputConstants.KEY_RSHIFT) {
            shiftHeld = false;
        }
        return super.keyReleased(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        if (click.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            int mx = (int) click.x();
            int my = (int) click.y();

            // Scene Preset bar clicks
            for (ToolbarBtn b : sceneButtons) {
                if (hit(mx, my, b.x(), b.y(), b.w(), b.h())) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                    ScenePresetManager.applyScene(b.label());
                    rebuildSceneToolbar();
                    return true;
                }
            }
            if (hit(mx, my, btnNotchToggleX, btnNotchToggleY, btnNotchToggleW, btnNotchToggleH)) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                PyLiveConfig cfg = PyLiveConfig.get();
                cfg.notchEnabled = !cfg.notchEnabled;
                PyLiveConfig.save();
                return true;
            }
            if (hit(mx, my, btnTestNotchX, btnTestNotchY, btnTestNotchW, btnTestNotchH)) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                PyLiveConfig cfg = PyLiveConfig.get();
                if (!cfg.notchEnabled) {
                    cfg.notchEnabled = true;
                    PyLiveConfig.save();
                }
                PyLiveNotchHud.triggerTestAlert();
                return true;
            }

            if (hit(mx, my, btnScaleDownX, btnScaleDownY, btnScaleDownW, btnScaleDownH)) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                PyLiveConfig cfg = PyLiveConfig.get();
                setOverlayScale(cfg, selectedId, getOverlayScale(cfg, selectedId) - 1);
                PyLiveConfig.save();
                return true;
            }
            if (hit(mx, my, btnScaleUpX, btnScaleUpY, btnScaleUpW, btnScaleUpH)) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                PyLiveConfig cfg = PyLiveConfig.get();
                setOverlayScale(cfg, selectedId, getOverlayScale(cfg, selectedId) + 1);
                PyLiveConfig.save();
                return true;
            }
            if (hit(mx, my, btnResetX, btnResetY, btnResetW, btnResetH)) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                PyLiveConfig.get().resetOverlayPositions();
                dirty = false;
                return true;
            }
            if (hit(mx, my, btnSaveX, btnSaveY, btnSaveW, btnSaveH)) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                PyLiveConfig.save();
                dirty = false;
                onClose();
                return true;
            }

            PyLiveConfig cfg = PyLiveConfig.get();
            // Dynamic Island: clickable to select for Scale -/+ or Scroll (intentionally non-movable)
            if (cfg.notchEnabled && hit(mx, my, PyLiveNotchHud.getLastBoxX() - 4, PyLiveNotchHud.getLastBoxY() - 4,
                    PyLiveNotchHud.getLastBoxW() + 8, PyLiveNotchHud.getLastBoxH() + 8)) {
                selectedId = "notch";
                activeId = null;
                activeHandle = Handle.NONE;
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                return true;
            }
            List<TargetItem> targets = allTargets(cfg);
            for (int i = targets.size() - 1; i >= 0; i--) {
                TargetItem t = targets.get(i);
                PyLiveConfig.WidgetLayout wl = cfg.getWidgetLayout(t.id());
                int[] r = wl.toRect(width, height);
                Handle h = hitHandle(mx, my, r[0], r[1], r[2], r[3]);
                if (h != Handle.NONE) {
                    activeId = t.id();
                    selectedId = t.id();
                    activeHandle = h;
                    startMouseX = mx;
                    startMouseY = my;
                    startX = r[0];
                    startY = r[1];
                    startW = r[2];
                    startH = r[3];
                    return true;
                }
            }
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double deltaX, double deltaY) {
        if (activeId != null && activeHandle != Handle.NONE && click.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            int mx = (int) click.x();
            int my = (int) click.y();
            int dx = mx - startMouseX;
            int dy = my - startMouseY;

            PyLiveConfig cfg = PyLiveConfig.get();
            PyLiveConfig.WidgetLayout wl = cfg.getWidgetLayout(activeId);
            int effMaxW = Math.max(wl.minW, Math.min(wl.maxW, width - 8));
            int effMaxH = Math.max(wl.minH, Math.min(wl.maxH, height - 8));

            int nx = startX, ny = startY, nw = startW, nh = startH;

            if (activeHandle == Handle.MOVE) {
                nx = snap(startX + dx);
                ny = snap(startY + dy);
                nx = Math.clamp(nx, 2, Math.max(2, width - nw - 2));
                ny = Math.clamp(ny, 2, Math.max(2, height - nh - 2));
            } else {
                boolean lockRatio = isShiftDown() && startH > 0;
                float aspect = (float) startW / Math.max(1, startH);

                switch (activeHandle) {
                    case SE -> {
                        nw = snap(startW + dx);
                        nh = lockRatio ? snap(Math.round(nw / aspect)) : snap(startH + dy);
                    }
                    case E -> {
                        nw = snap(startW + dx);
                        if (lockRatio) nh = snap(Math.round(nw / aspect));
                    }
                    case S -> {
                        nh = snap(startH + dy);
                        if (lockRatio) nw = snap(Math.round(nh * aspect));
                    }
                    case SW -> {
                        nw = snap(startW - dx);
                        nh = lockRatio ? snap(Math.round(nw / aspect)) : snap(startH + dy);
                        nw = Math.clamp(nw, wl.minW, effMaxW);
                        nx = startX + (startW - nw);
                    }
                    case NE -> {
                        nw = snap(startW + dx);
                        nh = lockRatio ? snap(Math.round(nw / aspect)) : snap(startH - dy);
                        nh = Math.clamp(nh, wl.minH, effMaxH);
                        ny = startY + (startH - nh);
                    }
                    case NW -> {
                        nw = snap(startW - dx);
                        nh = lockRatio ? snap(Math.round(nw / aspect)) : snap(startH - dy);
                        nw = Math.clamp(nw, wl.minW, effMaxW);
                        nh = Math.clamp(nh, wl.minH, effMaxH);
                        nx = startX + (startW - nw);
                        ny = startY + (startH - nh);
                    }
                    default -> {}
                }

                nw = Math.clamp(nw, wl.minW, Math.min(effMaxW, width - Math.max(2, nx) - 2));
                nh = Math.clamp(nh, wl.minH, Math.min(effMaxH, height - Math.max(2, ny) - 2));
                nx = Math.clamp(nx, 2, Math.max(2, width - nw - 2));
                ny = Math.clamp(ny, 2, Math.max(2, height - nh - 2));
            }

            wl.updateFromRect(nx, ny, nw, nh, width, height);
            if (activeId.startsWith("ws:")) {
                PyLiveConfig.WebSocketOverlayConfig ov = cfg.findWsOverlay(activeId.substring(3));
                if (ov != null) {
                    ov.x = nx;
                    ov.y = ny;
                    ov.width = nw;
                    ov.height = nh;
                }
            }
            dirty = true;
            return true;
        }
        return super.mouseDragged(click, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount != 0) {
            PyLiveConfig cfg = PyLiveConfig.get();
            String target = selectedId;
            if (cfg.notchEnabled && hit((int) mouseX, (int) mouseY,
                    PyLiveNotchHud.getLastBoxX() - 6, PyLiveNotchHud.getLastBoxY() - 4,
                    PyLiveNotchHud.getLastBoxW() + 12, PyLiveNotchHud.getLastBoxH() + 8)) {
                target = "notch";
                selectedId = "notch";
            } else {
                List<TargetItem> targets = allTargets(cfg);
                for (int i = targets.size() - 1; i >= 0; i--) {
                    TargetItem t = targets.get(i);
                    int[] r = cfg.getWidgetLayout(t.id()).toRect(width, height);
                    if (mouseX >= r[0] && mouseX <= r[0] + r[2] && mouseY >= r[1] && mouseY <= r[1] + r[3]) {
                        target = t.id();
                        selectedId = target;
                        break;
                    }
                }
            }
            int delta = verticalAmount > 0 ? 1 : -1;
            setOverlayScale(cfg, target, getOverlayScale(cfg, target) + delta);
            PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
            PyLiveConfig.save();
            dirty = false;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (activeId != null) {
            activeId = null;
            activeHandle = Handle.NONE;
            if (dirty) {
                PyLiveConfig.save();
                dirty = false;
            }
            return true;
        }
        return super.mouseReleased(click);
    }

    @Override
    //? if >=26.2 {
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
    //?} else {
    /*public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {*/
    //?}
        g.fill(0, 0, width, height, 0x62000000);
    }

    @Override
    //? if >=26.2 {
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
    //?} else {
    /*public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {*/
    //?}
        PyLiveConfig cfg = PyLiveConfig.get();

        // Live Dynamic Island (Notch) preview at the top center (scroll-to-scale only, fixed position)
        if (cfg.notchEnabled) {
            PyLiveNotchHud.renderPreview(g, font, cfg, width, height);
            int nx = PyLiveNotchHud.getLastBoxX();
            int ny = PyLiveNotchHud.getLastBoxY();
            int nw = PyLiveNotchHud.getLastBoxW();
            int nh = PyLiveNotchHud.getLastBoxH();
            boolean nHov = hit(mouseX, mouseY, nx - 4, ny - 4, nw + 8, nh + 8);
            boolean nSel = "notch".equals(selectedId);
            if (nHov || nSel) {
                int nr = Math.min(14, nh / 2);
                GlassThemeRenderer.drawRoundedBorder(g, nx - 2, ny - 2, nw + 4, nh + 4, Math.min(16, nr + 2),
                    nSel ? 0xFFFFFFFF : 0xAA7DD3FC);
                String nBadge = "Dynamic Island (Scroll = skala • S" + cfg.notchScale + ")";
                int nbw = PyLiveFont.width(font, nBadge, false) + 12;
                int nbx = Math.clamp(nx + (nw - nbw) / 2, 6, Math.max(6, width - nbw - 6));
                int nby = ny + nh + 4;
                GlassThemeRenderer.drawRoundedRect(g, nbx, nby, nbw, 13, 6, 0xCC101420);
                PyLiveFont.draw(g, font, nBadge, nbx + 6, nby + 3, 0xFFE6F4FF, false, false);
            }
        }

        // Scene Preset & Notch Toolbar (iCraft-inspired glass strip)
        for (ToolbarBtn b : sceneButtons) {
            boolean hov = hit(mouseX, mouseY, b.x(), b.y(), b.w(), b.h());
            GlassThemeRenderer.drawGlassPillButton(g, font, b.x(), b.y(), b.w(), b.h(),
                b.label(), hov, b.active(), !b.active());
        }
        boolean hNotch = hit(mouseX, mouseY, btnNotchToggleX, btnNotchToggleY, btnNotchToggleW, btnNotchToggleH);
        GlassThemeRenderer.drawGlassPillButton(g, font, btnNotchToggleX, btnNotchToggleY, btnNotchToggleW, btnNotchToggleH,
            cfg.notchEnabled ? "Notch: ON" : "Notch: OFF", hNotch, cfg.notchEnabled, !cfg.notchEnabled);

        boolean hTest = hit(mouseX, mouseY, btnTestNotchX, btnTestNotchY, btnTestNotchW, btnTestNotchH);
        GlassThemeRenderer.drawGlassPillButton(g, font, btnTestNotchX, btnTestNotchY, btnTestNotchW, btnTestNotchH,
            "Test Notch", hTest, false, true);

        // Compact instruction hint below toolbar
        String hint = "Drag = pindah  •  Pojok = resize  •  Scroll = skala  •  Shift = kunci rasio";
        int hw = PyLiveFont.width(font, hint, false);
        int pillW = Math.min(width - 16, hw + 18);
        int pillX = (width - pillW) / 2;
        GlassThemeRenderer.drawRoundedRect(g, pillX, 76, pillW, 15, 7, 0x66121220);
        PyLiveFont.draw(g, font, PyLiveFont.clip(font, hint, pillW - 12, false),
            pillX + 6, 80, 0xFFDADAE8, false, false);

        for (TargetItem t : allTargets(cfg)) {
            PyLiveConfig.WidgetLayout wl = cfg.getWidgetLayout(t.id());
            int[] r = wl.toRect(width, height);
            boolean isActive = t.id().equals(activeId);
            drawEditableBox(g, mouseX, mouseY, r[0], r[1], r[2], r[3], t, isActive);
        }

        // Bottom Scale -/+, Reset & Save buttons
        int curScale = getOverlayScale(cfg, selectedId);
        boolean hDown = hit(mouseX, mouseY, btnScaleDownX, btnScaleDownY, btnScaleDownW, btnScaleDownH);
        boolean hUp = hit(mouseX, mouseY, btnScaleUpX, btnScaleUpY, btnScaleUpW, btnScaleUpH);
        boolean hReset = hit(mouseX, mouseY, btnResetX, btnResetY, btnResetW, btnResetH);
        boolean hSave = hit(mouseX, mouseY, btnSaveX, btnSaveY, btnSaveW, btnSaveH);
        GlassThemeRenderer.drawGlassPillButton(g, font, btnScaleDownX, btnScaleDownY, btnScaleDownW, btnScaleDownH,
            "Scale - (" + curScale + ")", hDown, false, false);
        GlassThemeRenderer.drawGlassPillButton(g, font, btnScaleUpX, btnScaleUpY, btnScaleUpW, btnScaleUpH,
            "Scale + (" + curScale + ")", hUp, false, true);
        GlassThemeRenderer.drawDangerButton(g, font, btnResetX, btnResetY, btnResetW, btnResetH,
            "Reset Default", hReset);
        GlassThemeRenderer.drawGlassPillButton(g, font, btnSaveX, btnSaveY, btnSaveW, btnSaveH,
            "Save", hSave, true, false);
    }

    //? if >=26.2 {
    private void drawEditableBox(GuiGraphicsExtractor g, int mouseX, int mouseY,
    //?} else {
    /*private void drawEditableBox(GuiGraphics g, int mouseX, int mouseY,*/
    //?}
                                 int x, int y, int w, int h, TargetItem item, boolean isActive) {
        int radius = Math.max(2, Math.min(8, Math.min(w, h) / 2));
        boolean hovered = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;

        GlassThemeRenderer.drawRoundedRect(g, x, y, w, h, radius,
            isActive ? 0x521C1B30 : (hovered ? 0x4218172A : 0x32121220));
        GlassThemeRenderer.drawRoundedBorder(g, x, y, w, h, radius,
            isActive ? 0xFFFFFFFF : item.accentArgb());

        if ("chat".equals(item.id())) {
            PyLiveHudOverlay.renderChatPreview(g, font, new HudWidget.Rect(x + 3, y + 16, Math.max(40, w - 6), Math.max(20, h - 20)));
        }

        String title = item.label() + " (" + w + "x" + h + " • S" + getOverlayScale(PyLiveConfig.get(), item.id()) + ")";
        PyLiveFont.drawScaled(g, font, PyLiveFont.clipScaled(font, title, Math.max(24, w - 12), true, 2),
            x + 6, y + 4, 0xFFFFFFFF, true, true, 2);

        g.fill(x + w - 2, y + h / 2 - 8, x + w + 1, y + h / 2 + 8, 0xAAFFFFFF);
        g.fill(x + w / 2 - 8, y + h - 2, x + w / 2 + 8, y + h + 1, 0xAAFFFFFF);

        drawHandleDot(g, x + w, y + h, mouseX, mouseY, isActive && activeHandle == Handle.SE, true);
        drawHandleDot(g, x, y, mouseX, mouseY, isActive && activeHandle == Handle.NW, false);
        drawHandleDot(g, x + w, y, mouseX, mouseY, isActive && activeHandle == Handle.NE, false);
        drawHandleDot(g, x, y + h, mouseX, mouseY, isActive && activeHandle == Handle.SW, false);
    }

    //? if >=26.2 {
    private static void drawHandleDot(GuiGraphicsExtractor g, int cx, int cy, int mx, int my,
    //?} else {
    /*private static void drawHandleDot(GuiGraphics g, int cx, int cy, int mx, int my,*/
    //?}
                                      boolean draggingThis, boolean primary) {
        boolean hov = near(mx, my, cx, cy) || draggingThis;
        int r = primary ? (hov ? 5 : 4) : (hov ? 4 : 3);
        int col = draggingThis ? 0xFFFFFFFF : (primary ? (hov ? 0xFFFF6961 : 0xFFFF3B30) : (hov ? 0xFFFF9F0A : 0xCCA896FF));
        GlassThemeRenderer.drawRoundedRect(g, cx - r, cy - r, r * 2, r * 2, r, col);
        GlassThemeRenderer.drawRoundedBorder(g, cx - r, cy - r, r * 2, r * 2, r, 0xEEFFFFFF);
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    @Override
    public void onClose() {
        if (dirty) {
            PyLiveConfig.save();
            dirty = false;
        }
        if (minecraft != null) {
            McUiCompat.setScreen(minecraft, parent);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }
}
