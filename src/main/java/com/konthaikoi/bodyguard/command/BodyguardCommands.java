package com.konthaikoi.bodyguard.command;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Server-authoritative commands for the owner's companion. */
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
                                }))
                        .then(Commands.literal("mode")
                                .then(Commands.literal("follow")
                                        .executes(context -> setMode(context.getSource(),
                                                CompanionMode.FOLLOW_OWNER)))
                                .then(Commands.literal("follow_player")
                                        .then(Commands.argument("player", EntityArgument.player())
                                                .executes(context -> setFollowTarget(
                                                        context.getSource(),
                                                        EntityArgument.getPlayer(context, "player")))))
                                .then(Commands.literal("stay")
                                        .executes(context -> setMode(context.getSource(),
                                                CompanionMode.STAY_GUARD)))
                                .then(Commands.literal("wander")
                                        .executes(context -> setMode(context.getSource(),
                                                CompanionMode.WANDER)))
                                .then(Commands.literal("passive")
                                        .executes(context -> setMode(context.getSource(),
                                                CompanionMode.PASSIVE))))
                        .then(Commands.literal("status")
                                .executes(context -> {
                                    var player = context.getSource().getPlayerOrException();
                                    CompanionMode mode = CompanionLifecycleService.getModeForOwner(player);
                                    if (mode == null) {
                                        context.getSource().sendFailure(Component.literal(
                                                "You do not have a companion yet. Use /bodyguard summon."));
                                        return 0;
                                    }
                                    String readable = mode.name();
                                    context.getSource().sendSuccess(
                                            () -> Component.literal("Bodyguard mode: " + readable), false);
                                    return 1;
                                })));
    }

    private static int setFollowTarget(net.minecraft.commands.CommandSourceStack source,
                                       ServerPlayer target) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer owner = source.getPlayerOrException();
        if (!CompanionLifecycleService.setFollowTargetForOwner(owner, target)) {
            source.sendFailure(Component.literal(
                    "You do not have a companion yet. Use /bodyguard summon."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
                "Bodyguard will follow " + target.getGameProfile().getName() + "."), false);
        return 1;
    }

    private static int setMode(net.minecraft.commands.CommandSourceStack source,
                               CompanionMode mode) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        if (!CompanionLifecycleService.setModeForOwner(player, mode)) {
            source.sendFailure(Component.literal(
                    "You do not have a companion yet. Use /bodyguard summon."));
            return 0;
        }

        String readable = mode.name();
        source.sendSuccess(() -> Component.literal("Bodyguard mode changed to " + readable + "."), false);
        return 1;
    }
}
