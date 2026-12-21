package com.konthaikoi.bodyguard.data;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Persistent, bounded progress for chunk exploration and destination travel. */
public final class CompanionExplorationSavedData extends SavedData {
    private static final String DATA_NAME = "bodyguard_companion_exploration";
    public static final int MAX_SCAN_CHUNKS = 10_000;
    private static final int MAX_PLANS = 128;
    private final Map<UUID, Plan> plans = new HashMap<>();

    public record Plan(UUID companionId, UUID ownerId, long generation, String dimension,
                       int originChunkX, int originChunkZ, int totalChunks,
                       int progressChunks, int skippedChunks, ChunkSpiral.Cursor cursor,
                       boolean active, boolean paused, boolean targetMode,
                       int targetBlockX, int targetBlockY, int targetBlockZ) {
        public Plan {
            if (companionId == null || ownerId == null || generation < 0
                    || dimension == null || dimension.isBlank() || dimension.length() > 256
                    || ResourceLocation.tryParse(dimension) == null
                    || totalChunks < 1 || totalChunks > MAX_SCAN_CHUNKS
                    || progressChunks < 0 || progressChunks > totalChunks
                    || skippedChunks < 0 || skippedChunks > progressChunks
                    || cursor == null || (paused && !active)
                    || (active && progressChunks >= totalChunks)) {
                throw new IllegalArgumentException("Invalid Companion exploration plan");
            }
        }

        public int targetChunkX() {
            return targetMode ? targetBlockX >> 4 : originChunkX + cursor.x();
        }

        public int targetChunkZ() {
            return targetMode ? targetBlockZ >> 4 : originChunkZ + cursor.z();
        }

        public BlockPos targetPosition() {
            return new BlockPos(targetBlockX, targetBlockY, targetBlockZ);
        }

        public Plan withPaused(boolean value) {
            return new Plan(companionId, ownerId, generation, dimension, originChunkX, originChunkZ,
                    totalChunks, progressChunks, skippedChunks, cursor, active, active && value,
                    targetMode, targetBlockX, targetBlockY, targetBlockZ);
        }

        public Plan stopped() {
            return new Plan(companionId, ownerId, generation, dimension, originChunkX, originChunkZ,
                    totalChunks, progressChunks, skippedChunks, cursor, false, false,
                    targetMode, targetBlockX, targetBlockY, targetBlockZ);
        }

        public Plan advance(boolean skipped) {
            if (!active || paused || targetMode || progressChunks >= totalChunks) return this;
            int nextProgress = progressChunks + 1;
            ChunkSpiral.Cursor nextCursor = nextProgress < totalChunks
                    ? ChunkSpiral.next(cursor) : cursor;
            return new Plan(companionId, ownerId, generation, dimension, originChunkX, originChunkZ,
                    totalChunks, nextProgress, skippedChunks + (skipped ? 1 : 0),
                    nextCursor, nextProgress < totalChunks, false,
                    false, targetBlockX, targetBlockY, targetBlockZ);
        }

        public Plan completeTarget() {
            if (!active || paused || !targetMode) return this;
            return new Plan(companionId, ownerId, generation, dimension, originChunkX, originChunkZ,
                    totalChunks, totalChunks, 0, cursor, false, false,
                    true, targetBlockX, targetBlockY, targetBlockZ);
        }
    }

