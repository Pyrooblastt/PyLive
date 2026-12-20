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

import com.mojang.blaze3d.systems.RenderSystem;
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.config.QualityPreset;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * High-performance OpenGL 3.2+ Liquid-Glass renderer for Minecraft 26.2 (Blaze3D OpenGL):
 * - Progressive 2x downsample chain: full -> 1/2 -> 1/4 (soft) -> 1/8 (frost)
 * - Cached uniform locations (zero glGetUniformLocation per frame)
 * - Single per-frame GL state snapshot/restore + scissor-clipped bounds per panel
 * - Resolves mainRenderTarget FBO via FrameBufferCache (26.2/26.3) with proxy-FBO texture attachment fallback
 */
public final class GlassBackdropRenderer {
    private static boolean initialized = false;
    private static boolean failed = false;

    private static int blurProgram = 0;
    private static int glassProgram = 0;
    private static int vao = 0;
    private static int vbo = 0;
    private static int dummyFbo = 0;
    private static int proxyMainFbo = 0;
    private static int proxyMainColorTex = 0;

    // Cached uniform locations
    private static int uBlurTex, uBlurDir;
    private static int uScreenSize, uBounds, uRadius, uGuiScale;
    private static int uSoft, uFrost, uFrostMix, uTint, uMaxLuma, uSaturation;
    private static int uRefraction, uBevel, uDispersion, uHighlight, uOpacity;

    private static int captureTex = -1;
    private static int fbW = 0;
    private static int fbH = 0;

    // 0: half (1/2), 1: softA (1/4), 2: softB (1/4), 3: frostA (1/8), 4: frostB (1/8)
    private static final int[] FBO = new int[5];
    private static final int[] TEX = new int[5];
    private static final int[] TARGET_W = new int[5];
    private static final int[] TARGET_H = new int[5];

    private static int activeMainFbo = 0;
    private static long failedAtMs = 0L;
    private static int retries = 0;

    // Per-frame saved GL state
    private static int savedFbo, savedReadFbo, savedProg, savedVao, savedVbo, savedActiveTex, savedTex0, savedTex1;
    private static int savedBlendSrcRgb, savedBlendDstRgb, savedBlendSrcA, savedBlendDstA;
    private static int savedBlendEqRgb, savedBlendEqA;
    private static boolean savedBlend, savedDepth, savedDepthMask, savedScissor, savedCull;
    private static final int[] savedViewport = new int[4];
    private static final int[] savedScissorBox = new int[4];
    private static final int[] savedSamplers = new int[4];
    private static final ByteBuffer savedColorMask = org.lwjgl.BufferUtils.createByteBuffer(4);

    // Reflection caches for Blaze3D / RenderPearl OpenGL backend
    private static boolean backendSearched = false;
    private static Field backendField = null;
    private static Method dsaMethod = null;
    private static Method fboCacheMethod = null;
    private static Method bindFboMethod = null;
    private static boolean bindFboSearched = false;
    private static final List<Object> ATTACHMENTS = new ArrayList<>(1);

    private GlassBackdropRenderer() {}

    public static int getMainFboId() { return activeMainFbo; }

    /** Ensures we have a valid mainRenderTarget FBO ID even on frames where no glass card was rendered. */
    public static int ensureMainFboId() {
        if (activeMainFbo > 0 && GL30.glIsFramebuffer(activeMainFbo)) {
            return activeMainFbo;
        }
        int resolved = resolveMainFramebuffer();
        if (resolved > 0) {
            activeMainFbo = resolved;
        }
        return activeMainFbo;
    }

    /** Resolves the live mainRenderTarget FBO ID without trusting a stale pre-shader-reload cache. */
    public static int resolveFreshMainFboId() {
        int resolved = resolveMainFramebuffer();
        if (resolved > 0 && GL30.glIsFramebuffer(resolved)) {
            activeMainFbo = resolved;
            return resolved;
        }
        return ensureMainFboId();
    }

