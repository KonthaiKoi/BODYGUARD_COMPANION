package com.konthaikoi.bodyguard.combat;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.registry.BodyguardEntityTags;
import java.util.Comparator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;

/** Single server-side policy for defensive target acquisition, retention and owner-target redirection. */
public final class CombatTargetPolicy {
    public enum Decision { ALLOW, DENY_MISSING_COMPANION, DENY_PASSIVE_MODE, DENY_UNSUPPORTED_TARGET, DENY_ALLY, DENY_NOT_THREATENING }
    private static final double REDIRECT_RADIUS = 12.0D;
    private static final double DEFENSIVE_ACQUISITION_RADIUS = 24.0D;
    private CombatTargetPolicy() {}

    /** Goal policy: only attack a Mob that has already selected the owner or Companion. */
    public static Decision evaluateDefensiveTarget(BodyguardEntity companion, LivingEntity candidate) {
        if (companion == null || !companion.isAlive() || companion.getOwnerId() == null) return Decision.DENY_MISSING_COMPANION;
        if (companion.getMode() == CompanionMode.PASSIVE) return Decision.DENY_PASSIVE_MODE;
        if (!(companion.level() instanceof ServerLevel level) || candidate == null || !candidate.isAlive()
                || candidate.level() != level || !(candidate instanceof Mob hostile)) return Decision.DENY_UNSUPPORTED_TARGET;
        if (hostile.isAlliedTo(companion)) return Decision.DENY_ALLY;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(companion.getOwnerId());
        if (owner == null || !owner.isAlive() || owner.serverLevel() != level) return Decision.DENY_NOT_THREATENING;
        LivingEntity currentTarget = hostile.getTarget();
        // Standard hostile mobs (including modded mobs implementing Enemy) are
        // proactively intercepted near the owner/guard. Neutral mobs remain
        // protected unless they have already chosen the owner or guard as target.
        boolean alreadyThreatening = currentTarget == owner || currentTarget == companion;
        // Mods may implement Enemy directly, or server owners can extend the
        // bodyguard_companion:hostile entity-type tag through a datapack.
        boolean classifiedHostile = candidate instanceof Enemy
                || candidate.getType().is(BodyguardEntityTags.HOSTILE);
        boolean nearbyHostile = classifiedHostile
                && (hostile.distanceToSqr(owner) <= DEFENSIVE_ACQUISITION_RADIUS * DEFENSIVE_ACQUISITION_RADIUS
                    || hostile.distanceToSqr(companion) <= DEFENSIVE_ACQUISITION_RADIUS * DEFENSIVE_ACQUISITION_RADIUS);
        return alreadyThreatening || nearbyHostile ? Decision.ALLOW : Decision.DENY_NOT_THREATENING;
    }

    /** Event policy: the proposed target is supplied by LivingChangeTargetEvent before Mob#getTarget may update. */
    private static boolean canRedirectThreat(BodyguardEntity companion, ServerPlayer owner, Mob hostile) {
        return companion != null && owner != null && hostile != null && companion.isAlive()
                && owner.isAlive() && hostile.isAlive() && companion.getMode() != CompanionMode.PASSIVE
                && owner.getUUID().equals(companion.getOwnerId()) && companion.level() == owner.serverLevel()
                && hostile.level() == owner.serverLevel() && !hostile.isAlliedTo(companion)
                && hostile.distanceToSqr(companion) <= REDIRECT_RADIUS * REDIRECT_RADIUS
                && hostile.hasLineOfSight(companion);
    }

    /** Returns the closest owned Companion eligible to intercept an existing owner threat. */
    public static BodyguardEntity findDefenderFor(ServerPlayer owner, Mob hostile) {
        if (owner == null || hostile == null || !owner.isAlive() || !hostile.isAlive()
                || owner.serverLevel() != hostile.level()) return null;
        return owner.serverLevel().getEntitiesOfClass(BodyguardEntity.class, owner.getBoundingBox().inflate(REDIRECT_RADIUS),
                candidate -> canRedirectThreat(candidate, owner, hostile))
                .stream().min(Comparator.comparingDouble(hostile::distanceToSqr)).orElse(null);
    }
}
