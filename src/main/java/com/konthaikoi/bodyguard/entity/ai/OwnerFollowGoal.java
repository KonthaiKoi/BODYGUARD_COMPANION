package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import java.util.EnumSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Keeps the companion near its owner and recovers it if ordinary pathing fails. */
public final class OwnerFollowGoal extends Goal {
    private static final double MOVE_SPEED = 1.15D;
    private static final double RECALL_DISTANCE_SQR = 72.0D * 72.0D;
    private static final double STUCK_RECALL_DISTANCE_SQR = 36.0D * 36.0D;

    private final BodyguardEntity companion;
    private Player owner;
    private int navigationCooldown;
    private int failedPathChecks;

    public OwnerFollowGoal(BodyguardEntity companion) {
        this.companion = companion;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        owner = findOwner();
        if (owner == null) return false;
        double distance = companion.distanceToSqr(owner);
        return isFollowingMode()
                ? distance > startDistanceSqr()
                : distance > RECALL_DISTANCE_SQR;
    }

    @Override
    public boolean canContinueToUse() {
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
        failedPathChecks = 0;
        updateNavigation();
    }

    @Override
    public void tick() {
        if (owner == null || !owner.isAlive()) owner = findOwner();
        if (owner == null) return;

        companion.getLookControl().setLookAt(owner, 10.0F, companion.getMaxHeadXRot());
        double distance = companion.distanceToSqr(owner);

        // If the owner has moved far away, try a safe nearby landing spot rather
        // than allowing a failed long-distance path to leave the companion behind.
        if (distance > RECALL_DISTANCE_SQR && trySafeRecall()) {
            failedPathChecks = 0;
            navigationCooldown = 10;
            return;
        }

        if (--navigationCooldown <= 0) {
            navigationCooldown = 10;
            updateNavigation();
            if (companion.getNavigation().isDone() && distance > stopDistanceSqr()) {
                failedPathChecks++;
            } else {
                failedPathChecks = 0;
            }
            if (failedPathChecks >= 6 && distance > STUCK_RECALL_DISTANCE_SQR) {
                if (trySafeRecall()) failedPathChecks = 0;
            }
        }
    }

    @Override
    public void stop() {
        owner = null;
        failedPathChecks = 0;
        companion.getNavigation().stop();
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
        if (owner == null || !(companion.level() instanceof ServerLevel level)) return false;
        BlockPos center = owner.blockPosition();

        for (int radius = 1; radius <= 4; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = 1; dy >= -2; dy--) {
                        BlockPos feet = center.offset(dx, dy, dz);
                        BlockPos head = feet.above();
                        BlockPos floor = feet.below();
                        if (!level.hasChunkAt(feet) || !level.hasChunkAt(head) || !level.hasChunkAt(floor)) continue;

                        BlockState floorState = level.getBlockState(floor);
                        BlockState feetState = level.getBlockState(feet);
                        BlockState headState = level.getBlockState(head);
                        if (!floorState.isFaceSturdy(level, floor, Direction.UP)
                                || !feetState.getCollisionShape(level, feet).isEmpty()
                                || !headState.getCollisionShape(level, head).isEmpty()
                                || !level.getFluidState(feet).isEmpty()
                                || !level.getFluidState(head).isEmpty()
                                || isHazard(floorState) || isHazard(feetState) || isHazard(headState)) continue;

                        double oldX = companion.getX();
                        double oldY = companion.getY();
                        double oldZ = companion.getZ();
                        companion.moveTo(feet.getX() + 0.5D, feet.getY(), feet.getZ() + 0.5D,
                                companion.getYRot(), companion.getXRot());
                        if (level.noCollision(companion)) {
                            companion.getNavigation().stop();
                            return true;
                        }
                        companion.moveTo(oldX, oldY, oldZ, companion.getYRot(), companion.getXRot());
                    }
                }
            }
        }
        return false;
    }

    private boolean isHazard(BlockState state) {
        return state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.POWDER_SNOW);
    }
}
