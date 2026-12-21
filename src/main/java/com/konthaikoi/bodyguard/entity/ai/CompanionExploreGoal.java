package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionExplorationSavedData.Plan;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.service.CompanionExplorationService;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.state.BlockState;

/** Walks saved chunk-scan routes and long-distance destinations without teleporting. */
public final class CompanionExploreGoal extends Goal {
    private static final int CHUNK_LOAD_TIMEOUT_TICKS = 240;
    private static final int PATH_RETRY_TICKS = 10;
    private static final int MAX_PATH_FAILURES = 8;
    private static final int MAX_TICKS_PER_CHUNK = 400;

    private final BodyguardEntity companion;
    private ChunkPos targetChunk;
    private BlockPos waypoint;
    private int loadWaitTicks;
    private int pathCooldown;
    private int pathFailures;
    private int ticksOnChunk;
    private boolean finalDestinationWaypoint;

    public CompanionExploreGoal(BodyguardEntity companion) {
        this.companion = companion;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        return companion.isAlive() && CompanionExplorationService.isActive(companion);
    }

    @Override
    public boolean canContinueToUse() {
        return companion.isAlive() && CompanionExplorationService.isActive(companion);
    }

    @Override
    public void start() {
        targetChunk = null;
        waypoint = null;
        loadWaitTicks = 0;
        pathCooldown = 0;
        pathFailures = 0;
        ticksOnChunk = 0;
        finalDestinationWaypoint = false;
    }

    @Override
    public void tick() {
        if (!(companion.level() instanceof ServerLevel level)) return;
        Plan plan = CompanionExplorationService.getPlan(companion);
        if (plan == null || !plan.active() || plan.paused()) return;

        ChunkPos destination = new ChunkPos(plan.targetChunkX(), plan.targetChunkZ());
        boolean finalDestinationChunk = plan.targetMode()
                && companion.chunkPosition().equals(destination);
        ChunkPos target = plan.targetMode()
                ? nextChunkToward(companion.chunkPosition(), destination) : destination;

        if (!target.equals(targetChunk) || finalDestinationChunk != finalDestinationWaypoint) {
            targetChunk = target;
            waypoint = null;
            loadWaitTicks = 0;
            pathFailures = 0;
            ticksOnChunk = 0;
            pathCooldown = 0;
            finalDestinationWaypoint = finalDestinationChunk;
            if (plan.targetMode()) CompanionExplorationService.syncEntity(companion);
        }

        CompanionExplorationService.ensureChunkTickets(companion, target);

        if (finalDestinationChunk) {
            walkFinalDestination(level, plan);
            return;
        }

        if (companion.chunkPosition().equals(target)) {
            CompanionExplorationService.scanLoadedChunk(companion, level, target);
            CompanionExplorationService.advance(companion, false);
            targetChunk = null;
            waypoint = null;
            return;
        }

        if (!level.getChunkSource().hasChunk(target.x, target.z)) {
            if (++loadWaitTicks >= CHUNK_LOAD_TIMEOUT_TICKS) {
                handleUnreachable(plan);
                targetChunk = null;
                waypoint = null;
            }
            return;
        }
        loadWaitTicks = 0;
        if (++ticksOnChunk >= MAX_TICKS_PER_CHUNK) {
            handleUnreachable(plan);
            targetChunk = null;
            waypoint = null;
            companion.getNavigation().stop();
            return;
        }

        if (waypoint == null) {
            waypoint = findReachableWaypoint(level, target);
            if (waypoint == null) {
                if (--pathCooldown <= 0) {
                    pathCooldown = PATH_RETRY_TICKS;
                    if (++pathFailures >= MAX_PATH_FAILURES) {
                        handleUnreachable(plan);
                        targetChunk = null;
                    }
                }
                return;
            }
        }

        navigateToWaypoint();
    }

    private void walkFinalDestination(ServerLevel level, Plan plan) {
        ChunkPos destination = new ChunkPos(plan.targetChunkX(), plan.targetChunkZ());
        if (!level.getChunkSource().hasChunk(destination.x, destination.z)) {
            if (++loadWaitTicks >= CHUNK_LOAD_TIMEOUT_TICKS) {
                CompanionExplorationService.failTarget(companion);
            }
            return;
        }
        loadWaitTicks = 0;
        if (++ticksOnChunk >= MAX_TICKS_PER_CHUNK) {
            CompanionExplorationService.failTarget(companion);
            companion.getNavigation().stop();
            return;
        }

        if (waypoint == null) {
            waypoint = findTargetWaypoint(level, destination, plan.targetPosition());
            if (waypoint == null) {
                if (--pathCooldown <= 0) {
                    pathCooldown = PATH_RETRY_TICKS;
                    if (++pathFailures >= MAX_PATH_FAILURES) {
                        CompanionExplorationService.failTarget(companion);
                    }
                }
                return;
            }
        }

        double distance = companion.distanceToSqr(
                waypoint.getX() + 0.5D, waypoint.getY(), waypoint.getZ() + 0.5D);
        if (distance <= 2.25D) {
            CompanionExplorationService.completeTarget(companion);
            targetChunk = null;
            waypoint = null;
            return;
        }
        navigateToWaypoint();
    }

