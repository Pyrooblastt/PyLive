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

public record StreamEvent(
    Type type,
    StreamPlatform platform,
    String username,
    String nickname,
    String message,
    String giftId,
    String giftName,
    int count,
    int coinValue,
    long totalLikes,
    String comboGroupId,
    boolean isFollower,
    boolean isSubscriber,
    boolean isModerator,
    long timestampMs,
    String stickerUrl,
    String mediaUrl
) {
    public static final String MOD_AUTHOR_USERNAME = "pyrooblastt";

    public enum Type {
        CHAT,
        FOLLOW,
        JOIN,
        SHARE,
        LIKE,
        GIFT,
        DONATION,
        SYSTEM
    }

    /**
     * Checks whether the sender's actual account username (uniqueId/handle, NOT display nickname)
     * belongs to the PyLive mod author (pyrooblastt).
     */
    public boolean isModAuthor() {
        if (username == null || username.isBlank()) return false;
        String clean = username.trim();
        if (clean.startsWith("@")) clean = clean.substring(1);
        return clean.equalsIgnoreCase(MOD_AUTHOR_USERNAME);
    }

    /** Extracts the target WebSocket overlay ID for DONATION events routed to a specific WS overlay box. */
    public String wsOverlayId() {
        if (comboGroupId == null || !comboGroupId.startsWith("ws:")) return "";
        int second = comboGroupId.indexOf(':', 3);
        return second > 3 ? comboGroupId.substring(3, second) : "";
    }

    public static StreamEvent chat(
        StreamPlatform platform, String username, String nickname, String message,
        boolean isFollower, boolean isSubscriber, boolean isModerator
    ) {
        return chatWithSticker(platform, username, nickname, message, isFollower, isSubscriber, isModerator, "");
    }

    public static StreamEvent chatWithSticker(
        StreamPlatform platform, String username, String nickname, String message,
        boolean isFollower, boolean isSubscriber, boolean isModerator, String stickerUrl
    ) {
        return chatWithAvatar(platform, username, nickname, message, isFollower, isSubscriber, isModerator, stickerUrl, "");
    }

    public static StreamEvent chatWithAvatar(
        StreamPlatform platform, String username, String nickname, String message,
        boolean isFollower, boolean isSubscriber, boolean isModerator, String stickerUrl, String avatarUrl
    ) {
        return new StreamEvent(
            Type.CHAT, platform, username, nickname, message == null ? "" : message,
            "", "", 1, 0, 0, "", isFollower, isSubscriber, isModerator,
            System.currentTimeMillis(), stickerUrl == null ? "" : stickerUrl,
            avatarUrl == null ? "" : avatarUrl
        );
    }

    public static StreamEvent simple(Type type, StreamPlatform platform, String username, String nickname) {
        return simpleWithAvatar(type, platform, username, nickname, "");
    }

    public static StreamEvent simpleWithAvatar(Type type, StreamPlatform platform, String username, String nickname, String avatarUrl) {
        return new StreamEvent(
            type, platform, username, nickname, "",
            "", "", 1, 0, 0, "", false, false, false,
            System.currentTimeMillis(), "", avatarUrl == null ? "" : avatarUrl
        );
    }

    public static StreamEvent like(StreamPlatform platform, String username, String nickname, int count, long totalLikes) {
        return new StreamEvent(
            Type.LIKE, platform, username, nickname, "",
            "", "", count, 0, totalLikes, "", false, false, false,
            System.currentTimeMillis(), "", ""
        );
    }

    public static StreamEvent gift(
        StreamPlatform platform, String username, String nickname,
        String giftId, String giftName, int repeatCount, int coinValue, String comboGroupId
    ) {
        return giftWithAvatar(platform, username, nickname, giftId, giftName, repeatCount, coinValue, comboGroupId, "");
    }

    public static StreamEvent giftWithAvatar(
        StreamPlatform platform, String username, String nickname,
        String giftId, String giftName, int repeatCount, int coinValue, String comboGroupId, String avatarUrl
    ) {
        return new StreamEvent(
            Type.GIFT, platform, username, nickname, "",
            giftId, giftName, repeatCount, coinValue, 0, comboGroupId,
            false, false, false, System.currentTimeMillis(), "", avatarUrl == null ? "" : avatarUrl
        );
    }

    public static StreamEvent donation(
        String sourceName, String donorName, String amountText, String message, String mediaUrl
    ) {
        return donation("", sourceName, donorName, amountText, message, mediaUrl);
    }

    public static StreamEvent donation(
        String overlayId, String sourceName, String donorName, String amountText, String message, String mediaUrl
    ) {
        long now = System.currentTimeMillis();
        String group = (overlayId != null && !overlayId.isBlank())
            ? ("ws:" + overlayId + ":" + now)
            : ("don:" + now);
        return new StreamEvent(
            Type.DONATION, StreamPlatform.TIKTOK, donorName, donorName, message == null ? "" : message,
            sourceName == null ? "Donation" : sourceName,
            amountText == null ? "" : amountText,
            1, 0, 0, group,
            false, false, false, now, "", mediaUrl == null ? "" : mediaUrl
        );
    }

    public static StreamEvent system(StreamPlatform platform, String message) {
        return new StreamEvent(
            Type.SYSTEM, platform, "System", "PyLive", message,
            "", "", 1, 0, 0, "", false, false, true,
            System.currentTimeMillis(), "", ""
        );
    }
}
