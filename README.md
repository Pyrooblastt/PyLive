# ✨ PyLive Multi-Version (`1.21.11` · `26.2` · `26.3`) — v3.3.0

A client-side Minecraft Fabric mod (`GPL-3.0-or-later`) for **TikTok Live**, **YouTube Live**, **WebSocket donation alerts** (Saweria / SociaBuzz / Trakteer), a **Pure-Java / `yt-dlp` music player with DSP**, and **synced karaoke lyrics** — running seamlessly across **Windows, Linux, macOS, and Android (Zalith / PojavLauncher)** 🎮🎵

## 🚀 What's New in v3.3.0
- 🧱 **Multi-Version Stonecutter (`0.10`)**: Single codebase supporting **Minecraft `1.21.11`** (Java 21, `fabric-loom-remap`), **`26.2`** (Java 25, `fabric-loom`), and **`26.3`** (Java 25, `fabric-loom`), complete with Foojay Toolchain auto-resolution.
- 📐 **Per-Overlay Scale (`1–5`)**: Individual scale controls (`1/5–5/5`) for every overlay (**Chat**, **Join**, **Tap-Tap**, **Follow**, **Gift**, **Walking Text**, **WebSocket**, **Music**, **Lyrics**) in Overlay Settings.
- ↔️ **Alignment (`Left` / `Center` / `Right`)**: Available for **Chat**, **Walking Text**, **Gift**, and **Lyrics**.
- 🎞️ **New Animations**: `Bounce`, `Slide Left`, `Slide Right`, `Slide Up`, `Slide Down`, `Blur Left`, `Blur Right`, `Blur Fade`, `Zoom Pop`, and `Fade In/Out`.
- 🔊 **Click SFX (`Multiple` vs `Mono`)**: Choose between **Multiple** mode (freely toggle any combination of Classic, Pop 1, Pop 2, Pop 3, and Vanilla) or **Mono** mode (single selected sound) in Sound Settings.
- 🎤 **Synced Lyrics Engine (`LyricsManager`) & Lyrics Overlay**:
  - **Pure-Java Sources**: **Unison** (YouTube `videoId` → TTML *word-by-word* karaoke) → **LRCLIB** (LRC) fallback + local caching (`config/pylive/lyrics/`).
  - **2 Display Modes**: **Pill** (Walking Text style) & **Karaoke** (multi-line DangoMusic-inspired view) with *word-pop* micro-lift and automatic sync to the **Speed** slider (`0.5x–2x`).
- 🍎 **Cross-Platform Fix**: Automatic detection of macOS Homebrew `ffmpeg` paths (`/opt/homebrew/bin/ffmpeg` & `/usr/local/bin/ffmpeg`).

## 🛠️ Building Locally
Make sure **Gradle 9+** is installed (Foojay Toolchain will automatically download JDK 21 for `1.21.11`, while your local JDK 25 is used for `26.2` & `26.3`):

```bash
# Build all 3 versions at once (1.21.11, 26.2, 26.3)
gradle chiseledBuild

# Or build a specific version:
gradle :26.3:build
gradle :26.2:build
gradle :1.21.11:remapJar
