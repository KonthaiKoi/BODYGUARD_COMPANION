package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionWorkStatus;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

/** Travels to nearby dropped items when the owner explicitly assigns a collection task. */
public final class CompanionPickupGoal extends Goal {
    private static final double SEARCH_RADIUS = 20.0D;
    private final BodyguardEntity companion;
    private ItemEntity target;
    private int scanCooldown;
    private int navigationCooldown;
    private int failedPathChecks;
    // Keep unreachable drops out of the next search so the companion does not
    // spend its entire collection task retrying the same blocked item.
    private final Set<UUID> unreachableItems = new HashSet<>();

    public CompanionPickupGoal(BodyguardEntity companion) {
        this.companion = companion;
        this.setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (companion.level().isClientSide) return false;
        if (companion.getWorkOrder() != CompanionWorkOrder.COLLECT_ITEMS) {
            unreachableItems.clear();
            return false;
        }
        if (scanCooldown > 0) {
            scanCooldown--;
            return false;
        }
        scanCooldown = 20;
        target = findNearestItem();
        if (target == null) {
            companion.setWorkStatus(hasMatchingDropWithoutSpace()
                    ? CompanionWorkStatus.INVENTORY_FULL
                    : hasUnreachableItem() ? CompanionWorkStatus.UNREACHABLE : CompanionWorkStatus.NO_TARGET);
            return false;
        }
        companion.setWorkStatus(CompanionWorkStatus.MOVING);
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (companion.getWorkOrder() != CompanionWorkOrder.COLLECT_ITEMS
                || target == null || !target.isAlive() || target.getItem().isEmpty()
                || !companion.acceptsPickupItem(target.getItem())
                || !companion.level().hasChunkAt(target.blockPosition())) return false;
        if (!companion.getInventory().canAddItem(target.getItem())) {
            companion.setWorkStatus(CompanionWorkStatus.INVENTORY_FULL);
            return false;
        }
        return true;
    }

    @Override
    public void start() {
        navigationCooldown = 0;
        failedPathChecks = 0;
        companion.setWorkStatus(CompanionWorkStatus.MOVING);
    }

    @Override
    public void tick() {
        if (target == null) return;
        companion.getLookControl().setLookAt(target, 20.0F, companion.getMaxHeadXRot());

        if (companion.distanceToSqr(target) <= 2.25D) {
            companion.setWorkStatus(CompanionWorkStatus.WORKING);
            boolean pickedUp = CompanionItemPickup.pickup(companion, target);
            if (!pickedUp) {
                scanCooldown = 20;
                companion.setWorkStatus(CompanionWorkStatus.INVENTORY_FULL);
            } else {
                scanCooldown = 4;
                companion.setWorkStatus(CompanionWorkStatus.SEARCHING);
            }
            target = null;
            companion.getNavigation().stop();
            return;
        }

        companion.setWorkStatus(CompanionWorkStatus.MOVING);
        if (navigationCooldown-- <= 0 || companion.getNavigation().isDone()) {
            navigationCooldown = 10;
            companion.getNavigation().moveTo(target, 1.05D);
            if (companion.getNavigation().isDone()) failedPathChecks++;
            else failedPathChecks = 0;
            if (failedPathChecks >= 8) {
                unreachableItems.add(target.getUUID());
                target = null;
                scanCooldown = 20;
                companion.setWorkStatus(CompanionWorkStatus.UNREACHABLE);
                companion.getNavigation().stop();
            }
        }
    }

    @Override
    public void stop() {
        target = null;
        failedPathChecks = 0;
        companion.getNavigation().stop();
    }

    private ItemEntity findNearestItem() {
        AABB area = companion.getBoundingBox().inflate(SEARCH_RADIUS, 6.0D, SEARCH_RADIUS);
        List<ItemEntity> nearby = companion.level().getEntitiesOfClass(ItemEntity.class, area,
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && companion.acceptsPickupItem(item.getItem())
                        && !unreachableItems.contains(item.getUUID())
                        && companion.getInventory().canAddItem(item.getItem()));
        return nearby.stream()
                .min(Comparator.comparingDouble(item -> companion.distanceToSqr(item)))
                .orElse(null);
    }

    private boolean hasUnreachableItem() {
        AABB area = companion.getBoundingBox().inflate(SEARCH_RADIUS, 6.0D, SEARCH_RADIUS);
        return !companion.level().getEntitiesOfClass(ItemEntity.class, area,
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && companion.acceptsPickupItem(item.getItem())
                        && unreachableItems.contains(item.getUUID())).isEmpty();
    }

    private boolean hasMatchingDropWithoutSpace() {
        AABB area = companion.getBoundingBox().inflate(SEARCH_RADIUS, 6.0D, SEARCH_RADIUS);
        return !companion.level().getEntitiesOfClass(ItemEntity.class, area,
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && companion.acceptsPickupItem(item.getItem())
                        && !companion.getInventory().canAddItem(item.getItem())).isEmpty();
    }
}
