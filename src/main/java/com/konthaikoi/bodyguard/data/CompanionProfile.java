package com.konthaikoi.bodyguard.data;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Persistent identity and lifecycle metadata for one companion. */
public final class CompanionProfile {
    private final UUID companionId;
    private UUID ownerId;
    private long entityGeneration;
    private UUID activeEntityId;
    private long reviveAtGameTime;
    private CompanionMode mode = CompanionMode.FOLLOW_OWNER;
    private UUID followTargetId;

    public CompanionProfile(UUID companionId, UUID ownerId) {
        this.companionId = companionId;
        this.ownerId = ownerId;
        this.entityGeneration = 0L;
        this.reviveAtGameTime = -1L;
    }

    public UUID getCompanionId() { return companionId; }
    public UUID getOwnerId() { return ownerId; }
    public long getEntityGeneration() { return entityGeneration; }
    public UUID getActiveEntityId() { return activeEntityId; }
    public long getReviveAtGameTime() { return reviveAtGameTime; }
    public CompanionMode getMode() { return mode; }
    public void setMode(CompanionMode mode) { this.mode = mode; }
    public UUID getFollowTargetId() { return followTargetId; }
    public void setFollowTargetId(UUID followTargetId) { this.followTargetId = followTargetId; }

    public void setOwnerId(UUID ownerId) { this.ownerId = ownerId; }

    public long beginNewEntityGeneration(UUID entityId) {
        this.entityGeneration++;
        this.activeEntityId = entityId;
        this.reviveAtGameTime = -1L;
        return this.entityGeneration;
    }

    public void markDead(long reviveAtGameTime) {
        this.activeEntityId = null;
        this.reviveAtGameTime = reviveAtGameTime;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("CompanionId", companionId);
        if (ownerId != null) tag.putUUID("OwnerId", ownerId);
        tag.putLong("EntityGeneration", entityGeneration);
        if (activeEntityId != null) tag.putUUID("ActiveEntityId", activeEntityId);
        tag.putLong("ReviveAtGameTime", reviveAtGameTime);
        tag.putString("Mode", mode.name());
        if (followTargetId != null) tag.putUUID("FollowTargetId", followTargetId);
        return tag;
    }

    public static CompanionProfile load(CompoundTag tag) {
        UUID companionId = tag.getUUID("CompanionId");
        UUID ownerId = tag.hasUUID("OwnerId") ? tag.getUUID("OwnerId") : null;
        CompanionProfile profile = new CompanionProfile(companionId, ownerId);
        profile.entityGeneration = tag.getLong("EntityGeneration");
        profile.activeEntityId = tag.hasUUID("ActiveEntityId")
                ? tag.getUUID("ActiveEntityId") : null;
        profile.reviveAtGameTime = tag.getLong("ReviveAtGameTime");
        try {
            profile.mode = CompanionMode.valueOf(tag.getString("Mode"));
        } catch (IllegalArgumentException ignored) {
            profile.mode = CompanionMode.FOLLOW_OWNER;
        }
        profile.followTargetId = tag.hasUUID("FollowTargetId")
                ? tag.getUUID("FollowTargetId") : null;
        return profile;
    }
}
