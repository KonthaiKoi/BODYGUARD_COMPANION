package com.konthaikoi.bodyguard.entity.ai;

import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import java.util.Comparator;
import java.util.List;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/** Shared server-side pickup logic for drops found during movement and work. */
public final class CompanionItemPickup {
    private CompanionItemPickup() {}

    public static int collectNearby(BodyguardEntity companion, double radius) {
        if (companion.level().isClientSide || radius <= 0.0D) return 0;
        AABB area = companion.getBoundingBox().inflate(radius, Math.min(2.5D, radius), radius);
        List<ItemEntity> items = companion.level().getEntitiesOfClass(ItemEntity.class, area,
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && companion.acceptsPickupItem(item.getItem())
                        && companion.getInventory().canAddItem(item.getItem()));
        items.sort(Comparator.comparingDouble(item -> companion.distanceToSqr(item)));
        int collected = 0;
        for (ItemEntity item : items) {
            if (companion.distanceToSqr(item) > radius * radius + 1.0D) continue;
            if (pickup(companion, item)) collected++;
        }
        return collected;
    }

    public static boolean pickup(BodyguardEntity companion, ItemEntity itemEntity) {
        if (companion.level().isClientSide || itemEntity == null
                || !itemEntity.isAlive() || itemEntity.getItem().isEmpty()
                || !companion.acceptsPickupItem(itemEntity.getItem())) return false;

        ItemStack before = itemEntity.getItem().copy();
        if (!companion.getInventory().canAddItem(before)) return false;

        ItemStack remainder = companion.getInventory().addItem(before.copy());
        int taken = before.getCount() - remainder.getCount();
        if (taken <= 0) return false;

        if (remainder.isEmpty()) itemEntity.discard();
        else itemEntity.setItem(remainder);

        companion.swing(InteractionHand.MAIN_HAND);
        companion.level().playSound(null, companion.blockPosition(),
                SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F, 0.9F + companion.getRandom().nextFloat() * 0.2F);
        return true;
    }
}
