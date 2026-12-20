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

import com.pyroblast.pylive.music.YtDlpMusicManager;
import com.pyroblast.pylive.stream.TikTokProfileFetcher;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL33;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure LWJGL OpenGL rounded/circular dynamic image renderer for MC 26.2 + Iris Shaders.
 * - Automatically decodes WebP/AVIF via ffmpeg fallback when ImageIO returns null (fixes TikTok PP & YT cover art!)
 * - Explicitly binds the resolved mainRenderTarget FBO before drawing so cover art & avatars always appear!
 */
public final class DynamicGlImageRenderer {
    private static final class HttpHolder {
        static final HttpClient CLIENT = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(6))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();
    }

    private record DecodedRgba(int w, int h, byte[] rgba, boolean nearest) {
        DecodedRgba(int w, int h, byte[] rgba) { this(w, h, rgba, false); }
    }
    private record PendingDraw(String key, int externalTexId, float x, float y, float w, float h, float radius, float alpha, boolean circle, int ringRgb, float rotationRad) {
        PendingDraw(String key, float x, float y, float w, float h, float radius, float alpha, boolean circle, int ringRgb, float rotationRad) { this(key, 0, x, y, w, h, radius, alpha, circle, ringRgb, rotationRad); }
    }

    private static final Map<String, DecodedRgba> READY_PIXELS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> GL_TEXTURES = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final List<PendingDraw> QUEUE = new ArrayList<>();

    private static long lastCreatorAvatarVer = -1L;
    private static long lastCreatorRefreshMs = 0L;
    private static int program = 0;
    private static int vao = 0;
    private static int vbo = 0;
    private static int uScreenSize, uBounds, uRadius, uAlpha, uTex, uCircle, uRingColor, uRotation;
    private static boolean glFailed = false;
    private static final Map<String, Long> FAILED_RETRY_AT = new ConcurrentHashMap<>();
    private static final long FAIL_COOLDOWN_MS = 15_000L;

    private static boolean isFailedCoolingDown(String key) {
        Long until = FAILED_RETRY_AT.get(key);
        return until != null && System.currentTimeMillis() < until;
    }

    private static void markFailed(String key) {
        FAILED_RETRY_AT.put(key, System.currentTimeMillis() + FAIL_COOLDOWN_MS);
    }

    private static final Pattern YT_WEBP_PAT = Pattern.compile("https?://[^/]*ytimg\\.com/vi_webp/([A-Za-z0-9_-]{11})/[^?]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern YT_VI_PAT = Pattern.compile("https?://[^/]*ytimg\\.com/vi(?:_webp)?/([A-Za-z0-9_-]{11})/", Pattern.CASE_INSENSITIVE);

    /**
     * Rewrites YouTube / Google WebP URLs to guaranteed JPEG/PNG URLs so Windows & Android
     * devices without ffmpeg can decode thumbnails and avatars natively.
     */
    private static String normalizeImageUrl(String url) {
        if (url == null || url.isBlank()) return "";
        String u = url.trim();
        Matcher webpMat = YT_WEBP_PAT.matcher(u);
        if (webpMat.find()) {
            return "https://i.ytimg.com/vi/" + webpMat.group(1) + "/mqdefault.jpg";
        }
        String low = u.toLowerCase(Locale.ROOT);
        if (low.contains("yt3.ggpht.com") || low.contains("googleusercontent.com")) {
            u = u.replaceAll("-rw(?=[=?&/]|$)", "");
        }
        return u;
    }

    private static String extractYtImgVideoId(String url) {
        if (url == null) return "";
        Matcher m = YT_VI_PAT.matcher(url);
        return m.find() ? m.group(1) : "";
    }

    private static byte[] downloadImageBytes(String url) throws Exception {
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36")
                .header("Accept", "image/jpeg,image/png,*/*;q=0.8");
            if (url.contains("tiktok")) {
                rb.header("Referer", "https://www.tiktok.com/");
            }
            HttpResponse<byte[]> resp = HttpHolder.CLIENT.send(rb.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300 && resp.body() != null && resp.body().length > 64) {
                return resp.body();
            }
        } catch (Exception firstEx) {
            // Fall through to explicit IPv4 fallback (fixes Linux/ISP IPv6 ConnectException on tiktokcdn.com)
            byte[] v4 = downloadIpv4(url);
            if (v4 != null && v4.length > 64) return v4;
            throw firstEx;
        }
        byte[] v4 = downloadIpv4(url);
        if (v4 != null && v4.length > 64) return v4;
        return null;
    }

    private static byte[] downloadIpv4(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL u = URI.create(urlStr).toURL();
            conn = (HttpURLConnection) u.openConnection();
            if (conn instanceof HttpsURLConnection https) {
                final SSLSocketFactory base = HttpsURLConnection.getDefaultSSLSocketFactory();
                https.setSSLSocketFactory(new SSLSocketFactory() {
                    private Socket connectV4(String host, int port) throws java.io.IOException {
                        InetAddress target = null;
                        for (InetAddress addr : InetAddress.getAllByName(host)) {
                            if (addr instanceof Inet4Address) { target = addr; break; }
                        }
                        if (target == null) target = InetAddress.getByName(host);
                        Socket raw = new Socket();
                        raw.connect(new InetSocketAddress(target, port), 6000);
                        return base.createSocket(raw, host, port, true);
                    }
                    @Override public String[] getDefaultCipherSuites() { return base.getDefaultCipherSuites(); }
                    @Override public String[] getSupportedCipherSuites() { return base.getSupportedCipherSuites(); }
                    @Override public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws java.io.IOException { return base.createSocket(s, host, port, autoClose); }
                    @Override public Socket createSocket(String host, int port) throws java.io.IOException { return connectV4(host, port); }
                    @Override public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws java.io.IOException { return connectV4(host, port); }
                    @Override public Socket createSocket(InetAddress host, int port) throws java.io.IOException { return base.createSocket(host, port); }
                    @Override public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws java.io.IOException { return base.createSocket(address, port, localAddress, localPort); }
                });
            }
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36");
            conn.setRequestProperty("Accept", "image/jpeg,image/png,*/*;q=0.8");
            if (urlStr.contains("tiktok")) conn.setRequestProperty("Referer", "https://www.tiktok.com/");
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                try (InputStream is = conn.getInputStream()) {
                    return is.readAllBytes();
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static final String VERT_SRC = """
        #version 330 core
        layout(location = 0) in vec2 aPos;
        out vec2 vUv;
        uniform vec2 uScreenSize;
        uniform vec4 uBounds;
        void main() {
            vec2 px = uBounds.xy + aPos * uBounds.zw;
            vec2 ndc = vec2((px.x / uScreenSize.x) * 2.0 - 1.0, 1.0 - (px.y / uScreenSize.y) * 2.0);
            gl_Position = vec4(ndc, 0.0, 1.0);
            vUv = aPos;
        }
        """;

    private static final String FRAG_SRC = """
        #version 330 core
        in vec2 vUv;
        out vec4 fragColor;
        uniform sampler2D uTex;
        uniform vec4 uBounds;
        uniform float uRadius;
        uniform float uAlpha;
        uniform int uCircle;
        uniform vec4 uRingColor;
        uniform float uRotation;

        float sdRoundedBox(vec2 p, vec2 b, float r) {
            vec2 q = abs(p) - b + vec2(r);
            return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
        }

        void main() {
            vec2 size = uBounds.zw;
            vec2 p = (vUv - 0.5) * size;
            float dist;
            if (uCircle == 1) {
                dist = length(p) - (min(size.x, size.y) * 0.5);
            } else {
                dist = sdRoundedBox(p, size * 0.5, min(uRadius, min(size.x, size.y) * 0.5));
            }
            float mask = 1.0 - smoothstep(-1.0, 1.0, dist);
            if (mask <= 0.005) discard;

            vec2 cc = vUv - vec2(0.5);
            if (abs(uRotation) > 0.0001) {
                float sr = sin(uRotation);
                float cr = cos(uRotation);
                cc = vec2(cc.x * cr - cc.y * sr, cc.x * sr + cc.y * cr);
            }
            // Automatic aspect-fill center-crop (object-fit: cover) so 16:9 / 4:3 thumbnails never squash in 1:1 square or circle
            vec2 texSz = vec2(textureSize(uTex, 0));
            float texAspect = texSz.x / max(1.0, texSz.y);
            float boxAspect = size.x / max(1.0, size.y);
            if (texAspect > boxAspect + 0.01) {
                cc.x *= (boxAspect / texAspect);
            } else if (boxAspect > texAspect + 0.01) {
                cc.y *= (texAspect / boxAspect);
            }
            vec2 sampleUv = cc + vec2(0.5);
            vec4 tex = texture(uTex, sampleUv);
            vec4 col = vec4(tex.rgb, tex.a * mask * uAlpha);

            if (uRingColor.a > 0.01) {
                float ring = smoothstep(-3.4, -1.6, dist) * (1.0 - smoothstep(-0.6, 0.8, dist));
                col.rgb = mix(col.rgb, uRingColor.rgb, ring * uRingColor.a);
                col.a = max(col.a, ring * uRingColor.a * uAlpha);
            }
            fragColor = col;
        }
        """;

    private DynamicGlImageRenderer() {}

    public static boolean queueUrlImage(String url, int guiX, int guiY, int guiW, int guiH, int radius, float alpha, boolean circle, int ringRgb) {
        return queueUrlImage(url, guiX, guiY, guiW, guiH, radius, alpha, circle, ringRgb, 0f);
    }

    public static boolean queueUrlImage(String url, int guiX, int guiY, int guiW, int guiH, int radius, float alpha, boolean circle, int ringRgb, float rotationRad) {
        return queueUrlImage(url, (float) guiX, (float) guiY, (float) guiW, (float) guiH, (float) radius, alpha, circle, ringRgb, rotationRad);
    }

    public static boolean queueUrlImage(String url, float guiX, float guiY, float guiW, float guiH, float radius, float alpha, boolean circle, int ringRgb, float rotationRad) {
        if (glFailed || url == null || url.isBlank()) return false;
        ensureUrlLoaded(url);
        if (GL_TEXTURES.containsKey(url) || READY_PIXELS.containsKey(url)) {
            QUEUE.add(new PendingDraw(url, guiX, guiY, guiW, guiH, radius, alpha, circle, ringRgb, rotationRad));
            return true;
        }
        return false;
    }


    public static boolean queueUrlImageNearest(String url, int guiX, int guiY, int guiW, int guiH, int radius, float alpha, boolean circle, int ringRgb) {
        if (glFailed || url == null || url.isBlank()) return false;
        String key = "nearest:" + url;
        ensureUrlLoadedWithKey(key, url, true);
        if (GL_TEXTURES.containsKey(key) || READY_PIXELS.containsKey(key)) {
            QUEUE.add(new PendingDraw(key, 0, guiX, guiY, guiW, guiH, radius, alpha, circle, ringRgb, 0f));
            return true;
        }
        return false;
    }

    public static boolean queueClasspathPng(String resourcePath, int guiX, int guiY, int guiW, int guiH, int radius, float alpha, boolean nearest) {
        return queueClasspathPng(resourcePath, (float) guiX, (float) guiY, (float) guiW, (float) guiH, (float) radius, alpha, nearest);
    }

    public static boolean queuePackPng(String cacheKey, Supplier<byte[]> pngBytesSupplier, int guiX, int guiY, int guiW, int guiH, int radius, float alpha, boolean nearest) {
        return queuePackPng(cacheKey, pngBytesSupplier, (float) guiX, (float) guiY, (float) guiW, (float) guiH, (float) radius, alpha, nearest);
    }

    public static boolean queuePackPng(String cacheKey, Supplier<byte[]> pngBytesSupplier, float guiX, float guiY, float guiW, float guiH, float radius, float alpha, boolean nearest) {
        if (glFailed || cacheKey == null || cacheKey.isBlank() || pngBytesSupplier == null) return false;
        ensurePackLoaded(cacheKey, pngBytesSupplier, nearest);
        if (GL_TEXTURES.containsKey(cacheKey) || READY_PIXELS.containsKey(cacheKey)) {
            QUEUE.add(new PendingDraw(cacheKey, 0, guiX, guiY, guiW, guiH, radius, alpha, false, 0, 0f));
            return true;
        }
        return false;
    }

    public static boolean queueClasspathPng(String resourcePath, float guiX, float guiY, float guiW, float guiH, float radius, float alpha, boolean nearest) {
        if (glFailed || resourcePath == null || resourcePath.isBlank()) return false;
        String key = "res:" + resourcePath;
        ensureClasspathLoaded(key, resourcePath, nearest);
        if (GL_TEXTURES.containsKey(key) || READY_PIXELS.containsKey(key)) {
            QUEUE.add(new PendingDraw(key, 0, guiX, guiY, guiW, guiH, radius, alpha, false, 0, 0f));
            return true;
        }
        return false;
    }

    public static void queueRawRgba(String key, int w, int h, byte[] rgba, int guiX, int guiY, int guiW, int guiH, int radius, float alpha, boolean nearest, int ringRgb) {
        if (glFailed || key == null || rgba == null || w <= 0 || h <= 0) return;
        if (!GL_TEXTURES.containsKey(key) && !READY_PIXELS.containsKey(key)) {
            READY_PIXELS.put(key, new DecodedRgba(w, h, rgba, nearest));
        }
        QUEUE.add(new PendingDraw(key, 0, guiX, guiY, guiW, guiH, radius, alpha, false, ringRgb, 0f));
    }

    public static void queueExternalTexture(int glTexId, int guiX, int guiY, int guiW, int guiH, int radius, float alpha) {
        if (glFailed || glTexId <= 0 || alpha <= 0.01f) return;
        QUEUE.add(new PendingDraw("", glTexId, guiX, guiY, guiW, guiH, radius, alpha, false, 0, 0f));
    }

    private static void ensureUrlLoadedWithKey(String key, String url, boolean nearest) {
        if (GL_TEXTURES.containsKey(key) || READY_PIXELS.containsKey(key) || isFailedCoolingDown(key)) return;
        if (!IN_FLIGHT.add(key)) return;
        CompletableFuture.runAsync(() -> {
            try {
                String fetchUrl = normalizeImageUrl(url);
                HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(fetchUrl))
                    .timeout(Duration.ofSeconds(12))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/134.0.0.0 Safari/537.36")
                    .header("Accept", "image/jpeg,image/png,*/*;q=0.8");
                if (url.contains("tiktok")) {
                    rb.header("Referer", "https://www.tiktok.com/");
                }
                HttpRequest req = rb.GET().build();
                HttpResponse<byte[]> resp = HttpHolder.CLIENT.send(req, HttpResponse.BodyHandlers.ofByteArray());
                if (resp.statusCode() >= 200 && resp.statusCode() < 300 && resp.body() != null && resp.body().length > 64) {
                    BufferedImage img = ImageIO.read(new ByteArrayInputStream(resp.body()));
                    if (img != null && img.getWidth() > 0 && img.getHeight() > 0) {
                        int iw = img.getWidth(), ih = img.getHeight();
                        int[] argb = new int[iw * ih];
                        img.getRGB(0, 0, iw, ih, argb, 0, iw);
                        byte[] rgba = new byte[iw * ih * 4];
                        for (int i = 0; i < argb.length; i++) {
                            int p = argb[i];
                            rgba[i * 4] = (byte) ((p >> 16) & 0xFF);
                            rgba[i * 4 + 1] = (byte) ((p >> 8) & 0xFF);
                            rgba[i * 4 + 2] = (byte) (p & 0xFF);
                            rgba[i * 4 + 3] = (byte) ((p >> 24) & 0xFF);
                        }
                        READY_PIXELS.put(key, new DecodedRgba(iw, ih, rgba, nearest));
                        return;
                    }
                }
                markFailed(key);
            } catch (Exception e) {
                markFailed(key);
            } finally {
                IN_FLIGHT.remove(key);
            }
        });
    }

    private static void ensurePackLoaded(String key, Supplier<byte[]> pngBytesSupplier, boolean nearest) {
        if (GL_TEXTURES.containsKey(key) || READY_PIXELS.containsKey(key) || isFailedCoolingDown(key)) return;
        if (!IN_FLIGHT.add(key)) return;
        CompletableFuture.runAsync(() -> {
            try {
                byte[] raw = pngBytesSupplier.get();
                if (raw == null || raw.length == 0) {
                    markFailed(key);
                    return;
                }
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(raw));
                if (img != null && img.getWidth() > 0 && img.getHeight() > 0) {
                    int w = img.getWidth();
                    int h = img.getHeight();
                    int[] argb = new int[w * h];
                    img.getRGB(0, 0, w, h, argb, 0, w);
                    byte[] rgba = new byte[w * h * 4];
                    for (int i = 0; i < argb.length; i++) {
                        int p = argb[i];
                        rgba[i * 4] = (byte) ((p >> 16) & 0xFF);
                        rgba[i * 4 + 1] = (byte) ((p >> 8) & 0xFF);
                        rgba[i * 4 + 2] = (byte) (p & 0xFF);
                        rgba[i * 4 + 3] = (byte) ((p >> 24) & 0xFF);
                    }
                    READY_PIXELS.put(key, new DecodedRgba(w, h, rgba, nearest));
                    return;
                }
                markFailed(key);
            } catch (Exception e) {
                markFailed(key);
            } finally {
                IN_FLIGHT.remove(key);
            }
        });
    }

    private static void ensureClasspathLoaded(String key, String resourcePath, boolean nearest) {
        if (GL_TEXTURES.containsKey(key) || READY_PIXELS.containsKey(key) || isFailedCoolingDown(key)) return;
        if (!IN_FLIGHT.add(key)) return;
        CompletableFuture.runAsync(() -> {
            try (InputStream is = DynamicGlImageRenderer.class.getResourceAsStream(resourcePath)) {
                if (is == null) {
                    markFailed(key);
                    return;
                }
                byte[] raw = is.readAllBytes();
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(raw));
                if (img != null && img.getWidth() > 0 && img.getHeight() > 0) {
                    int w = img.getWidth();
                    int h = img.getHeight();
                    int[] argb = new int[w * h];
                    img.getRGB(0, 0, w, h, argb, 0, w);
                    byte[] rgba = new byte[w * h * 4];
                    for (int i = 0; i < argb.length; i++) {
                        int p = argb[i];
                        rgba[i * 4] = (byte) ((p >> 16) & 0xFF);
                        rgba[i * 4 + 1] = (byte) ((p >> 8) & 0xFF);
                        rgba[i * 4 + 2] = (byte) (p & 0xFF);
                        rgba[i * 4 + 3] = (byte) ((p >> 24) & 0xFF);
                    }
                    READY_PIXELS.put(key, new DecodedRgba(w, h, rgba, nearest));
                    return;
                }
                markFailed(key);
            } catch (Exception e) {
                markFailed(key);
            } finally {
                IN_FLIGHT.remove(key);
            }
        });
    }

    public static boolean queueCreatorAvatar(int guiX, int guiY, int size, float alpha, int ringRgb) {
        if (glFailed) return false;
        String key = "__creator_avatar__";
        long ver = TikTokProfileFetcher.getAvatarVersion();
        byte[] bytes = TikTokProfileFetcher.getCachedAvatarBytes();
        if ((bytes == null || bytes.length <= 64) && System.currentTimeMillis() - lastCreatorRefreshMs > 15_000L) {
            lastCreatorRefreshMs = System.currentTimeMillis();
            TikTokProfileFetcher.refreshAsync(false);
        }
        if (ver != lastCreatorAvatarVer && bytes != null && bytes.length > 64) {
            lastCreatorAvatarVer = ver;
            final byte[] raw = bytes;
            CompletableFuture.runAsync(() -> {
                DecodedRgba dec = decodeImageBytes(raw);
                if (dec != null) {
                    READY_PIXELS.put(key, dec);
                }
            });
        }
        if (GL_TEXTURES.containsKey(key) || READY_PIXELS.containsKey(key)) {
            QUEUE.add(new PendingDraw(key, guiX, guiY, size, size, size / 2f, alpha, true, ringRgb, 0f));
            return true;
        }
        return false;
    }

    private static void ensureUrlLoaded(String url) {
        if (GL_TEXTURES.containsKey(url) || READY_PIXELS.containsKey(url) || isFailedCoolingDown(url)) return;
        if (GL_TEXTURES.size() > 48) evictTextures();
        if (!IN_FLIGHT.add(url)) return;
        CompletableFuture.runAsync(() -> {
            try {
                String primaryUrl = normalizeImageUrl(url);
                DecodedRgba dec = fetchAndDecode(primaryUrl);
                if (dec == null) {
                    String ytId = extractYtImgVideoId(url);
                    if (!ytId.isEmpty()) {
                        String mq = "https://i.ytimg.com/vi/" + ytId + "/mqdefault.jpg";
                        if (!mq.equals(primaryUrl)) dec = fetchAndDecode(mq);
                        if (dec == null) {
                            dec = fetchAndDecode("https://i.ytimg.com/vi/" + ytId + "/hqdefault.jpg");
                        }
                    }
                }
                if (dec != null) {
                    READY_PIXELS.put(url, dec);
                } else {
                    markFailed(url);
                    System.err.println("[PyLive] cannot load/decode image: " + url);
                }
            } catch (Exception ex) {
                markFailed(url);
                System.err.println("[PyLive] image download failed: " + url + " -> " + ex);
            } finally {
                IN_FLIGHT.remove(url);
            }
        });
    }

    /** Frees old GL textures (render thread only) so the 48-texture cap can never block new cover art. */
    private static void evictTextures() {
        Set<String> inUse = new java.util.HashSet<>();
        for (PendingDraw d : QUEUE) inUse.add(d.key());
        int removed = 0;
        for (var it = GL_TEXTURES.entrySet().iterator(); it.hasNext() && removed < 16; ) {
            var e = it.next();
            if (inUse.contains(e.getKey()) || "__creator_avatar__".equals(e.getKey())) continue;
            try { GL11.glDeleteTextures(e.getValue()); } catch (Throwable ignored) {}
            it.remove();
            removed++;
        }
    }

    private static DecodedRgba fetchAndDecode(String fetchUrl) {
        if (fetchUrl == null || fetchUrl.isBlank()) return null;
        try {
            byte[] raw = downloadImageBytes(fetchUrl);
            if (raw != null && raw.length > 64) {
                return decodeImageBytes(raw);
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** Decodes JPG/PNG via ImageIO, falls back to LWJGL STBImage (zero ffmpeg!), then ffmpeg for WebP/AVIF. */
    private static DecodedRgba decodeImageBytes(byte[] raw) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(raw));
            if (img == null) {
                DecodedRgba stbDec = decodeViaStbImage(raw);
                if (stbDec != null) return stbDec;
                byte[] png = convertToPngViaFfmpeg(raw);
                if (png != null && png.length > 64) {
                    img = ImageIO.read(new ByteArrayInputStream(png));
                }
            }
            if (img == null) return null;

            int side = Math.min(img.getWidth(), img.getHeight());
            if (side <= 0) return null;
            img = img.getSubimage((img.getWidth() - side) / 2, (img.getHeight() - side) / 2, side, side);
            int w = 256;
            int h = 256;
            // Center-crop to square for crisp circular / rounded rendering
            BufferedImage scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            var g2 = scaled.createGraphics();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(img, 0, 0, w, h, null);
            g2.dispose();

            int[] argb = new int[w * h];
            scaled.getRGB(0, 0, w, h, argb, 0, w);
            byte[] rgba = new byte[w * h * 4];
            for (int i = 0; i < argb.length; i++) {
                int p = argb[i];
                rgba[i * 4]     = (byte) ((p >> 16) & 0xFF);
                rgba[i * 4 + 1] = (byte) ((p >> 8) & 0xFF);
                rgba[i * 4 + 2] = (byte) (p & 0xFF);
                rgba[i * 4 + 3] = (byte) ((p >>> 24) & 0xFF);
            }
            return new DecodedRgba(w, h, rgba);
        } catch (Exception e) {
            return null;
        }
    }

    /** Pure-native LWJGL STBImage fallback for JPEGs/PNGs that Java ImageIO rejects on Windows. */
    private static DecodedRgba decodeViaStbImage(byte[] raw) {
        ByteBuffer nativeBuf = null;
        ByteBuffer pixels = null;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            nativeBuf = BufferUtils.createByteBuffer(raw.length);
            nativeBuf.put(raw).flip();
            IntBuffer wBuf = stack.mallocInt(1);
            IntBuffer hBuf = stack.mallocInt(1);
            IntBuffer compBuf = stack.mallocInt(1);
            pixels = STBImage.stbi_load_from_memory(nativeBuf, wBuf, hBuf, compBuf, 4);
            if (pixels == null) return null;
            int iw = wBuf.get(0);
            int ih = hBuf.get(0);
            if (iw <= 0 || ih <= 0) return null;

            int side = Math.min(iw, ih);
            int offX = (iw - side) / 2;
            int offY = (ih - side) / 2;
            int dstW = 256;
            int dstH = 256;
            byte[] rgba = new byte[dstW * dstH * 4];
            for (int y = 0; y < dstH; y++) {
                int sy = offY + (y * side) / dstH;
                for (int x = 0; x < dstW; x++) {
                    int sx = offX + (x * side) / dstW;
                    int srcIdx = (sy * iw + sx) * 4;
                    int dstIdx = (y * dstW + x) * 4;
                    rgba[dstIdx]     = pixels.get(srcIdx);
                    rgba[dstIdx + 1] = pixels.get(srcIdx + 1);
                    rgba[dstIdx + 2] = pixels.get(srcIdx + 2);
                    rgba[dstIdx + 3] = pixels.get(srcIdx + 3);
                }
            }
            return new DecodedRgba(dstW, dstH, rgba);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (pixels != null) {
                try { STBImage.stbi_image_free(pixels); } catch (Throwable ignored) {}
            }
        }
    }

    private static byte[] convertToPngViaFfmpeg(byte[] raw) {
        Process p = null;
        try {
            p = new ProcessBuilder(
                YtDlpMusicManager.resolveFfmpegCommand(),
                "-hide_banner", "-loglevel", "error", "-nostdin",
                "-i", "pipe:0", "-frames:v", "1", "-f", "image2pipe", "-vcodec", "png", "pipe:1"
            ).start();
            final Process proc = p;
            Thread writer = new Thread(() -> {
                try (OutputStream os = proc.getOutputStream()) {
                    os.write(raw);
                    os.flush();
                } catch (Exception ignored) {}
            }, "PyLive-WebP-Writer");
            writer.setDaemon(true);
            writer.start();

            try (InputStream is = p.getInputStream()) {
                byte[] out = is.readAllBytes();
                p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS);
                return out;
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (p != null && p.isAlive()) p.destroyForcibly();
        }
    }

    public static void flushQueuedImages() {
        if (QUEUE.isEmpty()) return;
        boolean stateCaptured = false;
        int savedDrawFbo = 0, savedReadFbo = 0, savedProg = 0, savedVao = 0, savedVbo = 0;
        int savedActiveTex = GL13.GL_TEXTURE0, savedSampler = 0, savedTex0 = 0;
        int savedBlendSrcRgb = GL11.GL_SRC_ALPHA, savedBlendDstRgb = GL11.GL_ONE_MINUS_SRC_ALPHA;
        int savedBlendSrcA = GL11.GL_ONE, savedBlendDstA = GL11.GL_ONE_MINUS_SRC_ALPHA;
        int savedEqRgb = GL14.GL_FUNC_ADD, savedEqA = GL14.GL_FUNC_ADD;
        int[] savedViewport = new int[4];
        int[] savedScissorBox = new int[4];
        ByteBuffer savedColorMask = BufferUtils.createByteBuffer(4);
        boolean savedBlend = false, savedDepth = false, savedDepthMask = true, savedScissor = false, savedCull = false;
        try {
            if (glFailed || !ensureGlInit()) return;
            Minecraft mc = Minecraft.getInstance();
            int fbW = mc.getWindow().getWidth();
            int fbH = mc.getWindow().getHeight();
            float scale = (float) mc.getWindow().getGuiScale();
            if (fbW <= 0 || fbH <= 0) return;

            savedDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            savedReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            savedProg = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            savedVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            savedVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            savedActiveTex = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            savedBlend = GL11.glIsEnabled(GL11.GL_BLEND);
            savedDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            savedDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            savedScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            savedCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            savedBlendSrcRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
            savedBlendDstRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
            savedBlendSrcA = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
            savedBlendDstA = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
            savedEqRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
            savedEqA = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, savedViewport);
            GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, savedScissorBox);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, savedColorMask);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            savedSampler = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
            savedTex0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            stateCaptured = true;

            // Always bind the resolved mainRenderTarget FBO so cover art & creator avatar are never overwritten by blitToScreen()
            int mainFbo = GlassBackdropRenderer.ensureMainFboId();
            if (mainFbo > 0) {
                GlassBackdropRenderer.bindFboSynced(GL30.GL_FRAMEBUFFER, mainFbo);
            }
            GL11.glViewport(0, 0, fbW, fbH);
            GL11.glColorMask(true, true, true, true);
            // Minecraft may leave a sampler object / face culling active: both can make our quad invisible or black
            GL33.glBindSampler(0, 0);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendEquation(GL14.GL_FUNC_ADD);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);

            GL20.glUseProgram(program);
            GL30.glBindVertexArray(vao);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL20.glUniform1i(uTex, 0);
            GL20.glUniform2f(uScreenSize, fbW, fbH);

            for (PendingDraw d : QUEUE) {
                Integer texId = d.externalTexId() > 0 ? d.externalTexId() : uploadIfReady(d.key());
                if (texId == null || texId == 0) continue;

                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texId);
                GL20.glUniform4f(uBounds, d.x() * scale, d.y() * scale, d.w() * scale, d.h() * scale);
                GL20.glUniform1f(uRadius, d.radius() * scale);
                GL20.glUniform1f(uAlpha, d.alpha());
                GL20.glUniform1i(uCircle, d.circle() ? 1 : 0);
                GL20.glUniform1f(uRotation, d.rotationRad());
                if (d.ringRgb() != 0) {
                    float rr = ((d.ringRgb() >> 16) & 0xFF) / 255f;
                    float rg = ((d.ringRgb() >> 8) & 0xFF) / 255f;
                    float rb = (d.ringRgb() & 0xFF) / 255f;
                    GL20.glUniform4f(uRingColor, rr, rg, rb, 0.94f);
                } else {
                    GL20.glUniform4f(uRingColor, 0f, 0f, 0f, 0f);
                }
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 6);
            }
        } catch (Throwable t) {
            glFailed = true;
            System.err.println("[PyLive] Image renderer DISABLED (cover art / avatars / stickers): " + t);
            t.printStackTrace();
        } finally {
            if (stateCaptured) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL33.glBindSampler(0, savedSampler);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedTex0);
                GL13.glActiveTexture(savedActiveTex);
                GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, savedVbo);
                GL30.glBindVertexArray(savedVao);
                GL20.glUseProgram(savedProg);
                GL11.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3]);
                GL11.glScissor(savedScissorBox[0], savedScissorBox[1], savedScissorBox[2], savedScissorBox[3]);
                GL11.glColorMask(savedColorMask.get(0) != 0, savedColorMask.get(1) != 0, savedColorMask.get(2) != 0, savedColorMask.get(3) != 0);
                GL20.glBlendEquationSeparate(savedEqRgb, savedEqA);
                GL14.glBlendFuncSeparate(savedBlendSrcRgb, savedBlendDstRgb, savedBlendSrcA, savedBlendDstA);
                if (savedBlend) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
                if (savedDepth) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
                GL11.glDepthMask(savedDepthMask);
                if (savedScissor) GL11.glEnable(GL11.GL_SCISSOR_TEST); else GL11.glDisable(GL11.GL_SCISSOR_TEST);
                if (savedCull) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
                GlassBackdropRenderer.bindFboSynced(GL30.GL_DRAW_FRAMEBUFFER, savedDrawFbo);
                GlassBackdropRenderer.bindFboSynced(GL30.GL_READ_FRAMEBUFFER, savedReadFbo);
            }
            QUEUE.clear();
        }
    }

    private static Integer uploadIfReady(String key) {
        DecodedRgba dec = READY_PIXELS.remove(key);
        if (dec != null) {
            Integer existing = GL_TEXTURES.get(key);
            int tex = (existing != null && existing != 0) ? existing : GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
            int filter = dec.nearest() ? GL11.GL_NEAREST : GL11.GL_LINEAR;
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, filter);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            ByteBuffer bb = BufferUtils.createByteBuffer(dec.rgba().length);
            bb.put(dec.rgba()).flip();
            int savedUnpackBuf = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
            int savedRowLen = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
            int savedSkipRows = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_ROWS);
            int savedSkipPx = GL11.glGetInteger(GL11.GL_UNPACK_SKIP_PIXELS);
            int savedAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
            if (savedUnpackBuf != 0) GL21.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, dec.w(), dec.h(), 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, bb);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, savedRowLen);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, savedSkipRows);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, savedSkipPx);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, savedAlign);
            if (savedUnpackBuf != 0) GL21.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, savedUnpackBuf);
            GL_TEXTURES.put(key, tex);
            return tex;
        }
        return GL_TEXTURES.get(key);
    }

    private static boolean ensureGlInit() {
        if (program != 0 && GL20.glIsProgram(program)) return true;
        try {
            int vs = compileShader(GL20.GL_VERTEX_SHADER, VERT_SRC);
            int fs = compileShader(GL20.GL_FRAGMENT_SHADER, FRAG_SRC);
            program = GL20.glCreateProgram();
            GL20.glAttachShader(program, vs);
            GL20.glAttachShader(program, fs);
            GL20.glLinkProgram(program);
            GL20.glDeleteShader(vs);
            GL20.glDeleteShader(fs);
            if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) {
                System.err.println("[PyLive] image shader link failed: " + GL20.glGetProgramInfoLog(program));
                glFailed = true;
                return false;
            }
            uScreenSize = GL20.glGetUniformLocation(program, "uScreenSize");
            uBounds = GL20.glGetUniformLocation(program, "uBounds");
            uRadius = GL20.glGetUniformLocation(program, "uRadius");
            uAlpha = GL20.glGetUniformLocation(program, "uAlpha");
            uTex = GL20.glGetUniformLocation(program, "uTex");
            uCircle = GL20.glGetUniformLocation(program, "uCircle");
            uRingColor = GL20.glGetUniformLocation(program, "uRingColor");
            uRotation = GL20.glGetUniformLocation(program, "uRotation");

            int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
            int prevVbo = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
            vao = GL30.glGenVertexArrays();
            vbo = GL30.glGenBuffers();
            GL30.glBindVertexArray(vao);
            GL30.glBindBuffer(GL30.GL_ARRAY_BUFFER, vbo);
            float[] quad = {0f, 0f, 1f, 0f, 1f, 1f, 0f, 0f, 1f, 1f, 0f, 1f};
            GL30.glBufferData(GL30.GL_ARRAY_BUFFER, quad, GL30.GL_STATIC_DRAW);
            GL20.glEnableVertexAttribArray(0);
            GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, 8, 0);
            GL30.glBindVertexArray(prevVao);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevVbo);
            return true;
        } catch (Throwable t) {
            glFailed = true;
            System.err.println("[PyLive] image renderer GL init failed: " + t);
            return false;
        }
    }

    private static int compileShader(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
            System.err.println("[PyLive] image shader compile failed: " + GL20.glGetShaderInfoLog(s));
        }
        return s;
    }
}
