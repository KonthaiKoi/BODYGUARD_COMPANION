package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.combat.CombatTargetPolicy;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CompanionLifecycleEvents {
    private CompanionLifecycleEvents() {}

    @SubscribeEvent
    public static void onMobTargetsOwner(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob hostile) || !(event.getNewTarget() instanceof ServerPlayer owner)
                || hostile.level().isClientSide || hostile.level() != owner.level()) return;
        BodyguardEntity defender = CombatTargetPolicy.findDefenderFor(owner, hostile);
        if (defender != null) event.setNewTarget(defender);
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        CompanionLifecycleService.onServerStarted(event.getServer());
    }
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        CompanionExplorationService.onServerStopping(event.getServer());
        CompanionLifecycleService.onServerStopping(event.getServer());
    }
    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // Resolve any interrupted corpse withdrawals before the player opens
            // another recovery session or hires a new Companion.
            CompanionLifecycleService.reconcileCorpseClaims(player);
            BodyguardEntity companion = CompanionLifecycleService.ensureActiveForOwner(player);
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    companion != null ? "bodyguard_companion.login.ready" : "bodyguard_companion.login.failed"));
        }
    }
    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CompanionLifecycleService.onFollowTargetUnavailable(player);
            CompanionExplorationService.stopForOwner(player);
            CompanionLifecycleService.parkForOwner(player);
        }
    }
    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CompanionLifecycleService.onFollowTargetUnavailable(player);
            CompanionLifecycleService.ensureActiveForOwner(player);
            CompanionExplorationService.stopForOwner(player);
        }
    }
    @SubscribeEvent
    public static void onCompanionDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof BodyguardEntity companion
                && companion.level() instanceof ServerLevel level) {
            CompanionExplorationService.stopForEntity(companion);
            if (!CompanionLifecycleService.recordCompanionDeath(companion, level)) {
                // Fail closed: do not permit a death that could erase the only live item copy.
                event.setCanceled(true);
                companion.setHealth(Math.max(1.0F, companion.getHealth()));
            }
        }
    }

    @SubscribeEvent
    public static void onCompanionDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof BodyguardEntity) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onCompanionExperienceDrop(LivingExperienceDropEvent event) {
        if (event.getEntity() instanceof BodyguardEntity) event.setDroppedExperience(0);
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            CompanionLifecycleService.ensureCorpseHandlesForChunk(level, event.getChunk().getPos());
        }
    }
    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof BodyguardEntity companion && event.getLevel() instanceof ServerLevel level) {
            CompanionExplorationService.onEntityLeaveLevel(companion);
            CompanionLifecycleService.recordCompanionLocation(companion, level);
        }
    }
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof BodyguardEntity companion && event.getLevel() instanceof ServerLevel level) {
            CompanionLifecycleService.reconcileEntityOnJoin(companion, level);
            CompanionExplorationService.syncEntity(companion);
        }
    }
}
