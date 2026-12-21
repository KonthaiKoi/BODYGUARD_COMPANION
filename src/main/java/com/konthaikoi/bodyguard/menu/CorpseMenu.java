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
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Recovery-only menu: corpse slots can be withdrawn but never filled or used to respawn a Companion. */
public final class CorpseMenu extends AbstractContainerMenu {
    private static final int CORPSE_END = 36;
    private static final int PLAYER_START = 36;
    private static final int PLAYER_END = 72;

    private final UUID corpseId;
    private final UUID companionId;
    private final long generation;
    private final BlockPos corpsePos;
    private final net.minecraft.world.Container corpseInventory;

    public CorpseMenu(int containerId, Inventory playerInventory, FriendlyByteBuf data) {
        this(containerId, playerInventory, data.readUUID(), data.readUUID(), data.readLong(), data.readBlockPos());
    }

    public CorpseMenu(int containerId, Inventory playerInventory, UUID corpseId, UUID companionId,
                      long generation, BlockPos corpsePos) {
        super(ModMenus.CORPSE.get(), containerId);
        this.corpseId = corpseId;
        this.companionId = companionId;
        this.generation = generation;
        this.corpsePos = corpsePos;
        if (playerInventory.player instanceof ServerPlayer serverPlayer) {
            this.corpseInventory = new CorpseRecoveryContainer(serverPlayer, corpseId, companionId, generation, corpsePos);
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
        if (corpseInventory instanceof CorpseRecoveryContainer container
                && container.hasWriteFailed()) return false;
        return CompanionLifecycleService.canOpenCorpseAt(serverPlayer,
                corpseId, companionId, generation, corpsePos)
                && player.distanceToSqr(corpsePos.getX() + 0.5D,
                        corpsePos.getY() + 0.5D, corpsePos.getZ() + 0.5D) <= 64.0D;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size() || index >= PLAYER_START) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem()) return ItemStack.EMPTY;
        ItemStack original = source.getItem().copy();
        ItemStack remainder = original.copy();
        if (!moveItemStackTo(remainder, PLAYER_START, PLAYER_END, true)) return ItemStack.EMPTY;
        source.set(remainder.isEmpty() ? ItemStack.EMPTY : remainder);
        source.onTake(player, remainder);
        return original;
    }

    private static final class RecoverySlot extends Slot {
        private RecoverySlot(net.minecraft.world.Container container, int index, int x, int y) {
            super(container, index, x, y);
        }
        @Override public boolean mayPlace(ItemStack stack) { return false; }
    }
}
