package com.konthaikoi.bodyguard.block;

import com.konthaikoi.bodyguard.registry.ModBlockEntities;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Physical interaction handle only; all recovered items remain in the journaled Companion profile. */
public final class CorpseBlockEntity extends BlockEntity {
    private UUID corpseId;
    private UUID companionId;
    private long deathGeneration = -1L;

    public CorpseBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.BODYGUARD_CORPSE.get(), pos, state);
    }

    public UUID getCorpseId() { return corpseId; }
    public UUID getCompanionId() { return companionId; }
    public long getDeathGeneration() { return deathGeneration; }

    public void setCorpseIdentity(UUID corpseId, UUID companionId, long generation) {
        this.corpseId = corpseId;
        this.companionId = companionId;
        this.deathGeneration = generation;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(),
                getBlockState(), 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (corpseId != null) tag.putUUID("CorpseId", corpseId);
        if (companionId != null) tag.putUUID("CompanionId", companionId);
        tag.putLong("DeathGeneration", deathGeneration);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        corpseId = tag.hasUUID("CorpseId") ? tag.getUUID("CorpseId") : null;
        companionId = tag.hasUUID("CompanionId") ? tag.getUUID("CompanionId") : null;
        deathGeneration = tag.getLong("DeathGeneration");
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public boolean matches(UUID expectedCorpseId, UUID expectedCompanionId, long generation) {
        return expectedCorpseId != null && expectedCorpseId.equals(corpseId)
                && expectedCompanionId != null && expectedCompanionId.equals(companionId)
                && deathGeneration == generation;
    }
}
