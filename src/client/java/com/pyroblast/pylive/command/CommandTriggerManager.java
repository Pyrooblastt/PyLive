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
package com.pyroblast.pylive.command;

import com.pyroblast.pylive.util.McUiCompat;
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.sound.PyLiveSoundManager;
import com.pyroblast.pylive.stream.GiftCatalog;
import com.pyroblast.pylive.stream.StreamEvent;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.network.chat.Component;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Executes viewer-triggered Minecraft commands via a non-blocking tick queue.
 * Supports FOLLOW, SHARE, JOIN, GIFT (by exact Gift ID, Custom Gift ID+Name, or Any Gift min coins),
 * USER_TAP_MILESTONE, and LIVE_TAP_MILESTONE, with spam-friendly execution.
 */
public final class CommandTriggerManager {
    private static final Queue<QueuedCommand> COMMAND_QUEUE = new ConcurrentLinkedQueue<>();
    private static final Map<String, Integer> USER_TAPS = new ConcurrentHashMap<>();
    private static final Map<PyLiveConfig.CommandRule, Long> NEXT_LIVE_MILESTONE = new IdentityHashMap<>();
    private static final Set<String> TRIGGERED_GIFT_COMBOS = ConcurrentHashMap.newKeySet();
    private static final Map<String, Integer> STREAK_TOTAL = new ConcurrentHashMap<>();
    private static final Map<String, Set<String>> ONCE_PER_USER_TRIGGERED = new ConcurrentHashMap<>();

    private static long totalLiveTaps = 0;
    private static long liveTapBaseline = -1L;
    private static volatile boolean panicPaused = false;
    private static volatile boolean waitingRespawn = false;
    private static volatile int respawnGraceTicks = 0;
    private static final int RESPAWN_GRACE_DELAY_TICKS = 25;

    private record QueuedCommand(String command, String popupText) {}

    private CommandTriggerManager() {}

    public static boolean isPanicPaused() { return panicPaused; }

    public static void togglePanicPause() {
        panicPaused = !panicPaused;
        if (panicPaused) {
            COMMAND_QUEUE.clear();
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            McUiCompat.sendSystemMessage(mc.player, 
                Component.literal(panicPaused ? "§c[PyLive] Command Triggers PAUSED" : "§a[PyLive] Command Triggers RESUMED")
            );
        }
    }

    public static long getTotalLiveTaps() { return totalLiveTaps; }

    public static void resetSessionCounters() {
        USER_TAPS.clear();
        NEXT_LIVE_MILESTONE.clear();
        TRIGGERED_GIFT_COMBOS.clear();
        STREAK_TOTAL.clear();
        ONCE_PER_USER_TRIGGERED.clear();
        totalLiveTaps = 0;
        liveTapBaseline = -1L;
        COMMAND_QUEUE.clear();
        waitingRespawn = false;
        respawnGraceTicks = 0;
        PyroEventManager.clearOnWorldLeave();
    }

    public static void clearQueueOnWorldLeave() {
        // Keep ONCE_PER_USER_TRIGGERED intact across world switches/relogs during the same live session
        COMMAND_QUEUE.clear();
        waitingRespawn = false;
        respawnGraceTicks = 0;
        PyroEventManager.clearOnWorldLeave();
    }

    public static void handleEvent(StreamEvent event) {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!cfg.commandTriggersEnabled || panicPaused) return;

        if (event.type() == StreamEvent.Type.LIKE) {
            int userTotal = USER_TAPS.merge(event.username(), Math.max(1, event.count()), Integer::sum);
            int tapCount = Math.max(1, event.count());
            // TikTok reports the room's CUMULATIVE like total. Count only taps seen since we connected,
            // otherwise the first event (e.g. total 1942) fires every milestone below it at once.
            long sessionTaps = totalLiveTaps + tapCount;
            if (event.totalLikes() > 0) {
                if (liveTapBaseline < 0) liveTapBaseline = Math.max(0L, event.totalLikes() - tapCount);
                sessionTaps = Math.max(0L, event.totalLikes() - liveTapBaseline);
            }
            totalLiveTaps = Math.max(totalLiveTaps + tapCount, sessionTaps);

            for (PyLiveConfig.CommandRule rule : cfg.commandRules) {
                if (!rule.enabled || rule.threshold <= 0) continue;
                if ("USER_TAP_MILESTONE".equals(rule.triggerType)) {
                    int prev = userTotal - Math.max(1, event.count());
                    int times = (userTotal / rule.threshold) - (prev / rule.threshold);
                    if (times > 0) {
                        int runs = (rule.allowSpam && !rule.oncePerUser) ? Math.min(times, 10) : 1;
                        for (int i = 0; i < runs; i++) {
                            enqueueRule(rule, event, userTotal, null);
                        }
                        PyLiveSoundManager.play(PyLiveSoundManager.EVENT_MILESTONE);
                    }
                } else if ("LIVE_TAP_MILESTONE".equals(rule.triggerType)) {
                    long nextTarget = NEXT_LIVE_MILESTONE.computeIfAbsent(rule, r -> (long) r.threshold);
                    while (totalLiveTaps >= nextTarget) {
                        enqueueRule(rule, event, userTotal, null);
                        PyLiveSoundManager.play(PyLiveSoundManager.EVENT_MILESTONE);
                        if (!rule.repeatEveryThreshold) {
                            nextTarget = Long.MAX_VALUE;
                            break;
                        }
                        nextTarget += rule.threshold;
                    }
                    NEXT_LIVE_MILESTONE.put(rule, nextTarget);
                }
            }
            return;
        }

