package com.konthaikoi.bodyguard.entity;

import java.util.UUID;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.entity.ai.CompanionWanderGoal;
import com.konthaikoi.bodyguard.entity.ai.OwnerDefenseTargetGoal;
import com.konthaikoi.bodyguard.entity.ai.OwnerFollowGoal;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.level.Level;

/** Server-owned companion entity. Persistent identity is separate from the entity UUID. */
public class BodyguardEntity extends PathfinderMob {
    private UUID companionId;
    private UUID ownerId;
    private long entityGeneration;
    private CompanionMode mode = CompanionMode.FOLLOW_OWNER;
    private UUID followTargetId;

    public BodyguardEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 1.15D, true));
        this.goalSelector.addGoal(3, new OwnerFollowGoal(this));
        this.goalSelector.addGoal(4, new CompanionWanderGoal(this));
        this.targetSelector.addGoal(1, new OwnerDefenseTargetGoal(this));
    }

    public void setCompanionIdentity(UUID companionId, UUID ownerId, long generation) {
        this.companionId = companionId;
        this.ownerId = ownerId;
        this.entityGeneration = generation;
        this.setPersistenceRequired();
    }

    public UUID getCompanionId() {
        return companionId;
    }

    public UUID getOwnerId() {
        return ownerId;
    }

    public long getEntityGeneration() {
        return entityGeneration;
    }

    public CompanionMode getMode() {
        return mode;
    }

    public UUID getFollowTargetId() {
        return followTargetId;
    }

    public void setFollowTargetId(UUID followTargetId) {
        this.followTargetId = followTargetId;
    }

    public void setMode(CompanionMode mode) {
        this.mode = mode == null ? CompanionMode.FOLLOW_OWNER : mode;
        this.getNavigation().stop();
        if (this.mode == CompanionMode.PASSIVE) {
            this.setTarget(null);
        }
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (companionId != null) tag.putUUID("CompanionId", companionId);
        if (ownerId != null) tag.putUUID("OwnerId", ownerId);
        tag.putLong("EntityGeneration", entityGeneration);
        tag.putString("CompanionMode", mode.name());
        if (followTargetId != null) tag.putUUID("FollowTargetId", followTargetId);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        companionId = tag.hasUUID("CompanionId") ? tag.getUUID("CompanionId") : null;
        ownerId = tag.hasUUID("OwnerId") ? tag.getUUID("OwnerId") : null;
        entityGeneration = tag.getLong("EntityGeneration");
        try {
            mode = CompanionMode.valueOf(tag.getString("CompanionMode"));
        } catch (IllegalArgumentException ignored) {
            mode = CompanionMode.FOLLOW_OWNER;
        }
        followTargetId = tag.hasUUID("FollowTargetId")
                ? tag.getUUID("FollowTargetId") : null;
    }
}
