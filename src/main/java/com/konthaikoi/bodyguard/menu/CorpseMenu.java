package com.konthaikoi.bodyguard.menu;

import com.konthaikoi.bodyguard.registry.ModMenus;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Recovery-only menu. All corpse withdrawals go through a journal transaction. */
public final class CorpseMenu extends AbstractContainerMenu {
    private static final int CORPSE_END = 36;
    private static final int PLAYER_START = 36;
    private static final int PLAYER_END = 72;

    private final UUID corpseId;
    private final UUID companionId;
    private final long generation;
    private final BlockPos corpsePos;
    private final boolean fallback;
    private final net.minecraft.world.Container corpseInventory;

    public CorpseMenu(int containerId, Inventory playerInventory, FriendlyByteBuf data) {
        this(containerId, playerInventory, data.readUUID(), data.readUUID(), data.readLong(), data.readBlockPos(), data.readBoolean());
    }

    public CorpseMenu(int containerId, Inventory playerInventory, UUID corpseId, UUID companionId,
                      long generation, BlockPos corpsePos) {
        this(containerId, playerInventory, corpseId, companionId, generation, corpsePos, false);
    }

    public CorpseMenu(int containerId, Inventory playerInventory, UUID corpseId, UUID companionId,
                      long generation, BlockPos corpsePos, boolean fallback) {
        super(ModMenus.CORPSE.get(), containerId);
        this.corpseId = corpseId;
        this.companionId = companionId;
        this.generation = generation;
        this.corpsePos = corpsePos;
        this.fallback = fallback;
        if (playerInventory.player instanceof ServerPlayer serverPlayer) {
            this.corpseInventory = new CorpseRecoveryContainer(serverPlayer, corpseId,
                    companionId, generation, corpsePos, fallback);
        } else {
            this.corpseInventory = new SimpleContainer(CORPSE_END);
        }

        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new RecoverySlot(corpseInventory, column + row * 9,
                        8 + column * 18, 18 + row * 18));
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(playerInventory, column + row * 9 + 9,
                        8 + column * 18, 104 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(playerInventory, column, 8 + column * 18, 162));
        }
    }

    @Override
    public boolean stillValid(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) return true;
        if (fallback) {
            return CompanionLifecycleService.canOpenCorpseFallback(serverPlayer,
                    corpseId, companionId, generation);
        }
        return CompanionLifecycleService.canOpenCorpseAt(serverPlayer,
                corpseId, companionId, generation, corpsePos)
                && player.distanceToSqr(corpsePos.getX() + 0.5D,
                        corpsePos.getY() + 0.5D, corpsePos.getZ() + 0.5D) <= 64.0D;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        // Do not let vanilla cursor, drag, number-key, double-click or shift-click
        // paths mutate the corpse mirror. Only this explicit server-side route
        // can authorize a withdrawal.
        if (slotId >= 0 && slotId < CORPSE_END) {
            if (!(player instanceof ServerPlayer serverPlayer)
                    || !(corpseInventory instanceof CorpseRecoveryContainer container)) return;
            if (!stillValid(player)) return;
            if (clickType != ClickType.PICKUP && clickType != ClickType.QUICK_MOVE) return;
            if (clickType == ClickType.PICKUP && button != 0 && button != 1) return;
            Slot source = slots.get(slotId);
            if (!source.hasItem()) return;
            int amount = source.getItem().getCount();
            if (clickType == ClickType.PICKUP && button == 1) amount = (amount + 1) / 2;
            if (container.requestWithdrawal(slotId, amount)) {
                container.reloadFromRecord();
                broadcastChanges();
                if (player.containerMenu != null) player.containerMenu.broadcastChanges();
            }
            return;
        }
        // Player slots remain usable, but nothing can be deposited into the
        // corpse because every corpse slot is intercepted above.
        if (slotId >= PLAYER_START && slotId < PLAYER_END) {
            super.clicked(slotId, button, clickType, player);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    private static final class RecoverySlot extends Slot {
        private RecoverySlot(net.minecraft.world.Container container, int index, int x, int y) {
            super(container, index, x, y);
        }
        @Override public boolean mayPlace(ItemStack stack) { return false; }
        @Override public boolean mayPickup(Player player) { return false; }
    }
}
