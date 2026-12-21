package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source-level regression guard for defensive combat and neutral-mob safety. */
public final class NonCombatBehaviorGateHarness {
    private static final Path SOURCE_ROOT = Path.of("src", "main", "java");
    private static final String ROOT = "com/konthaikoi/bodyguard/";
    private NonCombatBehaviorGateHarness() {}

    public static void main(String[] args) throws IOException {
        String entity = read(ROOT + "entity/BodyguardEntity.java");
        String target = read(ROOT + "entity/ai/OwnerDefenseTargetGoal.java");
        String melee = read(ROOT + "entity/ai/CompanionMeleeAttackGoal.java");
        String policy = read(ROOT + "combat/CombatTargetPolicy.java");
        String lifecycle = read(ROOT + "service/CompanionLifecycleEvents.java");

        require(entity, "new CompanionMeleeAttackGoal(this, 1.2D, true)", "policy-gated melee attack goal");
        require(entity, "this.targetSelector.addGoal(1, new OwnerDefenseTargetGoal(this))",
                "dedicated owner-defense target selector");
        require(entity, "new OwnerFollowGoal(", "owner-follow goal");
        require(entity, "new CompanionWorkGoal(", "work goal");
        require(target, "extends NearestAttackableTargetGoal<Mob>", "Mob target type includes compatible subclasses");
        require(target, "CombatTargetPolicy.evaluateDefensiveTarget", "target acquisition uses central policy");
        require(melee, "CombatTargetPolicy.evaluateDefensiveTarget", "melee continuation uses central policy");
        require(policy, "currentTarget == owner || currentTarget == companion",
                "already-hostile neutral mobs can be defended against");
        require(policy, "candidate instanceof Enemy", "hostile mobs are proactively intercepted");
        require(policy, "DEFENSIVE_ACQUISITION_RADIUS = 24.0D", "hostile acquisition is bounded");
        require(policy, "candidate instanceof Mob hostile", "only Mob targets are considered");
        require(policy, "hostile.isAlliedTo(companion)", "allied mobs are excluded");
        require(policy, "companion.getMode() == CompanionMode.PASSIVE", "PASSIVE mode combat shutdown");
        require(lifecycle, "LivingChangeTargetEvent", "Forge target-change hook");
        require(lifecycle, "event.getEntity() instanceof Mob hostile", "modded Mob subclasses can be redirected");
        require(lifecycle, "event.getNewTarget() instanceof ServerPlayer owner",
                "only proposed owner targets can be redirected");
        require(lifecycle, "CombatTargetPolicy.findDefenderFor(owner, hostile)",
                "redirect uses the shared policy");
        require(policy, "hostile.hasLineOfSight(companion)", "redirect requires line of sight");
        require(lifecycle, "event.setNewTarget(defender)", "approved defender becomes the mob target");
        forbid(policy, "Player.class", "player targeting");
        forbid(policy, "setTarget(", "rewriting unrelated creature targets");
        System.out.println("NonCombatBehaviorGateHarness: shared target policy protects owners while excluding passive, allied, unrelated and player targets.");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(SOURCE_ROOT.resolve(relative), StandardCharsets.UTF_8);
    }
    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing owner-defense rule: " + label);
    }
    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Forbidden combat behavior: " + label);
    }
}