    public static boolean isAvailable() {
        // A failure (e.g. right after an Iris shader reload) is no longer permanent: retry a few times
        if (failed && retries < 6 && System.currentTimeMillis() - failedAtMs > 2500L) {
            retries++;
            failed = false;
            backendSearched = false;
            backendField = null;
            fbW = 0;
            fbH = 0;
            if (blurProgram == 0 || glassProgram == 0
                || !GL20.glIsProgram(blurProgram) || !GL20.glIsProgram(glassProgram)) {
                resetGlObjects();
            }
        }
        return !failed;
    }

    /** Forgets every GL object so initGl()/resizeTargets() rebuild them from scratch. */
    private static void resetGlObjects() {
        blurProgram = 0;
        glassProgram = 0;
        vao = 0;
        vbo = 0;
        captureTex = -1;
        dummyFbo = 0;
        proxyMainFbo = 0;
        proxyMainColorTex = 0;
        activeMainFbo = 0;
        for (int i = 0; i < FBO.length; i++) {
            FBO[i] = 0;
            TEX[i] = 0;
        }
        fbW = 0;
        fbH = 0;
        initialized = false;
    }

    /** Called when returning from Minecraft Pause / Options / Iris Shader menus to safely recover FBOs. */
    public static void markDirtyAfterMenu() {
        fbW = 0;
        fbH = 0;
        backendSearched = false;
        backendField = null;
        proxyMainColorTex = 0;
        activeMainFbo = 0;
        failed = false;
        retries = 0;
        if (blurProgram != 0 && !GL20.glIsProgram(blurProgram)) {
            resetGlObjects();
        }
    }

    private static Object getGlBackend() {
        Object device = RenderSystem.tryGetDevice();
        if (device == null) return null;
        if (!backendSearched) {
            backendSearched = true;
            try {
                Class<?> c = device.getClass();
                while (c != null && backendField == null) {
                    for (Field f : c.getDeclaredFields()) {
                        if ("backend".equals(f.getName())) {
                            f.setAccessible(true);
                            backendField = f;
                            break;
                        }
                    }
                    c = c.getSuperclass();
                }
                Object holder = (backendField != null) ? backendField.get(device) : device;
                if (holder != null) {
                    dsaMethod = findMethod(holder.getClass(), "directStateAccess", 0);
                    fboCacheMethod = findMethod(holder.getClass(), "frameBufferCache", 0);
                }
            } catch (Throwable ignored) {}
        }
        try {
            return backendField != null ? backendField.get(device) : device;
        } catch (Throwable ignored) {
            return device;
        }
    }

