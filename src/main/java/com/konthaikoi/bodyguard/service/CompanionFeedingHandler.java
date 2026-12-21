package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Lets the owner feed their Companion by right-clicking with an edible item. */
@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CompanionFeedingHandler {
    private CompanionFeedingHandler() {}

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || !(event.getTarget() instanceof BodyguardEntity companion)) return;

        Player player = event.getEntity();
        ItemStack held = player.getItemInHand(event.getHand());
        FoodProperties food = held.getFoodProperties(companion);
        if (food == null || food.getNutrition() <= 0 || !food.getEffects().isEmpty()) return;

        event.setCanceled(true);
        if (!(player instanceof ServerPlayer serverPlayer)
                || !CompanionLifecycleService.isAuthoritativeOwner(serverPlayer, companion)) {
            player.sendSystemMessage(Component.translatable("bodyguard_companion.error.not_owner"));
            return;
        }

        float missingHealth = companion.getMaxHealth() - companion.getHealth();
        if (missingHealth <= 0.01F) {
            player.sendSystemMessage(Component.translatable("bodyguard_companion.feed.full"));
            return;
        }

        float before = companion.getHealth();
        companion.heal(Math.min(missingHealth, Math.max(1.0F, food.getNutrition() * 0.75F)));
        companion.playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT, 0.8F,
                0.9F + companion.getRandom().nextFloat() * 0.2F);
        float restored = companion.getHealth() - before;
        if (restored <= 0.0F) return;

        if (!player.getAbilities().instabuild) held.shrink(1);
        serverPlayer.sendSystemMessage(Component.translatable(
                "bodyguard_companion.feed.healed", Math.round(restored)));
    }
}
