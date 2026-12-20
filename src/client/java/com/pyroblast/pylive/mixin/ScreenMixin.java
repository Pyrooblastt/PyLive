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
package com.pyroblast.pylive.mixin;

import com.pyroblast.pylive.ui.PyLiveHudOverlay;
import com.pyroblast.pylive.ui.PyLiveNotchHud;
import net.minecraft.client.Minecraft;
//? if >=26.2 {
import net.minecraft.client.gui.GuiGraphicsExtractor;
//?} else {
/*import net.minecraft.client.gui.GuiGraphics;*/
//?}
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Renders PyLive's Live Chat HUD and Dynamic Island on top of all eligible in-game screens
 * (Chat, Inventory, Chest, Crafting, Pause, etc.) so chat stays readable while managing inventory.
 * Mouse scrolls on the Live Chat HUD are intercepted via Fabric API ScreenMouseEvents in PyLiveClient.
 */
@Mixin(Screen.class)
public abstract class ScreenMixin {
    //? if >=26.2 {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void pylive$renderOverlaysOnScreen(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.font == null || mc.player == null) return;
        Screen self = (Screen) (Object) this;
        if (PyLiveNotchHud.isEligibleScreen(self)) {
            PyLiveHudOverlay.renderChatHudInChatScreen(g, mc.font, mouseX, mouseY);
        }
        PyLiveNotchHud.renderOnScreen(g, self, mc.font, mouseX, mouseY);
        PyLiveHudOverlay.renderRespawnWaitBadge(g, mc.font);
    }
    //?} else {
    /*@Inject(method = "render", at = @At("TAIL"))
    private void pylive$renderOverlaysOnScreen(GuiGraphics g, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.font == null || mc.player == null) return;
        Screen self = (Screen) (Object) this;
        if (PyLiveNotchHud.isEligibleScreen(self)) {
            PyLiveHudOverlay.renderChatHudInChatScreen(g, mc.font, mouseX, mouseY);
        }
        PyLiveNotchHud.renderOnScreen(g, self, mc.font, mouseX, mouseY);
        PyLiveHudOverlay.renderRespawnWaitBadge(g, mc.font);
    }*/
    //?}
}
