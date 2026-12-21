package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.HoeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.UseAnim;
import com.konthaikoi.bodyguard.registry.BodyguardItemTags;
import net.minecraftforge.common.ToolActions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Allows an owner or Manager to equip a utility tool or armor piece by right-clicking the Companion with it. */
@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CompanionEquipmentHandler {
    private CompanionEquipmentHandler() {}

    @SubscribeEvent
    public static void onEquip(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || !(event.getTarget() instanceof BodyguardEntity companion)
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        ItemStack held = player.getItemInHand(event.getHand());
        if (!isEquipable(held)) return;
        if (!CompanionLifecycleService.isAuthorizedManager(player, companion)
                || player.distanceToSqr(companion) > 64.0D) return;

        EquipmentSlot slot = held.getItem() instanceof ArmorItem armor
                ? armor.getEquipmentSlot()
                : isOffHandEquipable(held) ? EquipmentSlot.OFFHAND : EquipmentSlot.MAINHAND;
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

    /**
     * Uses Forge ToolActions in addition to vanilla classes,
     * so compatible items from other Forge mods can be equipped without a hard
     * dependency on those mods.
     */
    public static boolean isEquipable(ItemStack stack) {
        return !stack.isEmpty() && (stack.getItem() instanceof ArmorItem
                || isMainHandEquipable(stack) || isOffHandEquipable(stack));
    }

    public static boolean isMainHandEquipable(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getItem() instanceof ArmorItem) return false;
        return stack.is(BodyguardItemTags.MAIN_HAND_EQUIPMENT)
                || stack.getItem() instanceof AxeItem || stack.getItem() instanceof PickaxeItem
                || stack.getItem() instanceof HoeItem
                || stack.canPerformAction(ToolActions.AXE_DIG)
                || stack.canPerformAction(ToolActions.PICKAXE_DIG)
                || stack.canPerformAction(ToolActions.SHOVEL_DIG)
                || stack.canPerformAction(ToolActions.HOE_DIG)
                || stack.canPerformAction(ToolActions.SHEARS_DIG)
                // Vanilla and modded melee equipment can register attack damage
                // without extending SwordItem; equip by the shared attribute API.
                || stack.getAttributeModifiers(EquipmentSlot.MAINHAND)
                        .containsKey(Attributes.ATTACK_DAMAGE);
    }

    public static boolean isOffHandEquipable(ItemStack stack) {
        return stack != null && !stack.isEmpty() && (stack.is(BodyguardItemTags.OFF_HAND_EQUIPMENT)
                || stack.getUseAnimation() == UseAnim.BLOCK);
    }
}
