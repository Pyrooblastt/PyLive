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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.sound.PyLiveSoundManager;
import com.pyroblast.pylive.stream.StreamEvent;
import com.pyroblast.pylive.stream.StreamEventBus;
import com.pyroblast.pylive.stream.StreamPlatform;
import com.pyroblast.pylive.util.PlatformEnv;
import net.fabricmc.loader.api.FabricLoader;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handles !pyreq / !pyskip / !pause / !unpause (from TikTok/YouTube chat AND local Minecraft chat),
 * streamer search, vote-skip, and cross-platform PCM playback with real-time DSP & 16-band FFT visualizer.
 *
 * Cross-platform architecture (PC + Zalith Launcher / PojavLauncher Android):
 *  - Audio output uses LWJGL OpenAL streaming (via PcmAudioOutput) with JavaSound fallback.
 *  - On Desktop PC with ffmpeg + yt-dlp, uses yt-dlp + ffmpeg PCM pipe (with Pure-Java fallback).
 *  - On Android (Zalith Launcher) or PC without ffmpeg/yt-dlp, automatically uses PureJavaYouTubeExtractor
 *    (InnerTube API) + PureJavaAudioDecoder (Concentus Opus / JLayer MP3 / WAV / STBVorbis OGG) -> OpenAL.
 */
public final class YtDlpMusicManager {
    public record Track(String title, String author, String requester, String streamUrl, int durationSec,
                        String pageUrl, String userAgent, String thumbnailUrl) {}
    public record SearchResult(String title, String author, String videoUrl, int durationSec, String thumbnailUrl) {
        public SearchResult(String title, String author, String videoUrl, int durationSec) {
            this(title, author, videoUrl, durationSec, "");
        }
    }

    private record Proc(String out, String err, int exit, boolean timedOut) {}
    private record Resolved(String title, String author, String streamUrl, int durationSec, String pageUrl, String userAgent, String thumbnailUrl) {}

    private static final int DEFAULT_SAMPLE_RATE = 48000;
    private static final int FRAME_BYTES = 4; // 16-bit stereo
    /** Master gain applied on top of the 0..1 volume bar (full bar = 2x, soft-clipped). */
    private static final float GAIN_BOOST = 2.0f;
    private static final int MAX_RESUME_ATTEMPTS = 5;

    private static final Deque<Track> QUEUE = new ConcurrentLinkedDeque<>();
    private static final Deque<Track> PLAYBACK_HISTORY = new ConcurrentLinkedDeque<>();
    private static volatile boolean suppressHistoryPush = false;
    private static final Map<String, Long> USER_COOLDOWNS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> FAST_TRACK_CREDITS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> DIRECT_PLAY_CREDITS = new ConcurrentHashMap<>();
    private static final Set<String> VOTE_SKIPPERS = ConcurrentHashMap.newKeySet();

