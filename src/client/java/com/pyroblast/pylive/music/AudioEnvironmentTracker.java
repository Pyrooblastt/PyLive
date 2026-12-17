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

import com.pyroblast.pylive.util.McUiCompat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Samples the player's environment on the client tick thread (never on the audio thread)
 * and forwards smoothed acoustic parameters to YtDlpMusicManager's PCM DSP pipeline.
 */
public final class AudioEnvironmentTracker {
    private static final double MAX_RAY_DIST = 32.0;

    // 10-ray omnidirectional probe (6 cardinal + 4 upward diagonals) for cave room-size estimation
    private static final Vec3[] RAY_DIRS = {
        new Vec3(1, 0, 0),
        new Vec3(-1, 0, 0),
        new Vec3(0, 0, 1),
        new Vec3(0, 0, -1),
        new Vec3(0, 1, 0),
        new Vec3(0, -1, 0),
        new Vec3(0.65, 0.55, 0.52).normalize(),
        new Vec3(-0.65, 0.55, 0.52).normalize(),
        new Vec3(0.65, 0.55, -0.52).normalize(),
        new Vec3(-0.65, 0.55, -0.52).normalize()
    };

    private static int tickCounter = 0;
    private static float cachedRoomSize = 0.65f;
    private static boolean cachedStoneEnclosed = false;
    private static int lastHurtTime = 0;
    private static int damageDuckTicks = 0;
    private static int thunderDuckTicks = 0;

    private static boolean skyFlashSearched = false;
    private static java.lang.reflect.Method skyFlashMethod = null;

    private static int readSkyFlashTime(ClientLevel level) {
        if (!skyFlashSearched) {
            skyFlashSearched = true;
            try {
                java.lang.reflect.Method m = ClientLevel.class.getDeclaredMethod("getSkyFlashTime");
                m.setAccessible(true);
                skyFlashMethod = m;
            } catch (Throwable ignored) {}
        }
        if (skyFlashMethod != null) {
            try {
                Object r = skyFlashMethod.invoke(level);
                if (r instanceof Integer i) return i;
            } catch (Throwable ignored) {
                skyFlashMethod = null;
            }
        }
        return 0;
    }

    private AudioEnvironmentTracker() {}

