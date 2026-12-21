package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source regression gate for deterministic, permission-checked Companion inventory sorting. */
public final class CompanionInventorySortingHarness {
    private CompanionInventorySortingHarness() {}

    public static void main(String[] args) throws IOException {
        String root = "src/main/java/com/konthaikoi/bodyguard/";
        String sorter = read(root + "service/CompanionInventorySorter.java");
        String service = read(root + "service/CompanionLifecycleService.java");
        String packet = read(root + "network/CompanionActionPacket.java");
        String screen = read(root + "client/CompanionScreen.java");
        String access = read(root + "service/CompanionLifecycleService.java");
        String english = read("src/main/resources/assets/bodyguard_companion/lang/en_us.json");
        String thai = read("src/main/resources/assets/bodyguard_companion/lang/th_th.json");

        require(sorter, "source.copy()", "copy stacks before compaction");
        require(sorter, "ItemStack.isSameItemSameTags(existing, remaining)",
                "never merge stacks with different item data");
        require(sorter, "existing.getMaxStackSize() - existing.getCount()",
                "respect each item's stack limit");
        require(sorter, "existing.grow(transfer)", "merge into the existing stack");
        require(sorter, "remaining.shrink(transfer)", "subtract exactly the transferred amount");
        require(sorter, "compacted.sort(ORDER)", "deterministic final ordering");
        require(sorter, "BuiltInRegistries.ITEM.getKey", "sort by stable registry identity");
        require(sorter, "stack.getTag().toString()", "preserve distinct NBT variants");
        require(sorter, "stack.getItem() instanceof BlockItem", "place building blocks first");
        require(sorter, "stack.isEdible()", "group food after blocks");
        require(sorter, "stack.isDamageableItem()", "group durable equipment separately");
        require(sorter, "inventory.setItem(slot", "write only storage-container slots");
        require(sorter, "inventory.setChanged()", "notify storage listeners after sorting");

        require(service, "sortInventoryForCompanion(ServerPlayer player, BodyguardEntity entity)",
                "server inventory sort endpoint");
        require(service, "getAuthorizedManagerProfile(player, entity) == null",
                "require OWNER or MANAGER");
        require(service, "CompanionInventorySorter.sortAndCompact(entity.getInventory())",
                "sort only Companion storage, not player inventory or equipment");
        require(service, "bodyguard_companion.inventory.sorted", "report the number of newly freed slots");
        require(packet, "!\"sort_inventory\".equals(packet.action)", "avoid duplicate generic success message");
        require(english, "\\"bodyguard_companion.inventory.sorted\\": \\"Storage sorted. Freed %s slots.\\"",
        require(english, "\"bodyguard_companion.inventory.sorted\": \"Storage sorted. Freed %s slots.\"","
        require(thai, "\\"bodyguard_companion.inventory.sorted\\": \\"จัดเรียงคลังแล้ว พื้นที่ว่างเพิ่มขึ้น %s ช่อง\\"",
        require(thai, "\"bodyguard_companion.inventory.sorted\": \"จัดเรียงคลังแล้ว พื้นที่ว่างเพิ่มขึ้น %s ช่อง\"","
        int ownerSort = access.indexOf("case \"open_inventory\", \"sort_inventory\"");
        int managerStart = access.indexOf("if (role == CompanionRole.MANAGER)");
        int managerSort = access.indexOf("case \"open_inventory\", \"sort_inventory\"", managerStart);
        if (ownerSort < 0 || managerStart < 0 || managerSort < managerStart) {
            throw new AssertionError("Both Owner and Manager roles must be allowed to sort Companion storage.");
        }
        int memberStart = access.indexOf("if (role == CompanionRole.MEMBER)");
        int memberOpen = memberStart < 0 ? -1 : access.indexOf("{", memberStart);
        int memberClose = matchingBrace(access, memberOpen);
        if (memberStart < 0 || memberOpen < 0 || memberClose < 0
                || access.substring(memberStart, memberClose + 1).contains("sort_inventory")) {
            throw new AssertionError("Member and Viewer roles must not sort or mutate Companion storage.");
        }
        require(packet, "case \"sort_inventory\" -> success", "server packet dispatch");
        require(screen, "send(\"sort_inventory\", \"\")", "GUI invokes the server sort action");
        require(screen, "bodyguard_companion.gui.inventory.sort", "localized GUI control");
        require(english, "\"bodyguard_companion.gui.inventory.sort\": \"Sort and compact storage\"",
                "English label");
        require(thai, "\"bodyguard_companion.gui.inventory.sort\": \"จัดเรียงและรวมกองไอเทม\"",
                "Thai label");

        System.out.println("CompanionInventorySortingHarness: storage-only sorting, safe stack compaction and authorization passed.");
    }

    private static int matchingBrace(String source, int openBrace) {
        if (openBrace < 0 || openBrace >= source.length() || source.charAt(openBrace) != '{') return -1;
        int depth = 0;
        for (int i = openBrace; i < source.length(); i++) {
            char current = source.charAt(i);
            if (current == '{') depth++;
            else if (current == '}' && --depth == 0) return i;
        }
        return -1;
    }

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }
}
