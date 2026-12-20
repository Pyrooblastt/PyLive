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

import com.pyroblast.pylive.config.PyLiveConfig;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lightweight bilingual UI translator (Indonesian <-> English) for PyLive Dashboard.
 * Reads {@code PyLiveConfig.get().uiLanguage} ("id" or "en") dynamically on render.
 */
public final class PyLiveI18n {
    private static final Map<String, String> EN_TO_ID = new LinkedHashMap<>();
    private static final Map<String, String> ID_TO_EN = new LinkedHashMap<>();

    static {
        // Categories
        pair("Beranda", "Home");
        pair("Tampilan", "Appearance");
        pair("Konten", "Content");
        pair("Siaran", "Streaming");
        pair("Koneksi", "Connections");

        // Common UI / Headers
        pair("HASIL PENCARIAN", "SEARCH RESULTS");
        pair("Cari pengaturan...", "Search settings...");
        pair("Siap", "Ready");
        pair("Tidak memutar", "Not playing");
        pair("Luring", "Offline");
        pair("Aktif", "ON");
        pair("Nonaktif", "OFF");

        // Sidebar Pages
        pair("Tema & Kaca", "Theme & Glass");
        pair("Notch", "Notch");
        pair("Overlay Chat", "Chat Overlay");
        pair("Overlay Gift", "Gift Overlay");
        pair("Overlay Event Gift", "Event Gift Overlay");
        pair("Overlay Gabung", "Join Overlay");
        pair("Overlay Tap-Tap", "Tap-Tap Overlay");
        pair("Overlay Ikuti", "Follow Overlay");
        pair("Teks Berjalan", "Walking Text");
        pair("Overlay Lirik", "Lyrics Overlay");
        pair("Overlay Saweria", "Saweria Overlay");
        pair("Overlay SociaBuzz", "SociaBuzz Overlay");
        pair("Overlay Debug", "Debug Overlay");
        pair("Cari & Pemutar", "Search & Player");
        pair("Antrean", "Queue");
        pair("Daftar Putar", "Playlists");
        pair("Audio & DSP", "Audio & DSP");
        pair("Suara & Notif", "Sound & Notif");
        pair("Aturan Event", "Event Binds");
        pair("Daftar Hitam", "Blacklists");
        pair("Tutorial & Panduan", "Tutorial & Guide");
        pair("TikTok Live", "TikTok Live");
        pair("YouTube Live", "YouTube Live");
        pair("Donasi & WS", "Donation & WS");
        pair("PyLive Creator", "PyLive Creator");

        // Theme & Glass / Common Controls
        pair("Gaya & Tema UI (tidak mengubah warna teks/border)", "UI & Theme Style (preserves text/border colors)");
        pair("Tipografi, Skala & Warna Kaca", "Typography, Scale & Glass Tint");
        pair("Blur, Bentuk Ikon & Profil Ekstra", "Blur, Icon Shape & Extra Profile");
        pair("Terapkan Warna", "Apply Tint");
        pair("Efek Kurangi Animasi", "Reduce Animations");
        pair("Kurangi Animasi", "Reduce Animations");
        pair("Efek Suara UI", "UI Sounds");

        // Donation Overlay (Saweria & SociaBuzz)
        pair("Pilih Gaya UI Donasi (6 Tema Glass)", "Choose Donation UI Style (6 Glass Themes)");
        pair("Edit Posisi Overlay", "Edit Overlay Position");
        pair("Test Preview Alert", "Test Preview Alert");
        pair("Uji Alert Pratinjau", "Test Preview Alert");

        // Music / Queue / Playlists / Audio & DSP
        pair("Mesin Audio & EQ", "Audio Engine & EQ");
        pair("Komentar & Permintaan", "Comments & Requests");
        pair("Normalisasi Audio", "Normalize Audio");
        pair("Efek Lingkungan Audio & DSP", "Audio & DSP Environment Effects");
        pair("EQ Audio & Kecepatan", "Audio EQ & Speed");
        pair("Kembalikan Default", "Reset Default");
        pair("Putar", "Play");
        pair("Cari", "Search");
        pair("Lewati Aktif", "Skip Active");
        pair("Bersihkan Antrean", "Clear Queue");
        pair("Sedang Diputar", "Now Playing");
        pair("Tambah Daftar Putar", "Add Playlist");
        pair("Putar Daftar", "Play Playlist");
        pair("Acak Lagu", "Shuffle");
        pair("Lagu Aktif", "Active Songs");
        pair("Antrean kosong. Cari lagu di tab Cari & Pemutar atau lewat komentar.", "Queue is empty. Search songs in Search & Player or via comments.");
        pair("Baru Diputar", "Recently Played");
        pair("Sedang mencari lagu...", "Searching songs...");

        // Connections & Status
        pair("Hubungkan", "Connect");
        pair("Putuskan", "Disconnect");
        pair("Periksa", "Check");
        pair("Terhubung", "Connected");
        pair("Terputus", "Disconnected");
        pair("Belum terhubung", "Not connected");
        pair("Koneksi TikTok Live (Pure-Java Native)", "TikTok Live Connection (Pure-Java Native)");
        pair("Koneksi YouTube Live", "YouTube Live Connection");
        pair("Simpan Pengaturan", "Save Settings");
        pair("Simpan", "Save");
        pair("Batal", "Cancel");
        pair("Hapus", "Delete");
        pair("Tambah", "Add");
        pair("Tutup", "Close");
        pair("Kembali", "Back");
        pair("Muat Ulang", "Reload");

        // Event Binds
        pair("Tambah Interaksi", "Add Interaction");
        pair("Simpan Interaksi", "Save Interaction");
        pair("Hapus Interaksi", "Delete Interaction");
        pair("Khusus Singleplayer • Mob bernama gifter, Meteor/Laser muncul Title", "Singleplayer only • Named mobs from gifter, Title popup for Meteor/Laser");
        pair("Teks Notif ({nickname}, {gift_name}, {total_taps})", "Alert Text ({nickname}, {gift_name}, {total_taps})");
        pair("Command Link (otomatis dieksekusi, tanpa /)", "Command Link (auto-executed, without /)");
        pair("Target Milestone Tap-Tap", "Tap-Tap Milestone Target");
        pair("Tulis nama gift...", "Type gift name...");
        pair("Fast-Track Musik (Prioritas Gift)", "Fast-Track Music (Gift Priority)");
        pair("Aktifkan Fast-Track untuk memilih gift", "Enable Fast-Track to select a gift");
        pair("Aktifkan Direct Play untuk memilih gift", "Enable Direct Play to select a gift");
        pair("Gift terpilih -> lagu request masuk langsung ke Next Music (urutan #1).", "Selected gift -> requested song jumps to Next Music (slot #1).");
        pair("Gift terpilih -> langsung putar lagu, lalu lagu sebelumnya & antrean lanjut setelahnya.", "Selected gift -> plays song immediately, then resumes previous song & queue.");

        // Overlay General
        pair("Tampilkan Overlay", "Show Overlay");
        pair("Posisi Overlay", "Overlay Position");
        pair("Reset Posisi", "Reset Position");
        pair("Uji Notifikasi", "Test Notification");
        pair("Suara Notifikasi", "Notification Sound");
        pair("Ikuti Tema Global", "Follow Global Theme");
        pair("Latar Kaca", "Glass Background");
        pair("Transparansi", "Opacity");
        pair("Ukuran Font", "Font Size");
        pair("Pratinjau", "Preview");
        pair("Musik Disukai", "Liked Music");
        pair("Kepala Player", "Player Head");
        pair("Skala Welcome", "Welcome Scale");
        pair("Skala Username", "Username Scale");
        pair("Inggris", "English");
    }

