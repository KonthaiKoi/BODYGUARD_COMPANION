package com.konthaikoi.bodyguard.service;

import com.mojang.logging.LogUtils;
import com.konthaikoi.bodyguard.data.CompanionLifecycleState;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionFoodPolicy;
import com.konthaikoi.bodyguard.data.CompanionRole;
import com.konthaikoi.bodyguard.data.CompanionSavedData;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.block.CorpseBlockEntity;
import com.konthaikoi.bodyguard.registry.ModBlocks;
import com.konthaikoi.bodyguard.menu.CorpseMenu;
import com.konthaikoi.bodyguard.persistence.CompanionJournal;
import com.konthaikoi.bodyguard.persistence.CompanionSnapshotStore;
import com.konthaikoi.bodyguard.persistence.CompanionStateSnapshotCodec;
import com.konthaikoi.bodyguard.persistence.LifecycleSnapshotCodec;
import com.konthaikoi.bodyguard.registry.ModEntityTypes;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraftforge.network.NetworkHooks;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

/**
 * Server-thread coordinator for initial creation, respawn, dimension-follow
 * recreation, logout parking and journal recovery.
 */
public final class CompanionLifecycleService {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<MinecraftServer, CompanionJournal> JOURNALS = new HashMap<>();
    private static final Map<MinecraftServer, CompanionSnapshotStore> SNAPSHOTS = new HashMap<>();
    private static final String CORPSE_RECEIPTS_KEY = "BodyguardCompanionCorpseReceipts";
    

    private CompanionLifecycleService() {}

    public static void onServerStarted(MinecraftServer server) {
        try {
            var worldRoot = server.getWorldPath(LevelResource.ROOT);
            CompanionJournal journal = CompanionJournal.open(worldRoot);
            CompanionSnapshotStore snapshots = CompanionSnapshotStore.open(worldRoot);
            JOURNALS.put(server, journal);
            SNAPSHOTS.put(server, snapshots);
            CompanionSavedData savedData = CompanionSavedData.get(server.overworld());
            long coveredSequence = restoreLatestSnapshot(savedData, snapshots, journal);
            replayJournal(server, journal, coveredSequence);
            reconcileLoadedEntities(server);
            LOGGER.info("Bodyguard Companion persistence journal opened and reconciled.");
        } catch (IOException failure) {
            JOURNALS.remove(server);
            SNAPSHOTS.remove(server);
            LOGGER.error("Bodyguard Companion persistence could not be opened; Companion mutations are disabled.", failure);
        }
    }

    public static void onServerStopping(MinecraftServer server) {
        // Persist each loaded Companion's latest confirmed location while the
        // lifecycle journal is still writable, then close persistence resources.
        persistLoadedCompanionLocations(server);
        SNAPSHOTS.remove(server);
        CompanionJournal journal = JOURNALS.remove(server);
        if (journal != null) journal.close();
    }

