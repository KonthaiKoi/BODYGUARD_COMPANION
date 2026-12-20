package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;

/** Allows short local roaming only while the owner selected WANDER mode. */
public final class CompanionWanderGoal extends WaterAvoidingRandomStrollGoal {
    private final BodyguardEntity companion;

    public CompanionWanderGoal(BodyguardEntity companion) {
        super(companion, 0.8D, 40);
        this.companion = companion;
    }

    @Override
    public boolean canUse() {
        return companion.getMode() == CompanionMode.WANDER && super.canUse();
    }
}