    private static void pair(String id, String en) {
        ID_TO_EN.putIfAbsent(id, en);
        EN_TO_ID.putIfAbsent(en, id);
    }

    private PyLiveI18n() {}

    public static boolean isEnglish() {
        PyLiveConfig cfg = PyLiveConfig.get();
        return cfg != null && "en".equalsIgnoreCase(cfg.uiLanguage);
    }

    public static String tr(String s) {
        if (s == null || s.isEmpty()) return s;
        // Preserve leading PUA icon glyph + spaces (e.g. sidebar items like "\uE012  Search & Player")
        int firstCp = s.codePointAt(0);
        if (firstCp >= 0xE000 && firstCp <= 0xF8FF) {
            int idx = Character.charCount(firstCp);
            while (idx < s.length() && s.charAt(idx) == ' ') idx++;
            if (idx < s.length()) {
                return s.substring(0, idx) + tr(s.substring(idx));
            }
        }
        boolean en = isEnglish();
        Map<String, String> exact = en ? ID_TO_EN : EN_TO_ID;
        String hit = exact.get(s);
        if (hit != null) return hit;

        if (en) {
            if (s.startsWith("Status: Terhubung ke ")) return "Status: Connected to " + s.substring("Status: Terhubung ke ".length());
            if (s.startsWith("Belum terhubung ke ")) return "Not connected to " + s.substring("Belum terhubung ke ".length());
            if (s.startsWith("Kelola Koneksi ")) return "Manage Connection " + s.substring("Kelola Koneksi ".length());
            if (s.startsWith("Hubungkan ke ")) return "Connect to " + s.substring("Hubungkan ke ".length());
            if (s.startsWith("Pilih Gaya UI Donasi")) return s.replace("Pilih Gaya UI Donasi", "Choose Donation UI Style").replace("Tema Glass", "Glass Themes");
            if (s.startsWith("Preview UI ")) return s.replace("Preview UI ", "UI Preview ");
            if (s.startsWith("Bahasa diubah ke ")) return "Language switched to " + s.substring("Bahasa diubah ke ".length());
            if (s.startsWith("Interaksi '") && s.endsWith("' disimpan!")) return "Interaction " + s.substring("Interaksi ".length(), s.length() - " disimpan!".length()) + " saved!";
            if (s.startsWith("Test alert ") && s.endsWith(" dikirim ke HUD!")) return s.replace(" dikirim ke HUD!", " sent to HUD!");
            if (s.startsWith("Baru Diputar")) return s.replace("Baru Diputar", "Recently Played").replace("Terbaru", "Recent");
            if (s.startsWith("Tema: ")) return "Theme: " + s.substring(6);
            if (s.startsWith("Skala: ")) return "Scale: " + s.substring(7);
            if (s.startsWith("Opasitas: ")) return "Opacity: " + s.substring(10);
            if (s.startsWith("Durasi: ")) return "Duration: " + s.substring(8);
            if (s.startsWith("Suara: ")) return "Sound: " + s.substring(7);
            if (s.startsWith("Maks: ")) return "Max: " + s.substring(6);
            if (s.startsWith("Kecepatan: ")) return "Speed: " + s.substring(11);
            if (s.startsWith("Volume Musik: ")) return "Music Volume: " + s.substring(14);
        } else {
            if (s.startsWith("Reduce Animations: ")) {
                String rest = s.substring("Reduce Animations: ".length());
                return "Kurangi Animasi: " + ("ON".equals(rest) ? "Aktif" : ("OFF".equals(rest) ? "Nonaktif" : rest));
            }
            if (s.startsWith("Menu Blur: ")) {
                String rest = s.substring("Menu Blur: ".length());
                return "Menu Blur: " + ("ON".equals(rest) ? "Aktif" : ("OFF".equals(rest) ? "Nonaktif" : rest));
            }
            if (s.startsWith("Player Head: ")) {
                String rest = s.substring("Player Head: ".length());
                return "Kepala Player: " + ("ON".equals(rest) ? "Aktif" : ("OFF".equals(rest) ? "Nonaktif" : rest));
            }
            if (s.startsWith("Welcome Scale: ")) return "Skala Welcome: " + s.substring("Welcome Scale: ".length());
            if (s.startsWith("Username Scale: ")) return "Skala Username: " + s.substring("Username Scale: ".length());
            if (s.startsWith("Liked Music")) return s.replace("Liked Music", "Musik Disukai");
            if (s.startsWith("Auto: ")) {
                String rest = s.substring(6);
                return "Auto: " + ("ON".equals(rest) ? "Aktif" : ("OFF".equals(rest) ? "Nonaktif" : rest));
            }
            if (s.startsWith("UI Theme: ")) return "Tema UI: " + s.substring(10);
            if (s.startsWith("Pill Style: ")) return "Gaya Pill: " + s.substring(12);
            if (s.startsWith("UI Scale: ")) return "Skala UI: " + s.substring(10);
            if (s.startsWith("Glass Opacity: ")) return "Opasitas Kaca: " + s.substring(15);
            if (s.startsWith("Blur Strength: ")) return "Kekuatan Blur: " + s.substring(15);
            if (s.startsWith("Icon Theme: ")) return "Tema Ikon: " + s.substring(12);
            if (s.startsWith("Notch Scale: ")) return "Skala Notch: " + s.substring(13);
            if (s.startsWith("Music Volume: ")) return "Volume Musik: " + s.substring(14);
            if (s.startsWith("Follow Global Theme")) return s.replace("Follow Global Theme", "Ikuti Tema Global");
            if (s.startsWith("Opacity: ")) return "Opasitas: " + s.substring(9);
            if (s.startsWith("Speed: ")) return "Kecepatan: " + s.substring(7);
            if (s.startsWith("Recently Played")) return s.replace("Recently Played", "Baru Diputar").replace("Recent", "Terbaru");
            if (s.startsWith("Edit Overlay Position")) return "Edit Posisi Overlay";
            if (s.startsWith("WS Overlay Master: ")) return "Master Overlay WS: " + s.substring(19);
            if (s.startsWith("Language switched to ")) return "Bahasa diubah ke " + s.substring("Language switched to ".length());
            if (s.startsWith("Font: ")) return "Font: " + s.substring(6);
            if (s.startsWith("Scale: ")) return "Skala: " + s.substring(7);
            if (s.startsWith("Theme: ")) return "Tema: " + s.substring(7);
            if (s.startsWith("Duration: ")) return "Durasi: " + s.substring(10);
            if (s.startsWith("Sound: ")) return "Suara: " + s.substring(7);
            if (s.startsWith("Max: ")) return "Maks: " + s.substring(5);
            if (s.startsWith("Search ")) return "Cari " + s.substring(7);
            if (s.startsWith("Test ")) return "Uji " + s.substring(5);
            if (s.startsWith("Apply ")) return "Terapkan " + s.substring(6);
            if (s.startsWith("Reset ")) return "Reset " + s.substring(6);
            if (s.startsWith("Clear ")) return "Bersihkan " + s.substring(6);
            if (s.startsWith("Add ")) return "Tambah " + s.substring(4);
            if (s.startsWith("Delete ")) return "Hapus " + s.substring(7);
            if (s.startsWith("Save ")) return "Simpan " + s.substring(5);
        }
        return s;
    }
}