    /** Called automatically after a player joins. Also used by /bodyguard summon. */
    public static BodyguardEntity ensureActiveForOwner(ServerPlayer owner) {
        MinecraftServer server = owner.getServer();
        if (server == null) return null;
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return null;

        CompanionSavedData savedData = CompanionSavedData.get(owner.serverLevel());
        CompanionProfile profile = findProfileByOwner(savedData, owner.getUUID());
        if (profile != null && profile.getLifecycleState() == CompanionLifecycleState.ERROR) {
            owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.error.recovery_required"));
            return null;
        }
        // Death is final for this Companion generation. Login must never silently
        // recreate it; only a crafted Hiring Contract can authorize a new generation.
        if (profile != null && profile.getLifecycleState() == CompanionLifecycleState.DEAD) {
            owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.death.awaiting_rehire"));
            return null;
        }

        BodyguardEntity active = profile == null ? null : findLoadedEntity(server, profile.getActiveEntityId());
        if (profile != null && profile.getLifecycleState() == CompanionLifecycleState.ACTIVE) {
            if (active == null) {
                // Resolve the original entity in its recorded dimension even if
                // the owner has changed dimensions. A verified live projection can
                // then be migrated; an unlocated projection is never replaced blindly.
                active = findActiveEntityForRecall(server, profile);
            }
            if (active == null && isRecordedActiveEntityMissing(server, profile)) {
                LOGGER.warn("Active Companion {} for owner {} is absent from its recorded chunk; restoring its saved profile.",
                        profile.getCompanionId(), profile.getOwnerId());
                return createOrRestore(owner, savedData, profile, null);
            }
            if (active == null || !active.isAlive()
                    || active.getEntityGeneration() != profile.getEntityGeneration()
                    || !profile.getCompanionId().equals(active.getCompanionId())
                    || !profile.getOwnerId().equals(active.getOwnerId())) {
                owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                        "bodyguard_companion.error.entity_missing"));
                LOGGER.warn("Active Companion {} for owner {} could not be located; no replacement was spawned.",
                        profile.getCompanionId(), profile.getOwnerId());
                return null;
            }
            if (active.level() == owner.serverLevel()) {
                bindRuntimeState(active, profile);
                return active;
            }
            // A loaded, verified existing entity in another dimension can be
            // migrated while preserving its stored inventory and identity.
            return createOrRestore(owner, savedData, profile, active);
        }

        return createOrRestore(owner, savedData, profile, active);
    }

    /** Backwards-compatible command entry point. */
    public static BodyguardEntity createForOwner(ServerPlayer owner) {
        return ensureActiveForOwner(owner);
    }

    private static BodyguardEntity createOrRestore(ServerPlayer owner, CompanionSavedData savedData,
                                                    CompanionProfile previous, BodyguardEntity oldProjection) {
        CompanionJournal journal = JOURNALS.get(owner.getServer());
        if (journal == null || journal.isReadOnly()) return null;
        ServerLevel level = owner.serverLevel();
        BodyguardEntity companion = ModEntityTypes.BODYGUARD.get().create(level);
        if (companion == null) return null;

        // Spawn immediately at the owner's current position. Do not scan terrain,
        // inspect nearby blocks, or wait for a "safe" patch of ground.
        double spawnX = owner.getX();
        double spawnY = owner.getY();
        double spawnZ = owner.getZ();

        CompanionProfile candidate = previous == null
                ? new CompanionProfile(UUID.randomUUID(), owner.getUUID()) : previous.copy();
        if (oldProjection != null) candidate.setLoadout(oldProjection.saveLoadout());
        candidate.beginNewEntityGeneration(companion.getUUID(),
                level.dimension().location().toString(), spawnX, spawnY, spawnZ);
        candidate.setLifecycleState(CompanionLifecycleState.CREATING);
        UUID operationId = UUID.randomUUID();

        try {
            append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
        } catch (IOException failure) {
            companion.discard();
            LOGGER.error("Could not persist Companion creation intent; entity insertion was blocked.", failure);
            return null;
        }

        savedData.putProfile(candidate);
        companion.setCompanionIdentity(candidate.getCompanionId(), candidate.getOwnerId(),
                candidate.getEntityGeneration());
        companion.setMode(candidate.getMode());
        companion.setFollowTargetId(candidate.getFollowTargetId());
        companion.loadLoadout(candidate.getLoadout());
        companion.moveTo(spawnX, spawnY, spawnZ, owner.getYRot(), 0.0F);

        if (!level.addFreshEntity(companion)) {
            try {
                byte[] rollback = previous == null ? new byte[0]
                        : LifecycleSnapshotCodec.encode(previous.toSnapshot());
                journal.append(CompanionJournal.RecordType.ABORT, operationId,
                        candidate.getCompanionId(), candidate.getEntityGeneration(), rollback);
            } catch (IOException failure) {
                LOGGER.error("Could not record aborted Companion creation.", failure);
            }
            if (previous == null) savedData.removeProfile(candidate.getCompanionId());
            else savedData.putProfile(previous);
            return null;
        }

        candidate.markActive();
        try {
            append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
        } catch (IOException failure) {
            candidate.markError();
            savedData.putProfile(candidate);
            companion.discard();
            LOGGER.error("Companion was inserted but its commit could not be forced; it was retired.", failure);
            return null;
        }
        savedData.putProfile(candidate);
        bindRuntimeState(companion, candidate);
        if (oldProjection != null && oldProjection != companion) oldProjection.discard();
        writeSnapshotIfSafe(owner.getServer(), journal, savedData);
        return companion;
    }

    /**
     * Stops FOLLOW_PLAYER assignments when their target logs out or changes dimension.
     * The fallback is journaled before it is exposed to the runtime entity.
     */
    public static void onFollowTargetUnavailable(ServerPlayer unavailable) {
        if (unavailable == null || unavailable.getServer() == null) return;
        MinecraftServer server = unavailable.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return;

        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        List<CompanionProfile> profiles = new ArrayList<>(data.getProfiles());
        for (CompanionProfile previous : profiles) {
            if (previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                    || previous.getMode() != CompanionMode.FOLLOW_PLAYER
                    || !unavailable.getUUID().equals(previous.getFollowTargetId())) continue;

            CompanionProfile candidate = previous.copy();
            candidate.setMode(CompanionMode.STAY_GUARD);
            candidate.setFollowTargetId(null);
            UUID operationId = UUID.randomUUID();
            boolean prepared = false;
            try {
                append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
                prepared = true;
                data.putProfile(candidate);

                BodyguardEntity entity = findLoadedEntity(server, candidate.getActiveEntityId());
                if (entity != null && entity.getEntityGeneration() == candidate.getEntityGeneration()
                        && candidate.getCompanionId().equals(entity.getCompanionId())) {
                    bindRuntimeState(entity, candidate);
                }

                append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
                data.putProfile(candidate);
                writeSnapshotIfSafe(server, journal, data);

                ServerPlayer owner = server.getPlayerList().getPlayer(candidate.getOwnerId());
                if (owner != null) {
                    owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                            "bodyguard_companion.follow.target_unavailable"));
                }
            } catch (IOException failure) {
                if (prepared) {
                    candidate.markError();
                    data.putProfile(candidate);
                    BodyguardEntity entity = findLoadedEntity(server, candidate.getActiveEntityId());
                    if (entity != null) {
                        entity.setMode(CompanionMode.STAY_GUARD);
                        entity.setFollowTargetId(null);
                    }
                }
                LOGGER.error("Could not safely fall back a Companion whose follow target became unavailable.", failure);
            }
        }
    }

    public static void parkForOwner(ServerPlayer owner) {
        MinecraftServer server = owner.getServer();
        if (server == null) return;
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return;

        CompanionSavedData savedData = CompanionSavedData.get(owner.serverLevel());
        CompanionProfile previous = findProfileByOwner(savedData, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return;

        CompanionProfile candidate = previous.copy();
        BodyguardEntity projection = findLoadedEntity(server, previous.getActiveEntityId());
        if (projection != null) {
            candidate.setLastLocation(projection.level().dimension().location().toString(),
                    projection.getX(), projection.getY(), projection.getZ());
            candidate.setLoadout(projection.saveLoadout());
        }
        candidate.setLifecycleState(CompanionLifecycleState.PARKING);
        UUID operationId = UUID.randomUUID();
        try {
            append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
        } catch (IOException failure) {
            LOGGER.error("Could not persist Companion parking intent; projection was left in place.", failure);
            return;
        }

        savedData.putProfile(candidate);
        if (projection != null) projection.discard();
        candidate.markParked();
        try {
            append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
            savedData.putProfile(candidate);
            writeSnapshotIfSafe(server, journal, savedData);
        } catch (IOException failure) {
            candidate.markError();
            savedData.putProfile(candidate);
            LOGGER.error("Companion parking outcome is ambiguous; automatic restoration was blocked.", failure);
        }
    }

    /**
     * Retires a killed Companion permanently. The owner must explicitly hire a
     * replacement; login and dimension changes cannot revive a DEAD profile.
     */
    public static boolean recordCompanionDeath(BodyguardEntity entity, ServerLevel level) {
        if (level.isClientSide || entity.getCompanionId() == null || level.getServer() == null) return false;
        MinecraftServer server = level.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;

        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = data.getProfile(entity.getCompanionId());
        if (previous == null
                || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || !entity.getUUID().equals(previous.getActiveEntityId())
                || previous.getEntityGeneration() != entity.getEntityGeneration()) return false;

        CompanionProfile candidate = previous.copy();
        BlockPos deathPos = entity.blockPosition();
        String deathDimension = level.dimension().location().toString();
        candidate.setLastLocation(deathDimension, entity.getX(), entity.getY(), entity.getZ());

        UUID corpseId = candidate.getCorpseId();
        CompoundTag corpseRecord = new CompoundTag();
        corpseRecord.putUUID("CorpseId", corpseId);
        corpseRecord.putUUID("CompanionId", candidate.getCompanionId());
        corpseRecord.putUUID("OwnerId", candidate.getOwnerId());
        corpseRecord.putLong("DeathGeneration", candidate.getEntityGeneration());
        corpseRecord.putString("Dimension", deathDimension);
        corpseRecord.putIntArray("DeathPosition", new int[] {
                deathPos.getX(), deathPos.getY(), deathPos.getZ()
        });
        BlockPos handlePos = findCorpseHandlePosition(level, deathPos);
        corpseRecord.putIntArray("HandlePosition", new int[] {
                (handlePos == null ? deathPos : handlePos).getX(),
                (handlePos == null ? deathPos : handlePos).getY(),
                (handlePos == null ? deathPos : handlePos).getZ()
        });
        corpseRecord.putBoolean("HandlePending", handlePos == null);
        corpseRecord.putString("State", "AVAILABLE");
        corpseRecord.putLong("CreatedAtGameTime", level.getGameTime());
        corpseRecord.put("Items", entity.saveLoadout());
        candidate.putCorpseRecord(corpseId, corpseRecord);
        candidate.setLoadout(new CompoundTag());
        candidate.markDead();

        UUID operationId = UUID.randomUUID();
        boolean prepared = false;
        try {
            append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
            prepared = true;
            data.putProfile(candidate);
            append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
            data.putProfile(candidate);
        } catch (IOException failure) {
            // A death with no durable COMMIT is cancelled by the event handler.
            // Keep the prior active profile and the live entity loadout intact.
            if (prepared) data.putProfile(previous);
            LOGGER.error("Companion death could not be durably committed; death was blocked.", failure);
            return false;
        }

        entity.clearCompanionLoadout();
        if (!placeCorpseHandle(level, candidate, corpseId, corpseRecord)) {
            LOGGER.warn("Permanent corpse record {} was committed, but its physical handle could not be placed yet.",
                    corpseId);
        }
        level.sendParticles(ParticleTypes.CLOUD, entity.getX(), entity.getY() + 0.35D,
                entity.getZ(), 20, 0.45D, 0.25D, 0.45D, 0.015D);
        level.sendParticles(ParticleTypes.SOUL, entity.getX(), entity.getY() + 0.45D,
                entity.getZ(), 12, 0.35D, 0.25D, 0.35D, 0.02D);
        writeSnapshotIfSafe(server, journal, data);
        ServerPlayer owner = server.getPlayerList().getPlayer(candidate.getOwnerId());
        if (owner != null) {
            owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.death.location", deathDimension,
                    deathPos.getX(), deathPos.getY(), deathPos.getZ()));
            owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.death.awaiting_rehire"));
        }
        return true;
    }

    private static BlockPos findCorpseHandlePosition(ServerLevel level, BlockPos deathPos) {
        List<BlockPos> candidates = findCorpseHandlePositions(level, deathPos, new ChunkPos(deathPos));
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    private static List<BlockPos> findCorpseHandlePositions(ServerLevel level, BlockPos deathPos,
                                                               ChunkPos requiredChunk) {
        List<BlockPos> positions = new ArrayList<>();
        if (deathPos == null) return positions;
        for (int dy = 0; dy <= 2; dy++) {
            BlockPos direct = deathPos.above(dy);
            addCorpseCandidate(level, direct, requiredChunk, positions);
        }
        for (int radius = 1; radius <= 3; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy = 0; dy <= 2; dy++) {
                        addCorpseCandidate(level, deathPos.offset(dx, dy, dz), requiredChunk, positions);
                    }
                }
            }
        }
        return positions;
    }

    private static void addCorpseCandidate(ServerLevel level, BlockPos candidate,
                                           ChunkPos requiredChunk, List<BlockPos> output) {
        if (!level.hasChunkAt(candidate)) return;
        if (requiredChunk != null && !new ChunkPos(candidate).equals(requiredChunk)) return;
        var state = level.getBlockState(candidate);
        if ((!state.isAir() && !state.canBeReplaced())
                || !state.getFluidState().isEmpty()
                || state.hasBlockEntity()
                || level.getBlockEntity(candidate) != null) return;
        output.add(candidate.immutable());
    }

    private static boolean placeCorpseHandle(ServerLevel level, CompanionProfile startingProfile,
                                              UUID corpseId, CompoundTag originalRecord) {
        int[] death = originalRecord.getIntArray("DeathPosition");
        BlockPos deathPos = death.length == 3 ? new BlockPos(death[0], death[1], death[2])
                : BlockPos.containing(startingProfile.getLastX(),
                        startingProfile.getLastY(), startingProfile.getLastZ());
        MinecraftServer server = level.getServer();
        CompanionJournal journal = server == null ? null : JOURNALS.get(server);
        CompanionSavedData data = server == null ? null : CompanionSavedData.get(server.overworld());
        CompanionProfile profile = startingProfile;

        int[] storedHandle = originalRecord.getIntArray("HandlePosition");
        BlockPos preferred = storedHandle.length == 3
                ? new BlockPos(storedHandle[0], storedHandle[1], storedHandle[2]) : deathPos;
        List<BlockPos> candidates = new ArrayList<>();
        if (level.hasChunkAt(preferred)) candidates.add(preferred);
        for (BlockPos candidate : findCorpseHandlePositions(level, deathPos,
                new ChunkPos(preferred))) {
            if (!candidates.contains(candidate)) candidates.add(candidate);
        }

        for (BlockPos pos : candidates) {
            BlockEntity existing = level.getBlockEntity(pos);
            if (existing instanceof CorpseBlockEntity corpse
                    && corpse.matches(corpseId, profile.getCompanionId(),
                            originalRecord.getLong("DeathGeneration"))) return true;

            var state = level.getBlockState(pos);
            if ((!state.isAir() && !state.canBeReplaced())
                    || !state.getFluidState().isEmpty()
                    || state.hasBlockEntity()
                    || existing != null) continue;

            CompoundTag updatedRecord = profile.getCorpseRecord(corpseId);
            if (updatedRecord == null) return false;
            updatedRecord.putIntArray("HandlePosition",
                    new int[] {pos.getX(), pos.getY(), pos.getZ()});
            updatedRecord.putBoolean("HandlePending", false);
            if (data == null || journal == null || journal.isReadOnly()) return false;
            CompanionProfile candidateProfile = profile.copy();
            candidateProfile.putCorpseRecord(corpseId, updatedRecord);
            if (!commitProfileMutation(server, data, journal, candidateProfile)) return false;
            profile = candidateProfile;

            if (!level.setBlock(pos, ModBlocks.BODYGUARD_CORPSE.get().defaultBlockState(), 3)) {
                continue;
            }
            BlockEntity placed = level.getBlockEntity(pos);
            if (placed instanceof CorpseBlockEntity corpse) {
                corpse.setCorpseIdentity(corpseId, profile.getCompanionId(),
                        updatedRecord.getLong("DeathGeneration"));
                return true;
            }
            level.removeBlock(pos, false);
        }

        CompoundTag pendingRecord = profile.getCorpseRecord(corpseId);
        if (pendingRecord != null) {
            pendingRecord.putBoolean("HandlePending", true);
            CompanionProfile pendingProfile = profile.copy();
            pendingProfile.putCorpseRecord(corpseId, pendingRecord);
            if (data != null && journal != null && !journal.isReadOnly()) {
                commitProfileMutation(server, data, journal, pendingProfile);
            }
        }
        return false;
    }

    /** Re-materializes corpse handles only when their original chunks are already loading. */
    public static void ensureCorpseHandlesForChunk(ServerLevel level, ChunkPos chunkPos) {
        if (level == null || level.isClientSide || chunkPos == null || level.getServer() == null) return;
        MinecraftServer server = level.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return;
        CompanionSavedData data = CompanionSavedData.get(level);
        for (CompanionProfile profile : new ArrayList<>(data.getProfiles())) {
            CompoundTag records = profile.getCorpseRecords();
            for (String key : records.getAllKeys()) {
                UUID corpseId;
                try { corpseId = UUID.fromString(key); }
                catch (IllegalArgumentException invalid) { continue; }
                CompoundTag record = records.getCompound(key);
                if (!level.dimension().location().toString().equals(record.getString("Dimension"))) continue;
                int[] target = record.getIntArray("HandlePosition");
                int[] death = record.getIntArray("DeathPosition");
                int[] lookup = target.length == 3 ? target : death;
                if (lookup.length != 3 || (lookup[0] >> 4) != chunkPos.x || (lookup[2] >> 4) != chunkPos.z) continue;
                BlockPos pos = new BlockPos(lookup[0], lookup[1], lookup[2]);
                BlockEntity existing = level.getBlockEntity(pos);
                if ("EMPTY".equals(record.getString("State"))) {
                    if (existing instanceof CorpseBlockEntity emptyCorpse
                            && emptyCorpse.matches(corpseId, profile.getCompanionId(), record.getLong("DeathGeneration"))) {
                        level.destroyBlock(pos, false);
                    }
                    continue;
                }
                if (!"AVAILABLE".equals(record.getString("State"))
                        && !"RECOVERING".equals(record.getString("State"))) continue;
                if (existing instanceof CorpseBlockEntity corpse
                        && corpse.matches(corpseId, profile.getCompanionId(), record.getLong("DeathGeneration"))) continue;
                placeCorpseHandle(level, profile, corpseId, record);
            }
        }
    }

    private static CompanionProfile findCorpseOwnerProfile(ServerPlayer player, UUID corpseId) {
        if (player == null || player.getServer() == null || corpseId == null) return null;
        CompanionSavedData data = CompanionSavedData.get(player.getServer().overworld());
        for (CompanionProfile profile : data.getProfiles()) {
            if (!player.getUUID().equals(profile.getOwnerId())) continue;
            CompoundTag record = profile.getCorpseRecord(corpseId);
            if (record != null && player.getUUID().equals(record.getUUID("OwnerId"))
                    && profile.getCompanionId().equals(record.getUUID("CompanionId"))) return profile;
        }
        return null;
    }

    private static boolean isRecoverableCorpseRecord(CompanionProfile profile, CompoundTag record,
                                                      UUID corpseId, UUID companionId, long generation) {
        if (profile == null || record == null || corpseId == null || companionId == null
                || !profile.getCompanionId().equals(companionId)
                || !corpseId.equals(record.getUUID("CorpseId"))
                || !companionId.equals(record.getUUID("CompanionId"))
                || !profile.getOwnerId().equals(record.getUUID("OwnerId"))
                || record.getLong("DeathGeneration") != generation) return false;
        String state = record.getString("State");
        return "AVAILABLE".equals(state) || "RECOVERING".equals(state);
    }

    public static boolean canOpenCorpseAt(ServerPlayer player, UUID corpseId, UUID companionId,
                                          long generation, BlockPos pos) {
        if (player == null || player.getServer() == null || pos == null
                || !player.isAlive() || player.isSpectator()) return false;
        CompanionProfile profile = findCorpseOwnerProfile(player, corpseId);
        if (profile == null || !profile.getCompanionId().equals(companionId)) return false;
        CompoundTag record = profile.getCorpseRecord(corpseId);
        if (!isRecoverableCorpseRecord(profile, record, corpseId, companionId, generation)
                || !player.serverLevel().dimension().location().toString().equals(record.getString("Dimension")))
            return false;
        int[] packed = record.getIntArray("HandlePosition");
        if (packed.length != 3 || !pos.equals(new BlockPos(packed[0], packed[1], packed[2]))) return false;
        BlockEntity blockEntity = player.serverLevel().getBlockEntity(pos);
        return blockEntity instanceof CorpseBlockEntity corpse
                && corpse.matches(corpseId, companionId, generation);
    }

    /** Recovery path for a durable corpse whose world interaction handle is not currently usable. */
    public static boolean canOpenCorpseFallback(ServerPlayer player, UUID corpseId,
                                                 UUID companionId, long generation) {
        if (player == null || player.getServer() == null || !player.isAlive() || player.isSpectator()) return false;
        CompanionProfile profile = findCorpseOwnerProfile(player, corpseId);
        if (profile == null || !profile.getCompanionId().equals(companionId)) return false;
        CompoundTag record = profile.getCorpseRecord(corpseId);
        if (!isRecoverableCorpseRecord(profile, record, corpseId, companionId, generation)) return false;
        ResourceLocation dimensionId = ResourceLocation.tryParse(record.getString("Dimension"));
        if (dimensionId == null) return true;
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dimensionId);
        ServerLevel deathLevel = player.getServer().getLevel(key);
        if (deathLevel == null) return true;
        int[] packed = record.getIntArray("HandlePosition");
        if (packed.length != 3) return true;
        BlockPos handlePos = new BlockPos(packed[0], packed[1], packed[2]);
        if (!deathLevel.hasChunkAt(handlePos)) return true;
        BlockEntity blockEntity = deathLevel.getBlockEntity(handlePos);
        return !(blockEntity instanceof CorpseBlockEntity corpse
                && corpse.matches(corpseId, companionId, generation));
    }

    public static List<String> getRecoverableCorpseFallbacks(ServerPlayer player) {
        List<String> result = new ArrayList<>();
        if (player == null || player.getServer() == null) return result;
        CompanionSavedData data = CompanionSavedData.get(player.getServer().overworld());
        for (CompanionProfile profile : data.getProfiles()) {
            if (!player.getUUID().equals(profile.getOwnerId())) continue;
            CompoundTag records = profile.getCorpseRecords();
            for (String rawId : records.getAllKeys()) {
                UUID corpseId;
                try { corpseId = UUID.fromString(rawId); }
                catch (IllegalArgumentException ignored) { continue; }
                CompoundTag record = records.getCompound(rawId);
                if (!player.getUUID().equals(record.getUUID("OwnerId"))) continue;
                String state = record.getString("State");
                if (!"AVAILABLE".equals(state) && !"RECOVERING".equals(state)) continue;
                if (!canOpenCorpseFallback(player, corpseId, profile.getCompanionId(),
                        record.getLong("DeathGeneration"))) continue;
                int[] pos = record.getIntArray("DeathPosition");
                String location = pos.length == 3 ? pos[0] + " " + pos[1] + " " + pos[2] : "unknown";
                result.add(corpseId + " | " + record.getString("Dimension") + " | " + location);
            }
        }
        return List.copyOf(result);
    }

    public static boolean openCorpseRecoveryFallback(ServerPlayer player, UUID corpseId) {
        CompanionProfile profile = findCorpseOwnerProfile(player, corpseId);
        if (profile == null) return false;
        CompoundTag record = profile.getCorpseRecord(corpseId);
        long generation = record == null ? -1L : record.getLong("DeathGeneration");
        if (!canOpenCorpseFallback(player, corpseId, profile.getCompanionId(), generation)) return false;
        BlockPos menuAnchor = player.blockPosition();
        NetworkHooks.openScreen(player, new SimpleMenuProvider(
                (id, inventory, user) -> new CorpseMenu(id, inventory, corpseId,
                        profile.getCompanionId(), generation, menuAnchor, true),
                net.minecraft.network.chat.Component.translatable("bodyguard_companion.corpse.title")),
                buffer -> {
                    buffer.writeUUID(corpseId);
                    buffer.writeUUID(profile.getCompanionId());
                    buffer.writeLong(generation);
                    buffer.writeBlockPos(menuAnchor);
                    buffer.writeBoolean(true);
                });
        return true;
    }

    public static CompoundTag getCorpseItems(ServerPlayer player, UUID corpseId, UUID companionId,
                                             long generation) {
        if (player == null || corpseId == null || companionId == null) return new CompoundTag();
        CompanionProfile profile = CompanionSavedData.get(player.serverLevel()).getProfile(companionId);
        if (profile == null || !player.getUUID().equals(profile.getOwnerId())) return new CompoundTag();
        CompoundTag record = profile.getCorpseRecord(corpseId);
        if (record == null || record.getLong("DeathGeneration") != generation
                || !profile.getOwnerId().equals(record.getUUID("OwnerId"))
                || !("AVAILABLE".equals(record.getString("State"))
                    || "RECOVERING".equals(record.getString("State")))) return new CompoundTag();
        return record.getCompound("Items").copy();
    }

    /**
     * Two-phase withdrawal. The journal commits the reduced corpse inventory and
     * a pending claim before the player receives the item. The player's receipt
     * is saved together with their inventory; login reconciliation either
     * finalizes a saved grant or restores an unsaved grant to the corpse.
     */
    public static boolean withdrawCorpseStack(ServerPlayer player, UUID corpseId, UUID companionId,
                                              long generation, BlockPos handlePos,
                                              int slotIndex, int requestedCount, boolean fallback) {
        boolean access = fallback
                ? canOpenCorpseFallback(player, corpseId, companionId, generation)
                : canOpenCorpseAt(player, corpseId, companionId, generation, handlePos);
        if (player == null || player.getServer() == null || requestedCount <= 0
                || slotIndex < 0 || slotIndex >= 33 || !access) return false;
        MinecraftServer server = player.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;

        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = data.getProfile(companionId);
        if (previous == null || !player.getUUID().equals(previous.getOwnerId())) return false;
        CompoundTag record = previous.getCorpseRecord(corpseId);
        if (record == null) return false;

        ListTag pending = record.getList("PendingClaims", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < pending.size(); i++) {
            if (pending.getCompound(i).getInt("SlotIndex") == slotIndex) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "bodyguard_companion.corpse.claim_pending"), true);
                return false;
            }
        }

        CompoundTag items = record.getCompound("Items").copy();
        ItemStack source = getCorpseStack(items, slotIndex);
        if (source.isEmpty()) return false;
        int available = getPlayerInventoryCapacity(player, source);
        int transferCount = Math.min(Math.min(requestedCount, source.getCount()), available);
        if (transferCount <= 0) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.corpse.inventory_full"), true);
            return false;
        }
        ItemStack transfer = source.copy();
        transfer.setCount(transferCount);
        CompoundTag reducedItems = removeFromCorpseLoadout(items, slotIndex, transferCount);
        UUID operationId = UUID.randomUUID();

        CompoundTag claim = new CompoundTag();
        claim.putUUID("OperationId", operationId);
        claim.putUUID("PlayerId", player.getUUID());
        claim.putInt("SlotIndex", slotIndex);
        claim.putLong("Generation", generation);
        claim.put("Stack", transfer.save(new CompoundTag()));
        pending.add(claim);
        record.put("Items", reducedItems);
        record.put("PendingClaims", pending);
        record.putString("State", "RECOVERING");

        CompanionProfile candidate = previous.copy();
        candidate.putCorpseRecord(corpseId, record);
        if (!commitProfileMutation(server, data, journal, candidate)) return false;

        // The durable record already excludes this stack. A receipt and the
        // inventory mutation are written to the same player save payload.
        CompoundTag playerData = player.getPersistentData();
        CompoundTag receipts = playerData.getCompound(CORPSE_RECEIPTS_KEY).copy();
        CompoundTag receipt = new CompoundTag();
        receipt.putUUID("CorpseId", corpseId);
        receipt.putUUID("CompanionId", companionId);
        receipt.putLong("Generation", generation);
        receipts.put(operationId.toString(), receipt);
        playerData.put(CORPSE_RECEIPTS_KEY, receipts);

        insertIntoPlayerInventory(player, transfer);
        if (player.containerMenu != null) player.containerMenu.broadcastChanges();
        return true;
    }

    private static ItemStack getCorpseStack(CompoundTag items, int slotIndex) {
        if (slotIndex < 27) {
            ListTag stored = items.getList("CompanionInventory", net.minecraft.nbt.Tag.TAG_COMPOUND);
            for (int i = 0; i < stored.size(); i++) {
                CompoundTag entry = stored.getCompound(i);
                if ((entry.getByte("Slot") & 255) == slotIndex) return ItemStack.of(entry);
            }
            return ItemStack.EMPTY;
        }
        String key = switch (slotIndex) {
            case 27 -> "Equipment_MAINHAND";
            case 28 -> "Equipment_OFFHAND";
            case 29 -> "Equipment_HEAD";
            case 30 -> "Equipment_CHEST";
            case 31 -> "Equipment_LEGS";
            case 32 -> "Equipment_FEET";
            default -> "";
        };
        return !key.isEmpty() && items.contains(key, 10)
                ? ItemStack.of(items.getCompound(key)) : ItemStack.EMPTY;
    }

    private static CompoundTag removeFromCorpseLoadout(CompoundTag original, int slotIndex, int count) {
        CompoundTag updated = original.copy();
        if (slotIndex < 27) {
            ListTag before = original.getList("CompanionInventory", net.minecraft.nbt.Tag.TAG_COMPOUND);
            ListTag after = new ListTag();
            for (int i = 0; i < before.size(); i++) {
                CompoundTag entry = before.getCompound(i).copy();
                if ((entry.getByte("Slot") & 255) != slotIndex) {
                    after.add(entry);
                    continue;
                }
                ItemStack stack = ItemStack.of(entry);
                stack.shrink(count);
                if (!stack.isEmpty()) {
                    CompoundTag replacement = stack.save(new CompoundTag());
                    replacement.putByte("Slot", (byte) slotIndex);
                    after.add(replacement);
                }
            }
            updated.put("CompanionInventory", after);
        } else {
            String key = switch (slotIndex) {
                case 27 -> "Equipment_MAINHAND";
                case 28 -> "Equipment_OFFHAND";
                case 29 -> "Equipment_HEAD";
                case 30 -> "Equipment_CHEST";
                case 31 -> "Equipment_LEGS";
                case 32 -> "Equipment_FEET";
                default -> "";
            };
            if (!key.isEmpty() && updated.contains(key, 10)) {
                ItemStack equipment = ItemStack.of(updated.getCompound(key));
                equipment.shrink(count);
                if (equipment.isEmpty()) updated.remove(key);
                else updated.put(key, equipment.save(new CompoundTag()));
            }
        }
        return updated;
    }

    private static int getPlayerInventoryCapacity(ServerPlayer player, ItemStack stack) {
        int capacity = 0;
        for (ItemStack existing : player.getInventory().items) {
            if (existing.isEmpty()) capacity += stack.getMaxStackSize();
            else if (ItemStack.isSameItemSameTags(existing, stack)) {
                capacity += Math.max(0, existing.getMaxStackSize() - existing.getCount());
            }
            if (capacity >= stack.getCount()) return stack.getCount();
        }
        return capacity;
    }

    private static void insertIntoPlayerInventory(ServerPlayer player, ItemStack source) {
        ItemStack remaining = source.copy();
        for (int i = 0; i < player.getInventory().items.size() && !remaining.isEmpty(); i++) {
            ItemStack existing = player.getInventory().items.get(i);
            if (!existing.isEmpty() && ItemStack.isSameItemSameTags(existing, remaining)) {
                int room = Math.max(0, existing.getMaxStackSize() - existing.getCount());
                int moved = Math.min(room, remaining.getCount());
                if (moved > 0) {
                    existing.grow(moved);
                    remaining.shrink(moved);
                }
            }
        }
        for (int i = 0; i < player.getInventory().items.size() && !remaining.isEmpty(); i++) {
            if (player.getInventory().items.get(i).isEmpty()) {
                int moved = Math.min(remaining.getMaxStackSize(), remaining.getCount());
                ItemStack placed = remaining.copy();
                placed.setCount(moved);
                player.getInventory().items.set(i, placed);
                remaining.shrink(moved);
            }
        }
        player.getInventory().setChanged();
        if (!remaining.isEmpty()) {
            // Capacity is preflighted on the server thread; reaching this branch
            // would indicate an invariant violation. Preserve the grant as a
            // pending receipt and stop further mutation rather than dropping it.
            LOGGER.error("Corpse withdrawal inventory preflight mismatch for player {}.", player.getUUID());
        }
    }

    /** Resolve pending claims on login using the receipt saved atomically with player inventory. */
    public static void reconcileCorpseClaims(ServerPlayer player) {
        if (player == null || player.getServer() == null) return;
        MinecraftServer server = player.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompoundTag receipts = player.getPersistentData().getCompound(CORPSE_RECEIPTS_KEY).copy();
        List<UUID> receiptsToRemove = new ArrayList<>();

        for (CompanionProfile current : new ArrayList<>(data.getProfiles())) {
            CompoundTag allRecords = current.getCorpseRecords();
            boolean changed = false;
            for (String key : allRecords.getAllKeys()) {
                UUID corpseId;
                try { corpseId = UUID.fromString(key); }
                catch (IllegalArgumentException invalid) { continue; }
                CompoundTag corpse = allRecords.getCompound(key);
                ListTag claims = corpse.getList("PendingClaims", net.minecraft.nbt.Tag.TAG_COMPOUND);
                if (claims.isEmpty()) continue;
                ListTag kept = new ListTag();
                CompoundTag items = corpse.getCompound("Items").copy();
                for (int i = 0; i < claims.size(); i++) {
                    CompoundTag claim = claims.getCompound(i);
                    if (!claim.hasUUID("PlayerId") || !player.getUUID().equals(claim.getUUID("PlayerId"))) {
                        kept.add(claim.copy());
                        continue;
                    }
                    UUID opId = claim.hasUUID("OperationId") ? claim.getUUID("OperationId") : null;
                    if (opId == null) {
                        kept.add(claim.copy());
                        continue;
                    }
                    CompoundTag receipt = receipts.getCompound(opId.toString());
                    boolean grantedAndSaved = receipt.hasUUID("CorpseId")
                            && corpseId.equals(receipt.getUUID("CorpseId"))
                            && receipt.hasUUID("CompanionId")
                            && current.getCompanionId().equals(receipt.getUUID("CompanionId"))
                            && receipt.getLong("Generation") == claim.getLong("Generation");
                    if (grantedAndSaved) {
                        receiptsToRemove.add(opId);
                    } else {
                        ItemStack returned = claim.contains("Stack", 10)
                                ? ItemStack.of(claim.getCompound("Stack")) : ItemStack.EMPTY;
                        int slot = claim.getInt("SlotIndex");
                        if (returned.isEmpty() || !restoreCorpseStack(items, slot, returned)) {
                            kept.add(claim.copy());
                            continue;
                        }
                    }
                    changed = true;
                }
                if (!changed) continue;
                corpse.put("Items", items);
                corpse.put("PendingClaims", kept);
                corpse.putString("State", kept.isEmpty() && !hasAnyLoadoutItems(items) ? "EMPTY"
                        : kept.isEmpty() ? "AVAILABLE" : "RECOVERING");
                allRecords.put(key, corpse);
                current.putCorpseRecord(corpseId, corpse);
            }
            if (changed) {
                if (!commitProfileMutation(server, data, journal, current)) continue;
                cleanupEmptyCorpseHandles(server, current);
                for (UUID opId : receiptsToRemove) receipts.remove(opId.toString());
                receiptsToRemove.clear();
            }
        }
        player.getPersistentData().put(CORPSE_RECEIPTS_KEY, receipts);
    }

    private static boolean restoreCorpseStack(CompoundTag items, int slotIndex, ItemStack returned) {
        if (slotIndex >= 27) {
            String key = switch (slotIndex) {
                case 27 -> "Equipment_MAINHAND";
                case 28 -> "Equipment_OFFHAND";
                case 29 -> "Equipment_HEAD";
                case 30 -> "Equipment_CHEST";
                case 31 -> "Equipment_LEGS";
                case 32 -> "Equipment_FEET";
                default -> "";
            };
            if (!key.isEmpty() && !items.contains(key, 10)) {
                items.put(key, returned.save(new CompoundTag()));
                return true;
            }
        }
        ListTag stored = items.getList("CompanionInventory", net.minecraft.nbt.Tag.TAG_COMPOUND);
        int freeSlot = -1;
        for (int i = 0; i < stored.size(); i++) {
            CompoundTag entry = stored.getCompound(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot == slotIndex) {
                ItemStack existing = ItemStack.of(entry);
                if (ItemStack.isSameItemSameTags(existing, returned)
                        && existing.getCount() + returned.getCount() <= existing.getMaxStackSize()) {
                    existing.grow(returned.getCount());
                    CompoundTag updated = existing.save(new CompoundTag());
                    updated.putByte("Slot", (byte) slot);
                    stored.set(i, updated);
                    items.put("CompanionInventory", stored);
                    return true;
                }
                freeSlot = findFreeCorpseSlot(stored);
                break;
            }
        }
        if (freeSlot < 0) freeSlot = findFreeCorpseSlot(stored);
        if (freeSlot < 0) return false;
        CompoundTag entry = returned.save(new CompoundTag());
        entry.putByte("Slot", (byte) freeSlot);
        stored.add(entry);
        items.put("CompanionInventory", stored);
        return true;
    }

    private static int findFreeCorpseSlot(ListTag stored) {
        boolean[] occupied = new boolean[27];
        for (int i = 0; i < stored.size(); i++) {
            int slot = stored.getCompound(i).getByte("Slot") & 255;
            if (slot < 27) occupied[slot] = true;
        }
        for (int i = 0; i < occupied.length; i++) if (!occupied[i]) return i;
        return -1;
    }

    private static boolean hasAnyLoadoutItems(CompoundTag items) {
        if (!items.getList("CompanionInventory", net.minecraft.nbt.Tag.TAG_COMPOUND).isEmpty()) return true;
        for (String key : List.of("Equipment_MAINHAND", "Equipment_OFFHAND", "Equipment_HEAD",
                "Equipment_CHEST", "Equipment_LEGS", "Equipment_FEET")) {
            if (items.contains(key, 10)) return true;
        }
        return false;
    }

    private static void cleanupEmptyCorpseHandles(MinecraftServer server, CompanionProfile profile) {
        CompoundTag records = profile.getCorpseRecords();
        for (String key : records.getAllKeys()) {
            CompoundTag record = records.getCompound(key);
            if (!"EMPTY".equals(record.getString("State"))) continue;
            ResourceLocation dimensionId = ResourceLocation.tryParse(record.getString("Dimension"));
            if (dimensionId == null) continue;
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, dimensionId);
            ServerLevel level = server.getLevel(dimension);
            if (level == null) continue;
            int[] packed = record.getIntArray("HandlePosition");
            if (packed.length != 3) continue;
            BlockPos pos = new BlockPos(packed[0], packed[1], packed[2]);
            if (!level.hasChunkAt(pos)) continue;
            if (level.getBlockEntity(pos) instanceof CorpseBlockEntity corpse
                    && corpse.matches(UUID.fromString(key), profile.getCompanionId(),
                            record.getLong("DeathGeneration"))) {
                level.destroyBlock(pos, false);
            }
        }
    }

