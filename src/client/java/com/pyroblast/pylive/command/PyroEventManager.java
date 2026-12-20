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
package com.pyroblast.pylive.command;

import com.pyroblast.pylive.stream.StreamEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import com.mojang.math.Transformation;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.animal.fox.Fox;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Native Singleplayer / IntegratedServer engine for PyroEvent livestream interactions.
 * Automatically inactive on Multiplayer servers (only works when IntegratedServer is running).
 *
 * Supported PyroEvents:
 *  - MLG          : Teleport +150 blocks with Water Bucket, restore original item after 4s grounded.
 *  - ITEMS        : Rob 1 item (main hand -> hotbar -> bag -> offhand -> armor), locked drop 30s + combo.
 *  - FROST        : Slowness II (6s) + Freeze damage (4s) + frost popup & sound.
 *  - BLADE_RAIN   : Anime nether-portal barrage (15 weapons/sec for 3s, dodge/shield/cover).
 *  - FOLLOW_RAIN  : 5s random item rain above player with cycling colored title popup.
 *  - WHITE_FOX    : Snow Fox guardian wielding Netherite Sword + Evoker Fangs attack vs hostile mobs.
 *  - HEAL_ALLAY   : Allay healer following player, healing 0.5 heart (1 HP) every 3s when nearby.
 *  - BETRAYAL     : 30s betrayal turning Foxes & Allays hostile (chasing player anywhere; Allay slows + deals 1 HP/3s).
 *  - RANDOM_CHEST : Replaces the block directly in front of player with a particle-animated mixed loot chest.
 */
public final class PyroEventManager {
    private static final Random RNG = new Random();

    private static final int MAX_COMPANION_FOXES = 8;
    private static final int MAX_COMPANION_ALLAYS = 8;
    private static final int BETRAYAL_DURATION_TICKS = 30 * 20; // 30 seconds
    private static final double WHITE_FOX_MAX_HP = 100.0; // 50 hearts
    private static final double HEAL_ALLAY_MAX_HP = 40.0; // 20 hearts
    private static final String TAG_GUARDIAN = "pylive_guardian";
    private static final String TAG_FOX = "pylive_fox";
    private static final String TAG_ALLAY = "pylive_allay";
    private static final String TAG_OWNER_PREFIX = "pylive_owner:";
    private static final String TAG_GIFTER_PREFIX = "pylive_gifter:";
    private static final String TAG_WARDEN = "pylive_warden";
    private static final String TAG_BETRAYED = "pylive_betrayed";
    private static final double WHITE_FOX_ATTACK_DMG = 14.0;
    private static volatile boolean wardenReflectSearched = false;
    private static Method wardenIncreaseAngerMethod = null;
    private static Method wardenSetAttackTargetMethod = null;

    private static final String[] RAINBOW_CODES = {
        "§e", "§6", "§a", "§b", "§d", "§c", "§f", "§9", "§5", "§2"
    };

    private static final Item[] FOLLOW_RAIN_POOL = {
        Items.COOKED_BEEF, Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE,
        Items.ENDER_PEARL, Items.DIAMOND, Items.EMERALD, Items.IRON_INGOT,
        Items.GOLD_INGOT, Items.BREAD, Items.BAKED_POTATO, Items.CAKE,
        Items.COOKED_PORKCHOP, Items.APPLE
    };

    private static final Item[] CHEST_GEAR_POOL = {
        Items.GOLDEN_SWORD, Items.GOLDEN_AXE, Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_BOOTS,
        Items.IRON_SWORD, Items.IRON_AXE, Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS,
        Items.DIAMOND_SWORD, Items.DIAMOND_AXE, Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS,
        Items.NETHERITE_SWORD, Items.NETHERITE_AXE, Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS
    };

    private record PendingPyroEvent(String eventKey, String nickname, String customPopup) {}

    private static final class MlgState {
        ItemStack savedItem;
        int groundedTicks;
        int checkAccumulator;
    }

    private static final class RobbedItemEntry {
        final UUID entityUuid;
        final ServerLevel level;
        int ticksLeft;

        RobbedItemEntry(UUID entityUuid, ServerLevel level, int ticksLeft) {
            this.entityUuid = entityUuid;
            this.level = level;
            this.ticksLeft = ticksLeft;
        }
    }

    private static final class ItemsComboState {
        String lastNickname = "";
        long lastTimeMs = 0L;
        int count = 0;
    }

    private static final class FollowRainState {
        String nickname;
        int ticksLeft;
        int dropAccum;
        int titleAccum;
    }

    private static final class GuardianMob {
        final UUID entityUuid;
        final UUID ownerPlayerUuid;
        final String gifterName;
        final boolean isFox; // true = White Fox, false = Healing Allay
        int actionCooldown;
        int betrayalTicksLeft;
        boolean wasBetrayed;

        GuardianMob(UUID entityUuid, UUID ownerPlayerUuid, String gifterName, boolean isFox) {
            this.entityUuid = entityUuid;
            this.ownerPlayerUuid = ownerPlayerUuid;
            this.gifterName = gifterName;
            this.isFox = isFox;
            this.actionCooldown = 20;
            this.betrayalTicksLeft = 0;
            this.wasBetrayed = false;
        }
    }

    private static final class RollingChest {
        final ServerLevel level;
        final BlockPos pos;
        final Direction facing;
        final UUID playerUuid;
        final String nickname;
        int ticksElapsed;
        int blockStage;

        RollingChest(ServerLevel level, BlockPos pos, Direction facing, UUID playerUuid, String nickname) {
            this.level = level;
            this.pos = pos;
            this.facing = facing;
            this.playerUuid = playerUuid;
            this.nickname = nickname;
            this.ticksElapsed = 0;
            this.blockStage = 0;
        }
    }

    private static final class ChestAnim {
        final ServerLevel level;
        final BlockPos pos;
        int ticksLeft;

        ChestAnim(ServerLevel level, BlockPos pos, int ticksLeft) {
            this.level = level;
            this.pos = pos;
            this.ticksLeft = ticksLeft;
        }
    }

    // ==================== BLADE RAIN TUNABLE OPTIONS ====================
    private static final float  BLADE_DAMAGE_HP         = 4.0f;  // 2 hearts per hit (bypasses i-frames)
    private static final double BLADE_FIRE_RATE_PER_SEC = 15.0;  // 15 items/sec per portal
    private static final int    BLADE_DURATION_TICKS    = 60;    // 3 seconds active firing
    private static final int    BLADE_ANIM_TICKS        = 8;     // grow/shrink ticks
    private static final double BLADE_SPEED_PER_TICK    = 2.0;   // ~2 blocks/tick
    private static final double BLADE_PORTAL_HEIGHT     = 10.0;  // 10 blocks above player
    private static final double BLADE_PORTAL_FORWARD    = 5.0;   // 5 blocks in front of player
    private static final double BLADE_SLOT_SPACING      = 1.5;   // 1.5 blocks between adjacent portals
    private static final int    BLADE_PER_ROW           = 7;     // max 7 portals per row before new row +1.5 up
    private static final int    BLADE_STUCK_TICKS       = 60;    // 3 seconds stuck in solid block
    private static final int    BLADE_MAX_PORTALS       = 10;    // max concurrent portals (extras queued)
    private static final double BLADE_SPREAD            = 0.10;  // slight aim spread (non-homing)

    private static final class BladePortal {
        final ServerLevel level;
        final UUID ownerUuid;
        final UUID displayUuid;
        final Vec3 pos;
        int ageTicks = 0;
        double fireAccum = 0.0;
        BladePortal(ServerLevel level, UUID ownerUuid, UUID displayUuid, Vec3 pos) {
            this.level = level;
            this.ownerUuid = ownerUuid;
            this.displayUuid = displayUuid;
            this.pos = pos;
        }
    }

    private static final class BladeProjectile {
        final ServerLevel level;
        final UUID ownerUuid;
        final UUID displayUuid;
        Vec3 pos;
        Vec3 vel;
        boolean stuck = false;
        boolean deflected = false;
        int ticksLeft = 80;
        BladeProjectile(ServerLevel level, UUID ownerUuid, UUID displayUuid, Vec3 pos, Vec3 vel) {
            this.level = level;
            this.ownerUuid = ownerUuid;
            this.displayUuid = displayUuid;
            this.pos = pos;
            this.vel = vel;
        }
    }

    private static final Queue<String> BLADE_PORTAL_QUEUE = new ConcurrentLinkedQueue<>();
    private static final List<BladePortal> BLADE_PORTALS = new ArrayList<>();
    private static final List<BladeProjectile> BLADE_PROJECTILES = new ArrayList<>();
    private static Method displaySetBlockStateMethod;
    private static Method displaySetItemStackMethod;
    private static Method displaySetTransformationMethod;
    private static boolean displayReflectInit = false;

    private static final String[] PYRO_RANDOM_KEYS = {
        "MLG", "ITEMS", "FROST", "FOLLOW_RAIN", "WHITE_FOX", "HEAL_ALLAY", "BETRAYAL", "RANDOM_CHEST", "BLADE_RAIN", "TOTEM"
    };
    private static final String[] PYRO_RANDOM_LABELS = {
        "MLG Water Bucket", "Items Robbery", "Frost Freeze", "Items Rain",
        "White Fox Guardian", "Healing Allay", "Betrayal", "Random Chest", "Hujan Seribu Bilah", "Totem of Undying"
    };

    private static final class PyroRandomState {
        final UUID ownerUuid;
        final String nickname;
        int round = 1;       // 1..3
        int phase = 0;       // 0 = 2s gacha spin (40 ticks), 1 = 5s wait (100 ticks)
        int timer = 40;
        int spinIdx = 0;
        PyroRandomState(UUID ownerUuid, String nickname) {
            this.ownerUuid = ownerUuid;
            this.nickname = nickname;
            this.spinIdx = RNG.nextInt(PYRO_RANDOM_KEYS.length);
        }
    }

    private static final List<PyroRandomState> PYRO_RANDOM_STATES = new ArrayList<>();

    private static final Queue<PendingPyroEvent> PENDING = new ConcurrentLinkedQueue<>();
    private static final Map<UUID, MlgState> MLG_STATES = new ConcurrentHashMap<>();
    private static final Map<UUID, ItemsComboState> ITEMS_COMBOS = new ConcurrentHashMap<>();
    private static final List<RobbedItemEntry> ROBBED_ITEMS = new ArrayList<>();
    private static final Map<UUID, Integer> FROST_TICKS = new ConcurrentHashMap<>();
    private static final Map<UUID, FollowRainState> FOLLOW_RAINS = new ConcurrentHashMap<>();
    private static final List<GuardianMob> GUARDIANS = new ArrayList<>();
    private static final List<RollingChest> ROLLING_CHESTS = new ArrayList<>();
    private static final List<ChestAnim> CHEST_ANIMS = new ArrayList<>();
    private static int tickCounter = 0;

    private static volatile boolean foxVariantMethodSearched = false;
    private static Method foxSetVariantMethod = null;

    private PyroEventManager() {}

    public static void enqueue(String eventKey, StreamEvent ev, String customPopup) {
        String key = (eventKey == null || eventKey.isBlank()) ? "MLG" : eventKey.trim().toUpperCase(Locale.ROOT);
        String nick = (ev != null && ev.nickname() != null && !ev.nickname().isBlank())
            ? ev.nickname().trim()
            : ((ev != null && ev.username() != null && !ev.username().isBlank()) ? ev.username().trim() : "Viewer");
        nick = nick.replaceAll("§.", "").replace('\n', ' ').replace('\r', ' ');
        if (nick.length() > 32) nick = nick.substring(0, 32);
        PENDING.offer(new PendingPyroEvent(key, nick, customPopup == null ? "" : customPopup.trim()));
    }

    public static void clearOnWorldLeave() {
        PENDING.clear();
        MLG_STATES.clear();
        ITEMS_COMBOS.clear();
        ROBBED_ITEMS.clear();
        FROST_TICKS.clear();
        FOLLOW_RAINS.clear();
        GUARDIANS.clear();
        ROLLING_CHESTS.clear();
        CHEST_ANIMS.clear();
        BLADE_PORTAL_QUEUE.clear();
        BLADE_PORTALS.clear();
        BLADE_PROJECTILES.clear();
        PYRO_RANDOM_STATES.clear();
        tickCounter = 0;
    }

    /** Number of incoming PyroEvents currently waiting in the pending queue. */
    public static int getPendingCount() {
        return PENDING.size();
    }

    /** Called every client tick from CommandTriggerManager.tick(). Only executes in Singleplayer. */
    public static void tick() {
        tick(false);
    }

    /**
     * Client tick bridge into IntegratedServer.
     * When holdPendingWhileDead is true, incoming events stay safely in PENDING (WAIT status)
     * until the player respawns, while active server timers still update cleanly.
     */
    public static void tick(boolean holdPendingWhileDead) {
        Minecraft mc = Minecraft.getInstance();
        if (CommandTriggerManager.isMenuPaused(mc)) return;
        IntegratedServer server = mc.getSingleplayerServer();
        if (server == null) {
            // Multiplayer server: PyroEvents are Singleplayer-only; drop pending events cleanly.
            if (!PENDING.isEmpty()) PENDING.clear();
            return;
        }
        if (mc.player == null) return;
        final UUID localPlayerUuid = mc.player.getUUID();

        List<PendingPyroEvent> batch = null;
        if (!holdPendingWhileDead) {
            PendingPyroEvent pe;
            while ((pe = PENDING.poll()) != null) {
                if (batch == null) batch = new ArrayList<>(4);
                batch.add(pe);
            }
        }

        final List<PendingPyroEvent> toRun = batch;
        server.execute(() -> {
            try {
                ServerPlayer player = server.getPlayerList().getPlayer(localPlayerUuid);
                if (player == null) {
                    if (toRun != null) PENDING.addAll(toRun);
                    return;
                }

                if (toRun != null) {
                    for (PendingPyroEvent e : toRun) {
                        executeEvent(server, player, e);
                    }
                }
                tickServerStates(server, player);
            } catch (Throwable t) {
                System.err.println("[PyLive] PyroEvent tick error: " + t.getMessage());
            }
        });
    }

