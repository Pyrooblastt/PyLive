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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Frame-rate independent animation & spring physics utilities for PyLive's Liquid-Glass UI & Dynamic Island.
 */
public final class UiAnim {
    private static final Map<String, Float> SMOOTH_VALUES = new ConcurrentHashMap<>();

    private UiAnim() {}

    /** Exponential decay interpolation: smooth, frame-rate independent approach toward target. */
    public static float expDecay(float current, float target, float speed, float dt) {
        if (Math.abs(target - current) < 0.0005f) return target;
        float k = 1.0f - (float) Math.exp(-Math.max(0.1f, speed) * Math.clamp(dt, 0.001f, 0.1f));
        return current + (target - current) * k;
    }

    /** Keyed smooth value tracker (useful for hover/focus/fade progress without boilerplate fields). */
    public static float smooth(String key, float target, float speed, float dt) {
        float cur = SMOOTH_VALUES.getOrDefault(key, target);
        float next = expDecay(cur, target, speed, dt);
        SMOOTH_VALUES.put(key, next);
        return next;
    }

    public static void clearKeyed() {
        SMOOTH_VALUES.clear();
    }

    /** Critically/under-damped spring state for fluid Dynamic Island morphing. */
    public static final class Spring {
        public float value;
        public float velocity;

        public Spring(float initial) {
            this.value = initial;
            this.velocity = 0.0f;
        }

        public void snap(float v) {
            this.value = v;
            this.velocity = 0.0f;
        }

        /**
         * Advances spring toward target using semi-implicit Euler integration.
         * Typical responsive UI values: stiffness = 240..360, damping = 22..32.
         */
        public float step(float target, float stiffness, float damping, float dt) {
            float clampedDt = Math.clamp(dt, 0.001f, 0.05f);
            float force = (target - value) * stiffness;
            float damp = velocity * damping;
            velocity += (force - damp) * clampedDt;
            value += velocity * clampedDt;
            if (Math.abs(target - value) < 0.05f && Math.abs(velocity) < 0.05f) {
                value = target;
                velocity = 0.0f;
            }
            return value;
        }
    }

    public static float easeOutCubic(float t) {
        float c = Math.clamp(t, 0.0f, 1.0f);
        float inv = 1.0f - c;
        return 1.0f - inv * inv * inv;
    }

    public static float easeOutBack(float t) {
        float c = Math.clamp(t, 0.0f, 1.0f);
        float c1 = 1.70158f;
        float c3 = c1 + 1.0f;
        float x = c - 1.0f;
        return 1.0f + c3 * x * x * x + c1 * x * x;
    }

    /** Linearly interpolates two ARGB colors. */
    public static int lerpArgb(int c0, int c1, float t) {
        float k = Math.clamp(t, 0.0f, 1.0f);
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * k);
        int r = Math.round(r0 + (r1 - r0) * k);
        int g = Math.round(g0 + (g1 - g0) * k);
        int b = Math.round(b0 + (b1 - b0) * k);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Scales the alpha channel of an ARGB color. */
    public static int withAlpha(int argb, float alphaMul) {
        int a = Math.clamp(Math.round(((argb >>> 24) & 0xFF) * Math.clamp(alphaMul, 0.0f, 1.0f)), 0, 255);
        return (a << 24) | (argb & 0x00FFFFFF);
    }
}
