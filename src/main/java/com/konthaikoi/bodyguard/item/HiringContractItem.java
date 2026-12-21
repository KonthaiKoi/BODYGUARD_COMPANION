package com.konthaikoi.bodyguard.item;

import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** A one-use contract that hires a new generation after the previous guard died. */
public final class HiringContractItem extends Item {
    public HiringContractItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) return InteractionResultHolder.sidedSuccess(stack, true);
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.fail(stack);
        }

        if (CompanionLifecycleService.hireReplacementForOwner(serverPlayer) == null) {
            return InteractionResultHolder.fail(stack);
        }
        if (!player.getAbilities().instabuild) stack.shrink(1);
        serverPlayer.sendSystemMessage(Component.translatable("bodyguard_companion.hiring_contract.used"));
        return InteractionResultHolder.sidedSuccess(stack, false);
    }
}
