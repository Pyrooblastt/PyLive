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
package com.pyroblast.pylive.util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Runtime environment helper to detect Android launchers (Zalith Launcher, PojavLauncher, FCL, etc.)
 * where external Linux binaries (yt-dlp, ffmpeg, python3) and javax.sound.sampled mixers are unavailable.
 */
public final class PlatformEnv {
    private static final boolean ANDROID = detectAndroid();

    private PlatformEnv() {}

    public static boolean isAndroid() {
        return ANDROID;
    }

    public static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static boolean detectAndroid() {
        try {
            if (System.getenv("ANDROID_ROOT") != null || System.getenv("ANDROID_DATA") != null) {
                return true;
            }
            if (System.getenv("POJAV_RENDERER") != null || System.getenv("POJAV_NATIVEDIR") != null
                || System.getenv("ZALITH_VERSION") != null || System.getenv("FCL_NATIVEDIR") != null) {
                return true;
            }
            String userDir = System.getProperty("user.dir", "").toLowerCase(Locale.ROOT);
            String home = System.getProperty("user.home", "").toLowerCase(Locale.ROOT);
            if (userDir.contains("/storage/emulated/") || userDir.contains("/data/user/") || userDir.contains("/data/data/")
                || home.contains("/storage/emulated/") || home.contains("/data/user/") || home.contains("/data/data/")) {
                return true;
            }
            String vm = System.getProperty("java.vm.name", "").toLowerCase(Locale.ROOT);
            String vendor = System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT);
            if (vm.contains("android") || vendor.contains("android")) {
                return true;
            }
            if (Files.exists(Path.of("/system/build.prop")) || Files.exists(Path.of("/system/bin/app_process"))) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
