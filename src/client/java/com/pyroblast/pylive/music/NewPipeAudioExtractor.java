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

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.InfoItem;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Request;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.search.SearchInfo;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamType;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 100% Pure-Java YouTube & SoundCloud extractor powered by TeamNewPipe NewPipeExtractor (with built-in Rhino JS solver).
 * Zero external binaries (no yt-dlp, no FFmpeg, no native .so) -> works identically on PC and Android (Pojav / Zalith).
 * Feeds directly into PyLive's existing PureJavaAudioDecoder + OpenAL/JavaSound + Audio DSP pipeline.
 */
public final class NewPipeAudioExtractor {
    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";

    private static final Set<String> RESTRICTED_HEADERS = Set.of(
        "connection", "content-length", "expect", "host", "upgrade"
    );

    private static volatile boolean initialized = false;
    private static volatile String lastError = "";

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(6))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private NewPipeAudioExtractor() {}

    public static String getLastError() {
        return lastError;
    }

    private static synchronized void ensureInit() {
        if (initialized) return;
        NewPipe.init(new JdkDownloader());
        initialized = true;
    }

    private static final class JdkDownloader extends Downloader {
        @Override
        public Response execute(Request request) throws IOException, ReCaptchaException {
            String method = request.httpMethod();
            String url = request.url();
            Map<String, List<String>> headers = request.headers();
            byte[] dataToSend = request.dataToSend();

            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", USER_AGENT);

            if (headers != null) {
                for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                    String name = entry.getKey();
                    if (name == null || RESTRICTED_HEADERS.contains(name.toLowerCase(Locale.ROOT))) continue;
                    List<String> vals = entry.getValue();
                    if (vals == null || vals.isEmpty()) continue;
                    if ("user-agent".equalsIgnoreCase(name)) {
                        rb.setHeader(name, vals.get(0));
                    } else {
                        for (String v : vals) {
                            if (v != null) rb.header(name, v);
                        }
                    }
                }
            }

            HttpRequest.BodyPublisher bodyPub = (dataToSend != null && dataToSend.length > 0)
                ? HttpRequest.BodyPublishers.ofByteArray(dataToSend)
                : HttpRequest.BodyPublishers.noBody();

            if ("POST".equalsIgnoreCase(method)) {
                rb.POST(bodyPub);
            } else if ("HEAD".equalsIgnoreCase(method)) {
                rb.method("HEAD", HttpRequest.BodyPublishers.noBody());
            } else {
                rb.GET();
            }

            try {
                HttpResponse<String> resp = HTTP.send(rb.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int code = resp.statusCode();
                if (code == 429) {
                    throw new ReCaptchaException("reCaptcha Challenge requested", url);
                }
                Map<String, List<String>> respHeaders = new LinkedHashMap<>(resp.headers().map());
                String latestUrl = resp.uri() != null ? resp.uri().toString() : url;
                return new Response(code, "", respHeaders, resp.body(), latestUrl);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted during NewPipe HTTP request", ie);
            }
        }
    }

    /** Searches YouTube via NewPipeExtractor. */
    public static List<YtDlpMusicManager.SearchResult> searchYouTube(String rawQuery, int maxResults) {
        List<YtDlpMusicManager.SearchResult> out = new ArrayList<>();
        if (rawQuery == null || rawQuery.isBlank()) return out;
        String q = stripPrefix(rawQuery);
        try {
            ensureInit();
            SearchInfo info = SearchInfo.getInfo(
                ServiceList.YouTube,
                ServiceList.YouTube.getSearchQHFactory().fromQuery(q)
            );
            for (InfoItem item : info.getRelatedItems()) {
                if (out.size() >= maxResults) break;
                if (!(item instanceof StreamInfoItem si)) continue;
                if (si.getStreamType() == StreamType.LIVE_STREAM || si.getStreamType() == StreamType.AUDIO_LIVE_STREAM) continue;
                String url = si.getUrl();
                String title = si.getName();
                if (url == null || url.isBlank() || title == null || title.isBlank()) continue;
                String author = si.getUploaderName() != null && !si.getUploaderName().isBlank() ? si.getUploaderName() : "YouTube";
                int dur = (int) Math.max(0L, si.getDuration());
                String thumb = pickThumb(si.getThumbnails(), PureJavaYouTubeExtractor.extractVideoId(url));
                out.add(new YtDlpMusicManager.SearchResult(title, author, url, dur, thumb));
            }
        } catch (Throwable t) {
            lastError = "NewPipe YT search: " + safeMsg(t);
        }
        return out;
    }

    /** Resolves a YouTube URL or 11-char videoId into a playable WebM/Opus, Ogg, or MP3 stream URL. */
    public static PureJavaYouTubeExtractor.ResolvedAudio resolveYouTube(String urlOrId) {
        if (urlOrId == null || urlOrId.isBlank()) return null;
        String vidId = PureJavaYouTubeExtractor.extractVideoId(urlOrId);
        String pageUrl = !vidId.isBlank() ? ("https://www.youtube.com/watch?v=" + vidId) : urlOrId.trim();
        try {
            ensureInit();
            StreamInfo info = StreamInfo.getInfo(ServiceList.YouTube, pageUrl);
            boolean isLive = info.getStreamType() == StreamType.LIVE_STREAM
                || info.getStreamType() == StreamType.AUDIO_LIVE_STREAM;
            AudioStream best = pickBestPureJavaAudio(info.getAudioStreams());
            if (best == null || best.getContent() == null || best.getContent().isBlank()) {
                lastError = "NewPipe YT: no Opus/WebM/Ogg/MP3 audio stream";
                return null;
            }
            String mime = best.getFormat() != null ? best.getFormat().getMimeType() : "audio/webm";
            String title = info.getName() != null && !info.getName().isBlank() ? info.getName() : "YouTube Audio";
            String author = info.getUploaderName() != null && !info.getUploaderName().isBlank() ? info.getUploaderName() : "YouTube";
            int dur = (int) Math.max(0L, info.getDuration());
            String thumb = pickThumb(info.getThumbnails(), vidId);
            return new PureJavaYouTubeExtractor.ResolvedAudio(
                vidId.isBlank() ? info.getId() : vidId,
                title, author, best.getContent(), mime, dur, pageUrl, USER_AGENT, thumb, isLive
            );
        } catch (Throwable t) {
            lastError = "NewPipe YT: " + safeMsg(t);
            return null;
        }
    }

    /**
     * Resolves a track via SoundCloud (built into NewPipeExtractor, 100% free of YouTube PO-Token 403!).
     * Verifies title/author token overlap and duration compatibility so it never plays an unrelated track.
     */
    public static PureJavaYouTubeExtractor.ResolvedAudio resolveSoundCloud(String query, int expectedDurationSec) {
        if (query == null || query.isBlank()) return null;
        String cleanQ = stripPrefix(query);
        try {
            ensureInit();
            SearchInfo info = SearchInfo.getInfo(
                ServiceList.SoundCloud,
                ServiceList.SoundCloud.getSearchQHFactory().fromQuery(cleanQ)
            );
            Set<String> queryTokens = tokenizeMeaningful(cleanQ);
            StreamInfoItem bestItem = null;
            double bestScore = 0.0;

            for (InfoItem item : info.getRelatedItems()) {
                if (!(item instanceof StreamInfoItem si)) continue;
                if (si.getUrl() == null || si.getUrl().isBlank()) continue;
                int candDur = (int) Math.max(0L, si.getDuration());
                if (expectedDurationSec > 0 && candDur > 0) {
                    int diff = Math.abs(candDur - expectedDurationSec);
                    double ratio = diff / (double) Math.max(1, expectedDurationSec);
                    if (ratio > 0.40 && diff > 95) continue;
                }
                Set<String> candTokens = tokenizeMeaningful(
                    (si.getName() != null ? si.getName() : "") + " " + (si.getUploaderName() != null ? si.getUploaderName() : "")
                );
                if (queryTokens.isEmpty() || candTokens.isEmpty()) continue;
                int hits = 0;
                for (String qt : queryTokens) {
                    if (candTokens.contains(qt)) hits++;
                }
                double overlap = hits / (double) queryTokens.size();
                if (overlap >= 0.45 && overlap > bestScore) {
                    bestScore = overlap;
                    bestItem = si;
                }
            }

            if (bestItem == null) {
                lastError = "NewPipe SoundCloud: no matching track for '" + cleanQ + "'";
                return null;
            }

            StreamInfo scInfo = StreamInfo.getInfo(ServiceList.SoundCloud, bestItem.getUrl());
            AudioStream best = pickBestPureJavaAudio(scInfo.getAudioStreams());
            if (best == null || best.getContent() == null || best.getContent().isBlank()) {
                lastError = "NewPipe SoundCloud: no progressive MP3/Opus stream";
                return null;
            }
            String mime = best.getFormat() != null ? best.getFormat().getMimeType() : "audio/mpeg";
            String title = scInfo.getName() != null && !scInfo.getName().isBlank() ? scInfo.getName() : bestItem.getName();
            String author = scInfo.getUploaderName() != null && !scInfo.getUploaderName().isBlank() ? scInfo.getUploaderName() : "SoundCloud";
            int dur = (int) Math.max(0L, scInfo.getDuration());
            String thumb = pickThumb(scInfo.getThumbnails(), "");
            return new PureJavaYouTubeExtractor.ResolvedAudio(
                "sc:" + scInfo.getId(), title, author, best.getContent(), mime, dur,
                bestItem.getUrl(), USER_AGENT, thumb, false
            );
        } catch (Throwable t) {
            lastError = "NewPipe SoundCloud: " + safeMsg(t);
            return null;
        }
    }

    /** Full NewPipe resolver: YouTube (with Rhino JS decryption) -> automatic SoundCloud fallback. */
    public static PureJavaYouTubeExtractor.ResolvedAudio resolve(String target) {
        if (target == null || target.isBlank()) return null;
        String clean = stripPrefix(target);

        if (clean.contains("soundcloud.com/")) {
            try {
                ensureInit();
                StreamInfo scInfo = StreamInfo.getInfo(ServiceList.SoundCloud, clean);
                AudioStream best = pickBestPureJavaAudio(scInfo.getAudioStreams());
                if (best != null && best.getContent() != null && !best.getContent().isBlank()) {
                    String mime = best.getFormat() != null ? best.getFormat().getMimeType() : "audio/mpeg";
                    return new PureJavaYouTubeExtractor.ResolvedAudio(
                        "sc:" + scInfo.getId(),
                        scInfo.getName() != null ? scInfo.getName() : "SoundCloud Audio",
                        scInfo.getUploaderName() != null ? scInfo.getUploaderName() : "SoundCloud",
                        best.getContent(), mime, (int) Math.max(0L, scInfo.getDuration()),
                        clean, USER_AGENT, pickThumb(scInfo.getThumbnails(), ""), false
                    );
                }
            } catch (Throwable t) {
                lastError = "NewPipe SoundCloud URL: " + safeMsg(t);
            }
            return null;
        }

        String vidId = PureJavaYouTubeExtractor.extractVideoId(clean);
        if (!vidId.isBlank()) {
            PureJavaYouTubeExtractor.ResolvedAudio yt = resolveYouTube(vidId);
            if (yt != null && !yt.streamUrl().isBlank()) return yt;
            return null;
        }

        List<YtDlpMusicManager.SearchResult> found = searchYouTube(clean, 4);
        for (YtDlpMusicManager.SearchResult sr : found) {
            PureJavaYouTubeExtractor.ResolvedAudio yt = resolveYouTube(sr.videoUrl());
            if (yt != null && !yt.streamUrl().isBlank()) return yt;
        }
        return resolveSoundCloud(clean, 0);
    }

    private static AudioStream pickBestPureJavaAudio(List<AudioStream> streams) {
        if (streams == null || streams.isEmpty()) return null;
        AudioStream best = null;
        int bestScore = -1;
        for (AudioStream s : streams) {
            if (s == null) continue;
            String url = s.getContent();
            if (url == null || url.isBlank() || !url.startsWith("http")) continue;
            // Skip HLS manifests (.m3u8) since PureJavaAudioDecoder streams progressive containers
            if (url.contains(".m3u8") || url.contains("manifest.googlevideo.com")) continue;

            MediaFormat fmt = s.getFormat();
            String mime = (fmt != null && fmt.getMimeType() != null) ? fmt.getMimeType().toLowerCase(Locale.ROOT) : "";
            String suffix = (fmt != null && fmt.getSuffix() != null) ? fmt.getSuffix().toLowerCase(Locale.ROOT) : "";

            int score = 0;
            if (fmt == MediaFormat.WEBMA_OPUS || (mime.contains("webm") && mime.contains("opus"))) {
                score = 10000;
            } else if (fmt == MediaFormat.OPUS || mime.contains("ogg") || suffix.equals("opus") || suffix.equals("ogg")) {
                score = 8000;
            } else if (fmt == MediaFormat.MP3 || mime.contains("mpeg") || mime.contains("mp3") || suffix.equals("mp3")) {
                score = 7000;
            } else if (fmt == MediaFormat.WEBMA || mime.contains("audio/webm")) {
                score = 6000;
            } else {
                continue; // skip m4a/mp4/aac
            }
            score += Math.min(Math.max(0, s.getAverageBitrate()), 320);
            if (score > bestScore) {
                bestScore = score;
                best = s;
            }
        }
        return best;
    }

    private static String pickThumb(List<Image> images, String ytVideoId) {
        // Always prefer guaranteed JPEG thumbnail for YouTube so Windows/Android without ffmpeg can decode natively via ImageIO
        if (ytVideoId != null && !ytVideoId.isBlank()) {
            return "https://i.ytimg.com/vi/" + ytVideoId + "/mqdefault.jpg";
        }
        if (images != null) {
            String fallback = "";
            for (Image img : images) {
                if (img == null || img.getUrl() == null || !img.getUrl().startsWith("http")) continue;
                String u = img.getUrl();
                String low = u.toLowerCase(Locale.ROOT);
                if (!low.contains(".webp") && !low.contains("/vi_webp/")) {
                    return u;
                }
                if (fallback.isEmpty()) fallback = u;
            }
            if (!fallback.isEmpty()) return fallback;
        }
        return "";
    }

    private static String stripPrefix(String q) {
        String s = q == null ? "" : q.trim();
        if (s.startsWith("ytsearch1:")) return s.substring("ytsearch1:".length()).trim();
        if (s.startsWith("ytsearch6:")) return s.substring("ytsearch6:".length()).trim();
        return s;
    }

    private static Set<String> tokenizeMeaningful(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null) return tokens;
        String cleaned = text.toLowerCase(Locale.ROOT)
            .replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ")
            .replaceAll("[^a-z0-9\\s]", " ");
        for (String tok : cleaned.split("\\s+")) {
            if (tok.length() < 2) continue;
            if (tok.equals("official") || tok.equals("video") || tok.equals("audio")
                || tok.equals("lyrics") || tok.equals("lyric") || tok.equals("mv")
                || tok.equals("hd") || tok.equals("4k") || tok.equals("feat")
                || tok.equals("ft") || tok.equals("topic") || tok.equals("vevo")) {
                continue;
            }
            tokens.add(tok);
        }
        return tokens;
    }

    private static String safeMsg(Throwable t) {
        if (t == null) return "unknown";
        String m = t.getMessage();
        return (m == null || m.isBlank()) ? t.getClass().getSimpleName() : m;
    }
}
