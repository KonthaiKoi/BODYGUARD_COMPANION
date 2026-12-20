package com.konthaikoi.bodyguard.command;

import com.konthaikoi.bodyguard.BodyguardCompanion;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.datafixers.util.Pair;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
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
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    BodyguardEntity companion = CompanionLifecycleService.createForOwner(player);
                                    if (companion == null) {
                                        context.getSource().sendFailure(Component.translatable(
                                                "bodyguard_companion.command.summon.failed"));
                                        return 0;
                                    }
                                    context.getSource().sendSuccess(
                                            () -> Component.translatable("bodyguard_companion.command.summon.success"),
                                            false);
                                    return 1;
                                }))
                        .then(Commands.literal("come")
                                .executes(context -> setMode(context.getSource(), CompanionMode.FOLLOW_OWNER)))
                        .then(Commands.literal("guard")
                                .executes(context -> setMode(context.getSource(), CompanionMode.STAY_GUARD)))
                        .then(Commands.literal("mode")
                                .then(Commands.literal("follow")
                                        .executes(context -> setMode(context.getSource(), CompanionMode.FOLLOW_OWNER)))
                                .then(Commands.literal("follow_player")
                                        .then(Commands.argument("player", EntityArgument.player())
                                                .executes(context -> setFollowTarget(
                                                        context.getSource(), EntityArgument.getPlayer(context, "player")))))
                                .then(Commands.literal("stay")
                                        .executes(context -> setMode(context.getSource(), CompanionMode.STAY_GUARD)))
                                .then(Commands.literal("wander")
                                        .executes(context -> setMode(context.getSource(), CompanionMode.WANDER)))
                                .then(Commands.literal("passive")
                                        .executes(context -> setMode(context.getSource(), CompanionMode.PASSIVE))))
                        .then(Commands.literal("rename")
                                .then(Commands.literal("reset")
                                        .executes(context -> {
                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                            if (!CompanionLifecycleService.resetDisplayNameForOwner(player)) {
                                                context.getSource().sendFailure(Component.translatable(
                                                        "bodyguard_companion.command.rename.failed"));
                                                return 0;
                                            }
                                            context.getSource().sendSuccess(() -> Component.translatable(
                                                    "bodyguard_companion.command.rename.reset.success"), false);
                                            return 1;
                                        }))
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(context -> {
                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                            String name = StringArgumentType.getString(context, "name");
                                            if (!CompanionLifecycleService.setDisplayNameForOwner(player, name)) {
                                                context.getSource().sendFailure(Component.translatable(
                                                        "bodyguard_companion.command.rename.invalid"));
                                                return 0;
                                            }
                                            context.getSource().sendSuccess(() -> Component.translatable(
                                                    "bodyguard_companion.command.rename.success", name.strip()), false);
                                            return 1;
                                        })))
                        .then(Commands.literal("skin")
                                .then(Commands.literal("reset")
                                        .executes(context -> {
                                            ServerPlayer player = context.getSource().getPlayerOrException();
                                            if (!CompanionLifecycleService.resetSkinForOwner(player)) {
                                                context.getSource().sendFailure(Component.translatable(
                                                        "bodyguard_companion.command.skin.failed"));
                                                return 0;
                                            }
                                            context.getSource().sendSuccess(() -> Component.translatable(
                                                    "bodyguard_companion.command.skin.reset.success"), false);
                                            return 1;
                                        }))
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(context -> {
                                            ServerPlayer owner = context.getSource().getPlayerOrException();
                                            ServerPlayer source = EntityArgument.getPlayer(context, "player");
                                            if (!CompanionLifecycleService.setSkinSourceForOwner(owner, source.getUUID())) {
                                                context.getSource().sendFailure(Component.translatable(
                                                        "bodyguard_companion.command.skin.failed"));
                                                return 0;
                                            }
                                            context.getSource().sendSuccess(() -> Component.translatable(
                                                    "bodyguard_companion.command.skin.success",
                                                    source.getGameProfile().getName()), false);
                                            return 1;
                                        })))
                        .then(Commands.literal("talk")
                                .executes(context -> {
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    if (CompanionLifecycleService.getDisplayNameForOwner(player) == null) {
                                        context.getSource().sendFailure(Component.translatable(
                                                "bodyguard_companion.command.status.none"));
                                        return 0;
                                    }
                                    int line = player.getRandom().nextInt(5) + 1;
                                    player.sendSystemMessage(Component.translatable(
                                            "bodyguard_companion.dialogue.line." + line));
                                    return 1;
                                }))
                        .then(Commands.literal("language")
                                .executes(context -> {
                                    context.getSource().sendSuccess(() -> Component.translatable(
                                            "bodyguard_companion.command.language.info"), false);
                                    return 1;
                                }))
                        .then(Commands.literal("ai")
                                .then(Commands.literal("status")
                                        .executes(context -> {
                                            context.getSource().sendSuccess(() -> Component.translatable(
                                                    "bodyguard_companion.ai.not_configured"), false);
                                            return 1;
                                        })))
                        .then(Commands.literal("work")
                                .then(Commands.literal("stop")
                                        .executes(context -> setWorkOrder(context.getSource(), CompanionWorkOrder.NONE)))
                                .then(Commands.literal("wood")
                                        .executes(context -> setWorkOrder(context.getSource(), CompanionWorkOrder.WOODCUTTING)))
                                .then(Commands.literal("stone")
                                        .executes(context -> setWorkOrder(context.getSource(), CompanionWorkOrder.STONE_MINING)))
                                .then(Commands.literal("ore")
                                        .executes(context -> setWorkOrder(context.getSource(), CompanionWorkOrder.ORE_MINING)))
                                .then(Commands.literal("farm")
                                        .executes(context -> setWorkOrder(context.getSource(), CompanionWorkOrder.FARMING)))
                                .then(Commands.literal("plant")
                                        .executes(context -> setWorkOrder(context.getSource(), CompanionWorkOrder.PLANTING))))
                        .then(Commands.literal("find")
                                .then(Commands.literal("biome")
                                        .then(Commands.argument("biome", StringArgumentType.word())
                                                .executes(context -> findBiome(
                                                        context.getSource(),
                                                        StringArgumentType.getString(context, "biome")))))
                                .then(Commands.literal("structure")
                                        .then(Commands.argument("tag", StringArgumentType.word())
                                                .executes(context -> findStructure(
                                                        context.getSource(),
                                                        StringArgumentType.getString(context, "tag"))))))
                        .then(Commands.literal("status")
                                .executes(context -> {
                                    ServerPlayer player = context.getSource().getPlayerOrException();
                                    CompanionMode mode = CompanionLifecycleService.getModeForOwner(player);
                                    String name = CompanionLifecycleService.getDisplayNameForOwner(player);
                                    if (mode == null || name == null) {
                                        context.getSource().sendFailure(Component.translatable(
                                                "bodyguard_companion.command.status.none"));
                                        return 0;
                                    }
                                    Component translatedMode = Component.translatable(
                                            "bodyguard_companion.mode." + mode.name().toLowerCase(java.util.Locale.ROOT));
                                    CompanionWorkOrder workOrder = CompanionLifecycleService.getWorkOrderForOwner(player);
                                    Component translatedWork = Component.translatable("bodyguard_companion.work_order."
                                            + (workOrder == null ? "none" : workOrder.name().toLowerCase(java.util.Locale.ROOT)));
                                    context.getSource().sendSuccess(() -> Component.translatable(
                                            "bodyguard_companion.command.status.detailed", name, translatedMode, translatedWork), false);
                                    return 1;
                                })));
    }

    private static int findBiome(net.minecraft.commands.CommandSourceStack source, String rawId)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ResourceLocation id = ResourceLocation.tryParse(rawId);
        if (id == null) {
            source.sendFailure(Component.translatable("bodyguard_companion.search.invalid_id", rawId));
            return 0;
        }

        ServerLevel level = player.serverLevel();
        ResourceKey<Biome> biomeKey = ResourceKey.create(Registries.BIOME, id);
        if (level.registryAccess().registryOrThrow(Registries.BIOME).getHolder(biomeKey).isEmpty()) {
            source.sendFailure(Component.translatable("bodyguard_companion.search.biome.unknown", id));
            return 0;
        }

        Pair<BlockPos, Holder<Biome>> result = level.findClosestBiome3d(
                holder -> holder.is(biomeKey), player.blockPosition(), 6400, 32, 16);
        if (result == null) {
            source.sendFailure(Component.translatable("bodyguard_companion.search.biome.not_found", id));
            return 0;
        }

        BlockPos pos = result.getFirst();
        source.sendSuccess(() -> Component.translatable(
                "bodyguard_companion.search.biome.found", id,
                pos.getX(), pos.getY(), pos.getZ()), false);
        return 1;
    }

    private static int findStructure(net.minecraft.commands.CommandSourceStack source, String rawTag)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ResourceLocation id = ResourceLocation.tryParse(rawTag);
        if (id == null) {
            source.sendFailure(Component.translatable("bodyguard_companion.search.invalid_id", rawTag));
            return 0;
        }

        ServerLevel level = player.serverLevel();
        TagKey<Structure> tag = TagKey.create(Registries.STRUCTURE, id);
        BlockPos pos = level.findNearestMapStructure(tag, player.blockPosition(), 100, false);
        if (pos == null) {
            source.sendFailure(Component.translatable("bodyguard_companion.search.structure.not_found", id));
            return 0;
        }

        source.sendSuccess(() -> Component.translatable(
                "bodyguard_companion.search.structure.found", id,
                pos.getX(), pos.getY(), pos.getZ()), false);
        return 1;
    }

    private static int setWorkOrder(net.minecraft.commands.CommandSourceStack source,
                                    CompanionWorkOrder order) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!CompanionLifecycleService.setWorkOrderForOwner(player, order)) {
            source.sendFailure(Component.translatable("bodyguard_companion.command.work.failed"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("bodyguard_companion.command.work.success",
                Component.translatable("bodyguard_companion.work_order." + order.name().toLowerCase(java.util.Locale.ROOT))), false);
        return 1;
    }

    private static int setFollowTarget(net.minecraft.commands.CommandSourceStack source,
                                       ServerPlayer target) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer owner = source.getPlayerOrException();
        if (!CompanionLifecycleService.setFollowTargetForOwner(owner, target)) {
            source.sendFailure(Component.translatable("bodyguard_companion.command.status.none"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable(
                "bodyguard_companion.command.follow_target.success",
                target.getGameProfile().getName()), false);
        return 1;
    }

    private static int setMode(net.minecraft.commands.CommandSourceStack source,
                               CompanionMode mode) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (!CompanionLifecycleService.setModeForOwner(player, mode)) {
            source.sendFailure(Component.translatable("bodyguard_companion.command.status.none"));
            return 0;
        }

        source.sendSuccess(() -> Component.translatable(
                "bodyguard_companion.command.mode.success",
                Component.translatable("bodyguard_companion.mode."
                        + mode.name().toLowerCase(java.util.Locale.ROOT))), false);
        return 1;
    }
}