        String matchType = switch (event.type()) {
            case FOLLOW -> "FOLLOW";
            case SHARE -> "SHARE";
            case JOIN -> "JOIN";
            case GIFT -> "GIFT";
            default -> "";
        };
        if (matchType.isEmpty()) return;

        if (TRIGGERED_GIFT_COMBOS.size() > 2500) {
            TRIGGERED_GIFT_COMBOS.clear();
            STREAK_TOTAL.clear();
        }

        int giftDelta = 1;
        int streakPrevTotal = 0;
        int streakNewTotal = 1;
        if ("GIFT".equals(matchType)) {
            giftDelta = Math.max(1, event.count());
            String gKey = event.comboGroupId() != null ? event.comboGroupId() : (event.username() + ":" + event.giftId());
            streakNewTotal = STREAK_TOTAL.merge(gKey, giftDelta, Integer::sum);
            streakPrevTotal = streakNewTotal - giftDelta;
        }

        for (PyLiveConfig.CommandRule rule : cfg.commandRules) {
            if (!rule.enabled) continue;
            boolean isMinGiftRule = "GIFT".equals(matchType) && "MIN_GIFT".equals(rule.triggerType);
            if (!isMinGiftRule && !matchType.equals(rule.triggerType)) continue;
            if ("GIFT".equals(matchType)) {
                String targetId = rule.giftId == null ? "" : rule.giftId.trim();
                boolean isAnyRule = isMinGiftRule || targetId.isEmpty() || "ANY".equalsIgnoreCase(targetId);
                long unitCoin = Math.max(0, event.coinValue());
                long threshold = Math.max(1, rule.threshold);
                long prevCoins = unitCoin * streakPrevTotal;
                long newCoins = unitCoin * streakNewTotal;
                int batchCrossings = 0;
                boolean effectiveSpam = rule.allowSpam && !rule.oncePerUser;
                if (isAnyRule) {
                    if (effectiveSpam) {
                        if (unitCoin >= threshold) {
                            batchCrossings = giftDelta;
                        } else {
                            batchCrossings = (int) Math.max(0L, (newCoins / threshold) - (prevCoins / threshold));
                        }
                        if (batchCrossings <= 0) continue;
                    } else {
                        if (!(prevCoins < threshold && newCoins >= threshold)) continue;
                        batchCrossings = 1;
                    }
                } else {
                    if (!matchesSpecificGiftRule(rule, event)) continue;
                    batchCrossings = effectiveSpam ? giftDelta : 1;
                }
                // comboGroupId is unique per streak -> allowSpam=false triggers once per streak and resets on next streak
                if (!effectiveSpam && !TRIGGERED_GIFT_COMBOS.add(rule.id + ":" + event.comboGroupId())) {
                    continue;
                }
                String resolvedGiftName = GiftCatalog.resolveDisplayName(event.giftId(), event.giftName(),
                    (isAnyRule ? null : rule.giftName));
                int runs = effectiveSpam ? Math.min(Math.max(1, batchCrossings), 50) : 1;
                for (int r = 0; r < runs; r++) {
                    enqueueRule(rule, event, USER_TAPS.getOrDefault(event.username(), 0), resolvedGiftName);
                }
            } else {
                enqueueRule(rule, event, USER_TAPS.getOrDefault(event.username(), 0), null);
            }
        }
    }

    private static boolean matchesSpecificGiftRule(PyLiveConfig.CommandRule rule, StreamEvent event) {
        String targetId = rule.giftId == null ? "" : rule.giftId.trim();
        if (event.giftId() != null && targetId.equalsIgnoreCase(event.giftId().trim())) {
            return true;
        }
        if (rule.giftName != null && !rule.giftName.isBlank()
            && event.giftName() != null && rule.giftName.trim().equalsIgnoreCase(event.giftName().trim())) {
            return true;
        }
        return false;
    }

    public static String mapLegacyTokioToPyroEvent(String tokioAction) {
        String key = (tokioAction == null || tokioAction.isBlank()) ? "METEOR" : tokioAction.trim().toUpperCase(java.util.Locale.ROOT);
        return switch (key) {
            case "METEOR_5" -> "METEOR_5";
            case "LASER" -> "LASER";
            case "SUPER_LASER", "SUPER_DUPER_LASER" -> "SUPER_LASER";
            case "MORPH_CREEPER" -> "SPAWN_CREEPER";
            case "MORPH_WARDEN" -> "SPAWN_WARDEN";
            case "MORPH_BLAZE" -> "SPAWN_BLAZE";
            case "MORPH_GHAST" -> "SPAWN_GHAST";
            default -> "METEOR";
        };
    }

    public static String resolveTokioCommand(String tokioAction) {
        String key = (tokioAction == null || tokioAction.isBlank()) ? "METEOR" : tokioAction.trim().toUpperCase(java.util.Locale.ROOT);
        boolean hasTokioMod = FabricLoader.getInstance().isModLoaded("tokio");
        if (hasTokioMod) {
            return switch (key) {
                case "METEOR_5" -> "tokio meteor 5";
                case "LASER" -> "tokio laser";
                case "SUPER_LASER" -> "tokio laser super";
                case "SUPER_DUPER_LASER" -> "tokio laser super duper";
                case "MORPH_CREEPER" -> "tokio morph creeper 30";
                case "MORPH_WARDEN" -> "tokio morph warden 30";
                case "MORPH_BLAZE" -> "tokio morph blaze 30";
                case "MORPH_GHAST" -> "tokio morph ghast 30";
                case "UNMORPH" -> "tokio unmorph";
                default -> "tokio meteor 1";
            };
        }
        // Built-in vanilla fallback when Tokio mod is not installed separately
        return switch (key) {
            case "METEOR_5" -> "summon minecraft:fireball ~ ~14 ~ {ExplosionPower:3b,Motion:[0.0,-0.85,0.0]}";
            case "LASER" -> "summon minecraft:lightning_bolt ~ ~ ~";
            case "SUPER_LASER", "SUPER_DUPER_LASER" -> "summon minecraft:tnt ~ ~2 ~ {fuse:30}";
            case "MORPH_CREEPER" -> "summon minecraft:creeper ~2 ~ ~ {ExplosionRadius:1b}";
            case "MORPH_WARDEN" -> "summon minecraft:warden ~4 ~ ~";
            case "MORPH_BLAZE" -> "summon minecraft:blaze ~2 ~2 ~";
            case "MORPH_GHAST" -> "summon minecraft:ghast ~ ~6 ~";
            case "UNMORPH" -> "effect clear @p";
            default -> "summon minecraft:fireball ~ ~12 ~ {ExplosionPower:2b,Motion:[0.0,-0.8,0.0]}";
        };
    }

    private static String normalizeIdentityKey(String raw) {
        if (raw == null) return "";
        String s = raw.replaceAll("§.", "").trim().toLowerCase(java.util.Locale.ROOT);
        while (s.startsWith("@")) s = s.substring(1).trim();
        return s;
    }

    private static void enqueueRule(PyLiveConfig.CommandRule rule, StreamEvent ev, int userTaps, String giftNameOverride) {
        if (rule.oncePerUser) {
            String u = normalizeIdentityKey(ev.username());
            String n = normalizeIdentityKey(ev.nickname());
            String ruleKey = (rule.id != null && !rule.id.isBlank())
                ? rule.id
                : (rule.triggerType + ":" + (rule.title != null ? rule.title : ""));
            Set<String> seen = ONCE_PER_USER_TRIGGERED.computeIfAbsent(ruleKey, k -> ConcurrentHashMap.newKeySet());
            String uTag = u.isEmpty() ? "" : ("u:" + u);
            String nTag = n.isEmpty() ? "" : ("n:" + n);
            synchronized (seen) {
                boolean matchedUser = !uTag.isEmpty() && seen.contains(uTag);
                boolean matchedNick = !nTag.isEmpty() && seen.contains(nTag);
                if (matchedUser || matchedNick) {
                    // Also lock the alternate identifier so renaming/follow-unfollow cannot bypass
                    if (!uTag.isEmpty()) seen.add(uTag);
                    if (!nTag.isEmpty()) seen.add(nTag);
                    return;
                }
                if (!uTag.isEmpty()) seen.add(uTag);
                if (!nTag.isEmpty()) seen.add(nTag);
            }
        }
        String popup = applyPlaceholders(rule.popupTitle, ev, userTaps, giftNameOverride, false);
        if ("PYRORANDOM".equalsIgnoreCase(rule.actionMode)) {
            PyroEventManager.enqueue("PYRO_RANDOM", ev, popup);
            return;
        }
        if ("PYROEVENT".equalsIgnoreCase(rule.actionMode)) {
            PyroEventManager.enqueue(rule.pyroEvent, ev, popup);
            return;
        }
        if ("TOKIO".equalsIgnoreCase(rule.actionMode)) {
            String mapped = mapLegacyTokioToPyroEvent(rule.tokioAction);
            PyroEventManager.enqueue(mapped, ev, popup);
            return;
        }
        String cmd = applyPlaceholders(rule.minecraftCommand, ev, userTaps, giftNameOverride, true);
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        if (!cmd.isBlank()) {
            COMMAND_QUEUE.offer(new QueuedCommand(cmd, popup));
        }
    }

    private static String sanitizeText(String raw, boolean forCommand) {
        if (raw == null) return "";
        String s = raw.replaceAll("§.", "").replace('\n', ' ').replace('\r', ' ');
        if (forCommand) {
            s = s.replaceAll("[\"'\\\\{}\\[\\]@]", "");
            if (s.length() > 48) s = s.substring(0, 48);
        }
        return s.trim();
    }

    private static String applyPlaceholders(String template, StreamEvent ev, int userTaps, String giftOverride, boolean forCommand) {
        if (template == null) return "";
        String user = sanitizeText(ev.username(), forCommand);
        String nick = sanitizeText(ev.nickname(), forCommand);
        String msg = sanitizeText(ev.message(), forCommand);
        String rawGift = (giftOverride != null && !giftOverride.isBlank()) ? giftOverride : ev.giftName();
        String gift = sanitizeText(rawGift, forCommand);
        return template
            .replace("{username}", user)
            .replace("{nickname}", nick)
            .replace("{username/nickname}", nick)
            .replace("{platform}", ev.platform().displayName)
            .replace("{gift_name}", gift)
            .replace("{gift_id}", sanitizeText(ev.giftId(), forCommand))
            .replace("{gift_count}", String.valueOf(ev.count()))
            .replace("{coin_value}", String.valueOf(ev.coinValue()))
            .replace("{tap_count}", String.valueOf(userTaps))
            .replace("{total_taps}", String.valueOf(totalLiveTaps))
            .replace("{message}", msg);
    }

    public static boolean isMenuPaused(Minecraft mc) {
        var screen = McUiCompat.getScreen(mc);
        return mc.isPaused() || (screen != null && screen.isPauseScreen());
    }

    /** True while the local player is dead or on the DeathScreen. */
    public static boolean isPlayerDead(Minecraft mc) {
        if (mc == null || mc.player == null) return true;
        var screen = McUiCompat.getScreen(mc);
        return !mc.player.isAlive()
            || mc.player.isDeadOrDying()
            || mc.player.getHealth() <= 0.0f
            || (screen instanceof DeathScreen);
    }

    /** True while incoming gift events/commands are held in WAIT status until respawn completes. */
    public static boolean isWaitingForRespawn() {
        return waitingRespawn;
    }

    /** Total queued commands + PyroEvents currently waiting to execute. */
    public static int getPendingWaitCount() {
        return COMMAND_QUEUE.size() + PyroEventManager.getPendingCount();
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) return;
        // Wait while ESC pause menu or PyLive mod menu (J) is open; resume queued execution immediately upon closing
        if (isMenuPaused(mc)) return;

        if (!panicPaused) {
            if (isPlayerDead(mc)) {
                waitingRespawn = true;
                respawnGraceTicks = RESPAWN_GRACE_DELAY_TICKS;
                // Keep all incoming gift commands & PyroEvents safely queued in WAIT status until respawn
                PyroEventManager.tick(true);
                return;
            }
            if (waitingRespawn) {
                if (respawnGraceTicks > 0) {
                    respawnGraceTicks--;
                    PyroEventManager.tick(true);
                    return;
                }
                waitingRespawn = false;
                int queued = getPendingWaitCount();
                if (queued > 0) {
                    McUiCompat.sendSystemMessage(mc.player,
                        Component.literal("§a[PyLive] Respawn! Mengeksekusi §e" + queued + " §aevent yang menunggu...")
                    );
                }
            }

            int max = Math.max(1, PyLiveConfig.get().maxCommandsPerTick);
            for (int i = 0; i < max; i++) {
                QueuedCommand qc = COMMAND_QUEUE.poll();
                if (qc == null) break;
                mc.player.connection.sendCommand(qc.command());
                if (!qc.popupText().isBlank()) {
                    McUiCompat.sendSystemMessage(mc.player, Component.literal(qc.popupText()));
                }
            }
            PyroEventManager.tick(false);
        }
    }
}
