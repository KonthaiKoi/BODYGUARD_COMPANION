package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;

/**
 * Selects an enemy only when it is already attacking this Companion's owner
 * or the Companion itself. Neutral/passive creatures, unrelated fights, and
 * players are never selected.
 */
public final class OwnerDefenseTargetGoal extends NearestAttackableTargetGoal<Monster> {
    private final BodyguardEntity companion;

    public OwnerDefenseTargetGoal(BodyguardEntity companion) {
        super(companion, Monster.class, 10, true, false,
                target -> isThreateningOwnerOrCompanion(companion, target));
        this.companion = companion;
    }

    @Override
    public boolean canUse() {
        return companion.isAlive()
                && companion.getOwnerId() != null
                && companion.getMode() != CompanionMode.PASSIVE
                && super.canUse();
    }

    @Override
    public boolean canContinueToUse() {
        return companion.isAlive()
                && companion.getOwnerId() != null
                && companion.getMode() != CompanionMode.PASSIVE
                && super.canContinueToUse()
                && isThreateningOwnerOrCompanion(companion, this.target);
    }

    private static boolean isThreateningOwnerOrCompanion(
            BodyguardEntity companion, LivingEntity target) {
        if (!(target instanceof Monster monster)
                || !(companion.level() instanceof ServerLevel level)
                || companion.getOwnerId() == null
                || !companion.isAlive()) {
            return false;
        }
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(companion.getOwnerId());
        if (owner == null || !owner.isAlive() || owner.level() != level) return false;

        // Do not initiate fights merely because a hostile mob is nearby.
        // It must already have selected the owner or this Companion as its target.
        LivingEntity currentTarget = monster.getTarget();
        return currentTarget == owner || currentTarget == companion;
    }
}
