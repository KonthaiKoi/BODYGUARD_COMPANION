package com.konthaikoi.bodyguard.client;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.service.CompanionEquipmentHandler;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Opens the management GUI when a player right-clicks their Companion. */
@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID,
        bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class CompanionInteractionHandler {
    private CompanionInteractionHandler() {}

    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!event.getLevel().isClientSide || !(event.getTarget() instanceof BodyguardEntity companion)) return;
        if (event.getEntity().getItemInHand(event.getHand()).getFoodProperties(event.getEntity()) != null
                || CompanionEquipmentHandler.isEquipable(event.getEntity().getItemInHand(event.getHand()))) return;
        if (Minecraft.getInstance().player == null
                || !event.getEntity().getUUID().equals(Minecraft.getInstance().player.getUUID())) return;
        Minecraft.getInstance().setScreen(new CompanionScreen(companion));
        event.setCanceled(true);
    }
}
