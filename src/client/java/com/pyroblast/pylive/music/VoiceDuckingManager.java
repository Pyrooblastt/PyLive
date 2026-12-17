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
package com.pyroblast.pylive.music;

import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.util.PlatformEnv;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayList;
import java.util.List;

/**
 * Real-time Voice Ducking engine (Podcast / Radio Auto-Ducking):
 * - HOLD_HOTKEY mode: hold the configured Voice Duck key (default `) to duck music smoothly.
 * - AUTO_MIC mode: listens to the chosen desktop microphone via javax.sound.sampled TargetDataLine,
 *   computes RMS dBFS every 20 ms, and ducks music with fast attack + configurable hold + smooth release.
 * - On Android (PojavLauncher/Zalith), javax.sound.sampled is unavailable so AUTO_MIC is cleanly disabled
 *   without touching AudioSystem or spawning failing threads.
 * - On desktop, enforces a 15-second cooldown after microphone errors to prevent per-tick retry storms.
 */
public final class VoiceDuckingManager {
    private static final AudioFormat MIC_FORMAT = new AudioFormat(16000f, 16, 1, true, false);
    private static final long MIC_RETRY_COOLDOWN_MS = 15_000L;

    private static volatile boolean running = false;
    private static volatile String activeDeviceName = "";
    private static volatile Thread micThread;
    private static volatile TargetDataLine activeLine;

    private static volatile float currentDbfs = -90f;
    private static volatile long lastVoiceActiveMs = 0L;
    private static volatile boolean hotkeyHeld = false;
    private static volatile float duckMultiplier = 1.0f;
    private static volatile String statusText = "Idle";
    private static volatile long nextMicRetryMs = 0L;

    private VoiceDuckingManager() {}

    public static float getCurrentDbfs() { return currentDbfs; }
    public static float getDuckMultiplier() { return duckMultiplier; }
    public static boolean isDuckingActive() { return duckMultiplier < 0.98f; }
    public static String getStatusText() { return statusText; }

    public static void setHotkeyHeld(boolean held) {
        hotkeyHeld = held;
    }

