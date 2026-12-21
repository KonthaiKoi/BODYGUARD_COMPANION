package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionWorkStatus;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;

/** Travels to nearby dropped items when the owner explicitly assigns a collection task. */
public final class CompanionPickupGoal extends Goal {
    private static final long UNREACHABLE_RETRY_TICKS = 600L;
    private final BodyguardEntity companion;
    private ItemEntity target;
    private int scanCooldown;
    private int navigationCooldown;
    private int failedPathChecks;
    // Temporarily suppress blocked drops, then retry in case the route or terrain changes.
    private final Map<UUID, Long> unreachableItems = new HashMap<>();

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
        pruneExpiredUnreachableItems();
        target = findNearestItem();
        if (target == null) {
            boolean inventoryFull = hasMatchingDropWithoutSpace();
            boolean unreachable = !inventoryFull && hasUnreachableItem();
            companion.setWorkStatus(inventoryFull ? CompanionWorkStatus.INVENTORY_FULL
                    : unreachable ? CompanionWorkStatus.UNREACHABLE : CompanionWorkStatus.NO_TARGET);
            if (!inventoryFull && !unreachable)
                com.konthaikoi.bodyguard.service.CompanionLifecycleService.advanceWorkOrderForCompanion(companion);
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
                unreachableItems.put(target.getUUID(), companion.level().getGameTime());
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

    /** Pickup searches obey the same owner-configured work radius as block tasks. */
    private ItemEntity findNearestItem() {
        double radius = companion.getWorkRadius();
        AABB area = companion.getBoundingBox().inflate(radius, Math.max(2.0D, radius / 3.0D), radius);
        List<ItemEntity> nearby = companion.level().getEntitiesOfClass(ItemEntity.class, area,
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && companion.acceptsPickupItem(item.getItem())
                        && !isTemporarilyUnreachable(item.getUUID())
                        && companion.getInventory().canAddItem(item.getItem()));
        return nearby.stream()
                .min(Comparator.comparingDouble(item -> companion.distanceToSqr(item)))
                .orElse(null);
    }

    private void pruneExpiredUnreachableItems() {
        long now = companion.level().getGameTime();
        unreachableItems.entrySet().removeIf(entry ->
                now - entry.getValue() >= UNREACHABLE_RETRY_TICKS);
    }

    private boolean isTemporarilyUnreachable(UUID itemId) {
        Long blockedAt = unreachableItems.get(itemId);
        if (blockedAt == null) return false;
        if (companion.level().getGameTime() - blockedAt >= UNREACHABLE_RETRY_TICKS) {
            unreachableItems.remove(itemId);
            return false;
        }
        return true;
    }

    private boolean hasUnreachableItem() {
        double radius = companion.getWorkRadius();
        AABB area = companion.getBoundingBox().inflate(radius, Math.max(2.0D, radius / 3.0D), radius);
        return !companion.level().getEntitiesOfClass(ItemEntity.class, area,
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && companion.acceptsPickupItem(item.getItem())
                        && isTemporarilyUnreachable(item.getUUID())).isEmpty();
    }

    private boolean hasMatchingDropWithoutSpace() {
        double radius = companion.getWorkRadius();
        AABB area = companion.getBoundingBox().inflate(radius, Math.max(2.0D, radius / 3.0D), radius);
        return !companion.level().getEntitiesOfClass(ItemEntity.class, area,
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && companion.acceptsPickupItem(item.getItem())
                        && !companion.getInventory().canAddItem(item.getItem())).isEmpty();
    }
}
