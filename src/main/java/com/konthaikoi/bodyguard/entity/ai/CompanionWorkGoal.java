package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionWorkStatus;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.Tags;
import net.minecraftforge.common.IPlantable;

/**
 * Server-side companion work AI.
 *
 * Work targets are approached from a reachable neighboring block instead of
 * asking the navigator to walk into the block being harvested. Woodcutting is
 * tree-oriented: it finds a rooted log cluster with a leaf canopy, approaches
 * its base, then harvests the connected logs over several ticks.
 */
public final class CompanionWorkGoal extends Goal {
    private static final int MAX_TREE_LOGS = 512;
    private static final int TREE_CLEANUP_TICKS = 50;
    // Path creation is relatively expensive. Rank nearby work targets first,
    // then ask the navigator about only a bounded shortlist.
    private static final int MAX_PATH_CANDIDATES = 24;
    private static final long FAILED_TARGET_RETRY_TICKS = 600L;

    private final BodyguardEntity companion;
    private BlockPos target;
    private BlockPos approach;
    private BlockPos treeAnchor;
    private List<BlockPos> treeLogs = List.of();
    private AABB treeBounds;
    private int treeLogIndex;
    private int scanCooldown;
    private int workCooldown;
    private int navigationCooldown;
    private int navigationFailures;
    private int cleanupTicks;
    private BlockPos lastFailedTreeRoot;
    private long lastFailedTreeRootAt = Long.MIN_VALUE;
    private final Map<BlockPos, Long> failedTargets = new HashMap<>();
    private CompanionWorkOrder lastOrder = CompanionWorkOrder.NONE;

    public CompanionWorkGoal(BodyguardEntity companion) {
        this.companion = companion;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        CompanionWorkOrder order = companion.getWorkOrder();
        if (companion.level().isClientSide) return false;
        if (order == CompanionWorkOrder.NONE) {
            companion.setWorkStatus(CompanionWorkStatus.IDLE);
            return false;
        }
        // Item collection has its own navigation goal and status reporting.
        if (order == CompanionWorkOrder.COLLECT_ITEMS || order == CompanionWorkOrder.BUILD_PLATFORM
                || order == CompanionWorkOrder.BUILD_WALL) return false;
        if (!companion.level().getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
            return false;
        }
        if (companion.getWorkStatus() == CompanionWorkStatus.INVENTORY_FULL) {
            if (!companion.hasInventoryCapacity()) return false;
            companion.setWorkStatus(CompanionWorkStatus.SEARCHING);
        }
        if (order != lastOrder) {
            failedTargets.clear();
            lastFailedTreeRoot = null;
            lastFailedTreeRootAt = Long.MIN_VALUE;
            lastOrder = order;
        }
        if (scanCooldown-- > 0) return false;
        scanCooldown = 12;
        pruneExpiredFailedTargets();
        companion.setWorkStatus(CompanionWorkStatus.SEARCHING);

        if (order == CompanionWorkOrder.WOODCUTTING) {
            TreeWorkPlan plan = findTreePlan();
            if (plan == null) {
                boolean hasSupplies = hasRequiredSupplies(order);
                companion.setWorkStatus(hasSupplies
                        ? CompanionWorkStatus.NO_TARGET : CompanionWorkStatus.WAITING_FOR_SUPPLIES);
                if (hasSupplies) CompanionLifecycleService.advanceWorkOrderForCompanion(companion);
                return false;
            }
            target = plan.anchor();
            treeAnchor = plan.anchor();
            approach = plan.approach();
            treeLogs = plan.logs();
            treeBounds = plan.bounds();
            treeLogIndex = 0;
            cleanupTicks = 0;
            navigationFailures = 0;
            navigationCooldown = 0;
            companion.setWorkStatus(CompanionWorkStatus.MOVING);
            return true;
        }

        clearTreePlan();
        target = findTarget();
        if (target == null) {
            boolean hasSupplies = hasRequiredSupplies(order);
            companion.setWorkStatus(hasSupplies
                    ? CompanionWorkStatus.NO_TARGET : CompanionWorkStatus.WAITING_FOR_SUPPLIES);
            if (hasSupplies) CompanionLifecycleService.advanceWorkOrderForCompanion(companion);
            return false;
        }
        // findTarget() already selected and validated the approach position.
        // Re-running path creation here would duplicate the most expensive part
        // of the scan and could overwrite the selected reachable position.
        if (approach == null) {
            companion.setWorkStatus(CompanionWorkStatus.UNREACHABLE);
            return false;
        }
        companion.setWorkStatus(CompanionWorkStatus.MOVING);
        return true;
    }