    /** Lists available capture mixer names for the Dashboard Microphone dropdown. */
    public static List<String> listMicDevices() {
        List<String> list = new ArrayList<>();
        list.add("Default");
        if (PlatformEnv.isAndroid()) {
            return list;
        }
        try {
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, MIC_FORMAT);
            for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
                try {
                    Mixer m = AudioSystem.getMixer(mi);
                    if (m.isLineSupported(info)) {
                        String name = mi.getName();
                        if (name != null && !name.isBlank() && !list.contains(name)) {
                            list.add(name);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return list;
    }

    /** Called every client tick (20 Hz) to update smooth attack/release ducking envelope & mic thread lifecycle. */
    public static void tick() {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (cfg == null || cfg.voiceDuckMode == PyLiveConfig.VoiceDuckMode.OFF) {
            if (running) stopMicCapture();
            duckMultiplier = duckMultiplier + (1.0f - duckMultiplier) * 0.25f;
            if (duckMultiplier > 0.995f) duckMultiplier = 1.0f;
            currentDbfs = -90f;
            statusText = "Off";
            return;
        }

        if (cfg.voiceDuckMode == PyLiveConfig.VoiceDuckMode.AUTO_MIC) {
            if (PlatformEnv.isAndroid()) {
                if (running) stopMicCapture();
                currentDbfs = -90f;
                statusText = "Mic N/A on Android (use Hotkey)";
            } else {
                ensureMicRunning(cfg.voiceDuckMicDevice);
            }
        } else {
            if (running) stopMicCapture();
            currentDbfs = hotkeyHeld ? -10f : -90f;
            statusText = hotkeyHeld ? "Ducking (Hotkey)" : "Ready (Hotkey)";
        }

        boolean voiceTriggered;
        long now = System.currentTimeMillis();
        if (cfg.voiceDuckMode == PyLiveConfig.VoiceDuckMode.HOLD_HOTKEY) {
            voiceTriggered = hotkeyHeld;
            if (voiceTriggered) lastVoiceActiveMs = now;
        } else if (PlatformEnv.isAndroid()) {
            voiceTriggered = false;
        } else {
            if (currentDbfs >= cfg.voiceDuckThresholdDb) {
                lastVoiceActiveMs = now;
            }
            voiceTriggered = (now - lastVoiceActiveMs) <= cfg.voiceDuckHoldMs;
            if (running) {
                statusText = voiceTriggered
                    ? String.format("Ducking (%.0f dB)", currentDbfs)
                    : String.format("Listening (%.0f dB)", currentDbfs);
            }
        }

        float target = voiceTriggered ? Math.clamp(cfg.voiceDuckVolume, 0.05f, 0.90f) : 1.0f;
        float attackAlpha = Math.clamp(50f / Math.max(20, cfg.voiceDuckAttackMs), 0.15f, 0.85f);
        float releaseAlpha = Math.clamp(50f / Math.max(50, cfg.voiceDuckReleaseMs), 0.03f, 0.45f);
        float alpha = (target < duckMultiplier) ? attackAlpha : releaseAlpha;
        duckMultiplier = duckMultiplier + (target - duckMultiplier) * alpha;
        if (Math.abs(target - duckMultiplier) < 0.004f) duckMultiplier = target;
    }

    private static synchronized void ensureMicRunning(String desiredDevice) {
        if (PlatformEnv.isAndroid()) return;
        String dev = (desiredDevice == null || desiredDevice.isBlank()) ? "Default" : desiredDevice;
        if (running && dev.equals(activeDeviceName)) return;

        // Enforce cooldown if a previous open/capture attempt failed recently (prevents 20 Hz error storms)
        long now = System.currentTimeMillis();
        if (!running && dev.equals(activeDeviceName) && now < nextMicRetryMs) {
            return;
        }

        stopMicCapture();
        activeDeviceName = dev;
        running = true;
        statusText = "Starting mic...";

        Thread t = new Thread(() -> captureLoop(dev), "PyLive-VoiceDuck");
        t.setDaemon(true);
        micThread = t;
        t.start();
    }

    public static synchronized void stopMicCapture() {
        running = false;
        TargetDataLine line = activeLine;
        activeLine = null;
        if (line != null) {
            try { line.stop(); } catch (Throwable ignored) {}
            try { line.close(); } catch (Throwable ignored) {}
        }
        Thread t = micThread;
        micThread = null;
        if (t != null) t.interrupt();
    }

    private static void captureLoop(String deviceName) {
        TargetDataLine line = null;
        try {
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, MIC_FORMAT);
            if (!"Default".equalsIgnoreCase(deviceName)) {
                for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
                    if (deviceName.equalsIgnoreCase(mi.getName())) {
                        Mixer m = AudioSystem.getMixer(mi);
                        if (m.isLineSupported(info)) {
                            line = (TargetDataLine) m.getLine(info);
                            break;
                        }
                    }
                }
            }
            if (line == null) {
                if (!AudioSystem.isLineSupported(info)) {
                    statusText = "No microphone found";
                    nextMicRetryMs = System.currentTimeMillis() + MIC_RETRY_COOLDOWN_MS;
                    running = false;
                    return;
                }
                line = (TargetDataLine) AudioSystem.getLine(info);
            }
            line.open(MIC_FORMAT, 3200);
            line.start();
            activeLine = line;
            nextMicRetryMs = 0L;

            byte[] buf = new byte[640]; // 20 ms @ 16 kHz mono 16-bit
            while (running && !Thread.currentThread().isInterrupted()) {
                int n = line.read(buf, 0, buf.length);
                if (n <= 1) continue;
                double sumSq = 0.0;
                int samples = n / 2;
                for (int i = 0; i + 1 < n; i += 2) {
                    short s = (short) ((buf[i] & 0xFF) | (buf[i + 1] << 8));
                    double norm = s / 32768.0;
                    sumSq += norm * norm;
                }
                double rms = Math.sqrt(sumSq / Math.max(1, samples));
                float db = (rms < 1e-5) ? -90f : (float) (20.0 * Math.log10(rms));
                // Smooth meter slightly so brief keyboard clicks don't spike wildly
                currentDbfs = currentDbfs * 0.45f + db * 0.55f;
            }
        } catch (Throwable ex) {
            statusText = "Mic error (retrying in 15s)";
            nextMicRetryMs = System.currentTimeMillis() + MIC_RETRY_COOLDOWN_MS;
            currentDbfs = -90f;
        } finally {
            running = false;
            if (line != null) {
                try { line.stop(); } catch (Throwable ignored) {}
                try { line.close(); } catch (Throwable ignored) {}
            }
            if (activeLine == line) activeLine = null;
        }
    }
}
