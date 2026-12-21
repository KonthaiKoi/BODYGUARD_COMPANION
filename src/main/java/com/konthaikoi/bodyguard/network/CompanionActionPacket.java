package com.konthaikoi.bodyguard.network;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionWorkStatus;
import com.konthaikoi.bodyguard.data.CompanionFoodPolicy;
import com.konthaikoi.bodyguard.data.CompanionRole;
import java.util.UUID;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.menu.CompanionMenu;
import com.konthaikoi.bodyguard.service.CompanionLifecycleService;
import com.konthaikoi.bodyguard.service.CompanionSearchService;
import com.konthaikoi.bodyguard.service.CompanionExplorationService;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.NetworkEvent;

/** A bounded, allow-listed request sent by the Companion management screen. */
public final class CompanionActionPacket {
    private final int entityId;
    private final String action;
    private final String value;

    public CompanionActionPacket(int entityId, String action, String value) {
        this.entityId = entityId;
        this.action = action == null ? "" : action;
        this.value = value == null ? "" : value;
    }

    public static void encode(CompanionActionPacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.entityId);
        buffer.writeUtf(packet.action, 32);
        buffer.writeUtf(packet.value, 128);
    }

    public static CompanionActionPacket decode(FriendlyByteBuf buffer) {
        return new CompanionActionPacket(buffer.readVarInt(), buffer.readUtf(32), buffer.readUtf(128));
    }

    public static void handle(CompanionActionPacket packet, Supplier<NetworkEvent.Context> contextSupplier) {
        NetworkEvent.Context context = contextSupplier.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null) return;
            boolean remoteTaskControl = switch (packet.action) {
                case "stop", "find_biome", "find_structure", "search_item",
                        "explore_pause", "explore_resume", "explore_stop" -> true;
                default -> false;
            };
            if (!(player.level().getEntity(packet.entityId) instanceof BodyguardEntity companion)
                    || !companion.isAlive()
                    || !CompanionLifecycleService.canPerformCompanionAction(player, companion, packet.action, packet.value)
                    || (!remoteTaskControl && player.distanceToSqr(companion) > 64.0D)) {
                player.sendSystemMessage(Component.translatable("bodyguard_companion.error.not_authorized"));
                return;
            }

            boolean success = false;
            switch (packet.action) {
                case "open_inventory" -> {
                    NetworkHooks.openScreen(player, new SimpleMenuProvider(
                            (id, inventory, user) -> new CompanionMenu(id, inventory, companion),
                            Component.translatable("bodyguard_companion.gui.inventory.title")),
                            buffer -> buffer.writeVarInt(companion.getId()));
                    success = true;
                }
                case "sort_inventory" -> success =
                        CompanionLifecycleService.sortInventoryForCompanion(player, companion);
                case "mode" -> {
                    try {
                        CompanionMode mode = CompanionMode.valueOf(packet.value.toUpperCase(Locale.ROOT));
                        success = CompanionLifecycleService.setModeForCompanion(player, companion, mode);
                    } catch (IllegalArgumentException ignored) {
                        success = false;
                    }
                }
                case "work" -> {
                    try {
                        // Unknown values must not silently become NONE and cancel a valid active task.
                        CompanionWorkOrder order = CompanionWorkOrder.valueOf(packet.value.toUpperCase(Locale.ROOT));
                        success = CompanionLifecycleService.setWorkOrderForCompanion(player, companion, order);
                    } catch (IllegalArgumentException ignored) {
                        success = false;
                    }
                }
                case "queue_work" -> {
                    try {
                        CompanionWorkOrder order = CompanionWorkOrder.valueOf(packet.value.toUpperCase(Locale.ROOT));
                        success = CompanionLifecycleService.queueWorkOrderForCompanion(player, companion, order);
                    } catch (IllegalArgumentException ignored) {
                        success = false;
                    }
                }
                case "stop" -> {
                    boolean stoppedWork = CompanionLifecycleService.stopWorkOrderForCompanion(player, companion);
                    boolean stoppedExplore = CompanionExplorationService.stop(player, companion);
                    success = stoppedWork || stoppedExplore;
                }
                case "unequip" -> {
                    try {
                        EquipmentSlot slot = EquipmentSlot.valueOf(packet.value.toUpperCase(Locale.ROOT));
                        success = slot != EquipmentSlot.OFFHAND
                                && CompanionLifecycleService.unequipForCompanion(player, companion, slot);
                    } catch (IllegalArgumentException ignored) {
                        success = false;
                    }
                }
                case "rename" -> success = CompanionLifecycleService.setDisplayNameForCompanion(player, companion, packet.value);
                case "rename_reset" -> success = CompanionLifecycleService.setDisplayNameForCompanion(player, companion, com.konthaikoi.bodyguard.data.CompanionProfile.DEFAULT_DISPLAY_NAME);
                case "skin_reset" -> success = CompanionLifecycleService.setSkinSourceForCompanion(player, companion, null);
                case "skin_owner" -> success =
                        CompanionLifecycleService.setSkinSourceForCompanion(player, companion, player.getUUID());
                case "find_biome" -> success = CompanionSearchService.findBiome(player, companion, packet.value);
                case "find_structure" -> success = CompanionSearchService.findStructure(player, companion, packet.value);
                case "collect_item" -> success = packet.value.isBlank()
                        ? CompanionLifecycleService.setWorkOrderForCompanion(player, companion, CompanionWorkOrder.COLLECT_ITEMS)
                        : CompanionLifecycleService.setPickupItemForCompanion(player, companion, packet.value);
                case "search_item" -> success =
                        CompanionExplorationService.startItemSearch(player, companion, packet.value);
                case "skin_player" -> {
                    if (!packet.value.isBlank()) {
                        ServerPlayer source = player.getServer().getPlayerList().getPlayerByName(packet.value);
                        if (source != null) success = CompanionLifecycleService.setSkinSourceForCompanion(player, companion, source.getUUID());
                    }
                }
                case "follow_player" -> {
                    if (!packet.value.isBlank()) {
                        ServerPlayer target = player.getServer().getPlayerList().getPlayerByName(packet.value);
                        if (target != null) success = CompanionLifecycleService.setFollowTargetForCompanion(player, companion, target);
                    }
                }
                case "food_policy" -> {
                    try {
                        success = CompanionLifecycleService.setFoodPolicyForCompanion(
                                player, companion, CompanionFoodPolicy.valueOf(packet.value.toUpperCase(Locale.ROOT)));
                    } catch (IllegalArgumentException ignored) {
                        success = false;
                    }
                }
                case "follow_distance" -> {
                    try {
                        int distance = Integer.parseInt(packet.value);
                        success = CompanionLifecycleService.setFollowDistanceForCompanion(player, companion, distance);
                    } catch (NumberFormatException ignored) {
                        success = false;
                    }
                }
                case "work_radius" -> {
                    try {
                        int radius = Integer.parseInt(packet.value);
                        success = CompanionLifecycleService.setWorkRadiusForCompanion(player, companion, radius);
                    } catch (NumberFormatException ignored) {
                        success = false;
                    }
                }
                case "explore_start" -> {
                    try {
                        success = CompanionExplorationService.start(player, companion,
                                Integer.parseInt(packet.value));
                    } catch (NumberFormatException ignored) {
                        success = false;
                    }
                }
                case "explore_pause" -> success = CompanionExplorationService.pause(player, companion);
                case "explore_resume" -> success = CompanionExplorationService.resume(player, companion);
                case "explore_stop" -> success = CompanionExplorationService.stop(player, companion);
                case "invite_member" -> {
                    String[] parts = packet.value.split("\\|", 2);
                    if (parts.length == 2 && !parts[0].isBlank()) {
                        ServerPlayer target = player.getServer().getPlayerList().getPlayerByName(parts[0].strip());
                        CompanionRole role = CompanionRole.fromId(parts[1]);
                        if (target != null && role != null) {
                            success = CompanionLifecycleService.inviteMemberForOwner(player, target, role);
                        }
                    }
                }
                case "member_role" -> {
                    String[] parts = packet.value.split("\\|", 2);
                    if (parts.length == 2) {
                        try {
                            success = CompanionLifecycleService.changeMemberRoleForOwner(
                                    player, UUID.fromString(parts[0]), CompanionRole.valueOf(parts[1].toUpperCase(Locale.ROOT)));
                        } catch (IllegalArgumentException ignored) {
                            success = false;
                        }
                    }
                }
                case "revoke_member" -> {
                    try {
                        success = CompanionLifecycleService.revokeMemberForOwner(player, UUID.fromString(packet.value));
                    } catch (IllegalArgumentException ignored) {
                        success = false;
                    }
                }
                case "transfer_owner" -> {
                    if (!packet.value.isBlank()) {
                        ServerPlayer target = player.getServer().getPlayerList().getPlayerByName(packet.value);
                        if (target != null) success = CompanionLifecycleService.transferOwnershipForOwner(player, target);
                    }
                }
                case "talk" -> {
                    CompanionWorkStatus status = companion.getWorkStatus();
                    if (status == CompanionWorkStatus.IDLE) {
                        int line = player.getRandom().nextInt(5) + 1;
                        player.sendSystemMessage(Component.translatable("bodyguard_companion.dialogue.line." + line));
                    } else {
                        String statusKey = status.name().toLowerCase(Locale.ROOT);
                        Component activeWork = Component.translatable("bodyguard_companion.work_order."
                                + companion.getWorkOrder().name().toLowerCase(Locale.ROOT));
                        player.sendSystemMessage(Component.translatable(
                                "bodyguard_companion.dialogue.status." + statusKey, activeWork));
                    }
                    success = true;
                }
                default -> player.sendSystemMessage(Component.translatable("bodyguard_companion.error.try_again"));
            }

            boolean searchAction = "find_biome".equals(packet.action)
                    || "find_structure".equals(packet.action)
                    || "search_item".equals(packet.action);
            if (!success) {
                if (!searchAction) {
                    player.sendSystemMessage(Component.translatable("bodyguard_companion.error.try_again"));
                }
            } else if (!"talk".equals(packet.action) && !"transfer_owner".equals(packet.action)
                    && !"collect_item".equals(packet.action) && !"search_item".equals(packet.action)
                    && !"sort_inventory".equals(packet.action)
                    && !packet.action.startsWith("explore_") && !searchAction) {
                player.sendSystemMessage(Component.translatable("bodyguard_companion.gui.saved"));
            }
        });
        context.setPacketHandled(true);
    }
}
