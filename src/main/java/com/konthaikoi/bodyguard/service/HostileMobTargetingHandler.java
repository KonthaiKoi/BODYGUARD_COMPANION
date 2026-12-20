package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Comparator;

/**
 * Lets vanilla hostile mobs treat a nearby Companion as a valid combat target.
 * This does not turn the Companion into a Player entity or grant player privileges;
 * it redirects ordinary LivingEntity combat AI to the Companion when appropriate.
 */
@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HostileMobTargetingHandler {
    private HostileMobTargetingHandler() {}

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        LivingEntity living = event.getEntity();
        if (!(living instanceof Monster monster) || !(monster.level() instanceof ServerLevel level)
                || level.getGameTime() % 5L != 0L || !monster.isAlive()) return;

        BodyguardEntity nearest = level.getEntitiesOfClass(BodyguardEntity.class,
                        monster.getBoundingBox().inflate(14.0D),
                        bodyguard -> bodyguard.isAlive() && !monster.isAlliedTo(bodyguard))
                .stream()
                .min(Comparator.comparingDouble(bodyguard -> monster.distanceToSqr(bodyguard)))
                .orElse(null);
        if (nearest == null || !monster.hasLineOfSight(nearest)) return;

        LivingEntity current = monster.getTarget();
        if (current == null || !current.isAlive()) {
            monster.setTarget(nearest);
            return;
        }
        if (current instanceof Player && monster.distanceToSqr(nearest) < monster.distanceToSqr(current)) {
            monster.setTarget(nearest);
        }
    }
}
