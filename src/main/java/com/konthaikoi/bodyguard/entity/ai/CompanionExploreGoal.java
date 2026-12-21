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

/** Walks a saved square-spiral route; it never teleports into target chunks. */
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
    }

    @Override
    public void tick() {
        if (!(companion.level() instanceof ServerLevel level)) return;
        Plan plan = CompanionExplorationService.getPlan(companion);
        if (plan == null || !plan.active() || plan.paused()) return;

        ChunkPos target = new ChunkPos(plan.targetChunkX(), plan.targetChunkZ());
        if (!target.equals(targetChunk)) {
            targetChunk = target;
            waypoint = null;
            loadWaitTicks = 0;
            pathFailures = 0;
            ticksOnChunk = 0;
            pathCooldown = 0;
        }

        CompanionExplorationService.ensureChunkTickets(companion, target);
        if (companion.chunkPosition().equals(target)) {
            CompanionExplorationService.scanLoadedChunk(companion, level, target);
            CompanionExplorationService.advance(companion, false);
            targetChunk = null;
            waypoint = null;
            return;
        }

        if (!level.getChunkSource().hasChunk(target.x, target.z)) {
            if (++loadWaitTicks >= CHUNK_LOAD_TIMEOUT_TICKS) {
                CompanionExplorationService.advance(companion, true);
                targetChunk = null;
                waypoint = null;
            }
            return;
        }
        loadWaitTicks = 0;
        if (++ticksOnChunk >= MAX_TICKS_PER_CHUNK) {
            CompanionExplorationService.advance(companion, true);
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
                        CompanionExplorationService.advance(companion, true);
                        targetChunk = null;
                    }
                }
                return;
            }
        }

        companion.getLookControl().setLookAt(
                waypoint.getX() + 0.5D, waypoint.getY(), waypoint.getZ() + 0.5D,
                25.0F, companion.getMaxHeadXRot());
        if (pathCooldown-- <= 0 || companion.getNavigation().isDone()) {
            pathCooldown = PATH_RETRY_TICKS;
            boolean started = companion.getNavigation().moveTo(
                    waypoint.getX() + 0.5D, waypoint.getY(), waypoint.getZ() + 0.5D, 1.0D);
            if (started) pathFailures = 0;
            else if (++pathFailures >= MAX_PATH_FAILURES) {
                CompanionExplorationService.advance(companion, true);
                targetChunk = null;
                waypoint = null;
                companion.getNavigation().stop();
            }
        }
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
                if (feet.getY() <= level.getMinBuildHeight()
                        || feet.getY() >= level.getMaxBuildHeight() - 1
                        || !level.getWorldBorder().isWithinBounds(feet)) continue;
                BlockState feetState = level.getBlockState(feet);
                BlockState headState = level.getBlockState(feet.above());
                BlockState floorState = level.getBlockState(feet.below());
                if (!feetState.getCollisionShape(level, feet).isEmpty()
                        || !headState.getCollisionShape(level, feet.above()).isEmpty()
                        || floorState.getCollisionShape(level, feet.below()).isEmpty()
                        || !feetState.getFluidState().isEmpty()
                        || !headState.getFluidState().isEmpty()
                        || !floorState.getFluidState().isEmpty()) continue;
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
}
