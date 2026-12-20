package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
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

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        CompanionLifecycleService.onServerStarted(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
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
            CompanionLifecycleService.parkForOwner(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            CompanionLifecycleService.onFollowTargetUnavailable(player);
            CompanionLifecycleService.ensureActiveForOwner(player);
        }
    }

    @SubscribeEvent
    public static void onCompanionDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof BodyguardEntity companion
                && companion.level() instanceof ServerLevel level) {
            CompanionLifecycleService.recordCompanionDeath(companion, level);
        }
    }

    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof BodyguardEntity companion
                && event.getLevel() instanceof ServerLevel level) {
            CompanionLifecycleService.reconcileEntityOnJoin(companion, level);
        }
    }
}
