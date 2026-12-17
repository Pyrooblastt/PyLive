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

import com.pyroblast.pylive.util.PlatformEnv;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.system.MemoryUtil;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Cross-platform stereo 16-bit signed little-endian PCM output sink.
 * - On Android / Zalith Launcher (or whenever Minecraft's OpenAL context is active), streams directly
 *   through LWJGL OpenAL so zero javax.sound.sampled classes are ever touched on Android.
 * - Lock-free waiting during buffer backpressure: write() releases its lock before sleeping so flush(),
 *   pause(), resume(), and close() from the main thread NEVER stall on skip/stop.
 * - Automatic OpenAL context-loss detection & recovery (e.g. F3+T resource reload or Android audio focus change).
 */
public interface PcmAudioOutput extends AutoCloseable {
    int write(byte[] pcm, int off, int len) throws InterruptedException, IOException;
    void pause();
    void resume();
    void flush();
    void drain() throws InterruptedException;
    int getSampleRate();
    default boolean isHealthy() { return true; }
    default String backendName() { return "Unknown"; }
    @Override void close();

    static PcmAudioOutput open(int sampleRate) throws Exception {
        boolean isAndroid = PlatformEnv.isAndroid();
        if (isAndroid || isOpenAlReady()) {
            try {
                return new OpenAlPcmOutput(sampleRate);
            } catch (Throwable t) {
                if (isAndroid) {
                    throw (t instanceof Exception e) ? e : new IOException("OpenAL unavailable on Android: " + t.getMessage(), t);
                }
            }
        }
        return new JavaSoundPcmOutput(sampleRate);
    }

    static boolean isOpenAlReady() {
        try {
            long ctx = ALC10.alcGetCurrentContext();
            return ctx != 0L && AL.getCapabilities() != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Streaming OpenAL PCM player (16-bit stereo LE) using a ring of AL buffers.
     * Releases its ReentrantLock before sleeping on buffer backpressure so skip/stop/pause/close
     * execute immediately without blocking the Minecraft client thread.
     */
    final class OpenAlPcmOutput implements PcmAudioOutput {
        private static final int NUM_BUFFERS = 24;
        private static final long BUFFER_STALL_TIMEOUT_MS = 10_000L;

        private final ReentrantLock lock = new ReentrantLock();
        private final int sampleRate;
        private int source;
        private int[] buffers;
        private final int[] freeStack = new int[NUM_BUFFERS];
        private int freeTop = 0;

        private volatile boolean paused = false;
        private volatile boolean closed = false;
        private volatile int flushGeneration = 0;
        private long openedContext = 0L;

        OpenAlPcmOutput(int sampleRate) throws IOException {
            this.sampleRate = sampleRate;
            initOpenAlResources();
        }

        private void initOpenAlResources() throws IOException {
            long ctx = ALC10.alcGetCurrentContext();
            if (ctx == 0L || AL.getCapabilities() == null) {
                throw new IOException("OpenAL context not ready");
            }
            // Clear any pre-existing AL error state
            AL10.alGetError();
            int src = AL10.alGenSources();
            int err = AL10.alGetError();
            if (src == 0 || err != AL10.AL_NO_ERROR) {
                throw new IOException("alGenSources failed (err=0x" + Integer.toHexString(err) + ")");
            }
            AL10.alSourcei(src, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
            AL10.alSource3f(src, AL10.AL_POSITION, 0f, 0f, 0f);
            AL10.alSourcef(src, AL10.AL_GAIN, 1.0f);

            int[] bufs = new int[NUM_BUFFERS];
            for (int i = 0; i < NUM_BUFFERS; i++) {
                bufs[i] = AL10.alGenBuffers();
                if (bufs[i] == 0) {
                    for (int j = 0; j < i; j++) AL10.alDeleteBuffers(bufs[j]);
                    AL10.alDeleteSources(src);
                    throw new IOException("alGenBuffers failed at index " + i);
                }
            }

            this.source = src;
            this.buffers = bufs;
            this.freeTop = NUM_BUFFERS;
            System.arraycopy(bufs, 0, this.freeStack, 0, NUM_BUFFERS);
            this.openedContext = ctx;
        }

        private boolean ensureContextHealthyLocked() throws IOException {
            long ctx = ALC10.alcGetCurrentContext();
            if (ctx == 0L || AL.getCapabilities() == null) {
                return false;
            }
            if (ctx != openedContext || source == 0 || !AL10.alIsSource(source)) {
                // OpenAL context was recreated (e.g. F3+T sound reload or Android audio focus regain)
                cleanupResourcesSilentlyLocked(ctx == openedContext);
                initOpenAlResources();
                if (paused && source != 0) {
                    AL10.alSourcePause(source);
                }
            }
            return true;
        }

        private void cleanupResourcesSilentlyLocked(boolean sameContext) {
            if (sameContext && source != 0) {
                try {
                    if (AL10.alIsSource(source)) {
                        AL10.alSourceStop(source);
                        int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
                        while (queued-- > 0) AL10.alSourceUnqueueBuffers(source);
                        AL10.alDeleteSources(source);
                    }
                } catch (Throwable ignored) {}
            }
            if (sameContext && buffers != null) {
                for (int b : buffers) {
                    if (b != 0) {
                        try {
                            if (AL10.alIsBuffer(b)) AL10.alDeleteBuffers(b);
                        } catch (Throwable ignored) {}
                    }
                }
            }
            source = 0;
            buffers = null;
            freeTop = 0;
        }

        @Override
        public int getSampleRate() {
            return sampleRate;
        }

        @Override
        public boolean isHealthy() {
            if (closed) return false;
            lock.lock();
            try {
                long ctx = ALC10.alcGetCurrentContext();
                return ctx != 0L && ctx == openedContext && source != 0 && AL10.alIsSource(source);
            } catch (Throwable ignored) {
                return false;
            } finally {
                lock.unlock();
            }
        }

        @Override
        public String backendName() {
            return "OpenAL";
        }

        private void reclaimProcessedLocked() {
            if (source == 0) return;
            int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
            while (processed-- > 0) {
                int buf = AL10.alSourceUnqueueBuffers(source);
                if (buf != 0 && freeTop < NUM_BUFFERS) {
                    freeStack[freeTop++] = buf;
                }
            }
        }

        /**
         * Acquires a free OpenAL buffer without holding {@link #lock} while sleeping.
         * Returns 0 if closed, flushed, or interrupted.
         */
        private int acquireFreeBuffer(int expectedFlushGen) throws InterruptedException, IOException {
            long waitStart = System.currentTimeMillis();
            while (!closed && flushGeneration == expectedFlushGen) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException("OpenAL write interrupted");
                }
                lock.lock();
                try {
                    if (closed || flushGeneration != expectedFlushGen) return 0;
                    if (!ensureContextHealthyLocked()) {
                        // Context temporarily absent (e.g. during F3+T reload); wait briefly outside lock
                    } else {
                        reclaimProcessedLocked();
                        if (freeTop > 0) {
                            return freeStack[--freeTop];
                        }
                        if (!paused) {
                            int state = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
                            int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
                            if (state != AL10.AL_PLAYING && queued > 0) {
                                AL10.alSourcePlay(source);
                            }
                            if (System.currentTimeMillis() - waitStart > BUFFER_STALL_TIMEOUT_MS) {
                                throw new IOException("OpenAL buffer stall timeout (>10s)");
                            }
                        } else {
                            waitStart = System.currentTimeMillis();
                        }
                    }
                } finally {
                    lock.unlock();
                }

                if (System.currentTimeMillis() - waitStart > BUFFER_STALL_TIMEOUT_MS) {
                    throw new IOException("OpenAL context lost / stall timeout");
                }
                Thread.sleep(6L);
            }
            return 0;
        }

        @Override
        public int write(byte[] pcm, int off, int len) throws InterruptedException, IOException {
            if (closed || len <= 0) return 0;
            int frameLen = len - (len & 3); // align to 4-byte stereo 16-bit frames
            if (frameLen <= 0) return 0;

            int myGen = flushGeneration;
            int bufId = acquireFreeBuffer(myGen);
            if (bufId == 0 || closed || flushGeneration != myGen) return 0;

            ByteBuffer nativeBuf = MemoryUtil.memAlloc(frameLen);
            try {
                nativeBuf.put(pcm, off, frameLen).flip();
                lock.lock();
                try {
                    if (closed || flushGeneration != myGen || source == 0) {
                        if (freeTop < NUM_BUFFERS && !closed) {
                            freeStack[freeTop++] = bufId;
                        }
                        return 0;
                    }
                    if (!ensureContextHealthyLocked()) {
                        return 0;
                    }
                    AL10.alBufferData(bufId, AL10.AL_FORMAT_STEREO16, nativeBuf, sampleRate);
                    AL10.alSourceQueueBuffers(source, bufId);
                    if (!paused) {
                        int state = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
                        if (state != AL10.AL_PLAYING) {
                            AL10.alSourcePlay(source);
                        }
                    }
                } finally {
                    lock.unlock();
                }
            } finally {
                MemoryUtil.memFree(nativeBuf);
            }
            return frameLen;
        }

        @Override
        public void pause() {
            paused = true;
            if (closed) return;
            lock.lock();
            try {
                if (!closed && source != 0 && ALC10.alcGetCurrentContext() == openedContext) {
                    AL10.alSourcePause(source);
                }
            } catch (Throwable ignored) {
            } finally {
                lock.unlock();
            }
        }

        @Override
        public void resume() {
            paused = false;
            if (closed) return;
            lock.lock();
            try {
                if (!closed && source != 0 && ALC10.alcGetCurrentContext() == openedContext) {
                    int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
                    if (queued > 0) AL10.alSourcePlay(source);
                }
            } catch (Throwable ignored) {
            } finally {
                lock.unlock();
            }
        }

        @Override
        public void flush() {
            flushGeneration++;
            if (closed) return;
            lock.lock();
            try {
                if (!closed && source != 0 && ALC10.alcGetCurrentContext() == openedContext) {
                    AL10.alSourceStop(source);
                    int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
                    while (queued-- > 0) {
                        AL10.alSourceUnqueueBuffers(source);
                    }
                    if (buffers != null) {
                        freeTop = NUM_BUFFERS;
                        System.arraycopy(buffers, 0, freeStack, 0, NUM_BUFFERS);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                lock.unlock();
            }
        }

        @Override
        public void drain() throws InterruptedException {
            int myGen = flushGeneration;
            long deadline = System.currentTimeMillis() + 6_000L;
            while (!closed && flushGeneration == myGen && System.currentTimeMillis() < deadline) {
                boolean done;
                lock.lock();
                try {
                    if (closed || source == 0 || ALC10.alcGetCurrentContext() != openedContext) {
                        done = true;
                    } else {
                        reclaimProcessedLocked();
                        int state = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
                        int queued = AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED);
                        done = (queued == 0) || (state != AL10.AL_PLAYING && !paused);
                    }
                } catch (Throwable ignored) {
                    done = true;
                } finally {
                    lock.unlock();
                }
                if (done) break;
                Thread.sleep(20L);
            }
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            flushGeneration++;
            lock.lock();
            try {
                boolean sameCtx = ALC10.alcGetCurrentContext() == openedContext && openedContext != 0L;
                cleanupResourcesSilentlyLocked(sameCtx);
            } finally {
                lock.unlock();
            }
        }
    }

    /** Desktop fallback using standard javax.sound.sampled SourceDataLine. */
    final class JavaSoundPcmOutput implements PcmAudioOutput {
        private final int sampleRate;
        private final SourceDataLine line;
        private volatile boolean closed = false;

        JavaSoundPcmOutput(int sampleRate) throws Exception {
            this.sampleRate = sampleRate;
            AudioFormat fmt = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, sampleRate, 16, 2, 4, sampleRate, false);
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, fmt);
            this.line = (SourceDataLine) AudioSystem.getLine(info);
            this.line.open(fmt, Math.max(16384, sampleRate * 4 / 8));
            this.line.start();
        }

        @Override
        public int getSampleRate() {
            return sampleRate;
        }

        @Override
        public boolean isHealthy() {
            return !closed && line != null && line.isOpen();
        }

        @Override
        public String backendName() {
            return "JavaSound";
        }

        @Override
        public int write(byte[] pcm, int off, int len) {
            if (closed || len <= 0) return 0;
            return line.write(pcm, off, len);
        }

        @Override
        public void pause() {
            if (!closed) line.stop();
        }

        @Override
        public void resume() {
            if (!closed) line.start();
        }

        @Override
        public void flush() {
            if (!closed) {
                line.stop();
                line.flush();
                line.start();
            }
        }

        @Override
        public void drain() {
            if (!closed) line.drain();
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            try { line.stop(); } catch (Exception ignored) {}
            try { line.flush(); } catch (Exception ignored) {}
            try { line.close(); } catch (Exception ignored) {}
        }
    }
}
