package com.konthaikoi.bodyguard.menu;

import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.registry.ModMenus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.Container;

public final class CompanionMenu extends AbstractContainerMenu {
    private final BodyguardEntity companion;

    public CompanionMenu(int containerId, Inventory playerInventory, FriendlyByteBuf data) {
        this(containerId, playerInventory,
                playerInventory.player.level().getEntity(data.readVarInt()) instanceof BodyguardEntity entity
                        ? entity : null);
    }

    public CompanionMenu(int containerId, Inventory playerInventory, BodyguardEntity companion) {
        super(ModMenus.COMPANION.get(), containerId);
        if (companion == null) throw new IllegalArgumentException("Companion entity is unavailable");
        this.companion = companion;

        addSlot(new EquipmentSlotView(companion, EquipmentSlot.MAINHAND, 8, 18));
        addSlot(new EquipmentSlotView(companion, EquipmentSlot.OFFHAND, 8, 40));
        addSlot(new EquipmentSlotView(companion, EquipmentSlot.HEAD, 30, 18));
        addSlot(new EquipmentSlotView(companion, EquipmentSlot.CHEST, 30, 40));
        addSlot(new EquipmentSlotView(companion, EquipmentSlot.LEGS, 30, 62));
        addSlot(new EquipmentSlotView(companion, EquipmentSlot.FEET, 30, 84));

        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(companion.getInventory(), column + row * 9,
                        62 + column * 18, 18 + row * 18));
            }
        }

        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(playerInventory, column + row * 9 + 9,
                        8 + column * 18, 112 + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(playerInventory, column, 8 + column * 18, 170));
        }
    }

    public BodyguardEntity getCompanion() { return companion; }

    @Override
    public boolean stillValid(Player player) {
        return companion.isAlive() && player.distanceToSqr(companion) <= 64.0D
                && companion.getOwnerId() != null && companion.getOwnerId().equals(player.getUUID());
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        ItemStack empty = ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (slot == null || !slot.hasItem()) return empty;
        ItemStack source = slot.getItem();
        ItemStack copy = source.copy();

        if (index >= 6 && index < 33) {
            if (!moveItemStackTo(source, 33, 69, false)) return empty;
        } else if (index >= 33) {
            if (!moveItemStackTo(source, 6, 33, false)) return empty;
        } else {
            if (!moveItemStackTo(source, 6, 33, false)) return empty;
        }
        if (source.isEmpty()) slot.set(ItemStack.EMPTY);
        else slot.setChanged();
        if (source.getCount() == copy.getCount()) return empty;
        slot.onTake(player, source);
        return copy;
    }

    private static final class EquipmentSlotView extends Slot {
        private final BodyguardEntity entity;
        private final EquipmentSlot equipmentSlot;

        private EquipmentSlotView(BodyguardEntity entity, EquipmentSlot equipmentSlot, int x, int y) {
            super(new SimpleContainer(1), 0, x, y);
            this.entity = entity;
            this.equipmentSlot = equipmentSlot;
        }

        @Override public ItemStack getItem() { return entity.getItemBySlot(equipmentSlot); }

        @Override public void set(ItemStack stack) {
            entity.setItemSlot(equipmentSlot, stack);
            setChanged();
        }

        @Override public ItemStack remove(int amount) {
            ItemStack current = getItem();
            if (current.isEmpty()) return ItemStack.EMPTY;
            ItemStack removed = current.copy();
            removed.setCount(Math.min(amount, removed.getCount()));
            ItemStack remaining = current.copy();
            remaining.shrink(removed.getCount());
            entity.setItemSlot(equipmentSlot, remaining);
            setChanged();
            return removed;
        }

        @Override public boolean mayPlace(ItemStack stack) {
            if (stack.isEmpty()) return false;
            if (stack.getItem() instanceof SwordItem || stack.getItem() instanceof ProjectileWeaponItem
                    || stack.getItem() instanceof TridentItem || stack.getItem() instanceof ShieldItem) return false;
            return equipmentSlot == EquipmentSlot.MAINHAND || equipmentSlot == EquipmentSlot.OFFHAND
                    || stack.canEquip(equipmentSlot, entity);
        }

        @Override public int getMaxStackSize() { return 1; }
        @Override public int getMaxStackSize(ItemStack stack) { return 1; }
        @Override public boolean isActive() { return true; }
        @Override public boolean mayPickup(Player player) { return true; }
    }
}