    private static void executeEvent(IntegratedServer server, ServerPlayer player, PendingPyroEvent e) {
        if (!player.isAlive() || player.isDeadOrDying()) {
            // Race-condition safety: re-queue event so zero incoming gifts are ever lost while dead
            PENDING.offer(e);
            return;
        }
        ServerLevel level = player.level();
        switch (e.eventKey()) {
            case "MLG" -> triggerMlg(level, player, e.nickname());
            case "ITEMS" -> triggerItemsRobbery(level, player, e.nickname());
            case "FROST" -> triggerFrost(level, player, e.nickname());
            case "FOLLOW_RAIN" -> triggerFollowRain(level, player, e.nickname());
            case "WHITE_FOX" -> triggerWhiteFox(level, player, e.nickname(), false);
            case "HEAL_ALLAY" -> triggerHealAllay(level, player, e.nickname(), false);
            case "BETRAYAL" -> triggerBetrayal(server, level, player, e.nickname());
            case "RANDOM_CHEST" -> triggerRandomChest(level, player, e.nickname());
            case "BLADE_RAIN" -> triggerBladeRain(level, player, e.nickname());
            case "TOTEM" -> triggerTotem(level, player, e.nickname());
            case "METEOR" -> triggerMeteor(level, player, e.nickname(), 1);
            case "METEOR_5" -> triggerMeteor(level, player, e.nickname(), 5);
            case "LASER" -> triggerLaser(level, player, e.nickname(), false);
            case "SUPER_LASER" -> triggerLaser(level, player, e.nickname(), true);
            case "SPAWN_CREEPER" -> triggerNamedMob(level, player, e.nickname(), "creeper", 2.5, 0.2);
            case "SPAWN_WARDEN" -> triggerNamedMob(level, player, e.nickname(), "warden", 4.0, 0.2);
            case "SPAWN_BLAZE" -> triggerNamedMob(level, player, e.nickname(), "blaze", 2.5, 1.5);
            case "SPAWN_GHAST" -> triggerNamedMob(level, player, e.nickname(), "ghast", 0.0, 6.0);
            case "PYRO_RANDOM" -> triggerPyroRandom(level, player, e.nickname());
            default -> triggerMlg(level, player, e.nickname());
        }
        if (!e.customPopup().isBlank()) {
            player.sendSystemMessage(Component.literal(e.customPopup()));
        }
    }

    // ==================== 1. MLG WATER BUCKET ====================

