package com.konthaikoi.bodyguard.data;

import java.util.UUID;
import com.konthaikoi.bodyguard.persistence.LifecycleSnapshotCodec;
import net.minecraft.nbt.CompoundTag;

/** Persistent server-side identity, behavior and lifecycle metadata for one Companion. */
public final class CompanionProfile {
    private final UUID companionId;
    private UUID ownerId;
    private long entityGeneration;
    private UUID activeEntityId;
    private long reviveAtGameTime;
    private CompanionMode mode = CompanionMode.FOLLOW_OWNER;
    private UUID followTargetId;
    private CompanionLifecycleState lifecycleState = CompanionLifecycleState.PARKED;
    private String dimension = "minecraft:overworld";
    private double lastX;
    private double lastY;
    private double lastZ;

    public CompanionProfile(UUID companionId, UUID ownerId) {
        if (companionId == null || ownerId == null) throw new IllegalArgumentException("Companion and owner IDs are required");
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
    public void setMode(CompanionMode mode) { this.mode = mode == null ? CompanionMode.FOLLOW_OWNER : mode; }
    public UUID getFollowTargetId() { return followTargetId; }
    public void setFollowTargetId(UUID followTargetId) { this.followTargetId = followTargetId; }
    public CompanionLifecycleState getLifecycleState() { return lifecycleState; }
    public void setLifecycleState(CompanionLifecycleState state) {
        this.lifecycleState = state == null ? CompanionLifecycleState.ERROR : state;
    }
    public String getDimension() { return dimension; }
    public double getLastX() { return lastX; }
    public double getLastY() { return lastY; }
    public double getLastZ() { return lastZ; }

    public void setOwnerId(UUID ownerId) {
        if (ownerId == null) throw new IllegalArgumentException("ownerId");
        this.ownerId = ownerId;
    }

    public long beginNewEntityGeneration(UUID entityId) {
        return beginNewEntityGeneration(entityId, dimension, lastX, lastY, lastZ);
    }

    public long beginNewEntityGeneration(UUID entityId, String dimension,
                                         double x, double y, double z) {
        if (entityId == null || dimension == null || dimension.isBlank())
            throw new IllegalArgumentException("Entity identity and dimension are required");
        this.entityGeneration++;
        this.activeEntityId = entityId;
        this.reviveAtGameTime = -1L;
        this.lifecycleState = CompanionLifecycleState.CREATING;
        setLastLocation(dimension, x, y, z);
        return this.entityGeneration;
    }

    public void markActive() {
        if (activeEntityId == null) throw new IllegalStateException("Cannot activate a profile without an entity UUID");
        lifecycleState = CompanionLifecycleState.ACTIVE;
    }

    public void markParked() {
        activeEntityId = null;
        lifecycleState = CompanionLifecycleState.PARKED;
    }

    public void markError() {
        lifecycleState = CompanionLifecycleState.ERROR;
    }

    public void setLastLocation(String dimension, double x, double y, double z) {
        if (dimension != null && !dimension.isBlank()) this.dimension = dimension;
        if (Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)) {
            this.lastX = x;
            this.lastY = y;
            this.lastZ = z;
        }
    }

    public void markDead(long reviveAtGameTime) {
        this.activeEntityId = null;
        this.reviveAtGameTime = reviveAtGameTime;
        this.lifecycleState = CompanionLifecycleState.PARKED;
    }

    public CompanionProfile copy() {
        return load(save());
    }

    public LifecycleSnapshotCodec.Snapshot toSnapshot() {
        return new LifecycleSnapshotCodec.Snapshot(companionId, ownerId, activeEntityId,
                entityGeneration, lifecycleState, mode, followTargetId, dimension,
                lastX, lastY, lastZ);
    }

    public void applySnapshot(LifecycleSnapshotCodec.Snapshot snapshot, boolean restoreBehavior) {
        if (!companionId.equals(snapshot.companionId()))
            throw new IllegalArgumentException("Snapshot Companion ID does not match profile");
        CompanionMode existingMode = mode;
        UUID existingTarget = followTargetId;
        ownerId = snapshot.ownerId();
        entityGeneration = snapshot.generation();
        activeEntityId = snapshot.entityId();
        lifecycleState = snapshot.state();
        dimension = snapshot.dimension();
        lastX = snapshot.x();
        lastY = snapshot.y();
        lastZ = snapshot.z();
        if (restoreBehavior) {
            mode = snapshot.mode();
            followTargetId = snapshot.followTargetId();
        } else {
            mode = existingMode;
            followTargetId = existingTarget;
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("SchemaVersion", 2);
        tag.putUUID("CompanionId", companionId);
        tag.putUUID("OwnerId", ownerId);
        tag.putLong("EntityGeneration", entityGeneration);
        if (activeEntityId != null) tag.putUUID("ActiveEntityId", activeEntityId);
        tag.putLong("ReviveAtGameTime", reviveAtGameTime);
        tag.putString("Mode", mode.name());
        if (followTargetId != null) tag.putUUID("FollowTargetId", followTargetId);
        tag.putString("LifecycleState", lifecycleState.name());
        tag.putString("Dimension", dimension);
        tag.putDouble("LastX", lastX);
        tag.putDouble("LastY", lastY);
        tag.putDouble("LastZ", lastZ);
        return tag;
    }

    public static CompanionProfile load(CompoundTag tag) {
        UUID companionId = tag.getUUID("CompanionId");
        UUID ownerId = tag.hasUUID("OwnerId") ? tag.getUUID("OwnerId") : null;
        if (ownerId == null) {
            // Legacy entries without an owner are retained as quarantined data,
            // rather than assigning them to an unrelated player.
            throw new IllegalArgumentException("Legacy Companion profile is missing OwnerId");
        }
        CompanionProfile profile = new CompanionProfile(companionId, ownerId);
        profile.entityGeneration = Math.max(0L, tag.getLong("EntityGeneration"));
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
        profile.dimension = tag.contains("Dimension") ? tag.getString("Dimension") : "minecraft:overworld";
        profile.lastX = tag.getDouble("LastX");
        profile.lastY = tag.getDouble("LastY");
        profile.lastZ = tag.getDouble("LastZ");
        try {
            profile.lifecycleState = CompanionLifecycleState.valueOf(tag.getString("LifecycleState"));
        } catch (IllegalArgumentException ignored) {
            profile.lifecycleState = profile.activeEntityId == null
                    ? CompanionLifecycleState.PARKED : CompanionLifecycleState.ACTIVE;
        }
        return profile;
    }
}
