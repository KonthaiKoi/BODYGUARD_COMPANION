package com.konthaikoi.bodyguard.service;

import java.util.UUID;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionSavedData;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.registry.ModEntityTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** Server-side creation and identity binding. One persistent companion profile per owner. */
public final class CompanionLifecycleService {
    private CompanionLifecycleService() {}

    /**
     * Creates the owner's first companion. Returns null if an owner profile already exists,
     * entity creation fails, or the entity cannot be added to the world.
     */
    public static BodyguardEntity createForOwner(ServerPlayer owner) {
        ServerLevel level = owner.serverLevel();
        CompanionSavedData savedData = CompanionSavedData.get(level);

        for (CompanionProfile existing : savedData.getProfiles()) {
            if (owner.getUUID().equals(existing.getOwnerId())) {
                return null;
            }
        }

        BodyguardEntity companion = ModEntityTypes.BODYGUARD.get().create(level);
        if (companion == null) {
            return null;
        }

        UUID companionId = UUID.randomUUID();
        CompanionProfile profile = new CompanionProfile(companionId, owner.getUUID());
        long generation = profile.beginNewEntityGeneration(companion.getUUID());
        companion.setCompanionIdentity(companionId, owner.getUUID(), generation);
        companion.moveTo(owner.getX() + 1.0D, owner.getY(), owner.getZ(),
                owner.getYRot(), 0.0F);

        if (!level.addFreshEntity(companion)) {
            return null;
        }

        savedData.putProfile(profile);
        return companion;
    }

    public static CompanionMode getModeForOwner(ServerPlayer owner) {
        CompanionSavedData savedData = CompanionSavedData.get(owner.serverLevel());
        for (CompanionProfile profile : savedData.getProfiles()) {
            if (owner.getUUID().equals(profile.getOwnerId())) {
                return profile.getMode();
            }
        }
        return null;
    }

    /** Assigns an online player as the companion's follow target. */
    public static boolean setFollowTargetForOwner(ServerPlayer owner, ServerPlayer target) {
        CompanionSavedData savedData = CompanionSavedData.get(owner.serverLevel());
        for (CompanionProfile profile : savedData.getProfiles()) {
            if (!owner.getUUID().equals(profile.getOwnerId())) {
                continue;
            }

            profile.setFollowTargetId(target.getUUID());
            profile.setMode(CompanionMode.FOLLOW_PLAYER);
            savedData.putProfile(profile);

            UUID activeEntityId = profile.getActiveEntityId();
            if (activeEntityId != null) {
                for (ServerLevel level : owner.getServer().getAllLevels()) {
                    Entity entity = level.getEntity(activeEntityId);
                    if (entity instanceof BodyguardEntity companion) {
                        companion.setFollowTargetId(target.getUUID());
                        companion.setMode(CompanionMode.FOLLOW_PLAYER);
                        break;
                    }
                }
            }
            return true;
        }
        return false;
    }

    /** Changes the owner's companion mode and updates its loaded entity when available. */
    public static boolean setModeForOwner(ServerPlayer owner, CompanionMode mode) {
        CompanionSavedData savedData = CompanionSavedData.get(owner.serverLevel());
        for (CompanionProfile profile : savedData.getProfiles()) {
            if (!owner.getUUID().equals(profile.getOwnerId())) {
                continue;
            }

            profile.setMode(mode);
            savedData.putProfile(profile);
            UUID activeEntityId = profile.getActiveEntityId();
            if (activeEntityId != null) {
                for (ServerLevel level : owner.getServer().getAllLevels()) {
                    Entity entity = level.getEntity(activeEntityId);
                    if (entity instanceof BodyguardEntity companion) {
                        companion.setMode(mode);
                        break;
                    }
                }
            }
            return true;
        }
        return false;
    }
}
