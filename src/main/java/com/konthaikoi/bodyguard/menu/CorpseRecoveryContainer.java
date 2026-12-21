package com.konthaikoi.bodyguard.menu;

import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;

/** Read-only visual mirror of the journal-owned CorpseRecord; withdrawals use explicit transactions. */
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
    private final boolean fallback;

    public CorpseRecoveryContainer(ServerPlayer owner, UUID corpseId, UUID companionId,
                                   long generation, BlockPos handlePos, boolean fallback) {
        super(SIZE);
        this.owner = owner;
        this.corpseId = corpseId;
        this.companionId = companionId;
        this.generation = generation;
        this.handlePos = handlePos;
        this.fallback = fallback;
        reloadFromRecord();
    }

    public void reloadFromRecord() {
        super.clearContent();
        CompoundTag items = CompanionLifecycleService.getCorpseItems(
                owner, corpseId, companionId, generation);
        ListTag stored = items.getList("CompanionInventory", 10);
        for (int i = 0; i < stored.size(); i++) {
            CompoundTag entry = stored.getCompound(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot < 27) super.setItem(slot, ItemStack.of(entry));
        }
        loadEquipment(items, "Equipment_MAINHAND", MAIN_HAND);
        loadEquipment(items, "Equipment_OFFHAND", OFF_HAND);
        loadEquipment(items, "Equipment_HEAD", HEAD);
        loadEquipment(items, "Equipment_CHEST", CHEST);
        loadEquipment(items, "Equipment_LEGS", LEGS);
        loadEquipment(items, "Equipment_FEET", FEET);
        super.setChanged();
    }

    private void loadEquipment(CompoundTag items, String key, int slot) {
        if (items.contains(key, 10)) super.setItem(slot, ItemStack.of(items.getCompound(key)));
    }

    public boolean requestWithdrawal(int slot, int amount) {
        return CompanionLifecycleService.withdrawCorpseStack(owner, corpseId, companionId,
                generation, handlePos, slot, amount, fallback);
    }
}
