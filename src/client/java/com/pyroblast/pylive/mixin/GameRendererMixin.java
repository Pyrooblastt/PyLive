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

import com.pyroblast.pylive.ui.DynamicGlImageRenderer;
import com.pyroblast.pylive.ui.GlassThemeRenderer;
import com.pyroblast.pylive.ui.WorldLyricsRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Multi-version Mixin for Minecraft 1.21.11, 26.2, and 26.3.
 * - After LevelRenderer.render(): render true 3D world-space floating lyrics.
 * - Before GuiRenderer.render(): capture live framebuffer, run GPU Gaussian blur, and draw queued glass panels.
 * - After GuiRenderer.render(): draw queued rounded/circular dynamic images (YouTube cover art,
 *   TikTok chat stickers, and streamer circular avatar).
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    //? if >=26.3 {
    @Inject(
        method = "renderLevel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZZ)V",
            shift = At.Shift.AFTER
        )
    )
    private void pylive$afterLevelWorldLyrics(CallbackInfo ci) {
        WorldLyricsRenderer.renderWorldLyrics();
    }

    @ModifyArg(
        method = "renderLevel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"
        ),
        require = 0
    )
    private Matrix4f pylive$captureWorldProjection(Matrix4f projection) {
        WorldLyricsRenderer.captureWorldProjection(projection);
        return projection;
    }

    @Inject(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V")
    )
    private void pylive$renderQueuedGlassBeforeGui(CallbackInfo ci) {
        GlassThemeRenderer.flushQueuedGlass();
    }

    @Inject(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V", shift = At.Shift.AFTER)
    )
    private void pylive$renderQueuedImagesAfterGui(CallbackInfo ci) {
        DynamicGlImageRenderer.flushQueuedImages();
    }
    //?} else if >=26.2 {
    /*@Inject(
        method = "renderLevel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lorg/joml/Matrix4fc;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V",
            shift = At.Shift.AFTER
        )
    )
    private void pylive$afterLevelWorldLyrics(CallbackInfo ci) {
        WorldLyricsRenderer.renderWorldLyrics();
    }

    @ModifyArg(
        method = "renderLevel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"
        ),
        require = 0
    )
    private Matrix4f pylive$captureWorldProjection(Matrix4f projection) {
        WorldLyricsRenderer.captureWorldProjection(projection);
        return projection;
    }

    @Inject(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V")
    )
    private void pylive$renderQueuedGlassBeforeGui(CallbackInfo ci) {
        GlassThemeRenderer.flushQueuedGlass();
    }

    @Inject(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render()V", shift = At.Shift.AFTER)
    )
    private void pylive$renderQueuedImagesAfterGui(CallbackInfo ci) {
        DynamicGlImageRenderer.flushQueuedImages();
    }*/
    //?} else {
    /*@Inject(
        method = "renderLevel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;renderLevel(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lnet/minecraft/client/DeltaTracker;ZLnet/minecraft/client/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;Lorg/joml/Vector4f;Z)V",
            shift = At.Shift.AFTER
        )
    )
    private void pylive$afterLevelWorldLyrics(CallbackInfo ci) {
        WorldLyricsRenderer.renderWorldLyrics();
    }

    @ModifyArg(
        method = "renderLevel",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/PerspectiveProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"
        ),
        require = 0
    )
    private Matrix4f pylive$captureWorldProjection(Matrix4f projection) {
        WorldLyricsRenderer.captureWorldProjection(projection);
        return projection;
    }

    @Inject(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V")
    )
    private void pylive$renderQueuedGlassBeforeGui(CallbackInfo ci) {
        GlassThemeRenderer.flushQueuedGlass();
    }

    @Inject(
        method = "render",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V", shift = At.Shift.AFTER)
    )
    private void pylive$renderQueuedImagesAfterGui(CallbackInfo ci) {
        DynamicGlImageRenderer.flushQueuedImages();
    }*/
    //?}
}
