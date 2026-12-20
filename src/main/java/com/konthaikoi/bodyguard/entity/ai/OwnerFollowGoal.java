package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.goal.Goal;

/** Keeps the companion near its owner or an authorized follow target. */
public final class OwnerFollowGoal extends Goal {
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
                && companion.getMode() != CompanionMode.FOLLOW_PLAYER) return false;
        double distance = owner == null ? 0.0D : companion.distanceToSqr(owner);
        return owner != null && distance > startDistanceSqr()
                && distance < MAX_TRACK_DISTANCE_SQR;
    }

    @Override
    public boolean canContinueToUse() {
        Player resolvedTarget = findOwner();
        if (resolvedTarget == null || owner == null
                || !resolvedTarget.getUUID().equals(owner.getUUID())) return false;
        if ((companion.getMode() != CompanionMode.FOLLOW_OWNER
                && companion.getMode() != CompanionMode.FOLLOW_PLAYER)
                || !owner.isAlive() || owner.isSpectator()) return false;
        double distance = companion.distanceToSqr(owner);
        return distance > stopDistanceSqr()
                && distance < MAX_TRACK_DISTANCE_SQR
                && !companion.getNavigation().isDone();
    }

    @Override public void start() { navigationCooldown = 0; updateNavigation(); }

    @Override
    public void tick() {
        if (owner == null || !owner.isAlive()) owner = findOwner();
        if (owner == null) return;
        companion.getLookControl().setLookAt(owner, 10.0F, companion.getMaxHeadXRot());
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
        if (targetId == null || !(companion.level() instanceof ServerLevel level)) return null;
        Player player = level.getPlayerByUUID(targetId);
        return player != null && player.isAlive() && !player.isSpectator() ? player : null;
    }

    private double startDistanceSqr() {
        double threshold = companion.getFollowDistance() + 1.0D;
        return threshold * threshold;
    }

    private double stopDistanceSqr() {
        double threshold = Math.max(2.0D, companion.getFollowDistance() - 2.0D);
        return threshold * threshold;
    }

    private void updateNavigation() {
        if (owner == null) return;
        double distance = companion.distanceToSqr(owner);
        if (distance <= stopDistanceSqr() || distance >= MAX_TRACK_DISTANCE_SQR) {
            companion.getNavigation().stop();
            return;
        }
        companion.getNavigation().moveTo(owner, MOVE_SPEED);
    }
}
