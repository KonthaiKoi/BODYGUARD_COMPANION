package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Allows the owner to equip a tool or armor piece by right-clicking the Companion with it. */
@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CompanionEquipmentHandler {
    private CompanionEquipmentHandler() {}

    @SubscribeEvent
    public static void onEquip(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || !(event.getTarget() instanceof BodyguardEntity companion)
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack held = player.getItemInHand(event.getHand());
        if (!isEquipable(held)) return;
        if (!CompanionLifecycleService.isAuthoritativeOwner(player, companion)
                || player.distanceToSqr(companion) > 64.0D) return;

        EquipmentSlot slot = held.getItem() instanceof ArmorItem armor
                ? armor.getEquipmentSlot() : EquipmentSlot.MAINHAND;
        ItemStack replacement = held.copy();
        replacement.setCount(1);
        ItemStack previous = companion.getItemBySlot(slot);
        companion.setItemSlot(slot, replacement);
        if (!player.getAbilities().instabuild) held.shrink(1);
        if (!previous.isEmpty() && !player.getInventory().add(previous)) {
            player.drop(previous, false);
        }
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.equipment.equipped", replacement.getHoverName()));
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    public static boolean isEquipable(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return stack.getItem() instanceof AxeItem || stack.getItem() instanceof PickaxeItem
                || stack.getItem() instanceof HoeItem || stack.getItem() instanceof SwordItem
                || stack.getItem() instanceof ArmorItem;
    }
}
