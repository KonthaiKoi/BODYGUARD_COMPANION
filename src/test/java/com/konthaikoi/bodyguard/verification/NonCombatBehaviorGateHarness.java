package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Source-level regression guard for the reviewed owner-defense policy.
 * Combat is allowed only against hostile monsters already targeting the owner.
 */
public final class NonCombatBehaviorGateHarness {
    private static final Path SOURCE_ROOT = Path.of("src", "main", "java");
    private static final Path ENTITY_SOURCE = SOURCE_ROOT.resolve(
            Path.of("com", "konthaikoi", "bodyguard", "entity", "BodyguardEntity.java"));
    private static final Path DEFENSE_SOURCE = SOURCE_ROOT.resolve(
            Path.of("com", "konthaikoi", "bodyguard", "entity", "ai", "OwnerDefenseTargetGoal.java"));

    private NonCombatBehaviorGateHarness() {}

    public static void main(String[] args) throws IOException {
        if (!Files.isDirectory(SOURCE_ROOT) || !Files.isRegularFile(ENTITY_SOURCE)
                || !Files.isRegularFile(DEFENSE_SOURCE)) {
            throw new IOException("Cannot locate production Java source tree or owner-defense policy.");
        }

        List<Path> javaFiles;
        try (Stream<Path> paths = Files.walk(SOURCE_ROOT)) {
            javaFiles = paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .toList();
        }
        if (javaFiles.isEmpty()) throw new IOException("No production Java source files found.");

        String entity = Files.readString(ENTITY_SOURCE, StandardCharsets.UTF_8);
        requirePresent(entity, "import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;", "melee goal import");
        requirePresent(entity, "new MeleeAttackGoal(this, 1.15D, true)", "melee goal registration");
        requirePresent(entity, "import com.konthaikoi.bodyguard.entity.ai.OwnerDefenseTargetGoal;", "defense goal import");
        requirePresent(entity, "this.targetSelector.addGoal(1, new OwnerDefenseTargetGoal(this));",
                "owner-defense target registration");
        requirePresent(entity, "new OwnerFollowGoal(", "owner-follow goal");
        requirePresent(entity, "new CompanionWanderGoal(", "wander goal");

        String defense = Files.readString(DEFENSE_SOURCE, StandardCharsets.UTF_8);
        requirePresent(defense, "target -> isThreateningOwner(companion, target)",
                "owner-threat target predicate");
        requirePresent(defense, "monster.getTarget() == owner",
                "hostile must already target the owner");
        requirePresent(defense, "companion.getMode() != CompanionMode.PASSIVE",
                "passive mode combat gate");

        for (Path path : javaFiles) {
            if (path.equals(ENTITY_SOURCE)) continue;
            String source = Files.readString(path, StandardCharsets.UTF_8);
            if (source.contains("new MeleeAttackGoal(")
                    || source.contains("new OwnerDefenseTargetGoal(")
                    || source.contains("targetSelector.addGoal(")) {
                throw new AssertionError(path + ": combat/target goals may only be registered by BodyguardEntity.");
            }
        }

        System.out.println("OwnerDefensePolicyHarness: scanned " + javaFiles.size()
                + " production Java files; only hostile mobs targeting the owner can be selected.");
    }

    private static void requirePresent(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing owner-defense policy: " + label);
    }
}
