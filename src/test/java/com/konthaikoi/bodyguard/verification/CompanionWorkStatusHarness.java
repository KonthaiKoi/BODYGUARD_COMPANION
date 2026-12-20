package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Source-level regression gate for synchronized task states and both GUI localizations. */
public final class CompanionWorkStatusHarness {
    private static final Path JAVA_ROOT = Path.of("src", "main", "java");
    private static final Path RESOURCE_ROOT = Path.of("src", "main", "resources", "assets",
            "bodyguard_companion", "lang");

    private CompanionWorkStatusHarness() {}

    public static void main(String[] args) throws IOException {
        String enumSource = read("com/konthaikoi/bodyguard/data/CompanionWorkStatus.java");
        String entity = read("com/konthaikoi/bodyguard/entity/BodyguardEntity.java");
        String workGoal = read("com/konthaikoi/bodyguard/entity/ai/CompanionWorkGoal.java");
        String pickupGoal = read("com/konthaikoi/bodyguard/entity/ai/CompanionPickupGoal.java");
        String screen = read("com/konthaikoi/bodyguard/client/CompanionScreen.java");
        List<String> statuses = List.of("idle", "searching", "moving", "working",
                "waiting_for_supplies", "no_target", "blocked_by_rules", "unreachable", "inventory_full");

        require(enumSource, "translationKey()", "status translation key");
        require(entity, "DATA_WORK_STATUS", "entity status synchronization");
        require(entity, "setWorkStatus(CompanionWorkStatus status)", "server status setter");
        require(workGoal, "CompanionWorkStatus.BLOCKED_BY_RULES", "mob-griefing blocker status");
        require(workGoal, "CompanionWorkStatus.WAITING_FOR_SUPPLIES", "missing supplies status");
        require(workGoal, "isMiningCandidate(order, state)", "nearby mining candidate validation");
        require(workGoal, "tool.isCorrectToolForDrops(state)", "item-specific mining tool validation");
        require(workGoal, "CompanionWorkStatus.UNREACHABLE", "unreachable target status");
        require(workGoal, "CompanionWorkStatus.INVENTORY_FULL", "work storage status");
        require(pickupGoal, "hasMatchingDropWithoutSpace()", "pickup storage diagnosis");
        require(pickupGoal, "CompanionWorkStatus.NO_TARGET", "pickup idle search status");
        require(screen, "companion.getWorkStatus().translationKey()", "GUI status display");
        String statusRender = "Component taskStatus = Component.translatable(companion.getWorkStatus().translationKey());";
        if (screen.split(statusRender, -1).length - 1 < 2)
            throw new AssertionError("Task status must be visible on both Overview and Work tabs.");


        for (String language : List.of("en_us.json", "th_th.json")) {
            String json = Files.readString(RESOURCE_ROOT.resolve(language), StandardCharsets.UTF_8);
            for (String status : statuses) {
                require(json, "\"bodyguard_companion.work_status." + status + "\"", language + " " + status);
            }
            require(json, "\"bodyguard_companion.gui.work.status\"", language + " status label");
        }

        System.out.println("CompanionWorkStatusHarness: checked " + statuses.size()
                + " synchronized statuses and both language files.");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(JAVA_ROOT.resolve(relative), StandardCharsets.UTF_8);
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }
}
