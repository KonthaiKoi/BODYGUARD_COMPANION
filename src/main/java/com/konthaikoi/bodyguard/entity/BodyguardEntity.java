package com.konthaikoi.bodyguard.entity;

import java.util.UUID;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.ai.CompanionWanderGoal;
import com.konthaikoi.bodyguard.entity.ai.OwnerFollowGoal;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.level.Level;

/**
 * Runtime projection of a persistent Companion record. Only the stable
 * Companion UUID and entity generation are serialized here.
 */
public class BodyguardEntity extends PathfinderMob {
    private UUID companionId;
    private UUID ownerId;
    private long entityGeneration;
    private CompanionMode mode = CompanionMode.FOLLOW_OWNER;
    private UUID followTargetId;

    public BodyguardEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(3, new OwnerFollowGoal(this));
        this.goalSelector.addGoal(4, new CompanionWanderGoal(this));
        // Autonomous target/attack goals are intentionally not registered.
    }

    public void setCompanionIdentity(UUID companionId, UUID ownerId, long generation) {
        this.companionId = companionId;
        this.ownerId = ownerId;
        this.entityGeneration = generation;
        this.setPersistenceRequired();
    }

    public UUID getCompanionId() { return companionId; }
    public UUID getOwnerId() { return ownerId; }
    public long getEntityGeneration() { return entityGeneration; }
    public CompanionMode getMode() { return mode; }
    public UUID getFollowTargetId() { return followTargetId; }

    public void setFollowTargetId(UUID followTargetId) {
        this.followTargetId = followTargetId;
    }

    public void setMode(CompanionMode mode) {
        this.mode = mode == null ? CompanionMode.FOLLOW_OWNER : mode;
        this.getNavigation().stop();
        if (this.mode == CompanionMode.PASSIVE) this.setTarget(null);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (companionId != null) tag.putUUID("CompanionId", companionId);
        tag.putLong("EntityGeneration", entityGeneration);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        companionId = tag.hasUUID("CompanionId") ? tag.getUUID("CompanionId") : null;
        entityGeneration = tag.getLong("EntityGeneration");
        // Mutable owner/behavior fields are restored from CompanionSavedData,
        // never trusted from an entity NBT projection.
        ownerId = null;
        mode = CompanionMode.FOLLOW_OWNER;
        followTargetId = null;
    }
}