    private static final ExecutorService FETCH_EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "PyLive-YtDlp-Fetch");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService PLAYBACK_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PyLive-Audio-Playback");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService AUTOPLAY_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PyLive-Music-Autoplay");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicBoolean PLAYBACK_LOOP_RUNNING = new AtomicBoolean(false);
    private static final AtomicBoolean AUTOPLAY_FETCHING = new AtomicBoolean(false);
    private static final AtomicBoolean SELF_UPDATE_DONE = new AtomicBoolean(false);
    private static final AtomicBoolean SELF_TEST_RUNNING = new AtomicBoolean(false);

    private static volatile Track currentTrack = null;
    private static volatile Thread activePlaybackThread = null;
    private static volatile boolean paused = false;
    private static volatile boolean muted = false;
    private static volatile boolean stopRequested = false;
    private static volatile long playedBytes = 0;
    private static volatile String autoplaySeedVideoId = "";
    private static volatile String autoplaySeedTitle = "";
    private static volatile String autoplaySeedAuthor = "";
    private static volatile int autoplayStep = 0;
    private static volatile boolean manualStopActive = false;
    private static final Set<String> RECENT_PLAYED_IDS = Collections.synchronizedSet(new LinkedHashSet<>());
    private static volatile int activeSampleRate = DEFAULT_SAMPLE_RATE;
    private static volatile PcmAudioOutput activeOutput = null;
    private static volatile Process activeFfmpeg = null;
    private static volatile Boolean ffmpegOk = null;
    private static volatile long ffmpegLastCheckMs = 0L;
    private static volatile String ffmpegCheckedCmd = "";
    // Strict format selector: prefers WebM/Opus or MP3/OGG and avoids AAC/M4A for Pure-Java decoding
    private static final String YTDLP_AUDIO_FMT =
        "bestaudio[protocol^=http][ext=webm]/bestaudio[protocol^=http][acodec=opus]/bestaudio[protocol^=http][ext=mp3]/bestaudio[protocol^=http][ext=ogg]";

    // v3.0: Real-time 16-band audio visualizer + Underwater LPF + Sleep fade + External alert ducking
    private static final int VIS_BANDS = 16;
    private static final float[] VIS_LEVELS = new float[VIS_BANDS];
    private static volatile boolean playerUnderwater = false;
    private static volatile boolean playerSleeping = false;
    private static volatile boolean playerMenuOpen = false;
    private static volatile float playerCaveScore = 0f;
    private static volatile float playerCaveRoomSize = 0.45f;
    private static volatile boolean playerInLava = false;
    private static volatile boolean playerInPowderSnow = false;
    private static volatile float playerLowHealth = 0f;
    private static volatile boolean playerDamageDuck = false;
    private static volatile boolean playerNausea = false;
    private static volatile boolean playerDarkVision = false;
    private static volatile boolean playerRaining = false;
    private static volatile boolean playerThunderDuck = false;
    private static volatile int playerDimensionType = 0; // 0=Overworld, 1=Nether, 2=End
    private static volatile boolean playerDead = false;
    private static volatile boolean playerElytraOrHigh = false;
    private static volatile boolean alertDucking = false;
    private static volatile boolean alertPaused = false;
    private static float underwaterMix = 0f;
    private static float menuMix = 0f;
    private static float caveMix = 0f;
    private static float caveRoomSizeSmooth = 0.45f;
    private static float lavaSnowMix = 0f;
    private static float lowHealthMix = 0f;
    private static float damageDuckMix = 0f;
    private static float nauseaMix = 0f;
    private static float darkVisionMix = 0f;
    private static float rainMix = 0f;
    private static float thunderDuckMix = 0f;
    private static float netherMix = 0f;
    private static float endMix = 0f;
    private static float deathMix = 0f;
    private static float elytraMix = 0f;
    private static float sleepFadeGain = 1f;
    private static float alertFadeGain = 1f;

    public static void updatePlayerEnvironment(boolean underwater, boolean sleeping) {
        playerUnderwater = underwater;
        playerSleeping = sleeping;
    }

    public static void updatePlayerEnvironment(
            boolean underwater, boolean sleeping, boolean menuOpen,
            float caveScore, float caveRoomSize,
            boolean inLava, boolean inPowderSnow, float lowHealth, boolean damageDuck,
            boolean nausea, boolean darkVision,
            boolean raining, boolean thunderDuck,
            int dimensionType, boolean dead, boolean elytraOrHigh) {
        playerUnderwater = underwater;
        playerSleeping = sleeping;
        playerMenuOpen = menuOpen;
        playerCaveScore = Math.clamp(caveScore, 0f, 1f);
        playerCaveRoomSize = Math.clamp(caveRoomSize, 0f, 1f);
        playerInLava = inLava;
        playerInPowderSnow = inPowderSnow;
        playerLowHealth = Math.clamp(lowHealth, 0f, 1f);
        playerDamageDuck = damageDuck;
        playerNausea = nausea;
        playerDarkVision = darkVision;
        playerRaining = raining;
        playerThunderDuck = thunderDuck;
        playerDimensionType = dimensionType;
        playerDead = dead;
        playerElytraOrHigh = elytraOrHigh;
    }

    public static float[] getVisualizerBands() {
        float[] copy = new float[VIS_BANDS];
        boolean silent = (currentTrack == null || paused || alertPaused || muted);
        for (int i = 0; i < VIS_BANDS; i++) {
            if (silent) VIS_LEVELS[i] *= 0.86f;
            copy[i] = VIS_LEVELS[i];
        }
        return copy;
    }

    public static void beginExternalAlertDucking() {
        alertDucking = true;
    }

    public static void endExternalAlertDucking() {
        alertDucking = false;
        alertPaused = false;
    }

    public static String resolveFfmpegCommand() {
        return ffmpegCommand();
    }

    public static boolean isFfmpegAvailable() {
        return checkFfmpegAvailable();
    }

    private static long activeBytesPerSec() {
        return (long) Math.max(8000, activeSampleRate) * FRAME_BYTES;
    }

    public static int getElapsedSeconds() {
        return (int) (playedBytes / activeBytesPerSec());
    }

    private YtDlpMusicManager() {}

    public static Track getCurrentTrack() { return currentTrack; }

    /** Exact playback position in milliseconds (automatically follows audio Speed 0.5x..2x). */
    public static long getCurrentPositionMs() {
        long bps = Math.max(1L, activeBytesPerSec());
        return (playedBytes * 1000L) / bps;
    }
    public static List<Track> getQueueSnapshot() { return new ArrayList<>(QUEUE); }
    public static boolean isPaused() { return paused; }
    public static boolean isMuted() { return muted; }

    public static void toggleMute() { muted = !muted; }
    public static void clearQueue() { QUEUE.clear(); manualStopActive = true; }

    public static void enqueuePlaylist(PyLiveConfig.MusicPlaylist playlist) {
        if (playlist == null || playlist.tracks == null || playlist.tracks.isEmpty()) return;
        notify("Memutar playlist: " + playlist.name + " (" + playlist.tracks.size() + " lagu)");
        for (PyLiveConfig.PlaylistTrack pt : playlist.tracks) {
            if (pt.videoUrl != null && !pt.videoUrl.isBlank()) {
                enqueueAsync(pt.videoUrl, playlist.name);
            } else if (pt.title != null && !pt.title.isBlank()) {
                enqueueAsync(pt.title, playlist.name);
            }
        }
    }

    public static void removeFromQueue(int index) {
        if (index < 0) return;
        int i = 0;
        Iterator<Track> it = QUEUE.iterator();
        while (it.hasNext()) {
            it.next();
            if (i == index) {
                it.remove();
                return;
            }
            i++;
        }
    }

    public static float getProgress() {
        Track t = currentTrack;
        if (t == null || t.durationSec() <= 0) return 0f;
        float played = playedBytes / (float) activeBytesPerSec();
        return Math.clamp(played / t.durationSec(), 0f, 1f);
    }

    public static String formatDuration(int seconds) {
        if (seconds <= 0) return "--:--";
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private static void notify(String message) {
        StreamEventBus.publish(StreamEvent.system(StreamPlatform.YOUTUBE, message));
    }

    private static boolean usePureJavaPipeline() {
        PyLiveConfig.MusicPlaybackMode mode = PyLiveConfig.get().musicPlaybackMode;
        return PlatformEnv.isAndroid()
            || mode == PyLiveConfig.MusicPlaybackMode.AUTO
            || mode == PyLiveConfig.MusicPlaybackMode.NEWPIPE
            || mode == PyLiveConfig.MusicPlaybackMode.PURE_JAVA
            || !checkFfmpegAvailable();
    }

    // ------------------------------------------------------------------------------------------
    // Commands (!pyreq / !pyskip / !pause / !unpause)
    // ------------------------------------------------------------------------------------------

    /** Chat coming from a live platform (TikTok / YouTube). */
    public static void handleChatCommand(StreamEvent ev) {
        if (ev.type() != StreamEvent.Type.CHAT) return;
        PyLiveConfig cfg = PyLiveConfig.get();
        String ttHost = cfg.tiktokUsername == null ? "" : cfg.tiktokUsername.replace("@", "").trim();
        String ytHost = cfg.youtubeTarget == null ? "" : cfg.youtubeTarget.replace("@", "").trim();
        String sender = ev.username() == null ? "" : ev.username().replace("@", "").trim();
        boolean isHost = (!ttHost.isEmpty() && sender.equalsIgnoreCase(ttHost))
            || (!ytHost.isEmpty() && sender.equalsIgnoreCase(ytHost));
        processCommand(ev.message(), ev.username(), ev.nickname(), isHost,
            ev.isFollower(), ev.isSubscriber(), ev.isModerator());
    }

    private static String normalizeFastTrackKey(String raw) {
        if (raw == null) return "";
        return raw.replace("@", "").trim().toLowerCase(Locale.ROOT);
    }

    private static boolean consumeCredit(Map<String, Integer> map, String username, String nickname) {
        String k1 = normalizeFastTrackKey(username);
        String k2 = normalizeFastTrackKey(nickname);
        for (String k : new String[]{k1, k2}) {
            if (k.isEmpty()) continue;
            Integer cur = map.get(k);
            if (cur != null && cur > 0) {
                if (cur <= 1) map.remove(k);
                else map.put(k, cur - 1);
                return true;
            }
        }
        return false;
    }

    private static boolean matchesGift(StreamEvent ev, String wantId, String wantName) {
        String wId = wantId == null ? "" : wantId.trim();
        String wName = wantName == null ? "" : wantName.trim();
        String gotId = ev.giftId() == null ? "" : ev.giftId().trim();
        String gotName = ev.giftName() == null ? "" : ev.giftName().trim();
        boolean idMatch = !wId.isEmpty() && !gotId.isEmpty() && wId.equalsIgnoreCase(gotId);
        boolean nameMatch = !wName.isEmpty() && !gotName.isEmpty() && wName.equalsIgnoreCase(gotName);
        return idMatch || nameMatch;
    }

    /** Handles incoming Gift events for Music Fast-Track (Next Music) and Direct Play (each with its own gift). */
    public static void handleGiftEvent(StreamEvent ev) {
        if (ev == null || ev.type() != StreamEvent.Type.GIFT) return;
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!cfg.musicEnabled) return;

        boolean matchDirect = cfg.musicFastTrackDirectPlay && matchesGift(ev, cfg.musicDirectPlayGiftId, cfg.musicDirectPlayGiftName);
        boolean matchFastTrack = cfg.musicFastTrackEnabled && matchesGift(ev, cfg.musicFastTrackGiftId, cfg.musicFastTrackGiftName);
        if (!matchDirect && !matchFastTrack) return;

        // Direct Play takes precedence if both happen to be configured to the same gift
        boolean isDirect = matchDirect;
        String nick = (ev.nickname() != null && !ev.nickname().isBlank()) ? ev.nickname().trim()
            : ((ev.username() != null && !ev.username().isBlank()) ? ev.username().trim() : "Viewer");
        String userKey = normalizeFastTrackKey(ev.username() != null && !ev.username().isBlank() ? ev.username() : nick);
        String nickKey = normalizeFastTrackKey(nick);

        // 1. If this viewer already has a song waiting in QUEUE, promote it immediately!
        Track promoted = null;
        for (Iterator<Track> it = QUEUE.iterator(); it.hasNext(); ) {
            Track t = it.next();
            String rk = normalizeFastTrackKey(t.requester());
            if (!rk.isEmpty() && (rk.equals(userKey) || rk.equals(nickKey))) {
                promoted = t;
                it.remove();
                break;
            }
        }
        if (promoted != null) {
            PyLiveSoundManager.play(PyLiveSoundManager.EVENT_MILESTONE);
            insertFastTrackTrack(promoted, isDirect, nick);
            return;
        }

        // 2. Otherwise grant credit for their next !pyreq
        if (!userKey.isEmpty()) {
            int add = Math.max(1, ev.count());
            Map<String, Integer> targetMap = isDirect ? DIRECT_PLAY_CREDITS : FAST_TRACK_CREDITS;
            targetMap.merge(userKey, add, (a, b) -> Math.min(20, a + b));
            PyLiveSoundManager.play(PyLiveSoundManager.EVENT_MILESTONE);
            notify((isDirect ? "⚡ Direct Play aktif untuk @" : "⚡ Fast-Track aktif untuk @") + nick + "! Ketik " + effectiveReqPrefix(cfg) + " <lagu>");
        }
    }

    private static void insertFastTrackTrack(Track track, boolean directPlay, String requesterLabel) {
        if (directPlay) {
            Track interrupted = currentTrack;
            if (interrupted != null) {
                // Re-queue the unfinished previous track right behind this direct-play track
                QUEUE.offerFirst(interrupted);
                QUEUE.offerFirst(track);
                suppressHistoryPush = true;
                stopActiveStream();
                notify("⚡ Direct Play: " + track.title() + " - " + requesterLabel + " (lagu sebelumnya lanjut setelah ini)");
            } else {
                QUEUE.offerFirst(track);
                notify("⚡ Direct Play: " + track.title() + " - " + requesterLabel);
            }
        } else {
            // Next Music: jump straight to slot #1 right after the current song finishes
            QUEUE.offerFirst(track);
            notify("⚡ Fast-Track (Next Music): " + track.title() + " - " + requesterLabel);
        }
        manualStopActive = false;
        if (PLAYBACK_LOOP_RUNNING.compareAndSet(false, true)) {
            PLAYBACK_EXECUTOR.submit(YtDlpMusicManager::playNextLoop);
        }
    }

    /**
     * Chat typed by the local player in Minecraft (the streamer). Returns true when the message was a
     * PyLive music command and should NOT be sent to the server chat.
     */
    public static boolean handleLocalChat(String message) {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (message == null) return false;
        String msg = cleanChatText(message);
        if (isCommand(msg, "!pymusictest")) {
            runMusicSelfTest();
            return true;
        }
        if (!cfg.musicEnabled || !cfg.ingameChatCommands) return false;
        String reqPre = effectiveReqPrefix(cfg);
        if (!isCommand(msg, reqPre) && !isCommand(msg, cfg.skipPrefix) && !isCommand(msg, cfg.pausePrefix) && !isCommand(msg, cfg.unpausePrefix)) return false;
        return processCommand(msg, "Streamer", "Streamer", true, true, true, true);
    }

    private static String effectiveReqPrefix(PyLiveConfig cfg) {
        if (cfg == null || cfg.reqPrefix == null || cfg.reqPrefix.isBlank()) return "!pyreq";
        String p = cfg.reqPrefix.trim();
        // Explicitly disallow bare "!req" so only "!pyreq" (or another custom non-!req prefix) triggers requests
        return p.equalsIgnoreCase("!req") ? "!pyreq" : p;
    }

    private static boolean isCommand(String msg, String prefix) {
        if (msg == null || prefix == null || prefix.isBlank()) return false;
        String p = prefix.trim();
        int n = p.length();
        if (msg.length() < n || !msg.regionMatches(true, 0, p, 0, n)) return false;
        return msg.length() == n || Character.isWhitespace(msg.charAt(n));
    }

    private static String cleanChatText(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[\\u200B-\\u200F\\uFEFF\\u2060]", "")
                  .replaceAll("[\\u00A0\\u1680\\u2000-\\u200A\\u202F\\u205F\\u3000]", " ")
                  .trim();
    }

    private static boolean processCommand(String rawMsg, String username, String nickname,
                                          boolean isHost, boolean follower, boolean subscriber, boolean moderator) {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!cfg.musicEnabled || rawMsg == null) return false;
        String msg = cleanChatText(rawMsg);

        String reqPre = effectiveReqPrefix(cfg);
        String matchedReqPrefix = isCommand(msg, reqPre) ? reqPre : null;

        if (matchedReqPrefix != null) {
            if (!hasPermission(cfg.reqPermission, isHost, follower, subscriber, moderator)) {
                notify("@" + nickname + " is not allowed to request songs (" + cfg.reqPermission + ")");
                return true;
            }
            String query = msg.substring(matchedReqPrefix.length()).trim();
            if (query.isEmpty()) {
                notify("Usage: " + cfg.reqPrefix + " <song name or YouTube link>");
                return true;
            }
            if (!isHost && cfg.isSongBlacklisted(query)) {
                notify("Lagu diblokir oleh Song Blacklist: " + query);
                return true;
            }
            boolean directPlayCredit = cfg.musicFastTrackDirectPlay && consumeCredit(DIRECT_PLAY_CREDITS, username, nickname);
            boolean fastTrackCredit = !directPlayCredit && cfg.musicFastTrackEnabled && consumeCredit(FAST_TRACK_CREDITS, username, nickname);
            boolean fastTrack = directPlayCredit || fastTrackCredit;
            long now = System.currentTimeMillis();
            if (!isHost && !fastTrack) {
                long last = USER_COOLDOWNS.getOrDefault(username, 0L);
                long waitMs = cfg.reqCooldownSeconds * 1000L - (now - last);
                if (waitMs > 0) {
                    notify("@" + nickname + " cooldown " + ((waitMs + 999) / 1000) + "s");
                    return true;
                }
            }
            if (!fastTrack && QUEUE.size() >= cfg.maxQueueSize) {
                notify("Music queue is full (" + cfg.maxQueueSize + ")");
                return true;
            }
            USER_COOLDOWNS.put(username, now);
            PyLiveSoundManager.play(fastTrack ? PyLiveSoundManager.EVENT_MILESTONE : PyLiveSoundManager.MUSIC_REQUEST);
            com.pyroblast.pylive.ui.PyLiveNotchHud.triggerChatRequestBubble(nickname, query);
            notify((directPlayCredit ? "⚡ Direct Play Searching: " : (fastTrackCredit ? "⚡ Fast-Track Searching: " : "Searching: ")) + query);
            fetchAndInsert(query, nickname, false, isHost, fastTrack, directPlayCredit);
            return true;
        }

        if (isCommand(msg, cfg.pausePrefix)) {
            if (!hasPermission(cfg.pausePermission, isHost, follower, subscriber, moderator)) {
                notify("@" + nickname + " tidak punya izin untuk !pause (" + cfg.pausePermission.label + ")");
                return true;
            }
            if (currentTrack != null && !paused) {
                paused = true;
                notify("Musik di-pause oleh @" + nickname);
            }
            return true;
        }

        if (isCommand(msg, cfg.unpausePrefix)) {
            if (!hasPermission(cfg.pausePermission, isHost, follower, subscriber, moderator)) {
                notify("@" + nickname + " tidak punya izin untuk !unpause (" + cfg.pausePermission.label + ")");
                return true;
            }
            if (currentTrack != null && paused) {
                paused = false;
                notify("Musik dilanjutkan oleh @" + nickname);
            }
            return true;
        }

        if (isCommand(msg, cfg.skipPrefix)) {
            if (hasPermission(cfg.skipPermission, isHost, follower, subscriber, moderator)) {
                skipCurrent();
            } else if (currentTrack != null) {
                VOTE_SKIPPERS.add(username);
                notify("Vote skip " + VOTE_SKIPPERS.size() + "/" + cfg.voteSkipRequired);
                if (VOTE_SKIPPERS.size() >= cfg.voteSkipRequired) {
                    skipCurrent();
                }
            }
            return true;
        }
        return false;
    }

    private static boolean hasPermission(PyLiveConfig.PermissionRole role, boolean isHost,
                                         boolean follower, boolean subscriber, boolean moderator) {
        return switch (role) {
            case EVERYONE -> true;
            case FOLLOWER -> isHost || follower || subscriber || moderator;
            case SUBSCRIBER -> isHost || subscriber || moderator;
            case MODERATOR -> isHost || moderator;
            case HOST_ONLY -> isHost;
        };
    }

    // ------------------------------------------------------------------------------------------
    // Search / queueing
    // ------------------------------------------------------------------------------------------

    /** Direct streamer search returning up to 6 YouTube results without starting playback yet. */
    public static CompletableFuture<List<SearchResult>> searchTracksAsync(String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim();
        while (q.startsWith("-")) q = q.substring(1).trim();
        if (q.isEmpty()) return CompletableFuture.completedFuture(List.of());
        final String cleanQuery = q;

        return CompletableFuture.supplyAsync(() -> {
            List<SearchResult> results = new ArrayList<>();
            try {
                if (usePureJavaPipeline()) {
                    if (PyLiveConfig.get().musicPlaybackMode == PyLiveConfig.MusicPlaybackMode.NEWPIPE) {
                        results.addAll(NewPipeAudioExtractor.searchYouTube(cleanQuery, 6));
                    }
                    if (results.isEmpty()) {
                        results.addAll(PureJavaYouTubeExtractor.search(cleanQuery, 6));
                    }
                    if (results.isEmpty()) {
                        notify("Pencarian YouTube (Pure-Java) tidak menemukan hasil");
                    }
                    return results;
                }

                Path ytDlp = ensureYtDlp();
                boolean isUrl = cleanQuery.startsWith("http://") || cleanQuery.startsWith("https://");
                String target = isUrl ? sanitizeMusicTarget(cleanQuery) : ("ytsearch6:" + cleanQuery);
                if (target == null) return results;

                Proc p = run(List.of(ytDlp.toString(), "--flat-playlist", "--no-warnings", "--dump-json",
                    "--socket-timeout", "15", "--", target), 30);
                if (!p.timedOut()) {
                    for (String line : p.out().split("\n")) {
                        String trimmed = line.trim();
                        if (!trimmed.startsWith("{")) continue;
                        try {
                            JsonObject obj = JsonParser.parseString(trimmed).getAsJsonObject();
                            String title = str(obj, "title", "Unknown Title");
                            String author = str(obj, "uploader", str(obj, "channel", "YouTube"));
                            int dur = obj.has("duration") && !obj.get("duration").isJsonNull()
                                ? (int) Math.round(obj.get("duration").getAsDouble()) : 0;
                            String url = "";
                            if (obj.has("webpage_url") && !obj.get("webpage_url").isJsonNull()) {
                                url = obj.get("webpage_url").getAsString();
                            } else if (obj.has("url") && !obj.get("url").isJsonNull()) {
                                String rawUrl = obj.get("url").getAsString();
                                url = rawUrl.startsWith("http") ? rawUrl : ("https://www.youtube.com/watch?v=" + rawUrl);
                            } else if (obj.has("id") && !obj.get("id").isJsonNull()) {
                                url = "https://www.youtube.com/watch?v=" + obj.get("id").getAsString();
                            }
                            String thumb = "";
                            String vid = PureJavaYouTubeExtractor.extractVideoId(url);
                            if (!vid.isBlank()) thumb = "https://i.ytimg.com/vi/" + vid + "/mqdefault.jpg";
                            else if (obj.has("thumbnail") && !obj.get("thumbnail").isJsonNull()) thumb = obj.get("thumbnail").getAsString();
                            if (!url.isBlank()) results.add(new SearchResult(title, author, url, dur, thumb));
                        } catch (Exception ignored) {}
                    }
                }
                if (results.isEmpty()) {
                    // Seamless fallback to Pure-Java InnerTube search
                    results.addAll(PureJavaYouTubeExtractor.search(cleanQuery, 6));
                }
                if (results.isEmpty()) {
                    notify("Search returned nothing" + errorSuffix(p.err()));
                }
            } catch (Exception ex) {
                results.addAll(PureJavaYouTubeExtractor.search(cleanQuery, 6));
                if (results.isEmpty()) {
                    notify("Music search error: " + ex.getMessage());
                }
            }
            return results;
        }, FETCH_EXECUTOR);
    }

    /** Plays a track immediately at the front of the queue (used by streamer search UI). */
    public static void playNowAsync(String queryOrUrl, String requester) {
        fetchAndInsert(queryOrUrl, requester, true, true);
    }

    /** Appends a track to the end of the queue. */
    public static void enqueueAsync(String query, String requester) {
        fetchAndInsert(query, requester, false, true);
    }

    private static void fetchAndInsert(String query, String requester, boolean playImmediately, boolean ignoreDurationLimit) {
        fetchAndInsert(query, requester, playImmediately, ignoreDurationLimit, false, false);
    }

    private static void fetchAndInsert(String query, String requester, boolean playImmediately, boolean ignoreDurationLimit,
                                       boolean fastTrack, boolean fastTrackDirectPlay) {
        String safeTarget = sanitizeMusicTarget(query);
        if (safeTarget == null) {
            notify("Blocked non-YouTube URL request");
            return;
        }
        com.pyroblast.pylive.ui.PyLiveNotchHud.beginSongSearch();
        FETCH_EXECUTOR.submit(() -> {
            boolean queuedOk = false;
            try {
                Resolved r = resolve(safeTarget);
                if (r == null) return;

                PyLiveConfig cfg = PyLiveConfig.get();
                if (!ignoreDurationLimit && cfg.isSongBlacklisted(r.title())) {
                    notify("Lagu diblokir (Song Blacklist): " + r.title());
                    return;
                }
                int max = cfg.maxSongDurationSeconds;
                if (!playImmediately && !ignoreDurationLimit && max > 0 && r.durationSec() > max) {
                    notify("Lagu terlalu panjang (" + formatDuration(r.durationSec()) + " > " + formatDuration(max) + "): " + r.title());
                    return;
                }

                Track track = new Track(r.title(), r.author(), requester, r.streamUrl(), r.durationSec(), r.pageUrl(), r.userAgent(), r.thumbnailUrl());
                if (fastTrack) {
                    insertFastTrackTrack(track, fastTrackDirectPlay, requester);
                    queuedOk = true;
                } else if (playImmediately) {
                    QUEUE.offerFirst(track);
                    if (currentTrack != null) stopActiveStream();
                    queuedOk = true;
                    notify("Queued: " + track.title() + " [" + formatDuration(track.durationSec()) + "] - " + requester);
                } else {
                    if (QUEUE.size() >= PyLiveConfig.get().maxQueueSize) {
                        notify("Music queue is full");
                        return;
                    }
                    QUEUE.offerLast(track);
                    queuedOk = true;
                    notify("Queued: " + track.title() + " [" + formatDuration(track.durationSec()) + "] - " + requester);
                }

                manualStopActive = false;
                if (!"Autoplay".equals(requester)) {
                    String vid = PureJavaYouTubeExtractor.extractVideoId(track.pageUrl());
                    if (vid.isBlank() && track.pageUrl().startsWith("audius://")) {
                        vid = "audius:" + track.pageUrl().substring("audius://".length());
                    }
                    if (!vid.isBlank() || !track.title().isBlank()) {
                        autoplaySeedVideoId = vid;
                        autoplaySeedTitle = track.title();
                        autoplaySeedAuthor = track.author();
                        autoplayStep = 0;
                    }
                }
                if (PLAYBACK_LOOP_RUNNING.compareAndSet(false, true)) {
                    PLAYBACK_EXECUTOR.submit(YtDlpMusicManager::playNextLoop);
                }
            } catch (Exception ex) {
                notify("Music fetch error: " + ex.getMessage());
            } finally {
                com.pyroblast.pylive.ui.PyLiveNotchHud.endSongSearch(queuedOk);
            }
        });
    }

    private static Resolved resolve(String target) throws Exception {
        PyLiveConfig.MusicPlaybackMode mode = PyLiveConfig.get().musicPlaybackMode;
        if (mode == PyLiveConfig.MusicPlaybackMode.NEWPIPE || PlatformEnv.isAndroid()) {
            Resolved np = resolveNewPipe(target, false);
            if (np != null) return np;
            return resolvePureJava(target, true);
        }
        if (mode == PyLiveConfig.MusicPlaybackMode.PURE_JAVA) {
            Resolved pj = resolvePureJava(target, false);
            if (pj != null) return pj;
            return resolveNewPipe(target, true);
        }
        // Desktop PC: Try Pure-Java (NewPipe -> InnerTube) first in AUTO mode,
        // then seamlessly auto-fallback to standalone yt-dlp (zero Python, zero FFmpeg!)
        if (mode == PyLiveConfig.MusicPlaybackMode.AUTO) {
            Resolved np = resolveNewPipe(target, false);
            if (np != null) return np;
            Resolved fast = resolvePureJava(target, false);
            if (fast != null) return fast;
        }

        try {
            Path ytDlp = ensureYtDlp();
            Proc p = run(List.of(ytDlp.toString(), "-f", YTDLP_AUDIO_FMT, "--no-playlist", "--playlist-items", "1",
                "--no-warnings", "--dump-json", "--socket-timeout", "15", "--", target), 45);
            if (!p.timedOut()) {
                JsonObject meta = null;
                String[] lines = p.out().split("\n");
                for (int i = lines.length - 1; i >= 0; i--) {
                    String t = lines[i].trim();
                    if (t.startsWith("{")) {
                        try {
                            meta = JsonParser.parseString(t).getAsJsonObject();
                            break;
                        } catch (Exception ignored) {}
                    }
                }
                if (meta != null) {
                    String streamUrl = str(meta, "url", "");
                    String ua = "";
                    JsonObject headers = meta.has("http_headers") && meta.get("http_headers").isJsonObject()
                        ? meta.getAsJsonObject("http_headers") : null;
                    if (streamUrl.isEmpty() && meta.has("requested_formats") && meta.get("requested_formats").isJsonArray()) {
                        JsonArray fmts = meta.getAsJsonArray("requested_formats");
                        for (JsonElement el : fmts) {
                            if (!el.isJsonObject()) continue;
                            JsonObject f = el.getAsJsonObject();
                            String acodec = str(f, "acodec", "none");
                            if (!"none".equals(acodec) && !str(f, "url", "").isEmpty()) {
                                streamUrl = str(f, "url", "");
                                if (f.has("http_headers") && f.get("http_headers").isJsonObject()) headers = f.getAsJsonObject("http_headers");
                                break;
                            }
                        }
                    }
                    if (!streamUrl.isEmpty()) {
                        if (headers != null && headers.has("User-Agent")) ua = headers.get("User-Agent").getAsString();
                        int duration = (meta.has("duration") && !meta.get("duration").isJsonNull())
                            ? (int) Math.round(meta.get("duration").getAsDouble()) : 0;
                        if (duration <= 0 && Boolean.parseBoolean(str(meta, "is_live", "false"))) {
                            notify("Live streams cannot be requested");
                            return null;
                        }
                        String title = str(meta, "title", target);
                        String uploader = str(meta, "uploader", str(meta, "channel", "YouTube"));
                        String page = str(meta, "webpage_url", target.startsWith("http") ? target : "");
                        String vidId = str(meta, "id", "");
                        String thumb = (!vidId.isBlank() && vidId.length() >= 8 && vidId.length() <= 16)
                            ? ("https://i.ytimg.com/vi/" + vidId + "/mqdefault.jpg")
                            : str(meta, "thumbnail", "");
                        return new Resolved(title, uploader, streamUrl, duration, page, ua, thumb);
                    }
                }
            }
        } catch (Exception ignored) {}

        // Fallback to Pure-Java InnerTube extractor
        return resolvePureJava(target, true);
    }

    private static Resolved resolveNewPipe(String target, boolean notifyErrors) {
        PureJavaYouTubeExtractor.ResolvedAudio audio = NewPipeAudioExtractor.resolve(target);
        if (audio == null) {
            if (notifyErrors) notify("Gagal mengambil stream (NewPipe Pure-Java): " + NewPipeAudioExtractor.getLastError());
            return null;
        }
        if (audio.isLive()) {
            if (notifyErrors) notify("Live streams cannot be requested");
            return null;
        }
        return new Resolved(
            audio.title(), audio.author(), audio.streamUrl(), audio.durationSec(),
            audio.pageUrl(), audio.userAgent(), audio.thumbnailUrl()
        );
    }

    private static Resolved resolvePureJava(String target, boolean notifyErrors) {
        PureJavaYouTubeExtractor.ResolvedAudio audio = PureJavaYouTubeExtractor.resolve(target);
        if (audio == null) {
            if (notifyErrors) notify("Gagal mengambil stream YouTube (Native Java)");
            return null;
        }
        if (audio.isLive()) {
            if (notifyErrors) notify("Live streams cannot be requested");
            return null;
        }
        return new Resolved(
            audio.title(), audio.author(), audio.streamUrl(), audio.durationSec(),
            audio.pageUrl(), audio.userAgent(), audio.thumbnailUrl()
        );
    }

    private static String str(JsonObject o, String key, String fallback) {
        if (o.has(key) && !o.get(key).isJsonNull()) {
            try {
                String v = o.get(key).getAsString();
                return v == null ? fallback : v;
            } catch (Exception ignored) {}
        }
        return fallback;
    }

    private static String errorSuffix(String stderr) {
        String last = lastMeaningfulLine(stderr);
        return last.isEmpty() ? "" : (": " + last);
    }

    private static String lastMeaningfulLine(String text) {
        if (text == null) return "";
        String[] lines = text.split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            String t = lines[i].trim();
            if (!t.isEmpty()) return t.length() > 220 ? t.substring(0, 220) + "..." : t;
        }
        return "";
    }

    private static String sanitizeMusicTarget(String raw) {
        String q = raw == null ? "" : raw.trim();
        if (q.startsWith("http://") || q.startsWith("https://")) {
            try {
                URI uri = URI.create(q);
                String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
                boolean allowed = host.equals("youtube.com") || host.endsWith(".youtube.com")
                    || host.equals("youtu.be") || host.equals("music.youtube.com");
                return allowed ? q : null;
            } catch (Exception e) {
                return null;
            }
        }
        while (q.startsWith("-")) q = q.substring(1).trim();
        if (q.isEmpty()) return null;
        return "ytsearch1:" + q;
    }

    // ------------------------------------------------------------------------------------------
    // Playback (OpenAL primary + Pure-Java Decoder on Zalith/Android, ffmpeg on Desktop PC)
    // ------------------------------------------------------------------------------------------

    private static void playNextLoop() {
        try {
            while (!QUEUE.isEmpty()) {
                Track next = QUEUE.pollFirst();
                if (next == null) break;
                Track prev = currentTrack;
                if (prev != null && !suppressHistoryPush) {
                    PLAYBACK_HISTORY.addFirst(prev);
                    while (PLAYBACK_HISTORY.size() > 25) PLAYBACK_HISTORY.removeLast();
                }
                suppressHistoryPush = false;
                currentTrack = next;
                recordMusicHistory(next);
                String playedId = PureJavaYouTubeExtractor.extractVideoId(next.pageUrl());
                if (playedId.isBlank() && next.pageUrl().startsWith("audius://")) {
                    playedId = "audius:" + next.pageUrl().substring("audius://".length());
                }
                if (!playedId.isBlank()) {
                    synchronized (RECENT_PLAYED_IDS) {
                        RECENT_PLAYED_IDS.add(playedId);
                        while (RECENT_PLAYED_IDS.size() > 30) {
                            var it = RECENT_PLAYED_IDS.iterator();
                            if (it.hasNext()) { it.next(); it.remove(); } else break;
                        }
                    }
                }
                LyricsManager.onTrackChanged(next);
                VOTE_SKIPPERS.clear();
                paused = false;
                stopRequested = false;
                playedBytes = 0;
                activeSampleRate = DEFAULT_SAMPLE_RATE;
                resetDspState();
                activePlaybackThread = Thread.currentThread();
                try {
                    PyLiveConfig.MusicPlaybackMode mode = PyLiveConfig.get().musicPlaybackMode;
                    if (usePureJavaPipeline()) {
                        streamTrackPureJava(next);
                    } else if (mode == PyLiveConfig.MusicPlaybackMode.YTDLP_PIPE) {
                        streamTrackYtDlpPipe(next);
                    } else {
                        streamTrackFfmpeg(next);
                    }
                } catch (Throwable t) {
                    notify("Playback error: " + t.getMessage());
                } finally {
                    activePlaybackThread = null;
                    Thread.interrupted(); // clear any residual interrupt flag before next track
                }

                // Repeat mode handling when track ends naturally (not skipped/stopped)
                if (!stopRequested && !manualStopActive) {
                    int rep = PyLiveConfig.get().musicRepeatMode;
                    if (rep == 1) {
                        suppressHistoryPush = true;
                        QUEUE.addFirst(next);
                    } else if (rep == 2) {
                        QUEUE.addLast(next);
                    }
                }

                // Region-aware Autoplay runs asynchronously on AUTOPLAY_EXECUTOR (never blocking playback)
                if (QUEUE.isEmpty() && !manualStopActive && PyLiveConfig.get().musicAutoplay
                    && (!autoplaySeedVideoId.isBlank() || !autoplaySeedTitle.isBlank())) {
                    scheduleAutoplayFetchAsync();
                }
            }
        } finally {
            activePlaybackThread = null;
            currentTrack = null;
            playedBytes = 0;
            resetDspState();
            LyricsManager.clear();
            PLAYBACK_LOOP_RUNNING.set(false);
            if (!QUEUE.isEmpty() && PLAYBACK_LOOP_RUNNING.compareAndSet(false, true)) {
                PLAYBACK_EXECUTOR.submit(YtDlpMusicManager::playNextLoop);
            }
        }
    }

    private static void scheduleAutoplayFetchAsync() {
        if (!AUTOPLAY_FETCHING.compareAndSet(false, true)) return;
        AUTOPLAY_EXECUTOR.submit(() -> {
            try {
                if (manualStopActive || !PyLiveConfig.get().musicAutoplay || !QUEUE.isEmpty()) return;
                autoplayStep++;
                PureJavaYouTubeExtractor.ResolvedAudio rec = PureJavaYouTubeExtractor.recommendNext(
                    autoplaySeedVideoId, autoplaySeedTitle, autoplaySeedAuthor,
                    RECENT_PLAYED_IDS, autoplayStep, PyLiveConfig.get().maxSongDurationSeconds
                );
                if (rec != null && !rec.streamUrl().isBlank() && !manualStopActive) {
                    Track autoTrack = new Track(
                        rec.title(), rec.author(), "Autoplay", rec.streamUrl(),
                        rec.durationSec(), rec.pageUrl(), rec.userAgent(), rec.thumbnailUrl()
                    );
                    QUEUE.addLast(autoTrack);
                    if (!rec.videoId().isBlank()) {
                        autoplaySeedVideoId = rec.videoId();
                        autoplaySeedTitle = rec.title();
                        autoplaySeedAuthor = rec.author();
                    }
                    notify("Autoplay: " + autoTrack.title() + " - " + autoTrack.author());
                    if (PLAYBACK_LOOP_RUNNING.compareAndSet(false, true)) {
                        PLAYBACK_EXECUTOR.submit(YtDlpMusicManager::playNextLoop);
                    }
                }
            } catch (Exception ignored) {
            } finally {
                AUTOPLAY_FETCHING.set(false);
            }
        });
    }

    /** Per-attempt linear resampler converting any decoded sample rate (e.g. 44.1 kHz MP3) cleanly to 48 kHz. */
    private static final class SourceRateResampler {
        private byte[] buf = new byte[32768];
        private double frac = 0.0;
        private float prevL = 0f;
        private float prevR = 0f;

        void reset() {
            frac = 0.0;
            prevL = 0f;
            prevR = 0f;
        }

        byte[] convertToTarget(byte[] inBuf, int inLen, int srcRate, int dstRate, int[] outLenRef) {
            int inFrames = (inLen - (inLen & 3)) / 4;
            if (inFrames <= 0) {
                outLenRef[0] = 0;
                return inBuf;
            }
            if (srcRate <= 0 || srcRate == dstRate) {
                int lastOff = (inFrames - 1) * 4;
                prevL = (short) ((inBuf[lastOff] & 0xFF) | (inBuf[lastOff + 1] << 8));
                prevR = (short) ((inBuf[lastOff + 2] & 0xFF) | (inBuf[lastOff + 3] << 8));
                frac = 0.0;
                outLenRef[0] = inFrames * 4;
                return inBuf;
            }
            double step = (double) srcRate / (double) dstRate;
            int maxOutFrames = (int) Math.ceil((inFrames + 4) / step) + 8;
            int needed = maxOutFrames * 4;
            if (buf.length < needed) buf = new byte[needed];

            int outIdx = 0;
            double pos = frac;
            while (pos < inFrames) {
                int i0 = (int) Math.floor(pos);
                double t = pos - i0;
                float l0, r0, l1, r1;
                if (i0 < 0) {
                    l0 = prevL; r0 = prevR;
                } else {
                    int o0 = i0 * 4;
                    l0 = (short) ((inBuf[o0] & 0xFF) | (inBuf[o0 + 1] << 8));
                    r0 = (short) ((inBuf[o0 + 2] & 0xFF) | (inBuf[o0 + 3] << 8));
                }
                int i1 = Math.min(inFrames - 1, i0 + 1);
                int o1 = i1 * 4;
                l1 = (short) ((inBuf[o1] & 0xFF) | (inBuf[o1 + 1] << 8));
                r1 = (short) ((inBuf[o1 + 2] & 0xFF) | (inBuf[o1 + 3] << 8));

                int sL = Math.clamp(Math.round((float) (l0 + (l1 - l0) * t)), Short.MIN_VALUE, Short.MAX_VALUE);
                int sR = Math.clamp(Math.round((float) (r0 + (r1 - r0) * t)), Short.MIN_VALUE, Short.MAX_VALUE);
                buf[outIdx++] = (byte) (sL & 0xFF);
                buf[outIdx++] = (byte) ((sL >> 8) & 0xFF);
                buf[outIdx++] = (byte) (sR & 0xFF);
                buf[outIdx++] = (byte) ((sR >> 8) & 0xFF);
                pos += step;
            }
            frac = pos - inFrames;
            int lastOff = (inFrames - 1) * 4;
            prevL = (short) ((inBuf[lastOff] & 0xFF) | (inBuf[lastOff + 1] << 8));
            prevR = (short) ((inBuf[lastOff + 2] & 0xFF) | (inBuf[lastOff + 3] << 8));
            outLenRef[0] = outIdx;
            return buf;
        }
    }

    /**
     * 100% Pure-Java decoding (WebM/Opus, Ogg Opus/Vorbis, MP3, WAV) + unified 48 kHz OpenAL output.
     * - Opens output once at 48 kHz and resamples all sources (e.g. 44.1 kHz MP3) cleanly to 48 kHz (no chipmunk bug).
     * - Resets playedBytes, resampler, and all DSP state on every retry attempt.
     * - Automatically reopens output if OpenAL context is lost.
     * - Reports clear failure diagnostics if all fallback tiers fail.
     */
    private static void streamTrackPureJava(Track track) {
        String url = track.streamUrl();
        String ua = track.userAgent();
        PcmAudioOutput[] outRef = new PcmAudioOutput[1];
        boolean[] outPaused = new boolean[1];
        SourceRateResampler srcResampler = new SourceRateResampler();
        List<String> failureReasons = new ArrayList<>();

        try {
            activeSampleRate = DEFAULT_SAMPLE_RATE; // Unified 48 kHz output
            PcmAudioOutput initialOut = PcmAudioOutput.open(DEFAULT_SAMPLE_RATE);
            outRef[0] = initialOut;
            activeOutput = initialOut;

            int attempts = 0;
            while (!stopRequested) {
                // Reset per-attempt playback & DSP state so retries start clean
                playedBytes = 0L;
                resetDspState();
                srcResampler.reset();
                outPaused[0] = false;
                if (outRef[0] != null) {
                    try { outRef[0].flush(); } catch (Exception ignored) {}
                }

                try {
                    PureJavaAudioDecoder.streamUrl(url, ua, () -> stopRequested, (buf, len, srcSampleRate) -> {
                        if (stopRequested || len <= 0) return;

                        PcmAudioOutput out = outRef[0];
                        if (out == null || !out.isHealthy()) {
                            // OpenAL context lost -> cleanly reopen unified 48 kHz output
                            if (out != null) {
                                try { out.close(); } catch (Exception ignored) {}
                            }
                            out = PcmAudioOutput.open(DEFAULT_SAMPLE_RATE);
                            outRef[0] = out;
                            activeOutput = out;
                            outPaused[0] = false;
                        }

                        while ((paused || alertPaused) && !stopRequested) {
                            if (!outPaused[0]) { out.pause(); outPaused[0] = true; }
                            Thread.sleep(30);
                        }
                        if (stopRequested) return;
                        if (outPaused[0]) { out.resume(); outPaused[0] = false; }

                        // 1. Unify source sample rate -> 48 kHz (eliminates 44.1 kHz <-> 48 kHz chipmunk pitch shift)
                        int[] unifiedLen = {len};
                        byte[] pcm48k = srcResampler.convertToTarget(buf, len, srcSampleRate, DEFAULT_SAMPLE_RATE, unifiedLen);
                        int len48k = unifiedLen[0];
                        if (len48k <= 0) return;

                        // 2. Apply user Speed/Pitch tape resampler + DSP + Visualizer at 48 kHz
                        int[] resLen = {len48k};
                        byte[] playBuf = resampleTapeStyle(pcm48k, len48k, resLen);
                        int outLen = resLen[0];
                        if (outLen <= 0) return;
                        processPcmWithDspAndVisualizer(playBuf, outLen, DEFAULT_SAMPLE_RATE);
                        if (alertDucking && alertFadeGain <= 0.015f) {
                            alertPaused = true;
                        }

                        int off = 0;
                        while (off < outLen && !stopRequested) {
                            int written = out.write(playBuf, off, outLen - off);
                            if (written <= 0) break;
                            off += written;
                        }
                        playedBytes += len48k;
                    });
                    break;
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception ex) {
                    if (stopRequested) break;
                    String reason = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                    failureReasons.add("Tier " + (attempts + 1) + ": " + reason);
                    attempts++;
                    if (attempts >= 4) {
                        String summary = String.join(" | ", failureReasons);
                        if (summary.length() > 180) summary = summary.substring(0, 180) + "...";
                        notify("Gagal memutar lagu (" + summary + ")");
                        break;
                    }
                    Thread.sleep(40L);
                    {
                        Resolved fresh = null;
                        String vidId = PureJavaYouTubeExtractor.extractVideoId(track.pageUrl());
                        if (!vidId.isBlank()) {
                            PureJavaYouTubeExtractor.invalidateStreamCache(vidId);
                        }
                        // Tier 1 retry: NewPipeExtractor YouTube (Rhino JS solver)
                        if (attempts == 1 && !vidId.isBlank()) {
                            PureJavaYouTubeExtractor.ResolvedAudio npYt = NewPipeAudioExtractor.resolveYouTube(vidId);
                            if (npYt != null && !npYt.streamUrl().isBlank()) {
                                fresh = new Resolved(npYt.title(), npYt.author(), npYt.streamUrl(), npYt.durationSec(),
                                    npYt.pageUrl(), npYt.userAgent(), npYt.thumbnailUrl());
                            }
                        }
                        // Tier 2 retry: SoundCloud via NewPipeExtractor (100% free of YouTube PO-Token 403!)
                        if (fresh == null && attempts <= 2 && !track.title().isBlank()) {
                            PureJavaYouTubeExtractor.ResolvedAudio sc = NewPipeAudioExtractor.resolveSoundCloud(
                                track.title() + " " + track.author(), track.durationSec()
                            );
                            if (sc != null && !sc.streamUrl().isBlank()) {
                                fresh = new Resolved(sc.title(), sc.author(), sc.streamUrl(), sc.durationSec(),
                                    sc.pageUrl(), sc.userAgent(), sc.thumbnailUrl());
                            }
                        }
                        // Tier 2b retry: rotate InnerTube client or Invidious/Piped
                        if (fresh == null && attempts <= 2 && !vidId.isBlank()) {
                            PureJavaYouTubeExtractor.ResolvedAudio alt = PureJavaYouTubeExtractor.resolveByVideoId(vidId, attempts);
                            if (alt == null || alt.streamUrl().isBlank()) {
                                alt = PureJavaYouTubeExtractor.resolveViaInvidious(vidId, true);
                            }
                            if (alt != null && !alt.streamUrl().isBlank()) {
                                fresh = new Resolved(alt.title(), alt.author(), alt.streamUrl(), alt.durationSec(),
                                    alt.pageUrl(), alt.userAgent(), alt.thumbnailUrl());
                            }
                        }
                        // Tier 3 retry (Desktop PC): optional yt-dlp strict WebM/Opus/MP3 direct URL
                        if (fresh == null && attempts == 3 && !PlatformEnv.isAndroid()
                            && PyLiveConfig.get().musicPlaybackMode != PyLiveConfig.MusicPlaybackMode.PURE_JAVA
                            && PyLiveConfig.get().musicPlaybackMode != PyLiveConfig.MusicPlaybackMode.NEWPIPE
                            && !track.pageUrl().isBlank()) {
                            try {
                                Path ytDlp = ensureYtDlp();
                                Proc p = run(List.of(ytDlp.toString(), "-f", YTDLP_AUDIO_FMT,
                                    "--no-playlist", "--no-warnings", "-g", "--", track.pageUrl()), 30);
                                if (!p.timedOut() && p.exit() == 0 && !p.out().isBlank()) {
                                    String direct = p.out().trim().split("\\R")[0].trim();
                                    if (direct.startsWith("http")) {
                                        fresh = new Resolved(track.title(), track.author(), direct, track.durationSec(),
                                            track.pageUrl(), "", track.thumbnailUrl());
                                    }
                                }
                            } catch (Exception ignored) {}
                        }
                        // Tier 4 retry: Audius direct MP3 ONLY when title & duration match closely
                        if (fresh == null && attempts >= 3 && !track.title().isBlank()) {
                            PureJavaYouTubeExtractor.ResolvedAudio aud = PureJavaYouTubeExtractor.resolveViaAudius(
                                track.title() + " " + track.author(), track.durationSec()
                            );
                            if (aud != null && !aud.streamUrl().isBlank()) {
                                fresh = new Resolved(aud.title(), aud.author(), aud.streamUrl(), aud.durationSec(),
                                    aud.pageUrl(), aud.userAgent(), aud.thumbnailUrl());
                            }
                        }
                        if (fresh != null) {
                            url = fresh.streamUrl();
                            ua = fresh.userAgent();
                        } else {
                            String extra = PureJavaYouTubeExtractor.getLastFailureReason();
                            String summary = String.join(" | ", failureReasons) + (extra.isBlank() ? "" : " | " + extra);
                            if (summary.length() > 180) summary = summary.substring(0, 180) + "...";
                            notify("Semua sumber audio gagal (" + summary + ")");
                            break;
                        }
                    }
                }
            }
            if (!stopRequested && outRef[0] != null) {
                outRef[0].drain();
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            notify("Audio output error: " + ex.getMessage());
        } finally {
            cleanupActiveStream();
            if (outRef[0] != null) {
                try { outRef[0].close(); } catch (Exception ignored) {}
                if (activeOutput == outRef[0]) activeOutput = null;
            }
        }
    }

    /** Desktop ffmpeg pipe + OpenAL (with JavaSound fallback). */
    private static void streamTrackFfmpeg(Track track) {
        PcmAudioOutput output;
        try {
            activeSampleRate = DEFAULT_SAMPLE_RATE;
            output = PcmAudioOutput.open(DEFAULT_SAMPLE_RATE);
            activeOutput = output;
        } catch (Exception ex) {
            notify("Audio device error: " + ex.getMessage());
            return;
        }

        String url = track.streamUrl();
        String ua = track.userAgent();
        int attempts = 0;
        boolean fallbackToPipe = false;
        try {
            while (!stopRequested) {
                long startSec = playedBytes / activeBytesPerSec();
                StringBuilder ffErr = new StringBuilder();
                Process ff = startFfmpeg(url, startSec, ua, ffErr);
                activeFfmpeg = ff;
                long before = playedBytes;
                pump(ff, output);
                try { ff.destroyForcibly(); } catch (Exception ignored) {}
                activeFfmpeg = null;
                if (stopRequested) break;

                long playedSec = playedBytes / activeBytesPerSec();
                boolean early = track.durationSec() > 0 && playedSec < track.durationSec() - 4;
                if (!early) break;

                attempts++;
                String errText = ffErr.toString();
                boolean is403 = errText.contains("403") || errText.toLowerCase(Locale.ROOT).contains("forbidden");
                if (is403 && PyLiveConfig.get().musicPlaybackMode == PyLiveConfig.MusicPlaybackMode.AUTO
                    && !track.pageUrl().isBlank()) {
                    notify("YouTube 403 Forbidden -> beralih ke mode yt-dlp Pipe...");
                    fallbackToPipe = true;
                    break;
                }
                if (playedBytes == before) {
                    String why = lastMeaningfulLine(errText);
                    notify("Stream error" + (why.isEmpty() ? "" : (": " + why)) + " (retry " + attempts + "/" + MAX_RESUME_ATTEMPTS + ")");
                }
                if (attempts > MAX_RESUME_ATTEMPTS) {
                    notify("Giving up on \"" + track.title() + "\" after " + MAX_RESUME_ATTEMPTS + " retries");
                    break;
                }
                Thread.sleep(400L * attempts);
                if (attempts >= 1 && !track.pageUrl().isBlank()) {
                    Resolved fresh = resolveQuiet(track.pageUrl());
                    if (fresh != null) {
                        url = fresh.streamUrl();
                        if (fresh.userAgent() != null && !fresh.userAgent().isBlank()) ua = fresh.userAgent();
                    }
                }
            }
            if (!stopRequested && !fallbackToPipe) output.drain();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            notify("Audio playback error: " + ex.getMessage());
        } finally {
            if (!fallbackToPipe) {
                cleanupActiveStream();
            } else {
                Process p = activeFfmpeg;
                activeFfmpeg = null;
                if (p != null) { try { p.destroyForcibly(); } catch (Exception ignored) {} }
                try { output.flush(); } catch (Exception ignored) {}
            }
            try { output.close(); } catch (Exception ignored) {}
            if (activeOutput == output) activeOutput = null;
        }
        if (fallbackToPipe && !stopRequested) {
            streamTrackYtDlpPipe(track);
        }
    }

    /** Desktop yt-dlp -> ffmpeg direct pipe: inherits yt-dlp's full headers & anti-403 bypasses. */
    private static void streamTrackYtDlpPipe(Track track) {
        String target = (track.pageUrl() != null && !track.pageUrl().isBlank()) ? track.pageUrl() : track.streamUrl();
        if (target == null || target.isBlank()) {
            streamTrackPureJava(track);
            return;
        }
        PcmAudioOutput output;
        try {
            activeSampleRate = DEFAULT_SAMPLE_RATE;
            output = PcmAudioOutput.open(DEFAULT_SAMPLE_RATE);
            activeOutput = output;
        } catch (Exception ex) {
            notify("Audio device error: " + ex.getMessage());
            return;
        }

        Process ytProc = null;
        Process ffProc = null;
        long beforeBytes = playedBytes;
        boolean fallbackPureJava = false;
        StringBuilder ytErr = new StringBuilder();
        StringBuilder ffErr = new StringBuilder();
        try {
            Path ytDlp = ensureYtDlp();
            ytProc = new ProcessBuilder(
                ytDlp.toString(), "-f", YTDLP_AUDIO_FMT, "--no-playlist", "--no-warnings",
                "--quiet", "-o", "-", "--", target
            ).start();

            PyLiveConfig cfg = PyLiveConfig.get();
            List<String> ffCmd = new ArrayList<>();
            ffCmd.add(ffmpegCommand());
            ffCmd.addAll(List.of("-nostdin", "-hide_banner", "-loglevel", "error", "-i", "pipe:0", "-vn"));
            if (cfg.normalizeAudio) ffCmd.addAll(List.of("-af", "loudnorm=I=-16:TP=-2:LRA=11"));
            ffCmd.addAll(List.of("-f", "s16le", "-ac", "2", "-ar", String.valueOf(DEFAULT_SAMPLE_RATE), "pipe:1"));
            ffProc = new ProcessBuilder(ffCmd).start();
            activeFfmpeg = ffProc;

            drainErrorStream(ytProc.getErrorStream(), ytErr, "PyLive-ytdlp-stderr");
            drainErrorStream(ffProc.getErrorStream(), ffErr, "PyLive-ffmpeg-pipe-stderr");

            final Process srcP = ytProc;
            final Process dstP = ffProc;
            Thread pipeThread = new Thread(() -> {
                try (InputStream in = srcP.getInputStream(); OutputStream out = dstP.getOutputStream()) {
                    byte[] buf = new byte[16384];
                    int n;
                    while (!stopRequested && (n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                    out.flush();
                } catch (Exception ignored) {}
            }, "PyLive-ytdlp-pipe");
            pipeThread.setDaemon(true);
            pipeThread.start();

            pump(ffProc, output);
            if (!stopRequested) output.drain();
            if (!stopRequested && playedBytes == beforeBytes) {
                String why = lastMeaningfulLine(ytErr.toString());
                if (why.isEmpty()) why = lastMeaningfulLine(ffErr.toString());
                if (!track.pageUrl().isBlank()) {
                    notify("yt-dlp Pipe gagal" + (why.isEmpty() ? "" : (": " + why)) + " -> beralih ke Native Java...");
                    fallbackPureJava = true;
                } else if (!why.isEmpty()) {
                    notify("yt-dlp Pipe error: " + why);
                }
            }
        } catch (Exception ex) {
            if (!stopRequested && !track.pageUrl().isBlank()) {
                fallbackPureJava = true;
            } else {
                notify("yt-dlp Pipe error: " + ex.getMessage());
            }
        } finally {
            if (ytProc != null && ytProc.isAlive()) ytProc.destroyForcibly();
            if (ffProc != null && ffProc.isAlive()) ffProc.destroyForcibly();
            activeFfmpeg = null;
            if (!fallbackPureJava) {
                cleanupActiveStream();
            } else {
                try { output.flush(); } catch (Exception ignored) {}
            }
            try { output.close(); } catch (Exception ignored) {}
            if (activeOutput == output) activeOutput = null;
        }
        if (fallbackPureJava && !stopRequested) {
            Resolved fresh = resolvePureJava(track.pageUrl(), false);
            Track pjTrack = fresh != null
                ? new Track(track.title(), track.author(), track.requester(), fresh.streamUrl(),
                    track.durationSec() > 0 ? track.durationSec() : fresh.durationSec(),
                    track.pageUrl(), fresh.userAgent(), track.thumbnailUrl())
                : track;
            streamTrackPureJava(pjTrack);
        }
    }

    private static Resolved resolveQuiet(String pageUrl) {
        try {
            if (usePureJavaPipeline()) {
                return resolvePureJava(pageUrl, false);
            }
            Path ytDlp = ensureYtDlp();
            Proc p = run(List.of(ytDlp.toString(), "-f", YTDLP_AUDIO_FMT, "--no-playlist", "--no-warnings",
                "--dump-json", "--socket-timeout", "15", "--", pageUrl), 45);
            for (String l : p.out().split("\n")) {
                String t = l.trim();
                if (t.startsWith("{")) {
                    JsonObject m = JsonParser.parseString(t).getAsJsonObject();
                    String u = str(m, "url", "");
                    String uaFound = "";
                    if (m.has("http_headers") && m.get("http_headers").isJsonObject()) {
                        uaFound = str(m.getAsJsonObject("http_headers"), "User-Agent", "");
                    }
                    if (!u.isEmpty()) return new Resolved("", "", u, 0, pageUrl, uaFound, "");
                }
            }
        } catch (Exception ignored) {}
        return resolvePureJava(pageUrl, false);
    }

    private static Process startFfmpeg(String url, long startSec, String userAgent, StringBuilder errSink) throws Exception {
        PyLiveConfig cfg = PyLiveConfig.get();
        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpegCommand());
        cmd.addAll(List.of("-nostdin", "-hide_banner", "-loglevel", "error"));
        if (url.startsWith("http")) {
            cmd.addAll(List.of("-reconnect", "1", "-reconnect_streamed", "1", "-reconnect_delay_max", "5"));
            if (userAgent != null && !userAgent.isBlank()) cmd.addAll(List.of("-user_agent", userAgent));
        }
        if (startSec > 0) cmd.addAll(List.of("-ss", String.valueOf(startSec)));
        cmd.addAll(List.of("-i", url, "-vn"));
        if (cfg.normalizeAudio) cmd.addAll(List.of("-af", "loudnorm=I=-16:TP=-2:LRA=11"));
        cmd.addAll(List.of("-f", "s16le", "-ac", "2", "-ar", String.valueOf(DEFAULT_SAMPLE_RATE), "pipe:1"));

        Process p = new ProcessBuilder(cmd).start();
        Thread errReader = new Thread(() -> {
            try (InputStream es = p.getErrorStream()) {
                byte[] b = new byte[512];
                int n;
                while ((n = es.read(b)) != -1) {
                    if (errSink.length() < 4000) errSink.append(new String(b, 0, n, StandardCharsets.UTF_8));
                }
            } catch (Exception ignored) {}
        }, "PyLive-ffmpeg-stderr");
        errReader.setDaemon(true);
        errReader.start();
        return p;
    }

    /** Copies ffmpeg's PCM output to PcmAudioOutput in whole frames until EOF or stop. */
    private static void pump(Process ff, PcmAudioOutput output) throws Exception {
        byte[] buf = new byte[8192];
        boolean outPaused = false;
        try (InputStream in = ff.getInputStream()) {
            while (!stopRequested) {
                int read = in.readNBytes(buf, 0, buf.length);
                if (read <= 0) break;
                read -= read % FRAME_BYTES;
                if (read == 0) break;

                while ((paused || alertPaused) && !stopRequested) {
                    if (!outPaused) { output.pause(); outPaused = true; }
                    Thread.sleep(35);
                }
                if (stopRequested) break;
                if (outPaused) { output.resume(); outPaused = false; }

                int[] resLen = {read};
                byte[] playBuf = resampleTapeStyle(buf, read, resLen);
                int outLen = resLen[0];
                if (outLen <= 0) continue;
                processPcmWithDspAndVisualizer(playBuf, outLen, DEFAULT_SAMPLE_RATE);
                if (alertDucking && alertFadeGain <= 0.015f) {
                    alertPaused = true;
                }
                int off = 0;
                while (off < outLen && !stopRequested) {
                    int w = output.write(playBuf, off, outLen - off);
                    if (w <= 0) break;
                    off += w;
                }
                playedBytes += read;
            }
        } catch (java.io.IOException io) {
            if (!stopRequested) System.err.println("[PyLive] ffmpeg pipe closed: " + io.getMessage());
        } finally {
            if (outPaused) { try { output.resume(); } catch (Exception ignored) {} }
        }
    }

    // DangoMusic-inspired 2nd-order Biquad Low-Pass Filter state (WATER_CUTOFF = 450Hz)
    private static float bqX1L = 0f, bqX2L = 0f, bqY1L = 0f, bqY2L = 0f;
    private static float bqX1R = 0f, bqX2R = 0f, bqY1R = 0f, bqY2R = 0f;
    private static final int FFT_N = 256;
    private static final float[] FFT_RE = new float[FFT_N];
    private static final float[] FFT_IM = new float[FFT_N];

    // 4-comb Schroeder Stereo Reverb buffers (pre-allocated, zero GC on audio thread)
    private static final int COMB_MAX_SAMPLES = 16384; // >340ms at 48kHz for lush cavern echo
    private static final float[][] COMB_L = new float[4][COMB_MAX_SAMPLES];
    private static final float[][] COMB_R = new float[4][COMB_MAX_SAMPLES];
    private static final float[] COMB_LP_L = new float[4];
    private static final float[] COMB_LP_R = new float[4];
    private static final int[] COMB_POS = new int[4];
    // Mutually-prime delay times in milliseconds (L slightly offset from R for stereo cavern echo)
    private static final float[] COMB_BASE_MS = { 47.3f, 67.1f, 89.7f, 118.3f };

    // Nausea LFO Vibrato / Chorus short delay line
    private static final int CHORUS_BUF_SIZE = 2048;
    private static final float[] CHORUS_L = new float[CHORUS_BUF_SIZE];
    private static final float[] CHORUS_R = new float[CHORUS_BUF_SIZE];
    private static int chorusWritePos = 0;
    private static double chorusPhase = 0.0;

    // Death screen smooth pitch-down fractional ring buffer
    private static final int PITCH_BUF_SIZE = 8192;
    private static final float[] PITCH_L = new float[PITCH_BUF_SIZE];
    private static final float[] PITCH_R = new float[PITCH_BUF_SIZE];
    private static int pitchWritePos = 0;
    private static double pitchReadPos = 0.0;
    private static boolean pitchActive = false;

    // Radial EQ: Biquad Low-Shelf states for Bass (140 Hz) and Sub-Bass (55 Hz)
    private static float bassX1L = 0f, bassX2L = 0f, bassY1L = 0f, bassY2L = 0f;
    private static float bassX1R = 0f, bassX2R = 0f, bassY1R = 0f, bassY2R = 0f;
    private static float subX1L = 0f, subX2L = 0f, subY1L = 0f, subY2L = 0f;
    private static float subX1R = 0f, subX2R = 0f, subY1R = 0f, subY2R = 0f;
    private static float trebX1L = 0f, trebX2L = 0f, trebY1L = 0f, trebY2L = 0f;
    private static float trebX1R = 0f, trebX2R = 0f, trebY1R = 0f, trebY2R = 0f;

    // 8D Stereo Auto-Panning (L <-> R LFO)
    private static double pan8dPhase = 0.0;

    // Bagian E (Opsi A): Tape-style linear-interpolating resampler (Speed x Pitch coupled)
    private static byte[] resampleBuf = new byte[32768];
    private static double resampleFrac = 0.0;
    private static double resampleRateSmooth = 1.0;
    private static float prevResampleL = 0f;
    private static float prevResampleR = 0f;

    /** Resets all static DSP filter memories, reverb delay lines, and resampler states between tracks/retries. */
    private static void resetDspState() {
        bqX1L = bqX2L = bqY1L = bqY2L = 0f;
        bqX1R = bqX2R = bqY1R = bqY2R = 0f;
        for (int c = 0; c < COMB_L.length; c++) {
            Arrays.fill(COMB_L[c], 0f);
            Arrays.fill(COMB_R[c], 0f);
            COMB_POS[c] = 0;
            COMB_LP_L[c] = 0f;
            COMB_LP_R[c] = 0f;
        }
        Arrays.fill(CHORUS_L, 0f);
        Arrays.fill(CHORUS_R, 0f);
        chorusWritePos = 0;
        chorusPhase = 0.0;
        Arrays.fill(PITCH_L, 0f);
        Arrays.fill(PITCH_R, 0f);
        pitchWritePos = 0;
        pitchReadPos = 0.0;
        pitchActive = false;
        bassX1L = bassX2L = bassY1L = bassY2L = 0f;
        bassX1R = bassX2R = bassY1R = bassY2R = 0f;
        subX1L = subX2L = subY1L = subY2L = 0f;
        subX1R = subX2R = subY1R = subY2R = 0f;
        trebX1L = trebX2L = trebY1L = trebY2L = 0f;
        trebX1R = trebX2R = trebY1R = trebY2R = 0f;
        pan8dPhase = 0.0;
        resampleFrac = 0.0;
        resampleRateSmooth = 1.0;
        prevResampleL = 0f;
        prevResampleR = 0f;
        Arrays.fill(VIS_LEVELS, 0f);
    }

    private static byte[] resampleTapeStyle(byte[] inBuf, int inLen, int[] outLenRef) {
        PyLiveConfig cfg = PyLiveConfig.get();
        int inFrames = (inLen - (inLen % 4)) / 4;
        if (inFrames <= 0) {
            outLenRef[0] = 0;
            return inBuf;
        }
        double pitchFactor = Math.pow(2.0, ((cfg.audioPitchPct - 50.0) / 50.0) * 0.5);
        double targetRate = Math.clamp(PyLiveConfig.snapAudioSpeed(cfg.audioSpeed) * pitchFactor, 0.35, 2.5);
        resampleRateSmooth += (targetRate - resampleRateSmooth) * 0.25;

        if (Math.abs(resampleRateSmooth - 1.0) < 0.004 && Math.abs(targetRate - 1.0) < 0.004) {
            resampleRateSmooth = 1.0;
            resampleFrac = 0.0;
            int lastOff = (inFrames - 1) * 4;
            prevResampleL = (short) ((inBuf[lastOff] & 0xFF) | (inBuf[lastOff + 1] << 8));
            prevResampleR = (short) ((inBuf[lastOff + 2] & 0xFF) | (inBuf[lastOff + 3] << 8));
            outLenRef[0] = inFrames * 4;
            return inBuf;
        }

        int estOutFrames = (int) Math.ceil((inFrames + 2) / resampleRateSmooth) + 8;
        int needBytes = estOutFrames * 4;
        if (resampleBuf.length < needBytes) {
            resampleBuf = new byte[Math.max(needBytes, resampleBuf.length * 2)];
        }

        double pos = resampleFrac;
        int outFrames = 0;
        while (pos < inFrames) {
            int idx = (int) Math.floor(pos);
            float frac = (float) (pos - idx);
            float l0, r0, l1, r1;
            if (idx <= 0) {
                l0 = prevResampleL;
                r0 = prevResampleR;
                l1 = (short) ((inBuf[0] & 0xFF) | (inBuf[1] << 8));
                r1 = (short) ((inBuf[2] & 0xFF) | (inBuf[3] << 8));
            } else {
                int o0 = (idx - 1) * 4;
                int o1 = Math.min(idx, inFrames - 1) * 4;
                l0 = (short) ((inBuf[o0] & 0xFF) | (inBuf[o0 + 1] << 8));
                r0 = (short) ((inBuf[o0 + 2] & 0xFF) | (inBuf[o0 + 3] << 8));
                l1 = (short) ((inBuf[o1] & 0xFF) | (inBuf[o1 + 1] << 8));
                r1 = (short) ((inBuf[o1 + 2] & 0xFF) | (inBuf[o1 + 3] << 8));
            }
            int sL = Math.clamp(Math.round(l0 + (l1 - l0) * frac), Short.MIN_VALUE, Short.MAX_VALUE);
            int sR = Math.clamp(Math.round(r0 + (r1 - r0) * frac), Short.MIN_VALUE, Short.MAX_VALUE);
            int oo = outFrames * 4;
            resampleBuf[oo] = (byte) (sL & 0xFF);
            resampleBuf[oo + 1] = (byte) ((sL >> 8) & 0xFF);
            resampleBuf[oo + 2] = (byte) (sR & 0xFF);
            resampleBuf[oo + 3] = (byte) ((sR >> 8) & 0xFF);
            outFrames++;
            pos += resampleRateSmooth;
        }
        resampleFrac = pos - inFrames;
        int lastOff = (inFrames - 1) * 4;
        prevResampleL = (short) ((inBuf[lastOff] & 0xFF) | (inBuf[lastOff + 1] << 8));
        prevResampleR = (short) ((inBuf[lastOff + 2] & 0xFF) | (inBuf[lastOff + 3] << 8));
        outLenRef[0] = outFrames * 4;
        return resampleBuf;
    }

    private static void processPcmWithDspAndVisualizer(byte[] buf, int len, int sampleRate) {
        PyLiveConfig cfg = PyLiveConfig.get();
        int framesLen = len - (len % 4);
        if (framesLen <= 0) return;

        // Smooth environmental transitions (all toggles controllable via PyLiveConfig)
        float targetUw = (cfg.underwaterAudioMuffle && playerUnderwater) ? 1.0f : 0.0f;
        underwaterMix += (targetUw - underwaterMix) * 0.24f;

        float targetMenu = (cfg.menuAudioMuffle && playerMenuOpen) ? 1.0f : 0.0f;
        menuMix += (targetMenu - menuMix) * 0.22f;

        float targetCave = (cfg.caveAudioReverb) ? playerCaveScore : 0.0f;
        caveMix += (targetCave - caveMix) * 0.14f;
        caveRoomSizeSmooth += (playerCaveRoomSize - caveRoomSizeSmooth) * 0.12f;

        float targetLavaSnow = (cfg.lavaPowderSnowAudioMuffle && (playerInLava || playerInPowderSnow)) ? 1.0f : 0.0f;
        lavaSnowMix += (targetLavaSnow - lavaSnowMix) * 0.28f;

        float targetLowHp = (cfg.lowHealthAudioEffect) ? playerLowHealth : 0.0f;
        lowHealthMix += (targetLowHp - lowHealthMix) * 0.12f;

        float targetDmg = (cfg.damageAudioDuck && playerDamageDuck) ? 1.0f : 0.0f;
        damageDuckMix += (targetDmg - damageDuckMix) * (targetDmg > damageDuckMix ? 0.55f : 0.20f);

        float targetNausea = (cfg.potionAudioEffects && playerNausea) ? 1.0f : 0.0f;
        nauseaMix += (targetNausea - nauseaMix) * 0.16f;

        float targetDarkVis = (cfg.potionAudioEffects && playerDarkVision) ? 1.0f : 0.0f;
        darkVisionMix += (targetDarkVis - darkVisionMix) * 0.18f;

        float targetRain = (cfg.weatherAudioEffect && playerRaining) ? 1.0f : 0.0f;
        rainMix += (targetRain - rainMix) * 0.08f;

        float targetThunder = (cfg.weatherAudioEffect && playerThunderDuck) ? 1.0f : 0.0f;
        thunderDuckMix += (targetThunder - thunderDuckMix) * (targetThunder > thunderDuckMix ? 0.55f : 0.18f);

        float targetNether = (cfg.dimensionAudioReverb && playerDimensionType == 1) ? 1.0f : 0.0f;
        netherMix += (targetNether - netherMix) * 0.10f;

        float targetEnd = (cfg.dimensionAudioReverb && playerDimensionType == 2) ? 1.0f : 0.0f;
        endMix += (targetEnd - endMix) * 0.10f;

        float targetDeath = (cfg.deathAudioEffect && playerDead) ? 1.0f : 0.0f;
        deathMix += (targetDeath - deathMix) * 0.09f;

        float targetElytra = (cfg.elytraAltitudeAudioReverb && playerElytraOrHigh) ? 1.0f : 0.0f;
        elytraMix += (targetElytra - elytraMix) * 0.12f;

        float targetSleep = (cfg.sleepAudioFade && playerSleeping) ? 0.06f : 1.0f;
        sleepFadeGain += (targetSleep - sleepFadeGain) * 0.14f;

        float targetAlert = alertDucking ? 0.0f : 1.0f;
        alertFadeGain += (targetAlert - alertFadeGain) * (alertDucking ? 0.34f : 0.20f);

        // Compute combined gain attenuation
        float envGain = 1.0f;
        envGain *= (1.0f - underwaterMix * 0.22f);
        envGain *= (1.0f - lavaSnowMix * 0.30f);
        envGain *= (1.0f - menuMix * 0.32f);
        envGain *= (1.0f - damageDuckMix * 0.42f);
        envGain *= (1.0f - thunderDuckMix * 0.28f);
        envGain *= (1.0f - darkVisionMix * 0.16f);
        envGain *= (1.0f - deathMix * 0.62f);

        float baseGain = muted ? 0f : (cfg.musicVolume * GAIN_BOOST * sleepFadeGain * alertFadeGain * VoiceDuckingManager.getDuckMultiplier());
        float gain = baseGain * envGain;

        // Compute combined low-pass cutoff (deepest active effect wins smoothly on log-Hz scale)
                int sr = Math.max(8000, sampleRate);
        double logMax = Math.log(18000.0);
        double logFc = logMax;
        if (underwaterMix > 0.005f) {
            logFc = Math.min(logFc, logMax + (Math.log(450.0) - logMax) * underwaterMix);
        }
        if (lavaSnowMix > 0.005f) {
            logFc = Math.min(logFc, logMax + (Math.log(280.0) - logMax) * lavaSnowMix);
        }
        if (deathMix > 0.005f) {
            logFc = Math.min(logFc, logMax + (Math.log(320.0) - logMax) * deathMix);
        }
        if (lowHealthMix > 0.005f) {
            logFc = Math.min(logFc, logMax + (Math.log(720.0) - logMax) * lowHealthMix);
        }
        if (damageDuckMix > 0.005f) {
            logFc = Math.min(logFc, logMax + (Math.log(920.0) - logMax) * damageDuckMix);
        }
        if (darkVisionMix > 0.005f) {
            logFc = Math.min(logFc, logMax + (Math.log(1250.0) - logMax) * darkVisionMix);
        }
        if (menuMix > 0.005f) {
            logFc = Math.min(logFc, logMax + (Math.log(1850.0) - logMax) * menuMix);
        }
        if (rainMix > 0.005f) {
            logFc = Math.min(logFc, logMax + (Math.log(6500.0) - logMax) * rainMix);
        }

        float fc = (float) Math.clamp(Math.exp(logFc), 200.0, 18000.0);
        boolean applyLpf = fc < 17400f;
        double w0 = 2.0 * Math.PI * fc / sr;
        double cosW = Math.cos(w0);
        double alpha = Math.sin(w0) / (2.0 * 0.7071); // Butterworth Q = 0.7071
        double a0 = 1.0 + alpha;
        float b0 = (float) (((1.0 - cosW) * 0.5) / a0);
        float b1 = (float) ((1.0 - cosW) / a0);
        float b2 = b0;
        float a1 = (float) ((-2.0 * cosW) / a0);
        float a2 = (float) ((1.0 - alpha) / a0);

        // Compute unified Schroeder Reverb parameters (Cave / Nether / End / Elytra)
        float reverbWet = 0f;
        float reverbRoom = 0.5f;
        float reverbFeedback = 0.30f;
        float reverbDamp = 0.35f; // higher = warmer/darker tail

        if (caveMix > 0.01f) {
            // Lush resonant cave echo ("bergema di dalam goa") scaled by room size
            float effRoom = Math.max(0.55f, caveRoomSizeSmooth);
            float w = caveMix * (0.48f + 0.22f * effRoom);
            if (w > reverbWet) {
                reverbWet = w;
                reverbRoom = effRoom;
                reverbFeedback = Math.min(0.82f, 0.60f + 0.20f * effRoom);
                reverbDamp = 0.20f;
            }
        }
        if (netherMix > 0.01f) {
            float w = netherMix * 0.17f;
            if (w > reverbWet) {
                reverbWet = w;
                reverbRoom = 0.32f;
                reverbFeedback = 0.28f;
                reverbDamp = 0.52f; // warm, dark short reverb
            }
        }
        if (endMix > 0.01f) {
            float w = endMix * 0.23f;
            if (w > reverbWet) {
                reverbWet = w;
                reverbRoom = 0.96f;
                reverbFeedback = 0.45f;
                reverbDamp = 0.14f; // bright, long ethereal reverb
            }
        }
        if (elytraMix > 0.01f) {
            float w = elytraMix * 0.12f;
            if (w > reverbWet) {
                reverbWet = w;
                reverbRoom = 0.85f;
                reverbFeedback = 0.32f;
                reverbDamp = 0.18f; // wide, thin open-air reverb
            }
        }
        // Keep wet mix conservative so music never gets muddy
        reverbWet = Math.min(reverbWet, 0.68f);
        boolean applyReverb = reverbWet > 0.008f;

        int[] combDelaysL = null;
        int[] combDelaysR = null;
        if (applyReverb) {
            combDelaysL = new int[4];
            combDelaysR = new int[4];
            float sizeScale = 0.58f + 0.68f * reverbRoom; // scales ~23..115 ms
            for (int c = 0; c < 4; c++) {
                int base = Math.round((COMB_BASE_MS[c] * sizeScale) * sr / 1000f);
                combDelaysL[c] = Math.clamp(base, 64, COMB_MAX_SAMPLES - 32);
                // Slight stereo offset (+23..41 samples) for natural stereo width
                combDelaysR[c] = Math.clamp(base + 23 + c * 7, 64, COMB_MAX_SAMPLES - 1);
            }
        }

        boolean applyChorus = nauseaMix > 0.01f;
        double chorusInc = (2.0 * Math.PI * 1.55) / sr;
        float chorusWet = nauseaMix * 0.34f;

        boolean applyDeathPitch = deathMix > 0.02f;
        double pitchStep = 1.0 - (deathMix * 0.22); // slows down smoothly to 0.78x on death screen
        if (!applyDeathPitch) {
            pitchActive = false;
        }

        int totalFrames = framesLen / 4;
        int fftStep = Math.max(1, totalFrames / FFT_N);
        int fftIdx = 0;

        // Radial EQ: Biquad Low-Shelf coefficients for Bass (140 Hz) & Sub-Bass (55 Hz)
        boolean applyBass = cfg.audioBassPct > 0;
        float bB0 = 1f, bB1 = 0f, bB2 = 0f, bA1 = 0f, bA2 = 0f;
        if (applyBass) {
            double bDb = (cfg.audioBassPct / 100.0) * 10.0;
            double bGainA = Math.pow(10.0, bDb / 40.0);
            double bw0 = 2.0 * Math.PI * 140.0 / sr;
            double bCosW = Math.cos(bw0), bSinW = Math.sin(bw0);
            double bAlpha = bSinW * 0.5 * Math.sqrt(2.0);
            double bTwoSqrt = 2.0 * Math.sqrt(bGainA) * bAlpha;
            double bA0 = (bGainA + 1.0) + (bGainA - 1.0) * bCosW + bTwoSqrt;
            bB0 = (float) ((bGainA * ((bGainA + 1.0) - (bGainA - 1.0) * bCosW + bTwoSqrt)) / bA0);
            bB1 = (float) ((2.0 * bGainA * ((bGainA - 1.0) - (bGainA + 1.0) * bCosW)) / bA0);
            bB2 = (float) ((bGainA * ((bGainA + 1.0) - (bGainA - 1.0) * bCosW - bTwoSqrt)) / bA0);
            bA1 = (float) ((-2.0 * ((bGainA - 1.0) + (bGainA + 1.0) * bCosW)) / bA0);
            bA2 = (float) (((bGainA + 1.0) + (bGainA - 1.0) * bCosW - bTwoSqrt) / bA0);
        }
        boolean applySub = cfg.audioSubPct > 0;
        float sB0 = 1f, sB1 = 0f, sB2 = 0f, sA1 = 0f, sA2 = 0f;
        if (applySub) {
            double sDb = (cfg.audioSubPct / 100.0) * 12.0;
            double sGainA = Math.pow(10.0, sDb / 40.0);
            double sw0 = 2.0 * Math.PI * 55.0 / sr;
            double sCosW = Math.cos(sw0), sSinW = Math.sin(sw0);
            double sAlpha = sSinW * 0.5 * Math.sqrt(2.0);
            double sTwoSqrt = 2.0 * Math.sqrt(sGainA) * sAlpha;
            double sA0 = (sGainA + 1.0) + (sGainA - 1.0) * sCosW + sTwoSqrt;
            sB0 = (float) ((sGainA * ((sGainA + 1.0) - (sGainA - 1.0) * sCosW + sTwoSqrt)) / sA0);
            sB1 = (float) ((2.0 * sGainA * ((sGainA - 1.0) - (sGainA + 1.0) * sCosW)) / sA0);
            sB2 = (float) ((sGainA * ((sGainA + 1.0) - (sGainA - 1.0) * sCosW - sTwoSqrt)) / sA0);
            sA1 = (float) ((-2.0 * ((sGainA - 1.0) + (sGainA + 1.0) * sCosW)) / sA0);
            sA2 = (float) (((sGainA + 1.0) + (sGainA - 1.0) * sCosW - sTwoSqrt) / sA0);
        }
        boolean applyTreble = cfg.audioTreblePct > 0;
        float tB0 = 1f, tB1 = 0f, tB2 = 0f, tA1 = 0f, tA2 = 0f;
        if (applyTreble) {
            double tDb = (cfg.audioTreblePct / 100.0) * 10.0;
            double tGainA = Math.pow(10.0, tDb / 40.0);
            double tw0 = 2.0 * Math.PI * 4500.0 / sr;
            double tCosW = Math.cos(tw0), tSinW = Math.sin(tw0);
            double tAlpha = tSinW * 0.5 * Math.sqrt(2.0);
            double tTwoSqrt = 2.0 * Math.sqrt(tGainA) * tAlpha;
            double tA0 = (tGainA + 1.0) - (tGainA - 1.0) * tCosW + tTwoSqrt;
            tB0 = (float) ((tGainA * ((tGainA + 1.0) + (tGainA - 1.0) * tCosW + tTwoSqrt)) / tA0);
            tB1 = (float) ((-2.0 * tGainA * ((tGainA - 1.0) + (tGainA + 1.0) * tCosW)) / tA0);
            tB2 = (float) ((tGainA * ((tGainA + 1.0) + (tGainA - 1.0) * tCosW - tTwoSqrt)) / tA0);
            tA1 = (float) ((2.0 * ((tGainA - 1.0) - (tGainA + 1.0) * tCosW)) / tA0);
            tA2 = (float) (((tGainA + 1.0) - (tGainA - 1.0) * tCosW - tTwoSqrt) / tA0);
        }
        boolean apply8dPan = cfg.audio8dPanning;
        double pan8dInc = (2.0 * Math.PI * Math.clamp(cfg.audio8dSpeed, 0.05f, 2.0f)) / sr;

        final float knee = 24000f;
        final float headroom = 32767f - knee;

        for (int f = 0; f < totalFrames; f++) {
            int i = f * 4;
            int rawL = (buf[i] & 0xFF) | (buf[i + 1] << 8);
            int rawR = (buf[i + 2] & 0xFF) | (buf[i + 3] << 8);

            // Capture Hanning-windowed pre-volume mono samples for real-time 256-pt FFT
            if (fftIdx < FFT_N && (f % fftStep == 0)) {
                float mono = (rawL + rawR) * 0.5f / 32768f;
                float hann = 0.5f * (1f - (float) Math.cos(2.0 * Math.PI * fftIdx / (FFT_N - 1)));
                FFT_RE[fftIdx] = mono * hann;
                FFT_IM[fftIdx] = 0f;
                fftIdx++;
            }

            float sL = rawL;
            float sR = rawR;

            // 1. Death screen subtle pitch-down (fractional delay ring buffer)
            PITCH_L[pitchWritePos] = sL;
            PITCH_R[pitchWritePos] = sR;
            if (applyDeathPitch) {
                if (!pitchActive) {
                    pitchActive = true;
                    pitchReadPos = pitchWritePos;
                }
                int idx0 = ((int) Math.floor(pitchReadPos)) & (PITCH_BUF_SIZE - 1);
                int idx1 = (idx0 + 1) & (PITCH_BUF_SIZE - 1);
                float frac = (float) (pitchReadPos - Math.floor(pitchReadPos));
                float pL = PITCH_L[idx0] + (PITCH_L[idx1] - PITCH_L[idx0]) * frac;
                float pR = PITCH_R[idx0] + (PITCH_R[idx1] - PITCH_R[idx0]) * frac;
                sL = sL + (pL - sL) * deathMix;
                sR = sR + (pR - sR) * deathMix;
                pitchReadPos += pitchStep;
                if (pitchReadPos >= PITCH_BUF_SIZE) pitchReadPos -= PITCH_BUF_SIZE;
            }
            pitchWritePos = (pitchWritePos + 1) & (PITCH_BUF_SIZE - 1);

            // 2. Nausea vibrato / chorus
            if (applyChorus) {
                CHORUS_L[chorusWritePos] = sL;
                CHORUS_R[chorusWritePos] = sR;
                float lfo = (float) Math.sin(chorusPhase);
                chorusPhase += chorusInc;
                if (chorusPhase > 2.0 * Math.PI) chorusPhase -= 2.0 * Math.PI;
                float delaySamplesL = (0.011f + 0.004f * lfo) * sr;
                float delaySamplesR = (0.011f - 0.004f * lfo) * sr;
                float rPosL = chorusWritePos - delaySamplesL;
                while (rPosL < 0) rPosL += CHORUS_BUF_SIZE;
                int cL0 = ((int) rPosL) & (CHORUS_BUF_SIZE - 1);
                int cL1 = (cL0 + 1) & (CHORUS_BUF_SIZE - 1);
                float fL = rPosL - (int) rPosL;
                float wetCL = CHORUS_L[cL0] + (CHORUS_L[cL1] - CHORUS_L[cL0]) * fL;

                float rPosR = chorusWritePos - delaySamplesR;
                while (rPosR < 0) rPosR += CHORUS_BUF_SIZE;
                int cR0 = ((int) rPosR) & (CHORUS_BUF_SIZE - 1);
                int cR1 = (cR0 + 1) & (CHORUS_BUF_SIZE - 1);
                float fR = rPosR - (int) rPosR;
                float wetCR = CHORUS_R[cR0] + (CHORUS_R[cR1] - CHORUS_R[cR0]) * fR;

                sL = sL * (1f - chorusWet * 0.45f) + wetCL * chorusWet;
                sR = sR * (1f - chorusWet * 0.45f) + wetCR * chorusWet;
                chorusWritePos = (chorusWritePos + 1) & (CHORUS_BUF_SIZE - 1);
            }

            // 3. 2nd-order Biquad Low-Pass Filter (underwater, lava/snow, menu, low HP, damage, potion, rain, death)
            if (applyLpf) {
                float yL = b0 * sL + b1 * bqX1L + b2 * bqX2L - a1 * bqY1L - a2 * bqY2L;
                bqX2L = bqX1L; bqX1L = sL; bqY2L = bqY1L; bqY1L = yL;
                float yR = b0 * sR + b1 * bqX1R + b2 * bqX2R - a1 * bqY1R - a2 * bqY2R;
                bqX2R = bqX1R; bqX1R = sR; bqY2R = bqY1R; bqY1R = yR;
                sL = yL;
                sR = yR;
            } else {
                bqX2L = bqX1L = bqY2L = bqY1L = sL;
                bqX2R = bqX1R = bqY2R = bqY1R = sR;
            }

            // 4. 4-Comb Schroeder Stereo Reverb (Cave raycast, Nether, End, Elytra/High Altitude)
            if (applyReverb) {
                float revL = 0f;
                float revR = 0f;
                float oneMinusDamp = 1.0f - reverbDamp;
                for (int c = 0; c < 4; c++) {
                    int wIdx = COMB_POS[c];
                    int rIdxL = (wIdx - combDelaysL[c]) & (COMB_MAX_SAMPLES - 1);
                    int rIdxR = (wIdx - combDelaysR[c]) & (COMB_MAX_SAMPLES - 1);
                    float dL = COMB_L[c][rIdxL];
                    float dR = COMB_R[c][rIdxR];
                    COMB_LP_L[c] = dL * oneMinusDamp + COMB_LP_L[c] * reverbDamp;
                    COMB_LP_R[c] = dR * oneMinusDamp + COMB_LP_R[c] * reverbDamp;
                    COMB_L[c][wIdx] = sL + COMB_LP_L[c] * reverbFeedback;
                    COMB_R[c][wIdx] = sR + COMB_LP_R[c] * reverbFeedback;
                    COMB_POS[c] = (wIdx + 1) & (COMB_MAX_SAMPLES - 1);
                    revL += dL;
                    revR += dR;
                }
                revL *= 0.25f;
                revR *= 0.25f;
                sL = sL * (1.0f - reverbWet * 0.24f) + revL * (reverbWet * 1.18f);
                sR = sR * (1.0f - reverbWet * 0.24f) + revR * (reverbWet * 1.18f);
            }

            // 5. Radial Bass (140 Hz) & Sub-Bass (55 Hz) Low-Shelf EQ
            if (applyBass) {
                float yL = bB0 * sL + bB1 * bassX1L + bB2 * bassX2L - bA1 * bassY1L - bA2 * bassY2L;
                bassX2L = bassX1L; bassX1L = sL; bassY2L = bassY1L; bassY1L = yL;
                float yR = bB0 * sR + bB1 * bassX1R + bB2 * bassX2R - bA1 * bassY1R - bA2 * bassY2R;
                bassX2R = bassX1R; bassX1R = sR; bassY2R = bassY1R; bassY1R = yR;
                sL = yL; sR = yR;
            }
            if (applySub) {
                float yL = sB0 * sL + sB1 * subX1L + sB2 * subX2L - sA1 * subY1L - sA2 * subY2L;
                subX2L = subX1L; subX1L = sL; subY2L = subY1L; subY1L = yL;
                float yR = sB0 * sR + sB1 * subX1R + sB2 * subX2R - sA1 * subY1R - sA2 * subY2R;
                subX2R = subX1R; subX1R = sR; subY2R = subY1R; subY1R = yR;
                sL = yL; sR = yR;
            }

            if (applyTreble) {
                float yL = tB0 * sL + tB1 * trebX1L + tB2 * trebX2L - tA1 * trebY1L - tA2 * trebY2L;
                trebX2L = trebX1L; trebX1L = sL; trebY2L = trebY1L; trebY1L = yL;
                float yR = tB0 * sR + tB1 * trebX1R + tB2 * trebX2R - tA1 * trebY1R - tA2 * trebY2R;
                trebX2R = trebX1R; trebX1R = sR; trebY2R = trebY1R; trebY1R = yR;
                sL = yL; sR = yR;
            }

            // 6. 8D Stereo Auto-Panning (smooth L <-> R movement via equal-power law)
            if (apply8dPan) {
                float pan = (float) Math.sin(pan8dPhase) * 0.86f;
                pan8dPhase += pan8dInc;
                if (pan8dPhase > 2.0 * Math.PI) pan8dPhase -= 2.0 * Math.PI;
                double theta = (pan * 0.5 + 0.5) * (Math.PI * 0.5);
                float gL = (float) (Math.cos(theta) * 1.41421356);
                float gR = (float) (Math.sin(theta) * 1.41421356);
                float monoMix = (sL + sR) * 0.20f;
                sL = (sL * 0.80f + monoMix) * gL;
                sR = (sR * 0.80f + monoMix) * gR;
            }

            sL *= gain;
            sR *= gain;

            float aL = Math.abs(sL);
            if (aL > knee) {
                float y = knee + headroom * (float) Math.tanh((aL - knee) / headroom);
                sL = sL < 0 ? -y : y;
            }
            float aR = Math.abs(sR);
            if (aR > knee) {
                float y = knee + headroom * (float) Math.tanh((aR - knee) / headroom);
                sR = sR < 0 ? -y : y;
            }

            int outL = Math.clamp(Math.round(sL), Short.MIN_VALUE, Short.MAX_VALUE);
            int outR = Math.clamp(Math.round(sR), Short.MIN_VALUE, Short.MAX_VALUE);
            buf[i] = (byte) (outL & 0xFF);
            buf[i + 1] = (byte) ((outL >> 8) & 0xFF);
            buf[i + 2] = (byte) (outR & 0xFF);
            buf[i + 3] = (byte) ((outR >> 8) & 0xFF);
        }

        if (!muted && fftIdx >= FFT_N) {
            runRadix2Fft(FFT_RE, FFT_IM);
            int[] edges = {1, 2, 3, 4, 6, 8, 11, 15, 20, 27, 36, 48, 63, 82, 104, 127};
            int prevBin = 1;
            for (int b = 0; b < VIS_BANDS; b++) {
                int endBin = Math.max(prevBin + 1, edges[b] + 1);
                float peak = 0f;
                for (int k = prevBin; k < Math.min(FFT_N / 2, endBin); k++) {
                    float mag = (float) Math.sqrt(FFT_RE[k] * FFT_RE[k] + FFT_IM[k] * FFT_IM[k]) / (FFT_N * 0.25f);
                    if (mag > peak) peak = mag;
                }
                prevBin = Math.min(FFT_N / 2 - 1, edges[b]);
                float db = (float) (20.0 * Math.log10(Math.max(1e-4f, peak)));
                float norm = Math.clamp((db + 48f) / 42f, 0.06f, 1.0f);
                VIS_LEVELS[b] = norm > VIS_LEVELS[b]
                    ? (VIS_LEVELS[b] * 0.35f + norm * 0.65f)
                    : (VIS_LEVELS[b] * 0.76f + norm * 0.24f);
            }
        }
    }

    private static void runRadix2Fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                float tr = re[i]; re[i] = re[j]; re[j] = tr;
                float ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            float wLenRe = (float) Math.cos(ang);
            float wLenIm = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float wRe = 1f, wIm = 0f;
                int half = len >> 1;
                for (int j = 0; j < half; j++) {
                    int u = i + j, v = i + j + half;
                    float vRe = re[v] * wRe - im[v] * wIm;
                    float vIm = re[v] * wIm + im[v] * wRe;
                    re[v] = re[u] - vRe;
                    im[v] = im[u] - vIm;
                    re[u] += vRe;
                    im[u] += vIm;
                    float nextRe = wRe * wLenRe - wIm * wLenIm;
                    wIm = wRe * wLenIm + wIm * wLenRe;
                    wRe = nextRe;
                }
            }
        }
    }

    public static void togglePause() {
        if (currentTrack == null) return;
        paused = !paused;
    }

    public static void skipCurrent() {
        PyLiveSoundManager.play(PyLiveSoundManager.MUSIC_SKIP);
        stopActiveStream();
    }

    public static void playPrevious() {
        Track prev = PLAYBACK_HISTORY.pollFirst();
        if (prev == null) {
            if (currentTrack != null) {
                suppressHistoryPush = true;
                QUEUE.addFirst(currentTrack);
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                stopActiveStream();
            }
            return;
        }
        if (currentTrack != null) {
            QUEUE.addFirst(currentTrack);
        }
        suppressHistoryPush = true;
        QUEUE.addFirst(prev);
        PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
        stopActiveStream();
    }

    public static int getRepeatMode() {
        return PyLiveConfig.get().musicRepeatMode;
    }

    public static void toggleRepeat() {
        PyLiveConfig cfg = PyLiveConfig.get();
        cfg.musicRepeatMode = (cfg.musicRepeatMode + 1) % 3; // 0=OFF, 1=ONE, 2=ALL
        PyLiveConfig.save();
        PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
    }

    public static boolean isCurrentTrackLiked() {
        Track cur = currentTrack;
        if (cur == null) return false;
        PyLiveConfig.MusicPlaylist liked = findOrCreateLikedPlaylist(false);
        if (liked == null || liked.tracks == null) return false;
        for (PyLiveConfig.PlaylistTrack pt : liked.tracks) {
            if (sameTrack(pt, cur)) return true;
        }
        return false;
    }

    public static boolean toggleLikeCurrentTrack() {
        Track cur = currentTrack;
        if (cur == null) return false;
        PyLiveConfig.MusicPlaylist liked = findOrCreateLikedPlaylist(true);
        for (int i = 0; i < liked.tracks.size(); i++) {
            if (sameTrack(liked.tracks.get(i), cur)) {
                liked.tracks.remove(i);
                PyLiveConfig.save();
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                return false;
            }
        }
        liked.tracks.add(0, new PyLiveConfig.PlaylistTrack(
            cur.title(), cur.author(), cur.pageUrl(), cur.durationSec(), cur.thumbnailUrl()
        ));
        PyLiveConfig.save();
        PyLiveSoundManager.play(PyLiveSoundManager.EVENT_MILESTONE);
        return true;
    }

    private static PyLiveConfig.MusicPlaylist findOrCreateLikedPlaylist(boolean createIfMissing) {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (cfg.playlists == null) cfg.playlists = new ArrayList<>();
        for (PyLiveConfig.MusicPlaylist pl : cfg.playlists) {
            if ("Liked Music".equalsIgnoreCase(pl.name)) return pl;
        }
        if (!createIfMissing) return null;
        PyLiveConfig.MusicPlaylist pl = new PyLiveConfig.MusicPlaylist("Liked Music");
        cfg.playlists.add(0, pl);
        return pl;
    }

    private static boolean sameTrack(PyLiveConfig.PlaylistTrack pt, Track t) {
        if (pt == null || t == null) return false;
        if (pt.videoUrl != null && !pt.videoUrl.isBlank() && t.pageUrl() != null && pt.videoUrl.equalsIgnoreCase(t.pageUrl())) {
            return true;
        }
        return pt.title != null && pt.title.equalsIgnoreCase(t.title());
    }

    private static void recordMusicHistory(Track t) {
        if (t == null || t.title() == null || t.title().isBlank()) return;
        PyLiveConfig cfg = PyLiveConfig.get();
        if (cfg.musicHistory == null) cfg.musicHistory = new ArrayList<>();
        synchronized (cfg.musicHistory) {
            cfg.musicHistory.removeIf(h -> sameTrack(h, t));
            cfg.musicHistory.add(0, new PyLiveConfig.PlaylistTrack(
                t.title(), t.author(), t.pageUrl(), t.durationSec(), t.thumbnailUrl()
            ));
            while (cfg.musicHistory.size() > 18) {
                cfg.musicHistory.remove(cfg.musicHistory.size() - 1);
            }
        }
        PyLiveConfig.save();
    }

    private static void cleanupActiveStream() {
        Process p = activeFfmpeg;
        activeFfmpeg = null;
        if (p != null) p.destroyForcibly();
        PcmAudioOutput out = activeOutput;
        if (out != null) {
            try { out.flush(); } catch (Exception ignored) {}
        }
    }

    private static void stopActiveStream() {
        stopRequested = true;
        cleanupActiveStream();
        Thread playThread = activePlaybackThread;
        if (playThread != null && playThread != Thread.currentThread()) {
            playThread.interrupt();
        }
    }

    /**
     * Step 5 Music Self-Test (!pymusictest):
     * Verifies (1) OpenAL/PCM 48 kHz output, (2) YouTube/Invidious/Piped resolver chain,
     * and (3) 3-second real audio stream decode so any device (PC/Linux/Android) can be diagnosed in one command.
     */
    public static void runMusicSelfTest() {
        if (!SELF_TEST_RUNNING.compareAndSet(false, true)) {
            notify("[MusicTest] Self-test sedang berjalan...");
            return;
        }
        notify("[MusicTest] Memulai diagnostik (OpenAL -> Resolver -> Decode 3 detik)...");
        FETCH_EXECUTOR.submit(() -> {
            try {
                // 1. OpenAL / PCM Output check
                String audioBackend;
                long t0 = System.currentTimeMillis();
                try (PcmAudioOutput testOut = PcmAudioOutput.open(DEFAULT_SAMPLE_RATE)) {
                    byte[] silence = new byte[DEFAULT_SAMPLE_RATE * 4 / 20]; // 50ms silence @ 48 kHz stereo
                    testOut.write(silence, 0, silence.length);
                    boolean ok = testOut.isHealthy();
                    audioBackend = testOut.backendName() + (ok ? " OK" : " UNHEALTHY");
                } catch (Throwable t) {
                    notify("[MusicTest] 1/3 Output GAGAL: " + t.getMessage());
                    return;
                }
                notify("[MusicTest] 1/3 Output: " + audioBackend + " @ 48kHz (" + (System.currentTimeMillis() - t0) + "ms)");

                // 2. Resolver check
                long t1 = System.currentTimeMillis();
                PureJavaYouTubeExtractor.ResolvedAudio resolved = PureJavaYouTubeExtractor.resolve("ncs cartoon on and on");
                if (resolved == null || resolved.streamUrl().isBlank()) {
                    String why = PureJavaYouTubeExtractor.getLastFailureReason();
                    notify("[MusicTest] 2/3 Resolver GAGAL (" + (why.isBlank() ? "semua sumber gagal" : why) + ")");
                    return;
                }
                notify("[MusicTest] 2/3 Resolver OK: '" + resolved.title() + "' (" + (System.currentTimeMillis() - t1) + "ms)");

                // 3. 3-second real audio decode check
                long t2 = System.currentTimeMillis();
                long[] decodedBytes = {0L};
                int[] detectedRate = {0};
                boolean[] done3s = {false};
                try {
                    PureJavaAudioDecoder.streamUrl(
                        resolved.streamUrl(),
                        resolved.userAgent(),
                        () -> done3s[0],
                        (pcm, len, sr) -> {
                            if (detectedRate[0] == 0 && sr > 0) detectedRate[0] = sr;
                            decodedBytes[0] += len;
                            long target3s = (long) Math.max(8000, sr > 0 ? sr : 48000) * 4L * 3L;
                            if (decodedBytes[0] >= target3s) {
                                done3s[0] = true;
                            }
                        }
                    );
                } catch (Exception ex) {
                    if (!done3s[0]) {
                        notify("[MusicTest] 3/3 Decode GAGAL: " + ex.getMessage());
                        return;
                    }
                }
                double secDecoded = decodedBytes[0] / (double) Math.max(1, (detectedRate[0] > 0 ? detectedRate[0] : 48000) * 4);
                notify(String.format(
                    "[MusicTest] 3/3 Decode OK: %.1fs @ %dHz dalam %dms — SEMUA LULUS!",
                    secDecoded, detectedRate[0], System.currentTimeMillis() - t2
                ));
            } finally {
                SELF_TEST_RUNNING.set(false);
            }
        });
    }

    // ------------------------------------------------------------------------------------------
    // External tools (Desktop PC only — skipped automatically on Android / Zalith Launcher)
    // ------------------------------------------------------------------------------------------

    private static Proc run(List<String> cmd, int timeoutSec) throws Exception {
        Process p = new ProcessBuilder(cmd).start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        Thread tOut = pipe(p.getInputStream(), out);
        Thread tErr = pipe(p.getErrorStream(), err);
        boolean done = p.waitFor(timeoutSec, TimeUnit.SECONDS);
        if (!done) p.destroyForcibly();
        tOut.join(1500);
        tErr.join(1500);
        return new Proc(out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8),
            done ? p.exitValue() : -1, !done);
    }

    private static Thread pipe(InputStream in, ByteArrayOutputStream sink) {
        Thread t = new Thread(() -> {
            try (in) {
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) != -1) {
                    synchronized (sink) { sink.write(b, 0, n); }
                }
            } catch (Exception ignored) {}
        }, "PyLive-proc-pipe");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static String ffmpegCommand() {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (cfg.customFfmpegPath != null && !cfg.customFfmpegPath.isBlank()) {
            Path custom = Path.of(cfg.customFfmpegPath.trim());
            if (Files.exists(custom)) return custom.toString();
        }
        String exe = PlatformEnv.isWindows() ? "ffmpeg.exe" : "ffmpeg";
        Path managed = FabricLoader.getInstance().getConfigDir().resolve("pylive/bin").resolve(exe);
        if (Files.exists(managed)) return managed.toString();
        // macOS GUI launchers often omit Homebrew from PATH; check standard Apple Silicon & Intel prefixes
        if (!PlatformEnv.isWindows() && !PlatformEnv.isAndroid()) {
            Path brewArm = Path.of("/opt/homebrew/bin/ffmpeg");
            if (Files.exists(brewArm)) return brewArm.toString();
            Path brewIntel = Path.of("/usr/local/bin/ffmpeg");
            if (Files.exists(brewIntel)) return brewIntel.toString();
        }
        return "ffmpeg";
    }

    private static void drainErrorStream(InputStream es, StringBuilder sink, String threadName) {
        Thread t = new Thread(() -> {
            try (es) {
                byte[] b = new byte[512];
                int n;
                while ((n = es.read(b)) != -1) {
                    if (sink.length() < 4000) sink.append(new String(b, 0, n, StandardCharsets.UTF_8));
                }
            } catch (Exception ignored) {}
        }, threadName);
        t.setDaemon(true);
        t.start();
    }

    private static boolean checkFfmpegAvailable() {
        if (PlatformEnv.isAndroid()) return false;
        String cmd = ffmpegCommand();
        long now = System.currentTimeMillis();
        if (ffmpegOk != null && cmd.equals(ffmpegCheckedCmd)) {
            if (ffmpegOk || (now - ffmpegLastCheckMs < 30_000L)) return ffmpegOk;
        }
        ffmpegCheckedCmd = cmd;
        ffmpegLastCheckMs = now;
        try {
            Process p = new ProcessBuilder(cmd, "-version")
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
            boolean done = p.waitFor(8, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                ffmpegOk = false;
            } else {
                ffmpegOk = p.exitValue() == 0;
            }
        } catch (Exception e) {
            ffmpegOk = false;
        }
        return ffmpegOk;
    }

    public static synchronized Path ensureYtDlp() {
        PyLiveConfig cfg = PyLiveConfig.get();
        if (!cfg.customYtDlpPath.isBlank()) {
            Path custom = Path.of(cfg.customYtDlpPath);
            if (Files.exists(custom)) return custom;
        }
        String exe = PlatformEnv.isWindows() ? "yt-dlp.exe" : "yt-dlp";
        Path bin = FabricLoader.getInstance().getConfigDir().resolve("pylive/bin").resolve(exe);
        if (Files.exists(bin)) {
            if (cfg.autoDownloadYtDlp) selfUpdateOnce(bin);
            return bin;
        }
        if (PlatformEnv.isAndroid() || !cfg.autoDownloadYtDlp) return Path.of(exe);

        try {
            Files.createDirectories(bin.getParent());
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
            String asset;
            if (PlatformEnv.isWindows()) asset = "yt-dlp.exe";
            else if (os.contains("mac")) asset = "yt-dlp_macos";
            else asset = (arch.contains("aarch64") || arch.contains("arm64")) ? "yt-dlp_linux_aarch64" : "yt-dlp_linux";
            String dlUrl = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/" + asset;

            HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS)
                .connectTimeout(Duration.ofSeconds(15)).build();
            HttpResponse<byte[]> res = client.send(
                HttpRequest.newBuilder(URI.create(dlUrl)).timeout(Duration.ofSeconds(120)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()
            );
            if (res.statusCode() == 200 && res.body().length > 1_000_000) {
                Path tmp = bin.resolveSibling(exe + ".part");
                Files.write(tmp, res.body());
                Files.move(tmp, bin, StandardCopyOption.REPLACE_EXISTING);
                bin.toFile().setExecutable(true);
                return bin;
            }
            notify("yt-dlp download failed (HTTP " + res.statusCode() + ")");
        } catch (Exception ex) {
            notify("yt-dlp download failed: " + ex.getMessage());
        }
        return Path.of(exe);
    }

    private static void selfUpdateOnce(Path bin) {
        if (PlatformEnv.isAndroid()) return;
        try {
            long ageMs = System.currentTimeMillis() - Files.getLastModifiedTime(bin).toMillis();
            if (ageMs < TimeUnit.DAYS.toMillis(7) || !SELF_UPDATE_DONE.compareAndSet(false, true)) return;
            Thread t = new Thread(() -> {
                try {
                    run(List.of(bin.toString(), "-U"), 90);
                    Files.setLastModifiedTime(bin, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
                } catch (Exception ignored) {}
            }, "PyLive-YtDlp-Update");
            t.setDaemon(true);
            t.start();
        } catch (Exception ignored) {}
    }
}