    private static int resolveMainFramebuffer() {
        try {
            //? if >=26.2 {
            var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
            //?} else {
            /*var target = Minecraft.getInstance().getMainRenderTarget();*/
            //?}
            if (target == null) return GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);

            Object colorView = target.getColorTextureView();
            Object depthView = target.getDepthTextureView();
            Object colorTex = colorView != null ? invokeNoArg(colorView, "texture") : null;
            Object depthTex = depthView != null ? invokeNoArg(depthView, "texture") : null;

            // 1. Try 26.2 / 26.3 FrameBufferCache#getFbo(DirectStateAccess, List<FrameBufferAttachment>, FrameBufferAttachment)
            Object backend = getGlBackend();
            Object dsa = (backend != null && dsaMethod != null) ? invokeSafe(dsaMethod, backend) : null;
            if (dsa == null && RenderSystem.tryGetDevice() != null) {
                dsa = invokeNoArg(RenderSystem.tryGetDevice(), "directStateAccess");
            }
            Object cache = (backend != null && fboCacheMethod != null) ? invokeSafe(fboCacheMethod, backend) : null;
            if (cache == null && colorTex != null) {
                cache = readField(colorTex, "frameBufferCache");
            }

            if (dsa != null && cache != null) {
                Method getFbo = findMethod(cache.getClass(), "getFbo", 3);
                if (getFbo != null) {
                    // Try with GlTextureView first (26.3 / 26.2 if view implements FrameBufferAttachment)
                    if (colorView != null) {
                        try {
                            ATTACHMENTS.clear();
                            ATTACHMENTS.add(colorView);
                            Object r = getFbo.invoke(cache, dsa, ATTACHMENTS, depthView);
                            if (r instanceof Integer i && i > 0) return i;
                        } catch (Throwable ignored) {}
                    }
                    // Try with GlTexture (26.2 GlTexture implements FrameBufferAttachment)
                    if (colorTex != null) {
                        try {
                            ATTACHMENTS.clear();
                            ATTACHMENTS.add(colorTex);
                            Object r = getFbo.invoke(cache, dsa, ATTACHMENTS, depthTex);
                            if (r instanceof Integer i && i > 0) return i;
                        } catch (Throwable ignored) {}
                    }
                }
            }

            // 2. Try legacy 26.1 GlTexture#getFbo(dsa, depthTex)
            if (colorTex != null && dsa != null) {
                Method m = findMethod(colorTex.getClass(), "getFbo", 2);
                if (m != null) {
                    try {
                        Object r = m.invoke(colorTex, dsa, depthTex);
                        if (r instanceof Integer i && i > 0) return i;
                    } catch (Throwable ignored) {}
                }
            }

            // 3. Bulletproof fallback: attach mainRenderTarget's color GL texture directly to our own proxy FBO
            int colorGlId = extractGlTextureId(colorTex);
            if (colorGlId > 0) {
                return getOrCreateProxyFbo(colorGlId);
            }
        } catch (Throwable ignored) {}
        return GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
    }

    private static int extractGlTextureId(Object colorTex) {
        if (colorTex == null) return 0;
        Object v = invokeNoArg(colorTex, "glId");
        if (v instanceof Integer i && i > 0) return i;
        Object f = readField(colorTex, "id");
        if (f instanceof Integer i && i > 0) return i;
        return 0;
    }

    private static int getOrCreateProxyFbo(int colorGlId) {
        if (proxyMainFbo == 0 || !GL30.glIsFramebuffer(proxyMainFbo)) {
            proxyMainFbo = GL30.glGenFramebuffers();
            proxyMainColorTex = 0;
        }
        if (proxyMainColorTex != colorGlId) {
            int prev = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
            bindFboSynced(GL30.GL_FRAMEBUFFER, proxyMainFbo);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorGlId, 0);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            bindFboSynced(GL30.GL_FRAMEBUFFER, prev);
            if (status == GL30.GL_FRAMEBUFFER_COMPLETE) {
                proxyMainColorTex = colorGlId;
            } else {
                return 0;
            }
        }
        return proxyMainFbo;
    }

    private static Object invokeSafe(Method m, Object target) {
        try {
            return m.invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object readField(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static Object invokeNoArg(Object o, String name) {
        try {
            Method m = findMethod(o.getClass(), name, 0);
            return m != null ? m.invoke(o) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Method findMethod(Class<?> start, String name, int params) {
        for (Class<?> c = start; c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == params) {
                    try {
                        m.setAccessible(true);
                        return m;
                    } catch (Throwable ignored) {}
                }
            }
        }
        return null;
    }

    /** Binds an FBO through vanilla's GlStateManager when reachable (keeps its cached state in sync), else raw GL. */
    static void bindFboSynced(int target, int id) {
        if (dummyFbo == 0) dummyFbo = GL30.glGenFramebuffers();
        if (!bindFboSearched) {
            bindFboSearched = true;
            for (String cn : new String[] {
                "com.mojang.blaze3d.opengl.GlStateManager",
                "com.mojang.renderpearl.backend.opengl.GlStateManager"
            }) {
                try {
                    Method m = Class.forName(cn).getDeclaredMethod("_glBindFramebuffer", int.class, int.class);
                    m.setAccessible(true);
                    bindFboMethod = m;
                    break;
                } catch (Throwable ignored) {}
            }
        }
        if (bindFboMethod != null) {
            try {
                bindFboMethod.invoke(null, target, dummyFbo);
                bindFboMethod.invoke(null, target, id);
                return;
            } catch (Throwable t) {
                bindFboMethod = null;
            }
        }
        GL30.glBindFramebuffer(target, dummyFbo);
        GL30.glBindFramebuffer(target, id);
    }

    private static void unbindSamplers() {
        for (int u = 0; u < 4; u++) {
            GL33.glBindSampler(u, 0);
        }
    }

    /** Captures the live world FBO once per frame and prepares soft + frost blur textures. */
    public static boolean beginFrame() {
        if (failed) return false;
        Minecraft mc = Minecraft.getInstance();
        int w = mc.getWindow().getWidth();
        int h = mc.getWindow().getHeight();
        if (w <= 0 || h <= 0) return false;

        try {
            if (initialized && (blurProgram == 0 || !GL20.glIsProgram(blurProgram))) resetGlObjects();
            if (!initialized) initGl();
            if (failed) return false;

            // Snapshot GL state once per frame
            savedFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            savedReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            savedProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            savedVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            savedVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            savedActiveTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            savedTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            savedTex1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            savedBlend = GL11.glIsEnabled(GL11.GL_BLEND);
            savedDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            savedDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            savedScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            savedCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            savedBlendSrcRgb = GL11.glGetInteger(GL14Compat.GL_BLEND_SRC_RGB);
            savedBlendDstRgb = GL11.glGetInteger(GL14Compat.GL_BLEND_DST_RGB);
            savedBlendSrcA = GL11.glGetInteger(GL14Compat.GL_BLEND_SRC_ALPHA);
            savedBlendDstA = GL11.glGetInteger(GL14Compat.GL_BLEND_DST_ALPHA);
            savedBlendEqRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
            savedBlendEqA = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, savedScissorBox);
            savedColorMask.clear();
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, savedColorMask);
            for (int u = 0; u < 4; u++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + u);
                savedSamplers[u] = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            }

            int newMain = resolveMainFramebuffer();
            // Iris/shader reload swaps the main framebuffer: rebuild our capture targets when that happens
            boolean mainChanged = activeMainFbo != 0 && newMain != activeMainFbo;
            activeMainFbo = newMain;
            unbindSamplers();

            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (w != fbW || h != fbH || captureTex == -1 || mainChanged) {
                resizeTargets(w, h);
            }

            // Copy world framebuffer
            bindFboSynced(GL30.GL_READ_FRAMEBUFFER, activeMainFbo);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, captureTex);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);

            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);

            GL30.glBindVertexArray(vao);
            GL20.glUseProgram(blurProgram);
            GL20.glUniform1i(uBlurTex, 0);

            // Progressive 2x downsample: full -> half (1/2) -> softA (1/4)
            blitPass(captureTex, 0, 0f, 0f);
            blitPass(TEX[0], 1, 0f, 0f);

            PyLiveConfig cfg = PyLiveConfig.get();
            QualityPreset preset = cfg.qualityPreset;
            float intensity = Math.clamp(cfg.blurIntensity, 0.0f, 1.0f);
            boolean glassDesktop = false;
            float effIntensity = glassDesktop ? Math.min(1.0f, intensity * 1.20f + 0.15f) : intensity;

            // Dynamic blur step & pass count driven by blurIntensity so the Blur slider has dramatic visible effect!
            int softPasses = effIntensity <= 0.02f ? 0 : (preset == QualityPreset.LOW ? 1 : 2);
            int frostPasses = effIntensity <= 0.02f ? 0 : (preset == QualityPreset.LOW ? 1 : (preset == QualityPreset.BALANCED ? 3 : 4));
            float softStep = 0.65f + effIntensity * 2.15f;
            float frostStep = 1.05f + effIntensity * 3.45f;

            for (int i = 0; i < softPasses; i++) {
                float s = softStep * (1.0f + i * 0.25f);
                blitPass(TEX[1], 2, s / TARGET_W[1], 0f);
                blitPass(TEX[2], 1, 0f, s / TARGET_H[1]);
            }

            // softA (1/4) -> frostA (1/8)
            blitPass(TEX[1], 3, 0f, 0f);
            for (int i = 0; i < frostPasses; i++) {
                float s = frostStep * (1.0f + i * 0.30f);
                blitPass(TEX[3], 4, s / TARGET_W[3], 0f);
                blitPass(TEX[4], 3, 0f, s / TARGET_H[3]);
            }

            // Prepare for glass panel batch drawing onto main world FBO
            bindFboSynced(GL30.GL_FRAMEBUFFER, activeMainFbo);
            GL11.glViewport(0, 0, w, h);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_BLEND);
            org.lwjgl.opengl.GL14.glBlendEquation(org.lwjgl.opengl.GL14.GL_FUNC_ADD);
            org.lwjgl.opengl.GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glEnable(GL11.GL_SCISSOR_TEST);

            GL20.glUseProgram(glassProgram);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, TEX[1]);
            GL20.glUniform1i(uSoft, 0);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, TEX[3]);
            GL20.glUniform1i(uFrost, 1);

            GL20.glUniform2f(uScreenSize, w, h);
            retries = 0;
            return true;
        } catch (Throwable t) {
            System.err.println("[PyLive] GPU glass blur disabled (retry " + retries + "/6): " + t);
            t.printStackTrace();
            failed = true;
            failedAtMs = System.currentTimeMillis();
            return false;
        }
    }

    /** Draws one scissor-clipped liquid-glass panel inside beginFrame()/endFrame(). */
    public static void drawGlassPanelBatched(int guiX, int guiY, int guiW, int guiH, int guiRadius, float opacity, boolean darker) {
        Minecraft mc = Minecraft.getInstance();
        float scale = (float) mc.getWindow().getGuiScale();
        int fbHeight = mc.getWindow().getHeight();

        float px = guiX * scale;
        float py = guiY * scale;
        float pw = guiW * scale;
        float ph = guiH * scale;

        // Clip GPU rasterization strictly to this panel's physical bounds (+2px margin)
        int scX = Math.max(0, (int) Math.floor(px) - 2);
        int scY = Math.max(0, fbHeight - (int) Math.ceil(py + ph) - 2);
        int scW = Math.max(1, (int) Math.ceil(pw) + 4);
        int scH = Math.max(1, (int) Math.ceil(ph) + 4);
        GL11.glScissor(scX, scY, scW, scH);

        PyLiveConfig cfg = PyLiveConfig.get();
        boolean glassDesktop = false;
        float r = glassDesktop ? 0.043f : (((cfg.masterGlassColorRgb >> 16) & 0xFF) / 255f);
        float g = glassDesktop ? 0.043f : (((cfg.masterGlassColorRgb >> 8) & 0xFF) / 255f);
        float b = glassDesktop ? 0.078f : ((cfg.masterGlassColorRgb & 0xFF) / 255f);

        float baseAlpha = Math.clamp(cfg.masterGlassOpacity, 0.05f, 0.45f);
        float tintAlpha = glassDesktop
            ? (darker ? 0.34f : 0.26f)
            : (darker ? Math.min(0.28f, baseAlpha + 0.06f) : baseAlpha * 0.78f);

        GL20.glUniform4f(uBounds, px, py, pw, ph);
        GL20.glUniform1f(uRadius, guiRadius * scale);
        GL20.glUniform1f(uGuiScale, scale);
        float fm = cfg.blurIntensity <= 0.02f ? 0.0f : Math.clamp(cfg.blurIntensity * 1.15f + 0.12f, 0.0f, 1.0f);
        GL20.glUniform1f(uFrostMix, fm);
        GL20.glUniform4f(uTint, r, g, b, tintAlpha);
        GL20.glUniform1f(uMaxLuma, glassDesktop ? (darker ? 0.32f : 0.38f) : (darker ? 0.30f : 0.36f));
        GL20.glUniform1f(uSaturation, glassDesktop ? 1.18f : 1.25f);
        GL20.glUniform1f(uRefraction, 28.0f * scale);
        GL20.glUniform1f(uBevel, 32.0f * scale);
        GL20.glUniform1f(uDispersion, cfg.qualityPreset == QualityPreset.LOW ? 0.0f : 0.38f);
        GL20.glUniform1f(uHighlight, 1.18f);
        GL20.glUniform1f(uOpacity, opacity);

        GL11.glDrawArrays(GL11.GL_TRIANGLE_STRIP, 0, 4);
    }

    public static void endFrame() {
        bindFboSynced(GL30.GL_DRAW_FRAMEBUFFER, savedFbo);
        bindFboSynced(GL30.GL_READ_FRAMEBUFFER, savedReadFbo);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedTex1);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedTex0);
        for (int u = 0; u < 4; u++) {
            GL33.glBindSampler(u, savedSamplers[u]);
        }
        GL13.glActiveTexture(savedActiveTex);

        GL20.glUseProgram(savedProg);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, savedVbo);
        GL30.glBindVertexArray(savedVao);
        GL11.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3]);
        GL11.glScissor(savedScissorBox[0], savedScissorBox[1], savedScissorBox[2], savedScissorBox[3]);
        GL11.glColorMask(savedColorMask.get(0) != 0, savedColorMask.get(1) != 0, savedColorMask.get(2) != 0, savedColorMask.get(3) != 0);
        GL20.glBlendEquationSeparate(savedBlendEqRgb, savedBlendEqA);
        org.lwjgl.opengl.GL14.glBlendFuncSeparate(savedBlendSrcRgb, savedBlendDstRgb, savedBlendSrcA, savedBlendDstA);
        if (savedBlend) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
        if (savedDepth) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(savedDepthMask);
        if (savedScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST); else GL11.glDisable(GL11.GL_SCISSOR_TEST);
        if (savedCull) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
    }

    private static void blitPass(int srcTex, int dstIdx, float dx, float dy) {
        bindFboSynced(GL30.GL_FRAMEBUFFER, FBO[dstIdx]);
        GL11.glViewport(0, 0, TARGET_W[dstIdx], TARGET_H[dstIdx]);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, srcTex);
        GL20.glUniform2f(uBlurDir, dx, dy);
        GL11.glDrawArrays(GL11.GL_TRIANGLE_STRIP, 0, 4);
    }

    private static void initGl() throws Exception {
        initialized = true;
        String vert = readResource("/assets/pylive/shaders/glass_blur.vert");
        String blurFrag = readResource("/assets/pylive/shaders/glass_blur.frag");
        String glassFrag = readResource("/assets/pylive/shaders/glass.frag");

        blurProgram = linkProgram(vert, blurFrag);
        glassProgram = linkProgram(vert, glassFrag);

        // Cache all uniform locations once
        uBlurTex = GL20.glGetUniformLocation(blurProgram, "u_Texture");
        uBlurDir = GL20.glGetUniformLocation(blurProgram, "u_Direction");

        uScreenSize = GL20.glGetUniformLocation(glassProgram, "u_ScreenSize");
        uBounds = GL20.glGetUniformLocation(glassProgram, "u_Bounds");
        uRadius = GL20.glGetUniformLocation(glassProgram, "u_Radius");
        uGuiScale = GL20.glGetUniformLocation(glassProgram, "u_GuiScale");
        uSoft = GL20.glGetUniformLocation(glassProgram, "u_Soft");
        uFrost = GL20.glGetUniformLocation(glassProgram, "u_Frost");
        uFrostMix = GL20.glGetUniformLocation(glassProgram, "u_FrostMix");
        uTint = GL20.glGetUniformLocation(glassProgram, "u_Tint");
        uMaxLuma = GL20.glGetUniformLocation(glassProgram, "u_MaxLuma");
        uSaturation = GL20.glGetUniformLocation(glassProgram, "u_Saturation");
        uRefraction = GL20.glGetUniformLocation(glassProgram, "u_Refraction");
        uBevel = GL20.glGetUniformLocation(glassProgram, "u_Bevel");
        uDispersion = GL20.glGetUniformLocation(glassProgram, "u_Dispersion");
        uHighlight = GL20.glGetUniformLocation(glassProgram, "u_Highlight");
        uOpacity = GL20.glGetUniformLocation(glassProgram, "u_Opacity");

        float[] quad = {
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        };
        int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int prevVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        vao = GL30.glGenVertexArrays();
        vbo = GL15.glGenBuffers();
        GL30.glBindVertexArray(vao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
        FloatBuffer fb = org.lwjgl.BufferUtils.createFloatBuffer(quad.length);
        fb.put(quad).flip();
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, fb, GL15.GL_STATIC_DRAW);

        GL20.glEnableVertexAttribArray(0);
        GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, 16, 0);
        GL20.glEnableVertexAttribArray(1);
        GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, 16, 8);
        GL30.glBindVertexArray(prevVao);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevVbo);
    }

    private static void resizeTargets(int w, int h) {
        fbW = w;
        fbH = h;
        if (captureTex == -1) captureTex = GL11.glGenTextures();
        setupTex(captureTex, w, h);

        int hw = Math.max(1, w / 2), hh = Math.max(1, h / 2);
        int sw = Math.max(1, w / 4), sh = Math.max(1, h / 4);
        int fw = Math.max(1, w / 8), fh = Math.max(1, h / 8);
        int[] ws = {hw, sw, sw, fw, fw};
        int[] hs = {hh, sh, sh, fh, fh};

        for (int i = 0; i < 5; i++) {
            TARGET_W[i] = ws[i];
            TARGET_H[i] = hs[i];
            if (FBO[i] == 0) FBO[i] = GL30.glGenFramebuffers();
            if (TEX[i] == 0) TEX[i] = GL11.glGenTextures();
            setupTex(TEX[i], ws[i], hs[i]);
            bindFboSynced(GL30.GL_FRAMEBUFFER, FBO[i]);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, TEX[i], 0);
        }
    }

    private static void setupTex(int tex, int w, int h) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
    }

    private static int linkProgram(String vertSrc, String fragSrc) {
        int vs = compileShader(GL20.GL_VERTEX_SHADER, vertSrc);
        int fs = compileShader(GL20.GL_FRAGMENT_SHADER, fragSrc);
        int prog = GL20.glCreateProgram();
        GL20.glAttachShader(prog, vs);
        GL20.glAttachShader(prog, fs);
        GL20.glBindAttribLocation(prog, 0, "a_Pos");
        GL20.glBindAttribLocation(prog, 1, "a_Uv");
        GL20.glLinkProgram(prog);
        if (GL20.glGetProgrami(prog, GL20.GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("Shader link error: " + GL20.glGetProgramInfoLog(prog));
        }
        GL20.glDeleteShader(vs);
        GL20.glDeleteShader(fs);
        return prog;
    }

    private static int compileShader(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("Shader compile error: " + GL20.glGetShaderInfoLog(s));
        }
        return s;
    }

    private static String readResource(String path) throws Exception {
        try (InputStream is = GlassBackdropRenderer.class.getResourceAsStream(path)) {
            if (is == null) throw new IllegalStateException("Missing shader: " + path);
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static final class GL14Compat {
        static final int GL_BLEND_SRC_RGB = org.lwjgl.opengl.GL14.GL_BLEND_SRC_RGB;
        static final int GL_BLEND_DST_RGB = org.lwjgl.opengl.GL14.GL_BLEND_DST_RGB;
        static final int GL_BLEND_SRC_ALPHA = org.lwjgl.opengl.GL14.GL_BLEND_SRC_ALPHA;
        static final int GL_BLEND_DST_ALPHA = org.lwjgl.opengl.GL14.GL_BLEND_DST_ALPHA;
    }
}
