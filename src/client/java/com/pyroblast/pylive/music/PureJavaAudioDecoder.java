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

import io.github.jaredmdobson.concentus.OpusDecoder;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * 100% Pure-Java streaming audio decoder — zero FFmpeg / zero external binaries required.
 * Works identically on Windows, Linux, macOS, and Android (PojavLauncher / Zalith Launcher).
 *
 * Supported formats:
 * - WebM / Matroska (.webm) containing Opus audio (parses Matroska Tracks header to lock A_OPUS track & channels)
 * - Ogg Opus (.ogg / .opus) via Concentus Pure-Java OpusDecoder
 * - Ogg Vorbis (.ogg) via LWJGL STBVorbis pushdata streaming (constant low RAM, never buffers 16 MB)
 * - MP3 (.mp3) via JLayer Pure-Java Decoder (strictly verified ID3 or MPEG sync header)
 * - Uncompressed PCM WAV (.wav)
 *
 * Explicitly rejects unsupported containers (MP4/M4A ftyp, HLS #EXTM3U, HTML/JSON error pages) with clear
 * descriptive IOExceptions so the playback manager cleanly advances to the next fallback source instead of playing static.
 */
public final class PureJavaAudioDecoder {
    public interface PcmSink {
        /** Called whenever a chunk of stereo 16-bit signed LE PCM is ready at {@code sampleRate} Hz. */
        void onPcm(byte[] pcm, int len, int sampleRate) throws Exception;
    }

    private static final String DEFAULT_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.ALWAYS)
        .build();

    private PureJavaAudioDecoder() {}

    /**
     * Auto-resuming chunked HTTP range stream for YouTube googlevideo.com URLs.
     * YouTube throttles/cuts single non-ranged HTTP streams; fetching in 1.5 MB range chunks
     * avoids 403/EOF stalls on long tracks while transparently falling back for non-range servers.
     */
    private static final class ChunkedHttpInputStream extends InputStream {
        private static final long CHUNK_SIZE = 3_000_000L;
        private final String url;
        private final String ua;
        private final boolean isGoogleVideo;
        private final BooleanSupplier stopRequested;
        private InputStream current;
        private long pos = 0;
        private long totalLength = -1;
        private boolean eof = false;

        ChunkedHttpInputStream(String url, String ua, BooleanSupplier stopRequested) throws IOException {
            this.url = url;
            this.ua = (ua != null && !ua.isBlank()) ? ua : DEFAULT_UA;
            this.isGoogleVideo = url.contains("googlevideo.com");
            this.stopRequested = stopRequested;
            openNext();
        }

        private void openNext() throws IOException {
            closeCurrent();
            if (stopRequested.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                eof = true;
                return;
            }
            if (totalLength >= 0 && pos >= totalLength) {
                eof = true;
                return;
            }
            IOException lastErr = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                if (stopRequested.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                    eof = true;
                    return;
                }
                try {
                    HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(8))
                        .header("User-Agent", ua)
                        .header("Accept", "*/*")
                        .GET();
                    boolean sentRange = false;
                    if (isGoogleVideo || pos > 0) {
                        long end = pos + CHUNK_SIZE - 1;
                        if (totalLength > 0 && end >= totalLength) end = totalLength - 1;
                        rb.header("Range", "bytes=" + pos + "-" + end);
                        sentRange = true;
                    }
                    HttpResponse<InputStream> resp = HTTP.send(rb.build(), HttpResponse.BodyHandlers.ofInputStream());
                    int code = resp.statusCode();
                    if (code == 403 && sentRange && pos == 0) {
                        try { resp.body().close(); } catch (Exception ignored) {}
                        HttpRequest fallbackReq = HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(8))
                            .header("User-Agent", ua)
                            .header("Accept", "*/*")
                            .GET()
                            .build();
                        resp = HTTP.send(fallbackReq, HttpResponse.BodyHandlers.ofInputStream());
                        code = resp.statusCode();
                    }
                    if (code == 200 || code == 206) {
                        String ctype = resp.headers().firstValue("content-type").orElse("").toLowerCase(Locale.ROOT);
                        if (ctype.contains("text/html") || ctype.contains("application/json") || ctype.contains("mpegurl")) {
                            try { resp.body().close(); } catch (Exception ignored) {}
                            throw new IOException("Unsupported HTTP Content-Type: " + ctype);
                        }
                        if (code == 206) {
                            resp.headers().firstValue("content-range").ifPresent(cr -> {
                                int slash = cr.lastIndexOf('/');
                                if (slash > 0) {
                                    try { totalLength = Long.parseLong(cr.substring(slash + 1).trim()); }
                                    catch (NumberFormatException ignored) {}
                                }
                            });
                        } else if (pos == 0) {
                            resp.headers().firstValue("content-length").ifPresent(cl -> {
                                try { totalLength = Long.parseLong(cl.trim()); } catch (NumberFormatException ignored) {}
                            });
                        }
                        current = new BufferedInputStream(resp.body(), 32768);
                        return;
                    }
                    try { resp.body().close(); } catch (Exception ignored) {}
                    if (code == 416) { eof = true; return; }
                    if (code == 403 || code == 404 || code == 410) {
                        throw new IOException("HTTP " + code);
                    }
                    lastErr = new IOException("HTTP " + code);
                } catch (IOException ex) {
                    lastErr = ex;
                    String m = ex.getMessage() == null ? "" : ex.getMessage();
                    if (m.startsWith("HTTP 403") || m.startsWith("HTTP 404") || m.startsWith("HTTP 410") || m.startsWith("Unsupported")) {
                        throw ex;
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    eof = true;
                    return;
                } catch (Exception ex) {
                    lastErr = new IOException(ex.getMessage(), ex);
                }
                try { Thread.sleep(100L * (attempt + 1)); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    eof = true;
                    return;
                }
            }
            throw lastErr != null ? lastErr : new IOException("Stream open failed");
        }

        private void closeCurrent() {
            if (current != null) {
                try { current.close(); } catch (Exception ignored) {}
                current = null;
            }
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int r = read(one, 0, 1);
            return r <= 0 ? -1 : (one[0] & 0xFF);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            while (!eof) {
                if (stopRequested.getAsBoolean() || Thread.currentThread().isInterrupted()) return -1;
                if (current == null) openNext();
                if (eof || current == null) return -1;
                try {
                    int r = current.read(b, off, len);
                    if (r > 0) {
                        pos += r;
                        return r;
                    }
                    if (!isGoogleVideo && totalLength < 0) {
                        eof = true;
                        return -1;
                    }
                    openNext();
                } catch (IOException ex) {
                    if (stopRequested.getAsBoolean() || Thread.currentThread().isInterrupted()) return -1;
                    openNext();
                }
            }
            return -1;
        }

        @Override
        public void close() throws IOException {
            eof = true;
            closeCurrent();
        }
    }

    /**
     * Streams audio from {@code url}, strictly detects container/codec from magic bytes, and feeds decoded
     * stereo 16-bit LE PCM to {@code sink}. Rejects unsupported formats cleanly instead of falling back to MP3.
     */
    public static void streamUrl(String url, String userAgent, BooleanSupplier stopRequested, PcmSink sink) throws Exception {
        try (InputStream raw = new ChunkedHttpInputStream(url, userAgent, stopRequested);
             PushbackInputStream in = new PushbackInputStream(raw, 64)) {
            byte[] hdr = new byte[32];
            int n = readUpTo(in, hdr, 0, hdr.length);
            if (n < 4) throw new IOException("Empty audio stream (<4 bytes)");
            in.unread(hdr, 0, n);

            // 1. Explicitly reject known unsupported containers / error payloads (never decode as static MP3!)
            if (n >= 8 && hdr[4] == 'f' && hdr[5] == 't' && hdr[6] == 'y' && hdr[7] == 'p') {
                throw new IOException("Unsupported container MP4/M4A (ftyp/AAC) — skipping to next Opus/WebM/MP3 source");
            }
            String asciiPrefix = new String(hdr, 0, Math.min(n, 24), StandardCharsets.ISO_8859_1)
                .trim().toLowerCase(Locale.ROOT);
            if (asciiPrefix.startsWith("#extm3u")) {
                throw new IOException("Unsupported HLS playlist (#EXTM3U) — skipping to next direct audio stream");
            }
            if (asciiPrefix.startsWith("<!doctype") || asciiPrefix.startsWith("<html")
                || asciiPrefix.startsWith("<head") || asciiPrefix.startsWith("<?xml")
                || asciiPrefix.startsWith("{")) {
                throw new IOException("Received HTML/JSON error page instead of audio stream");
            }

            // 2. Dispatch strictly by verified magic bytes
            if (hdr[0] == 0x1A && hdr[1] == 0x45 && (hdr[2] & 0xFF) == 0xDF && (hdr[3] & 0xFF) == 0xA3) {
                decodeWebmOpus(in, stopRequested, sink);
            } else if (hdr[0] == 'O' && hdr[1] == 'g' && hdr[2] == 'g' && hdr[3] == 'S') {
                decodeOgg(in, stopRequested, sink);
            } else if (hdr[0] == 'R' && hdr[1] == 'I' && hdr[2] == 'F' && hdr[3] == 'F') {
                decodeWav(in, stopRequested, sink);
            } else if (isMp3Header(hdr, n)) {
                decodeMp3(in, stopRequested, sink);
            } else {
                String hex = String.format("%02X %02X %02X %02X",
                    hdr[0] & 0xFF, hdr[1] & 0xFF, hdr[2] & 0xFF, hdr[3] & 0xFF);
                throw new IOException("Unsupported/unknown audio format header: " + hex);
            }
        }
    }

    /** Verifies either an ID3v2 tag or a valid MPEG audio frame sync (11 sync bits + valid version & layer). */
    private static boolean isMp3Header(byte[] hdr, int n) {
        if (n >= 3 && hdr[0] == 'I' && hdr[1] == 'D' && hdr[2] == '3') {
            return true;
        }
        // Scan first few bytes for MPEG sync word (0xFFE0 mask, version != 01, layer != 00)
        for (int i = 0; i + 2 < n; i++) {
            int b0 = hdr[i] & 0xFF;
            int b1 = hdr[i + 1] & 0xFF;
            if (b0 == 0xFF && (b1 & 0xE0) == 0xE0) {
                int version = (b1 >> 3) & 0x03;
                int layer = (b1 >> 1) & 0x03;
                if (version != 1 && layer != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------------------------------
    // 1. WebM / Matroska + Opus decoder (parses Tracks header for exact A_OPUS track & channels)
    // ------------------------------------------------------------------------------------------

    private static final class MatroskaAudioTrack {
        int opusTrackNumber = -1;
        int channels = 2;
        String foundAudioCodec = "";
    }

    private static void decodeWebmOpus(InputStream in, BooleanSupplier stopRequested, PcmSink sink) throws Exception {
        MatroskaAudioTrack trackInfo = new MatroskaAudioTrack();
        OpusDecoder decoder = null;
        int channels = 2;
        short[] pcmShorts = new short[5760 * 2]; // up to 120ms @ 48 kHz stereo
        byte[] pcmBytes = new byte[5760 * 4];
        byte[] blockBuf = new byte[65536];

        while (!stopRequested.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
            long id = readEbmlId(in);
            if (id < 0) break;
            long size = readEbmlSize(in);
            if (size < -1) break;

            // Container elements we descend into: Segment, Cluster, BlockGroup
            if (id == 0x18538067L || id == 0x1F43B675L || id == 0xA0L) {
                continue;
            }
            // Parse Tracks (0x1654AE6B) to identify the exact A_OPUS track number and channel count
            if (id == 0x1654AE6BL && size > 0 && size <= 1_048_576L) {
                byte[] tracksPayload = new byte[(int) size];
                if (!readFully(in, tracksPayload, 0, (int) size)) break;
                parseMatroskaTracks(tracksPayload, trackInfo);
                if (trackInfo.opusTrackNumber < 0 && !trackInfo.foundAudioCodec.isEmpty()) {
                    throw new IOException("Unsupported WebM audio codec '" + trackInfo.foundAudioCodec + "' (expected A_OPUS)");
                }
                if (trackInfo.channels == 1 || trackInfo.channels == 2) {
                    channels = trackInfo.channels;
                }
                continue;
            }
            // SimpleBlock (0xA3) or Block (0xA1)
            if ((id == 0xA3L || id == 0xA1L) && size > 4 && size <= 2_000_000L) {
                int s = (int) size;
                if (s > blockBuf.length) blockBuf = new byte[s];
                if (!readFully(in, blockBuf, 0, s)) break;

                int[] trackOut = new int[1];
                int headerLen = parseMatroskaBlockHeader(blockBuf, s, trackOut);
                if (headerLen <= 0 || headerLen >= s) continue;

                // Filter by verified A_OPUS track number when Tracks header was parsed
                if (trackInfo.opusTrackNumber > 0 && trackOut[0] != trackInfo.opusTrackNumber) {
                    continue;
                }

                if (decoder == null) {
                    decoder = new OpusDecoder(48000, channels);
                }

                int flags = blockBuf[headerLen - 1] & 0xFF;
                int lacing = (flags >> 1) & 0x03;
                if (lacing == 0) {
                    decodeOpusFrame(decoder, channels, blockBuf, headerLen, s - headerLen, pcmShorts, pcmBytes, sink);
                } else {
                    decodeLacedOpusFrames(decoder, channels, blockBuf, headerLen, s, lacing, pcmShorts, pcmBytes, sink);
                }
                continue;
            }

            // Skip all other EBML elements (EBML header, Info, SeekHead, Cues, Tags, etc.)
            if (size > 0) {
                if (!skipFully(in, size)) break;
            }
        }
    }

    /** Parses a Matroska Tracks element payload to find the A_OPUS track number and channel count. */
    private static void parseMatroskaTracks(byte[] data, MatroskaAudioTrack out) {
        int pos = 0;
        int end = data.length;
        while (pos < end) {
            long[] idRes = readEbmlIdFromBuf(data, pos, end);
            if (idRes == null) break;
            long id = idRes[0];
            pos = (int) idRes[1];

            long[] szRes = readEbmlSizeFromBuf(data, pos, end);
            if (szRes == null) break;
            long sz = szRes[0];
            pos = (int) szRes[1];
            if (sz < 0 || pos + sz > end) break;

            int elemEnd = pos + (int) sz;
            if (id == 0xAEL) { // TrackEntry
                parseTrackEntry(data, pos, elemEnd, out);
            }
            pos = elemEnd;
        }
    }

    private static void parseTrackEntry(byte[] data, int pos, int end, MatroskaAudioTrack out) {
        int trackNum = -1;
        int trackType = -1;
        String codecId = "";
        int channels = 2;

        while (pos < end) {
            long[] idRes = readEbmlIdFromBuf(data, pos, end);
            if (idRes == null) break;
            long id = idRes[0];
            pos = (int) idRes[1];

            long[] szRes = readEbmlSizeFromBuf(data, pos, end);
            if (szRes == null) break;
            long sz = szRes[0];
            pos = (int) szRes[1];
            if (sz < 0 || pos + sz > end) break;
            int elemEnd = pos + (int) sz;

            if (id == 0xD7L) { // TrackNumber (uint)
                trackNum = (int) readUnsignedIntBE(data, pos, (int) sz);
            } else if (id == 0x83L) { // TrackType (2 = audio)
                trackType = (int) readUnsignedIntBE(data, pos, (int) sz);
            } else if (id == 0x86L) { // CodecID (ASCII string)
                codecId = new String(data, pos, (int) sz, StandardCharsets.US_ASCII).trim();
            } else if (id == 0xE1L) { // Audio settings sub-element
                int ap = pos;
                while (ap < elemEnd) {
                    long[] aid = readEbmlIdFromBuf(data, ap, elemEnd);
                    if (aid == null) break;
                    ap = (int) aid[1];
                    long[] asz = readEbmlSizeFromBuf(data, ap, elemEnd);
                    if (asz == null) break;
                    ap = (int) asz[1];
                    if (asz[0] < 0 || ap + asz[0] > elemEnd) break;
                    if (aid[0] == 0x9FL) { // Channels
                        int ch = (int) readUnsignedIntBE(data, ap, (int) asz[0]);
                        if (ch == 1 || ch == 2) channels = ch;
                    }
                    ap += (int) asz[0];
                }
            }
            pos = elemEnd;
        }

        if (trackType == 2 && trackNum > 0) {
            if (out.foundAudioCodec.isEmpty()) out.foundAudioCodec = codecId;
            if ("A_OPUS".equalsIgnoreCase(codecId)) {
                out.opusTrackNumber = trackNum;
                out.channels = channels;
                out.foundAudioCodec = codecId;
            }
        }
    }

    private static long readUnsignedIntBE(byte[] data, int off, int len) {
        long v = 0;
        for (int i = 0; i < len && i < 8; i++) {
            v = (v << 8) | (data[off + i] & 0xFFL);
        }
        return v;
    }

    private static long[] readEbmlIdFromBuf(byte[] data, int pos, int end) {
        if (pos >= end) return null;
        int first = data[pos++] & 0xFF;
        if (first == 0) return null;
        int len = 1;
        int mask = 0x80;
        while (len <= 4 && (first & mask) == 0) {
            mask >>= 1;
            len++;
        }
        if (len > 4 || pos + len - 1 > end) return null;
        long id = first;
        for (int i = 1; i < len; i++) {
            id = (id << 8) | (data[pos++] & 0xFFL);
        }
        return new long[]{id, pos};
    }

    private static long[] readEbmlSizeFromBuf(byte[] data, int pos, int end) {
        if (pos >= end) return null;
        int first = data[pos++] & 0xFF;
        if (first == 0) return null;
        int len = 1;
        int mask = 0x80;
        while (len <= 8 && (first & mask) == 0) {
            mask >>= 1;
            len++;
        }
        if (len > 8 || pos + len - 1 > end) return null;
        long val = first & (mask - 1);
        for (int i = 1; i < len; i++) {
            val = (val << 8) | (data[pos++] & 0xFFL);
        }
        return new long[]{val, pos};
    }

    private static int parseMatroskaBlockHeader(byte[] block, int len, int[] trackNumOut) {
        int b0 = block[0] & 0xFF;
        if (b0 == 0) return -1;
        int vlen = 1;
        int mask = 0x80;
        while (vlen <= 8 && (b0 & mask) == 0) {
            mask >>= 1;
            vlen++;
        }
        if (vlen + 3 > len) return -1;
        int trackNum = b0 & (mask - 1);
        for (int i = 1; i < vlen; i++) {
            trackNum = (trackNum << 8) | (block[i] & 0xFF);
        }
        trackNumOut[0] = trackNum;
        // Skip 2-byte relative timecode + 1-byte flags
        return vlen + 3;
    }

    private static void decodeLacedOpusFrames(
        OpusDecoder decoder, int channels, byte[] block, int pos, int end, int lacing,
        short[] pcmShorts, byte[] pcmBytes, PcmSink sink
    ) throws Exception {
        if (pos >= end) return;
        int frameCount = (block[pos++] & 0xFF) + 1;
        if (lacing == 2) {
            // Fixed-size lacing
            int rem = end - pos;
            if (rem <= 0 || rem % frameCount != 0) return;
            int fSize = rem / frameCount;
            for (int i = 0; i < frameCount; i++) {
                decodeOpusFrame(decoder, channels, block, pos + i * fSize, fSize, pcmShorts, pcmBytes, sink);
            }
        } else if (lacing == 1) {
            // Xiph lacing
            int[] sizes = new int[frameCount];
            int sum = 0;
            for (int i = 0; i < frameCount - 1; i++) {
                int sz = 0;
                while (pos < end) {
                    int b = block[pos++] & 0xFF;
                    sz += b;
                    if (b != 255) break;
                }
                sizes[i] = sz;
                sum += sz;
            }
            sizes[frameCount - 1] = Math.max(0, (end - pos) - sum);
            for (int sz : sizes) {
                if (pos + sz > end) break;
                decodeOpusFrame(decoder, channels, block, pos, sz, pcmShorts, pcmBytes, sink);
                pos += sz;
            }
        } else if (lacing == 3) {
            // EBML lacing
            int[] sizes = new int[frameCount];
            int sum = 0;
            long firstSize = 0;
            int b0 = block[pos++] & 0xFF;
            int vlen = 1; int mask = 0x80;
            while (vlen <= 8 && (b0 & mask) == 0) { mask >>= 1; vlen++; }
            firstSize = b0 & (mask - 1);
            for (int k = 1; k < vlen && pos < end; k++) firstSize = (firstSize << 8) | (block[pos++] & 0xFF);
            sizes[0] = (int) firstSize;
            sum += sizes[0];
            long prev = firstSize;
            for (int i = 1; i < frameCount - 1 && pos < end; i++) {
                int fb = block[pos++] & 0xFF;
                int vl = 1; int m = 0x80;
                while (vl <= 8 && (fb & m) == 0) { m >>= 1; vl++; }
                long raw = fb & (m - 1);
                for (int k = 1; k < vl && pos < end; k++) raw = (raw << 8) | (block[pos++] & 0xFF);
                long bias = (1L << (7 * vl - 1)) - 1;
                prev += (raw - bias);
                sizes[i] = (int) Math.max(0, prev);
                sum += sizes[i];
            }
            sizes[frameCount - 1] = Math.max(0, (end - pos) - sum);
            for (int sz : sizes) {
                if (pos + sz > end) break;
                decodeOpusFrame(decoder, channels, block, pos, sz, pcmShorts, pcmBytes, sink);
                pos += sz;
            }
        }
    }

    private static void decodeOpusFrame(
        OpusDecoder decoder, int channels, byte[] data, int off, int len,
        short[] pcmShorts, byte[] pcmBytes, PcmSink sink
    ) throws Exception {
        if (len <= 0) return;
        int samplesPerCh;
        try {
            samplesPerCh = decoder.decode(data, off, len, pcmShorts, 0, 5760, false);
        } catch (Exception ignored) {
            return;
        }
        if (samplesPerCh <= 0) return;
        int outIdx = 0;
        if (channels == 1) {
            for (int i = 0; i < samplesPerCh; i++) {
                short s = pcmShorts[i];
                byte lo = (byte) (s & 0xFF);
                byte hi = (byte) ((s >> 8) & 0xFF);
                pcmBytes[outIdx++] = lo; pcmBytes[outIdx++] = hi;
                pcmBytes[outIdx++] = lo; pcmBytes[outIdx++] = hi;
            }
        } else {
            int totalSamples = samplesPerCh * 2;
            for (int i = 0; i < totalSamples; i++) {
                short s = pcmShorts[i];
                pcmBytes[outIdx++] = (byte) (s & 0xFF);
                pcmBytes[outIdx++] = (byte) ((s >> 8) & 0xFF);
            }
        }
        sink.onPcm(pcmBytes, outIdx, 48000);
    }

    private static long readEbmlId(InputStream in) throws IOException {
        int first = in.read();
        if (first < 0) return -1;
        int len = 1;
        int mask = 0x80;
        while (len <= 4 && (first & mask) == 0) {
            mask >>= 1;
            len++;
        }
        if (len > 4) return -1;
        long id = first;
        for (int i = 1; i < len; i++) {
            int b = in.read();
            if (b < 0) return -1;
            id = (id << 8) | b;
        }
        return id;
    }

    private static long readEbmlSize(InputStream in) throws IOException {
        int first = in.read();
        if (first < 0) return -2;
        int len = 1;
        int mask = 0x80;
        while (len <= 8 && (first & mask) == 0) {
            mask >>= 1;
            len++;
        }
        if (len > 8) return -2;
        long val = first & (mask - 1);
        long allOnes = (1L << (7 * len)) - 1;
        for (int i = 1; i < len; i++) {
            int b = in.read();
            if (b < 0) return -2;
            val = (val << 8) | b;
        }
        return (val == allOnes) ? -1 : val; // -1 = unknown/indefinite size
    }

    // ------------------------------------------------------------------------------------------
    // 2. Ogg Opus (Concentus) & Streaming Ogg Vorbis (LWJGL STBVorbis pushdata)
    // ------------------------------------------------------------------------------------------

    private static void decodeOgg(InputStream in, BooleanSupplier stopRequested, PcmSink sink) throws Exception {
        PushbackInputStream pb = new PushbackInputStream(in, 4096);
        byte[] probe = new byte[64];
        int n = readUpTo(pb, probe, 0, probe.length);
        if (n < 28) throw new IOException("Truncated Ogg stream");
        pb.unread(probe, 0, n);

        String s = new String(probe, 0, n, StandardCharsets.ISO_8859_1);
        if (s.contains("OpusHead")) {
            decodeOggOpus(pb, stopRequested, sink);
        } else {
            decodeOggVorbisStreaming(pb, stopRequested, sink);
        }
    }

    private static void decodeOggOpus(InputStream in, BooleanSupplier stopRequested, PcmSink sink) throws Exception {
        OpusDecoder decoder = new OpusDecoder(48000, 2);
        short[] pcmShorts = new short[5760 * 2];
        byte[] pcmBytes = new byte[5760 * 4];
        byte[] hdr = new byte[27];
        byte[] segs = new byte[255];
        byte[] pktBuf = new byte[65536];
        int pktLen = 0;

        while (!stopRequested.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
            if (!readFully(in, hdr, 0, 27)) break;
            if (hdr[0] != 'O' || hdr[1] != 'g' || hdr[2] != 'g' || hdr[3] != 'S') break;
            int numSegs = hdr[26] & 0xFF;
            if (!readFully(in, segs, 0, numSegs)) break;

            for (int i = 0; i < numSegs; i++) {
                int segLen = segs[i] & 0xFF;
                if (pktLen + segLen > pktBuf.length) {
                    pktBuf = Arrays.copyOf(pktBuf, Math.max(pktBuf.length * 2, pktLen + segLen));
                }
                if (segLen > 0 && !readFully(in, pktBuf, pktLen, segLen)) return;
                pktLen += segLen;
                if (segLen < 255) {
                    // Complete Ogg packet
                    boolean isHeader = pktLen >= 8 && (
                        (pktBuf[0] == 'O' && pktBuf[1] == 'p' && pktBuf[2] == 'u' && pktBuf[3] == 's')
                    );
                    if (!isHeader && pktLen > 0) {
                        decodeOpusFrame(decoder, 2, pktBuf, 0, pktLen, pcmShorts, pcmBytes, sink);
                    }
                    pktLen = 0;
                }
            }
        }
    }

    /**
     * True streaming Ogg Vorbis decoder using LWJGL STBVorbis pushdata API.
     * Consumes incoming HTTP chunks incrementally in a bounded direct buffer (~64-256 KB)
     * instead of buffering up to 16 MB in RAM before starting playback.
     */
    private static void decodeOggVorbisStreaming(InputStream in, BooleanSupplier stopRequested, PcmSink sink) throws Exception {
        int capacity = 131_072; // 128 KB initial native push buffer
        ByteBuffer nativeBuf = MemoryUtil.memAlloc(capacity);
        byte[] readChunk = new byte[16_384];
        byte[] pcmOut = new byte[16_384];
        long vorbis = 0L;
        int validBytes = 0;
        boolean eof = false;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer consumed = stack.mallocInt(1);
            IntBuffer error = stack.mallocInt(1);
            IntBuffer channelsOut = stack.mallocInt(1);
            IntBuffer samplesOut = stack.mallocInt(1);
            PointerBuffer outputs = stack.mallocPointer(1);

            // Phase 1: Stream header bytes until stb_vorbis_open_pushdata initializes
            while (vorbis == 0L && !stopRequested.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
                if (validBytes < capacity) {
                    int n = in.read(readChunk, 0, Math.min(readChunk.length, capacity - validBytes));
                    if (n < 0) {
                        eof = true;
                    } else if (n > 0) {
                        nativeBuf.position(validBytes);
                        nativeBuf.put(readChunk, 0, n);
                        validBytes += n;
                    }
                }
                if (validBytes == 0 && eof) {
                    throw new IOException("Empty Ogg Vorbis stream");
                }
                nativeBuf.position(0).limit(validBytes);
                consumed.put(0, 0);
                error.put(0, 0);
                vorbis = STBVorbis.stb_vorbis_open_pushdata(nativeBuf, consumed, error, null);
                if (vorbis != 0L) {
                    int used = consumed.get(0);
                    validBytes = compactNativeBuf(nativeBuf, used, validBytes);
                    break;
                }
                int err = error.get(0);
                if (err == STBVorbis.VORBIS_need_more_data && !eof) {
                    if (validBytes >= capacity) {
                        if (capacity >= 1_048_576) {
                            throw new IOException("Ogg Vorbis header exceeds 1 MB");
                        }
                        capacity *= 2;
                        nativeBuf = MemoryUtil.memRealloc(nativeBuf, capacity);
                    }
                    continue;
                }
                throw new IOException("STBVorbis pushdata open failed (error=" + err + ")");
            }

            if (vorbis == 0L) return;

            STBVorbisInfo info = STBVorbisInfo.malloc(stack);
            STBVorbis.stb_vorbis_get_info(vorbis, info);
            int sampleRate = info.sample_rate() > 0 ? info.sample_rate() : 48000;
            int streamCh = Math.max(1, info.channels());

            // Phase 2: Stream audio frames incrementally
            while (!stopRequested.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
                if (!eof && validBytes < capacity / 2) {
                    int n = in.read(readChunk, 0, Math.min(readChunk.length, capacity - validBytes));
                    if (n < 0) {
                        eof = true;
                    } else if (n > 0) {
                        nativeBuf.position(validBytes);
                        nativeBuf.put(readChunk, 0, n);
                        validBytes += n;
                    }
                }
                if (validBytes == 0) {
                    if (eof) break;
                    continue;
                }

                nativeBuf.position(0).limit(validBytes);
                channelsOut.put(0, 0);
                samplesOut.put(0, 0);
                int bytesUsed = STBVorbis.stb_vorbis_decode_frame_pushdata(
                    vorbis, nativeBuf, channelsOut, outputs, samplesOut
                );

                if (bytesUsed == 0) {
                    if (eof) break;
                    if (validBytes >= capacity) {
                        if (capacity >= 1_048_576) break;
                        capacity *= 2;
                        nativeBuf = MemoryUtil.memRealloc(nativeBuf, capacity);
                    }
                    int n = in.read(readChunk, 0, Math.min(readChunk.length, capacity - validBytes));
                    if (n < 0) {
                        eof = true;
                    } else if (n > 0) {
                        nativeBuf.position(validBytes);
                        nativeBuf.put(readChunk, 0, n);
                        validBytes += n;
                    }
                    continue;
                }

                validBytes = compactNativeBuf(nativeBuf, bytesUsed, validBytes);

                int nSamples = samplesOut.get(0);
                int ch = channelsOut.get(0) > 0 ? channelsOut.get(0) : streamCh;
                if (nSamples > 0) {
                    PointerBuffer chPtrs = outputs.getPointerBuffer(0, ch);
                    FloatBuffer left = chPtrs.getFloatBuffer(0, nSamples);
                    FloatBuffer right = (ch >= 2) ? chPtrs.getFloatBuffer(1, nSamples) : left;

                    int neededBytes = nSamples * 4;
                    if (pcmOut.length < neededBytes) pcmOut = new byte[neededBytes];
                    int outIdx = 0;
                    for (int i = 0; i < nSamples; i++) {
                        int sL = Math.clamp(Math.round(left.get(i) * 32767f), Short.MIN_VALUE, Short.MAX_VALUE);
                        int sR = Math.clamp(Math.round(right.get(i) * 32767f), Short.MIN_VALUE, Short.MAX_VALUE);
                        pcmOut[outIdx++] = (byte) (sL & 0xFF);
                        pcmOut[outIdx++] = (byte) ((sL >> 8) & 0xFF);
                        pcmOut[outIdx++] = (byte) (sR & 0xFF);
                        pcmOut[outIdx++] = (byte) ((sR >> 8) & 0xFF);
                    }
                    sink.onPcm(pcmOut, outIdx, sampleRate);
                }
            }
        } finally {
            if (vorbis != 0L) {
                try { STBVorbis.stb_vorbis_close(vorbis); } catch (Throwable ignored) {}
            }
            MemoryUtil.memFree(nativeBuf);
        }
    }

    private static int compactNativeBuf(ByteBuffer buf, int consumed, int validBytes) {
        if (consumed <= 0) return validBytes;
        int rem = validBytes - consumed;
        if (rem <= 0) return 0;
        long baseAddr = MemoryUtil.memAddress(buf);
        MemoryUtil.memCopy(baseAddr + consumed, baseAddr, rem);
        return rem;
    }

    // ------------------------------------------------------------------------------------------
    // 3. MP3 decoder via JLayer (100% Pure Java)
    // ------------------------------------------------------------------------------------------

    private static void decodeMp3(InputStream in, BooleanSupplier stopRequested, PcmSink sink) throws Exception {
        Bitstream bs = new Bitstream(in);
        Decoder decoder = new Decoder();
        byte[] pcmBytes = new byte[16384];
        try {
            while (!stopRequested.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
                Header frame = bs.readFrame();
                if (frame == null) break;
                try {
                    SampleBuffer out = (SampleBuffer) decoder.decodeFrame(frame, bs);
                    if (out != null && out.getBufferLength() > 0) {
                        short[] samples = out.getBuffer();
                        int count = out.getBufferLength();
                        int sr = out.getSampleFrequency();
                        int ch = out.getChannelCount();
                        int needed = (ch == 1) ? count * 4 : count * 2;
                        if (pcmBytes.length < needed) pcmBytes = new byte[needed];
                        int idx = 0;
                        if (ch == 1) {
                            for (int i = 0; i < count; i++) {
                                short s = samples[i];
                                byte lo = (byte) (s & 0xFF);
                                byte hi = (byte) ((s >> 8) & 0xFF);
                                pcmBytes[idx++] = lo; pcmBytes[idx++] = hi;
                                pcmBytes[idx++] = lo; pcmBytes[idx++] = hi;
                            }
                        } else {
                            for (int i = 0; i < count; i++) {
                                short s = samples[i];
                                pcmBytes[idx++] = (byte) (s & 0xFF);
                                pcmBytes[idx++] = (byte) ((s >> 8) & 0xFF);
                            }
                        }
                        sink.onPcm(pcmBytes, idx, sr > 0 ? sr : 44100);
                    }
                } finally {
                    bs.closeFrame();
                }
            }
        } finally {
            try { bs.close(); } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------------------------------------
    // 4. Uncompressed WAV decoder
    // ------------------------------------------------------------------------------------------

    private static void decodeWav(InputStream in, BooleanSupplier stopRequested, PcmSink sink) throws Exception {
        byte[] riff = new byte[12];
        if (!readFully(in, riff, 0, 12)) throw new EOFException();
        int sampleRate = 48000;
        int channels = 2;
        byte[] chdr = new byte[8];
        while (readFully(in, chdr, 0, 8)) {
            String tag = new String(chdr, 0, 4, StandardCharsets.US_ASCII);
            int sz = (chdr[4] & 0xFF) | ((chdr[5] & 0xFF) << 8) | ((chdr[6] & 0xFF) << 16) | ((chdr[7] & 0xFF) << 24);
            if ("fmt ".equals(tag) && sz >= 16) {
                byte[] fmt = new byte[sz];
                if (!readFully(in, fmt, 0, sz)) return;
                channels = (fmt[2] & 0xFF) | ((fmt[3] & 0xFF) << 8);
                sampleRate = (fmt[4] & 0xFF) | ((fmt[5] & 0xFF) << 8) | ((fmt[6] & 0xFF) << 16) | ((fmt[7] & 0xFF) << 24);
            } else if ("data".equals(tag)) {
                byte[] buf = new byte[8192];
                byte[] stereo = new byte[16384];
                int n;
                while (!stopRequested.getAsBoolean() && !Thread.currentThread().isInterrupted() && (n = in.read(buf)) > 0) {
                    if (channels == 1) {
                        int idx = 0;
                        for (int i = 0; i + 1 < n; i += 2) {
                            stereo[idx++] = buf[i]; stereo[idx++] = buf[i + 1];
                            stereo[idx++] = buf[i]; stereo[idx++] = buf[i + 1];
                        }
                        sink.onPcm(stereo, idx, sampleRate);
                    } else {
                        sink.onPcm(buf, n & ~3, sampleRate);
                    }
                }
                return;
            } else {
                if (sz > 0 && !skipFully(in, sz)) return;
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // Low-level IO helpers
    // ------------------------------------------------------------------------------------------

    private static int readUpTo(InputStream in, byte[] buf, int off, int len) throws IOException {
        int total = 0;
        while (total < len) {
            int r = in.read(buf, off + total, len - total);
            if (r < 0) break;
            total += r;
        }
        return total;
    }

    private static boolean readFully(InputStream in, byte[] buf, int off, int len) throws IOException {
        int total = 0;
        while (total < len) {
            int r = in.read(buf, off + total, len - total);
            if (r < 0) return false;
            total += r;
        }
        return true;
    }

    private static boolean skipFully(InputStream in, long n) throws IOException {
        long rem = n;
        byte[] tmp = new byte[4096];
        while (rem > 0) {
            int r = in.read(tmp, 0, (int) Math.min(tmp.length, rem));
            if (r < 0) return false;
            rem -= r;
        }
        return true;
    }
}