/** Only a DEAD profile may consume a crafted contract to create a new generation. */
    public static BodyguardEntity hireReplacementForOwner(ServerPlayer owner) {
        MinecraftServer server = owner.getServer();
        if (server == null) return null;
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return null;
        CompanionSavedData data = CompanionSavedData.get(owner.serverLevel());
        CompanionProfile profile = findProfileByOwner(data, owner.getUUID());
        if (profile == null || profile.getLifecycleState() != CompanionLifecycleState.DEAD) {
            owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.hiring_contract.not_needed"));
            return null;
        }
        return createOrRestore(owner, data, profile, null);
    }

    public static String getDisplayNameForOwner(ServerPlayer owner) {
        CompanionProfile profile = findProfileByManager(
                CompanionSavedData.get(owner.serverLevel()), owner.getUUID());
        return profile == null ? null : profile.getDisplayName();
    }

    public static boolean setDisplayNameForOwner(ServerPlayer owner, String displayName) {
        if (owner == null || owner.getServer() == null || !CompanionProfile.isValidDisplayName(displayName)) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByManager(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        CompanionProfile candidate = previous.copy();
        try { candidate.setDisplayName(displayName); }
        catch (IllegalArgumentException invalid) { return false; }
        return commitProfileMutation(server, data, journal, candidate);
    }

    public static boolean resetDisplayNameForOwner(ServerPlayer owner) {
        return setDisplayNameForOwner(owner, CompanionProfile.DEFAULT_DISPLAY_NAME);
    }

    public static boolean setSkinSourceForOwner(ServerPlayer owner, UUID skinSourceId) {
        if (owner == null || owner.getServer() == null) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByManager(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setSkinSourceId(skinSourceId);
        return commitProfileMutation(server, data, journal, candidate);
    }

    public static boolean resetSkinForOwner(ServerPlayer owner) {
        return setSkinSourceForOwner(owner, null);
    }

    public static CompanionMode getModeForOwner(ServerPlayer owner) {
        CompanionProfile profile = findProfileByManager(CompanionSavedData.get(owner.serverLevel()), owner.getUUID());
        return profile == null ? null : profile.getMode();
    }

    public static boolean setFollowTargetForOwner(ServerPlayer owner, ServerPlayer target) {
        if (owner == null || target == null || owner == target
                || owner.getServer() == null || owner.getServer() != target.getServer()
                || !owner.isAlive() || owner.isSpectator()
                || !target.isAlive() || target.isSpectator()
                || owner.serverLevel() != target.serverLevel()) return false;

        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByOwner(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setFollowTargetId(target.getUUID());
        candidate.setWorkOrder(CompanionWorkOrder.NONE);
        candidate.clearQueuedWorkOrders();
        candidate.setMode(CompanionMode.FOLLOW_PLAYER);
        return commitProfileMutation(server, data, journal, candidate);
    }

    public static boolean setModeForOwner(ServerPlayer owner, CompanionMode mode) {
        if (owner == null || owner.getServer() == null || mode == null) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByEveryday(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        CompanionRole role = previous.getRole(owner.getUUID());
        if (role == CompanionRole.MEMBER && mode != CompanionMode.FOLLOW_OWNER
                && mode != CompanionMode.STAY_GUARD) return false;
        if (mode == CompanionMode.FOLLOW_PLAYER && role != CompanionRole.OWNER) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setMode(mode);
        if (mode != CompanionMode.STAY_GUARD) {
            candidate.setWorkOrder(CompanionWorkOrder.NONE);
            candidate.clearQueuedWorkOrders();
        }
        return commitProfileMutation(server, data, journal, candidate);
    }

    /** Changes the Companion's autonomous food-consumption policy transactionally. */
    public static boolean setFoodPolicyForOwner(ServerPlayer owner, CompanionFoodPolicy policy) {
        if (owner == null || policy == null || owner.getServer() == null) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByManager(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;

        CompanionProfile candidate = previous.copy();
        candidate.setFoodPolicy(policy);
        UUID operationId = UUID.randomUUID();
        try {
            append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
            data.putProfile(candidate);
            BodyguardEntity entity = findLoadedEntity(server, candidate.getActiveEntityId());
            if (entity != null && isAuthorizedManager(owner, entity)) entity.setFoodPolicy(policy);
            append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
            data.putProfile(candidate);
            writeSnapshotIfSafe(server, journal, data);
            return true;
        } catch (IOException failure) {
            candidate.markError();
            data.putProfile(candidate);
            LOGGER.error("Companion food policy could not be durably committed; profile was locked for recovery.", failure);
            return false;
        }
    }

    public static boolean setFollowDistanceForOwner(ServerPlayer owner, int distance) {
        if (owner == null || owner.getServer() == null || distance < 3 || distance > 128) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByManager(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setFollowDistance(distance);
        return commitProfileMutation(server, data, journal, candidate);
    }

    public static boolean setWorkRadiusForOwner(ServerPlayer owner, int radius) {
        if (owner == null || owner.getServer() == null || radius < 4 || radius > 16) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByManager(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        CompanionProfile candidate = previous.copy();
        try { candidate.setWorkRadius(radius); }
        catch (IllegalArgumentException invalid) { return false; }
        return commitProfileMutation(server, data, journal, candidate);
    }

    /** Returns one equipped item to the owner's inventory (or drops it if full). */
    public static boolean unequipForOwner(ServerPlayer owner, net.minecraft.world.entity.EquipmentSlot slot) {
        if (owner == null || slot == null || owner.getServer() == null) return false;
        CompanionProfile profile = findProfileByManager(
                CompanionSavedData.get(owner.serverLevel()), owner.getUUID());
        if (profile == null || profile.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        BodyguardEntity entity = findLoadedEntity(owner.getServer(), profile.getActiveEntityId());
        if (entity == null || !isAuthorizedManager(owner, entity)) return false;
        net.minecraft.world.item.ItemStack equipped = entity.getItemBySlot(slot);
        if (equipped.isEmpty()) return false;
        net.minecraft.world.item.ItemStack returned = equipped.copy();
        entity.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
        if (!owner.getInventory().add(returned)) owner.drop(returned, false);
        return true;
    }

    /** Sets a persistent gathering order for the owner's active Companion. */
    public static boolean setWorkOrderForOwner(ServerPlayer owner, CompanionWorkOrder order) {
        if (owner == null || owner.getServer() == null || order == null) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByManager(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setWorkOrder(order);
        if (order == CompanionWorkOrder.NONE) candidate.clearQueuedWorkOrders();
        candidate.setMode(order == CompanionWorkOrder.NONE ? CompanionMode.FOLLOW_OWNER : CompanionMode.STAY_GUARD);
        return commitProfileMutation(server, data, journal, candidate);
    }

    /** Assigns a bounded pickup task for a specific registered item type. */
    public static boolean setPickupItemForOwner(ServerPlayer owner, String rawItemId) {
        if (owner == null || rawItemId == null || owner.getServer() == null) return false;
        ResourceLocation itemId = ResourceLocation.tryParse(rawItemId.strip());
        if (itemId == null
                || owner.serverLevel().registryAccess().registryOrThrow(Registries.ITEM)
                        .getOptional(itemId).isEmpty()) return false;

        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByManager(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setWorkOrder(CompanionWorkOrder.COLLECT_ITEMS);
        candidate.setPickupItemId(itemId.toString());
        candidate.clearQueuedWorkOrders();
        candidate.setMode(CompanionMode.STAY_GUARD);
        if (!commitProfileMutation(server, data, journal, candidate)) return false;

        owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.command.work.collect_item", itemId));
        return true;
    }

    public static CompanionWorkOrder getWorkOrderForOwner(ServerPlayer owner) {
        CompanionProfile profile = findProfileByManager(CompanionSavedData.get(owner.serverLevel()), owner.getUUID());
        return profile == null ? null : profile.getWorkOrder();
    }

    public static boolean inviteMemberForOwner(ServerPlayer owner, ServerPlayer invitee, CompanionRole role) {
        if (owner == null || invitee == null || role == null || role == CompanionRole.OWNER
                || owner == invitee || owner.getServer() == null || owner.getServer() != invitee.getServer()
                || !owner.isAlive() || owner.isSpectator() || !invitee.isAlive() || invitee.isSpectator()
                || owner.serverLevel() != invitee.serverLevel()
                || owner.distanceToSqr(invitee) > 64.0D * 64.0D) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile profile = findProfileByOwner(data, owner.getUUID());
        if (profile == null || profile.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || profile.getRole(invitee.getUUID()) != null) return false;
        data.pruneExpiredInvitations(server.overworld().getGameTime());
        if (data.hasPendingInvitation(profile.getCompanionId(), invitee.getUUID())) return false;
        CompanionSavedData.Invitation invitation = new CompanionSavedData.Invitation(
                UUID.randomUUID(), profile.getCompanionId(), owner.getUUID(), invitee.getUUID(),
                role, false, server.overworld().getGameTime() + 6000L);
        if (!data.addInvitation(invitation)) return false;
        net.minecraft.network.chat.Component accept = net.minecraft.network.chat.Component
                .translatable("bodyguard_companion.access.invite.accept", invitation.inviteId().toString())
                .withStyle(style -> style.withColor(net.minecraft.ChatFormatting.GREEN)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/bodyguard accept " + invitation.inviteId())));
        net.minecraft.network.chat.Component decline = net.minecraft.network.chat.Component
                .translatable("bodyguard_companion.access.invite.decline", invitation.inviteId().toString())
                .withStyle(style -> style.withColor(net.minecraft.ChatFormatting.RED)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/bodyguard decline " + invitation.inviteId())));
        invitee.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.access.invite.received", owner.getGameProfile().getName(),
                net.minecraft.network.chat.Component.translatable("bodyguard_companion.access.role."
                        + role.name().toLowerCase(java.util.Locale.ROOT))));
        invitee.sendSystemMessage(accept);
        invitee.sendSystemMessage(decline);
        owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.access.invite.sent", invitee.getGameProfile().getName()));
        return true;
    }

    public static boolean acceptInvitation(ServerPlayer invitee, UUID invitationId) {
        if (invitee == null || invitationId == null || invitee.getServer() == null) return false;
        MinecraftServer server = invitee.getServer();
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        data.pruneExpiredInvitations(server.overworld().getGameTime());
        CompanionSavedData.Invitation invitation = data.getInvitation(invitationId);
        if (invitation == null || !invitee.getUUID().equals(invitation.inviteeId())
                || invitation.expiresAtGameTime() <= server.overworld().getGameTime()
                || !invitee.isAlive() || invitee.isSpectator()) return false;
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        if (invitation.ownershipTransfer()) {
            return acceptOwnershipTransfer(invitee, invitation, data, journal);
        }
        CompanionProfile previous = data.getProfile(invitation.companionId());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || !invitation.inviterId().equals(previous.getOwnerId())
                || previous.getRole(invitee.getUUID()) != null) return false;
        CompanionProfile candidate = previous.copy();
        if (!candidate.setAuthorizedMember(invitee.getUUID(), invitation.role())) return false;
        UUID operationId = UUID.randomUUID();
        try {
            append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
            data.putProfile(candidate);
            BodyguardEntity entity = findLoadedEntity(server, candidate.getActiveEntityId());
            if (entity != null) bindRuntimeState(entity, candidate);
            append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
            data.putProfile(candidate);
            data.removeInvitation(invitationId);
            writeSnapshotIfSafe(server, journal, data);
            invitee.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.access.invite.accepted"));
            ServerPlayer owner = server.getPlayerList().getPlayer(invitation.inviterId());
            if (owner != null) owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.access.member.joined", invitee.getGameProfile().getName()));
            return true;
        } catch (IOException failure) {
            candidate.markError();
            data.putProfile(candidate);
            LOGGER.error("Could not commit Companion access invitation; profile was locked for recovery.", failure);
            return false;
        }
    }

    private static boolean acceptOwnershipTransfer(ServerPlayer invitee,
                                                    CompanionSavedData.Invitation invitation,
                                                    CompanionSavedData data, CompanionJournal journal) {
        MinecraftServer server = invitee.getServer();
        CompanionProfile previous = data.getProfile(invitation.companionId());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || !invitation.inviterId().equals(previous.getOwnerId())
                || findProfileByOwner(data, invitee.getUUID()) != null) return false;
        BodyguardEntity entity = findLoadedEntity(server, previous.getActiveEntityId());
        if (entity == null || !entity.isAlive() || entity.level() != invitee.serverLevel()
                || !entity.getUUID().equals(previous.getActiveEntityId())
                || entity.getEntityGeneration() != previous.getEntityGeneration()
                || invitee.distanceToSqr(entity) > 128.0D * 128.0D) return false;

        CompanionProfile candidate = previous.copy();
        candidate.setOwnerId(invitee.getUUID());
        if (!candidate.setAuthorizedMember(invitation.inviterId(), CompanionRole.MANAGER)) return false;
        candidate.setMode(CompanionMode.FOLLOW_OWNER);
        candidate.setFollowTargetId(null);
        UUID operationId = UUID.randomUUID();
        try {
            append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
            data.putProfile(candidate);
            bindRuntimeState(entity, candidate);
            append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
            data.putProfile(candidate);
            data.removeInvitation(invitation.inviteId());
            writeSnapshotIfSafe(server, journal, data);
            invitee.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.access.transfer.accepted"));
            ServerPlayer formerOwner = server.getPlayerList().getPlayer(invitation.inviterId());
            if (formerOwner != null) formerOwner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.access.transfer.former_owner_manager"));
            return true;
        } catch (IOException failure) {
            candidate.markError();
            data.putProfile(candidate);
            LOGGER.error("Could not commit Companion ownership transfer; profile was locked for recovery.", failure);
            return false;
        }
    }

    public static boolean declineInvitation(ServerPlayer invitee, UUID invitationId) {
        if (invitee == null || invitationId == null || invitee.getServer() == null) return false;
        CompanionSavedData data = CompanionSavedData.get(invitee.serverLevel());
        CompanionSavedData.Invitation invitation = data.getInvitation(invitationId);
        if (invitation == null || !invitee.getUUID().equals(invitation.inviteeId())) return false;
        data.removeInvitation(invitationId);
        ServerPlayer owner = invitee.getServer().getPlayerList().getPlayer(invitation.inviterId());
        if (owner != null) owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                invitation.ownershipTransfer() ? "bodyguard_companion.access.transfer.declined"
                        : "bodyguard_companion.access.invite.declined",
                invitee.getGameProfile().getName()));
        return true;
    }

    public static boolean changeMemberRoleForOwner(ServerPlayer owner, UUID memberId, CompanionRole role) {
        if (owner == null || memberId == null || role == null || role == CompanionRole.OWNER
                || owner.getServer() == null) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByOwner(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || previous.getRole(memberId) == null || memberId.equals(owner.getUUID())) return false;
        CompanionProfile candidate = previous.copy();
        if (!candidate.setAuthorizedMember(memberId, role)) return false;
        return commitProfileMutation(server, data, journal, candidate);
    }

    public static boolean revokeMemberForOwner(ServerPlayer owner, UUID memberId) {
        if (owner == null || memberId == null || owner.getServer() == null) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = findProfileByOwner(data, owner.getUUID());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || previous.getRole(memberId) == null || memberId.equals(owner.getUUID())) return false;
        CompanionProfile candidate = previous.copy();
        if (!candidate.removeAuthorizedMember(memberId)) return false;
        data.getInvitations().stream().filter(invite ->
                invite.companionId().equals(candidate.getCompanionId())
                        && invite.inviteeId().equals(memberId))
                .forEach(invite -> data.removeInvitation(invite.inviteId()));
        return commitProfileMutation(server, data, journal, candidate);
    }


    private static boolean commitProfileMutation(MinecraftServer server, CompanionSavedData data,
                                                        CompanionJournal journal, CompanionProfile candidate) {
        UUID operationId = UUID.randomUUID();
        try {
            append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
            data.putProfile(candidate);
            BodyguardEntity entity = findLoadedEntity(server, candidate.getActiveEntityId());
            if (entity != null) bindRuntimeState(entity, candidate);
            append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
            data.putProfile(candidate);
            writeSnapshotIfSafe(server, journal, data);
            return true;
        } catch (IOException failure) {
            candidate.markError();
            data.putProfile(candidate);
            LOGGER.error("Could not commit Companion profile mutation; profile was locked for recovery.", failure);
            return false;
        }
    }

    /** Transfers the existing Companion to an online player who does not already own a profile. */
    /** Requests a two-step ownership transfer; the target must explicitly accept. */
    public static boolean transferOwnershipForOwner(ServerPlayer owner, ServerPlayer target) {
        if (owner == null || target == null || owner == target
                || owner.getServer() == null || owner.getServer() != target.getServer()
                || !owner.isAlive() || owner.isSpectator() || !target.isAlive() || target.isSpectator()
                || owner.serverLevel() != target.serverLevel()) return false;
        MinecraftServer server = owner.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile profile = findProfileByOwner(data, owner.getUUID());
        if (profile == null || profile.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || findProfileByOwner(data, target.getUUID()) != null) return false;
        BodyguardEntity entity = findLoadedEntity(server, profile.getActiveEntityId());
        if (entity == null || !entity.isAlive() || !isAuthoritativeOwner(owner, entity)
                || target.serverLevel() != entity.level()
                || target.distanceToSqr(entity) > 128.0D * 128.0D) return false;
        data.pruneExpiredInvitations(server.overworld().getGameTime());
        if (data.hasPendingInvitation(profile.getCompanionId(), target.getUUID())) return false;
        CompanionSavedData.Invitation invitation = new CompanionSavedData.Invitation(
                UUID.randomUUID(), profile.getCompanionId(), owner.getUUID(), target.getUUID(),
                CompanionRole.OWNER, true, server.overworld().getGameTime() + 6000L);
        if (!data.addInvitation(invitation)) return false;
        net.minecraft.network.chat.Component accept = net.minecraft.network.chat.Component
                .translatable("bodyguard_companion.access.transfer.accept", invitation.inviteId().toString())
                .withStyle(style -> style.withColor(net.minecraft.ChatFormatting.GREEN)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/bodyguard accept " + invitation.inviteId())));
        net.minecraft.network.chat.Component decline = net.minecraft.network.chat.Component
                .translatable("bodyguard_companion.access.transfer.decline", invitation.inviteId().toString())
                .withStyle(style -> style.withColor(net.minecraft.ChatFormatting.RED)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND,
                                "/bodyguard decline " + invitation.inviteId())));
        target.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.access.transfer.received", owner.getGameProfile().getName()));
        target.sendSystemMessage(accept);
        target.sendSystemMessage(decline);
        owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.access.transfer.sent", target.getGameProfile().getName()));
        return true;
    }

    private static CompanionProfile findProfileByManager(CompanionSavedData data, UUID playerId) {
        if (data == null || playerId == null) return null;
        for (CompanionProfile profile : data.getProfiles()) {
            CompanionRole role = profile.getRole(playerId);
            if (role != null && role.canManage()
                    && profile.getLifecycleState() != CompanionLifecycleState.DEAD) return profile;
        }
        return null;
    }

    private static CompanionProfile findProfileByEveryday(CompanionSavedData data, UUID playerId) {
        if (data == null || playerId == null) return null;
        for (CompanionProfile profile : data.getProfiles()) {
            CompanionRole role = profile.getRole(playerId);
            if (role != null && role.canUseEverydayCommands()
                    && profile.getLifecycleState() == CompanionLifecycleState.ACTIVE) return profile;
        }
        return null;
    }

    public static CompanionRole getAuthorizedRole(ServerPlayer player, BodyguardEntity entity) {
        if (player == null || entity == null || player.getServer() == null
                || entity.level().isClientSide || player.getServer() != entity.level().getServer()
                || player.level() != entity.level() || entity.getCompanionId() == null) return null;
        CompanionProfile profile = CompanionSavedData.get(player.serverLevel()).getProfile(entity.getCompanionId());
        if (profile == null || profile.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || !entity.getUUID().equals(profile.getActiveEntityId())
                || entity.getEntityGeneration() != profile.getEntityGeneration()) return null;
        return profile.getRole(player.getUUID());
    }

    public static boolean isAuthorizedManager(ServerPlayer player, BodyguardEntity entity) {
        CompanionRole role = getAuthorizedRole(player, entity);
        return role != null && role.canManage();
    }

    public static boolean canAccessInventory(ServerPlayer player, BodyguardEntity entity) {
        CompanionRole role = getAuthorizedRole(player, entity);
        // The current menu exposes mutable storage/equipment slots. Keep that
        // capability limited to the owner and Managers until a read-only view exists.
        return role != null && role.canManage();
    }

    public static boolean canPerformCompanionAction(ServerPlayer player, BodyguardEntity entity,
                                                      String action, String value) {
        CompanionRole role = getAuthorizedRole(player, entity);
        if (role == null || action == null) return false;
        if (role == CompanionRole.OWNER) {
            return switch (action) {
                case "open_inventory", "sort_inventory", "mode", "stop", "work", "queue_work", "unequip", "rename", "rename_reset",
                        "skin_reset", "skin_owner", "find_biome", "find_structure", "collect_item", "search_item",
                        "skin_player", "follow_player", "food_policy", "follow_distance", "work_radius",
                        "transfer_owner", "invite_member", "member_role", "revoke_member", "talk",
                        "explore_start", "explore_pause", "explore_resume", "explore_stop" -> true;
                default -> false;
            };
        }
        if (role == CompanionRole.MANAGER) {
            return switch (action) {
                case "open_inventory", "sort_inventory", "mode", "stop", "work", "queue_work", "unequip", "rename", "rename_reset",
                        "skin_reset", "skin_owner", "collect_item", "skin_player", "follow_player",
                        "food_policy", "follow_distance", "work_radius", "talk",
                        "find_biome", "find_structure", "search_item",
                        "explore_start", "explore_pause", "explore_resume", "explore_stop" -> true;
                default -> false;
            };
        }
        if (role == CompanionRole.MEMBER) {
            if ("talk".equals(action)) return true;
            if ("mode".equals(action)) {
                String mode = value == null ? "" : value.toUpperCase(java.util.Locale.ROOT);
                return mode.equals("FOLLOW_OWNER") || mode.equals("STAY_GUARD");
            }
        }
        return false;
    }

    private static CompanionProfile getAuthorizedProfile(ServerPlayer player, BodyguardEntity entity) {
        if (player == null || entity == null || entity.getCompanionId() == null
                || player.getServer() == null || entity.level().isClientSide
                || player.getServer() != entity.level().getServer()
                || player.serverLevel() != entity.level()) return null;
        CompanionProfile profile = CompanionSavedData.get(player.getServer().overworld())
                .getProfile(entity.getCompanionId());
        if (profile == null || profile.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || !entity.getUUID().equals(profile.getActiveEntityId())
                || entity.getEntityGeneration() != profile.getEntityGeneration()) return null;
        return profile.getRole(player.getUUID()) == null ? null : profile;
    }

    private static CompanionProfile getAuthorizedManagerProfile(ServerPlayer player, BodyguardEntity entity) {
        CompanionProfile profile = getAuthorizedProfile(player, entity);
        CompanionRole role = profile == null ? null : profile.getRole(player.getUUID());
        return role != null && role.canManage() ? profile : null;
    }

    /** Every GUI action resolves the exact entity UUID/generation supplied by the packet. */
    public static boolean setModeForCompanion(ServerPlayer player, BodyguardEntity entity, CompanionMode mode) {
        if (player == null || player.getServer() == null || mode == null) return false;
        CompanionProfile previous = getAuthorizedProfile(player, entity);
        if (previous == null) return false;
        CompanionRole role = previous.getRole(player.getUUID());
        if (role == CompanionRole.MEMBER && mode != CompanionMode.FOLLOW_OWNER
                && mode != CompanionMode.STAY_GUARD) return false;
        if (mode == CompanionMode.FOLLOW_PLAYER) {
            UUID followTarget = previous.getFollowTargetId();
            if (followTarget == null
                    || (!followTarget.equals(previous.getOwnerId()) && previous.getRole(followTarget) == null)) return false;
        }
        CompanionProfile candidate = previous.copy();
        candidate.setMode(mode);
        if (mode != CompanionMode.STAY_GUARD) {
            candidate.setWorkOrder(CompanionWorkOrder.NONE);
            candidate.clearQueuedWorkOrders();
        }
        CompanionSavedData data = CompanionSavedData.get(player.getServer().overworld());
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(), data, journal, candidate);
    }

    public static boolean setWorkOrderForCompanion(ServerPlayer player, BodyguardEntity entity,
                                                     CompanionWorkOrder order) {
        if (player == null || player.getServer() == null || order == null) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionProfile candidate = previous.copy();
        // Direct selection replaces the active plan and any stale queued steps.
        // Queue mode is handled separately by queueWorkOrderForCompanion().
        candidate.clearQueuedWorkOrders();
        candidate.setWorkOrder(order);
        candidate.setMode(order == CompanionWorkOrder.NONE ? CompanionMode.FOLLOW_OWNER : CompanionMode.STAY_GUARD);
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    /**
     * Emergency task cancellation. This deliberately parks the Companion in
     * STAY_GUARD instead of switching it back to FOLLOW_OWNER, so pressing STOP
     * really releases movement/work goals while leaving defensive behavior active.
     */
    public static boolean stopWorkOrderForCompanion(ServerPlayer player, BodyguardEntity entity) {
        if (player == null || player.getServer() == null) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setWorkOrder(CompanionWorkOrder.NONE);
        candidate.clearQueuedWorkOrders();
        candidate.setMode(CompanionMode.STAY_GUARD);
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    /** Adds a validated work order to the bounded persistent queue. */
    public static boolean queueWorkOrderForCompanion(ServerPlayer player, BodyguardEntity entity,
                                                       CompanionWorkOrder order) {
        if (player == null || player.getServer() == null || order == null
                || order == CompanionWorkOrder.NONE) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionProfile candidate = previous.copy();
        if (candidate.getWorkOrder() == CompanionWorkOrder.NONE) {
            candidate.setWorkOrder(order);
            candidate.setMode(CompanionMode.STAY_GUARD);
        } else if (!candidate.enqueueWorkOrder(order)) {
            return false;
        }
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    /** Advances to the next queued order for the exact active entity generation. */
    public static boolean advanceWorkOrderForCompanion(BodyguardEntity entity) {
        if (entity == null || entity.level().isClientSide || entity.getCompanionId() == null) return false;
        MinecraftServer server = entity.level().getServer();
        if (server == null) return false;
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = data.getProfile(entity.getCompanionId());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || !entity.getUUID().equals(previous.getActiveEntityId())
                || entity.getEntityGeneration() != previous.getEntityGeneration()
                || previous.getQueuedWorkOrders().isEmpty()) return false;
        CompanionProfile candidate = previous.copy();
        CompanionWorkOrder next = candidate.pollQueuedWorkOrder();
        if (next == null) return false;
        candidate.setWorkOrder(next);
        candidate.setMode(CompanionMode.STAY_GUARD);
        return commitProfileMutation(server, data, journal, candidate);
    }

    /**
     * Sorts only the Companion's 27 storage slots. Exact entity identity and
     * OWNER/MANAGER authorization are revalidated on the server thread.
     */
    public static boolean sortInventoryForCompanion(ServerPlayer player, BodyguardEntity entity) {
        if (player == null || entity == null || player.getServer() == null
                || entity.level().isClientSide || player.getServer() != entity.level().getServer()
                || player.serverLevel() != entity.level() || player.distanceToSqr(entity) > 64.0D) {
            return false;
        }
        if (getAuthorizedManagerProfile(player, entity) == null) return false;
        int freedSlots = CompanionInventorySorter.sortAndCompact(entity.getInventory());
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.inventory.sorted", freedSlots));
        return true;
    }

    /** Completes a one-shot build order only for the active Companion generation. */
    public static boolean completeWorkOrderForCompanion(BodyguardEntity entity) {
        if (entity == null || entity.level().isClientSide || entity.getCompanionId() == null) return false;
        MinecraftServer server = entity.level().getServer();
        if (server == null) return false;
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return false;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = data.getProfile(entity.getCompanionId());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || !entity.getUUID().equals(previous.getActiveEntityId())
                || entity.getEntityGeneration() != previous.getEntityGeneration()
                || (previous.getWorkOrder() != CompanionWorkOrder.BUILD_PLATFORM
                && previous.getWorkOrder() != CompanionWorkOrder.BUILD_WALL)) return false;
        CompanionProfile candidate = previous.copy();
        CompanionWorkOrder next = candidate.pollQueuedWorkOrder();
        candidate.setWorkOrder(next == null ? CompanionWorkOrder.NONE : next);
        candidate.setMode(next == null ? CompanionMode.FOLLOW_OWNER : CompanionMode.STAY_GUARD);
        return commitProfileMutation(server, data, journal, candidate);
    }

    public static boolean setDisplayNameForCompanion(ServerPlayer player, BodyguardEntity entity, String displayName) {
        if (player == null || player.getServer() == null || !CompanionProfile.isValidDisplayName(displayName)) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionProfile candidate = previous.copy();
        try { candidate.setDisplayName(displayName); }
        catch (IllegalArgumentException invalid) { return false; }
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    public static boolean setSkinSourceForCompanion(ServerPlayer player, BodyguardEntity entity, UUID skinSourceId) {
        if (player == null || player.getServer() == null) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setSkinSourceId(skinSourceId);
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    public static boolean setFollowTargetForCompanion(ServerPlayer player, BodyguardEntity entity,
                                                       ServerPlayer target) {
        if (player == null || target == null || player.getServer() == null
                || player.getServer() != target.getServer()
                || player.serverLevel() != target.serverLevel()
                || !player.isAlive() || player.isSpectator()
                || !target.isAlive() || target.isSpectator()) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null || (!target.getUUID().equals(previous.getOwnerId())
                && previous.getRole(target.getUUID()) == null)) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setFollowTargetId(target.getUUID());
        candidate.setWorkOrder(CompanionWorkOrder.NONE);
        candidate.clearQueuedWorkOrders();
        candidate.setMode(CompanionMode.FOLLOW_PLAYER);
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    public static boolean setFoodPolicyForCompanion(ServerPlayer player, BodyguardEntity entity,
                                                     CompanionFoodPolicy policy) {
        if (player == null || player.getServer() == null || policy == null) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setFoodPolicy(policy);
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    public static boolean setFollowDistanceForCompanion(ServerPlayer player, BodyguardEntity entity, int distance) {
        if (player == null || player.getServer() == null || distance < 3 || distance > 128) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setFollowDistance(distance);
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    public static boolean setWorkRadiusForCompanion(ServerPlayer player, BodyguardEntity entity, int radius) {
        if (player == null || player.getServer() == null || radius < 4 || radius > 16) return false;
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionProfile candidate = previous.copy();
        try { candidate.setWorkRadius(radius); }
        catch (IllegalArgumentException invalid) { return false; }
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    private static ResourceLocation resolveItemId(ServerPlayer player, String rawInput) {
        String input = rawInput == null ? "" : rawInput.strip().toLowerCase(Locale.ROOT);
        if (input.isBlank()) return null;
        var registry = player.serverLevel().registryAccess().registryOrThrow(Registries.ITEM);
        ResourceLocation exact = ResourceLocation.tryParse(input);
        if (exact != null && registry.getOptional(exact).isPresent()) return exact;

        String query = input.startsWith("minecraft:") ? input.substring("minecraft:".length())
                : input.contains(":") ? input.substring(input.indexOf(':') + 1) : input;
        query = normalizeSearchName(query);
        ResourceLocation best = null;
        int bestDistance = Integer.MAX_VALUE;
        int secondDistance = Integer.MAX_VALUE;
        for (ResourceLocation candidate : registry.keySet()) {
            String path = normalizeSearchName(candidate.getPath());
            if (path.equals(query)) return candidate;
            if (path.contains(query) || query.contains(path)) {
                int distance = Math.abs(path.length() - query.length());
                if (distance < bestDistance) {
                    secondDistance = bestDistance;
                    bestDistance = distance;
                    best = candidate;
                } else if (distance < secondDistance) secondDistance = distance;
                continue;
            }
            int distance = editDistance(query, path);
            if (distance < bestDistance) {
                secondDistance = bestDistance;
                bestDistance = distance;
                best = candidate;
            } else if (distance < secondDistance) secondDistance = distance;
        }
        int allowedDistance = Math.max(2, Math.min(4, query.length() / 3));
        if (best == null || bestDistance > allowedDistance
                || (bestDistance == secondDistance && bestDistance > 0)) return null;
        return best;
    }

    private static String normalizeSearchName(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static int editDistance(String left, String right) {
        int[] previous = new int[right.length() + 1];
        for (int j = 0; j <= right.length(); j++) previous[j] = j;
        for (int i = 1; i <= left.length(); i++) {
            int[] current = new int[right.length() + 1];
            current[0] = i;
            for (int j = 1; j <= right.length(); j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1),
                        previous[j - 1] + cost);
            }
            previous = current;
        }
        return previous[right.length()];
    }

    public static boolean setPickupItemForCompanion(ServerPlayer player, BodyguardEntity entity, String rawItemId) {
        if (player == null || player.getServer() == null || rawItemId == null) return false;
        ResourceLocation itemId = resolveItemId(player, rawItemId);
        if (itemId == null) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.item.not_found", rawItemId.strip()));
            return false;
        }
        ResourceLocation requestedId = ResourceLocation.tryParse(rawItemId.strip());
        if (requestedId == null || !requestedId.equals(itemId)) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.item.matched", rawItemId.strip(), itemId));
        }
        CompanionProfile previous = getAuthorizedManagerProfile(player, entity);
        if (previous == null) return false;
        CompanionProfile candidate = previous.copy();
        candidate.setWorkOrder(CompanionWorkOrder.COLLECT_ITEMS);
        candidate.setPickupItemId(itemId.toString());
        candidate.clearQueuedWorkOrders();
        candidate.setMode(CompanionMode.STAY_GUARD);
        CompanionJournal journal = JOURNALS.get(player.getServer());
        if (journal == null || journal.isReadOnly()) return false;
        return commitProfileMutation(player.getServer(),
                CompanionSavedData.get(player.getServer().overworld()), journal, candidate);
    }

    public static boolean unequipForCompanion(ServerPlayer player, BodyguardEntity entity,
                                               net.minecraft.world.entity.EquipmentSlot slot) {
        if (player == null || player.getServer() == null || slot == null
                || slot == net.minecraft.world.entity.EquipmentSlot.OFFHAND) return false;
        if (getAuthorizedManagerProfile(player, entity) == null) return false;
        net.minecraft.world.item.ItemStack equipped = entity.getItemBySlot(slot);
        if (equipped.isEmpty()) return false;
        net.minecraft.world.item.ItemStack returned = equipped.copy();
        entity.setItemSlot(slot, net.minecraft.world.item.ItemStack.EMPTY);
        if (!player.getInventory().add(returned)) player.drop(returned, false);
        return true;
    }

    public static boolean isAuthoritativeOwner(ServerPlayer player, BodyguardEntity entity) {
        if (player == null || entity == null || entity.getCompanionId() == null
                || player.getServer() == null || entity.level().isClientSide) return false;
        CompanionProfile profile = CompanionSavedData.get(player.serverLevel())
                .getProfile(entity.getCompanionId());
        return profile != null
                && profile.getLifecycleState() == CompanionLifecycleState.ACTIVE
                && player.getUUID().equals(profile.getOwnerId())
                && entity.getUUID().equals(profile.getActiveEntityId())
                && entity.getEntityGeneration() == profile.getEntityGeneration();
    }

    public static void reconcileEntityOnJoin(BodyguardEntity entity, ServerLevel level) {
        if (!JOURNALS.containsKey(level.getServer()) || entity.getCompanionId() == null) return;
        CompanionProfile profile = CompanionSavedData.get(level).getProfile(entity.getCompanionId());
        if (profile == null || profile.getLifecycleState() == CompanionLifecycleState.PARKED
                || profile.getLifecycleState() == CompanionLifecycleState.PARKING
                || profile.getLifecycleState() == CompanionLifecycleState.DEAD
                || profile.getLifecycleState() == CompanionLifecycleState.ERROR
                || profile.getLifecycleState() == CompanionLifecycleState.CREATING
                   && !entity.getUUID().equals(profile.getActiveEntityId())
                || profile.getEntityGeneration() != entity.getEntityGeneration()
                || !entity.getUUID().equals(profile.getActiveEntityId())
                || profile.getOwnerId() == null) {
            entity.discard();
            return;
        }
        bindRuntimeState(entity, profile);
        String currentDimension = level.dimension().location().toString();
        if (!currentDimension.equals(profile.getDimension())
                || Math.abs(profile.getLastX() - entity.getX()) >= 0.01D
                || Math.abs(profile.getLastY() - entity.getY()) >= 0.01D
                || Math.abs(profile.getLastZ() - entity.getZ()) >= 0.01D) {
            // Chunk/entity loads can reveal a newer position than the last
            // confirmed unload record (for example after a dimension transfer).
            recordCompanionLocation(entity, level);
        }
    }

    private static long restoreLatestSnapshot(CompanionSavedData savedData,
                                               CompanionSnapshotStore store,
                                               CompanionJournal journal) throws IOException {
        var loaded = store.loadLatest();
        if (loaded.isEmpty()) return 0L;
        long covered = loaded.get().coveredSequence();
        if (covered >= journal.nextSequence())
            throw new IOException("Companion snapshot references journal sequence not present in the journal");
        for (LifecycleSnapshotCodec.Snapshot snapshot :
                CompanionStateSnapshotCodec.decode(loaded.get().payload())) {
            CompanionProfile existing = savedData.getProfile(snapshot.companionId());
            CompanionProfile restored = existing == null
                    ? new CompanionProfile(snapshot.companionId(), snapshot.ownerId()) : existing.copy();
            restored.applySnapshot(snapshot, existing == null);
            savedData.putProfile(restored);
        }
        return covered;
    }

    private static void replayJournal(MinecraftServer server, CompanionJournal journal,
                                      long coveredSequence) throws IOException {
        Map<UUID, CompanionJournal.JournalRecord> prepares = new LinkedHashMap<>();
        Map<UUID, CompanionJournal.JournalRecord> commits = new HashMap<>();
        Map<UUID, CompanionJournal.JournalRecord> aborts = new HashMap<>();
        for (CompanionJournal.JournalRecord record : journal.records()) {
            if (record.sequence() <= coveredSequence) continue;
            switch (record.type()) {
                case PREPARE -> prepares.put(record.operationId(), record);
                case COMMIT -> commits.put(record.operationId(), record);
                case ABORT -> aborts.put(record.operationId(), record);
                default -> { }
            }
        }

        CompanionSavedData savedData = CompanionSavedData.get(server.overworld());
        List<CompanionJournal.JournalRecord> ordered = new ArrayList<>(prepares.values());
        ordered.sort(Comparator.comparingLong(CompanionJournal.JournalRecord::sequence));
        for (CompanionJournal.JournalRecord prepare : ordered) {
            CompanionJournal.JournalRecord aborted = aborts.get(prepare.operationId());
            if (aborted != null) {
                if (aborted.payload().length == 0) {
                    savedData.removeProfile(prepare.companionId());
                } else {
                    LifecycleSnapshotCodec.Snapshot rollback =
                            LifecycleSnapshotCodec.decode(aborted.payload());
                    CompanionProfile existing = savedData.getProfile(rollback.companionId());
                    CompanionProfile restored = existing == null
                            ? new CompanionProfile(rollback.companionId(), rollback.ownerId()) : existing.copy();
                    restored.applySnapshot(rollback, existing == null);
                    savedData.putProfile(restored);
                }
                continue;
            }
            CompanionJournal.JournalRecord committed = commits.get(prepare.operationId());
            LifecycleSnapshotCodec.Snapshot snapshot = LifecycleSnapshotCodec.decode(
                    committed == null ? prepare.payload() : committed.payload());
            CompanionProfile existing = savedData.getProfile(snapshot.companionId());
            CompanionProfile recovered = existing == null
                    ? new CompanionProfile(snapshot.companionId(), snapshot.ownerId()) : existing.copy();
            recovered.applySnapshot(snapshot, existing == null);
            if (committed == null) recovered.markError();
            savedData.putProfile(recovered);
        }
    }

    private static void writeSnapshotIfSafe(MinecraftServer server, CompanionJournal journal,
                                            CompanionSavedData savedData) {
        CompanionSnapshotStore store = SNAPSHOTS.get(server);
        if (store == null || journal.hasUnresolvedTransactions()) return;
        try {
            List<CompanionProfile> eligible = new ArrayList<>();
            for (CompanionProfile profile : savedData.getProfiles()) {
                if (profile.getOwnerId() != null) eligible.add(profile);
                else LOGGER.warn("Skipping ownerless legacy Companion {} in compact snapshot.",
                        profile.getCompanionId());
            }
            byte[] payload = CompanionStateSnapshotCodec.encode(eligible);
            long coveredSequence = journal.nextSequence() - 1L;
            store.write(new CompanionSnapshotStore.Snapshot(coveredSequence, payload));
        } catch (IOException failure) {
            // The journal is still authoritative; a failed snapshot never
            // blocks an already-committed lifecycle transition or deletes logs.
            LOGGER.error("Companion snapshot could not be written; journal retained for replay.", failure);
        }
    }

    private static void persistLoadedCompanionLocations(MinecraftServer server) {
        if (server == null || !JOURNALS.containsKey(server)) return;
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof BodyguardEntity companion) {
                    recordCompanionLocation(companion, level);
                }
            }
        }
    }

    private static void reconcileLoadedEntities(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            CompanionSavedData data = CompanionSavedData.get(level);
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof BodyguardEntity companion) {
                    reconcileEntityOnJoin(companion, level);
                }
            }
        }
    }

    private static void append(CompanionJournal journal, CompanionJournal.RecordType type,
                               UUID operationId, CompanionProfile profile) throws IOException {
        byte[] payload = LifecycleSnapshotCodec.encode(profile.toSnapshot());
        journal.append(type, operationId, profile.getCompanionId(),
                profile.getEntityGeneration(), payload);
    }

    private static CompanionProfile findProfileByOwner(CompanionSavedData data, UUID ownerId) {
        for (CompanionProfile profile : data.getProfiles()) {
            if (ownerId.equals(profile.getOwnerId())) return profile;
        }
        return null;
    }

    private static BodyguardEntity findLoadedEntity(MinecraftServer server, UUID entityId) {
        if (server == null || entityId == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(entityId);
            if (entity instanceof BodyguardEntity companion) return companion;
        }
        return null;
    }

    private static void bindRuntimeState(BodyguardEntity entity, CompanionProfile profile) {
        entity.setCompanionIdentity(profile.getCompanionId(), profile.getOwnerId(),
                profile.getEntityGeneration());
        entity.setMode(profile.getMode());
        entity.setFollowTargetId(profile.getFollowTargetId());
        entity.setSkinSourceId(profile.getSkinSourceId());
        entity.setFollowDistance(profile.getFollowDistance());
        entity.setWorkRadius(profile.getWorkRadius());
        entity.setWorkOrder(profile.getWorkOrder());
        entity.setQueuedWorkCount(profile.getQueuedWorkOrders().size());
        entity.setPickupItemId(profile.getPickupItemId());
        entity.setFoodPolicy(profile.getFoodPolicy());
        entity.setAuthorizedMembers(profile.getAuthorizedMembers());
        entity.setCustomName(net.minecraft.network.chat.Component.literal(profile.getDisplayName()));
        entity.setCustomNameVisible(true);
    }

    /**
     * Uses the same full-volume, loaded-chunk-only resolver for follow recovery.
     * A failed search restores the Companion's original position.
     */
    /**
     * Persists the last known position before a live Companion leaves its level.
     * This lets a whistle resolve the correct entity chunk after it unloads.
     */
    public static void recordCompanionLocation(BodyguardEntity entity, ServerLevel level) {
        if (entity == null || level == null || level.isClientSide || entity.getCompanionId() == null
                || level.getServer() == null) return;
        MinecraftServer server = level.getServer();
        CompanionJournal journal = JOURNALS.get(server);
        if (journal == null || journal.isReadOnly()) return;
        CompanionSavedData data = CompanionSavedData.get(server.overworld());
        CompanionProfile previous = data.getProfile(entity.getCompanionId());
        if (previous == null || previous.getLifecycleState() != CompanionLifecycleState.ACTIVE
                || !entity.getUUID().equals(previous.getActiveEntityId())
                || entity.getEntityGeneration() != previous.getEntityGeneration()
                || !entity.getCompanionId().equals(previous.getCompanionId())) return;

        String dimension = level.dimension().location().toString();
        if (dimension.equals(previous.getDimension())
                && Math.abs(previous.getLastX() - entity.getX()) < 0.01D
                && Math.abs(previous.getLastY() - entity.getY()) < 0.01D
                && Math.abs(previous.getLastZ() - entity.getZ()) < 0.01D) return;

        CompanionProfile candidate = previous.copy();
        candidate.setLastLocation(dimension, entity.getX(), entity.getY(), entity.getZ());
        candidate.setLoadout(entity.saveLoadout());
        UUID operationId = UUID.randomUUID();
        boolean prepared = false;
        try {
            append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate);
            prepared = true;
            data.putProfile(candidate);
            append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate);
            data.putProfile(candidate);
            writeSnapshotIfSafe(server, journal, data);
        } catch (IOException failure) {
            // A failed PREPARE is only a skipped location refresh; a failed COMMIT
            // is ambiguous and must lock the profile until journal recovery.
            if (prepared) {
                candidate.markError();
                data.putProfile(candidate);
            }
            LOGGER.error("Could not durably record the Companion's last location.", failure);
        }
    }

    private static BodyguardEntity findActiveEntityForRecall(MinecraftServer server, CompanionProfile profile) {
        if (server == null || profile == null || profile.getActiveEntityId() == null) return null;
        BodyguardEntity loaded = findLoadedEntity(server, profile.getActiveEntityId());
        if (loaded != null) return loaded;

        ResourceLocation dimensionId = ResourceLocation.tryParse(profile.getDimension());
        if (dimensionId == null) return null;
        ServerLevel entityLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimensionId));
        if (entityLevel == null) return null;
        BlockPos lastPosition = BlockPos.containing(profile.getLastX(), profile.getLastY(), profile.getLastZ());
        if (!entityLevel.getWorldBorder().isWithinBounds(lastPosition)) return null;

        // Load the last confirmed FULL chunk, then verify identity before returning.
        entityLevel.getChunkSource().getChunk(
                lastPosition.getX() >> 4, lastPosition.getZ() >> 4, ChunkStatus.FULL, true);
        Entity entity = entityLevel.getEntity(profile.getActiveEntityId());
        if (!(entity instanceof BodyguardEntity companion)
                || !companion.isAlive()
                || !profile.getCompanionId().equals(companion.getCompanionId())
                || !profile.getOwnerId().equals(companion.getOwnerId())
                || companion.getEntityGeneration() != profile.getEntityGeneration()) return null;
        return companion;
    }

    /**
     * The whistle activates a missing/parked Companion or recalls the current one.
     * DEAD generations still require a Hiring Contract; ERROR profiles stay locked.
     */
    public static boolean recallForOwner(ServerPlayer owner) {
        if (owner == null || owner.getServer() == null || !owner.isAlive() || owner.isSpectator()) return false;
        CompanionProfile profile = findProfileByOwner(
                CompanionSavedData.get(owner.getServer().overworld()), owner.getUUID());
        if (profile != null && profile.getLifecycleState() != CompanionLifecycleState.ACTIVE
                && profile.getLifecycleState() != CompanionLifecycleState.PARKED) return false;

        BodyguardEntity companion = ensureActiveForOwner(owner);
        if (companion == null || !companion.isAlive()
                || !owner.getUUID().equals(companion.getOwnerId())
                || companion.level() != owner.serverLevel()) return false;
        return trySafeRecall(owner, companion);
    }

    /**
     * Instantly place the Companion at the owner's position. This intentionally
     * performs no block, floor, collision-volume, or nearby-area scan.
     */
    public static boolean trySafeRecall(ServerPlayer destination, BodyguardEntity companion) {
        if (destination == null || companion == null || destination.getServer() == null
                || !destination.isAlive() || destination.isSpectator()
                || destination.serverLevel() != companion.level()
                || companion.level().isClientSide) return false;

        companion.getNavigation().stop();
        companion.setDeltaMovement(0.0D, 0.0D, 0.0D);
        companion.moveTo(destination.getX(), destination.getY(), destination.getZ(),
                destination.getYRot(), 0.0F);
        return true;
    }

    /**
     * Recovery is permitted only after the exact recorded FULL chunk has loaded
     * and the active UUID is confirmed absent. If the dimension, border or chunk
     * cannot be resolved, fail closed rather than risk creating a duplicate.
     */
    private static boolean isRecordedActiveEntityMissing(MinecraftServer server, CompanionProfile profile) {
        if (server == null || profile == null || profile.getActiveEntityId() == null) return false;
        ResourceLocation dimensionId = ResourceLocation.tryParse(profile.getDimension());
        if (dimensionId == null) return false;
        ServerLevel entityLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimensionId));
        if (entityLevel == null) return false;
        BlockPos lastPosition = BlockPos.containing(profile.getLastX(), profile.getLastY(), profile.getLastZ());
        if (!entityLevel.getWorldBorder().isWithinBounds(lastPosition)) return false;
        var recordedChunk = entityLevel.getChunkSource().getChunk(
                lastPosition.getX() >> 4, lastPosition.getZ() >> 4, ChunkStatus.FULL, true);
        return recordedChunk != null && entityLevel.getEntity(profile.getActiveEntityId()) == null;
    }

}
