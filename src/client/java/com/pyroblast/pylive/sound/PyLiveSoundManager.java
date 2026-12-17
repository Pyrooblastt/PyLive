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
package com.pyroblast.pylive.sound;

import com.pyroblast.pylive.config.PyLiveConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class PyLiveSoundManager {
    public record SoundOption(String key, String label) {}

    public static final List<SoundOption> CLICK_SOUNDS = List.of(
        new SoundOption("ui.click.default", "Classic Click"),
        new SoundOption("ui.click.1", "Soft Pop 1"),
        new SoundOption("ui.click.2", "Soft Pop 2"),
        new SoundOption("ui.click.3", "Soft Pop 3"),
        new SoundOption("vanilla", "Vanilla Click")
    );

    public static final List<SoundOption> NOTIF_SOUNDS = List.of(
        new SoundOption("event.chat", "Sound 1"),
        new SoundOption("event.follow", "Sound 2"),
        new SoundOption("event.join", "Sound 3"),
        new SoundOption("event.share", "Sound 4"),
        new SoundOption("event.gift", "Sound 5"),
        new SoundOption("event.gift_combo", "Sound 6"),
        new SoundOption("event.milestone", "Sound 7"),
        new SoundOption("music.request", "Sound 8"),
        new SoundOption("notif.crystal_ding", "Sound 9 (Crystal Ding)"),
        new SoundOption("notif.popcorn", "Sound 10"),
        new SoundOption("notif.chime", "Sound 11"),
        new SoundOption("notif.retro_bloop", "Sound 12 (Retro Bloop)"),
        new SoundOption("notif.soft_pulse", "Sound 13 (Soft Pulse)"),
        new SoundOption("notif.spark_pop", "Sound 14 (Spark Pop)"),
        new SoundOption("notif.breeze_chime", "Sound 15 (Breeze Chime)"),
        new SoundOption("notif.boing_plink", "Sound 16 (Playful Plink)"),
        new SoundOption("notif.glass_drop", "Sound 17 (Glass Drop)"),
        new SoundOption("notif.coin_spark", "Sound 18 (Coin Spark)"),
        new SoundOption("notif.velvet_drop", "Sound 19"),
        new SoundOption("notif.bubble_pop", "Sound 20"),
        new SoundOption("notif.ping_warm_fifth", "Sound 21 (Warm Fifth)"),
        new SoundOption("notif.velvet_snappy", "Sound 22 (Velvet Snappy)"),
        new SoundOption("notif.velvet_mirror", "Sound 23 (Velvet Mirror)"),
        new SoundOption("notif.bubble_close", "Sound 24 (Bubble Close)")
    );

    private static final Map<String, Long> LAST_PLAYED = new ConcurrentHashMap<>();
    private static volatile String lastMultiClickKey = "";

    public static final String UI_CLICK = "ui.click";
    public static final String UI_TOGGLE = "ui.toggle";
    public static final String UI_OPEN = "ui.open";
    public static final String UI_CLOSE = "ui.close";
    public static final String UI_ERROR = "ui.error";
    public static final String EVENT_CHAT = "event.chat";
    public static final String EVENT_FOLLOW = "event.follow";
    public static final String EVENT_JOIN = "event.join";
    public static final String EVENT_SHARE = "event.share";
    public static final String EVENT_GIFT = "event.gift";
    public static final String EVENT_GIFT_COMBO = "event.gift_combo";
    public static final String EVENT_MILESTONE = "event.milestone";
    public static final String MUSIC_REQUEST = "music.request";
    public static final String MUSIC_SKIP = "music.skip";

    private PyLiveSoundManager() {}

    public static String normalizeLegacyKey(String key) {
        if (key == null) return null;
        return switch (key) {
            case "notif.gmail" -> "notif.crystal_ding";
            case "notif.fb_messenger_2013" -> "notif.retro_bloop";
            case "notif.messenger" -> "notif.soft_pulse";
            case "notif.pixel_popcorn" -> "notif.spark_pop";
            case "notif.google_chat" -> "notif.breeze_chime";
            case "notif.whatsapp_meme" -> "notif.boing_plink";
            case "notif.iphone_msg" -> "notif.glass_drop";
            case "notif.apple_pay" -> "notif.coin_spark";
            default -> key;
        };
    }

    public static String labelFor(String key) {
        if (key == null) return "Default";
        key = normalizeLegacyKey(key);
        for (SoundOption opt : NOTIF_SOUNDS) {
            if (opt.key().equals(key)) return opt.label();
        }
        for (SoundOption opt : CLICK_SOUNDS) {
            if (opt.key().equals(key)) return opt.label();
        }
        return key;
    }

    public static String nextClickSound(String currentKey) {
        for (int i = 0; i < CLICK_SOUNDS.size(); i++) {
            if (CLICK_SOUNDS.get(i).key().equals(currentKey)) {
                return CLICK_SOUNDS.get((i + 1) % CLICK_SOUNDS.size()).key();
            }
        }
        return CLICK_SOUNDS.get(0).key();
    }

    public static String nextNotifSound(String currentKey) {
        currentKey = normalizeLegacyKey(currentKey);
        for (int i = 0; i < NOTIF_SOUNDS.size(); i++) {
            if (NOTIF_SOUNDS.get(i).key().equals(currentKey)) {
                return NOTIF_SOUNDS.get((i + 1) % NOTIF_SOUNDS.size()).key();
            }
        }
        return NOTIF_SOUNDS.get(0).key();
    }

    private static String resolveClickSound(PyLiveConfig cfg) {
        if (cfg.sfxClickMode == PyLiveConfig.ClickSfxMode.MONO) {
            return (cfg.sfxClickMonoSound == null || cfg.sfxClickMonoSound.isBlank())
                ? "ui.click.1" : cfg.sfxClickMonoSound;
        }
        List<String> pool = cfg.sfxClickMultiPool;
        if (pool == null || pool.isEmpty()) {
            return "ui.click";
        }
        if (pool.size() == 1) {
            return pool.get(0);
        }
        // Pick random sound from enabled pool, avoiding immediate repeat for snappy feel
        String picked = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        for (int tries = 0; tries < 3 && picked.equals(lastMultiClickKey); tries++) {
            picked = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        }
        lastMultiClickKey = picked;
        return picked;
    }

    public static void play(String soundKey) {
        play(soundKey, 1.0f);
    }

    public static void play(String soundKey, float pitch) {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!cfg.sfxEnabled || cfg.sfxVolume <= 0.01f) return;

        // Per-category enable checks + customizable sound key resolution
        String resolvedKey = soundKey;
        switch (soundKey) {
            case UI_CLICK -> {
                if (!cfg.sfxUiEnabled) return;
                resolvedKey = UI_CLICK; // Patented Velvet Drop UI click
            }
            case UI_TOGGLE -> {
                if (!cfg.sfxUiEnabled) return;
                resolvedKey = UI_TOGGLE; // Patented Bubble Pop UI toggle
            }
            case UI_OPEN -> {
                if (!cfg.sfxUiEnabled) return;
                resolvedKey = UI_OPEN; // Patented Velvet Drop open / bubble merge
            }
            case UI_CLOSE -> {
                if (!cfg.sfxUiEnabled) return;
                resolvedKey = UI_CLOSE; // Patented Bubble Pop close
            }
            case UI_ERROR -> { if (!cfg.sfxUiEnabled) return; }
            case EVENT_CHAT -> { if (!cfg.sfxChatEnabled) return; resolvedKey = cfg.sfxSoundChat; }
            case EVENT_FOLLOW -> { if (!cfg.sfxFollowEnabled) return; resolvedKey = cfg.sfxSoundFollow; }
            case EVENT_JOIN -> { if (!cfg.sfxJoinEnabled) return; resolvedKey = cfg.sfxSoundJoin; }
            case EVENT_SHARE -> { if (!cfg.sfxShareEnabled) return; resolvedKey = cfg.sfxSoundShare; }
            case EVENT_GIFT -> { if (!cfg.sfxGiftEnabled) return; resolvedKey = cfg.sfxSoundGift; }
            case EVENT_GIFT_COMBO -> {
                if (!cfg.sfxGiftEnabled) return;
                resolvedKey = "event.gift".equals(cfg.sfxSoundGift) ? EVENT_GIFT_COMBO : cfg.sfxSoundGift;
            }
            case EVENT_MILESTONE -> { if (!cfg.sfxMilestoneEnabled) return; resolvedKey = cfg.sfxSoundMilestone; }
            case MUSIC_REQUEST, MUSIC_SKIP -> { if (!cfg.sfxMusicEnabled) return; }
            default -> {}
        }

        long now = System.currentTimeMillis();
        long prev = LAST_PLAYED.getOrDefault(soundKey, 0L);
        if (!soundKey.startsWith("ui.") && cfg.sfxCooldownMs > 0 && (now - prev) < cfg.sfxCooldownMs) {
            return;
        }
        LAST_PLAYED.put(soundKey, now);

        playRaw(resolvedKey, pitch, cfg.sfxVolume);
    }

    /** Immediately previews a sound from the Sound Settings screen (ignores cooldown). */
    public static void preview(String soundKey) {
        PyLiveConfig cfg = PyLiveConfig.get();
        float vol = Math.max(0.2f, cfg.sfxVolume);
        String key = soundKey;
        playRaw(key, 1.0f, vol);
    }

    private static void playRaw(String key, float pitch, float volume) {
        if (key == null || key.isBlank()) return;
        final String resolvedKey = normalizeLegacyKey(key);
        Minecraft mc = Minecraft.getInstance();
        Runnable task = () -> {
            try {
                if (mc.getSoundManager() == null) return;
                SoundEvent event;
                if ("vanilla".equalsIgnoreCase(resolvedKey)) {
                    event = SoundEvents.UI_BUTTON_CLICK.value();
                } else {
                    Identifier id = Identifier.fromNamespaceAndPath("pylive", resolvedKey);
                    WeighedSoundEvents registered = mc.getSoundManager().getSoundEvent(id);
                    if (registered != null) {
                        event = SoundEvent.createVariableRangeEvent(id);
                    } else if (resolvedKey.startsWith("ui.")) {
                        event = SoundEvents.UI_BUTTON_CLICK.value();
                    } else {
                        event = SoundEvent.createVariableRangeEvent(id);
                    }
                }

                // If the Minecraft UI sound slider is muted (0%) while Master is audible, route through MASTER
                boolean uiMuted = mc.options != null
                    && mc.options.getSoundSourceVolume(SoundSource.UI) <= 0.01f
                    && mc.options.getSoundSourceVolume(SoundSource.MASTER) > 0.01f;

                if (uiMuted) {
                    mc.getSoundManager().play(new SimpleSoundInstance(
                        event.location(),
                        SoundSource.MASTER,
                        volume,
                        pitch,
                        SoundInstance.createUnseededRandom(),
                        false,
                        0,
                        SoundInstance.Attenuation.NONE,
                        0.0, 0.0, 0.0,
                        true
                    ));
                } else {
                    mc.getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
                }
            } catch (Throwable ignored) {}
        };
        if (mc.isSameThread()) {
            task.run();
        } else {
            mc.execute(task);
        }
    }

    // Radial audio feedback: constant volume, UI/Master category, 40ms throttle, non-stacking
    public static final String RADIAL_FEEDBACK_SOUND_ID = "ui.click";
    private static volatile long lastRadialSoundMs = 0L;
    private static volatile SoundInstance activeRadialSound = null;

    public static void playRadialFeedback(float pitch) {
        PyLiveConfig cfg = PyLiveConfig.get();
        playRadialFeedback(resolveClickSound(cfg), pitch);
    }

    public static void playRadialFeedback(String soundPath, float pitch) {
        long now = System.currentTimeMillis();
        if (now - lastRadialSoundMs < 40L) return;
        lastRadialSoundMs = now;
        final float safePitch = Math.clamp(pitch, 0.5f, 2.0f);
        final float constVol = 0.55f;
        final String path = (soundPath == null || soundPath.isBlank())
            ? RADIAL_FEEDBACK_SOUND_ID : soundPath;
        Minecraft mc = Minecraft.getInstance();
        Runnable task = () -> {
            try {
                if (mc.getSoundManager() == null) return;
                if (activeRadialSound != null) {
                    mc.getSoundManager().stop(activeRadialSound);
                    activeRadialSound = null;
                }
                Identifier id;
                if ("vanilla".equalsIgnoreCase(path)) {
                    id = SoundEvents.UI_BUTTON_CLICK.value().location();
                } else {
                    Identifier customId = Identifier.fromNamespaceAndPath("pylive", path);
                    WeighedSoundEvents reg = mc.getSoundManager().getSoundEvent(customId);
                    id = (reg != null) ? customId : SoundEvents.UI_BUTTON_CLICK.value().location();
                }
                boolean uiMuted = mc.options != null
                    && mc.options.getSoundSourceVolume(SoundSource.UI) <= 0.01f
                    && mc.options.getSoundSourceVolume(SoundSource.MASTER) > 0.01f;
                SoundSource cat = uiMuted ? SoundSource.MASTER : SoundSource.UI;
                SimpleSoundInstance inst = new SimpleSoundInstance(
                    id,
                    cat,
                    constVol,
                    safePitch,
                    SoundInstance.createUnseededRandom(),
                    false,
                    0,
                    SoundInstance.Attenuation.NONE,
                    0.0, 0.0, 0.0,
                    true
                );
                activeRadialSound = inst;
                mc.getSoundManager().play(inst);
            } catch (Throwable ignored) {}
        };
        if (mc.isSameThread()) task.run();
        else mc.execute(task);
    }
}
