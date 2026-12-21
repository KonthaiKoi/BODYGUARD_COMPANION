package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class CombatTargetPolicyHarness {
    private CombatTargetPolicyHarness() {}
    public static void main(String[] args) throws IOException {
        String root = "src/main/java/com/konthaikoi/bodyguard/";
        String policy = read(root + "combat/CombatTargetPolicy.java");
        String targetGoal = read(root + "entity/ai/OwnerDefenseTargetGoal.java");
        String meleeGoal = read(root + "entity/ai/CompanionMeleeAttackGoal.java");
        String entity = read(root + "entity/BodyguardEntity.java");
        String events = read(root + "service/CompanionLifecycleEvents.java");
        String entityTags = read(root + "registry/BodyguardEntityTags.java");
        String hostileTag = read("src/main/resources/data/bodyguard_companion/tags/entity_types/hostile.json");
        String equipment = read(root + "service/CompanionEquipmentHandler.java");
        require(policy, "currentTarget == owner || currentTarget == companion", "pre-existing owner/Companion threat gate");
        require(policy, "candidate instanceof Enemy", "hostile mobs are proactively intercepted");
        require(policy, "candidate.getType().is(BodyguardEntityTags.HOSTILE)",
                "datapack-tagged modded hostiles are proactively intercepted");
        require(entityTags, '"hostile"', "stable modded hostile entity tag");
        require(hostileTag, '"minecraft:warden"', "vanilla hostile defaults in 1.20.1 tag");
        require(equipment, "getAttributeModifiers(EquipmentSlot.MAINHAND)",
                "modded main-hand equipment compatibility");
        require(equipment, "Attributes.ATTACK_DAMAGE", "modded combat item attribute compatibility");
        require(policy, "DEFENSIVE_ACQUISITION_RADIUS = 24.0D", "defensive acquisition range is explicit");
        require(policy, "hostile.distanceToSqr(owner)", "hostile acquisition considers owner proximity");
        require(policy, "hostile.isAlliedTo(companion)", "allied mobs rejected");
        require(policy, "companion.getMode() == CompanionMode.PASSIVE", "passive mode rejected");
        require(policy, "candidate instanceof Mob hostile", "players and non-mobs rejected");
        require(targetGoal, "CombatTargetPolicy.evaluateDefensiveTarget", "target acquisition uses shared policy");
        require(meleeGoal, "CombatTargetPolicy.evaluateDefensiveTarget", "melee retention uses shared policy");
        require(entity, "new CompanionMeleeAttackGoal(this, 1.2D, true)", "policy-gated melee goal registered");
        require(events, "CombatTargetPolicy.findDefenderFor(owner, hostile)", "redirect uses shared policy");
        require(policy, "hostile.hasLineOfSight(companion)", "redirect requires line of sight");
        require(policy, "hostile.distanceToSqr(companion) <= REDIRECT_RADIUS * REDIRECT_RADIUS", "redirect radius bounded");
        System.out.println("CombatTargetPolicyHarness: all source gates passed.");
    }
    private static String read(String path) throws IOException {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }
    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }
}