    private boolean hasRequiredSupplies(CompanionWorkOrder order) {
        if (order == CompanionWorkOrder.STONE_MINING || order == CompanionWorkOrder.ORE_MINING) {
            // Check actual nearby block harvest requirements instead of guessing
            // from the held item's class, so compatible modded tools still work.
            boolean matchingBlockFound = false;
            BlockPos origin = companion.blockPosition();
            int radius = companion.getWorkRadius();
            int verticalRange = Math.max(2, radius / 3);
            for (BlockPos pos : BlockPos.betweenClosed(
                    origin.offset(-radius, -verticalRange, -radius),
                    origin.offset(radius, verticalRange, radius))) {
                if (!companion.level().hasChunkAt(pos)) continue;
                BlockState state = companion.level().getBlockState(pos);
                if (!isMiningCandidate(order, state)) continue;
                matchingBlockFound = true;
                if (hasSuitableTool(state)) return true;
            }
            // No candidate means the worker has supplies but nothing to mine.
            // Candidates with no suitable tool mean the owner needs to equip one.
            return !matchingBlockFound;
        }
        if (order == CompanionWorkOrder.PLANTING) {
            for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
                if (isSupportedSeed(companion.getInventory().getItem(slot))) return true;
            }
            return false;
        }
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        CompanionWorkOrder order = companion.getWorkOrder();
        if (order == CompanionWorkOrder.NONE || order == CompanionWorkOrder.COLLECT_ITEMS
                || order == CompanionWorkOrder.BUILD_PLATFORM) return false;
        if (companion.getWorkStatus() == CompanionWorkStatus.BLOCKED_BY_RULES) return false;
        if (companion.getWorkStatus() == CompanionWorkStatus.INVENTORY_FULL
                && !companion.hasInventoryCapacity()) return false;
        if (order == CompanionWorkOrder.WOODCUTTING) {
            return treeAnchor != null && (treeLogIndex < treeLogs.size() || cleanupTicks > 0)
                    && companion.level().hasChunkAt(treeAnchor);
        }
        if (target == null || !companion.level().hasChunkAt(target)) return false;
        BlockState state = companion.level().getBlockState(target);
        return order == CompanionWorkOrder.PLANTING
                ? isPlantingTarget(target, state) : isValidTarget(target, state);
    }

    @Override
    public void start() {
        workCooldown = 0;
        navigationCooldown = 0;
        navigationFailures = 0;
        companion.setWorkStatus(CompanionWorkStatus.MOVING);
    }

    @Override
    public void tick() {
        if (target == null) return;
        if (companion.getWorkOrder() == CompanionWorkOrder.WOODCUTTING) {
            tickWoodcutting();
            return;
        }

        companion.getLookControl().setLookAt(
                target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D, 30.0F, 30.0F);
        if (approach == null) {
            target = null;
            companion.getNavigation().stop();
            return;
        }
        if (navigationCooldown-- <= 0 || companion.getNavigation().isDone()) {
            boolean pathStarted = companion.getNavigation().moveTo(
                    approach.getX() + 0.5D, approach.getY(), approach.getZ() + 0.5D, 1.0D);
            navigationCooldown = 10;
            if (!pathStarted && companion.distanceToSqr(
                    approach.getX() + 0.5D, approach.getY(), approach.getZ() + 0.5D) > 4.0D) {
                navigationFailures++;
            } else if (pathStarted) {
                navigationFailures = 0;
            }
            if (navigationFailures >= 8) {
                failedTargets.put(target.immutable(), companion.level().getGameTime());
                companion.setWorkStatus(CompanionWorkStatus.UNREACHABLE);
                target = null;
                approach = null;
                companion.getNavigation().stop();
                return;
            }
        }
        if (workCooldown > 0) {
            workCooldown--;
            return;
        }
        if (companion.distanceToSqr(
                target.getX() + 0.5D, target.getY() + 0.5D, target.getZ() + 0.5D) > 6.25D) {
            companion.setWorkStatus(CompanionWorkStatus.MOVING);
            return;
        }
        companion.setWorkStatus(CompanionWorkStatus.WORKING);

        Level level = companion.level();
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
            target = null;
            companion.getNavigation().stop();
            return;
        }
        if (companion.getWorkStatus() == CompanionWorkStatus.INVENTORY_FULL
                && !companion.hasInventoryCapacity()) return;

        if (companion.getWorkOrder() == CompanionWorkOrder.PLANTING) {
            companion.setWorkStatus(CompanionWorkStatus.WORKING);
            plantCrop(level, target);
            target = null;
            companion.getNavigation().stop();
            workCooldown = 8;
            return;
        }

        BlockState state = level.getBlockState(target);
        if (isValidTarget(target, state)) {
            BlockPos harvestedPos = target;
            net.minecraft.world.level.block.entity.BlockEntity blockEntity = level.getBlockEntity(harvestedPos);
            ItemStack tool = equipBestToolFor(state);
            companion.swing(InteractionHand.MAIN_HAND);
            level.levelEvent(2001, harvestedPos, Block.getId(state));
            Block.dropResources(state, level, harvestedPos, blockEntity, companion, tool);
            level.destroyBlock(harvestedPos, false, companion);
            collectNearbyDrops(harvestedPos);
            ItemStack replantingItem = seedForCrop(state, harvestedPos);
            if (!replantingItem.isEmpty()) {
                BlockState replantingState = plantingStateForSeed(replantingItem, harvestedPos);
                if (replantingState != null && replantingState.canSurvive(level, harvestedPos)
                        && consumeOne(replantingItem)) {
                    level.setBlock(harvestedPos, replantingState, 3);
                }
            }
            damageTool(tool);
            workCooldown = 8;
        }
        target = null;
        approach = null;
        companion.getNavigation().stop();
        if (companion.getWorkStatus() != CompanionWorkStatus.INVENTORY_FULL
                && companion.getWorkStatus() != CompanionWorkStatus.BLOCKED_BY_RULES
                && companion.getWorkStatus() != CompanionWorkStatus.UNREACHABLE) {
            companion.setWorkStatus(CompanionWorkStatus.SEARCHING);
        }
    }

    private void tickWoodcutting() {
        Level level = companion.level();
        if (!level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) {
            companion.setWorkStatus(CompanionWorkStatus.BLOCKED_BY_RULES);
            abortWoodcutting();
            return;
        }
        if (companion.getWorkStatus() == CompanionWorkStatus.INVENTORY_FULL
                && !companion.hasInventoryCapacity()) return;

        companion.getLookControl().setLookAt(
                treeAnchor.getX() + 0.5D, treeAnchor.getY() + 0.5D, treeAnchor.getZ() + 0.5D, 30.0F, 30.0F);

        // Skip logs already removed by leaf-decay or another world action.
        while (treeLogIndex < treeLogs.size()) {
            BlockPos candidate = treeLogs.get(treeLogIndex);
            if (level.hasChunkAt(candidate) && level.getBlockState(candidate).is(BlockTags.LOGS)) break;
            treeLogIndex++;
        }

        if (treeLogIndex >= treeLogs.size()) {
            if (cleanupTicks <= 0) cleanupTicks = TREE_CLEANUP_TICKS;
            collectTreeDrops();
            cleanupTicks--;
            if (cleanupTicks <= 0) {
                target = null;
                companion.getNavigation().stop();
            }
            return;
        }

        if (navigationCooldown-- <= 0 || companion.getNavigation().isDone()) {
            companion.getNavigation().moveTo(
                    approach.getX() + 0.5D, approach.getY(), approach.getZ() + 0.5D, 1.0D);
            navigationCooldown = 10;
        }

        double distanceToTreeBase = companion.distanceToSqr(
                treeAnchor.getX() + 0.5D, treeAnchor.getY() + 0.5D, treeAnchor.getZ() + 0.5D);
        if (distanceToTreeBase > 9.0D) {
            if (companion.getNavigation().isDone()) navigationFailures++;
            else navigationFailures = 0;
            if (navigationFailures > 10) {
                // Abandon this tree and choose another instead of standing in place forever.
                lastFailedTreeRoot = treeAnchor.immutable();
                lastFailedTreeRootAt = companion.level().getGameTime();
                companion.setWorkStatus(CompanionWorkStatus.UNREACHABLE);
                abortWoodcutting();
            } else {
                companion.setWorkStatus(CompanionWorkStatus.MOVING);
            }
            return;
        }
        navigationFailures = 0;

        if (workCooldown > 0) {
            companion.setWorkStatus(CompanionWorkStatus.WORKING);
            workCooldown--;
            return;
        }

        BlockPos logPos = treeLogs.get(treeLogIndex);
        double logDistance = companion.distanceToSqr(
                logPos.getX() + 0.5D, logPos.getY() + 0.5D, logPos.getZ() + 0.5D);
        if (logDistance > 36.0D) {
            BlockPos alternateApproach = findApproach(logPos);
            if (alternateApproach == null) {
                companion.setWorkStatus(CompanionWorkStatus.UNREACHABLE);
                treeLogIndex++;
                return;
            }
            approach = alternateApproach;
            companion.getNavigation().moveTo(
                    approach.getX() + 0.5D, approach.getY(), approach.getZ() + 0.5D, 1.0D);
            navigationCooldown = 10;
            return;
        }
        BlockState state = level.getBlockState(logPos);
        if (state.is(BlockTags.LOGS)) {
            net.minecraft.world.level.block.entity.BlockEntity blockEntity = level.getBlockEntity(logPos);
            ItemStack tool = equipBestToolFor(state);
            companion.swing(InteractionHand.MAIN_HAND);
            level.levelEvent(2001, logPos, Block.getId(state));
            Block.dropResources(state, level, logPos, blockEntity, companion, tool);
            damageTool(tool);
            level.destroyBlock(logPos, false, companion);
            collectTreeDrops();
            workCooldown = 6 + companion.getRandom().nextInt(4);
        }
        treeLogIndex++;
    }

    @Override
    public void stop() {
        target = null;
        approach = null;
        clearTreePlan();
        companion.getNavigation().stop();
    }

    private void abortWoodcutting() {
        target = null;
        approach = null;
        clearTreePlan();
        companion.getNavigation().stop();
    }

    /** Expire blocked targets so player-made terrain changes can make them usable again. */
    private void pruneExpiredFailedTargets() {
        long now = companion.level().getGameTime();
        failedTargets.entrySet().removeIf(entry -> now - entry.getValue() >= FAILED_TARGET_RETRY_TICKS);
        if (lastFailedTreeRoot != null && now - lastFailedTreeRootAt >= FAILED_TARGET_RETRY_TICKS) {
            lastFailedTreeRoot = null;
            lastFailedTreeRootAt = Long.MIN_VALUE;
        }
    }

    private void clearTreePlan() {
        treeAnchor = null;
        treeLogs = List.of();
        treeBounds = null;
        treeLogIndex = 0;
        cleanupTicks = 0;
        navigationFailures = 0;
    }

    private boolean hasSuitableTool(BlockState state) {
        ItemStack held = companion.getMainHandItem();
        if (!held.isEmpty() && held.isCorrectToolForDrops(state)
                && (!held.isDamageableItem()
                || held.getDamageValue() < held.getMaxDamage() - 1)) return true;
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            ItemStack candidate = companion.getInventory().getItem(slot);
            if (!candidate.isEmpty() && candidate.isCorrectToolForDrops(state)
                    && (!candidate.isDamageableItem()
                    || candidate.getDamageValue() < candidate.getMaxDamage() - 1)) return true;
        }
        return false;
    }

    /**
     * Selects the best matching utility tool from the Companion's own inventory.
     * Items are swapped rather than copied, preserving every stack and its NBT.
     */
    private ItemStack equipBestToolFor(BlockState state) {
        ItemStack held = companion.getMainHandItem();
        int bestSlot = -1;
        boolean heldToolUsable = !held.isEmpty() && held.isCorrectToolForDrops(state)
                && (!held.isDamageableItem()
                || held.getDamageValue() < held.getMaxDamage() - 1);
        float bestSpeed = heldToolUsable ? held.getDestroySpeed(state) : 1.0F;
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            ItemStack candidate = companion.getInventory().getItem(slot);
            if (candidate.isEmpty() || !candidate.isCorrectToolForDrops(state)
                    || (candidate.isDamageableItem()
                    && candidate.getDamageValue() >= candidate.getMaxDamage() - 1)) continue;
            float speed = candidate.getDestroySpeed(state);
            if (speed > bestSpeed) {
                bestSpeed = speed;
                bestSlot = slot;
            }
        }
        if (bestSlot < 0) return held;
        ItemStack selected = companion.getInventory().getItem(bestSlot);
        companion.getInventory().setItem(bestSlot, held);
        companion.setItemSlot(EquipmentSlot.MAINHAND, selected);
        return selected;
    }

    private void damageTool(ItemStack tool) {
        if (!tool.isEmpty() && tool.isDamageableItem()) {
            tool.hurtAndBreak(1, companion,
                    entity -> entity.broadcastBreakEvent(EquipmentSlot.MAINHAND));
        }
    }

    private BlockPos findTarget() {
        BlockPos origin = companion.blockPosition();
        List<BlockPos> candidates = new ArrayList<>();
        int radius = companion.getWorkRadius();
        int verticalRange = Math.max(2, radius / 3);
        boolean planting = companion.getWorkOrder() == CompanionWorkOrder.PLANTING;

        // First perform inexpensive block/tag checks across the work area.
        // Do not create a navigation path for every matching block.
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-radius, -verticalRange, -radius),
                origin.offset(radius, verticalRange, radius))) {
            if (!companion.level().hasChunkAt(pos)) continue;
            BlockPos immutablePos = pos.immutable();
            if (failedTargets.containsKey(immutablePos)) continue;
            BlockState state = companion.level().getBlockState(pos);
            if (planting ? !isPlantingTarget(pos, state) : !isValidTarget(pos, state)) continue;
            candidates.add(immutablePos);
        }

        // The nearest targets are normally the best choice. Sorting first
        // bounds expensive path checks and prevents large ore fields or farms
        // from causing a burst of thousands of pathfinding requests.
        candidates.sort(Comparator.comparingDouble(pos -> companion.distanceToSqr(
                pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)));

        int pathChecks = 0;
        for (BlockPos candidate : candidates) {
            if (!planting && pathChecks++ >= MAX_PATH_CANDIDATES) break;
            BlockPos candidateApproach = planting ? candidate : findApproach(candidate);
            if (candidateApproach == null) continue;
            approach = candidateApproach;
            return candidate;
        }
        approach = null;
        return null;
    }

    private TreeWorkPlan findTreePlan() {
        BlockPos origin = companion.blockPosition();
        TreeWorkPlan best = null;
        double bestDistance = Double.MAX_VALUE;
        Set<BlockPos> examinedLogs = new HashSet<>();
        int radius = companion.getWorkRadius();
        int verticalRange = Math.max(2, radius / 3);

        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-radius, -verticalRange, -radius),
                origin.offset(radius, verticalRange, radius))) {
            if (!companion.level().hasChunkAt(pos)) continue;
            BlockPos root = pos.immutable();
            BlockState state = companion.level().getBlockState(root);
            if (!state.is(BlockTags.LOGS) || !isTreeRoot(root) || examinedLogs.contains(root)
                    || root.equals(lastFailedTreeRoot)) continue;

            List<BlockPos> logs = collectConnectedLogs(root);
            examinedLogs.addAll(logs);
            if (logs.size() < 3 || !hasLeafCanopy(logs)) continue;

            BlockPos candidateApproach = findTreeApproach(root);
            if (candidateApproach == null) continue;
            double distance = companion.distanceToSqr(
                    root.getX() + 0.5D, root.getY() + 0.5D, root.getZ() + 0.5D);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = new TreeWorkPlan(root, candidateApproach, logs, boundsFor(logs));
            }
        }
        return best;
    }

    private boolean isTreeRoot(BlockPos pos) {
        BlockPos below = pos.below();
        if (!companion.level().hasChunkAt(below)) return false;
        BlockState belowState = companion.level().getBlockState(below);
        return !belowState.isAir() && !belowState.is(BlockTags.LOGS)
                && belowState.getFluidState().isEmpty();
    }

    private List<BlockPos> collectConnectedLogs(BlockPos root) {
        List<BlockPos> result = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> pending = new ArrayDeque<>();
        pending.add(root.immutable());
        visited.add(root.immutable());

        while (!pending.isEmpty() && result.size() < MAX_TREE_LOGS) {
            BlockPos current = pending.removeFirst();
            if (!companion.level().hasChunkAt(current)
                    || !companion.level().getBlockState(current).is(BlockTags.LOGS)) continue;
            result.add(current.immutable());

            // 26-way adjacency handles branches and common modded tree shapes.
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos neighbor = current.offset(dx, dy, dz).immutable();
                        if (visited.add(neighbor) && companion.level().hasChunkAt(neighbor)
                                && companion.level().getBlockState(neighbor).is(BlockTags.LOGS)) {
                            pending.addLast(neighbor);
                        }
                    }
                }
            }
        }
        result.sort(Comparator.comparingInt(BlockPos::getY));
        return result;
    }

    private boolean hasLeafCanopy(List<BlockPos> logs) {
        int topY = logs.stream().mapToInt(BlockPos::getY).max().orElse(companion.blockPosition().getY());
        BlockPos top = logs.stream().filter(pos -> pos.getY() == topY).findFirst()
                .orElse(companion.blockPosition());
        int leaves = 0;
        for (int dx = -6; dx <= 6; dx++) {
            for (int dy = -4; dy <= 5; dy++) {
                for (int dz = -6; dz <= 6; dz++) {
                    BlockPos pos = top.offset(dx, dy, dz);
                    if (!companion.level().hasChunkAt(pos)) continue;
                    if (companion.level().getBlockState(pos).is(BlockTags.LEAVES) && ++leaves >= 3) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private AABB boundsFor(List<BlockPos> logs) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos pos : logs) {
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        // Include the leaf canopy around the connected logs so falling saplings
        // and other tree drops can be collected while the worker remains nearby.
        return new AABB(minX - 8.0D, minY - 2.0D, minZ - 8.0D,
                maxX + 9.0D, maxY + 8.0D, maxZ + 9.0D);
    }

    private BlockPos findApproach(BlockPos blockPos) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        Level level = companion.level();

        // The nearest four neighbors are not always standable, especially
        // inside caves and uneven terrain. Search a small walkable ring and
        // let the navigator choose the actual route to a reachable position.
        for (int radius = 1; radius <= 2; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = -1; dy <= 1; dy++) {
                        BlockPos candidate = blockPos.offset(dx, dy, dz);
                        if (!isStandablePosition(candidate)) continue;
                        var path = companion.getNavigation().createPath(candidate, 0);
                        if (path == null || !path.canReach()) continue;

                        double distance = companion.distanceToSqr(
                                candidate.getX() + 0.5D, candidate.getY(), candidate.getZ() + 0.5D);
                        if (distance < bestDistance) {
                            bestDistance = distance;
                            best = candidate.immutable();
                        }
                    }
                }
            }
        }
        return best;
    }

    private boolean isStandablePosition(BlockPos pos) {
        Level level = companion.level();
        if (!level.hasChunkAt(pos) || !level.hasChunkAt(pos.above()) || !level.hasChunkAt(pos.below())) {
            return false;
        }
        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        BlockState floor = level.getBlockState(pos.below());
        return feet.getCollisionShape(level, pos).isEmpty()
                && head.getCollisionShape(level, pos.above()).isEmpty()
                && !floor.getCollisionShape(level, pos.below()).isEmpty()
                && feet.getFluidState().isEmpty()
                && floor.getFluidState().isEmpty();
    }

    private BlockPos findTreeApproach(BlockPos treeRoot) {
        BlockPos bestReachable = null;
        double bestDistance = Double.MAX_VALUE;
        // Try all eight sides and one block of elevation difference. This helps
        // the worker stand closer to trunks on uneven ground and avoid a single
        // blocked side being mistaken for an unreachable tree.
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    BlockPos candidate = treeRoot.offset(dx, dy, dz);
                    if (!isStandablePosition(candidate)) continue;
                    var path = companion.getNavigation().createPath(candidate, 0);
                    if (path == null || !path.canReach()) continue;
                    double distance = companion.distanceToSqr(
                            candidate.getX() + 0.5D, candidate.getY(), candidate.getZ() + 0.5D);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        bestReachable = candidate.immutable();
                    }
                }
            }
        }
        return bestReachable != null ? bestReachable : findApproach(treeRoot);
    }

    private void collectNearbyDrops(BlockPos center) {
        AABB area = new AABB(center).inflate(1.75D);
        collectDropsIn(area);
    }

    private void collectTreeDrops() {
        if (treeBounds != null) collectDropsIn(treeBounds);
    }

    private void collectDropsIn(AABB area) {
        boolean overflowed = false;
        for (ItemEntity itemEntity : companion.level().getEntitiesOfClass(ItemEntity.class, area)) {
            if (!itemEntity.isAlive() || itemEntity.getItem().isEmpty()
                    || !companion.acceptsPickupItem(itemEntity.getItem())) continue;
            ItemStack remaining = companion.getInventory().addItem(itemEntity.getItem().copy());
            if (remaining.isEmpty()) {
                itemEntity.discard();
            } else {
                itemEntity.setItem(remaining);
                overflowed = true;
            }
        }
        if (overflowed) {
            companion.setWorkStatus(CompanionWorkStatus.INVENTORY_FULL);
        } else if (companion.getWorkStatus() == CompanionWorkStatus.INVENTORY_FULL) {
            companion.setWorkStatus(CompanionWorkStatus.WORKING);
        }
    }

    private void plantCrop(Level level, BlockPos pos) {
        if (!level.getBlockState(pos).isAir()) return;
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            ItemStack seed = companion.getInventory().getItem(slot);
            BlockState plantingState = plantingStateForSeed(seed, pos);
            if (plantingState == null) continue;
            if (level.setBlock(pos, plantingState, 3)) {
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

    /**
     * Resolves vanilla seeds explicitly and Forge IPlantable BlockItems generically.
     * The soil block gets the final say through Forge's canSustainPlant hook, so
     * modded crops can use their own planting rules instead of being forced onto farmland.
     */
    private BlockState plantingStateForSeed(ItemStack seed, BlockPos pos) {
        if (seed.isEmpty()) return null;
        Block vanillaCrop = cropForSeed(seed);
        if (vanillaCrop != null) {
            return hasSuitablePlantingSoil(pos, vanillaCrop)
                    ? vanillaCrop.defaultBlockState() : null;
        }
        if (!(seed.getItem() instanceof BlockItem blockItem)
                || !(blockItem.getBlock() instanceof IPlantable plantable)) return null;

        BlockState plantState = plantable.getPlant(companion.level(), pos);
        if (plantState == null || plantState.isAir()) return null;
        BlockPos soilPos = pos.below();
        BlockState soil = companion.level().getBlockState(soilPos);
        if (!soil.canSustainPlant(companion.level(), soilPos, Direction.UP, plantable)
                || !plantState.canSurvive(companion.level(), pos)) return null;
        return plantState;
    }

    private boolean isSupportedSeed(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (cropForSeed(stack) != null) return true;
        return stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() instanceof IPlantable;
    }

    private ItemStack seedForCrop(BlockState state, BlockPos pos) {
        ItemStack vanillaSeed = seedForCrop(state);
        if (!vanillaSeed.isEmpty()) return vanillaSeed;
        // A modded crop can be replanted when its matching IPlantable seed is
        // already in Companion storage and Forge confirms that the soil accepts it.
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            ItemStack candidate = companion.getInventory().getItem(slot);
            if (candidate.isEmpty()) continue;
            BlockState plantState = plantingStateForSeed(candidate, pos);
            if (plantState != null && plantState.getBlock() == state.getBlock()) {
                return candidate.copyWithCount(1);
            }
        }
        return ItemStack.EMPTY;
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
            if (plantingStateForSeed(companion.getInventory().getItem(slot), pos) != null) return true;
        }
        return false;
    }

    private boolean consumeOne(ItemStack template) {
        for (int slot = 0; slot < companion.getInventory().getContainerSize(); slot++) {
            ItemStack stack = companion.getInventory().getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItemSameTags(stack, template)) {
                stack.shrink(1);
                companion.getInventory().setChanged();
                return true;
            }
        }
        return false;
    }

    private boolean isFarmHarvestTarget(BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) return true;
        // Forge's shared crop tag lets compatible modded crops participate. Their
        // integer growth property is inspected instead of assuming a vanilla class.
        if (state.is(BlockTags.CROPS) && hasReachedMatureCropAge(state)) return true;
        if (state.is(Blocks.NETHER_WART)) return state.getValue(NetherWartBlock.AGE) >= 3;
        if (state.is(Blocks.MELON)) return hasAttachedStemFacing(pos, Blocks.ATTACHED_MELON_STEM);
        if (state.is(Blocks.PUMPKIN)) return hasAttachedStemFacing(pos, Blocks.ATTACHED_PUMPKIN_STEM);

        // Harvest upper segments of renewable plants while preserving the base.
        boolean stackedPlant = state.is(Blocks.SUGAR_CANE)
                || state.is(Blocks.CACTUS) || state.is(Blocks.BAMBOO);
        return stackedPlant
                && companion.level().getBlockState(pos.below()).is(state.getBlock())
                && !companion.level().getBlockState(pos.above()).is(state.getBlock());
    }

    /**
     * Only harvest a melon or pumpkin when its attached stem points directly
     * at that fruit. This avoids treating decorative gourds as farm produce.
     */
    private boolean hasAttachedStemFacing(BlockPos fruitPos, Block expectedStem) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos stemPos = fruitPos.relative(direction);
            BlockState stem = companion.level().getBlockState(stemPos);
            if (stem.is(expectedStem)
                    && stem.getValue(AttachedStemBlock.FACING) == direction.getOpposite()) return true;
        }
        return false;
    }

    private boolean hasReachedMatureCropAge(BlockState state) {
        for (Property<?> property : state.getProperties()) {
            if (!(property instanceof IntegerProperty age)) continue;
            String propertyName = age.getName();
            if (!propertyName.equals("age") && !propertyName.equals("growth")
                    && !propertyName.equals("stage")) continue;
            int maximum = age.getPossibleValues().stream().mapToInt(Integer::intValue).max().orElse(0);
            if (maximum > 0 && state.getValue(age) >= maximum) return true;
        }
        return false;
    }

    private boolean isMiningCandidate(CompanionWorkOrder order, BlockState state) {
        return switch (order) {
            case STONE_MINING -> state.is(BlockTags.BASE_STONE_OVERWORLD)
                    || state.is(BlockTags.BASE_STONE_NETHER)
                    || state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE);
            case ORE_MINING -> state.is(Tags.Blocks.ORES) || state.is(BlockTags.COAL_ORES)
                    || state.is(BlockTags.IRON_ORES) || state.is(BlockTags.COPPER_ORES)
                    || state.is(BlockTags.GOLD_ORES) || state.is(BlockTags.REDSTONE_ORES)
                    || state.is(BlockTags.LAPIS_ORES) || state.is(BlockTags.DIAMOND_ORES)
                    || state.is(BlockTags.EMERALD_ORES);
            default -> false;
        };
    }

    private boolean isValidTarget(BlockPos pos, BlockState state) {
        ItemStack tool = companion.getMainHandItem();
        return switch (companion.getWorkOrder()) {
            case WOODCUTTING -> state.is(BlockTags.LOGS);
            case STONE_MINING, ORE_MINING -> isMiningCandidate(companion.getWorkOrder(), state)
                    && hasSuitableTool(state);
            case FARMING -> isFarmHarvestTarget(pos, state);
            case PLANTING -> state.isAir();
            default -> false;
        };
    }

    private record TreeWorkPlan(BlockPos anchor, BlockPos approach, List<BlockPos> logs, AABB bounds) {}
}
