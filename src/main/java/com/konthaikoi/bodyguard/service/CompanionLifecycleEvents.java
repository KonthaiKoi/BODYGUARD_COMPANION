package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import java.util.Comparator;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Server lifecycle and login/logout hooks for persistent Companion instances. */
@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CompanionLifecycleEvents {
    private CompanionLifecycleEvents() {}

    /**
     * Hostile mobs that acquire the owner as a target can switch to the nearby
     * owner's active Companion, giving it a real defensive presence in-world.
     * Only an already-selected player target is redirected: this does not make
     * mobs aggressive, does not affect unrelated/passive entities, and respects
     * PASSIVE mode. A visible Companion must be near both the mob and owner.
     */
    @SubscribeEvent
    public static void onMobTargetsOwner(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob hostile)
                || !(event.getNewTarget() instanceof ServerPlayer owner)
                || hostile.level().isClientSide || hostile.level() != owner.level()) return;

        BodyguardEntity guard = owner.serverLevel().getEntitiesOfClass(BodyguardEntity.class,
                        owner.getBoundingBox().inflate(12.0D), candidate -> candidate.isAlive()
                                && owner.getUUID().equals(candidate.getOwnerId())
                                && candidate.getMode() != CompanionMode.PASSIVE
                                && hostile.distanceToSqr(candidate) <= 144.0D
                                && hostile.hasLineOfSight(candidate))
                .stream().min(Comparator.comparingDouble(hostile::distanceToSqr)).orElse(null);
        if (guard != null) event.setNewTarget(guard);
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
            BodyguardEntity companion = CompanionLifecycleService.ensureActiveForOwner(player);
            if (companion != null) {
                player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                        "bodyguard_companion.login.ready"));
            } else {
                player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                        "bodyguard_companion.login.failed"));
            }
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
            CompanionLifecycleService.recordCompanionDeath(companion, level);
        }
    }

    @SubscribeEvent
    public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof BodyguardEntity companion
                && event.getLevel() instanceof ServerLevel level) {
            CompanionExplorationService.onEntityLeaveLevel(companion);
            CompanionLifecycleService.recordCompanionLocation(companion, level);
        }
    }

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof BodyguardEntity companion
                && event.getLevel() instanceof ServerLevel level) {
            CompanionLifecycleService.reconcileEntityOnJoin(companion, level);
            CompanionExplorationService.syncEntity(companion);
        }
    }
}
