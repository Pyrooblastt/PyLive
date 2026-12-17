# PyLive Multi-Version (`1.21.11` · `26.2` · `26.3`) — v3.3.0

Client-side Minecraft Fabric mod (GPL-3.0) untuk integrasi TikTok Live, YouTube Live, WebSocket alerts (Saweria/SociaBuzz/Trakteer), pemutar musik Pure-Java/`yt-dlp` dengan DSP, dan lirik tersinkronisasi — berjalan di **Windows, Linux, macOS, dan Android (Zalith / PojavLauncher)**.

## Fitur Baru di v3.3.0
- **Multi-Version Stonecutter (`0.10`)**: Satu codebase untuk **Minecraft `1.21.11`** (Java 21, `fabric-loom-remap`), **`26.2`** (Java 25, `fabric-loom`), dan **`26.3`** (Java 25, `fabric-loom`), lengkap dengan Foojay Toolchain auto-resolver.
- **Per-Overlay Scale (`1–5`)**: Setiap overlay (**Chat**, **Join**, **Tap-Tap**, **Follow**, **Gift**, **Walking Text**, **WebSocket**, **Music**, **Lyrics**) punya aturan skala `1/5–5/5` sendiri di Overlay Settings.
- **Alignment (`Left` / `Center` / `Right`)**: Tersedia untuk **Chat**, **Walking Text**, **Gift**, dan **Lyrics**.
- **Animasi Baru**: `Bounce`, `Slide Left`, `Slide Right`, `Slide Up`, `Slide Down`, `Blur Left`, `Blur Right`, `Blur Fade`, `Zoom Pop`, `Fade In/Out`.
- **Click SFX (`Multiple` vs `Mono`)**: Di Sound Settings, pilih mode **Multiple** (toggle kombinasi bebas: Classic, Pop 1, Pop 2, Pop 3, Vanilla) atau **Mono** (1 suara pilihan saja).
- **Synced Lyrics Engine (`LyricsManager`) & Lyrics Overlay**:
  - Sumber Pure-Java: **Unison** (YouTube `videoId` -> TTML *word-by-word* karaoke) → fallback **LRCLIB** (LRC) + cache lokal (`config/pylive/lyrics/`).
  - 2 mode tampilan: **Pill (gaya Walking Text)** & **Karaoke (multi-baris ala DangoMusic)** dengan *word-pop* micro-lift dan sinkron otomatis ke slider **Speed** (`0.5x–2x`).
- **Cross-Platform Fix**: Deteksi otomatis jalur `ffmpeg` Homebrew macOS (`/opt/homebrew/bin/ffmpeg` & `/usr/local/bin/ffmpeg`).

## Cara Build di Lokal
Pastikan Gradle 9+ terpasang (Foojay Toolchain akan otomatis mengunduh JDK 21 untuk `1.21.11` sementara JDK 25 lokal dipakai untuk `26.2` & `26.3`):

```bash
# Build semua 3 versi sekaligus (1.21.11, 26.2, 26.3)
gradle chiseledBuild

# Atau build versi tertentu saja:
gradle :26.3:build
gradle :26.2:build
gradle :1.21.11:remapJar
```

Hasil `.jar` siap pakai ada di:
- `versions/1.21.11/build/libs/pylive-fabric-3.3.0+1.21.11.jar`
- `versions/26.2/build/libs/pylive-fabric-3.3.0+26.2.jar`
- `versions/26.3/build/libs/pylive-fabric-3.3.0+26.3.jar`
