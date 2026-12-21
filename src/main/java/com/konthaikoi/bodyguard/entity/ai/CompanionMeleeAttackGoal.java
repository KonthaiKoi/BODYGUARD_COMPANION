package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.combat.CombatTargetPolicy;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;

/** Prevents stale or policy-denied targets from being attacked by the melee goal. */
public final class CompanionMeleeAttackGoal extends MeleeAttackGoal {
    private final BodyguardEntity companion;
    public CompanionMeleeAttackGoal(BodyguardEntity companion, double speed, boolean followEvenWhenNotSeen) {
        super(companion, speed, followEvenWhenNotSeen);
        this.companion = companion;
    }
    @Override public boolean canUse() { return isAllowedTarget() && super.canUse(); }
    @Override public boolean canContinueToUse() { return isAllowedTarget() && super.canContinueToUse(); }
    private boolean isAllowedTarget() {
        LivingEntity target = companion.getTarget();
        return companion.isAlive() && companion.getMode() != CompanionMode.PASSIVE
                && CombatTargetPolicy.evaluateDefensiveTarget(companion, target) == CombatTargetPolicy.Decision.ALLOW;
    }
}
