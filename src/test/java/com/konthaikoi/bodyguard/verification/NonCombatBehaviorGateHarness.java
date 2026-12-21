package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source-level regression guard for restricted owner-defense combat. */
public final class NonCombatBehaviorGateHarness {
    private static final Path SOURCE_ROOT = Path.of("src", "main", "java");
    private static final Path ENTITY_SOURCE = SOURCE_ROOT.resolve(
            Path.of("com", "konthaikoi", "bodyguard", "entity", "BodyguardEntity.java"));
    private static final Path TARGET_SOURCE = SOURCE_ROOT.resolve(
            Path.of("com", "konthaikoi", "bodyguard", "entity", "ai", "OwnerDefenseTargetGoal.java"));
    private NonCombatBehaviorGateHarness() {}

    public static void main(String[] args) throws IOException {
        if (!Files.isRegularFile(ENTITY_SOURCE) || !Files.isRegularFile(TARGET_SOURCE)) {
            throw new IOException("Cannot locate Companion entity or owner-defense target goal source.");
        }
        String entity = Files.readString(ENTITY_SOURCE, StandardCharsets.UTF_8);
        String target = Files.readString(TARGET_SOURCE, StandardCharsets.UTF_8);
        require(entity, "new MeleeAttackGoal(this, 1.2D, true)", "melee attack goal");
        require(entity, "this.targetSelector.addGoal(1, new OwnerDefenseTargetGoal(this))",
                "dedicated owner-defense target selector");
        require(entity, "new OwnerFollowGoal(", "owner-follow goal");
        require(entity, "new CompanionWorkGoal(", "work goal");
        require(target, "extends NearestAttackableTargetGoal<Mob>", "Mob target type includes compatible modded subclasses");
        require(target, "currentTarget == owner || currentTarget == companion",
                "existing attack on owner or Companion");
        require(target, "companion.getMode() != CompanionMode.PASSIVE",
                "PASSIVE mode combat shutdown");
        require(target, "target instanceof Mob mob", "only AI-controlled mob entities can be selected");
        String lifecycle = Files.readString(SOURCE_ROOT.resolve(Path.of(
                "com", "konthaikoi", "bodyguard", "service", "CompanionLifecycleEvents.java")),
                StandardCharsets.UTF_8);
        require(lifecycle, "LivingChangeTargetEvent", "Forge target-change hook");
        require(lifecycle, "event.getEntity() instanceof Mob hostile",
                "target redirection supports modded Mob subclasses");
        require(lifecycle, "event.getNewTarget() instanceof ServerPlayer owner",
                "only an already selected player target can be redirected");
        require(lifecycle, "candidate.getMode() != CompanionMode.PASSIVE",
                "PASSIVE companions never draw hostile attention");
        require(lifecycle, "hostile.hasLineOfSight(candidate)",
                "mobs only redirect to visible nearby companions");
        require(lifecycle, "event.setNewTarget(guard)", "hostile mob target is reassigned to the guard");
        require(target, "owner.level() != level", "same-dimension owner validation");
        forbid(target, "Player.class", "player targeting");
        forbid(target, "setTarget(", "rewriting unrelated creature targets");
        System.out.println("OwnerDefenseCombatGateHarness: mobs already targeting owner/Companion are supported; idle creatures, unrelated fights, PvP and PASSIVE mode are excluded.");
    }
    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing owner-defense rule: " + label);
    }
    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Forbidden combat behavior: " + label);
    }
}
