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
package com.pyroblast.pylive.stream;

import com.pyroblast.pylive.config.PyLiveConfig;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Thread-safe event bus with smart short-window deduplication (2.2s) and chat word blacklist.
 * Guarantees the mod author's own chat (@pyrooblastt) is never falsely dropped when testing any live.
 */
public final class StreamEventBus {
    private static final ConcurrentLinkedQueue<StreamEvent> QUEUE = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger QUEUE_SIZE = new AtomicInteger(0);
    private static final int MAX_QUEUE_SIZE = 512;
    private static final Map<String, Long> RECENT_KEYS = new ConcurrentHashMap<>();
    private static final long DEDUP_WINDOW_MS = 2200L;

    private StreamEventBus() {}

    public static void publish(StreamEvent event) {
        if (event == null) return;

        // Apply chat word blacklist (never filter out the mod author's own test messages)
        if (event.type() == StreamEvent.Type.CHAT && !event.isModAuthor()
            && PyLiveConfig.get().isWordBlacklisted(event.message())) {
            return;
        }

        if (event.type() != StreamEvent.Type.LIKE && event.type() != StreamEvent.Type.GIFT) {
            long now = System.currentTimeMillis();
            String key = buildDedupKey(event);
            Long prev = RECENT_KEYS.put(key, now);
            if (prev != null && (now - prev) < DEDUP_WINDOW_MS) {
                return;
            }
            if (RECENT_KEYS.size() > 600) {
                RECENT_KEYS.entrySet().removeIf(e -> (now - e.getValue()) > DEDUP_WINDOW_MS * 2);
            }
        }

        while (QUEUE_SIZE.get() >= MAX_QUEUE_SIZE) {
            if (QUEUE.poll() != null) QUEUE_SIZE.decrementAndGet();
            else break;
        }
        if (QUEUE.offer(event)) {
            QUEUE_SIZE.incrementAndGet();
        }
    }

    private static String buildDedupKey(StreamEvent e) {
        String u = e.username() == null ? "" : e.username().trim().toLowerCase(Locale.ROOT);
        return switch (e.type()) {
            case CHAT -> "C|" + e.platform() + "|" + u + "|" + (e.message() == null ? "" : e.message().trim()) + "|" + e.stickerUrl();
            case FOLLOW -> "F|" + e.platform() + "|" + u;
            case SHARE -> "S|" + e.platform() + "|" + u;
            case JOIN -> "J|" + e.platform() + "|" + u;
            case GIFT -> "G|" + e.platform() + "|" + u + "|" + e.giftId() + "|" + e.count() + "|" + e.comboGroupId();
            case DONATION -> "D|" + u + "|" + e.giftName() + "|" + (e.message() == null ? "" : e.message().trim());
            case SYSTEM -> "SYS|" + (e.message() == null ? "" : e.message().trim());
            default -> e.type().name() + "|" + u + "|" + e.timestampMs();
        };
    }

    public static void drain(int maxPerTick, Consumer<StreamEvent> consumer) {
        int count = 0;
        while (count < maxPerTick) {
            StreamEvent ev = QUEUE.poll();
            if (ev == null) break;
            QUEUE_SIZE.decrementAndGet();
            consumer.accept(ev);
            count++;
        }
    }

    public static void clear() {
        QUEUE.clear();
        QUEUE_SIZE.set(0);
        RECENT_KEYS.clear();
    }
}
