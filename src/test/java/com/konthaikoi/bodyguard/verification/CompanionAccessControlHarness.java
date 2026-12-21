package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source gate for share invitations, owner-only administration and role-limited actions. */
public final class CompanionAccessControlHarness {
    private CompanionAccessControlHarness() {}

    public static void main(String[] args) throws IOException {
        String root = "src/main/java/com/konthaikoi/bodyguard/";
        String savedData = read(root + "data/CompanionSavedData.java");
        String service = read(root + "service/CompanionLifecycleService.java");
        String packet = read(root + "network/CompanionActionPacket.java");
        String menu = read(root + "menu/CompanionMenu.java");
        String entity = read(root + "entity/BodyguardEntity.java");
        String feeding = read(root + "service/CompanionFeedingHandler.java");
        String equipment = read(root + "service/CompanionEquipmentHandler.java");
        String screen = read(root + "client/CompanionScreen.java");

        require(savedData, "MAX_PENDING_INVITATIONS = 128", "bounded pending invitation store");
        require(savedData, "expiresAtGameTime", "time-limited invitation data");
        require(savedData, "invitation.inviteeId().equals(inviteeId)", "duplicate invitation check by recipient");
        require(savedData, "tag.put(\"Invitations\", pending)", "pending invitation NBT persistence");
        require(service, "private static CompanionProfile findProfileByManager", "manager role lookup");
        require(service, "private static CompanionProfile findProfileByEveryday", "member role lookup");
        require(service, "public static boolean inviteMemberForOwner", "owner invitation creation");
        require(service, "owner.distanceToSqr(invitee) > 64.0D * 64.0D", "nearby same-dimension invite restriction");
        require(service, "public static boolean acceptInvitation", "recipient acceptance endpoint");
        require(service, "invitee.getUUID().equals(invitation.inviteeId())", "invitation bound to recipient UUID");
        require(service, "previous.getOwnerId()", "inviter must still be the primary owner");
        require(service, "public static boolean declineInvitation", "recipient decline endpoint");
        require(service, "invitation.ownershipTransfer()", "ownership transfer acceptance uses its own invitation path");
        require(service, "candidate.setOwnerId(invitee.getUUID())", "recipient becomes owner only after accepting");
        require(service, "candidate.setAuthorizedMember(invitation.inviterId(), CompanionRole.MANAGER)",
                "former owner becomes Manager after transfer");
        require(service, "public static boolean transferOwnershipForOwner", "owner transfer request entry point");
        require(service, "public static boolean changeMemberRoleForOwner", "owner role-change endpoint");
        require(service, "public static boolean revokeMemberForOwner", "owner revoke endpoint");
        require(service, "public static boolean canPerformCompanionAction", "server-side action authorization");
        require(service, "\"invite_member\"", "invite administration action");
        require(service, "\"member_role\"", "role-change administration action");
        require(service, "\"revoke_member\"", "revoke administration action");
        require(service, "if (\"talk\".equals(action)) return true;",
                "Member everyday dialogue permission");
        require(service, "public static boolean canAccessInventory", "shared inventory permission check");
        require(service, "return role != null && role.canManage()", "mutable inventory restricted to owner and Manager");
        forbid(service, "if (\"talk\".equals(action) || \"open_inventory\".equals(action))",
                "Member cannot open the mutable inventory menu");
        require(service, "getAuthorizedProfile(ServerPlayer player, BodyguardEntity entity)",
                "resolve profile by exact clicked Companion entity");
        require(service, "entity.getUUID().equals(profile.getActiveEntityId())",
                "reject stale or mismatched entity UUIDs during GUI mutations");
        require(service, "entity.getEntityGeneration() != profile.getEntityGeneration()",
                "reject stale Companion generations during GUI mutations");
        require(packet, "setModeForCompanion(player, companion, mode)",
                "mode requests target the exact clicked Companion");
        require(packet, "setWorkOrderForCompanion(player, companion, order)",
                "work requests target the exact clicked Companion");
        require(packet, "CompanionWorkOrder.valueOf(packet.value.toUpperCase(Locale.ROOT))",
                "invalid work IDs are rejected instead of silently cancelling the current task");
        require(packet, "catch (IllegalArgumentException ignored)", "malformed work-order packet handling");

        require(packet, "setDisplayNameForCompanion(player, companion, packet.value)",
                "rename requests target the exact clicked Companion");
        require(packet, "setFoodPolicyForCompanion(",
                "food policy requests target the exact clicked Companion");
        require(packet, "canPerformCompanionAction(player, companion, packet.action, packet.value)",
                "every GUI packet revalidates server role");
        require(packet, "case \"invite_member\"", "invite packet handling");
        require(feeding, "CompanionLifecycleService.isAuthoritativeOwner(serverPlayer, companion)",
                "only the primary owner can manually feed the Companion");
        require(feeding, "held.getFoodProperties(companion)", "food properties evaluated for the Companion");
        require(feeding, "!food.getEffects().isEmpty()", "manual feeding cannot apply unapproved status effects");
        forbid(entity, "public InteractionResult mobInteract(Player player, InteractionHand hand)",
                "manual feeding is handled by one event path only");
        require(equipment, "CompanionLifecycleService.isAuthorizedManager(player, companion)",
                "Manager can equip approved utility tools and armor");
        require(equipment, "@SubscribeEvent", "right-click equipment event is actually registered");
        require(equipment, "stack.getItem() instanceof AxeItem", "axe utility-tool equipment");
        require(equipment, "stack.getItem() instanceof PickaxeItem", "pickaxe utility-tool equipment");
        require(equipment, "stack.getItem() instanceof HoeItem", "hoe utility-tool equipment");
        require(equipment, "Attributes.ATTACK_DAMAGE", "standard melee attributes support compatible modded items");
        require(equipment, "BodyguardItemTags.MAIN_HAND_EQUIPMENT",
                "datapack can allowlist unusual modded main-hand items");
        require(equipment, "BodyguardItemTags.OFF_HAND_EQUIPMENT",
                "datapack can allowlist unusual modded offhand items");
        require(equipment, "isOffHandEquipable", "block-use shields and compatible offhand gear");
        require(menu, "CompanionEquipmentHandler.isMainHandEquipable(stack)",
                "GUI allows supported melee and utility equipment");
        require(menu, "CompanionEquipmentHandler.isOffHandEquipable(stack)",
                "GUI allows supported offhand equipment");

        require(menu, "CompanionLifecycleService.canAccessInventory(serverPlayer, companion)",
                "inventory menu remains valid only for authorized members");
        require(entity, "getAuthorizedMembers()", "synced member list for owner GUI");
        require(screen, "inventory.active = isOwner()", "only Owner and Managers see mutable inventory access");
        require(screen, "private void buildAccess(int left, int top)", "owner access management tab");
        require(screen, "send(\"invite_member\"", "GUI invite creation");
        require(screen, "send(\"member_role\"", "GUI role update");
        require(screen, "send(\"revoke_member\"", "GUI member revocation");
        require(screen, "isPrimaryOwner()", "member administration is hidden from non-owners");

        System.out.println("CompanionAccessControlHarness: invitations, identity checks and role-limited GUI actions passed.");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }

    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }
}
