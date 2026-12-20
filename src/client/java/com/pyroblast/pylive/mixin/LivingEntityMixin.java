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

import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * Protects PyroEvent Guardian companions (White Fox & Healing Allay):
 * - Immune to fall damage, fire/lava damage, and suffocation/in-wall/cramming damage.
 * - Immune to player attacks when friendly (cannot be accidentally hit by the player).
 * - Clears held equipment (e.g. Fox's Netherite Sword / Allay's Golden Apple) right before death
 *   so vanilla Fox.dropAllDeathLoot never drops the sword.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "hurtServer", at = @At("HEAD"), cancellable = true)
    private void pylive$guardianHazardImmunity(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        //? if >=26.2 {
        Set<String> tags = self.entityTags();
        //?} else {
        /*Set<String> tags = self.getTags();*/
        //?}
        if (!tags.contains("pylive_guardian")) return;

        // Friendly guardians cannot be damaged by the player
        if (!tags.contains("pylive_betrayed")
            && (source.getEntity() instanceof Player || source.getDirectEntity() instanceof Player)) {
            cir.setReturnValue(false);
            return;
        }

        if (source.is(DamageTypeTags.IS_FALL)
            || source.is(DamageTypeTags.IS_FIRE)
            || source.is(DamageTypes.IN_WALL)
            || source.is(DamageTypes.CRAMMING)) {
            if (source.is(DamageTypeTags.IS_FIRE)) {
                self.clearFire();
            }
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "die", at = @At("HEAD"))
    private void pylive$clearGuardianEquipmentOnDeath(DamageSource source, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        //? if >=26.2 {
        if (!self.entityTags().contains("pylive_guardian")) return;
        //?} else {
        /*if (!self.getTags().contains("pylive_guardian")) return;*/
        //?}
        self.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        self.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
    }
}
