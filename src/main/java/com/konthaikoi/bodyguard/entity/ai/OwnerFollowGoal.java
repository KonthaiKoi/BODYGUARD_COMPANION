package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import com.konthaikoi.bodyguard.service.CompanionExplorationService;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;

/** Keeps the companion near its owner and recovers it if ordinary pathing fails. */
public final class OwnerFollowGoal extends Goal {
    private static final double MOVE_SPEED = 1.15D;
    private static final double RECALL_DISTANCE_SQR = 72.0D * 72.0D;
    // If a path remains blocked, recover from a moderate separation instead
    // of letting the Companion look stranded for too long.
    private static final double STUCK_RECALL_DISTANCE_SQR = 24.0D * 24.0D;
    private static final int LONG_RECALL_RETRY_TICKS = 20;

    private final BodyguardEntity companion;
    private Player owner;
    private int navigationCooldown;
    private int stuckRecallCooldown;
    private int longRecallCooldown;
    private int noProgressTicks;
    private double progressX;
    private double progressY;
    private double progressZ;

    public OwnerFollowGoal(BodyguardEntity companion) {
        this.companion = companion;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (CompanionExplorationService.isActive(companion)) return false;
        owner = findOwner();
        if (owner == null) return false;
        double distance = companion.distanceToSqr(owner);
        return isFollowingMode()
                ? distance > startDistanceSqr()
                : distance > RECALL_DISTANCE_SQR;
    }

    @Override
    public boolean canContinueToUse() {
        if (CompanionExplorationService.isActive(companion)) return false;
        Player resolvedTarget = findOwner();
        if (resolvedTarget == null || owner == null
                || !resolvedTarget.getUUID().equals(owner.getUUID())
                || !owner.isAlive() || owner.isSpectator()) return false;
        // Work/stay/wander modes are respected locally, but the companion will
        // still recover to its owner once it becomes separated by a long distance.
        double distance = companion.distanceToSqr(owner);
        return isFollowingMode() ? distance > stopDistanceSqr()
                : distance > (RECALL_DISTANCE_SQR * 0.64D);
    }

    @Override
    public void start() {
        navigationCooldown = 0;
        stuckRecallCooldown = 0;
        longRecallCooldown = 0;
        resetProgressTracking();
        updateNavigation();
    }

    @Override
    public void tick() {
        if (owner == null || !owner.isAlive()) owner = findOwner();
        if (owner == null) return;

        companion.getLookControl().setLookAt(owner, 10.0F, companion.getMaxHeadXRot());
        double distance = companion.distanceToSqr(owner);

        // The whistle/follow recovery uses a safe nearby landing spot for extreme
        // separation rather than relying on an impossible long-distance path.
        if (longRecallCooldown > 0) longRecallCooldown--;
        if (distance > RECALL_DISTANCE_SQR && longRecallCooldown <= 0) {
            boolean recalled = trySafeRecall();
            longRecallCooldown = LONG_RECALL_RETRY_TICKS;
            if (recalled) {
                navigationCooldown = 10;
                stuckRecallCooldown = 40;
                resetProgressTracking();
                return;
            }
        }

        // Track actual displacement, not only Navigation.isDone(). A path can
        // remain "active" while collision/pathing keeps the entity standing still.
        if (tryRecoverWhenStuck(distance)) return;

        if (--navigationCooldown <= 0) {
            navigationCooldown = 10;
            updateNavigation();
        }
        if (stuckRecallCooldown > 0) stuckRecallCooldown--;
    }

    @Override
    public void stop() {
        owner = null;
        noProgressTicks = 0;
        companion.getNavigation().stop();
    }

    private boolean tryRecoverWhenStuck(double distanceSqr) {
        double stopThresholdSqr = isFollowingMode() ? stopDistanceSqr() : RECALL_DISTANCE_SQR;
        if (distanceSqr <= stopThresholdSqr) {
            resetProgressTracking();
            return false;
        }

        double movementX = companion.getX() - progressX;
        double movementY = companion.getY() - progressY;
        double movementZ = companion.getZ() - progressZ;
        double ownerX = owner.getX() - progressX;
        double ownerY = owner.getY() - progressY;
        double ownerZ = owner.getZ() - progressZ;
        double ownerDistance = Math.sqrt(ownerX * ownerX + ownerY * ownerY + ownerZ * ownerZ);
        double movementTowardOwner = ownerDistance < 1.0E-6D ? 0.0D
                : (movementX * ownerX + movementY * ownerY + movementZ * ownerZ) / ownerDistance;
        progressX = companion.getX();
        progressY = companion.getY();
        progressZ = companion.getZ();
        if (movementTowardOwner > 0.02D) noProgressTicks = 0;
        else noProgressTicks++;
        if (noProgressTicks < 60 || stuckRecallCooldown > 0
                || distanceSqr <= STUCK_RECALL_DISTANCE_SQR) return false;

        boolean recalled = trySafeRecall();
        noProgressTicks = 0;
        stuckRecallCooldown = 40;
        if (recalled) {
            navigationCooldown = 10;
            resetProgressTracking();
            return true;
        }
        return false;
    }

    private void resetProgressTracking() {
        progressX = companion.getX();
        progressY = companion.getY();
        progressZ = companion.getZ();
        noProgressTicks = 0;
    }

    private boolean isFollowingMode() {
        return companion.getMode() == CompanionMode.FOLLOW_OWNER
                || companion.getMode() == CompanionMode.FOLLOW_PLAYER;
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
        companion.getNavigation().moveTo(owner, MOVE_SPEED);
    }

    private boolean trySafeRecall() {
        return owner instanceof ServerPlayer serverOwner
                && CompanionLifecycleService.trySafeRecall(serverOwner, companion);
    }
}