    private static void triggerMlg(ServerLevel level, ServerPlayer p, String nick) {
        UUID u = p.getUUID();
        if (MLG_STATES.containsKey(u)) return;
        GameType gm = p.gameMode.getGameModeForPlayer();
        if (gm != GameType.SURVIVAL && gm != GameType.ADVENTURE) return;
        if (level.dimension() == Level.NETHER) return;

        MlgState st = new MlgState();
        st.savedItem = p.getMainHandItem().copy();
        st.groundedTicks = 0;
        st.checkAccumulator = 0;
        MLG_STATES.put(u, st);

        double targetY = Math.min(p.getY() + 150.0, 319.0);
        p.teleportTo(level, p.getX(), targetY, p.getZ(), Set.of(), p.getYRot(), p.getXRot(), false);
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WATER_BUCKET));

        sendTitle(p, "§b§lMLG", "§9" + nick + " §7· Water Bucket Challenge", 5, 60, 10);
        playSound(level, p, "entity.wither.spawn", 0.6f, 1.0f);
        playSound(level, p, "item.trident.thunder", 1.0f, 1.0f);
    }

    private static void restoreMlg(ServerPlayer p, boolean died) {
        MlgState st = MLG_STATES.remove(p.getUUID());
        if (st == null) return;
        ItemStack saved = (st.savedItem == null) ? ItemStack.EMPTY : st.savedItem;

        if (died) {
            // Remove water bucket/bucket from inventory and drop saved item at death location
            removeOneBucket(p);
            if (!saved.isEmpty()) {
                ItemEntity drop = new ItemEntity(p.level(), p.getX(), p.getY(), p.getZ(), saved.copy());
                p.level().addFreshEntity(drop);
            }
            return;
        }

        ItemStack main = p.getMainHandItem();
        if (main.is(Items.WATER_BUCKET) || main.is(Items.BUCKET)) {
            p.setItemInHand(InteractionHand.MAIN_HAND, saved.copy());
        } else {
            removeOneBucket(p);
            if (!saved.isEmpty()) {
                if (!p.getInventory().add(saved.copy())) {
                    p.level().addFreshEntity(new ItemEntity(p.level(), p.getX(), p.getY(), p.getZ(), saved.copy()));
                }
            }
        }
        playSound(p.level(), p, "entity.player.levelup", 1.0f, 1.0f);
    }

    private static void removeOneBucket(ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s.is(Items.WATER_BUCKET) || s.is(Items.BUCKET)) {
                s.shrink(1);
                if (s.isEmpty()) p.getInventory().setItem(i, ItemStack.EMPTY);
                return;
            }
        }
    }

    // ==================== 2. ITEMS ROBBERY ====================

    private static void triggerItemsRobbery(ServerLevel level, ServerPlayer p, String nick) {
        ItemStack taken = extractOneItemFromPlayer(p);
        if (taken.isEmpty()) return;

        ItemEntity drop = new ItemEntity(level, p.getX(), p.getY() + 0.5, p.getZ(), taken);
        drop.setCustomName(Component.literal("§c" + nick));
        drop.setCustomNameVisible(true);
        drop.setNeverPickUp();
        level.addFreshEntity(drop);

        ROBBED_ITEMS.add(new RobbedItemEntry(drop.getUUID(), level, 30 * 20));

        ItemsComboState combo = ITEMS_COMBOS.computeIfAbsent(p.getUUID(), k -> new ItemsComboState());
        long now = System.currentTimeMillis();
        if (combo.lastNickname.equalsIgnoreCase(nick) && (now - combo.lastTimeMs) < 3000L) {
            combo.count++;
        } else {
            combo.count = 1;
            combo.lastNickname = nick;
        }
        combo.lastTimeMs = now;

        if (combo.count == 1) {
            sendTitle(p, "§c§l" + nick, "§7merampokmu", 0, 30, 10);
        } else {
            sendTitle(p, "§6§l" + combo.count + "x", "§c" + nick, 0, 30, 10);
        }
        float pitch = Math.min(2.0f, 0.5f + (combo.count - 1) * 0.1f);
        playSound(level, p, "entity.item.pickup", 1.0f, pitch);
    }

    private static ItemStack extractOneItemFromPlayer(ServerPlayer p) {
        // 1. Main hand
        ItemStack main = p.getMainHandItem();
        if (!main.isEmpty()) {
            ItemStack one = main.copyWithCount(1);
            main.shrink(1);
            if (main.isEmpty()) p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            return one;
        }
        // 2. Hotbar (0..8) then bag (9..35)
        for (int i = 0; i < 36; i++) {
            ItemStack slot = p.getInventory().getItem(i);
            if (!slot.isEmpty()) {
                ItemStack one = slot.copyWithCount(1);
                slot.shrink(1);
                if (slot.isEmpty()) p.getInventory().setItem(i, ItemStack.EMPTY);
                return one;
            }
        }
        // 3. Offhand
        ItemStack off = p.getOffhandItem();
        if (!off.isEmpty()) {
            ItemStack one = off.copyWithCount(1);
            off.shrink(1);
            if (off.isEmpty()) p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            return one;
        }
        // 4. Armor (helmet -> chestplate -> leggings -> boots)
        EquipmentSlot[] armorSlots = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
        };
        for (EquipmentSlot eq : armorSlots) {
            ItemStack arm = p.getItemBySlot(eq);
            if (!arm.isEmpty()) {
                ItemStack copy = arm.copy();
                p.setItemSlot(eq, ItemStack.EMPTY);
                return copy;
            }
        }
        return ItemStack.EMPTY;
    }

    // ==================== 3. FROST FREEZE ====================

    private static void triggerFrost(ServerLevel level, ServerPlayer p, String nick) {
        // Stack slowness & freeze duration properly on gift batches/spam (up to 60s max)
        MobEffectInstance curSlow = p.getEffect(MobEffects.SLOWNESS);
        int nextSlowTicks = Math.min(60 * 20, (curSlow != null ? curSlow.getDuration() : 0) + 6 * 20);
        p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, nextSlowTicks, 1));
        int totalFrost = FROST_TICKS.merge(p.getUUID(), 4 * 20, (oldV, addV) -> Math.min(60 * 20, oldV + addV));
        p.setTicksFrozen(Math.min(p.getTicksRequiredToFreeze() + 80, p.getTicksFrozen() + 60));

        int totalSec = Math.max(4, totalFrost / 20);
        sendTitle(p, "§b§l❄ " + nick + " ❄", "§3membekukanmu (" + totalSec + "d)", 6, 50, 16);
        playSound(level, p, "entity.player.hurt_freeze", 1.0f, 1.0f);
        p.sendSystemMessage(Component.literal("§8[§bFrost§8]§r §b" + nick + " §3baru saja membekukanmu §b❄ §7(" + totalSec + "d)"));
        level.sendParticles(ParticleTypes.SNOWFLAKE, true, false, p.getX(), p.getY() + 1.0, p.getZ(), 24, 0.6, 0.8, 0.6, 0.04);
    }

    // ==================== 4. FOLLOW RAIN ====================

    private static void triggerFollowRain(ServerLevel level, ServerPlayer p, String nick) {
        FollowRainState existing = FOLLOW_RAINS.get(p.getUUID());
        if (existing != null) {
            existing.nickname = nick;
            existing.ticksLeft = Math.min(60 * 20, existing.ticksLeft + 5 * 20);
        } else {
            FollowRainState st = new FollowRainState();
            st.nickname = nick;
            st.ticksLeft = 5 * 20;
            st.dropAccum = 0;
            st.titleAccum = 0;
            FOLLOW_RAINS.put(p.getUUID(), st);
        }

        String c = RAINBOW_CODES[RNG.nextInt(RAINBOW_CODES.length)];
        sendTitle(p, c + "§l" + nick, "§7hujan item dimulai!", 10, 30, 20);
        playSound(level, p, "entity.player.levelup", 1.0f, 1.0f);
        p.sendSystemMessage(Component.literal("§8[§eItems Rain§8]§r §f" + nick + " §7menurunkan hujan item selama §e5 detik§7!"));
    }

    // ==================== 5. WHITE FOX GUARDIAN ====================

    private static void tagGuardianEntity(Mob mob, UUID ownerUuid, String gifterName, boolean isFox) {
        mob.addTag(TAG_GUARDIAN);
        mob.addTag(isFox ? TAG_FOX : TAG_ALLAY);
        mob.addTag(TAG_OWNER_PREFIX + ownerUuid);
        if (gifterName != null && !gifterName.isBlank()) {
            mob.addTag(TAG_GIFTER_PREFIX + gifterName);
        }
    }

    private static void applyFoxAttributes(Fox fox, boolean fullHeal) {
        AttributeInstance maxHp = fox.getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null && maxHp.getBaseValue() < WHITE_FOX_MAX_HP) {
            maxHp.setBaseValue(WHITE_FOX_MAX_HP);
        }
        AttributeInstance armor = fox.getAttribute(Attributes.ARMOR);
        if (armor != null && armor.getBaseValue() < 8.0) {
            armor.setBaseValue(8.0);
        }
        AttributeInstance kb = fox.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (kb != null && kb.getBaseValue() < 0.5) {
            kb.setBaseValue(0.5);
        }
        AttributeInstance atk = fox.getAttribute(Attributes.ATTACK_DAMAGE);
        if (atk != null && atk.getBaseValue() < WHITE_FOX_ATTACK_DMG) {
            atk.setBaseValue(WHITE_FOX_ATTACK_DMG);
        }
        fox.setCanPickUpLoot(false);
        fox.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        fox.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        fox.setDropChance(EquipmentSlot.MAINHAND, 0.0f);
        fox.setDropChance(EquipmentSlot.OFFHAND, 0.0f);
        if (fullHeal) {
            fox.setHealth((float) WHITE_FOX_MAX_HP);
        }
    }

    private static void applyAllayAttributes(Allay allay, boolean fullHeal) {
        AttributeInstance maxHp = allay.getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null && maxHp.getBaseValue() < HEAL_ALLAY_MAX_HP) {
            maxHp.setBaseValue(HEAL_ALLAY_MAX_HP);
        }
        allay.setDropChance(EquipmentSlot.MAINHAND, 0.0f);
        allay.setDropChance(EquipmentSlot.OFFHAND, 0.0f);
        if (fullHeal) {
            allay.setHealth((float) HEAL_ALLAY_MAX_HP);
        }
    }

    private static boolean isHazardBlock(ServerLevel level, BlockPos pos) {
        if (level.getFluidState(pos).is(FluidTags.LAVA)) return true;
        BlockState st = level.getBlockState(pos);
        return st.is(Blocks.FIRE) || st.is(Blocks.SOUL_FIRE) || st.is(Blocks.CACTUS)
            || st.is(Blocks.SWEET_BERRY_BUSH) || st.is(Blocks.MAGMA_BLOCK);
    }

    /**
     * Smart anti-suffocation spawn finder: searches open space around the player matching the entity's hitbox
     * with clear line-of-sight. If no open space is found around the player, falls back to the player's position.
     */
    private static Vec3 findSafeSpawnPos(ServerLevel level, ServerPlayer p, Entity ent, double desiredDist, double desiredDy, boolean flying) {
        double minY = level.getMinY() + 1.0;
        double maxY = level.getMaxY() - 2.0;
        double[] radii = desiredDist <= 0.5
            ? new double[]{desiredDist}
            : new double[]{desiredDist, Math.max(1.2, desiredDist * 0.65), 1.1};
        double[] yOffsets = flying ? new double[]{0.0, 1.0, -1.0, 2.0} : new double[]{0.0, 1.0, -1.0, 2.0};
        double baseAng = RNG.nextDouble() * Math.PI * 2.0;
        Vec3 eye = p.getEyePosition();

        for (double r : radii) {
            int steps = r <= 0.5 ? 1 : 12;
            for (int i = 0; i < steps; i++) {
                double ang = baseAng + (i * (Math.PI * 2.0 / steps));
                double cx = p.getX() + Math.cos(ang) * r;
                double cz = p.getZ() + Math.sin(ang) * r;
                for (double yo : yOffsets) {
                    double cy = Math.clamp(p.getY() + desiredDy + yo, minY, maxY);
                    BlockPos bp = BlockPos.containing(cx, cy, cz);
                    if (isHazardBlock(level, bp) || isHazardBlock(level, bp.above())) continue;
                    if (!flying) {
                        boolean hasFloor = false;
                        for (int down = 1; down <= 2; down++) {
                            BlockPos below = bp.below(down);
                            if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty() && !isHazardBlock(level, below)) {
                                hasFloor = true;
                                break;
                            }
                        }
                        if (!hasFloor) continue;
                    }
                    ent.setPos(cx, cy, cz);
                    if (!level.noCollision(ent)) continue;
                    Vec3 targetCenter = new Vec3(cx, cy + Math.max(0.4, ent.getBbHeight() * 0.5), cz);
                    BlockHitResult los = level.clip(new ClipContext(eye, targetCenter, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
                    if (los.getType() == HitResult.Type.MISS) {
                        return new Vec3(cx, cy, cz);
                    }
                }
            }
        }
        // Fallback: no open space around player -> spawn directly at player's position
        double fbY = Math.clamp(p.getY() + (flying ? 1.0 : 0.1), minY, maxY);
        Vec3 fallback = new Vec3(p.getX(), fbY, p.getZ());
        ent.setPos(fallback.x, fallback.y, fallback.z);
        return fallback;
    }

    private static GuardianMob triggerWhiteFox(ServerLevel level, ServerPlayer p, String nick, boolean silentBetraySpawn) {
        enforceCompanionCap(level, true, MAX_COMPANION_FOXES);

        @SuppressWarnings("unchecked")
        EntityType<? extends Fox> foxType = (EntityType<? extends Fox>) BuiltInRegistries.ENTITY_TYPE.getValue(
            Identifier.fromNamespaceAndPath("minecraft", "fox")
        );
        if (foxType == null) return null;
        Fox fox = new Fox(foxType, level);
        Vec3 spawnPos = findSafeSpawnPos(level, p, fox, 2.2, 0.1, false);
        fox.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
        setFoxSnowVariant(fox);
        fox.setPersistenceRequired();
        fox.setCustomName(Component.literal(silentBetraySpawn ? ("§c§l☠ " + nick + " §4[BETRAYED]") : ("§f§l❄ " + nick)));
        fox.setCustomNameVisible(true);

        applyFoxAttributes(fox, true);
        tagGuardianEntity(fox, p.getUUID(), nick, true);
        if (silentBetraySpawn) fox.addTag(TAG_BETRAYED);

        level.addFreshEntity(fox);

        GuardianMob gm = new GuardianMob(fox.getUUID(), p.getUUID(), nick, true);
        if (silentBetraySpawn) {
            gm.betrayalTicksLeft = BETRAYAL_DURATION_TICKS;
            gm.wasBetrayed = true;
        }
        GUARDIANS.add(gm);

        level.sendParticles(ParticleTypes.SNOWFLAKE, true, false, spawnPos.x, spawnPos.y + 0.5, spawnPos.z, 20, 0.5, 0.5, 0.5, 0.05);
        level.sendParticles(ParticleTypes.ENCHANT, true, false, spawnPos.x, spawnPos.y + 0.7, spawnPos.z, 18, 0.5, 0.5, 0.5, 0.2);

        if (!silentBetraySpawn) {
            sendTitle(p, "§f§l🦊 " + nick, "§bWhite Fox Guardian hadir melindungimu!", 5, 60, 15);
            playSound(level, p, "entity.fox.ambient", 1.0f, 1.15f);
            playSound(level, p, "entity.evoker.prepare_attack", 0.7f, 1.25f);
        }
        return gm;
    }

    private static void setFoxSnowVariant(Fox fox) {
        if (!foxVariantMethodSearched) {
            foxVariantMethodSearched = true;
            for (Method m : Fox.class.getDeclaredMethods()) {
                if (m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == Fox.Variant.class
                    && m.getReturnType() == void.class) {
                    try {
                        m.setAccessible(true);
                        foxSetVariantMethod = m;
                        break;
                    } catch (Throwable ignored) {}
                }
            }
        }
        if (foxSetVariantMethod != null) {
            try {
                foxSetVariantMethod.invoke(fox, Fox.Variant.SNOW);
            } catch (Throwable ignored) {}
        }
    }

    // ==================== 6. HEALING ALLAY ====================

    private static GuardianMob triggerHealAllay(ServerLevel level, ServerPlayer p, String nick, boolean silentBetraySpawn) {
        enforceCompanionCap(level, false, MAX_COMPANION_ALLAYS);

        @SuppressWarnings("unchecked")
        EntityType<? extends Allay> allayType = (EntityType<? extends Allay>) BuiltInRegistries.ENTITY_TYPE.getValue(
            Identifier.fromNamespaceAndPath("minecraft", "allay")
        );
        if (allayType == null) return null;
        Allay allay = new Allay(allayType, level);
        Vec3 spawnPos = findSafeSpawnPos(level, p, allay, 2.0, 1.5, true);
        allay.setPos(spawnPos.x, spawnPos.y, spawnPos.z);
        allay.setPersistenceRequired();
        allay.setCustomName(Component.literal(silentBetraySpawn ? ("§5§l☠ " + nick + " §c[BETRAYED]") : ("§b§l✦ " + nick)));
        allay.setCustomNameVisible(true);

        allay.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GOLDEN_APPLE));
        applyAllayAttributes(allay, true);
        tagGuardianEntity(allay, p.getUUID(), nick, false);
        if (silentBetraySpawn) allay.addTag(TAG_BETRAYED);

        level.addFreshEntity(allay);

        GuardianMob gm = new GuardianMob(allay.getUUID(), p.getUUID(), nick, false);
        gm.actionCooldown = 60; // first heal/drain after 3s
        if (silentBetraySpawn) {
            gm.betrayalTicksLeft = BETRAYAL_DURATION_TICKS;
            gm.wasBetrayed = true;
        }
        GUARDIANS.add(gm);

        level.sendParticles(ParticleTypes.HEART, true, false, spawnPos.x, spawnPos.y, spawnPos.z, 10, 0.5, 0.5, 0.5, 0.05);

        if (!silentBetraySpawn) {
            sendTitle(p, "§b§l✦ " + nick, "§aAllay Healer siap menemanimu!", 5, 60, 15);
            playSound(level, p, "entity.allay.ambient_with_item", 1.0f, 1.15f);
            playSound(level, p, "entity.experience_orb.pickup", 0.8f, 1.3f);
        }
        return gm;
    }

    private static void enforceCompanionCap(ServerLevel level, boolean isFox, int maxCount) {
        int count = 0;
        for (GuardianMob g : GUARDIANS) {
            if (g.isFox == isFox) count++;
        }
        if (count < maxCount) return;
        Iterator<GuardianMob> it = GUARDIANS.iterator();
        while (it.hasNext() && count >= maxCount) {
            GuardianMob g = it.next();
            if (g.isFox == isFox) {
                Entity ent = level.getEntity(g.entityUuid);
                if (ent != null) ent.discard();
                it.remove();
                count--;
            }
        }
    }

    // ==================== 7. BETRAYAL (30 SECONDS) ====================

    private static void triggerBetrayal(IntegratedServer server, ServerLevel level, ServerPlayer p, String nick) {
        int affected = 0;
        for (GuardianMob g : GUARDIANS) {
            if (!g.ownerPlayerUuid.equals(p.getUUID())) continue;
            Entity ent = findEntityAcrossLevels(server, g.entityUuid);
            if (ent == null || !ent.isAlive()) continue;
            g.betrayalTicksLeft = BETRAYAL_DURATION_TICKS;
            g.wasBetrayed = true;
            g.actionCooldown = 20;
            ent.addTag(TAG_BETRAYED);
            String tag = g.isFox
                ? ("§c§l☠ " + g.gifterName + " §4[BETRAYED]")
                : ("§5§l☠ " + g.gifterName + " §c[BETRAYED]");
            ent.setCustomName(Component.literal(tag));
            if (ent.level() instanceof ServerLevel el) {
                el.sendParticles(ParticleTypes.SOUL, true, false, ent.getX(), ent.getY() + 0.6, ent.getZ(), 18, 0.5, 0.5, 0.5, 0.06);
                el.sendParticles(ParticleTypes.LARGE_SMOKE, true, false, ent.getX(), ent.getY() + 0.6, ent.getZ(), 12, 0.4, 0.4, 0.4, 0.04);
            }
            affected++;
        }

        // If no active guardian exists yet, spawn 1 betrayed Fox + 1 betrayed Allay so the gift always triggers
        if (affected == 0) {
            triggerWhiteFox(level, p, nick, true);
            triggerHealAllay(level, p, nick, true);
        }

        sendTitle(p, "§4§l⚠ PENGKHIANATAN! ⚠", "§c" + nick + " §7membalikkan pengawalmu (30 detik)!", 5, 70, 15);
        playSound(level, p, "entity.wither.spawn", 0.75f, 0.7f);
        playSound(level, p, "entity.elder_guardian.curse", 0.8f, 0.85f);
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, true, false, p.getX(), p.getY() + 1.0, p.getZ(), 28, 1.0, 0.8, 1.0, 0.06);
    }

    // ==================== 8. RANDOM CHEST (3s GACHA ROLLING + TIER SIGN) ====================

    private static void triggerRandomChest(ServerLevel level, ServerPlayer p, String nick) {
        Direction dir = p.getDirection();
        BlockPos chestPos = p.blockPosition().relative(dir, 1);
        if (chestPos.getY() < level.getMinY() + 1) chestPos = chestPos.atY(level.getMinY() + 1);
        if (chestPos.getY() >= level.getMaxY() - 1) chestPos = chestPos.atY(level.getMaxY() - 2);

        // Start 3-second gacha rolling phase (Copper -> Iron -> Gold -> Diamond)
        level.setBlock(chestPos, copperBlock().defaultBlockState(), 3);
        ROLLING_CHESTS.add(new RollingChest(level, chestPos, dir.getOpposite(), p.getUUID(), nick));

        sendTitle(p, "§6§l✦ ROLLING CHEST... ✦", "§eHadiah gacha dari §f" + nick, 5, 50, 10);
        playSound(level, p, "block.note_block.pling", 0.9f, 0.8f);
    }

    private static Block copperBlock() {
        Block b = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", "copper_block"));
        return b != null ? b : Blocks.GOLD_BLOCK;
    }

    private static SignText buildSignText(SignText base, Component l0, Component l1, Component l2, Component l3) {
        try {
            var ctor = SignText.class.getConstructor(List.class, List.class, net.minecraft.world.item.DyeColor.class, boolean.class);
            List<Component> lines = List.of(l0, l1, l2, l3);
            return ctor.newInstance(lines, lines, base.getColor(), base.hasGlowingText());
        } catch (Throwable ignored) {}
        try {
            Method setMsg = SignText.class.getMethod("setMessage", int.class, Component.class);
            SignText cur = base;
            cur = (SignText) setMsg.invoke(cur, 0, l0);
            cur = (SignText) setMsg.invoke(cur, 1, l1);
            cur = (SignText) setMsg.invoke(cur, 2, l2);
            cur = (SignText) setMsg.invoke(cur, 3, l3);
            return cur;
        } catch (Throwable ignored) {}
        return base;
    }

    private static void updateFrontSignText(SignBlockEntity sign, java.util.function.UnaryOperator<SignText> updater) {
        try {
            for (Method m : SignBlockEntity.class.getMethods()) {
                if (!m.getName().equals("updateText") || m.getParameterCount() != 2) continue;
                Class<?> p1 = m.getParameterTypes()[1];
                if (p1 == boolean.class) {
                    m.invoke(sign, updater, true);
                    return;
                }
                if (p1.isEnum()) {
                    Object[] constants = p1.getEnumConstants();
                    if (constants != null && constants.length > 0) {
                        Object front = constants[0];
                        for (Object c : constants) {
                            if ("FRONT".equalsIgnoreCase(String.valueOf(c))) {
                                front = c;
                                break;
                            }
                        }
                        m.invoke(sign, updater, front);
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void finishRollingChest(RollingChest rc, ServerPlayer p) {
        ServerLevel level = rc.level;
        BlockPos chestPos = rc.pos;

        // Weighted random tier: Bronze (35%), Silver (30%), Gold (20%), Diamond (15%)
        float roll = RNG.nextFloat();
        int tier; // 0=Bronze, 1=Silver, 2=Gold, 3=Diamond
        if (roll < 0.35f) tier = 0;
        else if (roll < 0.65f) tier = 1;
        else if (roll < 0.85f) tier = 2;
        else tier = 3;

        String tierName = switch (tier) {
            case 1 -> "Silver";
            case 2 -> "Gold";
            case 3 -> "Diamond";
            default -> "Bronze";
        };
        String tierColored = switch (tier) {
            case 1 -> "§f§l[Silver]";
            case 2 -> "§6§l[Gold]";
            case 3 -> "§b§l[Diamond]";
            default -> "§c§l[Bronze]";
        };

        // Place chest replacing rolling block
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, rc.facing), 3);
        BlockEntity be = level.getBlockEntity(chestPos);
        if (be instanceof ChestBlockEntity chest) {
            populateRandomChest(level, chest, tier);
        }

        // Place sign plank right above chest displaying Tier + Gifter Nickname
        BlockPos signPos = chestPos.above();
        int signRot = switch (rc.facing) {
            case SOUTH -> 0;
            case WEST -> 4;
            case NORTH -> 8;
            case EAST -> 12;
            default -> 0;
        };
        level.setBlock(signPos, Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, signRot), 3);
        BlockEntity sbe = level.getBlockEntity(signPos);
        if (sbe instanceof SignBlockEntity sign) {
            Component l0 = Component.literal("§8✦ §eGacha Chest §8✦");
            Component l1 = Component.literal(tierColored);
            Component l2 = Component.literal("§0" + rc.nickname);
            Component l3 = Component.empty();
            updateFrontSignText(sign, st -> buildSignText(st, l0, l1, l2, l3));
            sign.setChanged();
        }

        CHEST_ANIMS.add(new ChestAnim(level, chestPos, 40));

        // Firework burst effect + celebratory sounds
        double cx = chestPos.getX() + 0.5;
        double cy = chestPos.getY() + 1.1;
        double cz = chestPos.getZ() + 0.5;
        level.sendParticles(ParticleTypes.FIREWORK, true, false, cx, cy + 0.6, cz, 45, 0.7, 0.7, 0.7, 0.18);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, true, false, cx, cy, cz, 32, 0.6, 0.6, 0.6, 0.25);
        level.sendParticles(ParticleTypes.ENCHANT, true, false, cx, cy + 0.4, cz, 26, 0.7, 0.6, 0.7, 0.4);

        if (p != null) {
            sendTitle(p, tierColored + " §eCHEST!", "§fDari §e" + rc.nickname, 5, 65, 15);
            playSound(level, p, "entity.firework_rocket.launch", 1.0f, 1.1f);
            playSound(level, p, "entity.firework_rocket.blast", 1.0f, 1.0f);
            playSound(level, p, "entity.firework_rocket.twinkle", 0.9f, 1.15f);
            playSound(level, p, "block.chest.open", 0.9f, 1.1f);
        }
    }

    private enum LootCategory { FOOD, GEAR, SPEEDRUN_UTIL }

    private record LootEntry(String id, int minCount, int maxCount, int weight, LootCategory category) {
        boolean gear() { return category == LootCategory.GEAR; }
    }

    private static LootEntry le(String id, int min, int max, int w, LootCategory cat) {
        return new LootEntry(id, min, max, w, cat);
    }

    // Bronze (Tier 0): Starter Speedrun — Makanan dasar + Stone/Iron Tools, Weapons, Armor & Utility
    private static final LootEntry[] BRONZE_POOL = {
        // Food
        le("cooked_beef", 3, 6, 12, LootCategory.FOOD),
        le("cooked_porkchop", 3, 6, 12, LootCategory.FOOD),
        le("bread", 4, 8, 10, LootCategory.FOOD),
        le("baked_potato", 4, 8, 10, LootCategory.FOOD),
        le("golden_carrot", 2, 4, 8, LootCategory.FOOD),
        // Weapons & Tools (Stone -> Iron)
        le("stone_sword", 1, 1, 8, LootCategory.GEAR),
        le("stone_axe", 1, 1, 8, LootCategory.GEAR),
        le("stone_pickaxe", 1, 1, 9, LootCategory.GEAR),
        le("iron_sword", 1, 1, 10, LootCategory.GEAR),
        le("iron_axe", 1, 1, 9, LootCategory.GEAR),
        le("iron_pickaxe", 1, 1, 10, LootCategory.GEAR),
        le("iron_shovel", 1, 1, 7, LootCategory.GEAR),
        le("bow", 1, 1, 7, LootCategory.GEAR),
        le("shield", 1, 1, 9, LootCategory.GEAR),
        // Armor (Iron starter)
        le("iron_helmet", 1, 1, 8, LootCategory.GEAR),
        le("iron_boots", 1, 1, 8, LootCategory.GEAR),
        // Essential Speedrun Utility
        le("water_bucket", 1, 1, 9, LootCategory.SPEEDRUN_UTIL),
        le("flint_and_steel", 1, 1, 8, LootCategory.SPEEDRUN_UTIL),
        le("arrow", 8, 16, 8, LootCategory.SPEEDRUN_UTIL)
    };

    // Silver (Tier 1): Mid Speedrun — Full Iron Gear (Enchant lvl 1-2) + Food bagus + Pearl
    private static final LootEntry[] SILVER_POOL = {
        // Food
        le("cooked_beef", 6, 12, 11, LootCategory.FOOD),
        le("cooked_porkchop", 6, 12, 11, LootCategory.FOOD),
        le("golden_carrot", 4, 8, 12, LootCategory.FOOD),
        le("golden_apple", 1, 2, 8, LootCategory.FOOD),
        // Weapons & Tools (Iron)
        le("iron_sword", 1, 1, 10, LootCategory.GEAR),
        le("iron_axe", 1, 1, 10, LootCategory.GEAR),
        le("iron_pickaxe", 1, 1, 11, LootCategory.GEAR),
        le("iron_shovel", 1, 1, 7, LootCategory.GEAR),
        le("bow", 1, 1, 8, LootCategory.GEAR),
        le("crossbow", 1, 1, 8, LootCategory.GEAR),
        le("shield", 1, 1, 9, LootCategory.GEAR),
        // Armor (Full Iron)
        le("iron_helmet", 1, 1, 9, LootCategory.GEAR),
        le("iron_chestplate", 1, 1, 10, LootCategory.GEAR),
        le("iron_leggings", 1, 1, 9, LootCategory.GEAR),
        le("iron_boots", 1, 1, 9, LootCategory.GEAR),
        // Speedrun Utility
        le("ender_pearl", 2, 4, 9, LootCategory.SPEEDRUN_UTIL),
        le("water_bucket", 1, 1, 7, LootCategory.SPEEDRUN_UTIL),
        le("arrow", 16, 32, 8, LootCategory.SPEEDRUN_UTIL)
    };

    // Gold (Tier 2): High Speedrun — Full Diamond Gear (Enchant lvl 2-3) + Golden Apple/Carrot + Pearl/Blaze
    private static final LootEntry[] GOLD_POOL = {
        // Food
        le("golden_carrot", 8, 16, 12, LootCategory.FOOD),
        le("golden_apple", 2, 4, 11, LootCategory.FOOD),
        le("cooked_beef", 10, 18, 9, LootCategory.FOOD),
        // Weapons & Tools (Diamond)
        le("diamond_sword", 1, 1, 11, LootCategory.GEAR),
        le("diamond_axe", 1, 1, 10, LootCategory.GEAR),
        le("diamond_pickaxe", 1, 1, 11, LootCategory.GEAR),
        le("diamond_shovel", 1, 1, 7, LootCategory.GEAR),
        le("bow", 1, 1, 9, LootCategory.GEAR),
        le("crossbow", 1, 1, 8, LootCategory.GEAR),
        le("shield", 1, 1, 8, LootCategory.GEAR),
        // Armor (Full Diamond)
        le("diamond_helmet", 1, 1, 9, LootCategory.GEAR),
        le("diamond_chestplate", 1, 1, 11, LootCategory.GEAR),
        le("diamond_leggings", 1, 1, 9, LootCategory.GEAR),
        le("diamond_boots", 1, 1, 10, LootCategory.GEAR),
        // Speedrun Utility
        le("ender_pearl", 4, 8, 10, LootCategory.SPEEDRUN_UTIL),
        le("blaze_rod", 2, 5, 8, LootCategory.SPEEDRUN_UTIL),
        le("wind_charge", 8, 16, 8, LootCategory.SPEEDRUN_UTIL),
        le("arrow", 24, 48, 7, LootCategory.SPEEDRUN_UTIL)
    };

    // Diamond (Tier 3): Endgame Speedrun — Netherite/Diamond Gear (Enchant kuat 3-5) + Enchanted GApple + Totem/Ender Eye
    private static final LootEntry[] DIAMOND_POOL = {
        // Food
        le("enchanted_golden_apple", 1, 2, 8, LootCategory.FOOD),
        le("golden_apple", 3, 6, 12, LootCategory.FOOD),
        le("golden_carrot", 16, 28, 11, LootCategory.FOOD),
        // Weapons & Tools (Netherite + top Diamond)
        le("netherite_sword", 1, 1, 11, LootCategory.GEAR),
        le("netherite_axe", 1, 1, 10, LootCategory.GEAR),
        le("netherite_pickaxe", 1, 1, 11, LootCategory.GEAR),
        le("netherite_shovel", 1, 1, 7, LootCategory.GEAR),
        le("diamond_sword", 1, 1, 8, LootCategory.GEAR),
        le("diamond_pickaxe", 1, 1, 8, LootCategory.GEAR),
        le("bow", 1, 1, 9, LootCategory.GEAR),
        le("crossbow", 1, 1, 8, LootCategory.GEAR),
        le("shield", 1, 1, 8, LootCategory.GEAR),
        // Armor (Full Netherite)
        le("netherite_helmet", 1, 1, 10, LootCategory.GEAR),
        le("netherite_chestplate", 1, 1, 11, LootCategory.GEAR),
        le("netherite_leggings", 1, 1, 10, LootCategory.GEAR),
        le("netherite_boots", 1, 1, 10, LootCategory.GEAR),
        // Endgame Speedrun Utility
        le("totem_of_undying", 1, 1, 7, LootCategory.SPEEDRUN_UTIL),
        le("ender_eye", 3, 6, 9, LootCategory.SPEEDRUN_UTIL),
        le("ender_pearl", 6, 12, 10, LootCategory.SPEEDRUN_UTIL),
        le("wind_charge", 12, 24, 8, LootCategory.SPEEDRUN_UTIL)
    };

    private static LootEntry pickWeighted(List<LootEntry> list) {
        int totalW = 0;
        for (LootEntry le : list) totalW += Math.max(1, le.weight());
        int pick = RNG.nextInt(Math.max(1, totalW));
        int acc = 0;
        for (int i = 0; i < list.size(); i++) {
            acc += Math.max(1, list.get(i).weight());
            if (pick < acc) {
                return list.remove(i);
            }
        }
        return list.remove(0);
    }

    private static boolean isCurseEnchant(Holder.Reference<Enchantment> h) {
        return h.unwrapKey().map(k -> k.toString().toLowerCase(Locale.ROOT).contains("curse")).orElse(false);
    }

    private static ItemStack buildLootStack(LootEntry entry, int tier, List<Holder.Reference<Enchantment>> allEnchants) {
        Item item = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("minecraft", entry.id()));
        if (item == null || item == Items.AIR) {
            item = Items.COOKED_BEEF;
        }
        int count = entry.minCount() >= entry.maxCount()
            ? entry.minCount()
            : (entry.minCount() + RNG.nextInt(entry.maxCount() - entry.minCount() + 1));
        ItemStack stack = new ItemStack(item, Math.max(1, count));

        if (entry.gear() && !allEnchants.isEmpty()) {
            List<Holder.Reference<Enchantment>> compatible = new ArrayList<>();
            for (Holder.Reference<Enchantment> h : allEnchants) {
                if (!isCurseEnchant(h) && h.value().canEnchant(stack)) {
                    compatible.add(h);
                }
            }
            Collections.shuffle(compatible, RNG);
            int targetEnchants = switch (tier) {
                case 0 -> RNG.nextFloat() < 0.40f ? 1 : 0; // Bronze: 0-1 ench lvl 1
                case 1 -> 1 + RNG.nextInt(2);               // Silver: 1-2 ench lvl 1-2
                case 2 -> 2 + RNG.nextInt(2);               // Gold: 2-3 ench lvl 2-3
                default -> 3 + RNG.nextInt(3);              // Diamond: 3-5 ench lvl 2-max
            };
            List<Holder<Enchantment>> applied = new ArrayList<>();
            for (Holder.Reference<Enchantment> h : compatible) {
                if (applied.size() >= targetEnchants) break;
                boolean conflicts = false;
                for (Holder<Enchantment> existing : applied) {
                    if (!Enchantment.areCompatible(existing, h)) {
                        conflicts = true;
                        break;
                    }
                }
                if (conflicts) continue;
                int enchMax = Math.max(1, h.value().getMaxLevel());
                int lvl = switch (tier) {
                    case 0 -> 1;
                    case 1 -> Math.min(enchMax, 1 + RNG.nextInt(2));
                    case 2 -> enchMax <= 1 ? 1 : Math.min(enchMax, 2 + RNG.nextInt(2));
                    default -> enchMax <= 1 ? 1 : (2 + RNG.nextInt(enchMax - 1));
                };
                EnchantmentHelper.updateEnchantments(stack, mut -> mut.set(h, lvl));
                applied.add(h);
            }
        }
        return stack;
    }

    private static void populateRandomChest(ServerLevel level, ChestBlockEntity chest, int tier) {
        HolderLookup.RegistryLookup<Enchantment> enchLookup = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        List<Holder.Reference<Enchantment>> allEnchants = enchLookup.listElements().toList();

        LootEntry[] pool = switch (tier) {
            case 1 -> SILVER_POOL;
            case 2 -> GOLD_POOL;
            case 3 -> DIAMOND_POOL;
            default -> BRONZE_POOL;
        };

        // Jumlah item dalam chest ikut berskala sesuai Tier
        int itemCount = switch (tier) {
            case 0 -> 2 + RNG.nextInt(2); // Bronze: 2-3 item
            case 1 -> 3 + RNG.nextInt(3); // Silver: 3-5 item
            case 2 -> 5 + RNG.nextInt(3); // Gold: 5-7 item
            default -> 6 + RNG.nextInt(4); // Diamond: 6-9 item
        };

        List<LootEntry> foodPool = new ArrayList<>();
        List<LootEntry> gearPool = new ArrayList<>();
        List<LootEntry> restPool = new ArrayList<>();
        for (LootEntry entry : pool) {
            if (entry.category() == LootCategory.FOOD) foodPool.add(entry);
            else if (entry.category() == LootCategory.GEAR) gearPool.add(entry);
            restPool.add(entry);
        }

        List<ItemStack> loot = new ArrayList<>(itemCount);
        // Jamin minimal 1 food & 1 weapon/tool/armor di setiap chest
        if (!foodPool.isEmpty() && loot.size() < itemCount) {
            LootEntry chosen = pickWeighted(foodPool);
            restPool.remove(chosen);
            loot.add(buildLootStack(chosen, tier, allEnchants));
        }
        if (!gearPool.isEmpty() && loot.size() < itemCount) {
            LootEntry chosen = pickWeighted(gearPool);
            restPool.remove(chosen);
            loot.add(buildLootStack(chosen, tier, allEnchants));
        }
        while (loot.size() < itemCount && !restPool.isEmpty()) {
            LootEntry chosen = pickWeighted(restPool);
            loot.add(buildLootStack(chosen, tier, allEnchants));
        }

        List<Integer> slots = new ArrayList<>(27);
        for (int i = 0; i < 27; i++) slots.add(i);
        Collections.shuffle(slots, RNG);

        int n = Math.min(loot.size(), slots.size());
        for (int i = 0; i < n; i++) {
            chest.setItem(slots.get(i), loot.get(i));
        }
        chest.setChanged();
    }

    // ==================== SERVER TICK LOOP ====================

    private static void tickServerStates(IntegratedServer server, ServerPlayer p) {
        tickCounter++;
        UUID pu = p.getUUID();
        boolean alive = p.isAlive();

        // 1. MLG tick
        MlgState mlg = MLG_STATES.get(pu);
        if (mlg != null) {
            if (!alive) {
                restoreMlg(p, true);
            } else {
                mlg.checkAccumulator++;
                if (mlg.checkAccumulator >= 20) {
                    mlg.checkAccumulator = 0;
                    boolean grounded = p.onGround() || p.isInWater()
                        || p.level().getBlockState(p.blockPosition()).is(Blocks.WATER);
                    if (grounded) {
                        mlg.groundedTicks++;
                        if (mlg.groundedTicks >= 4) {
                            restoreMlg(p, false);
                        }
                    } else {
                        mlg.groundedTicks = 0;
                    }
                }
            }
        }

        // 2. Frost tick (every 5 ticks)
        Integer frostLeft = FROST_TICKS.get(pu);
        if (frostLeft != null) {
            if (!alive) {
                FROST_TICKS.remove(pu);
                p.setTicksFrozen(0);
            } else if (tickCounter % 5 == 0) {
                int next = frostLeft - 5;
                if (next <= 0) {
                    FROST_TICKS.remove(pu);
                    p.setTicksFrozen(0);
                } else {
                    FROST_TICKS.put(pu, next);
                    p.setTicksFrozen(p.getTicksRequiredToFreeze() + 40);
                }
            }
        }

        // 3. Follow Rain tick
        FollowRainState rain = FOLLOW_RAINS.get(pu);
        if (rain != null) {
            if (!alive) {
                FOLLOW_RAINS.remove(pu);
            } else {
                rain.ticksLeft--;
                rain.dropAccum++;
                rain.titleAccum++;
                if (rain.ticksLeft <= 0) {
                    FOLLOW_RAINS.remove(pu);
                } else {
                    if (rain.dropAccum >= 5) {
                        rain.dropAccum = 0;
                        Item item = FOLLOW_RAIN_POOL[RNG.nextInt(FOLLOW_RAIN_POOL.length)];
                        double ox = (RNG.nextInt(7) - 3) + (RNG.nextDouble() - 0.5) * 0.4;
                        double oz = (RNG.nextInt(7) - 3) + (RNG.nextDouble() - 0.5) * 0.4;
                        ItemEntity drop = new ItemEntity(p.level(), p.getX() + ox, p.getY() + 5.0, p.getZ() + oz, new ItemStack(item));
                        p.level().addFreshEntity(drop);
                    }
                    if (rain.titleAccum >= 20) {
                        rain.titleAccum = 0;
                        String c = RAINBOW_CODES[RNG.nextInt(RAINBOW_CODES.length)];
                        sendTitle(p, c + "§l" + rain.nickname, "§7hujan item random", 0, 24, 10);
                    }
                }
            }
        }

        // 4. Robbed items countdown (every 20 ticks)
        if (!ROBBED_ITEMS.isEmpty() && tickCounter % 20 == 0) {
            int minSecNear = Integer.MAX_VALUE;
            Iterator<RobbedItemEntry> it = ROBBED_ITEMS.iterator();
            while (it.hasNext()) {
                RobbedItemEntry re = it.next();
                Entity ent = re.level.getEntity(re.entityUuid);
                if (ent == null || !ent.isAlive()) {
                    it.remove();
                    continue;
                }
                re.ticksLeft -= 20;
                if (re.ticksLeft <= 0) {
                    ent.discard();
                    it.remove();
                } else if (alive && ent.level() == p.level() && ent.distanceToSqr(p) <= 20.0 * 20.0) {
                    int sec = Math.max(1, re.ticksLeft / 20);
                    if (sec < minSecNear) minSecNear = sec;
                }
            }
            if (minSecNear != Integer.MAX_VALUE) {
                sendActionBar(p, "§c✖ §fItem hilang dalam §e" + minSecNear + " detik");
            }
        }

        // 5a. Rolling Chest gacha animation (3 seconds = 60 ticks, dashed rotating particle circle)
        if (!ROLLING_CHESTS.isEmpty()) {
            Iterator<RollingChest> rit = ROLLING_CHESTS.iterator();
            while (rit.hasNext()) {
                RollingChest rc = rit.next();
                rc.ticksElapsed++;
                double cx = rc.pos.getX() + 0.5;
                double cy = rc.pos.getY() + 0.6;
                double cz = rc.pos.getZ() + 0.5;

                // Broken/dashed rotating circle of particles around rolling block
                if (rc.ticksElapsed % 2 == 0) {
                    double baseAngle = rc.ticksElapsed * 0.25;
                    for (int seg = 0; seg < 8; seg++) {
                        // Skip every other dot to create a clear dashed circle effect
                        if ((seg & 1) == 1 && (rc.ticksElapsed % 4 == 0)) continue;
                        double a = baseAngle + seg * (Math.PI * 2.0 / 8.0);
                        double px = cx + Math.cos(a) * 1.15;
                        double pz = cz + Math.sin(a) * 1.15;
                        rc.level.sendParticles(ParticleTypes.END_ROD, true, false, px, cy, pz, 1, 0.0, 0.02, 0.0, 0.0);
                        if (seg % 2 == 0) {
                            rc.level.sendParticles(ParticleTypes.ELECTRIC_SPARK, true, false, px, cy + 0.15, pz, 1, 0.02, 0.02, 0.02, 0.01);
                        }
                    }
                }

                // Rapidly swap Copper -> Iron -> Gold -> Diamond block every 4 ticks
                if (rc.ticksElapsed % 4 == 0 && rc.ticksElapsed < 60) {
                    rc.blockStage = (rc.blockStage + 1) % 4;
                    Block block = switch (rc.blockStage) {
                        case 1 -> Blocks.IRON_BLOCK;
                        case 2 -> Blocks.GOLD_BLOCK;
                        case 3 -> Blocks.DIAMOND_BLOCK;
                        default -> copperBlock();
                    };
                    rc.level.setBlock(rc.pos, block.defaultBlockState(), 3);
                    float pitch = 0.75f + (rc.ticksElapsed / 60.0f) * 1.05f;
                    ServerPlayer owner = server.getPlayerList().getPlayer(rc.playerUuid);
                    if (owner != null) {
                        playSound(rc.level, owner, "block.note_block.pling", 0.75f, pitch);
                    }
                }

                if (rc.ticksElapsed >= 60) {
                    ServerPlayer owner = server.getPlayerList().getPlayer(rc.playerUuid);
                    finishRollingChest(rc, owner);
                    rit.remove();
                }
            }
        }

        // 5. Random Chest sparkle animation
        if (!CHEST_ANIMS.isEmpty()) {
            Iterator<ChestAnim> it = CHEST_ANIMS.iterator();
            while (it.hasNext()) {
                ChestAnim ca = it.next();
                ca.ticksLeft--;
                if (ca.ticksLeft <= 0) {
                    it.remove();
                    continue;
                }
                if (ca.ticksLeft % 4 == 0) {
                    double angle = (40 - ca.ticksLeft) * 0.45;
                    double rx = ca.pos.getX() + 0.5 + Math.cos(angle) * 0.75;
                    double ry = ca.pos.getY() + 0.4 + ((40 - ca.ticksLeft) / 40.0) * 1.1;
                    double rz = ca.pos.getZ() + 0.5 + Math.sin(angle) * 0.75;
                    ca.level.sendParticles(ParticleTypes.ENCHANT, true, false, rx, ry, rz, 4, 0.1, 0.1, 0.1, 0.1);
                    ca.level.sendParticles(ParticleTypes.END_ROD, true, false, rx, ry, rz, 1, 0.05, 0.05, 0.05, 0.01);
                }
            }
        }

        // 6a. Re-adopt persisted Guardian Foxes & Allays after world reload / relog / crash
        if (alive && (tickCounter == 1 || tickCounter % 40 == 0)) {
            scanAndRestoreGuardians(server, p);
            tickPyroWardens(p);
        }

        // 6. Guardian Mobs (White Fox + Healing Allay + Betrayal)
        if (!GUARDIANS.isEmpty()) {
            boolean anyBetrayalEnded = false;
            Iterator<GuardianMob> it = GUARDIANS.iterator();
            while (it.hasNext()) {
                GuardianMob g = it.next();
                if (!g.ownerPlayerUuid.equals(pu)) continue;

                Entity raw = findEntityAcrossLevels(server, g.entityUuid);
                if (raw == null || !raw.isAlive()) {
                    it.remove();
                    continue;
                }

                // Player died -> ALL PyroEvent mobs (both friendly & betrayed) die immediately!
                if (!alive) {
                    if (raw.level() instanceof ServerLevel el) {
                        el.sendParticles(ParticleTypes.POOF, true, false, raw.getX(), raw.getY() + 0.5, raw.getZ(), 12, 0.3, 0.3, 0.3, 0.04);
                    }
                    raw.discard();
                    it.remove();
                    continue;
                }

                // Tick betrayal countdown
                boolean betrayed = g.betrayalTicksLeft > 0;
                if (betrayed) {
                    g.betrayalTicksLeft--;
                    if (g.betrayalTicksLeft <= 0) {
                        betrayed = false;
                        if (g.wasBetrayed) {
                            g.wasBetrayed = false;
                            anyBetrayalEnded = true;
                            raw.removeTag(TAG_BETRAYED);
                            raw.setCustomName(Component.literal(
                                g.isFox ? ("§f§l❄ " + g.gifterName) : ("§b§l✦ " + g.gifterName)
                            ));
                        }
                    }
                }

                if (g.actionCooldown > 0) g.actionCooldown--;

                if (g.isFox && raw instanceof Fox fox) {
                    tickWhiteFox(fox, g, p, betrayed);
                } else if (!g.isFox && raw instanceof Allay allay) {
                    tickHealAllay(allay, g, p, betrayed);
                }
            }
            if (anyBetrayalEnded && alive) {
                playSound(p.level(), p, "entity.allay.ambient_with_item", 0.9f, 1.2f);
                sendActionBar(p, "§a✔ Pengkhianatan berakhir! Pengawalmu kembali normal.");
            }
        }

        // 7. Blade Rain Portals & Projectiles
        tickBladeRain(server, p, alive);

        // 8. PyroRandom 3x Gacha Loop
        tickPyroRandom(server, p, alive);
    }

    // ==================== 9. BLADE RAIN ("HUJAN SERIBU BILAH") ====================

    private static void ensureDisplayReflect() {
        if (displayReflectInit) return;
        displayReflectInit = true;
        try {
            for (Method m : Display.BlockDisplay.class.getDeclaredMethods()) {
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == BlockState.class) {
                    m.setAccessible(true);
                    displaySetBlockStateMethod = m;
                    break;
                }
            }
            for (Method m : Display.ItemDisplay.class.getDeclaredMethods()) {
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == ItemStack.class) {
                    m.setAccessible(true);
                    displaySetItemStackMethod = m;
                    break;
                }
            }
            for (Method m : Display.class.getDeclaredMethods()) {
                if (m.getParameterCount() == 1 && m.getParameterTypes()[0] == Transformation.class) {
                    m.setAccessible(true);
                    displaySetTransformationMethod = m;
                    break;
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void applyDisplayBlock(Display.BlockDisplay d, BlockState state) {
        ensureDisplayReflect();
        try {
            if (displaySetBlockStateMethod != null) displaySetBlockStateMethod.invoke(d, state);
        } catch (Throwable ignored) {}
    }

    private static void applyDisplayItem(Display.ItemDisplay d, ItemStack stack) {
        ensureDisplayReflect();
        try {
            if (displaySetItemStackMethod != null) displaySetItemStackMethod.invoke(d, stack);
        } catch (Throwable ignored) {}
    }

    private static void applyDisplayTransform(Display d, Transformation tr) {
        ensureDisplayReflect();
        try {
            if (displaySetTransformationMethod != null) displaySetTransformationMethod.invoke(d, tr);
        } catch (Throwable ignored) {}
    }

    private static void triggerBladeRain(ServerLevel level, ServerPlayer p, String nick) {
        sendTitle(p, "§5§lHujan seribu bilah", "§d" + nick, 8, 45, 15);
        playSound(level, p, "block.end_portal_frame.fill", 1.0f, 0.85f);
        playSound(level, p, "entity.evoker.cast_spell", 0.9f, 1.15f);
        if (BLADE_PORTALS.size() >= BLADE_MAX_PORTALS) {
            BLADE_PORTAL_QUEUE.offer(nick);
            return;
        }
        spawnBladePortal(level, p);
    }

    private static void spawnBladePortal(ServerLevel level, ServerPlayer p) {
        double yawRad = Math.toRadians(p.getYRot());
        Vec3 forward = new Vec3(-Math.sin(yawRad), 0.0, Math.cos(yawRad)).normalize();
        Vec3 right = new Vec3(forward.z, 0.0, -forward.x).normalize();
        Vec3 base = p.position().add(forward.scale(BLADE_PORTAL_FORWARD)).add(0.0, BLADE_PORTAL_HEIGHT, 0.0);

        Vec3 chosen = base;
        int[] colOffsets = {0, -1, 1, -2, 2, -3, 3};
        outer:
        for (int row = 0; row < 5; row++) {
            for (int c = 0; c < Math.min(BLADE_PER_ROW, colOffsets.length); c++) {
                Vec3 cand = base.add(right.scale(colOffsets[c] * BLADE_SLOT_SPACING)).add(0.0, row * BLADE_SLOT_SPACING, 0.0);
                boolean occupied = false;
                for (BladePortal existing : BLADE_PORTALS) {
                    if (existing.level == level && existing.pos.distanceToSqr(cand) < 1.35 * 1.35) {
                        occupied = true;
                        break;
                    }
                }
                if (!occupied) {
                    chosen = cand;
                    break outer;
                }
            }
        }

        @SuppressWarnings("unchecked")
        EntityType<Display.BlockDisplay> blockDispType = (EntityType<Display.BlockDisplay>) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("block_display"));
        Display.BlockDisplay portal = new Display.BlockDisplay(blockDispType, level);
        portal.setPos(chosen.x, chosen.y, chosen.z);
        applyDisplayBlock(portal, Blocks.NETHER_PORTAL.defaultBlockState());
        applyDisplayTransform(portal, new Transformation(new Vector3f(-0.025f, -0.025f, -0.025f), new Quaternionf(), new Vector3f(0.05f, 0.05f, 0.05f), new Quaternionf()));
        orientEntityToward(portal, chosen, p.getEyePosition());
        level.addFreshEntity(portal);
        BLADE_PORTALS.add(new BladePortal(level, p.getUUID(), portal.getUUID(), chosen));
        level.sendParticles(ParticleTypes.PORTAL, true, false, chosen.x, chosen.y, chosen.z, 24, 0.45, 0.45, 0.45, 0.15);
    }

    private static void orientEntityToward(Entity e, Vec3 from, Vec3 target) {
        Vec3 dir = target.subtract(from);
        double horiz = Math.sqrt(dir.x * dir.x + dir.z * dir.z);
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        float pitch = (float) Math.toDegrees(-Math.atan2(dir.y, Math.max(1e-5, horiz)));
        e.setYRot(yaw);
        e.setXRot(pitch);
    }

    private static ItemStack randomBladeWeapon() {
        int r = RNG.nextInt(6);
        return switch (r) {
            case 0 -> new ItemStack(Items.IRON_SWORD);
            case 1 -> new ItemStack(Items.DIAMOND_SWORD);
            case 2 -> new ItemStack(Items.NETHERITE_SWORD);
            case 3 -> new ItemStack(Items.GOLDEN_SWORD);
            case 4 -> new ItemStack(Items.TRIDENT);
            default -> new ItemStack(Items.ARROW);
        };
    }

    private static void spawnBladeProjectile(BladePortal bp, ServerPlayer p) {
        Vec3 target = p.position().add(0.0, p.getBbHeight() * 0.55, 0.0);
        Vec3 dir = target.subtract(bp.pos).normalize();
        Vec3 spreadDir = dir.add(
            (RNG.nextDouble() - 0.5) * BLADE_SPREAD,
            (RNG.nextDouble() - 0.5) * BLADE_SPREAD,
            (RNG.nextDouble() - 0.5) * BLADE_SPREAD
        ).normalize();
        Vec3 vel = spreadDir.scale(BLADE_SPEED_PER_TICK);

        @SuppressWarnings("unchecked")
        EntityType<Display.ItemDisplay> itemDispType = (EntityType<Display.ItemDisplay>) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace("item_display"));
        Display.ItemDisplay itemDisp = new Display.ItemDisplay(itemDispType, bp.level);
        itemDisp.setPos(bp.pos.x, bp.pos.y, bp.pos.z);
        applyDisplayItem(itemDisp, randomBladeWeapon());
        orientEntityToward(itemDisp, bp.pos, bp.pos.add(vel));
        // Pitch/roll weapon so tip aligns forward along flight vector
        Quaternionf tipRot = new Quaternionf().rotateX((float) Math.toRadians(90.0)).rotateZ((float) Math.toRadians(-45.0));
        applyDisplayTransform(itemDisp, new Transformation(new Vector3f(0f, 0f, 0f), tipRot, new Vector3f(0.85f, 0.85f, 0.85f), new Quaternionf()));
        bp.level.addFreshEntity(itemDisp);

        BLADE_PROJECTILES.add(new BladeProjectile(bp.level, bp.ownerUuid, itemDisp.getUUID(), bp.pos, vel));
        if (RNG.nextInt(3) == 0) {
            playSound(bp.level, p, "entity.arrow.shoot", 0.45f, 1.15f + RNG.nextFloat() * 0.35f);
        }
    }

    private static void cleanupBladeRainForPlayer(IntegratedServer server, UUID pu) {
        Iterator<BladePortal> pit = BLADE_PORTALS.iterator();
        while (pit.hasNext()) {
            BladePortal bp = pit.next();
            if (!bp.ownerUuid.equals(pu)) continue;
            Entity raw = findEntityAcrossLevels(server, bp.displayUuid);
            if (raw != null) raw.discard();
            pit.remove();
        }
        Iterator<BladeProjectile> jit = BLADE_PROJECTILES.iterator();
        while (jit.hasNext()) {
            BladeProjectile pr = jit.next();
            if (!pr.ownerUuid.equals(pu)) continue;
            Entity raw = findEntityAcrossLevels(server, pr.displayUuid);
            if (raw != null) raw.discard();
            jit.remove();
        }
        BLADE_PORTAL_QUEUE.clear();
    }

    private static void tickBladeRain(IntegratedServer server, ServerPlayer p, boolean alive) {
        UUID pu = p.getUUID();
        if (!alive) {
            if (!BLADE_PORTALS.isEmpty() || !BLADE_PROJECTILES.isEmpty() || !BLADE_PORTAL_QUEUE.isEmpty()) {
                cleanupBladeRainForPlayer(server, pu);
            }
            return;
        }

        // Drain queued portal requests when a slot frees up
        while (BLADE_PORTALS.size() < BLADE_MAX_PORTALS && !BLADE_PORTAL_QUEUE.isEmpty()) {
            BLADE_PORTAL_QUEUE.poll();
            spawnBladePortal(p.level(), p);
        }

        int totalPortalLife = BLADE_ANIM_TICKS + BLADE_DURATION_TICKS + BLADE_ANIM_TICKS;
        Iterator<BladePortal> pit = BLADE_PORTALS.iterator();
        while (pit.hasNext()) {
            BladePortal bp = pit.next();
            if (!bp.ownerUuid.equals(pu)) continue;
            Entity raw = findEntityAcrossLevels(server, bp.displayUuid);
            if (raw == null || !raw.isAlive() || bp.level != p.level()) {
                if (raw != null) raw.discard();
                pit.remove();
                continue;
            }
            bp.ageTicks++;
            if (bp.ageTicks > totalPortalLife) {
                raw.discard();
                pit.remove();
                continue;
            }

            float scale;
            if (bp.ageTicks <= BLADE_ANIM_TICKS) {
                scale = Math.max(0.05f, bp.ageTicks / (float) BLADE_ANIM_TICKS);
            } else if (bp.ageTicks > BLADE_ANIM_TICKS + BLADE_DURATION_TICKS) {
                int rem = totalPortalLife - bp.ageTicks;
                scale = Math.max(0.05f, rem / (float) BLADE_ANIM_TICKS);
            } else {
                scale = 1.0f;
            }
            float half = -0.5f * scale;
            if (raw instanceof Display disp) {
                applyDisplayTransform(disp, new Transformation(
                    new Vector3f(half, half, half), new Quaternionf(), new Vector3f(scale, scale, 0.25f * scale), new Quaternionf()
                ));
            }
            orientEntityToward(raw, bp.pos, p.getEyePosition());

            if (bp.ageTicks % 3 == 0) {
                bp.level.sendParticles(ParticleTypes.PORTAL, true, false, bp.pos.x, bp.pos.y, bp.pos.z, 3, 0.35, 0.35, 0.35, 0.05);
            }

            if (bp.ageTicks > BLADE_ANIM_TICKS && bp.ageTicks <= BLADE_ANIM_TICKS + BLADE_DURATION_TICKS) {
                bp.fireAccum += BLADE_FIRE_RATE_PER_SEC / 20.0;
                while (bp.fireAccum >= 1.0) {
                    bp.fireAccum -= 1.0;
                    spawnBladeProjectile(bp, p);
                }
            }
        }

        Iterator<BladeProjectile> jit = BLADE_PROJECTILES.iterator();
        while (jit.hasNext()) {
            BladeProjectile pr = jit.next();
            if (!pr.ownerUuid.equals(pu)) continue;
            Entity raw = findEntityAcrossLevels(server, pr.displayUuid);
            if (raw == null || !raw.isAlive() || pr.level != p.level()) {
                if (raw != null) raw.discard();
                jit.remove();
                continue;
            }
            pr.ticksLeft--;
            if (pr.ticksLeft <= 0) {
                raw.discard();
                jit.remove();
                continue;
            }
            if (pr.stuck) continue;

            Vec3 prev = pr.pos;
            Vec3 next = prev.add(pr.vel);

            // 1. Check solid block collision along full segment (prevents wall tunneling)
            BlockHitResult blockHit = pr.level.clip(new ClipContext(prev, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            Vec3 endPos = blockHit.getType() == HitResult.Type.BLOCK ? blockHit.getLocation() : next;

            // 2. Check player hit along [prev, endPos] (unless already deflected)
            if (!pr.deflected && p.getBoundingBox().inflate(0.28).clip(prev, endPos).isPresent()) {
                Vec3 look = p.getLookAngle().normalize();
                Vec3 toBlade = prev.subtract(p.getEyePosition()).normalize();
                if (p.isBlocking() && look.dot(toBlade) > 0.25) {
                    // Shield blocked! Deflect blade + sound + sparks
                    pr.deflected = true;
                    pr.vel = pr.vel.scale(-0.45).add((RNG.nextDouble() - 0.5) * 0.4, 0.25, (RNG.nextDouble() - 0.5) * 0.4);
                    pr.ticksLeft = Math.min(pr.ticksLeft, 20);
                    playSound(pr.level, p, "item.shield.block", 0.95f, 0.95f + RNG.nextFloat() * 0.2f);
                    pr.level.sendParticles(ParticleTypes.CRIT, true, false, p.getX(), p.getEyeY() - 0.2, p.getZ(), 6, 0.25, 0.25, 0.25, 0.12);
                    continue;
                }
                // Direct hit: 1 heart, bypass vanilla invulnerability frames, blade disappears immediately
                //? if >=26.3 {
                p.setInvulnerableTime(0);
                //?} else {
                /*p.invulnerableTime = 0;*/
                //?}
                p.hurtServer(pr.level, pr.level.damageSources().magic(), BLADE_DAMAGE_HP);
                playSound(pr.level, p, "entity.arrow.hit", 0.75f, 1.1f);
                raw.discard();
                jit.remove();
                continue;
            }

            if (blockHit.getType() == HitResult.Type.BLOCK) {
                pr.pos = endPos;
                raw.setPos(endPos.x, endPos.y, endPos.z);
                pr.stuck = true;
                pr.ticksLeft = BLADE_STUCK_TICKS;
                pr.level.sendParticles(ParticleTypes.SMOKE, true, false, endPos.x, endPos.y, endPos.z, 2, 0.05, 0.05, 0.05, 0.02);
            } else {
                pr.pos = next;
                raw.setPos(next.x, next.y, next.z);
                if (pr.deflected) {
                    pr.vel = pr.vel.add(0.0, -0.06, 0.0);
                    orientEntityToward(raw, prev, next);
                }
            }
        }
    }

    private static void scanAndRestoreGuardians(IntegratedServer server, ServerPlayer p) {
        UUID pu = p.getUUID();
        for (ServerLevel lvl : server.getAllLevels()) {
            for (Entity ent : lvl.getAllEntities()) {
                if (!ent.isAlive() || isTrackedGuardian(ent.getUUID())) continue;
                boolean isFox = ent instanceof Fox;
                boolean isAllay = ent instanceof Allay;
                if (!isFox && !isAllay) continue;

                //? if >=26.2 {
                Set<String> tags = ent.entityTags();
                //?} else {
                /*Set<String> tags = ent.getTags();*/
                //?}
                boolean hasGuardianTag = tags.contains(TAG_GUARDIAN);
                String gifter = null;
                UUID owner = null;
                if (hasGuardianTag) {
                    for (String t : tags) {
                        if (t.startsWith(TAG_OWNER_PREFIX)) {
                            try { owner = UUID.fromString(t.substring(TAG_OWNER_PREFIX.length())); } catch (Throwable ignored) {}
                        } else if (t.startsWith(TAG_GIFTER_PREFIX)) {
                            gifter = t.substring(TAG_GIFTER_PREFIX.length());
                        }
                    }
                    if (owner != null && !owner.equals(pu)) continue;
                } else {
                    // Legacy migration: detect existing PyroEvent Foxes & Allays created before persistent tags
                    Component cn = ent.getCustomName();
                    if (cn == null) continue;
                    String rawName = cn.getString();
                    if (isFox) {
                        Fox fx = (Fox) ent;
                        if (!fx.getMainHandItem().is(Items.NETHERITE_SWORD)) continue;
                        if (!rawName.contains("❄ ") && !rawName.contains("☠ ")) continue;
                    } else {
                        Allay al = (Allay) ent;
                        if (!al.getMainHandItem().is(Items.GOLDEN_APPLE)) continue;
                        if (!rawName.contains("✦ ") && !rawName.contains("☠ ")) continue;
                    }
                    gifter = rawName.replaceAll("§.", "")
                        .replace("[BETRAYED]", "")
                        .replace("❄", "").replace("✦", "").replace("☠", "").trim();
                    if (gifter.isBlank()) gifter = "Viewer";
                }

                if (gifter == null || gifter.isBlank()) {
                    Component cn = ent.getCustomName();
                    gifter = cn != null
                        ? cn.getString().replaceAll("§.", "").replace("[BETRAYED]", "").replace("❄", "").replace("✦", "").replace("☠", "").trim()
                        : "Viewer";
                    if (gifter.isBlank()) gifter = "Viewer";
                }

                Mob mob = (Mob) ent;
                mob.setPersistenceRequired();
                tagGuardianEntity(mob, pu, gifter, isFox);
                // Clear any stale [BETRAYED] tag & name from before reload/crash
                mob.removeTag(TAG_BETRAYED);
                mob.setCustomName(Component.literal(isFox ? ("§f§l❄ " + gifter) : ("§b§l✦ " + gifter)));
                mob.setCustomNameVisible(true);
                if (isFox) {
                    applyFoxAttributes((Fox) mob, false);
                } else {
                    applyAllayAttributes((Allay) mob, false);
                }
                GuardianMob restored = new GuardianMob(mob.getUUID(), pu, gifter, isFox);
                restored.actionCooldown = isFox ? 20 : 60;
                GUARDIANS.add(restored);
            }
        }
    }

    private static void protectCompanionHazards(Mob mob, ServerPlayer p) {
        // Immune to fall damage (LivingEntityMixin also cancels IS_FALL / IS_FIRE / IN_WALL / CRAMMING)
        mob.resetFallDistance();
        // Immune to fire & lava damage
        if (!mob.hasEffect(MobEffects.FIRE_RESISTANCE)) {
            mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 200, 0, true, false, false));
        }
        if (mob.isOnFire()) {
            mob.clearFire();
        }
        // Prevent lava or suffocation (in-wall / gancet di dalam block) by rescuing to safe space
        if (mob.isInLava() || mob.isInWall()) {
            mob.clearFire();
            boolean flying = mob instanceof Allay;
            Vec3 safe = findSafeSpawnPos(p.level(), p, mob, flying ? 1.8 : 1.5, flying ? 1.4 : 0.1, flying);
            mob.setPos(safe.x, safe.y, safe.z);
            mob.setDeltaMovement(Vec3.ZERO);
            if (mob.getHealth() < mob.getMaxHealth()) {
                mob.heal(2.0f);
            }
        }
    }

    private static boolean isNeutralMob(Mob m) {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(m.getType()).getPath().toLowerCase(Locale.ROOT);
        return id.contains("piglin")
            || id.contains("enderman")
            || id.contains("spider")
            || id.contains("wolf")
            || id.contains("bee")
            || id.contains("iron_golem")
            || id.contains("polar_bear")
            || id.contains("llama")
            || id.contains("goat")
            || id.contains("panda")
            || id.contains("dolphin");
    }

    private static void tickWhiteFox(Fox fox, GuardianMob g, ServerPlayer p, boolean betrayed) {
        ServerLevel playerLevel = p.level();
        // Keep fox in the same dimension / nearby
        if (fox.level() != playerLevel) {
            Vec3 sp = findSafeSpawnPos(playerLevel, p, fox, 2.0, 0.1, false);
            fox.teleportTo(playerLevel, sp.x, sp.y, sp.z, Set.of(), fox.getYRot(), fox.getXRot(), false);
            return;
        }
        protectCompanionHazards(fox, p);

        double distSq = fox.distanceToSqr(p);

        if (betrayed) {
            // Relentlessly chase player wherever they go
            if (distSq > 20.0 * 20.0) {
                Vec3 sp = findSafeSpawnPos(playerLevel, p, fox, 4.5, 0.1, false);
                fox.setPos(sp.x, sp.y, sp.z);
            }
            fox.setTarget(p);
            if (tickCounter % 5 == 0) {
                fox.getNavigation().moveTo(p, 1.55);
            }
            if (tickCounter % 8 == 0) {
                playerLevel.sendParticles(ParticleTypes.SMOKE, true, false, fox.getX(), fox.getY() + 0.5, fox.getZ(), 2, 0.2, 0.2, 0.2, 0.01);
            }
            if (g.actionCooldown <= 0 && distSq <= 14.0 * 14.0) {
                castEvokerFangs(playerLevel, fox, p);
                g.actionCooldown = 35; // every 1.75s
            }
            return;
        }

        // Normal Guardian mode: hunt monsters targeting player (or hostile mobs very close to player)
        Mob targetMonster = findThreateningMonster(playerLevel, p, fox);
        if (targetMonster != null) {
            fox.setTarget(targetMonster);
            if (tickCounter % 5 == 0) {
                fox.getNavigation().moveTo(targetMonster, 1.45);
            }
            if (g.actionCooldown <= 0 && fox.distanceToSqr(targetMonster) <= 12.0 * 12.0) {
                castEvokerFangs(playerLevel, fox, targetMonster);
                g.actionCooldown = 30; // every 1.5s
            }
        } else {
            fox.setTarget(null);
            if (distSq > 18.0 * 18.0) {
                Vec3 sp = findSafeSpawnPos(playerLevel, p, fox, 2.2, 0.1, false);
                fox.setPos(sp.x, sp.y, sp.z);
            } else if (distSq > 4.0 * 4.0 && tickCounter % 8 == 0) {
                fox.getNavigation().moveTo(p, 1.35);
            }
        }
    }

    private static Mob findThreateningMonster(ServerLevel level, ServerPlayer p, Fox fox) {
        AABB box = p.getBoundingBox().inflate(16.0, 8.0, 16.0);
        List<Mob> mobs = level.getEntitiesOfClass(Mob.class, box, m -> {
            if (!m.isAlive() || m == fox || isTrackedGuardian(m.getUUID())) return false;
            // Always defend against any mob actively targeting the player
            if (m.getTarget() == p) return true;
            // Never provoke passive/neutral mobs (Piglin, Enderman, Spider, etc.) unless they target the player!
            if (isNeutralMob(m)) return false;
            return (m instanceof Enemy) && m.distanceToSqr(p) <= 10.0 * 10.0;
        });
        Mob best = null;
        double bestScore = Double.MAX_VALUE;
        for (Mob m : mobs) {
            double d = m.distanceToSqr(p);
            // Strongly prioritize mobs actively targeting the player
            double score = (m.getTarget() == p) ? d : (d + 100.0);
            if (score < bestScore) {
                bestScore = score;
                best = m;
            }
        }
        return best;
    }

    private static void castEvokerFangs(ServerLevel level, Fox caster, LivingEntity target) {
        double dx = target.getX() - caster.getX();
        double dz = target.getZ() - caster.getZ();
        float yRot = (float) Math.atan2(dz, dx);

        // Line of 3 Evoker Fangs leading up to and directly under the target
        for (int i = 0; i < 3; i++) {
            double frac = (i + 1) / 3.0;
            double fx = caster.getX() + dx * frac;
            double fz = caster.getZ() + dz * frac;
            double fy = target.getY();
            EvokerFangs fangs = new EvokerFangs(level, fx, fy, fz, yRot, i * 2, caster);
            level.addFreshEntity(fangs);
        }
        // Vanilla EvokerFangs deals hardcoded 6.0f magic damage regardless of ATTACK_DAMAGE attribute.
        // Apply buffed event magic damage (14.0f = 7 hearts, armor-piercing) against hostile monsters,
        // while keeping vanilla 6.0f against players during Betrayal so it stays fair & dodgeable.
        if (!(target instanceof ServerPlayer) && target.isAlive()) {
            target.hurtServer(level, level.damageSources().indirectMagic(caster, caster), 14.0f);
            level.sendParticles(ParticleTypes.CRIT, true, false, target.getX(), target.getY() + 0.6, target.getZ(), 10, 0.35, 0.35, 0.35, 0.12);
        }
        level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, true, false, target.getX(), target.getY() + 0.3, target.getZ(), 10, 0.4, 0.2, 0.4, 0.03);
        SoundEvent se = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.fromNamespaceAndPath("minecraft", "entity.evoker.cast_spell"));
        if (se != null) {
            level.playSound(null, caster.getX(), caster.getY(), caster.getZ(), se, SoundSource.NEUTRAL, 0.8f, 1.25f);
        }
    }

    private static void tickHealAllay(Allay allay, GuardianMob g, ServerPlayer p, boolean betrayed) {
        ServerLevel playerLevel = p.level();
        if (allay.level() != playerLevel) {
            Vec3 sp = findSafeSpawnPos(playerLevel, p, allay, 1.8, 1.5, true);
            allay.teleportTo(playerLevel, sp.x, sp.y, sp.z, Set.of(), allay.getYRot(), allay.getXRot(), false);
            return;
        }
        protectCompanionHazards(allay, p);

        double distSq = allay.distanceToSqr(p);
        double targetX = p.getX();
        double targetY = p.getY() + 1.7;
        double targetZ = p.getZ();

        if (distSq > 18.0 * 18.0) {
            double radius = betrayed ? 3.5 : 2.0;
            Vec3 sp = findSafeSpawnPos(playerLevel, p, allay, radius, 1.5, true);
            allay.setPos(sp.x, sp.y, sp.z);
            distSq = allay.distanceToSqr(p);
        } else if (distSq > (betrayed ? 2.0 * 2.0 : 3.2 * 3.2)) {
            double speed = betrayed ? 1.6 : 1.35;
            allay.getMoveControl().setWantedPosition(targetX, targetY, targetZ, speed);
            // Smooth gentle vector nudge so Allay never gets stuck behind blocks while following/chasing
            if (tickCounter % 4 == 0) {
                Vec3 delta = new Vec3(targetX - allay.getX(), targetY - allay.getY(), targetZ - allay.getZ());
                double len = delta.length();
                if (len > 0.5) {
                    Vec3 push = delta.scale((betrayed ? 0.22 : 0.16) / len);
                    allay.setDeltaMovement(allay.getDeltaMovement().scale(0.6).add(push));
                }
            }
        }

        if (betrayed) {
            if (tickCounter % 8 == 0) {
                playerLevel.sendParticles(ParticleTypes.WITCH, true, false, allay.getX(), allay.getY() + 0.3, allay.getZ(), 2, 0.2, 0.2, 0.2, 0.01);
            }
            if (g.actionCooldown <= 0 && distSq <= 8.0 * 8.0) {
                // Reverse of 0.5-bar heal every 3s: Slowness II + 1.0f magic damage (half a heart) every 3s
                p.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 70, 1));
                p.hurtServer(playerLevel, playerLevel.damageSources().magic(), 1.0f);
                playerLevel.sendParticles(ParticleTypes.WITCH, true, false, p.getX(), p.getY() + 1.0, p.getZ(), 10, 0.4, 0.5, 0.4, 0.05);
                playSound(playerLevel, p, "entity.allay.hurt", 0.85f, 0.65f);
                g.actionCooldown = 60; // every 3 seconds
            }
        } else {
            if (g.actionCooldown <= 0) {
                boolean healedAny = false;
                // 1. Heal player (0.5 heart = 1.0f HP every 3s when nearby)
                if (distSq <= 8.0 * 8.0 && p.getHealth() < p.getMaxHealth()) {
                    p.heal(1.0f);
                    playerLevel.sendParticles(ParticleTypes.HEART, true, false, p.getX(), p.getY() + 1.4, p.getZ(), 4, 0.4, 0.3, 0.4, 0.02);
                    healedAny = true;
                }
                // 2. Also heal nearby friendly Guardian Foxes & other Healing Allays (2 hearts = 4.0f HP every 3s)
                for (GuardianMob other : GUARDIANS) {
                    if (!other.ownerPlayerUuid.equals(p.getUUID()) || other.betrayalTicksLeft > 0) continue;
                    if (other.entityUuid.equals(g.entityUuid)) continue;
                    Entity allyRaw = playerLevel.getEntity(other.entityUuid);
                    if (allyRaw instanceof LivingEntity ally && ally.isAlive()
                        && ally.getHealth() < ally.getMaxHealth()
                        && (ally.distanceToSqr(allay) <= 14.0 * 14.0 || ally.distanceToSqr(p) <= 14.0 * 14.0)) {
                        ally.heal(4.0f);
                        playerLevel.sendParticles(ParticleTypes.HEART, true, false, ally.getX(), ally.getY() + 0.7, ally.getZ(), 4, 0.35, 0.3, 0.35, 0.02);
                        healedAny = true;
                    }
                }
                if (healedAny) {
                    playSound(playerLevel, p, "entity.allay.item_given", 0.7f, 1.3f);
                }
                g.actionCooldown = 60; // every 3 seconds
            }
        }
    }

    private static boolean isTrackedGuardian(UUID uuid) {
        for (GuardianMob g : GUARDIANS) {
            if (g.entityUuid.equals(uuid)) return true;
        }
        return false;
    }

    private static Entity findEntityAcrossLevels(IntegratedServer server, UUID uuid) {
        for (ServerLevel lvl : server.getAllLevels()) {
            Entity e = lvl.getEntity(uuid);
            if (e != null) return e;
        }
        return null;
    }

    // ==================== PACKET / SOUND HELPERS ====================

    private static void sendTitle(ServerPlayer p, String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title)));
    }

    private static void sendActionBar(ServerPlayer p, String text) {
        p.connection.send(new ClientboundSetActionBarTextPacket(Component.literal(text)));
    }

    private static void playSound(ServerLevel level, ServerPlayer p, String soundPath, float volume, float pitch) {
        SoundEvent se = BuiltInRegistries.SOUND_EVENT.getValue(Identifier.fromNamespaceAndPath("minecraft", soundPath));
        if (se != null) {
            level.playSound(null, p.getX(), p.getY(), p.getZ(), se, SoundSource.PLAYERS, volume, pitch);
        }
    }

    // ==================== MIGRATED TOKIO ACTIONS (METEOR, LASER, NAMED MOBS) ====================

    private static void triggerMeteor(ServerLevel level, ServerPlayer p, String nick, int count) {
        int n = Math.max(1, Math.min(count, 10));
        EntityType<?> fbType = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath("minecraft", "fireball"));
        if (fbType != null) {
            for (int i = 0; i < n; i++) {
                Entity fb = fbType.create(level, EntitySpawnReason.EVENT);
                if (fb != null) {
                    double ox = (n == 1) ? 0.0 : (RNG.nextDouble() - 0.5) * 6.0;
                    double oz = (n == 1) ? 0.0 : (RNG.nextDouble() - 0.5) * 6.0;
                    fb.setPos(p.getX() + ox, p.getY() + 12.0 + i * 2.0, p.getZ() + oz);
                    fb.setDeltaMovement(0.0, -0.85, 0.0);
                    level.addFreshEntity(fb);
                }
            }
        }
        sendTitle(p, "§c§l" + nick, "§esend u nuclear", 5, 55, 15);
        playSound(level, p, "entity.ghast.shoot", 1.0f, 0.7f);
    }

    private static void triggerLaser(ServerLevel level, ServerPlayer p, String nick, boolean superLaser) {
        EntityType<?> boltType = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath("minecraft", "lightning_bolt"));
        if (boltType != null) {
            Entity bolt = boltType.create(level, EntitySpawnReason.EVENT);
            if (bolt != null) {
                bolt.setPos(p.getX(), p.getY(), p.getZ());
                level.addFreshEntity(bolt);
            }
        }
        if (superLaser) {
            EntityType<?> tntType = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath("minecraft", "tnt"));
            if (tntType != null) {
                Entity tnt = tntType.create(level, EntitySpawnReason.EVENT);
                if (tnt != null) {
                    tnt.setPos(p.getX(), p.getY() + 1.5, p.getZ());
                    level.addFreshEntity(tnt);
                }
            }
        }
        sendTitle(p, "§b§l" + nick, "§esend u laser", 5, 55, 15);
        playSound(level, p, "entity.lightning_bolt.thunder", 0.9f, 1.0f);
    }

    private static void ensureWardenReflect(Class<?> wardenCls) {
        if (wardenReflectSearched) return;
        wardenReflectSearched = true;
        for (Method m : wardenCls.getMethods()) {
            if (m.getName().equals("increaseAngerAt") && m.getParameterCount() == 3
                && m.getParameterTypes()[0] == Entity.class
                && m.getParameterTypes()[1] == int.class
                && m.getParameterTypes()[2] == boolean.class) {
                wardenIncreaseAngerMethod = m;
            } else if (m.getName().equals("setAttackTarget") && m.getParameterCount() == 1
                && LivingEntity.class.isAssignableFrom(m.getParameterTypes()[0])) {
                wardenSetAttackTargetMethod = m;
            }
        }
    }

    private static void aggravateWarden(Entity ent, ServerPlayer p, boolean playListenSound) {
        if (ent == null || !ent.isAlive() || p == null || !p.isAlive()) return;
        ensureWardenReflect(ent.getClass());
        if (ent instanceof Mob mob) {
            mob.setPersistenceRequired();
            mob.setTarget(p);
        }
        if (ent instanceof LivingEntity living) {
            try {
                living.getBrain().setMemoryWithExpiry(MemoryModuleType.DIG_COOLDOWN, Unit.INSTANCE, 1200L);
            } catch (Throwable ignored) {}
        }
        try {
            if (wardenIncreaseAngerMethod != null) {
                wardenIncreaseAngerMethod.invoke(ent, p, 150, playListenSound);
            }
            if (wardenSetAttackTargetMethod != null) {
                wardenSetAttackTargetMethod.invoke(ent, p);
            }
        } catch (Throwable ignored) {}
    }

    private static void tickPyroWardens(ServerPlayer p) {
        ServerLevel lvl = p.level();
        for (Entity ent : lvl.getAllEntities()) {
            //? if >=26.2 {
            boolean isPyroWarden = ent.isAlive() && ent.entityTags().contains(TAG_WARDEN);
            //?} else {
            /*boolean isPyroWarden = ent.isAlive() && ent.getTags().contains(TAG_WARDEN);*/
            //?}
            if (isPyroWarden) {
                aggravateWarden(ent, p, false);
            }
        }
    }

    private static void triggerNamedMob(ServerLevel level, ServerPlayer p, String nick, String entityId, double dist, double dy) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.fromNamespaceAndPath("minecraft", entityId));
        if (type == null) return;
        Entity ent = type.create(level, EntitySpawnReason.EVENT);
        if (ent == null) return;
        boolean flying = "ghast".equalsIgnoreCase(entityId) || "blaze".equalsIgnoreCase(entityId);
        Vec3 sp = findSafeSpawnPos(level, p, ent, dist, dy, flying);
        ent.setPos(sp.x, sp.y, sp.z);
        ent.setCustomName(Component.literal("§e§l" + nick));
        ent.setCustomNameVisible(true);
        boolean isWarden = "warden".equalsIgnoreCase(entityId);
        if (isWarden) {
            ent.addTag(TAG_WARDEN);
        }
        level.addFreshEntity(ent);
        if (isWarden) {
            aggravateWarden(ent, p, true);
        } else if (ent instanceof Mob mob) {
            mob.setTarget(p);
        }
        playSound(level, p, "entity.experience_orb.pickup", 0.8f, 1.1f);
    }

    // ==================== 9B. TOTEM OF UNDYING (NO CUSTOM NAME) ====================

    private static void triggerTotem(ServerLevel level, ServerPlayer p, String nick) {
        // Pure vanilla Totem of Undying without custom name so it stays clean and never breaks stacking/matching
        ItemStack totem = new ItemStack(Items.TOTEM_OF_UNDYING);
        if (!p.getInventory().add(totem)) {
            ItemEntity drop = new ItemEntity(level, p.getX(), p.getY() + 0.5, p.getZ(), totem);
            drop.setNoPickUpDelay();
            level.addFreshEntity(drop);
        }
        sendTitle(p, "§6§l✦ TOTEM OF UNDYING ✦", "§eHadiah penyelamat dari §f" + nick, 5, 55, 12);
        playSound(level, p, "item.totem.use", 0.55f, 1.15f);
        playSound(level, p, "entity.player.levelup", 0.75f, 1.3f);
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, true, false, p.getX(), p.getY() + 1.1, p.getZ(), 28, 0.7, 0.8, 0.7, 0.25);
    }

    // ==================== 10. PYRO RANDOM (3x GACHA) ====================

    private static void triggerPyroRandom(ServerLevel level, ServerPlayer p, String nick) {
        PYRO_RANDOM_STATES.add(new PyroRandomState(p.getUUID(), nick));
        playSound(level, p, "block.note_block.pling", 0.9f, 1.0f);
    }

    private static void tickPyroRandom(IntegratedServer server, ServerPlayer p, boolean alive) {
        if (PYRO_RANDOM_STATES.isEmpty()) return;
        UUID pu = p.getUUID();
        Iterator<PyroRandomState> it = PYRO_RANDOM_STATES.iterator();
        while (it.hasNext()) {
            PyroRandomState st = it.next();
            if (!st.ownerUuid.equals(pu)) continue;
            if (!alive) {
                // Pause gacha while player is on death screen; resume automatically after respawn
                if (st.phase == 0) {
                    st.timer = Math.max(st.timer, 20);
                } else {
                    st.timer = Math.max(st.timer, 40);
                }
                continue;
            }
            if (st.phase == 0) {
                int elapsed = 40 - st.timer;
                int step = elapsed < 22 ? 2 : (elapsed < 32 ? 3 : 4);
                if (elapsed % step == 0) {
                    st.spinIdx = (st.spinIdx + 1 + RNG.nextInt(PYRO_RANDOM_KEYS.length - 1)) % PYRO_RANDOM_KEYS.length;
                    String cand = PYRO_RANDOM_LABELS[st.spinIdx];
                    sendTitle(p, "§6§l✦ GACHA EVENT (" + st.round + "/3) ✦", "§e" + cand, 0, 12, 4);
                    float pitch = 0.85f + (elapsed / 40.0f) * 0.75f;
                    playSound(p.level(), p, "block.note_block.hat", 0.75f, pitch);
                }
                st.timer--;
                if (st.timer <= 0) {
                    int win = RNG.nextInt(PYRO_RANDOM_KEYS.length);
                    String winKey = PYRO_RANDOM_KEYS[win];
                    String winLabel = PYRO_RANDOM_LABELS[win];
                    sendTitle(p, "§a§l✔ " + winLabel, "§7Gacha (" + st.round + "/3) • " + st.nickname, 4, 38, 10);
                    playSound(p.level(), p, "entity.player.levelup", 0.85f, 1.25f);
                    executeEvent(server, p, new PendingPyroEvent(winKey, st.nickname, ""));
                    if (st.round >= 3) {
                        it.remove();
                    } else {
                        st.phase = 1;
                        st.timer = 100; // wait 5 seconds before next gacha
                    }
                }
            } else {
                if (st.timer % 20 == 0 && st.timer > 0) {
                    int secs = st.timer / 20;
                    sendActionBar(p, "§8[§6PyroRandom§8] §7Gacha (" + (st.round + 1) + "/3) dalam §e" + secs + " dtk§7...");
                }
                st.timer--;
                if (st.timer <= 0) {
                    st.round++;
                    st.phase = 0;
                    st.timer = 40;
                    playSound(p.level(), p, "block.note_block.pling", 0.9f, 1.15f);
                }
            }
        }
    }
}
