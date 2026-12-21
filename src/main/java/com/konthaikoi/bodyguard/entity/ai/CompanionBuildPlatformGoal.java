package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionWorkStatus;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.event.level.BlockEvent;

/** Builds a safe platform or short wall from approved blocks in the Companion's own inventory. */
public final class CompanionBuildPlatformGoal extends Goal {
    private static final double BUILD_REACH_SQR = 25.0D;
    private static final int BUILD_INTERVAL_TICKS = 10;
    private final BodyguardEntity companion;
    private final List<BlockPos> targets = new ArrayList<>();
    private int targetIndex;
    private int cooldown;
    private int failedPathAttempts;
    private int retryCooldown;

    public CompanionBuildPlatformGoal(BodyguardEntity companion) {
        this.companion = companion;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (companion.level().isClientSide) return false;
        CompanionWorkOrder order = companion.getWorkOrder();
        if (!isConstructionOrder(order)) {
            retryCooldown = 0;
            return false;
        }
        if (retryCooldown > 0) {
            retryCooldown--;
            return false;
        }
        Level level = companion.level();
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
            return false;
        }
        targets.clear();
        targetIndex = 0;
        Direction facing = companion.getDirection();
        BlockPos origin = companion.blockPosition().relative(facing, 2)
                .relative(facing.getClockWise(), -1);
        boolean wall = order == CompanionWorkOrder.BUILD_WALL;
        int height = wall ? 2 : 1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < 3; x++) {
                for (int z = 0; z < (wall ? 1 : 3); z++) {
                    BlockPos target = origin.relative(facing.getClockWise(), x)
                            .relative(facing, z).above(y);
                    BlockPos support = target.below();
                    if (!level.hasChunkAt(target) || !level.hasChunkAt(support)
                            || !level.getWorldBorder().isWithinBounds(target)) {
                        companion.setWorkStatus(CompanionWorkStatus.UNREACHABLE);
                        targets.clear();
                        return false;
                    }
                    BlockState existing = level.getBlockState(target);
                    if (!existing.isAir()) {
                        if (isApprovedMaterial(existing, target, level)) continue;
                        companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
                        targets.clear();
                        return false;
                    }
                    // The upper row is allowed to rely on the lower row only
                    // because every lower-row target is queued before it.
                    boolean queuedSupport = wall && y == 1 && targets.contains(support);
                    if (!queuedSupport && !isSafeSupport(level, support, target)) {
                        companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
                        targets.clear();
                        return false;
                    }
                    targets.add(target);
                }
            }
        }
        if (targets.isEmpty()) {
            finishOrder();
            return false;
        }
        if (findMaterialSlot(targets.get(0)) < 0) {
            companion.setWorkStatus(CompanionWorkStatus.WAITING_FOR_SUPPLIES);
            targets.clear();
            return false;
        }
        companion.setWorkStatus(CompanionWorkStatus.SEARCHING);
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return companion.isAlive()
                && isConstructionOrder(companion.getWorkOrder())
                && companion.getWorkStatus() != CompanionWorkStatus.BLOCKED_BY_RULES
                && targetIndex < targets.size();
    }

    @Override
    public void start() {
        cooldown = 0;
        failedPathAttempts = 0;
        companion.setWorkStatus(CompanionWorkStatus.WORKING);
    }

    @Override
    public void tick() {
        if (targetIndex >= targets.size()) {
            finishOrder();
            return;
        }
        if (cooldown-- > 0) return;
        BlockPos target = targets.get(targetIndex);
        Level level = companion.level();
        if (!level.hasChunkAt(target) || !level.hasChunkAt(target.below())
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
            companion.getNavigation().stop();
            return;
        }
        if (companion.distanceToSqr(target.getX() + 0.5D, target.getY() + 0.5D,
                target.getZ() + 0.5D) > BUILD_REACH_SQR) {
            if (cooldown-- <= 0 || companion.getNavigation().isDone()) {
                companion.getNavigation().moveTo(target.getX() + 0.5D, target.getY(),
                        target.getZ() + 0.5D, 1.0D);
                cooldown = 10;
                if (companion.getNavigation().isDone()) failedPathAttempts++;
                else failedPathAttempts = 0;
                if (failedPathAttempts >= 6) {
                    retryCooldown = 40;
                    targetIndex = targets.size();
                    companion.getNavigation().stop();
                    companion.setWorkStatus(CompanionWorkStatus.UNREACHABLE);
                    return;
                }
            }
            companion.setWorkStatus(CompanionWorkStatus.MOVING);
            return;
        }
        failedPathAttempts = 0;
        if (!level.getBlockState(target).isAir() || !isSafeSupport(level, target.below(), target)) {
            companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
            return;
        }
        int slot = findMaterialSlot(target);
        if (slot < 0) {
            companion.setWorkStatus(CompanionWorkStatus.WAITING_FOR_SUPPLIES);
            return;
        }
        ItemStack stack = companion.getInventory().getItem(slot);
        BlockState placed = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
        if (!isApprovedMaterial(placed, target, level) || !placed.canSurvive(level, target)) {
            companion.setWorkStatus(CompanionWorkStatus.WAITING_FOR_SUPPLIES);
            return;
        }
        BlockSnapshot snapshot = BlockSnapshot.create(level.dimension(), level, target);
        if (!level.setBlock(target, placed, 3)) {
            companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
            return;
        }
        BlockEvent.EntityPlaceEvent event = new BlockEvent.EntityPlaceEvent(
                snapshot, level.getBlockState(target.below()), companion);
        if (MinecraftForge.EVENT_BUS.post(event)) {
            snapshot.restore(true, false);
            companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
            return;
        }
        stack.shrink(1);
        if (stack.isEmpty()) companion.getInventory().setItem(slot, ItemStack.EMPTY);
        companion.getInventory().setChanged();
        companion.swing(InteractionHand.MAIN_HAND);
        companion.getNavigation().stop();
        targetIndex++;
        companion.setWorkStatus(CompanionWorkStatus.WORKING);
        cooldown = BUILD_INTERVAL_TICKS;
        if (targetIndex >= targets.size()) finishOrder();
    }

    @Override
    public void stop() {
        companion.getNavigation().stop();
        targets.clear();
        targetIndex = 0;
    }

    private boolean isConstructionOrder(CompanionWorkOrder order) {
        return order == CompanionWorkOrder.BUILD_PLATFORM || order == CompanionWorkOrder.BUILD_WALL;
    }

    private int findMaterialSlot(BlockPos target) {
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            ItemStack stack = companion.getInventory().getItem(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) continue;
            if (isApprovedMaterial(blockItem.getBlock().defaultBlockState(), target, companion.level())) return slot;
        }
        return -1;
    }

    private boolean isSafeSupport(Level level, BlockPos support, BlockPos target) {
        BlockState state = level.getBlockState(support);
        return state.isFaceSturdy(level, support, Direction.UP)
                && level.getFluidState(support).isEmpty()
                && level.getFluidState(target).isEmpty()
                && !isHazard(state);
    }

    private boolean isApprovedMaterial(BlockState state, BlockPos pos, Level level) {
        boolean allowed = state.is(BlockTags.PLANKS)
                || state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.WOOL)
                || state.is(BlockTags.LOGS);
        return allowed && state.isSolid() && !state.hasBlockEntity()
                && !(state.getBlock() instanceof FallingBlock)
                && state.getBlock() != Blocks.TNT
                && state.getBlock() != Blocks.MAGMA_BLOCK
                && state.getFluidState().isEmpty()
                && !state.getCollisionShape(level, pos).isEmpty();
    }

    private boolean isHazard(BlockState state) {
        return state.is(Blocks.CACTUS) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.POWDER_SNOW);
    }

    private void finishOrder() {
        companion.getNavigation().stop();
        boolean committed = CompanionLifecycleService.completeWorkOrderForCompanion(companion);
        companion.setWorkStatus(committed ? CompanionWorkStatus.IDLE : CompanionWorkStatus.UNREACHABLE);
        targets.clear();
    }
}
