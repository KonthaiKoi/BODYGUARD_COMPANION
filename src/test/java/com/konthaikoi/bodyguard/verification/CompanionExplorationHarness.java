package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source-level regression gates for bounded chunk exploration and the unified search drawer. */
public final class CompanionExplorationHarness {
    private CompanionExplorationHarness() {}

    public static void main(String[] args) throws IOException {
        String root = "src/main/java/com/konthaikoi/bodyguard/";
        String saved = read(root + "data/CompanionExplorationSavedData.java");
        String spiral = read(root + "data/ChunkSpiral.java");
        String service = read(root + "service/CompanionExplorationService.java");
        String lifecycle = read(root + "service/CompanionLifecycleService.java");
        String goal = read(root + "entity/ai/CompanionExploreGoal.java");
        String entity = read(root + "entity/BodyguardEntity.java");
        String follow = read(root + "entity/ai/OwnerFollowGoal.java");
        String screen = read(root + "client/CompanionScreen.java");
        String packet = read(root + "network/CompanionActionPacket.java");
        String search = read(root + "service/CompanionSearchService.java");
        String en = read("src/main/resources/assets/bodyguard_companion/lang/en_us.json");
        String th = read("src/main/resources/assets/bodyguard_companion/lang/th_th.json");

        require(saved, "MAX_SCAN_CHUNKS = 10_000", "10,000 chunk limit");
        require(saved, "tag.put(\"Plans\", list)", "exploration SavedData persistence");
        require(saved, "CursorX", "saved spiral cursor");
        require(saved, "boolean targetMode", "persisted destination-travel mode");
        require(saved, "beginTargetPlan(", "persistent search destination plans");
        require(saved, "TargetBlockX", "saved destination coordinates");
        require(saved, "completeTarget(UUID companionId)", "durable target-arrival state");
        require(spiral, "public static Cursor next(Cursor cursor)", "deterministic spiral");
        require(service, "TicketType.create(\"bodyguard_companion_explore\", Comparator.<UUID>naturalOrder())",
                "removable region-ticket type");
        require(service, "addRegionTicket(EXPLORATION_TICKET, wanted, 0, entityId, true)",
                "ticket current and next chunks only");
        require(service, "removeRegionTicket(EXPLORATION_TICKET, old, 0, entityId, true)",
                "remove tickets for departed chunks");
        require(service, "MAX_ITEMS_COLLECTED_PER_CHUNK = 32", "bounded item scan per chunk");
        require(service, "companion.acceptsPickupItem(item.getItem())",
                "only collect items matching the selected search filter");
        require(service, "companion.getInventory().canAddItem(item.getItem())",
                "do not collect items when the bodyguard inventory is full");
        require(service, "level.getChunkSource().hasChunk(chunk.x, chunk.z)",
                "scan only the route chunk after it has loaded");
        require(goal, "CHUNK_LOAD_TIMEOUT_TICKS = 240", "skip chunks that do not load");
        require(goal, "MAX_TICKS_PER_CHUNK = 400", "bound attempts to walk each chunk");
        require(goal, "nextChunkToward(", "walk long-distance targets one adjacent chunk at a time");
        require(goal, "findTargetWaypoint(", "safe final waypoint near search coordinates");
        require(goal, "CompanionExplorationService.completeTarget(companion)",
                "complete destination route after physically reaching its waypoint");
        require(goal, "CompanionExplorationService.failTarget(companion)",
                "release route cleanly when destination cannot be reached");
        forbid(goal, "teleportTo(", "exploration never teleports");
        forbid(service, "getChunkSource().getChunk(", "exploration never force-loads route chunks");
        require(entity, "new CompanionExploreGoal(this)", "exploration AI goal registration");
        require(entity, "getExplorationProgress()", "synchronized progress");
        require(entity, "Math.min(4, state)", "synchronized destination-travel state");
        require(service, "plan.targetMode() ? 4 : 1", "separate travelling status");
        require(service, "plan.targetMode() && plan.active()", "completed target keeps full progress");
        require(goal, "finalDestinationChunk != finalDestinationWaypoint",
                "replace intermediate waypoint with the final search destination waypoint");
        require(screen, "case 4 -> \"bodyguard_companion.gui.explore.status.travelling\"",
                "visible destination travel status");
        require(screen, "companion.getExplorationState() == 4",
                "pause and stop controls support destination travel");
        require(en, "Walking to search destination", "English destination status");
        require(th, "กำลังเดินทางไปยังตำแหน่งที่ค้นพบ", "Thai destination status");
        require(follow, "CompanionExplorationService.isActive(companion)", "follow yields during exploration");
        require(screen, "mouseScrolled(double mouseX, double mouseY, double delta)",
                "mouse-wheel search drawer scrolling");
        require(screen, "int startIndex = searchScrollOffset;",
                "scroll the result drawer one entry at a time");
        require(screen, "searchScrollOffset + row",
                "select the correct visible row after scrolling");
        require(en, "Showing %s–%s of %s", "English search drawer range");
        require(th, "แสดง %s–%s จาก %s รายการ", "Thai search drawer range");
        require(screen, "SearchCategory.values()", "single multi-category search drawer");
        require(screen, "registry.getTagNames()", "modded structure-tag catalog");
        require(screen, "entries.add(new SearchEntry(id.toString(), display))",
                "show readable localized item names instead of registry codes");
        require(screen, "return id.getPath().replace('_', ' ');",
                "show readable biome and place names without namespaces");
        require(service, "startItemSearch(ServerPlayer owner, BodyguardEntity companion, String itemId)",
                "item search starts a bounded exploration route");
        require(service, "CompanionExplorationSavedData.MAX_SCAN_CHUNKS",
                "item search uses the full 10,000 chunk bound");
        require(packet, "case \"search_item\"",
                "search drawer item selection starts an exploration-backed item search");
        require(lifecycle, "search_item", "owner and manager roles may run item searches");
        require(screen, "send(\"search_item\", entry.id())",
                "item selection uses the exploration-backed search action");
        require(en, "Searching for %1$s while walking up to %2$s chunks",
                "English item search feedback");
        require(service, "companion.getPickupItemId()",
                "show the resolved item display name rather than its technical ID");
        require(th, "กำลังค้นหา %1$s โดยเดินสำรวจได้สูงสุด %2$s ชังก์",
                "Thai item search feedback");
        require(en, "Dropped items", "English item search category is explicit");
        require(th, "ของที่ตกอยู่", "Thai item search category is explicit");
        require(packet, "case \"explore_start\"", "start route action");
        require(packet, "case \"explore_resume\"", "resume route action");
        require(packet, "case \"stop\", \"find_biome\", \"find_structure\", \"search_item\"",
                "allowlist for remote route controls");
        require(packet, "(!remoteTaskControl && player.distanceToSqr(companion) > 64.0D)",
                "distance bypass is limited to authorized remote task controls");
        require(packet, "CompanionLifecycleService.canPerformCompanionAction(player, companion, packet.action, packet.value)",
                "remote commands still require owner or manager permission");
        require(en, "bodyguard_companion.gui.tab.explore", "English exploration label");
        require(th, "bodyguard_companion.gui.tab.explore", "Thai exploration label");
        require(screen, "private enum Tab { OVERVIEW, BEHAVIOR, WORK, EQUIPMENT, PROFILE, SETTINGS, EXPLORE, MANAGEMENT }",
                "compact grouped main navigation");
        require(screen, "private void buildProfile(int left, int top)",
                "name and skin controls share one profile page");
        require(screen, "addWorkButton(left + 170, top + 154, \"build_wall\")",
                "construction orders are grouped with work orders");
        require(screen, "private void buildExplorePage(int left, int top)",
                "search and route exploration share one page");
        require(screen, "private void buildManagementPage(int left, int top)",
                "member and ownership controls share one management page");
        require(en, "bodyguard_companion.gui.tab.profile", "English profile label");
        require(th, "bodyguard_companion.gui.tab.profile", "Thai profile label");
        require(en, "bodyguard_companion.gui.management.view.transfer", "English transfer subtab");
        require(th, "bodyguard_companion.gui.management.view.transfer", "Thai transfer subtab");
        require(en, "Bodyguard is walking to the search result", "English destination travel feedback");
        require(th, "บอดี้การ์ดกำลังเดินทางไปยังจุดที่ค้นพบ", "Thai destination travel feedback");
        require(packet, "CompanionSearchService.findBiome(player, companion, packet.value)",
                "biome lookup is centered on the bodyguard");
        require(packet, "CompanionSearchService.findStructure(player, companion, packet.value)",
                "structure lookup is centered on the bodyguard");
        require(search, "companion.blockPosition()",
                "search around the bodyguard's current chunk instead of the owner");
        require(search, "CompanionExplorationService.startTarget(owner, companion, target)",
                "GUI biome and structure results start a bodyguard travel route");
        require(search, "resolveStructureId(ServerLevel level, String input)",
                "structure tags from live registry");
        require(search, "STRUCTURE_SEARCH_RADIUS_CHUNKS = 16",
                "conservative structure search radius to protect server tick time");
        require(search, "STRUCTURE_SEARCH_COOLDOWN_NANOS",
                "structure search cooldown against repeated GUI requests");
        require(search, "allowStructureSearch(owner)",
                "throttled structure search entry point");
        require(search, "bodyguard_companion.search.structure.cooldown",
                "localized feedback when structure search is throttled");

        System.out.println("CompanionExplorationHarness: saved progress, bounded tickets and unified search gates passed.");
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
