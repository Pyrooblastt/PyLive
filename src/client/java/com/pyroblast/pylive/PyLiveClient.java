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
package com.pyroblast.pylive;

import com.pyroblast.pylive.util.McUiCompat;
import com.mojang.blaze3d.platform.InputConstants;
import com.pyroblast.pylive.command.CommandTriggerManager;
import com.pyroblast.pylive.config.PyLiveConfig;
import com.pyroblast.pylive.music.AudioEnvironmentTracker;
import com.pyroblast.pylive.music.VoiceDuckingManager;
import com.pyroblast.pylive.music.YtDlpMusicManager;
import com.pyroblast.pylive.ui.BrowserOverlayManager;
import com.pyroblast.pylive.sound.PyLiveSoundManager;
import com.pyroblast.pylive.stream.ExternalAlertClient;
import com.pyroblast.pylive.stream.LiveSessionStats;
import com.pyroblast.pylive.stream.StreamEventBus;
import com.pyroblast.pylive.stream.TikTokLiveClient;
import com.pyroblast.pylive.stream.TikTokProfileFetcher;
import com.pyroblast.pylive.stream.YouTubeLiveClient;
import com.pyroblast.pylive.ui.PyLiveDashboardScreen;
import com.pyroblast.pylive.ui.PyLiveLayoutEditorScreen;
import com.pyroblast.pylive.ui.PyLiveHudOverlay;
import com.pyroblast.pylive.ui.PyLiveNotchHud;
import com.pyroblast.pylive.ui.PyLiveTabDrawerScreen;
import com.pyroblast.pylive.util.PlatformEnv;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
//? if >=26.2 {
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
//?} else {
/*import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;*/
//?}
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public final class PyLiveClient implements ClientModInitializer {
    public static final TikTokLiveClient TIKTOK = new TikTokLiveClient();
    public static final YouTubeLiveClient YOUTUBE = new YouTubeLiveClient();
    public static final ExternalAlertClient EXTERNAL_WS = new ExternalAlertClient();

    private static volatile String cachedVersion;

    public static final boolean IS_DEV_BUILD = false;

    public static String getModVersion() {
        String v = cachedVersion;
        if (v == null) {
            v = FabricLoader.getInstance()
                .getModContainer("pylive")
                .map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("1.0.1");
            cachedVersion = v;
        }
        return v;
    }

    public static String getMinecraftVersion() {
        return FabricLoader.getInstance()
            .getModContainer("minecraft")
            .map(c -> c.getMetadata().getVersion().getFriendlyString())
            .orElse("1.21.11");
    }

    public static String getDisplayVersion() {
        String modVer = getModVersion();
        String mcVer = getMinecraftVersion();
        if (mcVer != null && !mcVer.isBlank() && modVer.contains(mcVer)) {
            return "Pre-release v" + modVer;
        }
        return "Pre-release v" + modVer + " " + mcVer;
    }

    private static final KeyMapping.Category KEY_CATEGORY =
        KeyMapping.Category.register(Identifier.fromNamespaceAndPath("pylive", "key_category"));

    private static KeyMapping openDashboardKey;
    private static KeyMapping dynamicIslandKey;
    private static KeyMapping toggleOverlayKey;
    private static KeyMapping skipSongKey;
    private static KeyMapping panicPauseKey;
    private static KeyMapping editLayoutKey;
    private static KeyMapping voiceDuckKey;

    @Override
    public void onInitializeClient() {
        final long t0 = System.nanoTime();
        PyLiveConfig.load();
        PyLiveHudOverlay.register();

        // Everything that touches disk/network/SSL runs off the main thread so game boot is not delayed.
        final PyLiveConfig initCfg = PyLiveConfig.get();
        Thread init = new Thread(() -> {
            long b0 = System.nanoTime();
            // Pure-Java TikTokLiveJava Jar-in-Jar active: no external Python/Node bridge installation needed
            if (initCfg.browserOverlays != null && !initCfg.browserOverlays.isEmpty()) {
                BrowserOverlayManager.syncAll(initCfg.browserOverlays);
            }
            TikTokProfileFetcher.refreshAsync(false);
            if (initCfg.wsOverlays != null && !initCfg.wsOverlays.isEmpty()) {
                EXTERNAL_WS.syncAll(initCfg.wsOverlays);
            }
            System.out.println("[PyLive] background init done in " + (System.nanoTime() - b0) / 1_000_000L + " ms");
        }, "PyLive-Init");
        init.setDaemon(true);
        init.start();

        // !pyreq / !pyskip / !pause / !unpause typed by the streamer in Minecraft chat
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> !YtDlpMusicManager.handleLocalChat(message));

        // Scrollable Live Chat HUD on Chat, Inventory, and other eligible screens (like Dynamic Island).
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (PyLiveNotchHud.isEligibleScreen(screen)) {
                ScreenMouseEvents.allowMouseScroll(screen).register((scr, mouseX, mouseY, horizontalAmount, verticalAmount) ->
                    !PyLiveHudOverlay.handleChatHudScroll(mouseX, mouseY, verticalAmount)
                );
            }
        });

        //? if >=26.2 {


        openDashboardKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(


        //?} else {


        /*openDashboardKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(*/


        //?}
            //? if >=26.3 {
            "key.pylive.open_dashboard", InputConstants.Type.KEYBOARD, InputConstants.KEY_J, KEY_CATEGORY
            //?} else {
            /*"key.pylive.open_dashboard", InputConstants.Type.KEYSYM, InputConstants.KEY_J, KEY_CATEGORY*/
            //?}
        ));
        //? if >=26.2 {

        dynamicIslandKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(

        //?} else {

        /*dynamicIslandKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(*/

        //?}
            //? if >=26.3 {
            "key.pylive.dynamic_island", InputConstants.Type.KEYBOARD, InputConstants.KEY_TAB, KEY_CATEGORY
            //?} else {
            /*"key.pylive.dynamic_island", InputConstants.Type.KEYSYM, InputConstants.KEY_TAB, KEY_CATEGORY*/
            //?}
        ));
        //? if >=26.2 {

        toggleOverlayKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(

        //?} else {

        /*toggleOverlayKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(*/

        //?}
            //? if >=26.3 {
            "key.pylive.toggle_overlay", InputConstants.Type.KEYBOARD, InputConstants.KEY_O, KEY_CATEGORY
            //?} else {
            /*"key.pylive.toggle_overlay", InputConstants.Type.KEYSYM, InputConstants.KEY_O, KEY_CATEGORY*/
            //?}
        ));
        //? if >=26.2 {

        skipSongKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(

        //?} else {

        /*skipSongKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(*/

        //?}
            //? if >=26.3 {
            "key.pylive.skip_song", InputConstants.Type.KEYBOARD, InputConstants.KEY_RBRACKET, KEY_CATEGORY
            //?} else {
            /*"key.pylive.skip_song", InputConstants.Type.KEYSYM, InputConstants.KEY_RBRACKET, KEY_CATEGORY*/
            //?}
        ));
        //? if >=26.2 {

        panicPauseKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(

        //?} else {

        /*panicPauseKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(*/

        //?}
            //? if >=26.3 {
            "key.pylive.panic_pause", InputConstants.Type.KEYBOARD, InputConstants.KEY_F8, KEY_CATEGORY
            //?} else {
            /*"key.pylive.panic_pause", InputConstants.Type.KEYSYM, InputConstants.KEY_F8, KEY_CATEGORY*/
            //?}
        ));
        //? if >=26.2 {

        editLayoutKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(

        //?} else {

        /*editLayoutKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(*/

        //?}
            //? if >=26.3 {
            "key.pylive.edit_layout", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, KEY_CATEGORY
            //?} else {
            /*"key.pylive.edit_layout", InputConstants.Type.KEYSYM, InputConstants.KEY_K, KEY_CATEGORY*/
            //?}
        ));

        //? if >=26.2 {
        voiceDuckKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
        //?} else {
        /*voiceDuckKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(*/
        //?}
            //? if >=26.3 {
            "key.pylive.voice_duck", InputConstants.Type.KEYBOARD, InputConstants.KEY_GRAVE, KEY_CATEGORY
            //?} else {
            /*"key.pylive.voice_duck", InputConstants.Type.KEYSYM, InputConstants.KEY_GRAVE, KEY_CATEGORY*/
            //?}
        ));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
            CommandTriggerManager.clearQueueOnWorldLeave()
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            AudioEnvironmentTracker.tick(client);
            VoiceDuckingManager.setHotkeyHeld(voiceDuckKey != null && voiceDuckKey.isDown());
            VoiceDuckingManager.tick();

            while (editLayoutKey.consumeClick()) {
                if (McUiCompat.getScreen(client) instanceof PyLiveLayoutEditorScreen) {
                    McUiCompat.setScreen(client, null);
                } else {
                    McUiCompat.setScreen(client, new PyLiveLayoutEditorScreen(McUiCompat.getScreen(client)));
                }
            }
            while (openDashboardKey.consumeClick()) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_CLICK);
                PyLiveHudOverlay.setDynamicIslandOpen(false);
                if (McUiCompat.getScreen(client) instanceof PyLiveDashboardScreen) {
                    McUiCompat.setScreen(client, null);
                } else {
                    McUiCompat.setScreen(client, new PyLiveDashboardScreen(TIKTOK, YOUTUBE));
                }
            }

            PyLiveConfig cfg = PyLiveConfig.get();
            while (dynamicIslandKey.consumeClick()) {
                if (cfg.dynamicIslandEnabled) {
                    PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                    net.minecraft.client.gui.screens.Screen cur = McUiCompat.getScreen(client);
                    if (cur instanceof PyLiveTabDrawerScreen) {
                        cur.onClose();
                    } else if (!(cur instanceof PyLiveDashboardScreen)) {
                        McUiCompat.setScreen(client, new PyLiveTabDrawerScreen(cur));
                    }
                }
            }



            while (toggleOverlayKey.consumeClick()) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                PyLiveHudOverlay.toggleVisibility();
            }
            while (skipSongKey.consumeClick()) {
                YtDlpMusicManager.skipCurrent();
            }
            while (panicPauseKey.consumeClick()) {
                PyLiveSoundManager.play(PyLiveSoundManager.UI_TOGGLE);
                CommandTriggerManager.togglePanicPause();
            }

            StreamEventBus.drain(32, ev -> {
                LiveSessionStats.recordEvent(ev);
                PyLiveHudOverlay.pushEvent(ev);
                YtDlpMusicManager.handleChatCommand(ev);
                YtDlpMusicManager.handleGiftEvent(ev);
                CommandTriggerManager.handleEvent(ev);
                switch (ev.type()) {
                    case CHAT -> { if (cfg.showChatEvents) PyLiveSoundManager.play(PyLiveSoundManager.EVENT_CHAT); }
                    case FOLLOW -> { if (cfg.showFollowEvents) PyLiveSoundManager.play(PyLiveSoundManager.EVENT_FOLLOW); }
                    case JOIN -> { if (cfg.showJoinEvents) PyLiveSoundManager.play(PyLiveSoundManager.EVENT_JOIN); }
                    case SHARE -> { if (cfg.showShareEvents) PyLiveSoundManager.play(PyLiveSoundManager.EVENT_SHARE); }
                    case GIFT -> PyLiveSoundManager.play(
                        cfg.giftDisplayMode == PyLiveConfig.GiftDisplayMode.COMBO_CARD
                            ? PyLiveSoundManager.EVENT_GIFT_COMBO
                            : PyLiveSoundManager.EVENT_GIFT
                    );
                    case DONATION -> PyLiveSoundManager.play(PyLiveSoundManager.EVENT_GIFT_COMBO);
                    default -> {}
                }
            });

            CommandTriggerManager.tick();
        });

        System.out.println("[PyLive] v" + getModVersion() + " main-thread init took " + (System.nanoTime() - t0) / 1_000_000L + " ms");
    }
}
