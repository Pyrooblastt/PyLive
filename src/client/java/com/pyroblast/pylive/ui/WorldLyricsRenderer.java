/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * PyLive Mod - Copyright (C) 2026 Pyrooblastt
 * Adapted from DangoMusic by Sorihiko (https://github.com/Sorihiko/DangoMusic),
 * originally licensed under GPL-3.0. Modified for PyLive (2026).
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
import com.pyroblast.pylive.music.LyricsManager;
import com.pyroblast.pylive.music.YtDlpMusicManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

//? if >=26.3 {
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.backend.opengl.GlTextureView;
import net.minecraft.client.gui.font.TextRenderable;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import java.nio.FloatBuffer;
//?} else if >=26.2 {
/*import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.opengl.GlTextureView;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.font.TextRenderable;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;
import java.nio.FloatBuffer;*/
//?} else {
/*import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;*/
//?}

import java.awt.Color;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * True 3D World-Space Lyrics Renderer (DangoMusic-style floating lyrics in terrain/sky).
 * Supports MC 1.21.11, 26.2, and 26.3 via Stonecutter preprocessor guards.
 * Features:
 * - 3D Layout Modes: Unified (1 spot), Per-Word 1-by-1 (each word spawns at a fresh 3D angle & transitions out),
 *   and Scattered (whole line split across multiple 3D positions)
 * - 3D Transition Animations: Smooth Rise, Drop Fall, Drop Fade (Runtuh ke kiri/kanan), Blur Fade, Bounce Pop, Slide Side, Zoom Burst
 * - Wiggle Modes: OFF, All Lyrics, or Active Word Only
 * - Critical-damped spring Stay-On-Screen camera follow + RGB/Rainbow/Aurora/Theme colors + Deep Glow
 * - Guaranteed proportional word spacing across all custom TTF and Minecraft pixel fonts
 */
public final class WorldLyricsRenderer {
    private static final double SPRING = 11.0;
    private static final double GROUND_MARGIN = 1.2;
    private static final int FONT_SCALE_LEVEL = 4;

    private static final class FloatingLine {
        final List<String> lines;
        final long startMs;
        final long appearDelayMs;
        final long endDelayMs;
        final long revealMs;
        final long[] charTimes;
        final long[] charEndTimes;
        final boolean scatteredPiece;
        final int slideDir;
        double x, y, z;
        float yaw, pitch;
        double vYaw = 0.0, vPitch = 0.0;
        long fadeStartNanos = 0L;
        boolean immediateFade = false;
        long resumedAtNanos = 0L;
        boolean shown = false;

        FloatingLine(List<String> lines, long startMs, long appearDelayMs, long endDelayMs, long revealMs,
                     double x, double y, double z, float yaw, float pitch,
                     long[] charTimes, long[] charEndTimes,
                     boolean scatteredPiece, int slideDir) {
            this.lines = lines;
            this.startMs = startMs;
            this.appearDelayMs = appearDelayMs;
            this.endDelayMs = endDelayMs;
            this.revealMs = revealMs;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
            this.charTimes = charTimes;
            this.charEndTimes = charEndTimes;
            this.scatteredPiece = scatteredPiece;
            this.slideDir = slideDir;
        }
    }

    private record WordChunk(String text, long appearDelayMs, long endDelayMs) {}
    private record GlyphDraw(String ch, float x, float y, float alpha, int index, int rgb, float pop, boolean activeWord) {}
    private record AnimState(float alphaMul, float offX, float offY, float scale, float blurRadius,
                             boolean exiting, float exitT, int collapseDir) {}

    private static final Random RNG = new Random();
    private static final Matrix4f WORLD_PROJECTION = new Matrix4f();
    private static volatile boolean hasProjection = false;

    private static String currentTrackKey = null;
    private static int lastLineIndex = -1;
    private static int lastWordIndex = -1;
    private static long currentLineStartMs = 0L;
    private static List<WordChunk> currentLineChunks = List.of();
    private static int lastWordSlot = -1;
    private static PyLiveConfig.LyricsWorldLayout lastLayout = null;
    private static boolean wasPaused = false;
    private static int lineSpawnCounter = 0;
    private static final List<FloatingLine> activeLines = new ArrayList<>();
    private static final List<FloatingLine> fading = new ArrayList<>();

    private static long keepNanos = 0L;
    private static double lastCamX = Double.NaN;
    private static double lastCamY = 0.0;
    private static double lastCamZ = 0.0;
    private static double groundFloor = Double.NaN;

    private static long nightNanos = 0L;
    private static float nightLevel = -1f;

    private WorldLyricsRenderer() {}

    public static void captureWorldProjection(Matrix4fc proj) {
        if (proj != null) {
            WORLD_PROJECTION.set(proj);
            hasProjection = true;
        }
    }

    public static void reset() {
        currentTrackKey = null;
        lastLineIndex = -1;
        lastWordIndex = -1;
        currentLineStartMs = 0L;
        currentLineChunks = List.of();
        lastWordSlot = -1;
        lastLayout = null;
        wasPaused = false;
        activeLines.clear();
        fading.clear();
        lastCamX = Double.NaN;
        groundFloor = Double.NaN;
    }

    public static void renderWorldLyrics() {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!cfg.lyricsOverlayEnabled || cfg.lyricsDisplayStyle != PyLiveConfig.LyricsDisplayStyle.FLOATING_3D) {
            if (!activeLines.isEmpty() || !fading.isEmpty()) reset();
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            reset();
            return;
        }

        LyricsManager.ActiveSnapshot snap = LyricsManager.getActiveSnapshot();
        if (snap == null || snap.track() == null) {
            fadeAllActive(true);
            currentTrackKey = null;
            lastLineIndex = -1;
            lastWordIndex = -1;
            currentLineChunks = List.of();
            drawRemainingFading(mc, cfg);
            return;
        }

        String trackKey = snap.track().cacheKey;
        if (!trackKey.equals(currentTrackKey)) {
            currentTrackKey = trackKey;
            fadeAllActive(true);
            lastLineIndex = -1;
            lastWordIndex = -1;
            currentLineChunks = List.of();
            wasPaused = false;
        }

        PyLiveConfig.LyricsWorldLayout curLayout = cfg.lyricsWorldLayout != null
            ? cfg.lyricsWorldLayout : PyLiveConfig.LyricsWorldLayout.UNIFIED;
        boolean layoutChanged = (lastLayout != null && lastLayout != curLayout);
        lastLayout = curLayout;

        boolean paused = YtDlpMusicManager.isPaused();
        int idx = snap.activeIndex();
        if (paused) {
            fadeAllActive(true);
            lastLineIndex = idx;
            lastWordIndex = -1;
            wasPaused = true;
        } else if (idx != lastLineIndex || wasPaused || layoutChanged) {
            boolean resumed = wasPaused && idx == lastLineIndex && !layoutChanged;
            wasPaused = false;
            lastLineIndex = idx;
            lastWordIndex = -1;
            currentLineChunks = List.of();
            fadeAllActive(layoutChanged);
            if (idx >= 0 && snap.current() != null && snap.current().text() != null && !snap.current().text().isBlank()) {
                long nextMs = snap.next() != null ? snap.next().timeMs() : (snap.current().timeMs() + 5000L);
                currentLineStartMs = snap.current().timeMs();
                if (curLayout == PyLiveConfig.LyricsWorldLayout.PER_WORD) {
                    currentLineChunks = buildWordChunks(snap.current(), nextMs);
                    updatePerWordActive(mc, cfg, snap.posMs(), resumed);
                } else {
                    List<FloatingLine> spawned = (curLayout == PyLiveConfig.LyricsWorldLayout.SCATTERED)
                        ? spawnScatteredLines(mc, cfg, snap.current(), nextMs)
                        : spawnUnifiedLines(mc, cfg, snap.current(), nextMs);
                    long nowNanos = System.nanoTime();
                    for (FloatingLine fl : spawned) {
                        if (resumed) fl.resumedAtNanos = nowNanos;
                        activeLines.add(fl);
                    }
                }
            }
        } else if (curLayout == PyLiveConfig.LyricsWorldLayout.PER_WORD && !currentLineChunks.isEmpty()) {
            updatePerWordActive(mc, cfg, snap.posMs(), false);
        }

        if (activeLines.isEmpty() && fading.isEmpty()) return;

        if (!cfg.lyricsTextFlash) {
            keepOnScreen(mc, cfg);
        }

        renderAll(mc, cfg, snap.posMs());
    }

    /**
     * In PER_WORD layout, tracks which word is currently being sung and spawns each word
     * one-by-one at a fresh 3D position while smoothly transitioning out the previous word.
     */
    private static void updatePerWordActive(Minecraft mc, PyLiveConfig cfg, long posMs, boolean resumed) {
        if (currentLineChunks.isEmpty()) return;
        long lineElapsed = Math.max(0L, posMs - currentLineStartMs);
        int targetWord = 0;
        for (int i = 0; i < currentLineChunks.size(); i++) {
            if (lineElapsed >= currentLineChunks.get(i).appearDelayMs()) {
                targetWord = i;
            } else {
                break;
            }
        }
        if (targetWord != lastWordIndex) {
            lastWordIndex = targetWord;
            fadeAllActive(false);
            WordChunk wc = currentLineChunks.get(targetWord);
            FloatingLine piece = spawnSinglePerWordPiece(mc, cfg, wc, currentLineStartMs);
            if (piece != null) {
                if (resumed) piece.resumedAtNanos = System.nanoTime();
                activeLines.add(piece);
            }
        }
    }

    private static FloatingLine spawnSinglePerWordPiece(Minecraft mc, PyLiveConfig cfg, WordChunk chunk, long lineStartMs) {
        if (chunk == null || chunk.text() == null || chunk.text().isBlank()) return null;
        Vec3 camPos = cameraPosition(mc);
        float camYaw = cameraYRot(mc);
        float camPitch = cameraXRot(mc);

        double baseDist = Math.clamp(cfg.lyricsWorldDistance, 2.5f, 16.0f);
        float hSpread = Math.max(18f, Math.clamp(cfg.lyricsWorldSpread, 0f, 60f));
        float vSpread = Math.clamp(hSpread * 0.48f, 8f, 16f);

        // Curated left / right / upper / lower / center-offset positions so consecutive words jump cleanly
        float[][] slots = {
            {-0.80f, -0.35f},
            { 0.80f, -0.15f},
            {-0.45f,  0.38f},
            { 0.55f, -0.60f},
            {-0.75f,  0.22f},
            { 0.72f,  0.40f},
            { 0.05f, -0.72f},
            {-0.25f, -0.50f},
            { 0.32f,  0.28f}
        };

        // Pick a slot on the opposite side / different region from the previous word
        int slotIdx = RNG.nextInt(slots.length);
        if (lastWordSlot >= 0) {
            float prevSign = Math.signum(slots[lastWordSlot][0]);
            for (int tries = 0; tries < 8; tries++) {
                int cand = RNG.nextInt(slots.length);
                if (cand != lastWordSlot && (prevSign == 0f || Math.signum(slots[cand][0]) != prevSign || tries >= 5)) {
                    slotIdx = cand;
                    break;
                }
            }
        }
        lastWordSlot = slotIdx;

        float yawOff = slots[slotIdx][0] * hSpread + (RNG.nextFloat() * 2f - 1f) * 3.5f;
        float pitchOff = slots[slotIdx][1] * vSpread - 3.0f + (RNG.nextFloat() * 2f - 1f) * 2.5f;
        double d = Math.clamp(baseDist + (RNG.nextDouble() * 1.1 - 0.55), 2.5, 16.0);

        float yaw = camYaw + yawOff;
        float pitch = Math.clamp(camPitch + pitchOff, -60f, 30f);
        if (cfg.lyricsWorldAboveGround) {
            float maxP = (float) Math.toDegrees(Math.asin(Math.clamp(GROUND_MARGIN / d, 0.0, 1.0)));
            pitch = Math.min(pitch, maxP);
        }

        double yr = Math.toRadians(yaw);
        double pr = Math.toRadians(pitch);
        double dx = -Math.sin(yr) * Math.cos(pr);
        double dy = -Math.sin(pr);
        double dz = Math.cos(yr) * Math.cos(pr);

        int slideDir = yawOff < 0f ? -1 : 1;
        return new FloatingLine(
            List.of(chunk.text()), lineStartMs, chunk.appearDelayMs(), chunk.endDelayMs(), 160L,
            camPos.x + dx * d, camPos.y + dy * d, camPos.z + dz * d,
            yaw, pitch, new long[0], new long[0], true, slideDir
        );
    }

    private static void drawRemainingFading(Minecraft mc, PyLiveConfig cfg) {
        if (fading.isEmpty()) return;
        renderAll(mc, cfg, 0L);
    }

    private static void fadeAllActive(boolean immediate) {
        long now = System.nanoTime();
        if (immediate && !fading.isEmpty()) {
            for (FloatingLine f : fading) {
                if (!f.immediateFade) {
                    f.immediateFade = true;
                    f.fadeStartNanos = now;
                }
            }
        }
        if (activeLines.isEmpty()) return;
        for (FloatingLine f : activeLines) {
            if (!f.scatteredPiece || f.shown) {
                f.fadeStartNanos = now;
                f.immediateFade = immediate;
                fading.add(f);
            }
        }
        activeLines.clear();
        // Keep fading list bounded so long hold intervals in fast songs stay smooth
        while (fading.size() > 24) {
            FloatingLine oldest = fading.get(0);
            if (!oldest.immediateFade) {
                oldest.immediateFade = true;
                oldest.fadeStartNanos = now;
                break;
            }
            fading.remove(0);
        }
    }

    private static List<FloatingLine> spawnUnifiedLines(Minecraft mc, PyLiveConfig cfg, LyricsManager.LyricLine line, long nextMs) {
        String raw = PyLiveFont.sanitizeForFont(line.text()).trim();
        if (raw.isEmpty()) return List.of();

        Font font = mc.font;
        List<String> wrapped = wrapText(font, raw, cfg.lyricsWorldFont, 210);
        if (wrapped.isEmpty()) wrapped = List.of(raw);

        int chars = 0;
        for (String l : wrapped) chars += l.length();
        long lineDur = Math.max(400L, nextMs - line.timeMs());
        long reveal = Math.min(Math.max(250L, chars * 55L), (long) (lineDur * 0.6));
        long[][] timing = buildCharTimingRanges(line, nextMs);
        long[] ct = timing[0];
        long[] cet = timing[1];

        Vec3 camPos = cameraPosition(mc);
        float camYaw = cameraYRot(mc);
        float camPitch = cameraXRot(mc);

        double d = Math.clamp(cfg.lyricsWorldDistance, 2.5f, 16.0f);
        float yaw;
        float pitch;
        if (cfg.lyricsTextFlash) {
            yaw = camYaw;
            pitch = camPitch;
        } else {
            float spread = Math.clamp(cfg.lyricsWorldSpread, 0f, 60f);
            yaw = camYaw + (RNG.nextFloat() * 2f - 1f) * spread;
            pitch = Math.clamp(camPitch - 3f - RNG.nextFloat() * 10f, -60f, 30f);
            if (cfg.lyricsWorldAboveGround) {
                float maxP = (float) Math.toDegrees(Math.asin(Math.clamp(GROUND_MARGIN / d, 0.0, 1.0)));
                pitch = Math.min(pitch, maxP);
            }
        }

        double yr = Math.toRadians(yaw);
        double pr = Math.toRadians(pitch);
        double dx = -Math.sin(yr) * Math.cos(pr);
        double dy = -Math.sin(pr);
        double dz = Math.cos(yr) * Math.cos(pr);

        int slideDir = ((lineSpawnCounter++) % 2 == 0) ? -1 : 1;
        return List.of(new FloatingLine(
            wrapped, line.timeMs(), 0L, lineDur, reveal,
            camPos.x + dx * d, camPos.y + dy * d, camPos.z + dz * d,
            yaw, pitch, ct, cet, false, slideDir
        ));
    }

    /**
     * Spawns each word of the lyric line at distinct 3D positions (left / right / upper / lower / depth)
     * around the player's current facing angle, revealing each piece on cue and keeping the line together until it ends.
     */
    private static List<FloatingLine> spawnScatteredLines(Minecraft mc, PyLiveConfig cfg, LyricsManager.LyricLine line, long nextMs) {
        List<WordChunk> chunks = buildWordChunks(line, nextMs);
        if (chunks.isEmpty()) return spawnUnifiedLines(mc, cfg, line, nextMs);

        Vec3 camPos = cameraPosition(mc);
        float camYaw = cameraYRot(mc);
        float camPitch = cameraXRot(mc);

        double baseDist = Math.clamp(cfg.lyricsWorldDistance, 2.5f, 16.0f);
        float hSpread = Math.max(18f, Math.clamp(cfg.lyricsWorldSpread, 0f, 60f));
        float vSpread = Math.clamp(hSpread * 0.52f, 9f, 18f);

        float[][] slotTemplate = {
            {-0.78f, -0.42f},
            { 0.78f, -0.10f},
            {-0.32f,  0.42f},
            { 0.42f, -0.68f},
            {-0.85f,  0.22f},
            { 0.68f,  0.48f},
            { 0.04f, -0.82f},
            {-0.52f, -0.78f},
            { 0.88f, -0.52f},
            { 0.00f,  0.18f}
        };

        boolean mirror = ((lineSpawnCounter++) % 2 == 1) ^ RNG.nextBoolean();
        int startSlot = RNG.nextInt(slotTemplate.length);

        List<FloatingLine> out = new ArrayList<>(chunks.size());
        List<float[]> placedAngles = new ArrayList<>(chunks.size());

        for (int i = 0; i < chunks.size(); i++) {
            WordChunk chunk = chunks.get(i);
            float yawOff = 0f;
            float pitchOff = 0f;
            boolean found = false;

            for (int attempt = 0; attempt < 16; attempt++) {
                float[] baseSlot = slotTemplate[(startSlot + i + attempt) % slotTemplate.length];
                float sign = mirror ? -1f : 1f;
                float jYaw = (RNG.nextFloat() * 2f - 1f) * 4.5f;
                float jPitch = (RNG.nextFloat() * 2f - 1f) * 3.0f;
                float candYaw = Math.clamp(baseSlot[0] * sign * hSpread + jYaw, -hSpread * 1.05f, hSpread * 1.05f);
                float candPitch = Math.clamp(baseSlot[1] * vSpread - 4.0f + jPitch, -vSpread - 6f, vSpread * 0.75f);

                boolean collides = false;
                for (float[] used : placedAngles) {
                    double dyw = (candYaw - used[0]) * 0.82;
                    double dpt = (candPitch - used[1]) * 1.15;
                    if (Math.hypot(dyw, dpt) < 10.5) {
                        collides = true;
                        break;
                    }
                }
                if (!collides) {
                    yawOff = candYaw;
                    pitchOff = candPitch;
                    found = true;
                    break;
                }
            }
            if (!found) {
                float side = (i % 2 == 0 ? -1f : 1f) * (mirror ? -1f : 1f);
                yawOff = side * (hSpread * (0.45f + 0.45f * RNG.nextFloat()));
                pitchOff = -4f + (RNG.nextFloat() * 2f - 1f) * vSpread * 0.85f;
            }
            placedAngles.add(new float[]{yawOff, pitchOff});

            double d = Math.clamp(baseDist + (RNG.nextDouble() * 1.2 - 0.6), 2.5, 16.0);
            float yaw = camYaw + yawOff;
            float pitch = Math.clamp(camPitch + pitchOff, -62f, 32f);
            if (cfg.lyricsWorldAboveGround) {
                float maxP = (float) Math.toDegrees(Math.asin(Math.clamp(GROUND_MARGIN / d, 0.0, 1.0)));
                pitch = Math.min(pitch, maxP);
            }

            double yr = Math.toRadians(yaw);
            double pr = Math.toRadians(pitch);
            double dx = -Math.sin(yr) * Math.cos(pr);
            double dy = -Math.sin(pr);
            double dz = Math.cos(yr) * Math.cos(pr);

            int slideDir = yawOff < 0f ? -1 : 1;
            out.add(new FloatingLine(
                List.of(chunk.text()), line.timeMs(), chunk.appearDelayMs(), chunk.endDelayMs(), 180L,
                camPos.x + dx * d, camPos.y + dy * d, camPos.z + dz * d,
                yaw, pitch, new long[0], new long[0], true, slideDir
            ));
        }
        return out;
    }

    private static List<WordChunk> buildWordChunks(LyricsManager.LyricLine line, long nextMs) {
        long lineDur = Math.max(350L, nextMs - line.timeMs());
        List<WordChunk> chunks = new ArrayList<>();
        if (line.hasWords()) {
            List<LyricsManager.LyricWord> ws = line.words();
            for (int i = 0; i < ws.size(); i++) {
                LyricsManager.LyricWord w = ws.get(i);
                String wt = PyLiveFont.sanitizeForFont(w.text()).trim();
                if (wt.isEmpty()) continue;
                long delay = Math.max(0L, w.startMs() - line.timeMs());
                long endDelay = Math.max(delay + 120L, (w.startMs() + Math.max(120L, w.durMs())) - line.timeMs());
                if (isPurePunctuation(wt) && !chunks.isEmpty()) {
                    WordChunk prev = chunks.get(chunks.size() - 1);
                    chunks.set(chunks.size() - 1, new WordChunk(prev.text() + wt, prev.appearDelayMs(), Math.max(prev.endDelayMs(), endDelay)));
                } else {
                    chunks.add(new WordChunk(wt, delay, endDelay));
                }
            }
        }
        if (chunks.isEmpty()) {
            String raw = PyLiveFont.sanitizeForFont(line.text()).trim();
            if (raw.isEmpty()) return chunks;
            List<String> toks = new ArrayList<>();
            if (raw.indexOf(' ') >= 0) {
                for (String part : raw.split("\\s+")) {
                    if (!part.isBlank()) toks.add(part.trim());
                }
            } else {
                toks.addAll(splitWords(raw));
            }
            double span = Math.min(lineDur * 0.80, toks.size() * 380.0);
            for (int i = 0; i < toks.size(); i++) {
                long delay = (long) (span * i / Math.max(1, toks.size()));
                long nextDelay = (i + 1 < toks.size())
                    ? (long) (span * (i + 1) / Math.max(1, toks.size()))
                    : lineDur;
                String t = toks.get(i);
                if (isPurePunctuation(t) && !chunks.isEmpty()) {
                    WordChunk prev = chunks.get(chunks.size() - 1);
                    chunks.set(chunks.size() - 1, new WordChunk(prev.text() + t, prev.appearDelayMs(), Math.max(prev.endDelayMs(), nextDelay)));
                } else {
                    chunks.add(new WordChunk(t, delay, Math.max(delay + 120L, nextDelay)));
                }
            }
        }
        // Normalize endDelay so each chunk stays active until the next chunk starts
        for (int i = 0; i < chunks.size(); i++) {
            WordChunk cur = chunks.get(i);
            long nextStart = (i + 1 < chunks.size()) ? chunks.get(i + 1).appearDelayMs() : lineDur;
            if (nextStart > cur.appearDelayMs()) {
                chunks.set(i, new WordChunk(cur.text(), cur.appearDelayMs(), nextStart));
            }
        }
        return chunks;
    }

    private static boolean isPurePunctuation(String s) {
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    private static long[][] buildCharTimingRanges(LyricsManager.LyricLine line, long nextMs) {
        List<Long> starts = new ArrayList<>();
        List<Long> ends = new ArrayList<>();
        long lineDur = Math.max(350L, nextMs - line.timeMs());
        if (line.hasWords()) {
            List<LyricsManager.LyricWord> ws = line.words();
            for (int wi = 0; wi < ws.size(); wi++) {
                LyricsManager.LyricWord w = ws.get(wi);
                long at = Math.max(0L, w.startMs() - line.timeMs());
                long end = (wi + 1 < ws.size())
                    ? Math.max(at + 100L, ws.get(wi + 1).startMs() - line.timeMs())
                    : Math.max(at + Math.max(150L, w.durMs()), lineDur);
                String wt = w.text() == null ? "" : w.text();
                for (int i = 0; i < wt.length(); i++) {
                    if (!Character.isWhitespace(wt.charAt(i))) {
                        starts.add(at);
                        ends.add(end);
                    }
                }
            }
        } else {
            List<String> toks = splitWords(line.text());
            double span = Math.min(lineDur * 0.78, toks.size() * 340.0);
            for (int i = 0; i < toks.size(); i++) {
                long at = (long) (span * i / Math.max(1, toks.size()));
                long end = (i + 1 < toks.size())
                    ? (long) (span * (i + 1) / Math.max(1, toks.size()))
                    : lineDur;
                String t = toks.get(i);
                for (int j = 0; j < t.length(); j++) {
                    starts.add(at);
                    ends.add(Math.max(at + 120L, end));
                }
            }
        }
        long[] sArr = new long[starts.size()];
        long[] eArr = new long[ends.size()];
        for (int i = 0; i < starts.size(); i++) {
            sArr[i] = starts.get(i);
            eArr[i] = ends.get(i);
        }
        return new long[][]{sArr, eArr};
    }

    private static List<String> splitWords(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        int cjk = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                if (sb.length() > 0) { out.add(sb.toString()); sb.setLength(0); cjk = 0; }
            } else if (c >= 0x2E80) {
                if (sb.length() > 0 && cjk == 0) { out.add(sb.toString()); sb.setLength(0); }
                sb.append(c);
                cjk++;
                if (cjk >= 2) { out.add(sb.toString()); sb.setLength(0); cjk = 0; }
            } else {
                if (cjk > 0) { out.add(sb.toString()); sb.setLength(0); cjk = 0; }
                sb.append(c);
            }
        }
        if (sb.length() > 0) out.add(sb.toString());
        return out;
    }

    /**
     * Returns the exact horizontal advance for a single glyph in 3D world space.
     * Guarantees a crisp, proportional word space across all custom TTF and Minecraft fonts.
     */
    private static float glyphAdvance(Font font, String ch, int cp, PyLiveConfig.LyricsWorldFont wf) {
        if (Character.isWhitespace(cp)) {
            float rawSpace = PyLiveFont.widthForWorldLyric(font, " ", wf, true, FONT_SCALE_LEVEL);
            float refW = PyLiveFont.widthForWorldLyric(font, "n", wf, true, FONT_SCALE_LEVEL);
            return Math.max(rawSpace, Math.max(4.5f, refW * 0.65f));
        }
        return Math.max(1f, PyLiveFont.widthForWorldLyric(font, ch, wf, true, FONT_SCALE_LEVEL));
    }

    private static float measureLineWidth(Font font, String line, PyLiveConfig.LyricsWorldFont wf) {
        if (line == null || line.isEmpty()) return 0f;
        float total = 0f;
        for (int i = 0; i < line.length(); ) {
            int cp = line.codePointAt(i);
            int cc = Character.charCount(cp);
            String ch = line.substring(i, i + cc);
            i += cc;
            total += glyphAdvance(font, ch, cp, wf);
        }
        return total;
    }

    private static List<String> wrapText(Font font, String text, PyLiveConfig.LyricsWorldFont wf, int maxWidth) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        int lastSpace = -1;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int cc = Character.charCount(cp);
            String ch = text.substring(i, i + cc);
            i += cc;
            sb.append(ch);
            if (" ".equals(ch)) lastSpace = sb.length() - 1;
            if (measureLineWidth(font, sb.toString(), wf) > maxWidth && sb.length() > 1) {
                if (lastSpace > 0) {
                    String line = sb.substring(0, lastSpace).trim();
                    if (!line.isEmpty()) out.add(line);
                    String rest = sb.substring(lastSpace + 1);
                    sb.setLength(0);
                    sb.append(rest);
                } else {
                    String line = sb.substring(0, sb.length() - cc).trim();
                    if (!line.isEmpty()) out.add(line);
                    sb.setLength(0);
                    sb.append(ch);
                }
                lastSpace = -1;
            }
        }
        String rem = sb.toString().trim();
        if (!rem.isEmpty()) out.add(rem);
        return out;
    }

    private static void keepOnScreen(Minecraft mc, PyLiveConfig cfg) {
        long now = System.nanoTime();
        double dt = keepNanos == 0L ? 0.016 : Math.clamp((now - keepNanos) / 1e9, 0.0, 0.1);
        keepNanos = now;

        if (!cfg.lyricsWorldStayOnScreen) {
            lastCamX = Double.NaN;
            return;
        }

        Vec3 cam = cameraPosition(mc);
        float viewYaw = cameraYRot(mc);
        float viewPitch = cameraXRot(mc);
        if (!Float.isFinite(viewYaw) || !Float.isFinite(viewPitch)) return;

        double carryX = 0.0, carryY = 0.0, carryZ = 0.0;
        if (!Double.isNaN(lastCamX) && dt > 0.0) {
            double mx = cam.x - lastCamX;
            double my = cam.y - lastCamY;
            double mz = cam.z - lastCamZ;
            double moved = Math.sqrt(mx * mx + my * my + mz * mz);
            if (moved < 50.0) {
                double carry = Math.clamp((moved / dt - 8.0) / 6.0, 0.0, 1.0);
                carryX = mx * carry;
                carryY = my * carry;
                carryZ = mz * carry;
            }
        }
        lastCamX = cam.x;
        lastCamY = cam.y;
        lastCamZ = cam.z;

        if (cfg.lyricsWorldAboveGround) {
            double target = cam.y - GROUND_MARGIN;
            if (Double.isNaN(groundFloor)) {
                groundFloor = target;
            } else {
                double tau = (target > groundFloor) ? 0.3 : 0.15;
                groundFloor += (target - groundFloor) * (1.0 - Math.exp(-dt / tau));
            }
        } else {
            groundFloor = Double.NaN;
        }

        double maxDist = cfg.lyricsWorldDistance * 2.0;
        double vHalf = mc.options.fov().get() / 2.0;
        double aspect = mc.getWindow().getWidth() / (double) Math.max(1, mc.getWindow().getHeight());
        double hHalf = Math.toDegrees(Math.atan(Math.tan(Math.toRadians(vHalf)) * aspect));
        double worldS = 0.03 * cfg.lyricsWorldScale * (cfg.lyricsWorldDistance / 6.5);

        for (FloatingLine f : activeLines) {
            followSpring(mc.font, cfg, f, cam, viewYaw, viewPitch, carryX, carryY, carryZ, maxDist, hHalf, vHalf, worldS, dt);
        }
        for (FloatingLine f : fading) {
            followSpring(mc.font, cfg, f, cam, viewYaw, viewPitch, carryX, carryY, carryZ, maxDist, hHalf, vHalf, worldS, dt);
        }
    }

    private static void followSpring(Font font, PyLiveConfig cfg, FloatingLine f, Vec3 cam, float viewYaw, float viewPitch,
                                     double carryX, double carryY, double carryZ, double maxDist,
                                     double hHalf, double vHalf, double worldS, double dt) {
        f.x += carryX;
        f.y += carryY;
        f.z += carryZ;
        double rx = f.x - cam.x;
        double ry = f.y - cam.y;
        double rz = f.z - cam.z;
        double len = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (len < 1e-4) return;
        if (len > maxDist) {
            double k = maxDist / len;
            rx *= k; ry *= k; rz *= k;
            len = maxDist;
            f.x = cam.x + rx;
            f.y = cam.y + ry;
            f.z = cam.z + rz;
        }

        float maxLineW = 36f;
        for (String l : f.lines) {
            maxLineW = Math.max(maxLineW, measureLineWidth(font, l, cfg.lyricsWorldFont));
        }
        double halfW = Math.toDegrees(Math.atan2(maxLineW * worldS / 2.0, len));
        double halfH = Math.toDegrees(Math.atan2(f.lines.size() * 11.0 * worldS / 2.0, len));
        double hLim = Math.max(0.0, hHalf - halfW - 2.0);
        double vLim = Math.max(0.0, vHalf - halfH - 2.0);

        double curYaw = Math.toDegrees(Math.atan2(-rx, rz));
        double curPitch = Math.toDegrees(Math.asin(Math.clamp(-ry / len, -1.0, 1.0)));
        double dYaw = wrapDegrees(curYaw - viewYaw);
        double dPitch = curPitch - viewPitch;

        double lowLim = vLim;
        if (!Double.isNaN(groundFloor)) {
            double floorPitch = Math.toDegrees(Math.asin(Math.clamp((cam.y - groundFloor) / len, -1.0, 1.0)));
            lowLim = Math.min(lowLim, floorPitch - viewPitch);
        }
        double tYaw = Math.clamp(dYaw, -hLim, hLim);
        double tPitch = (lowLim >= -vLim) ? Math.clamp(dPitch, -vLim, lowLim) : lowLim;

        double eYaw = dYaw - tYaw;
        double ePitch = dPitch - tPitch;
        if (eYaw == 0.0 && ePitch == 0.0 && Math.abs(f.vYaw) < 0.05 && Math.abs(f.vPitch) < 0.05) {
            f.vYaw = 0.0;
            f.vPitch = 0.0;
            return;
        }

        double moveYaw = 0.0;
        double movePitch = 0.0;
        double left = dt;
        while (left > 1e-6) {
            double h = Math.min(left, 1.0 / 240.0);
            left -= h;
            f.vYaw += (-SPRING * SPRING * (eYaw - moveYaw) - 2.0 * SPRING * f.vYaw) * h;
            f.vPitch += (-SPRING * SPRING * (ePitch - movePitch) - 2.0 * SPRING * f.vPitch) * h;
            moveYaw += f.vYaw * h;
            movePitch += f.vPitch * h;
        }

        double newYaw = curYaw + moveYaw;
        double newPitch = Math.clamp(curPitch + movePitch, -89.0, 89.0);
        double yr = Math.toRadians(newYaw);
        double pr = Math.toRadians(newPitch);
        f.x = cam.x - Math.sin(yr) * Math.cos(pr) * len;
        f.y = cam.y - Math.sin(pr) * len;
        f.z = cam.z + Math.cos(yr) * Math.cos(pr) * len;
        f.yaw = (float) (f.yaw + wrapDegrees(newYaw - curYaw));
        f.pitch = (float) Math.clamp(f.pitch + (newPitch - curPitch), -90.0, 90.0);
    }

    private static double wrapDegrees(double d) {
        double v = d % 360.0;
        if (v >= 180.0) v -= 360.0;
        if (v < -180.0) v += 360.0;
        return v;
    }

    private static float nightGlowFactor(Minecraft mc, PyLiveConfig cfg) {
        float target = 1f;
        if (cfg.lyricsGlowNightOnly && mc.level != null) {
            target = mc.level.getSkyDarken() >= 4 ? 1f : 0f;
        }
        long now = System.nanoTime();
        if (nightLevel < 0f) nightLevel = target;
        float dt = nightNanos == 0L ? 0f : (float) Math.clamp((now - nightNanos) / 1e9, 0.0, 0.1);
        nightNanos = now;
        nightLevel += (target - nightLevel) * (1f - (float) Math.exp(-dt / 0.8f));
        return nightLevel;
    }

    private static int resolveCharRgb(PyLiveConfig cfg, float centerPx, float lineW, float rainbowPhase, int themeAccentRgb) {
        float u = lineW > 0f ? Math.clamp((centerPx + lineW * 0.5f) / lineW, 0f, 1f) : 0.5f;
        PyLiveConfig.LyricsColorMode mode = cfg.lyricsColorMode != null ? cfg.lyricsColorMode : PyLiveConfig.LyricsColorMode.THEME;
        return switch (mode) {
            case RAINBOW -> {
                float hue = ((u * 0.6f + rainbowPhase) % 1f + 1f) % 1f;
                yield Color.HSBtoRGB(hue, 0.58f, 1f) & 0xFFFFFF;
            }
            case AURORA -> {
                float p = ((u * 0.55f + rainbowPhase * 0.7f) % 1f + 1f) % 1f;
                int c1 = 0x5CE1E6, c2 = 0x9E7BFF, c3 = 0xFF6EC7, c4 = 0x4DF0B8;
                float s = p * 4f;
                int idx = (int) Math.floor(s) % 4;
                float t = s - (float) Math.floor(s);
                int a = switch (idx) { case 0 -> c1; case 1 -> c2; case 2 -> c3; default -> c4; };
                int b = switch (idx) { case 0 -> c2; case 1 -> c3; case 2 -> c4; default -> c1; };
                yield mixRgb(a, b, t);
            }
            case CUSTOM -> cfg.lyricsCustomTextRgb & 0xFFFFFF;
            case THEME -> cfg.lyricsFollowMainTheme ? (themeAccentRgb & 0xFFFFFF) : (cfg.lyricsCustomTextRgb & 0xFFFFFF);
        };
    }

    private static int mixRgb(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (Math.clamp(r, 0, 255) << 16) | (Math.clamp(g, 0, 255) << 8) | Math.clamp(bl, 0, 255);
    }

    private static float hashRand(int k, long frame, int salt, int seed) {
        int h = k * 73856093 ^ (int) (frame * 19349663L) ^ (salt * 83492791) ^ seed;
        h ^= (h >>> 13);
        h *= 0x5bd1e995;
        h ^= (h >>> 15);
        return (h & 0xFFFF) / 32767.5f - 1f;
    }

    private static float smoothstep(float t) {
        float c = Math.clamp(t, 0f, 1f);
        return c * c * (3f - 2f * c);
    }

    private static float easeOutCubic(float t) {
        float c = 1f - Math.clamp(t, 0f, 1f);
        return 1f - c * c * c;
    }

    private static float easeOutBounceScale(float t) {
        float c = Math.clamp(t, 0f, 1f);
        float decay = (float) Math.exp(-5.2 * c);
        return 1f - 0.70f * decay * (float) Math.cos(c * Math.PI * 2.4);
    }

    private static AnimState computeEnterAnim(PyLiveConfig.LyricsWorldAnim anim, float enterT, int slideDir) {
        float t = Math.clamp(enterT, 0f, 1f);
        if (t >= 0.999f) return new AnimState(1f, 0f, 0f, 1f, 0f, false, 0f, slideDir);
        return switch (anim) {
            case SMOOTH -> {
                float e = smoothstep(t);
                yield new AnimState(e, 0f, (1f - e) * 6f, 1f, 0f, false, 0f, slideDir);
            }
            case DROP -> {
                float e = easeOutCubic(t);
                float settle = (float) Math.sin(t * Math.PI) * (1f - t) * 2.5f;
                yield new AnimState(Math.clamp(t * 2.4f, 0f, 1f), 0f, -(1f - e) * 22f + settle, 1f, 0f, false, 0f, slideDir);
            }
            case DROP_COLLAPSE -> {
                float e = easeOutCubic(t);
                yield new AnimState(Math.clamp(t * 2.5f, 0f, 1f), -slideDir * (1f - e) * 10f, -(1f - e) * 16f, 1f, 0f, false, 0f, slideDir);
            }
            case BLUR -> {
                float e = easeOutCubic(t);
                yield new AnimState(smoothstep(t), 0f, (1f - e) * 2.5f, 1f + (1f - e) * 0.14f, (1f - e) * 4.2f, false, 0f, slideDir);
            }
            case BOUNCE -> {
                float hop = (float) (-Math.sin(t * Math.PI) * (1f - t) * 9.0f);
                yield new AnimState(Math.clamp(t * 3.0f, 0f, 1f), 0f, hop, easeOutBounceScale(t), 0f, false, 0f, slideDir);
            }
            case SLIDE -> {
                float e = easeOutCubic(t);
                yield new AnimState(smoothstep(t), slideDir * (1f - e) * 28f, 0f, 1f, 0f, false, 0f, slideDir);
            }
            case ZOOM -> {
                float e = easeOutCubic(t);
                yield new AnimState(smoothstep(t), 0f, 0f, 1.65f - 0.65f * e, 0f, false, 0f, slideDir);
            }
        };
    }

    private static AnimState computeExitAnim(PyLiveConfig.LyricsWorldAnim anim, float exitT, int slideDir) {
        float t = Math.clamp(exitT, 0f, 1f);
        float a = Math.clamp(1f - t, 0f, 1f);
        return switch (anim) {
            case SMOOTH -> new AnimState(a, 0f, -t * 14f, 1f, 0f, true, t, slideDir);
            case DROP -> new AnimState(Math.clamp(1f - t * 1.1f, 0f, 1f), 0f, t * t * 32f, 1f - t * 0.08f, 0f, true, t, slideDir);
            case DROP_COLLAPSE -> new AnimState(a, 0f, 0f, 1f, 0f, true, t, slideDir);
            case BLUR -> new AnimState(a, 0f, -t * 3f, 1f + t * t * 0.16f, t * 5.0f, true, t, slideDir);
            case BOUNCE -> {
                float sc = t < 0.25f
                    ? (1f + (t / 0.25f) * 0.16f)
                    : Math.max(0.25f, 1.16f - ((t - 0.25f) / 0.75f) * 0.90f);
                yield new AnimState(a, 0f, t * 6f, sc, 0f, true, t, slideDir);
            }
            case SLIDE -> new AnimState(a, -slideDir * t * t * 34f, 0f, 1f, 0f, true, t, slideDir);
            case ZOOM -> new AnimState(a, 0f, 0f, 1f + t * t * 0.65f, 0f, true, t, slideDir);
        };
    }

    private static void renderAll(Minecraft mc, PyLiveConfig cfg, long songNowMs) {
        Vec3 cam = cameraPosition(mc);
        float camXRot = cameraXRot(mc);
        float camYRot = cameraYRot(mc);

        Matrix4f basePose = new Matrix4f()
            .rotateX((float) Math.toRadians(camXRot))
            .rotateY((float) Math.toRadians(camYRot + 180.0));

        float rainbowPhase = (float) ((System.nanoTime() / 1_000_000_000.0 * 0.25) % 1.0);
        int themeAccent = (cfg.uiTheme != null ? cfg.uiTheme : PyLiveConfig.UiTheme.LIQUID_LAVENDER).borderAccentRgb & 0xFFFFFF;
        float glowAmt = cfg.lyricsGlowEnabled ? Math.clamp(cfg.lyricsGlowStrength, 0f, 1.5f) * nightGlowFactor(mc, cfg) : 0f;
        int customGlowRgb = cfg.lyricsCustomGlowColor ? (cfg.lyricsGlowColorRgb & 0xFFFFFF) : -1;
        PyLiveConfig.LyricsWorldAnim worldAnim = cfg.lyricsWorldAnim != null
            ? cfg.lyricsWorldAnim : PyLiveConfig.LyricsWorldAnim.SMOOTH;

        List<FloatingLine> toDraw = new ArrayList<>();
        List<AnimState> states = new ArrayList<>();

        long nowNanos = System.nanoTime();
        long holdNanos = (long) (Math.clamp(cfg.lyricsWorldPrevHoldSec, 0f, 10.0f) * 1_000_000_000.0);
        Iterator<FloatingLine> it = fading.iterator();
        while (it.hasNext()) {
            FloatingLine f = it.next();
            long elapsedFade = nowNanos - f.fadeStartNanos;
            long effHold = f.immediateFade ? 0L : holdNanos;
            if (elapsedFade < effHold) {
                toDraw.add(f);
                states.add(new AnimState(1f, 0f, 0f, 1f, 0f, false, 0f, f.slideDir));
                continue;
            }
            float durNanos = (worldAnim == PyLiveConfig.LyricsWorldAnim.DROP_COLLAPSE) ? 5.2e8f : 4.2e8f;
            float t = (elapsedFade - effHold) / durNanos;
            if (t >= 1f) {
                it.remove();
                continue;
            }
            toDraw.add(f);
            states.add(computeExitAnim(worldAnim, t, f.slideDir));
        }

        for (FloatingLine f : activeLines) {
            long localElapsed = songNowMs - (f.startMs + f.appearDelayMs);
            if (f.scatteredPiece && localElapsed < 0L) {
                continue; // Not sung yet
            }
            float enterT;
            if (f.resumedAtNanos != 0L) {
                enterT = Math.clamp((nowNanos - f.resumedAtNanos) / 3.0e8f, 0f, 1f);
            } else {
                long effElapsed = Math.max(0L, localElapsed);
                enterT = Math.clamp(effElapsed / 300f, 0f, 1f);
            }
            f.shown = true;
            toDraw.add(f);
            states.add(computeEnterAnim(worldAnim, enterT, f.slideDir));
        }
        if (toDraw.isEmpty()) return;

        //? if >=26.2 {
        beginGlWorldPass(mc);
        try {
        //?}
        for (int idx = 0; idx < toDraw.size(); idx++) {
            FloatingLine f = toDraw.get(idx);
            AnimState st = states.get(idx);
            if (st.alphaMul() <= 0.01f && !(st.exiting() && worldAnim == PyLiveConfig.LyricsWorldAnim.DROP_COLLAPSE)) continue;

            double rx = f.x - cam.x;
            double ry = f.y - cam.y;
            double rz = f.z - cam.z;
            double len = Math.sqrt(rx * rx + ry * ry + rz * rz);

            double minD = cfg.lyricsWorldDistance * 0.6;
            if (cfg.lyricsWorldKeepAway && len > 1e-4 && len < minD) {
                double k = minD / len;
                rx *= k; ry *= k; rz *= k;
                f.x = cam.x + rx;
                f.y = cam.y + ry;
                f.z = cam.z + rz;
                len = minD;
            }

            float yaw, pitch;
            if (cfg.lyricsWorldFacePlayer && len > 1e-4) {
                yaw = (float) Math.toDegrees(Math.atan2(-rx, rz));
                pitch = (float) Math.toDegrees(Math.atan2(-ry, Math.sqrt(rx * rx + rz * rz)));
            } else {
                yaw = f.yaw;
                pitch = f.pitch;
            }

            float worldS = 0.03f * cfg.lyricsWorldScale * (cfg.lyricsWorldDistance / 6.5f);
            Matrix4f linePose = new Matrix4f(basePose)
                .translate((float) rx, (float) ry, (float) rz)
                .rotateY((float) Math.toRadians(-yaw))
                .rotateX((float) Math.toRadians(pitch))
                .scale(-worldS, -worldS, worldS)
                .translate(st.offX(), st.offY(), 0f)
                .scale(st.scale(), st.scale(), 1f);

            long lineElapsedMs = Math.max(0L, songNowMs - f.startMs);
            long elapsedMs = Math.max(0L, songNowMs - (f.startMs + f.appearDelayMs));
            float baseAlpha = (st.exiting() && worldAnim == PyLiveConfig.LyricsWorldAnim.DROP_COLLAPSE) ? 1f : st.alphaMul();
            List<GlyphDraw> glyphs = buildGlyphDraws(mc.font, cfg, f, lineElapsedMs, elapsedMs, baseAlpha, rainbowPhase, themeAccent, worldAnim, st.exiting());
            if (glyphs.isEmpty()) continue;

            int maxGlyphIdx = 0;
            for (GlyphDraw g : glyphs) maxGlyphIdx = Math.max(maxGlyphIdx, g.index());

            int seed = f.lines.hashCode() ^ (int) f.appearDelayMs;
            long wiggleFrame = System.currentTimeMillis() * Math.max(1, cfg.lyricsWiggleFps) / 1000L;
            boolean collapseExit = st.exiting() && worldAnim == PyLiveConfig.LyricsWorldAnim.DROP_COLLAPSE;

            // 1. Glow pass (4 soft halo offsets)
            if (glowAmt > 0.02f) {
                float rad = Math.max(0.6f, cfg.lyricsGlowRadius * 0.55f);
                float gAlphaMul = Math.min(0.45f, glowAmt * 0.24f);
                float[][] offsets = {{-rad, 0f}, {rad, 0f}, {0f, -rad}, {0f, rad}};
                for (float[] off : offsets) {
                    for (GlyphDraw g : glyphs) {
                        float collapseAlpha = collapseExit ? collapseGlyphAlpha(g.index(), maxGlyphIdx, st.exitT(), st.collapseDir()) : 1f;
                        int gRgb = customGlowRgb >= 0 ? customGlowRgb : g.rgb();
                        int aByte = Math.round(g.alpha() * collapseAlpha * gAlphaMul * 255f);
                        if (aByte < 4) continue;
                        Matrix4f gp = applyGlyphMatrix(mc.font, cfg, linePose, g, seed, wiggleFrame, collapseExit, maxGlyphIdx, st.exitT(), st.collapseDir());
                        gp.translate(off[0], off[1], 0.01f);
                        drawSingleGlyph(mc, cfg, g.ch(), g.x(), g.y(), (aByte << 24) | gRgb, false, gp);
                    }
                }
            }

            // 2. Blur transition dispersion pass (used by BLUR animation on enter/exit)
            float blurRad = st.blurRadius();
            float coreAlphaFactor = 1f;
            if (blurRad > 0.15f) {
                float diag = blurRad * 0.707f;
                float[][] blurOffsets = {
                    {-blurRad, 0f}, {blurRad, 0f}, {0f, -blurRad}, {0f, blurRad},
                    {-diag, -diag}, {diag, diag}
                };
                float bAlphaMul = Math.clamp(0.24f * Math.min(1f, blurRad / 1.5f), 0.06f, 0.24f);
                for (float[] off : blurOffsets) {
                    for (GlyphDraw g : glyphs) {
                        int aByte = Math.round(g.alpha() * bAlphaMul * 255f);
                        if (aByte < 4) continue;
                        Matrix4f gp = applyGlyphMatrix(mc.font, cfg, linePose, g, seed, wiggleFrame, false, maxGlyphIdx, 0f, st.collapseDir());
                        gp.translate(off[0], off[1], 0.005f);
                        drawSingleGlyph(mc, cfg, g.ch(), g.x(), g.y(), (aByte << 24) | g.rgb(), false, gp);
                    }
                }
                coreAlphaFactor = Math.clamp(1f - blurRad * 0.13f, 0.35f, 1f);
            }

            // 3. Crisp foreground glyph pass
            for (GlyphDraw g : glyphs) {
                float collapseAlpha = collapseExit ? collapseGlyphAlpha(g.index(), maxGlyphIdx, st.exitT(), st.collapseDir()) : 1f;
                int aByte = Math.round(g.alpha() * collapseAlpha * coreAlphaFactor * 255f);
                if (aByte < 5) continue;
                Matrix4f gp = applyGlyphMatrix(mc.font, cfg, linePose, g, seed, wiggleFrame, collapseExit, maxGlyphIdx, st.exitT(), st.collapseDir());
                drawSingleGlyph(mc, cfg, g.ch(), g.x(), g.y(), (aByte << 24) | g.rgb(), blurRad < 1.8f, gp);
            }
        }
        //? if >=26.2 {
        } finally {
            endGlWorldPass();
        }
        //?}
    }

    /** Per-glyph cascade progress for DROP_COLLAPSE ("Drop Fade Runtuh" ke kanan / kiri). */
    private static float collapseGlyphT(int glyphIdx, int maxIdx, float exitT, int dir) {
        int order = dir > 0 ? Math.max(0, maxIdx - glyphIdx) : Math.max(0, glyphIdx);
        float stagger = Math.min(0.32f, order * 0.042f);
        float denom = Math.max(0.25f, 1f - stagger);
        return Math.clamp((exitT - stagger) / denom, 0f, 1f);
    }

    private static float collapseGlyphAlpha(int glyphIdx, int maxIdx, float exitT, int dir) {
        float ct = collapseGlyphT(glyphIdx, maxIdx, exitT, dir);
        return Math.clamp(1f - ct * 1.05f, 0f, 1f);
    }

    private static List<GlyphDraw> buildGlyphDraws(Font font, PyLiveConfig cfg, FloatingLine f,
                                                   long lineElapsedMs, long elapsedMs, float alphaMul,
                                                   float rainbowPhase, int themeAccent,
                                                   PyLiveConfig.LyricsWorldAnim worldAnim, boolean exiting) {
        List<GlyphDraw> out = new ArrayList<>();
        int totalChars = 0;
        for (String l : f.lines) totalChars += l.length();
        totalChars = Math.max(1, totalChars);

        boolean flashMode = !f.scatteredPiece && cfg.lyricsWordPop && f.charTimes != null && f.charTimes.length > 0;
        boolean pieceCurrentlySung = !exiting && lineElapsedMs >= f.appearDelayMs && lineElapsedMs <= f.endDelayMs;
        float lineH = 11f;
        float y = -(f.lines.size() * lineH) / 2f;
        int k = 0;
        int n = 0;

        for (String line : f.lines) {
            float lineW = measureLineWidth(font, line, cfg.lyricsWorldFont);
            float x = -lineW / 2f;
            for (int i = 0; i < line.length(); ) {
                int cp = line.codePointAt(i);
                int cc = Character.charCount(cp);
                String ch = line.substring(i, i + cc);
                i += cc;
                float cw = glyphAdvance(font, ch, cp, cfg.lyricsWorldFont);
                int rgb = resolveCharRgb(cfg, x + cw / 2f, lineW, rainbowPhase, themeAccent);

                if (f.scatteredPiece) {
                    if (!Character.isWhitespace(cp)) {
                        float pop = 1f;
                        if (cfg.lyricsWordPop && !exiting) {
                            float pt = Math.clamp(elapsedMs / 190f, 0f, 1f);
                            float back = 1f - pt;
                            pop = 1f + 0.35f * back * back;
                        }
                        if (alphaMul > 0.02f) {
                            out.add(new GlyphDraw(ch, x, y, alphaMul, k, rgb, pop, pieceCurrentlySung));
                        }
                    }
                } else if (flashMode && !Character.isWhitespace(cp)) {
                    int ci = Math.min(n, f.charTimes.length - 1);
                    long at = f.charTimes[ci];
                    long endAt = (f.charEndTimes != null && ci < f.charEndTimes.length) ? f.charEndTimes[ci] : (at + 400L);
                    boolean activeWord = !exiting && elapsedMs >= at && elapsedMs <= endAt;
                    n++;
                    float t = (elapsedMs - at) / 160f;
                    if (t >= 0f) {
                        float a = Math.clamp(t * 3f, 0f, 1f) * alphaMul;
                        float back = Math.clamp(1f - t, 0f, 1f);
                        float pop = 1f + 0.55f * back * back;
                        if (a > 0.02f) out.add(new GlyphDraw(ch, x, y, a, k, rgb, pop, activeWord));
                    }
                } else if (!flashMode) {
                    boolean activeWord = !exiting;
                    if (!Character.isWhitespace(cp) && f.charTimes != null && f.charTimes.length > 0) {
                        int ci = Math.min(n, f.charTimes.length - 1);
                        long at = f.charTimes[ci];
                        long endAt = (f.charEndTimes != null && ci < f.charEndTimes.length) ? f.charEndTimes[ci] : (at + 400L);
                        activeWord = !exiting && elapsedMs >= at && elapsedMs <= endAt;
                        n++;
                    }
                    float appearAt = (k / (float) totalChars) * f.revealMs;
                    float a = Math.clamp((elapsedMs - appearAt) / 180f, 0f, 1f);
                    a = a * a * (3f - 2f * a);
                    float alpha = a * alphaMul;
                    float charLift = (worldAnim == PyLiveConfig.LyricsWorldAnim.SMOOTH) ? (1f - a) * 5f : 0f;
                    if (alpha > 0.02f && !Character.isWhitespace(cp)) {
                        out.add(new GlyphDraw(ch, x, y + charLift, alpha, k, rgb, 1f, activeWord));
                    }
                }
                x += cw;
                k++;
            }
            y += lineH;
        }
        return out;
    }

    private static Matrix4f applyGlyphMatrix(Font font, PyLiveConfig cfg, Matrix4f base, GlyphDraw g, int seed, long frame,
                                             boolean collapseExit, int maxGlyphIdx, float exitT, int collapseDir) {
        PyLiveConfig.LyricsWiggleMode wm = cfg.lyricsWiggleMode != null
            ? cfg.lyricsWiggleMode
            : (cfg.lyricsWiggleEnabled ? PyLiveConfig.LyricsWiggleMode.ALL : PyLiveConfig.LyricsWiggleMode.OFF);
        boolean wig = (wm == PyLiveConfig.LyricsWiggleMode.ALL || (wm == PyLiveConfig.LyricsWiggleMode.ACTIVE_ONLY && g.activeWord()))
            && cfg.lyricsWiggleAmount > 0.001f;

        if (!wig && g.pop() == 1f && !collapseExit) return new Matrix4f(base);

        float amt = cfg.lyricsWiggleAmount;
        float rot = wig ? hashRand(g.index(), frame, 1, seed) * 9f * amt : 0f;
        float dx = wig ? hashRand(g.index(), frame, 2, seed) * 0.8f * amt : 0f;
        float dy = wig ? hashRand(g.index(), frame, 3, seed) * 1.6f * amt : 0f;
        float sc = (wig ? 1f + hashRand(g.index(), frame, 4, seed) * 0.12f * amt : 1f) * g.pop();

        if (collapseExit) {
            float ct = collapseGlyphT(g.index(), maxGlyphIdx, exitT, collapseDir);
            float ct2 = ct * ct;
            dx += collapseDir * ct2 * (18f + (g.index() % 3) * 4.5f);
            dy += ct2 * (28f + (g.index() % 2) * 6.0f);
            rot += collapseDir * ct2 * (34f + (g.index() % 4) * 9.0f);
            sc *= Math.max(0.55f, 1f - ct2 * 0.25f);
        }

        float cw = PyLiveFont.widthForWorldLyric(font, g.ch(), cfg.lyricsWorldFont, true, FONT_SCALE_LEVEL);
        float cx = g.x() + cw / 2f;
        float cy = g.y() + 4.0f;

        return new Matrix4f(base)
            .translate(cx + dx, cy + dy, 0f)
            .rotateZ((float) Math.toRadians(rot))
            .scale(sc, sc, 1f)
            .translate(-cx, -cy, 0f);
    }

    private static Vec3 cameraPosition(Minecraft mc) {
        //? if >=26.2 {
        return mc.gameRenderer.mainCamera().position();
        //?} else {
        /*return mc.gameRenderer.getMainCamera().position();*/
        //?}
    }

    private static float cameraXRot(Minecraft mc) {
        //? if >=26.2 {
        return mc.gameRenderer.mainCamera().xRot();
        //?} else {
        /*return mc.gameRenderer.getMainCamera().xRot();*/
        //?}
    }

    private static float cameraYRot(Minecraft mc) {
        //? if >=26.2 {
        return mc.gameRenderer.mainCamera().yRot();
        //?} else {
        /*return mc.gameRenderer.getMainCamera().yRot();*/
        //?}
    }

    //? if >=26.2 {
    private static final int GL_UNITS = 4;
    private static final int BATCH_MAX_QUADS = 1024;
    private static final int VERT_FLOATS = 9; // vec3 pos + vec2 uv + vec4 col

    private static int program = 0;
    private static int vao = 0;
    private static int vbo = 0;
    private static int uMvp, uTex, uAlphaOnly;
    private static boolean glFailed = false;
    private static long glFailedAtMs = 0L;
    private static boolean glPassActive = false;
    private static FloatBuffer mvpBuf;
    private static FloatBuffer vertBuf;

    private static int batchQuadCount = 0;
    private static int batchTexId = 0;
    private static int batchAlphaOnly = -1;
    private static final Vector3f TMP_POS = new Vector3f();

    private static int savedFbo, savedProg, savedVao, savedVbo, savedActiveTex;
    private static final int[] savedTex = new int[GL_UNITS];
    private static final int[] savedSmp = new int[GL_UNITS];
    private static final int[] savedVp = new int[4];
    private static int savedEqRgb, savedEqA;
    private static ByteBuffer savedMask;
    private static int savedBlendSrcRgb, savedBlendDstRgb, savedBlendSrcA, savedBlendDstA;
    private static boolean savedBlend, savedDepth, savedCull, savedScissor, savedDepthMask;

    private static volatile boolean gsmSearched = false;
    private static Method gsmActiveTex = null;
    private static Method gsmBindTex = null;
    private static Method gsmUseProg = null;

    private static void initGsmSync() {
        if (gsmSearched) return;
        gsmSearched = true;
        for (String cn : new String[] {
            "com.mojang.blaze3d.opengl.GlStateManager",
            "com.mojang.renderpearl.backend.opengl.GlStateManager"
        }) {
            try {
                Class<?> cls = Class.forName(cn);
                try {
                    Method m = cls.getDeclaredMethod("_activeTexture", int.class);
                    m.setAccessible(true);
                    gsmActiveTex = m;
                } catch (Throwable ignored) {}
                try {
                    Method m = cls.getDeclaredMethod("_bindTexture", int.class);
                    m.setAccessible(true);
                    gsmBindTex = m;
                } catch (Throwable ignored) {}
                try {
                    Method m = cls.getDeclaredMethod("_glUseProgram", int.class);
                    m.setAccessible(true);
                    gsmUseProg = m;
                } catch (Throwable ignored) {}
                if (gsmActiveTex != null || gsmBindTex != null || gsmUseProg != null) break;
            } catch (Throwable ignored) {}
        }
    }

    private static void glActiveTextureSynced(int unit) {
        initGsmSync();
        if (gsmActiveTex != null) {
            try { gsmActiveTex.invoke(null, unit); return; } catch (Throwable t) { gsmActiveTex = null; }
        }
        GL13.glActiveTexture(unit);
    }

    private static void glBindTextureSynced(int texId) {
        initGsmSync();
        if (gsmBindTex != null) {
            try { gsmBindTex.invoke(null, texId); return; } catch (Throwable t) { gsmBindTex = null; }
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texId);
    }

    private static void glUseProgramSynced(int prog) {
        initGsmSync();
        if (gsmUseProg != null) {
            try { gsmUseProg.invoke(null, prog); return; } catch (Throwable t) { gsmUseProg = null; }
        }
        GL20.glUseProgram(prog);
    }

    private static final String VERT_SRC = """
        #version 330 core
        layout(location = 0) in vec3 aPos;
        layout(location = 1) in vec2 aUv;
        layout(location = 2) in vec4 aCol;
        out vec2 vUv;
        out vec4 vCol;
        uniform mat4 uMvp;
        void main() {
            gl_Position = uMvp * vec4(aPos, 1.0);
            vUv = aUv;
            vCol = aCol;
        }
        """;

    private static final String FRAG_SRC = """
        #version 330 core
        in vec2 vUv;
        in vec4 vCol;
        out vec4 fragColor;
        uniform sampler2D uTex;
        uniform int uAlphaOnly;
        void main() {
            vec4 tex = (uAlphaOnly == 1)
                ? vec4(1.0, 1.0, 1.0, texture(uTex, vUv).r)
                : texture(uTex, vUv);
            vec4 outCol = tex * vCol;
            if (outCol.a <= 0.01) discard;
            fragColor = outCol;
        }
        """;

    private static final class GlyphCollector implements VertexConsumer {
        float[] xs = new float[64];
        float[] ys = new float[64];
        float[] us = new float[64];
        float[] vs = new float[64];
        int[] colors = new int[16];
        GpuTextureView[] textures = new GpuTextureView[16];
        int vertices = 0;
        GpuTextureView currentTex = null;

        void reset() { vertices = 0; }

        private void ensure() {
            if (vertices < xs.length) return;
            int n = xs.length * 2;
            xs = Arrays.copyOf(xs, n);
            ys = Arrays.copyOf(ys, n);
            us = Arrays.copyOf(us, n);
            vs = Arrays.copyOf(vs, n);
            colors = Arrays.copyOf(colors, n / 4);
            textures = Arrays.copyOf(textures, n / 4);
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) {
            ensure();
            xs[vertices] = x;
            ys[vertices] = y;
            if ((vertices & 3) == 0) textures[vertices >> 2] = currentTex;
            vertices++;
            return this;
        }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            return setColor((a << 24) | (r << 16) | (g << 8) | b);
        }
        @Override public VertexConsumer setColor(int color) {
            int last = vertices - 1;
            if (last >= 0 && (last & 3) == 0) colors[last >> 2] = color;
            return this;
        }
        @Override public VertexConsumer setUv(float u, float v) {
            int last = vertices - 1;
            if (last >= 0) { us[last] = u; vs[last] = v; }
            return this;
        }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        //? if >=26.3 {
        @Override public VertexConsumer setUv3(float u, float v) { return this; }
        //?}
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }

    private static final GlyphCollector COLLECTOR = new GlyphCollector();
    private static final Matrix4f IDENTITY = new Matrix4f();

    private static boolean ensureGlInit() {
        if (glFailed) {
            if (System.currentTimeMillis() - glFailedAtMs < 2000L) return false;
            glFailed = false;
        }
        if (program != 0 && GL20.glIsProgram(program)
            && vao != 0 && GL30.glIsVertexArray(vao)
            && vbo != 0 && GL15.glIsBuffer(vbo)) {
            return true;
        }
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int prevVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        try {
            int vs = compile(GL20.GL_VERTEX_SHADER, VERT_SRC);
            int fs = compile(GL20.GL_FRAGMENT_SHADER, FRAG_SRC);
            program = GL20.glCreateProgram();
            GL20.glAttachShader(program, vs);
            GL20.glAttachShader(program, fs);
            GL20.glLinkProgram(program);
            GL20.glDeleteShader(vs);
            GL20.glDeleteShader(fs);
            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
                glFailed = true;
                glFailedAtMs = System.currentTimeMillis();
                return false;
            }
            uMvp = GL20.glGetUniformLocation(program, "uMvp");
            uTex = GL20.glGetUniformLocation(program, "uTex");
            uAlphaOnly = GL20.glGetUniformLocation(program, "uAlphaOnly");

            vao = GL30.glGenVertexArrays();
            vbo = GL15.glGenBuffers();
            GL30.glBindVertexArray(vao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
            GL15.glBufferData(GL15.GL_ARRAY_BUFFER, (long) BATCH_MAX_QUADS * 6L * VERT_FLOATS * 4L, GL15.GL_DYNAMIC_DRAW);
            int stride = VERT_FLOATS * 4;
            GL20.glEnableVertexAttribArray(0);
            GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, stride, 0);
            GL20.glEnableVertexAttribArray(1);
            GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, stride, 12);
            GL20.glEnableVertexAttribArray(2);
            GL20.glVertexAttribPointer(2, 4, GL11.GL_FLOAT, false, stride, 20);

            mvpBuf = BufferUtils.createFloatBuffer(16);
            vertBuf = BufferUtils.createFloatBuffer(BATCH_MAX_QUADS * 6 * VERT_FLOATS);
            if (savedMask == null) savedMask = BufferUtils.createByteBuffer(4);
            return true;
        } catch (Throwable t) {
            glFailed = true;
            glFailedAtMs = System.currentTimeMillis();
            return false;
        } finally {
            GL30.glBindVertexArray(prevVao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevVbo);
        }
    }

    private static int compile(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        return s;
    }

    private static void beginGlWorldPass(Minecraft mc) {
        glPassActive = false;
        if (savedMask == null) savedMask = BufferUtils.createByteBuffer(4);

        // Save ALL original GL state BEFORE ensureGlInit() so first-frame VAO/VBO/textures are never clobbered
        savedFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        savedProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        savedVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        savedVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        savedActiveTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        for (int u = 0; u < GL_UNITS; u++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + u);
            savedTex[u] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            savedSmp[u] = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        }
        GL13.glActiveTexture(savedActiveTex);
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedVp);
        savedEqRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        savedEqA = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        savedMask.clear();
        GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, savedMask);
        savedBlend = GL11.glIsEnabled(GL11.GL_BLEND);
        savedDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        savedCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        savedScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        savedDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        savedBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        savedBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        savedBlendSrcA = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        savedBlendDstA = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);

        if (!ensureGlInit()) return;
        glPassActive = true;

        // Always bind the live mainRenderTarget FBO so Iris/Sodium shader toggles never hide 3D lyrics
        int mainFbo = GlassBackdropRenderer.resolveFreshMainFboId();
        if (mainFbo > 0 && GL30.glIsFramebuffer(mainFbo)) {
            GlassBackdropRenderer.bindFboSynced(GL30.GL_FRAMEBUFFER, mainFbo);
        }
        GL11.glViewport(0, 0, mc.getWindow().getWidth(), mc.getWindow().getHeight());
        GL11.glColorMask(true, true, true, true);
        glActiveTextureSynced(GL13.GL_TEXTURE0);
        GL33.glBindSampler(0, 0);
        GL11.glEnable(GL11.GL_BLEND);
        GL14.glBlendEquation(GL14.GL_FUNC_ADD);
        GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        glUseProgramSynced(program);
        GL20.glUniform1i(uTex, 0);
        GL30.glBindVertexArray(vao);

        // Upload world projection matrix once per frame (quad positions are pre-transformed by pose on CPU)
        Matrix4f proj = hasProjection ? WORLD_PROJECTION : new Matrix4f().perspective(
            (float) Math.toRadians(mc.options.fov().get()),
            mc.getWindow().getWidth() / (float) Math.max(1, mc.getWindow().getHeight()),
            0.05f, Math.max(256f, mc.options.renderDistance().get() * 64f), true
        );
        mvpBuf.clear();
        proj.get(mvpBuf);
        GL20.glUniformMatrix4fv(uMvp, false, mvpBuf);

        batchQuadCount = 0;
        batchTexId = 0;
        batchAlphaOnly = -1;
        vertBuf.clear();
    }

    private static void flushGlBatch() {
        if (batchQuadCount <= 0 || batchTexId == 0) {
            batchQuadCount = 0;
            vertBuf.clear();
            return;
        }
        glActiveTextureSynced(GL13.GL_TEXTURE0);
        glBindTextureSynced(batchTexId);
        GL20.glUniform1i(uAlphaOnly, batchAlphaOnly);
        vertBuf.flip();
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        GL15.glBufferSubData(GL15.GL_ARRAY_BUFFER, 0, vertBuf);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, batchQuadCount * 6);
        batchQuadCount = 0;
        vertBuf.clear();
    }

    private static void endGlWorldPass() {
        if (!glPassActive || glFailed || program == 0) return;
        flushGlBatch();

        // Restore all texture units & samplers through GlStateManager so Minecraft's cache never drifts
        for (int u = 0; u < GL_UNITS; u++) {
            glActiveTextureSynced(GL13.GL_TEXTURE0 + u);
            glBindTextureSynced(savedTex[u]);
            GL33.glBindSampler(u, savedSmp[u]);
        }
        glActiveTextureSynced(savedActiveTex);

        GL20.glBlendEquationSeparate(savedEqRgb, savedEqA);
        GL14.glBlendFuncSeparate(savedBlendSrcRgb, savedBlendDstRgb, savedBlendSrcA, savedBlendDstA);
        GL11.glColorMask(savedMask.get(0) != 0, savedMask.get(1) != 0, savedMask.get(2) != 0, savedMask.get(3) != 0);
        GL11.glViewport(savedVp[0], savedVp[1], savedVp[2], savedVp[3]);
        if (savedCull) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
        if (savedDepth) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(savedDepthMask);
        if (savedScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST); else GL11.glDisable(GL11.GL_SCISSOR_TEST);
        if (savedBlend) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, savedVbo);
        GL30.glBindVertexArray(savedVao);
        glUseProgramSynced(savedProg);
        GlassBackdropRenderer.bindFboSynced(GL30.GL_FRAMEBUFFER, savedFbo);
        glPassActive = false;
    }

    private static void drawSingleGlyph(Minecraft mc, PyLiveConfig cfg, String ch, float x, float y, int argb, boolean shadow, Matrix4f pose) {
        if (!glPassActive || glFailed || program == 0) return;
        if (shadow) {
            int shadowCol = ((argb & 0xFCFCFC) >> 2) | (argb & 0xFF000000);
            drawGlyphQuads(mc, cfg, ch, x + 0.7f, y + 0.7f, shadowCol, pose);
        }
        drawGlyphQuads(mc, cfg, ch, x, y, argb, pose);
    }

    private static void drawGlyphQuads(Minecraft mc, PyLiveConfig cfg, String ch, float x, float y, int argb, Matrix4f pose) {
        Component comp = PyLiveFont.componentForWorldLyric(ch, cfg.lyricsWorldFont, true, FONT_SCALE_LEVEL);
        COLLECTOR.reset();
        var prepared = mc.font.prepareText(comp.getVisualOrderText(), x, y, argb, false, false, 0);
        prepared.visit(new Font.GlyphVisitor() {
            @Override
            public void acceptRenderable(TextRenderable renderable) {
                COLLECTOR.currentTex = renderable.textureView();
                renderable.render(IDENTITY, COLLECTOR, 0xF000F0, true);
            }
        });
        int quads = COLLECTOR.vertices / 4;
        if (quads <= 0) return;

        int[] triIdx = {0, 1, 2, 0, 2, 3};
        for (int q = 0; q < quads; q++) {
            if (!(COLLECTOR.textures[q] instanceof GlTextureView view)) continue;
            if (!(view.texture() instanceof GlTexture tex)) continue;
            int texId = tex.glId();
            int alphaOnly = tex.getFormat() == GpuFormat.R8_UNORM ? 1 : 0;

            if (batchQuadCount > 0 && (texId != batchTexId || alphaOnly != batchAlphaOnly || batchQuadCount >= BATCH_MAX_QUADS)) {
                flushGlBatch();
            }
            batchTexId = texId;
            batchAlphaOnly = alphaOnly;

            int c = COLLECTOR.colors[q];
            float r = ((c >> 16) & 0xFF) / 255f;
            float g = ((c >> 8) & 0xFF) / 255f;
            float b = (c & 0xFF) / 255f;
            float a = ((c >>> 24) & 0xFF) / 255f;

            int base = q * 4;
            for (int k : triIdx) {
                int vi = base + k;
                pose.transformPosition(COLLECTOR.xs[vi], COLLECTOR.ys[vi], 0f, TMP_POS);
                vertBuf.put(TMP_POS.x).put(TMP_POS.y).put(TMP_POS.z);
                vertBuf.put(COLLECTOR.us[vi]).put(COLLECTOR.vs[vi]);
                vertBuf.put(r).put(g).put(b).put(a);
            }
            batchQuadCount++;
        }
    }
    //?} else {
    /*private static void drawSingleGlyph(Minecraft mc, PyLiveConfig cfg, String ch, float x, float y, int argb, boolean shadow, Matrix4f pose) {
        Component comp = PyLiveFont.componentForWorldLyric(ch, cfg.lyricsWorldFont, true, FONT_SCALE_LEVEL);
        MultiBufferSource.BufferSource buf = mc.renderBuffers().bufferSource();
        if (shadow) {
            int shadowCol = ((argb & 0xFCFCFC) >> 2) | (argb & 0xFF000000);
            mc.font.drawInBatch(comp, x + 0.7f, y + 0.7f, shadowCol, false, pose, buf, Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        }
        mc.font.drawInBatch(comp, x, y, argb, false, pose, buf, Font.DisplayMode.SEE_THROUGH, 0, LightTexture.FULL_BRIGHT);
        buf.endBatch();
    }*/
    //?}
}
