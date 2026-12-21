package com.konthaikoi.bodyguard.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/**
 * Deterministically sorts and compacts the Companion's storage slots.
 * Equipment slots are stored separately on the entity and are never touched.
 */
public final class CompanionInventorySorter {
    private static final Comparator<ItemStack> ORDER = Comparator
            .comparingInt(CompanionInventorySorter::category)
            .thenComparing(CompanionInventorySorter::registryId)
            .thenComparing(CompanionInventorySorter::tagKey)
            .thenComparing(Comparator.comparingInt(ItemStack::getCount).reversed());

    private CompanionInventorySorter() {}

    /**
     * Groups blocks, food, durable tools/gear, then other items. Compatible
     * stacks are merged without changing their NBT or exceeding item limits.
     *
     * @return the number of occupied storage slots freed by compaction
     */
    public static int sortAndCompact(SimpleContainer inventory) {
        if (inventory == null || inventory.getContainerSize() == 0) return 0;

        List<ItemStack> compacted = new ArrayList<>();
        int originalOccupiedSlots = 0;

        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack source = inventory.getItem(slot);
            if (source.isEmpty()) continue;
            originalOccupiedSlots++;

            ItemStack remaining = source.copy();
            if (remaining.isStackable()) {
                for (ItemStack existing : compacted) {
                    if (!existing.isStackable()
                            || !ItemStack.isSameItemSameTags(existing, remaining)
                            || existing.getCount() >= existing.getMaxStackSize()) {
                        continue;
                    }
                    int transfer = Math.min(remaining.getCount(),
                            existing.getMaxStackSize() - existing.getCount());
                    if (transfer > 0) {
                        existing.grow(transfer);
                        remaining.shrink(transfer);
                    }
                    if (remaining.isEmpty()) break;
                }
            }
            if (!remaining.isEmpty()) compacted.add(remaining);
        }

        compacted.sort(ORDER);
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            inventory.setItem(slot, slot < compacted.size()
                    ? compacted.get(slot) : ItemStack.EMPTY);
        }
        inventory.setChanged();
        return Math.max(0, originalOccupiedSlots - compacted.size());
    }

    private static int category(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem) return 0;
        if (stack.isEdible()) return 1;
        if (stack.isDamageableItem()) return 2;
        return 3;
    }

    private static String registryId(ItemStack stack) {
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key == null ? "" : key.toString();
    }

    private static String tagKey(ItemStack stack) {
        return stack.getTag() == null ? "" : stack.getTag().toString();
    }
}