    public static void tick(Minecraft client) {
        if (client == null) return;
        var screen = McUiCompat.getScreen(client);
        boolean isDeathScreen = screen instanceof DeathScreen;
        boolean menuOpen = screen != null && !isDeathScreen;

        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (player == null || level == null) {
            lastHurtTime = 0;
            damageDuckTicks = 0;
            thunderDuckTicks = 0;
            YtDlpMusicManager.updatePlayerEnvironment(
                false, false, menuOpen,
                0f, cachedRoomSize,
                false, false, 0f, false,
                false, false,
                false, false,
                0, isDeathScreen, false
            );
            return;
        }

        tickCounter++;
        boolean underwater = player.isUnderWater();
        boolean sleeping = player.isSleeping();
        boolean inLava = player.isInLava();
        boolean inPowderSnow = player.isInPowderSnow || player.getTicksFrozen() > 0;
        boolean dead = player.isDeadOrDying() || isDeathScreen;

        // Low health: <= 3 hearts (6.0 HP), scales smoothly from 0..1
        float hp = player.getHealth();
        float lowHealth = (!dead && hp > 0f && hp <= 6.0f)
            ? Math.clamp((6.5f - hp) / 5.5f, 0.25f, 1.0f)
            : 0f;

        // Damage / explosion spike: ~300 ms duck (6 ticks at 20 TPS)
        int hurtTime = player.hurtTime;
        if (hurtTime > lastHurtTime && hurtTime > 0) {
            damageDuckTicks = 6;
        } else if (damageDuckTicks > 0) {
            damageDuckTicks--;
        }
        lastHurtTime = hurtTime;
        boolean damageDuck = damageDuckTicks > 0;

        // Potion effects
        boolean nausea = player.hasEffect(MobEffects.NAUSEA);
        boolean darkVision = player.hasEffect(MobEffects.BLINDNESS) || player.hasEffect(MobEffects.DARKNESS);

        // Eye position & cave detection
        Vec3 eyeVec = player.getEyePosition();
        BlockPos eyePos = BlockPos.containing(eyeVec);
        int skyLight = level.getBrightness(LightLayer.SKY, eyePos);
        boolean canSeeSky = level.canSeeSky(eyePos);
        double eyeY = eyeVec.y;

        // Dimension type: 0 = Overworld/other, 1 = Nether, 2 = The End
        int dimensionType = 0;
        if (level.dimension() == Level.NETHER) {
            dimensionType = 1;
        } else if (level.dimension() == Level.END) {
            dimensionType = 2;
        }

        // Raycast enclosure & stone material every 5 ticks whenever under a roof with low sky light
        if (dimensionType == 0 && !canSeeSky && skyLight <= 6 && (tickCounter % 5 == 0)) {
            double totalDist = 0.0;
            int solidHits = 0;
            int caveMatHits = 0;
            for (Vec3 dir : RAY_DIRS) {
                Vec3 end = eyeVec.add(dir.scale(MAX_RAY_DIST));
                BlockHitResult hit = level.clip(new ClipContext(
                    eyeVec, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player
                ));
                if (hit.getType() == HitResult.Type.BLOCK) {
                    double d = hit.getLocation().distanceTo(eyeVec);
                    totalDist += d;
                    if (d <= 22.0) solidHits++;
                    String bId = level.getBlockState(hit.getBlockPos()).getBlock().getDescriptionId().toLowerCase(java.util.Locale.ROOT);
                    if (bId.contains("stone") || bId.contains("deepslate") || bId.contains("tuff")
                        || bId.contains("andesite") || bId.contains("diorite") || bId.contains("granite")
                        || bId.contains("dripstone") || bId.contains("calcite") || bId.contains("ore")
                        || bId.contains("gravel") || bId.contains("sculk") || bId.contains("moss")
                        || bId.contains("terracotta") || bId.contains("basalt") || bId.contains("netherrack")) {
                        caveMatHits++;
                    }
                } else {
                    totalDist += MAX_RAY_DIST;
                }
            }
            cachedStoneEnclosed = (solidHits >= 4 && caveMatHits >= 2);
            float avgDist = (float) (totalDist / RAY_DIRS.length);
            float measured = Math.clamp((avgDist - 1.5f) / 20.0f, 0.35f, 1.0f);
            cachedRoomSize += (measured - cachedRoomSize) * 0.55f;
        } else if (canSeeSky || skyLight > 6) {
            cachedStoneEnclosed = false;
        }

        float caveScore = 0f;
        if (dimensionType == 0) {
            Holder<Biome> biome = level.getBiome(eyePos);
            boolean caveBiome = biome.is(Biomes.LUSH_CAVES)
                || biome.is(Biomes.DRIPSTONE_CAVES)
                || biome.is(Biomes.DEEP_DARK);
            if (caveBiome) {
                caveScore = 1.0f;
            } else if (!canSeeSky && skyLight <= 5 && (eyeY < 62.0 || cachedStoneEnclosed)) {
                float lightFactor = skyLight == 0 ? 1.0f
                    : (skyLight <= 2 ? 0.92f : (skyLight <= 4 ? 0.80f : 0.65f));
                float depthFactor = cachedStoneEnclosed ? 1.0f
                    : Math.clamp((float) ((64.0 - eyeY) / 14.0), 0.72f, 1.0f);
                caveScore = Math.clamp(depthFactor * lightFactor, 0.55f, 1.0f);
            }
        }

        // Weather: rain darkening & lightning flash duck
        boolean raining = (dimensionType == 0) && level.isRaining() && (canSeeSky || skyLight >= 10);
        if (readSkyFlashTime(level) > 0) {
            thunderDuckTicks = 7; // ~350 ms
        } else if (thunderDuckTicks > 0) {
            thunderDuckTicks--;
        }
        boolean thunderDuck = thunderDuckTicks > 0;

        // Elytra flight or high-altitude open air
        boolean elytraOrHigh = player.isFallFlying()
            || (dimensionType == 0 && eyeY > 140.0 && canSeeSky);

        YtDlpMusicManager.updatePlayerEnvironment(
            underwater, sleeping, menuOpen,
            caveScore, cachedRoomSize,
            inLava, inPowderSnow, lowHealth, damageDuck,
            nausea, darkVision,
            raining, thunderDuck,
            dimensionType, dead, elytraOrHigh
        );
    }
}
