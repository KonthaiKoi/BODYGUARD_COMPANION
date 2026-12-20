package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;

/**
 * Simple server-side gathering work. It respects mobGriefing, only breaks
 * explicitly supported resource blocks, and leaves drops in the world.
 */
public final class CompanionWorkGoal extends Goal {
    private final BodyguardEntity companion;
    private BlockPos target;
    private int scanCooldown;
    private int workCooldown;

    public CompanionWorkGoal(BodyguardEntity companion) {
        this.companion = companion;
        this.setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        if (companion.getWorkOrder() == CompanionWorkOrder.NONE || companion.level().isClientSide) return false;
        if (scanCooldown-- > 0) return false;
        scanCooldown = 20;
        target = findTarget();
        return target != null;
    }

    @Override
    public boolean canContinueToUse() {
        return companion.getWorkOrder() != CompanionWorkOrder.NONE && target != null
                && companion.level().hasChunkAt(target) && isValidTarget(companion.level().getBlockState(target));
    }

    @Override
    public void start() {
        workCooldown = 0;
    }

    @Override
    public void tick() {
        if (target == null) return;
        companion.getNavigation().moveTo(target.getX() + 0.5D, target.getY(), target.getZ() + 0.5D, 1.0D);
        if (workCooldown > 0) {
            workCooldown--;
            return;
        }
        if (companion.distanceToSqr(target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D) > 6.25D) return;
        Level level = companion.level();
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            target = null;
            return;
        }
        if (isValidTarget(level.getBlockState(target))) {
            BlockState state = level.getBlockState(target);
            net.minecraft.world.level.block.entity.BlockEntity blockEntity = level.getBlockEntity(target);
            Block.dropResources(state, level, target, blockEntity, companion, companion.getMainHandItem());
            level.destroyBlock(target, false, companion);
            workCooldown = 12;
        }
        target = null;
        companion.getNavigation().stop();
    }

    @Override
    public void stop() {
        target = null;
        companion.getNavigation().stop();
    }

    private BlockPos findTarget() {
        BlockPos origin = companion.blockPosition();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-12, -4, -12), origin.offset(12, 4, 12))) {
            if (!companion.level().hasChunkAt(pos)) continue;
            if (!isValidTarget(companion.level().getBlockState(pos))) continue;
            double distance = companion.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.immutable();
            }
        }
        return best;
    }

    private boolean isValidTarget(BlockState state) {
        return switch (companion.getWorkOrder()) {
            case WOODCUTTING -> state.is(BlockTags.LOGS) && companion.getMainHandItem().isCorrectToolForDrops(state);
            case STONE_MINING -> (state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE))
                    && companion.getMainHandItem().isCorrectToolForDrops(state);
            case ORE_MINING -> (state.is(BlockTags.COAL_ORES) || state.is(BlockTags.IRON_ORES)
                    || state.is(BlockTags.COPPER_ORES) || state.is(BlockTags.GOLD_ORES)
                    || state.is(BlockTags.REDSTONE_ORES) || state.is(BlockTags.LAPIS_ORES)
                    || state.is(BlockTags.DIAMOND_ORES) || state.is(BlockTags.EMERALD_ORES))
                    && companion.getMainHandItem().isCorrectToolForDrops(state);
            case FARMING -> state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
            default -> false;
        };
    }
}
