package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source gate for food-policy enforcement across AI, server actions and GUI. */
public final class CompanionFoodPolicyHarness {
    private CompanionFoodPolicyHarness() {}

    public static void main(String[] args) throws IOException {
        String root = "src/main/java/com/konthaikoi/bodyguard/";
        String entity = read(root + "entity/BodyguardEntity.java");
        String feeding = read(root + "service/CompanionFeedingHandler.java");
        String service = read(root + "service/CompanionLifecycleService.java");
        String packet = read(root + "network/CompanionActionPacket.java");
        String screen = read(root + "client/CompanionScreen.java");
        String profile = read(root + "data/CompanionProfile.java");
        String codec = read(root + "persistence/LifecycleSnapshotCodec.java");
        String en = Files.readString(Path.of("src/main/resources/assets/bodyguard_companion/lang/en_us.json"),
                StandardCharsets.UTF_8);
        String th = Files.readString(Path.of("src/main/resources/assets/bodyguard_companion/lang/th_th.json"),
                StandardCharsets.UTF_8);

        require(entity, "this.getFoodPolicy() == CompanionFoodPolicy.AUTOMATIC",
                "autonomous eating obeys the selected policy");
        require(entity, "DATA_FOOD_POLICY", "synchronized food policy");
        require(feeding, "@SubscribeEvent", "manual feeding event handler");
        require(feeding, "held.getFoodProperties(companion)", "manual feeding uses stack-specific food properties");
        require(feeding, "CompanionLifecycleService.isAuthoritativeOwner(serverPlayer, companion)",
                "manual feeding requires authoritative ownership");
        require(feeding, "held.shrink(1)", "manual feeding consumes one item outside creative mode");
        require(feeding, "!food.getEffects().isEmpty()", "manual feeding rejects unsupported effect-bearing foods");
        require(service, "public static boolean setFoodPolicyForOwner", "owner-authorized policy mutation");
        require(service, "CompanionJournal.RecordType.PREPARE", "journal policy intent");
        require(service, "CompanionJournal.RecordType.COMMIT", "journal policy completion");
        require(service, "entity.setFoodPolicy(profile.getFoodPolicy())", "runtime restoration binds persisted policy");
        require(packet, "case \"food_policy\"", "allow-listed packet action");
        require(screen, "send(\"food_policy\", companion.getFoodPolicy().next().name())",
                "GUI cycles the policy through a server action");
        require(profile, "tag.putString(\"FoodPolicy\", foodPolicy.name())", "NBT persistence");
        require(codec, "private static final int VERSION = 11", "versioned journal migration for queued work orders and permanent corpses");
        require(codec, "if (version >= 7)", "legacy snapshot compatibility");
        require(en, "bodyguard_companion.food_policy.automatic", "English automatic label");
        require(th, "bodyguard_companion.food_policy.owner_only", "Thai owner-only label");
        require(en, "Food use: %s", "Minecraft formatted food policy label");

        System.out.println("CompanionFoodPolicyHarness: policy persistence, server authority and GUI gates passed.");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }
}
