package com.konthaikoi.bodyguard.item;

import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import java.util.List;
/** Reusable whistle that safely recalls the owner's active companion. */
public final class RecallWhistleItem extends Item {
    public RecallWhistleItem(Properties properties) { super(properties); }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("bodyguard_companion.recall.tooltip"));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) return InteractionResultHolder.sidedSuccess(stack, true);
        if (!(player instanceof ServerPlayer owner)) return InteractionResultHolder.fail(stack);
        boolean recalled = CompanionLifecycleService.recallForOwner(owner);
        owner.sendSystemMessage(Component.translatable(recalled
                ? "bodyguard_companion.recall.success" : "bodyguard_companion.recall.failed"));
        return recalled ? InteractionResultHolder.sidedSuccess(stack, false) : InteractionResultHolder.fail(stack);
    }
}
