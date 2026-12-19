package com.konthaikoi.bodyguard.entity;

import java.util.UUID;
import com.konthaikoi.bodyguard.entity.ai.OwnerFollowGoal;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.Level;

/** Server-owned companion entity. Persistent identity is separate from the entity UUID. */
public class BodyguardEntity extends PathfinderMob {
    private UUID companionId;
    private UUID ownerId;
    private long entityGeneration;

    public BodyguardEntity(EntityType<? extends PathfinderMob> entityType, Level level) {
        super(entityType, level);
        this.goalSelector.addGoal(3, new OwnerFollowGoal(this));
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

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (companionId != null) tag.putUUID("CompanionId", companionId);
        if (ownerId != null) tag.putUUID("OwnerId", ownerId);
        tag.putLong("EntityGeneration", entityGeneration);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        companionId = tag.hasUUID("CompanionId") ? tag.getUUID("CompanionId") : null;
        ownerId = tag.hasUUID("OwnerId") ? tag.getUUID("OwnerId") : null;
        entityGeneration = tag.getLong("EntityGeneration");
    }
}
