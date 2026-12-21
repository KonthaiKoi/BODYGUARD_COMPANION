package com.konthaikoi.bodyguard.menu;

import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;

/** Server-backed view of the journaled corpse inventory. The container never owns a second persistent copy. */
public final class CorpseRecoveryContainer extends SimpleContainer {
    public static final int SIZE = 36;
    private static final int MAIN_HAND = 27;
    private static final int OFF_HAND = 28;
    private static final int HEAD = 29;
    private static final int CHEST = 30;
    private static final int LEGS = 31;
    private static final int FEET = 32;

    private final ServerPlayer owner;
    private final UUID companionId;
    private final long generation;
    private boolean loading = true;
    private boolean writeFailed;
    private CompoundTag sourceLoadout = new CompoundTag();

    public CorpseRecoveryContainer(ServerPlayer owner, UUID companionId, long generation) {
        super(SIZE);
        this.owner = owner;
        this.companionId = companionId;
        this.generation = generation;
        this.sourceLoadout = CompanionLifecycleService.getCorpseLoadout(owner, companionId, generation);
        loadFromRecord();
        loading = false;
    }

    private void loadFromRecord() {
        ListTag items = sourceLoadout.getList("CompanionInventory", 10);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag itemTag = items.getCompound(i);
            int slot = itemTag.getByte("Slot") & 255;
            if (slot >= 0 && slot < 27) setItem(slot, ItemStack.of(itemTag));
        }
        loadEquipment("Equipment_MAINHAND", MAIN_HAND);
        loadEquipment("Equipment_OFFHAND", OFF_HAND);
        loadEquipment("Equipment_HEAD", HEAD);
        loadEquipment("Equipment_CHEST", CHEST);
        loadEquipment("Equipment_LEGS", LEGS);
        loadEquipment("Equipment_FEET", FEET);
    }

    private void loadEquipment(String key, int slot) {
        if (sourceLoadout.contains(key, 10)) setItem(slot, ItemStack.of(sourceLoadout.getCompound(key)));
    }

    private CompoundTag toLoadout() {
        CompoundTag result = sourceLoadout.copy();
        ListTag stored = new ListTag();
        for (int slot = 0; slot < 27; slot++) {
            ItemStack stack = getItem(slot);
            if (!stack.isEmpty()) {
                CompoundTag item = stack.save(new CompoundTag());
                item.putByte("Slot", (byte) slot);
                stored.add(item);
            }
        }
        result.put("CompanionInventory", stored);
        putEquipment(result, "Equipment_MAINHAND", MAIN_HAND);
        putEquipment(result, "Equipment_OFFHAND", OFF_HAND);
        putEquipment(result, "Equipment_HEAD", HEAD);
        putEquipment(result, "Equipment_CHEST", CHEST);
        putEquipment(result, "Equipment_LEGS", LEGS);
        putEquipment(result, "Equipment_FEET", FEET);
        return result;
    }

    private void putEquipment(CompoundTag result, String key, int slot) {
        ItemStack stack = getItem(slot);
        if (stack.isEmpty()) result.remove(key);
        else result.put(key, stack.save(new CompoundTag()));
    }

    @Override
    public void setChanged() {
        super.setChanged();
        if (loading || writeFailed || owner == null) return;
        if (!CompanionLifecycleService.commitCorpseLoadout(
                owner, companionId, generation, toLoadout())) {
            writeFailed = true;
            owner.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.corpse.save_failed"), true);
        }
    }

    public boolean hasWriteFailed() { return writeFailed; }
}
