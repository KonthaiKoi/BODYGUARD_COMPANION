package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.data.CompanionMode;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.goal.Goal;

/**
 * Keeps the companion near its owner using normal server-side navigation.
 * The goal deliberately does not teleport the companion or cross dimensions.
 */
public final class OwnerFollowGoal extends Goal {
    private static final double START_DISTANCE_SQR = 6.0D * 6.0D;
    private static final double STOP_DISTANCE_SQR = 3.0D * 3.0D;
    private static final double MAX_TRACK_DISTANCE_SQR = 128.0D * 128.0D;
    private static final double MOVE_SPEED = 1.15D;

    private final BodyguardEntity companion;
    private Player owner;
    private int navigationCooldown;

    public OwnerFollowGoal(BodyguardEntity companion) {
        this.companion = companion;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        owner = findOwner();
        if (companion.getMode() != CompanionMode.FOLLOW_OWNER
                && companion.getMode() != CompanionMode.FOLLOW_PLAYER
                && companion.getMode() != CompanionMode.PASSIVE) {
            return false;
        }
        double distance = owner == null ? 0.0D : companion.distanceToSqr(owner);
        return owner != null && distance > START_DISTANCE_SQR
                && distance < MAX_TRACK_DISTANCE_SQR;
    }

    @Override
    public boolean canContinueToUse() {
        Player resolvedTarget = findOwner();
        if (resolvedTarget == null || owner == null
                || !resolvedTarget.getUUID().equals(owner.getUUID())) {
            return false;
        }
        if ((companion.getMode() != CompanionMode.FOLLOW_OWNER
                && companion.getMode() != CompanionMode.FOLLOW_PLAYER
                && companion.getMode() != CompanionMode.PASSIVE)
                || owner == null || !owner.isAlive() || owner.isSpectator()) {
            return false;
        }
        double distance = companion.distanceToSqr(owner);
        return distance > STOP_DISTANCE_SQR
                && distance < MAX_TRACK_DISTANCE_SQR
                && !companion.getNavigation().isDone();
    }

    @Override
    public void start() {
        navigationCooldown = 0;
        updateNavigation();
    }

    @Override
    public void tick() {
        if (owner == null || !owner.isAlive()) {
            owner = findOwner();
        }
        if (owner == null) {
            return;
        }

        companion.getLookControl().setLookAt(owner, 10.0F,
                companion.getMaxHeadXRot());

        if (--navigationCooldown <= 0) {
            navigationCooldown = 10;
            updateNavigation();
        }
    }

    @Override
    public void stop() {
        owner = null;
        companion.getNavigation().stop();
    }

    private Player findOwner() {
        UUID targetId = companion.getMode() == CompanionMode.FOLLOW_PLAYER
                ? companion.getFollowTargetId() : companion.getOwnerId();
        if (targetId == null || !(companion.level() instanceof ServerLevel serverLevel)) {
            return null;
        }

        Player player = serverLevel.getPlayerByUUID(targetId);
        if (player == null || !player.isAlive() || player.isSpectator()) {
            return null;
        }
        return player;
    }

    private void updateNavigation() {
        if (owner == null) {
            return;
        }
        double distance = companion.distanceToSqr(owner);
        if (distance <= STOP_DISTANCE_SQR || distance >= MAX_TRACK_DISTANCE_SQR) {
            companion.getNavigation().stop();
            return;
        }
        companion.getNavigation().moveTo(owner, MOVE_SPEED);
    }
}
