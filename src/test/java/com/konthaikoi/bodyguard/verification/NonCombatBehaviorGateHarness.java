package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Source-level regression guard across all production Java sources: autonomous
 * target/attack goals must not be registered before a separately reviewed policy.
 * This is not a runtime AI/behavior test.
 */
public final class NonCombatBehaviorGateHarness {
    private static final Path SOURCE_ROOT = Path.of("src", "main", "java");
    private static final Path ENTITY_SOURCE = SOURCE_ROOT.resolve(
            Path.of("com", "konthaikoi", "bodyguard", "entity", "BodyguardEntity.java"));

    private NonCombatBehaviorGateHarness() {}

    public static void main(String[] args) throws IOException {
        if (!Files.isDirectory(SOURCE_ROOT) || !Files.isRegularFile(ENTITY_SOURCE)) {
            throw new IOException("Cannot locate production Java source tree: " + SOURCE_ROOT);
        }

        List<Path> javaFiles;
        try (Stream<Path> paths = Files.walk(SOURCE_ROOT)) {
            javaFiles = paths.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .toList();
        }
        if (javaFiles.isEmpty()) {
            throw new IOException("No production Java source files found.");
        }

        for (Path path : javaFiles) {
            String source = Files.readString(path, StandardCharsets.UTF_8);
            requireAbsent(source, "import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;",
                    path, "MeleeAttackGoal import");
            requireAbsent(source, "new MeleeAttackGoal(",
                    path, "MeleeAttackGoal registration");
            requireAbsent(source, "import com.konthaikoi.bodyguard.entity.ai.OwnerDefenseTargetGoal;",
                    path, "OwnerDefenseTargetGoal import");
            requireAbsent(source, "new OwnerDefenseTargetGoal(",
                    path, "OwnerDefenseTargetGoal registration");
            requireAbsent(source, "targetSelector.addGoal(",
                    path, "target selector registration");
        }

        String entitySource = Files.readString(ENTITY_SOURCE, StandardCharsets.UTF_8);
        requirePresent(entitySource, "new OwnerFollowGoal(", "owner-follow goal");
        requirePresent(entitySource, "new CompanionWanderGoal(", "wander goal");
        System.out.println("NonCombatBehaviorGateHarness: scanned " + javaFiles.size()
                + " production Java files; no autonomous target/attack goal is registered.");
    }

    private static void requireAbsent(String source, String fragment, Path file, String label) {
        if (source.contains(fragment)) {
            throw new AssertionError(file + ": " + label
                    + " must remain disabled until a reviewed TargetPolicy exists.");
        }
    }

    private static void requirePresent(String source, String fragment, String label) {
        if (!source.contains(fragment)) {
            throw new AssertionError("Expected baseline behavior is missing: " + label);
        }
    }
}
