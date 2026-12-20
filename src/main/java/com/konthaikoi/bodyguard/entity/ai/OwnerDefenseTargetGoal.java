package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;

/**
 * Selects only hostile monsters that are already targeting this companion's owner.
 * This intentionally excludes PvP and unrelated nearby creatures.
 */
public final class OwnerDefenseTargetGoal extends NearestAttackableTargetGoal<Monster> {
    private final BodyguardEntity companion;

    public OwnerDefenseTargetGoal(BodyguardEntity companion) {
        super(companion, Monster.class, 10, true, false,
                target -> isThreateningOwner(companion, target));
        this.companion = companion;
    }

    @Override
    public boolean canUse() {
        return companion.getOwnerId() != null
                && companion.getMode() != CompanionMode.PASSIVE
                && super.canUse();
    }

    private static boolean isThreateningOwner(BodyguardEntity companion, LivingEntity target) {
        if (!(target instanceof Monster monster)
                || !(companion.level() instanceof ServerLevel level)
                || companion.getOwnerId() == null) {
            return false;
        }

        if (monster.getTarget() == companion) return true;
        Player owner = level.getPlayerByUUID(companion.getOwnerId());
        return owner != null && owner.isAlive() && monster.getTarget() == owner;
    }
}
