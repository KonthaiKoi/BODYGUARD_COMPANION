package com.konthaikoi.bodyguard.menu;

import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.registry.ModMenus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.SimpleContainer;

/** Inventory menu with live equipment slots backed directly by the Companion entity. */
public final class CompanionMenu extends AbstractContainerMenu {
    private static final int EQUIPMENT_START = 0;
    private static final int EQUIPMENT_END = 6;
    private static final int STORAGE_START = 6;
    private static final int STORAGE_END = 33;
    private static final int PLAYER_START = 33;
    private static final int PLAYER_END = 69;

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
        if (index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot sourceSlot = slots.get(index);
        if (sourceSlot == null || !sourceSlot.hasItem()) return ItemStack.EMPTY;

        ItemStack source = sourceSlot.getItem();
        ItemStack original = source.copy();
        boolean moved = false;

        if (index < EQUIPMENT_END) {
            // Shift-clicking gear returns it to the player's inventory.
            moved = moveItemStackTo(source, PLAYER_START, PLAYER_END, true);
        } else if (index < STORAGE_END) {
            // Shift-clicking Companion storage returns items to the player.
            moved = moveItemStackTo(source, PLAYER_START, PLAYER_END, true);
        } else {
            // Auto-equip armor and useful hand items first. Any remaining
            // stack is moved into the Companion storage instead of being lost.
            int targetEquipment = findEquipmentSlot(source);
            if (targetEquipment >= 0) {
                Slot destination = slots.get(targetEquipment);
                if (!destination.hasItem() && destination.mayPlace(source)) {
                    ItemStack equipped = source.copy();
                    equipped.setCount(1);
                    destination.setByPlayer(equipped);
                    source.shrink(1);
                    moved = true;
                }
            }
            if (!source.isEmpty()) {
                moved |= moveItemStackTo(source, STORAGE_START, STORAGE_END, false);
            }
        }

        if (!moved || source.getCount() == original.getCount()) return ItemStack.EMPTY;
        if (source.isEmpty()) sourceSlot.set(ItemStack.EMPTY);
        else sourceSlot.setChanged();
        sourceSlot.onTake(player, source);
        return original;
    }

    private int findEquipmentSlot(ItemStack stack) {
        if (stack.isEmpty() || isCombatWeapon(stack)) return -1;

        EquipmentSlot[] armorSlots = {
                EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
        };
        int[] menuSlots = {2, 3, 4, 5};
        for (int i = 0; i < armorSlots.length; i++) {
            if (!slots.get(menuSlots[i]).hasItem() && stack.canEquip(armorSlots[i], companion)) {
                return menuSlots[i];
            }
        }

        // Tools are preferred in the main hand. Ordinary items can be held in
        // either hand, so blocks, food, buckets and utility items are not
        // forced into storage when the player shift-clicks them.
        if (!slots.get(0).hasItem() && stack.getItem() instanceof DiggerItem) return 0;
        if (!slots.get(0).hasItem()) return 0;
        if (!slots.get(1).hasItem()) return 1;
        return -1;
    }

    private static boolean isCombatWeapon(ItemStack stack) {
        return stack.getItem() instanceof SwordItem
                || stack.getItem() instanceof ProjectileWeaponItem
                || stack.getItem() instanceof TridentItem
                || stack.getItem() instanceof ShieldItem;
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
            entity.setItemSlot(equipmentSlot, stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
            super.setChanged();
        }

        @Override public void setByPlayer(ItemStack stack) {
            set(stack);
        }

        @Override public ItemStack remove(int amount) {
            ItemStack current = getItem();
            if (current.isEmpty()) return ItemStack.EMPTY;
            int removedCount = Math.min(amount, current.getCount());
            ItemStack removed = current.copy();
            removed.setCount(removedCount);
            ItemStack remaining = current.copy();
            remaining.shrink(removedCount);
            entity.setItemSlot(equipmentSlot, remaining);
            super.setChanged();
            return removed;
        }

        @Override public boolean mayPlace(ItemStack stack) {
            if (stack.isEmpty() || isCombatWeapon(stack)) return false;
            if (equipmentSlot == EquipmentSlot.MAINHAND || equipmentSlot == EquipmentSlot.OFFHAND) {
                return true;
            }
            return stack.canEquip(equipmentSlot, entity);
        }

        @Override public int getMaxStackSize() { return 1; }
        @Override public int getMaxStackSize(ItemStack stack) { return 1; }
        @Override public boolean isActive() { return true; }
        @Override public boolean mayPickup(Player player) { return true; }
    }
}
