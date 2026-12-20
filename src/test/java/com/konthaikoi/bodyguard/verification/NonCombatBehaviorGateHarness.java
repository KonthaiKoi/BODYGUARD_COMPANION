package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Source-level regression guard: the current Companion entity must not register
 * autonomous attack or target goals before a separately reviewed TargetPolicy exists.
 * This is not a runtime AI/behavior test.
 */
public final class NonCombatBehaviorGateHarness {
    private NonCombatBehaviorGateHarness() {}

    public static void main(String[] args) throws IOException {
        Path sourcePath = Path.of("src", "main", "java", "com", "konthaikoi",
                "bodyguard", "entity", "BodyguardEntity.java");
        if (!Files.isRegularFile(sourcePath)) {
            throw new IOException("Cannot locate BodyguardEntity source: " + sourcePath);
        }
        String source = Files.readString(sourcePath, StandardCharsets.UTF_8);
        requireAbsent(source, "import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;",
                "MeleeAttackGoal import");
        requireAbsent(source, "new MeleeAttackGoal(",
                "MeleeAttackGoal registration");
        requireAbsent(source, "import com.konthaikoi.bodyguard.entity.ai.OwnerDefenseTargetGoal;",
                "OwnerDefenseTargetGoal import");
        requireAbsent(source, "new OwnerDefenseTargetGoal(",
                "OwnerDefenseTargetGoal registration");
        requireAbsent(source, "targetSelector.addGoal(",
                "target selector registration");
        requirePresent(source, "new OwnerFollowGoal(",
                "owner-follow goal");
        requirePresent(source, "new CompanionWanderGoal(",
                "wander goal");
        System.out.println("NonCombatBehaviorGateHarness: no autonomous attack/target goal is registered.");
    }

    private static void requireAbsent(String source, String fragment, String label) {
        if (source.contains(fragment)) {
            throw new AssertionError(label + " must remain disabled until a reviewed TargetPolicy exists.");
        }
    }

    private static void requirePresent(String source, String fragment, String label) {
        if (!source.contains(fragment)) {
            throw new AssertionError("Expected baseline behavior is missing: " + label);
        }
    }
}
