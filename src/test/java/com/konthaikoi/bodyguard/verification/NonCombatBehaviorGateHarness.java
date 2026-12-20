package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Source-level regression guard that prevents autonomous attack/target AI
 * registration. Companion threat awareness is alert-only and non-combat.
 */
public final class NonCombatBehaviorGateHarness {
    private static final Path SOURCE_ROOT = Path.of("src", "main", "java");
    private static final Path ENTITY_SOURCE = SOURCE_ROOT.resolve(
            Path.of("com", "konthaikoi", "bodyguard", "entity", "BodyguardEntity.java"));
    private NonCombatBehaviorGateHarness() {}

    public static void main(String[] args) throws IOException {
        if (!Files.isDirectory(SOURCE_ROOT) || !Files.isRegularFile(ENTITY_SOURCE)) {
            throw new IOException("Cannot locate production Java source tree or Companion entity source.");
        }

        List<Path> javaFiles;
        try (Stream<Path> paths = Files.walk(SOURCE_ROOT)) {
            javaFiles = paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .toList();
        }
        if (javaFiles.isEmpty()) throw new IOException("No production Java source files found.");

        String entity = Files.readString(ENTITY_SOURCE, StandardCharsets.UTF_8);
        requireAbsent(entity, "MeleeAttackGoal", "melee attack goal");
        requireAbsent(entity, "targetSelector.addGoal(", "autonomous target-selector registration");
        requirePresent(entity, "new OwnerFollowGoal(", "owner-follow goal");
        requirePresent(entity, "new CompanionWanderGoal(", "wander goal");
        requirePresent(entity, "bodyguard_companion.alert.threat_nearby", "non-combat threat alert");
        requirePresent(entity, "setLookAt(nearest", "look toward detected threat without targeting it");

        for (Path path : javaFiles) {
            if (path.equals(ENTITY_SOURCE)) continue;
            String source = Files.readString(path, StandardCharsets.UTF_8);
            if (source.contains("new MeleeAttackGoal(")
                    || source.contains("new OwnerDefenseTargetGoal(")
                    || source.contains("targetSelector.addGoal(")
                    || source.contains(".setTarget(")) {
                throw new AssertionError(path + ": autonomous attack/target redirection is disabled in this build.");
            }
        }

        System.out.println("NonCombatBehaviorGateHarness: scanned " + javaFiles.size()
                + " production Java files; threat awareness remains alert-only.");
    }

    private static void requirePresent(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing non-combat behavior: " + label);
    }

    private static void requireAbsent(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Forbidden autonomous combat behavior: " + label);
    }
}
