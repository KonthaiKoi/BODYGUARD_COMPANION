package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.combat.CombatTargetPolicy;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.Mob;

/** Acquires only a defensive threat approved by the shared CombatTargetPolicy. */
public final class OwnerDefenseTargetGoal extends NearestAttackableTargetGoal<Mob> {
    private final BodyguardEntity companion;
    public OwnerDefenseTargetGoal(BodyguardEntity companion) {
        super(companion, Mob.class, 10, true, false,
                target -> CombatTargetPolicy.evaluateDefensiveTarget(companion, target) == CombatTargetPolicy.Decision.ALLOW);
        this.companion = companion;
    }
    @Override public boolean canUse() {
        return companion.isAlive() && companion.getOwnerId() != null
                && companion.getMode() != CompanionMode.PASSIVE && super.canUse();
    }
    @Override public boolean canContinueToUse() {
        return companion.isAlive() && companion.getOwnerId() != null
                && companion.getMode() != CompanionMode.PASSIVE && super.canContinueToUse()
                && CombatTargetPolicy.evaluateDefensiveTarget(companion, this.target) == CombatTargetPolicy.Decision.ALLOW;
    }
}
