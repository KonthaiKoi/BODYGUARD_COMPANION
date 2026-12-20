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
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.Tags;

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
        if (companion.getWorkOrder() == CompanionWorkOrder.NONE || target == null
                || !companion.level().hasChunkAt(target)) return false;
        BlockState state = companion.level().getBlockState(target);
        return companion.getWorkOrder() == CompanionWorkOrder.PLANTING
                ? isPlantingTarget(target, state) : isValidTarget(target, state);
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
        if (companion.getWorkOrder() == CompanionWorkOrder.PLANTING) {
            plantCrop(level, target);
            target = null;
            companion.getNavigation().stop();
            workCooldown = 8;
            return;
        }
        if (isValidTarget(target, level.getBlockState(target))) {
            BlockState state = level.getBlockState(target);
            net.minecraft.world.level.block.entity.BlockEntity blockEntity = level.getBlockEntity(target);
            ItemStack tool = companion.getMainHandItem();
            Block.dropResources(state, level, target, blockEntity, companion, tool);
            level.destroyBlock(target, false, companion);
            collectNearbyDrops(target);
            ItemStack replantingItem = seedForCrop(state);
            if (!replantingItem.isEmpty() && consumeOne(replantingItem)) {
                Block replantingBlock = cropForSeed(replantingItem);
                if (replantingBlock != null) {
                    level.setBlock(target, replantingBlock.defaultBlockState(), 3);
                }
            }
            if (!tool.isEmpty() && tool.isDamageableItem()) {
                tool.hurtAndBreak(1, companion, entity -> entity.broadcastBreakEvent(EquipmentSlot.MAINHAND));
            }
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
            BlockState state = companion.level().getBlockState(pos);
            if (companion.getWorkOrder() == CompanionWorkOrder.PLANTING
                    ? !isPlantingTarget(pos, state) : !isValidTarget(pos, state)) continue;
            double distance = companion.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = pos.immutable();
            }
        }
        return best;
    }

    private void collectNearbyDrops(BlockPos center) {
        AABB area = new AABB(center).inflate(1.75D);
        for (ItemEntity itemEntity : companion.level().getEntitiesOfClass(ItemEntity.class, area)) {
            if (!itemEntity.isAlive() || itemEntity.getItem().isEmpty()) continue;
            ItemStack remaining = companion.getInventory().addItem(itemEntity.getItem().copy());
            if (remaining.isEmpty()) itemEntity.discard();
            else itemEntity.setItem(remaining);
        }
    }

    private void plantCrop(Level level, BlockPos pos) {
        if (!level.getBlockState(pos).isAir()) return;
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            ItemStack seed = companion.getInventory().getItem(slot);
            Block crop = cropForSeed(seed);
            if (crop == null || !hasSuitablePlantingSoil(pos, crop)) continue;
            if (level.setBlock(pos, crop.defaultBlockState(), 3)) {
                seed.shrink(1);
                companion.getInventory().setChanged();
            }
            return;
        }
    }

    private boolean hasSuitablePlantingSoil(BlockPos pos, Block crop) {
        BlockState soil = companion.level().getBlockState(pos.below());
        return crop == Blocks.NETHER_WART
                ? soil.is(Blocks.SOUL_SAND)
                : soil.is(Blocks.FARMLAND);
    }

    private ItemStack seedForCrop(BlockState state) {
        if (state.is(Blocks.WHEAT)) return new ItemStack(Items.WHEAT_SEEDS);
        if (state.is(Blocks.CARROTS)) return new ItemStack(Items.CARROT);
        if (state.is(Blocks.POTATOES)) return new ItemStack(Items.POTATO);
        if (state.is(Blocks.BEETROOTS)) return new ItemStack(Items.BEETROOT_SEEDS);
        if (state.is(Blocks.MELON_STEM)) return new ItemStack(Items.MELON_SEEDS);
        if (state.is(Blocks.PUMPKIN_STEM)) return new ItemStack(Items.PUMPKIN_SEEDS);
        if (state.is(Blocks.NETHER_WART)) return new ItemStack(Items.NETHER_WART);
        return ItemStack.EMPTY;
    }

    private Block cropForSeed(ItemStack stack) {
        if (stack.isEmpty()) return null;
        if (stack.is(Items.WHEAT_SEEDS)) return Blocks.WHEAT;
        if (stack.is(Items.CARROT)) return Blocks.CARROTS;
        if (stack.is(Items.POTATO)) return Blocks.POTATOES;
        if (stack.is(Items.BEETROOT_SEEDS)) return Blocks.BEETROOTS;
        if (stack.is(Items.MELON_SEEDS)) return Blocks.MELON_STEM;
        if (stack.is(Items.PUMPKIN_SEEDS)) return Blocks.PUMPKIN_STEM;
        if (stack.is(Items.NETHER_WART)) return Blocks.NETHER_WART;
        return null;
    }

    private boolean isPlantingTarget(BlockPos pos, BlockState state) {
        if (!state.isAir()) return false;
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            Block crop = cropForSeed(companion.getInventory().getItem(slot));
            if (crop != null && hasSuitablePlantingSoil(pos, crop)) return true;
        }
        return false;
    }

    private boolean consumeOne(ItemStack template) {
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            ItemStack stack = companion.getInventory().getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItem(stack, template)) {
                stack.shrink(1);
                companion.getInventory().setChanged();
                return true;
            }
        }
        return false;
    }

    private boolean isFarmHarvestTarget(BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) return true;
        if (state.is(Blocks.NETHER_WART)) return state.getValue(NetherWartBlock.AGE) >= 3;

        // Harvest only the upper segments of renewable plants. The bottom
        // block is deliberately left in place so the farm can keep growing.
        boolean stackedPlant = state.is(Blocks.SUGAR_CANE)
                || state.is(Blocks.CACTUS) || state.is(Blocks.BAMBOO);
        return stackedPlant
                && companion.level().getBlockState(pos.below()).is(state.getBlock())
                && !companion.level().getBlockState(pos.above()).is(state.getBlock());
    }

    private boolean isValidTarget(BlockPos pos, BlockState state) {
        return switch (companion.getWorkOrder()) {
            case WOODCUTTING -> state.is(BlockTags.LOGS) && companion.getMainHandItem().isCorrectToolForDrops(state);
            case STONE_MINING -> (state.is(BlockTags.BASE_STONE_OVERWORLD)
                    || state.is(BlockTags.BASE_STONE_NETHER)
                    || state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE))
                    && companion.getMainHandItem().isCorrectToolForDrops(state);
            case ORE_MINING -> (state.is(Tags.Blocks.ORES) || state.is(BlockTags.COAL_ORES)
                    || state.is(BlockTags.IRON_ORES) || state.is(BlockTags.COPPER_ORES)
                    || state.is(BlockTags.GOLD_ORES) || state.is(BlockTags.REDSTONE_ORES)
                    || state.is(BlockTags.LAPIS_ORES) || state.is(BlockTags.DIAMOND_ORES)
                    || state.is(BlockTags.EMERALD_ORES))
                    && companion.getMainHandItem().isCorrectToolForDrops(state);
            case FARMING -> isFarmHarvestTarget(pos, state);
            case PLANTING -> state.isAir();
            default -> false;
        };
    }
}