    private void navigateToWaypoint() {
        companion.getLookControl().setLookAt(
                waypoint.getX() + 0.5D, waypoint.getY(), waypoint.getZ() + 0.5D,
                25.0F, companion.getMaxHeadXRot());
        if (pathCooldown-- <= 0 || companion.getNavigation().isDone()) {
            pathCooldown = PATH_RETRY_TICKS;
            boolean started = companion.getNavigation().moveTo(
                    waypoint.getX() + 0.5D, waypoint.getY(), waypoint.getZ() + 0.5D, 1.0D);
            if (started) pathFailures = 0;
            else if (++pathFailures >= MAX_PATH_FAILURES) {
                Plan plan = CompanionExplorationService.getPlan(companion);
                if (plan != null) handleUnreachable(plan);
                targetChunk = null;
                waypoint = null;
                companion.getNavigation().stop();
            }
        }
    }

    private void handleUnreachable(Plan plan) {
        if (plan.targetMode()) CompanionExplorationService.failTarget(companion);
        else CompanionExplorationService.advance(companion, true);
    }

    private ChunkPos nextChunkToward(ChunkPos current, ChunkPos destination) {
        int dx = destination.x - current.x;
        int dz = destination.z - current.z;
        if (dx == 0 && dz == 0) return current;
        if (Math.abs(dx) >= Math.abs(dz) && dx != 0) {
            return new ChunkPos(current.x + Integer.signum(dx), current.z);
        }
        return new ChunkPos(current.x, current.z + Integer.signum(dz));
    }

    @Override
    public void stop() {
        companion.getNavigation().stop();
        CompanionExplorationService.releaseTargetTicket(companion);
    }

    private BlockPos findReachableWaypoint(ServerLevel level, ChunkPos chunk) {
        int[] samples = {8, 4, 12};
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int offsetX : samples) {
            for (int offsetZ : samples) {
                BlockPos column = new BlockPos(chunk.getMinBlockX() + offsetX,
                        level.getMinBuildHeight(), chunk.getMinBlockZ() + offsetZ);
                BlockPos feet = level.getHeightmapPos(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
                if (!isSafeStandPosition(level, feet)) continue;
                var path = companion.getNavigation().createPath(feet, 0);
                if (path == null || !path.canReach()) continue;
                double distance = companion.distanceToSqr(
                        feet.getX() + 0.5D, feet.getY(), feet.getZ() + 0.5D);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = feet.immutable();
                }
            }
        }
        return best;
    }

    /** Finds a safe surface waypoint in the destination chunk near the search result. */
    private BlockPos findTargetWaypoint(ServerLevel level, ChunkPos chunk, BlockPos target) {
        int[] offsets = {0, 4, -4, 8, -8, 12, -12};
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int offsetX : offsets) {
            for (int offsetZ : offsets) {
                int x = Math.max(chunk.getMinBlockX() + 1,
                        Math.min(chunk.getMaxBlockX() - 1, target.getX() + offsetX));
                int z = Math.max(chunk.getMinBlockZ() + 1,
                        Math.min(chunk.getMaxBlockZ() - 1, target.getZ() + offsetZ));
                BlockPos column = new BlockPos(x, level.getMinBuildHeight(), z);
                BlockPos feet = level.getHeightmapPos(
                        Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
                if (!isSafeStandPosition(level, feet)) continue;
                var path = companion.getNavigation().createPath(feet, 0);
                if (path == null || !path.canReach()) continue;
                double dx = feet.getX() + 0.5D - (target.getX() + 0.5D);
                double dy = feet.getY() - target.getY();
                double dz = feet.getZ() + 0.5D - (target.getZ() + 0.5D);
                double distance = dx * dx + dy * dy + dz * dz;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = feet.immutable();
                }
            }
        }
        return best != null ? best : findReachableWaypoint(level, chunk);
    }

    private boolean isSafeStandPosition(ServerLevel level, BlockPos feet) {
        if (feet.getY() <= level.getMinBuildHeight()
                || feet.getY() >= level.getMaxBuildHeight() - 1
                || !level.getWorldBorder().isWithinBounds(feet)) return false;
        BlockState feetState = level.getBlockState(feet);
        BlockState headState = level.getBlockState(feet.above());
        BlockState floorState = level.getBlockState(feet.below());
        return feetState.getCollisionShape(level, feet).isEmpty()
                && headState.getCollisionShape(level, feet.above()).isEmpty()
                && !floorState.getCollisionShape(level, feet.below()).isEmpty()
                && feetState.getFluidState().isEmpty()
                && headState.getFluidState().isEmpty()
                && floorState.getFluidState().isEmpty();
    }
}