    public static CompanionExplorationSavedData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(CompanionExplorationSavedData::load,
                        CompanionExplorationSavedData::new, DATA_NAME);
    }

    public Plan getPlan(UUID companionId) {
        return companionId == null ? null : plans.get(companionId);
    }

    private boolean makeRoom(UUID companionId) {
        if (!plans.containsKey(companionId) && plans.size() >= MAX_PLANS) {
            plans.values().removeIf(plan -> !plan.active());
        }
        return plans.size() < MAX_PLANS || plans.containsKey(companionId);
    }

    public boolean beginPlan(UUID companionId, UUID ownerId, long generation, String dimension,
                             int originChunkX, int originChunkZ, int totalChunks) {
        if (companionId == null || ownerId == null || generation < 0
                || totalChunks < 1 || totalChunks > MAX_SCAN_CHUNKS || !makeRoom(companionId)) return false;
        try {
            Plan plan = new Plan(companionId, ownerId, generation, dimension,
                    originChunkX, originChunkZ, totalChunks, 0, 0,
                    ChunkSpiral.origin(), true, false, false, 0, 0, 0);
            plans.put(companionId, plan);
            setDirty();
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /** Creates a persistent one-destination route; the AI walks through adjacent chunks. */
    public boolean beginTargetPlan(UUID companionId, UUID ownerId, long generation, String dimension,
                                   int originChunkX, int originChunkZ, int totalChunks,
                                   int targetBlockX, int targetBlockY, int targetBlockZ) {
        if (companionId == null || ownerId == null || generation < 0
                || totalChunks < 1 || totalChunks > MAX_SCAN_CHUNKS || !makeRoom(companionId)) return false;
        try {
            Plan plan = new Plan(companionId, ownerId, generation, dimension,
                    originChunkX, originChunkZ, totalChunks, 0, 0,
                    ChunkSpiral.origin(), true, false, true,
                    targetBlockX, targetBlockY, targetBlockZ);
            plans.put(companionId, plan);
            setDirty();
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    public boolean setPaused(UUID companionId, boolean paused) {
        Plan plan = getPlan(companionId);
        if (plan == null || !plan.active() || plan.paused() == paused) return false;
        plans.put(companionId, plan.withPaused(paused));
        setDirty();
        return true;
    }

    public boolean stopPlan(UUID companionId) {
        Plan plan = getPlan(companionId);
        if (plan == null || (!plan.active() && !plan.paused())) return false;
        plans.put(companionId, plan.stopped());
        setDirty();
        return true;
    }

    public boolean completeTarget(UUID companionId) {
        Plan plan = getPlan(companionId);
        if (plan == null || !plan.active() || plan.paused() || !plan.targetMode()) return false;
        plans.put(companionId, plan.completeTarget());
        setDirty();
        return true;
    }

    public Plan advancePlan(UUID companionId, boolean skipped) {
        Plan plan = getPlan(companionId);
        if (plan == null || !plan.active() || plan.paused() || plan.targetMode()) return null;
        Plan updated = plan.advance(skipped);
        plans.put(companionId, updated);
        setDirty();
        return updated;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Plan plan : plans.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("CompanionId", plan.companionId());
            entry.putUUID("OwnerId", plan.ownerId());
            entry.putLong("Generation", plan.generation());
            entry.putString("Dimension", plan.dimension());
            entry.putInt("OriginChunkX", plan.originChunkX());
            entry.putInt("OriginChunkZ", plan.originChunkZ());
            entry.putInt("TotalChunks", plan.totalChunks());
            entry.putInt("ProgressChunks", plan.progressChunks());
            entry.putInt("SkippedChunks", plan.skippedChunks());
            entry.putInt("CursorX", plan.cursor().x());
            entry.putInt("CursorZ", plan.cursor().z());
            entry.putInt("Direction", plan.cursor().direction());
            entry.putInt("LegLength", plan.cursor().legLength());
            entry.putInt("StepsInLeg", plan.cursor().stepsInLeg());
            entry.putInt("TurnsAtLength", plan.cursor().turnsAtLength());
            entry.putBoolean("Active", plan.active());
            entry.putBoolean("Paused", plan.paused());
            entry.putBoolean("TargetMode", plan.targetMode());
            entry.putInt("TargetBlockX", plan.targetBlockX());
            entry.putInt("TargetBlockY", plan.targetBlockY());
            entry.putInt("TargetBlockZ", plan.targetBlockZ());
            list.add(entry);
        }
        tag.put("Plans", list);
        return tag;
    }

    public static CompanionExplorationSavedData load(CompoundTag tag) {
        CompanionExplorationSavedData data = new CompanionExplorationSavedData();
        ListTag list = tag.getList("Plans", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && data.plans.size() < MAX_PLANS; i++) {
            CompoundTag entry = list.getCompound(i);
            if (!entry.hasUUID("CompanionId") || !entry.hasUUID("OwnerId")) continue;
            try {
                ChunkSpiral.Cursor cursor = new ChunkSpiral.Cursor(
                        entry.getInt("CursorX"), entry.getInt("CursorZ"),
                        entry.getInt("Direction"), entry.getInt("LegLength"),
                        entry.getInt("StepsInLeg"), entry.getInt("TurnsAtLength"));
                Plan plan = new Plan(entry.getUUID("CompanionId"), entry.getUUID("OwnerId"),
                        Math.max(0L, entry.getLong("Generation")), entry.getString("Dimension"),
                        entry.getInt("OriginChunkX"), entry.getInt("OriginChunkZ"),
                        entry.getInt("TotalChunks"), entry.getInt("ProgressChunks"),
                        entry.getInt("SkippedChunks"), cursor,
                        entry.getBoolean("Active"), entry.getBoolean("Paused"),
                        entry.getBoolean("TargetMode"), entry.getInt("TargetBlockX"),
                        entry.getInt("TargetBlockY"), entry.getInt("TargetBlockZ"));
                data.plans.putIfAbsent(plan.companionId(), plan);
            } catch (IllegalArgumentException ignored) {
                // One damaged exploration plan must not prevent other records from loading.
            }
        }
        return data;
    }
}