package com.konthaikoi.bodyguard.command;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Minimal server command entry point for testing the companion lifecycle. */
@Mod.EventBusSubscriber(modid = BodyguardCompanion.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BodyguardCommands {
    private BodyguardCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("bodyguard")
                        .then(Commands.literal("summon")
                                .executes(context -> {
                                    var player = context.getSource().getPlayerOrException();
                                    BodyguardEntity companion =
                                            CompanionLifecycleService.createForOwner(player);
                                    if (companion == null) {
                                        context.getSource().sendFailure(Component.literal(
                                                "You already have a companion profile, or it could not be created."));
                                        return 0;
                                    }
                                    context.getSource().sendSuccess(
                                            () -> Component.literal("Your Bodyguard Companion has arrived."),
                                            false);
                                    return 1;
                                })));
    }
}
