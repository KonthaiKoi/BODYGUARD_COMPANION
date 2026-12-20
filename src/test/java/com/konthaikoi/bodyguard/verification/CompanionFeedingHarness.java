package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source regression gate for a single authoritative manual-feeding path. */
public final class CompanionFeedingHarness {
    private CompanionFeedingHarness() {}

    public static void main(String[] args) throws IOException {
        String entity = read("src/main/java/com/konthaikoi/bodyguard/entity/BodyguardEntity.java");
        String handler = read("src/main/java/com/konthaikoi/bodyguard/service/CompanionFeedingHandler.java");

        forbid(entity, "mobInteract(Player player, InteractionHand hand)",
                "do not process manual food twice through EntityInteract and mobInteract");
        require(handler, "@SubscribeEvent", "one subscribed feeding interaction handler");
        require(handler, "held.getFoodProperties(companion)", "stack-specific food properties for the Companion");
        require(handler, "!food.getEffects().isEmpty()", "do not consume food with attached status effects");
        require(handler, "CompanionLifecycleService.isAuthoritativeOwner(serverPlayer, companion)",
                "require exact current owner and entity generation");
        require(handler, "Math.min(missingHealth", "healing cannot exceed missing health");
        require(handler, "held.shrink(1)", "consume exactly one item after successful healing");

        System.out.println("CompanionFeedingHarness: single-path, owner-authority and food safety gates passed.");
    }

    private static String read(String path) throws IOException {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }
    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }
    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }
}
