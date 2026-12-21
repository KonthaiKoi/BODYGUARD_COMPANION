package com.konthaikoi.bodyguard.menu;

import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;

/** Server-backed view of one durable CorpseRecord's item payload. */
public final class CorpseRecoveryContainer extends SimpleContainer {
    public static final int SIZE = 36;
    private static final int MAIN_HAND = 27;
    private static final int OFF_HAND = 28;
    private static final int HEAD = 29;
    private static final int CHEST = 30;
    private static final int LEGS = 31;
    private static final int FEET = 32;

    private final ServerPlayer owner;
    private final UUID corpseId;
    private final UUID companionId;
    private final long generation;
    private final BlockPos handlePos;
    private boolean loading = true;
    private boolean writeFailed;
    private CompoundTag sourceItems = new CompoundTag();

    public CorpseRecoveryContainer(ServerPlayer owner, UUID corpseId, UUID companionId,
                                   long generation, BlockPos handlePos) {
        super(SIZE);
        this.owner = owner;
        this.corpseId = corpseId;
        this.companionId = companionId;
        this.generation = generation;
        this.handlePos = handlePos;
        this.sourceItems = CompanionLifecycleService.getCorpseItems(
                owner, corpseId, companionId, generation);
        loadFromRecord();
        loading = false;
    }

    private void loadFromRecord() {
        ListTag items = sourceItems.getList("CompanionInventory", 10);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag itemTag = items.getCompound(i);
            int slot = itemTag.getByte("Slot") & 255;
            if (slot < 27) setItem(slot, ItemStack.of(itemTag));
        }
        loadEquipment("Equipment_MAINHAND", MAIN_HAND);
        loadEquipment("Equipment_OFFHAND", OFF_HAND);
        loadEquipment("Equipment_HEAD", HEAD);
        loadEquipment("Equipment_CHEST", CHEST);
        loadEquipment("Equipment_LEGS", LEGS);
        loadEquipment("Equipment_FEET", FEET);
    }

    private void loadEquipment(String key, int slot) {
        if (sourceItems.contains(key, 10)) setItem(slot, ItemStack.of(sourceItems.getCompound(key)));
    }

    private CompoundTag toItems() {
        CompoundTag result = sourceItems.copy();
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
        if (!CompanionLifecycleService.commitCorpseItems(
                owner, corpseId, companionId, generation, handlePos, toItems())) {
            writeFailed = true;
            owner.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.corpse.save_failed"), true);
        }
    }

    public boolean hasWriteFailed() { return writeFailed; }
}
