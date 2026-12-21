package com.konthaikoi.bodyguard.service;

import com.konthaikoi.bodyguard.data.CompanionExplorationSavedData;
import com.konthaikoi.bodyguard.data.CompanionExplorationSavedData.Plan;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionSavedData;
import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
import com.konthaikoi.bodyguard.entity.ai.CompanionItemPickup;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ChunkPos;

/** Saved square-spiral exploration using only current and next chunk tickets. */
public final class CompanionExplorationService {
    private record TicketLease(ServerLevel level, Set<ChunkPos> chunks) {}

    private static final TicketType<UUID> EXPLORATION_TICKET =
            TicketType.create("bodyguard_companion_explore", Comparator.<UUID>naturalOrder());
    private static final Map<UUID, TicketLease> ACTIVE_TICKETS = new ConcurrentHashMap<>();
    private static final int MAX_ITEMS_COLLECTED_PER_CHUNK = 32;

    private CompanionExplorationService() {}

    public static boolean start(ServerPlayer owner, BodyguardEntity companion, int totalChunks) {
        if (!isAuthorized(owner, companion)) return false;
        if (totalChunks < 1 || totalChunks > CompanionExplorationSavedData.MAX_SCAN_CHUNKS) {
            owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.explore.invalid_count",
                    CompanionExplorationSavedData.MAX_SCAN_CHUNKS));
            return false;
        }
        releaseAllTickets(companion);
        ServerLevel level = owner.serverLevel();
        boolean started = CompanionExplorationSavedData.get(level).beginPlan(
                companion.getCompanionId(), owner.getUUID(), companion.getEntityGeneration(),
                level.dimension().location().toString(),
                companion.chunkPosition().x, companion.chunkPosition().z, totalChunks);
        if (!started) return false;
        companion.getNavigation().stop();
        syncEntity(companion);
        owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.explore.started", totalChunks));
        return true;
    }

    /**
     * Starts a saved route to a search result. Long distances are traversed one
     * adjacent chunk at a time, so only the current and next chunk need tickets.
     */
    public static boolean startTarget(ServerPlayer owner, BodyguardEntity companion,
                                      net.minecraft.core.BlockPos target) {
        if (!isAuthorized(owner, companion) || target == null
                || !owner.serverLevel().getWorldBorder().isWithinBounds(target)) return false;
        ServerLevel level = owner.serverLevel();
        ChunkPos origin = companion.chunkPosition();
        ChunkPos destination = new ChunkPos(target);
        long distance = Math.abs((long) destination.x - origin.x)
                + Math.abs((long) destination.z - origin.z);
        int estimatedChunks = (int) Math.max(1L,
                Math.min(CompanionExplorationSavedData.MAX_SCAN_CHUNKS, distance + 1L));
        releaseAllTickets(companion);
        boolean started = CompanionExplorationSavedData.get(level).beginTargetPlan(
                companion.getCompanionId(), owner.getUUID(), companion.getEntityGeneration(),
                level.dimension().location().toString(), origin.x, origin.z, estimatedChunks,
                target.getX(), target.getY(), target.getZ());
        if (!started) return false;
        companion.getNavigation().stop();
        syncEntity(companion);
        owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.search.target.travel_started",
                target.getX(), target.getY(), target.getZ()));
        return true;
    }

    /**
     * Selects a requested dropped-item type and starts a bounded 10,000-chunk
     * spiral search. Only the current and next route chunks are ticketed.
     */
    public static boolean startItemSearch(ServerPlayer owner, BodyguardEntity companion, String itemId) {
        if (!isAuthorized(owner, companion) || itemId == null || itemId.isBlank()) return false;
        if (!start(owner, companion, CompanionExplorationSavedData.MAX_SCAN_CHUNKS)) return false;
        if (!CompanionLifecycleService.setPickupItemForCompanion(owner, companion, itemId)) {
            // Do not leave a route running if the requested item could not be resolved.
            CompanionExplorationSavedData.get(owner.serverLevel()).stopPlan(companion.getCompanionId());
            companion.getNavigation().stop();
            releaseAllTickets(companion);
            syncEntity(companion);
            return false;
        }
        net.minecraft.resources.ResourceLocation selectedId =
                net.minecraft.resources.ResourceLocation.tryParse(companion.getPickupItemId());
        net.minecraft.world.item.Item selectedItem = selectedId == null
                ? net.minecraft.world.item.Items.AIR
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(selectedId);
        net.minecraft.network.chat.Component selectedName =
                net.minecraft.network.chat.Component.translatable(selectedItem.getDescriptionId());
        owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.explore.item_search_started", selectedName,
                CompanionExplorationSavedData.MAX_SCAN_CHUNKS));
        return true;
    }

    public static boolean pause(ServerPlayer owner, BodyguardEntity companion) {
        if (!isAuthorized(owner, companion)
                || !CompanionExplorationSavedData.get(owner.serverLevel())
                        .setPaused(companion.getCompanionId(), true)) return false;
        companion.getNavigation().stop();
        releaseAllTickets(companion);
        syncEntity(companion);
        owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.explore.paused"));
        return true;
    }

    public static boolean resume(ServerPlayer owner, BodyguardEntity companion) {
        if (!isAuthorized(owner, companion)
                || !CompanionExplorationSavedData.get(owner.serverLevel())
                        .setPaused(companion.getCompanionId(), false)) return false;
        syncEntity(companion);
        owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.explore.resumed"));
        return true;
    }

    public static boolean stop(ServerPlayer owner, BodyguardEntity companion) {
        if (!isAuthorized(owner, companion)) return false;
        boolean stopped = CompanionExplorationSavedData.get(owner.serverLevel())
                .stopPlan(companion.getCompanionId());
        companion.getNavigation().stop();
        releaseAllTickets(companion);
        syncEntity(companion);
        if (stopped) owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.explore.stopped"));
        return stopped;
    }

    public static void stopForEntity(BodyguardEntity companion) {
        if (companion == null || companion.getCompanionId() == null
                || !(companion.level() instanceof ServerLevel level)) return;
        CompanionExplorationSavedData.get(level).stopPlan(companion.getCompanionId());
        companion.getNavigation().stop();
        releaseAllTickets(companion);
        syncEntity(companion);
    }

    public static void stopForOwner(ServerPlayer owner) {
        if (owner == null || owner.getServer() == null) return;
        CompanionSavedData profiles = CompanionSavedData.get(owner.getServer().overworld());
        for (CompanionProfile profile : profiles.getProfiles()) {
            if (!owner.getUUID().equals(profile.getOwnerId())) continue;
            CompanionExplorationSavedData.get(owner.serverLevel()).stopPlan(profile.getCompanionId());
            if (profile.getActiveEntityId() != null) {
                for (ServerLevel level : owner.getServer().getAllLevels()) {
                    Entity found = level.getEntity(profile.getActiveEntityId());
                    if (found instanceof BodyguardEntity companion) {
                        companion.getNavigation().stop();
                        releaseAllTickets(companion);
                        syncEntity(companion);
                    }
                }
            }
            break;
        }
    }

    private static boolean isAuthorized(ServerPlayer owner, BodyguardEntity companion) {
        return owner != null && companion != null && owner.getServer() != null
                && owner.isAlive() && !owner.isSpectator()
                && owner.serverLevel() == companion.level()
                && companion.getCompanionId() != null
                && CompanionLifecycleService.isAuthorizedManager(owner, companion);
    }

    public static Plan getPlan(BodyguardEntity companion) {
        if (companion == null || companion.getCompanionId() == null
                || !(companion.level() instanceof ServerLevel level)) return null;
        return CompanionExplorationSavedData.get(level).getPlan(companion.getCompanionId());
    }

    public static boolean isActive(BodyguardEntity companion) {
        Plan plan = getPlan(companion);
        return plan != null && plan.active() && !plan.paused()
                && plan.ownerId().equals(companion.getOwnerId())
                && plan.generation() == companion.getEntityGeneration()
                && companion.level() instanceof ServerLevel level
                && plan.dimension().equals(level.dimension().location().toString());
    }

    public static void syncEntity(BodyguardEntity companion) {
        Plan plan = getPlan(companion);
        if (plan == null || !plan.ownerId().equals(companion.getOwnerId())
                || plan.generation() != companion.getEntityGeneration()) {
            companion.setExplorationState(0, 0, 0);
            return;
        }
        int progress = plan.progressChunks();
        if (plan.targetMode() && plan.active()) {
            long remaining = Math.abs((long) plan.targetChunkX() - companion.chunkPosition().x)
                    + Math.abs((long) plan.targetChunkZ() - companion.chunkPosition().z);
            progress = (int) Math.max(0L,
                    Math.min(plan.totalChunks() - 1L, plan.totalChunks() - 1L - remaining));
        }
        int state = plan.paused() ? 2
                : plan.active() ? (plan.targetMode() ? 4 : 1)
                : plan.progressChunks() >= plan.totalChunks() ? 3 : 0;
        companion.setExplorationState(progress, plan.totalChunks(), state);
    }

    /** At most two chunks are ticketed: the current bodyguard chunk and next route target. */
    public static void ensureChunkTickets(BodyguardEntity companion, ChunkPos target) {
        if (companion == null || target == null || companion.level().isClientSide
                || !(companion.level() instanceof ServerLevel level)) return;
        UUID entityId = companion.getUUID();
        Set<ChunkPos> desired = new LinkedHashSet<>();
        desired.add(companion.chunkPosition());
        desired.add(target);

        TicketLease previous = ACTIVE_TICKETS.get(entityId);
        if (previous != null && previous.level() != level) {
            releaseLease(entityId, previous);
            previous = null;
        }
        Set<ChunkPos> previousChunks = previous == null ? Set.of() : previous.chunks();
        for (ChunkPos old : previousChunks) {
            if (!desired.contains(old)) {
                previous.level().getChunkSource()
                        .removeRegionTicket(EXPLORATION_TICKET, old, 0, entityId, true);
            }
        }
        for (ChunkPos wanted : desired) {
            if (!previousChunks.contains(wanted)) {
                level.getChunkSource().addRegionTicket(EXPLORATION_TICKET, wanted, 0, entityId, true);
            }
        }
        ACTIVE_TICKETS.put(entityId, new TicketLease(level, Set.copyOf(desired)));
    }

    /** Release the destination ticket if combat interrupts the walking goal. */
    public static void releaseTargetTicket(BodyguardEntity companion) {
        if (companion == null || !(companion.level() instanceof ServerLevel level)) return;
        if (!isActive(companion)) {
            releaseAllTickets(companion);
            return;
        }
        UUID entityId = companion.getUUID();
        ChunkPos current = companion.chunkPosition();
        TicketLease previous = ACTIVE_TICKETS.get(entityId);
        if (previous == null) {
            level.getChunkSource().addRegionTicket(EXPLORATION_TICKET, current, 0, entityId, true);
        } else {
            for (ChunkPos old : previous.chunks()) {
                if (!old.equals(current)) {
                    previous.level().getChunkSource()
                            .removeRegionTicket(EXPLORATION_TICKET, old, 0, entityId, true);
                }
            }
        }
        ACTIVE_TICKETS.put(entityId, new TicketLease(level, Set.of(current)));
    }

    public static void releaseAllTickets(BodyguardEntity companion) {
        if (companion == null) return;
        TicketLease lease = ACTIVE_TICKETS.remove(companion.getUUID());
        if (lease != null) releaseLease(companion.getUUID(), lease);
    }

    private static void releaseLease(UUID entityId, TicketLease lease) {
        for (ChunkPos chunk : lease.chunks()) {
            lease.level().getChunkSource()
                    .removeRegionTicket(EXPLORATION_TICKET, chunk, 0, entityId, true);
        }
    }

    /** This only examines a chunk which the route has already loaded for walking. */
    public static void scanLoadedChunk(BodyguardEntity companion, ServerLevel level, ChunkPos chunk) {
        if (companion.getWorkOrder() != CompanionWorkOrder.COLLECT_ITEMS
                || !level.getChunkSource().hasChunk(chunk.x, chunk.z)) return;
        int minX = chunk.getMinBlockX();
        int minZ = chunk.getMinBlockZ();
        AABB bounds = new AABB(minX, level.getMinBuildHeight(), minZ,
                minX + 16.0D, level.getMaxBuildHeight(), minZ + 16.0D);
        List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, bounds,
                item -> item.isAlive() && !item.getItem().isEmpty()
                        && companion.acceptsPickupItem(item.getItem())
                        && companion.getInventory().canAddItem(item.getItem()));
        drops.sort(Comparator.comparingDouble(companion::distanceToSqr));
        int collected = 0;
        for (ItemEntity drop : drops) {
            if (collected >= MAX_ITEMS_COLLECTED_PER_CHUNK) break;
            if (CompanionItemPickup.pickup(companion, drop)) collected++;
        }
    }

    public static void advance(BodyguardEntity companion, boolean skipped) {
        if (companion == null || !(companion.level() instanceof ServerLevel level)) return;
        Plan plan = CompanionExplorationSavedData.get(level)
                .advancePlan(companion.getCompanionId(), skipped);
        syncEntity(companion);
        if (plan != null && !plan.active()) {
            companion.getNavigation().stop();
            releaseAllTickets(companion);
            if (plan.progressChunks() >= plan.totalChunks()) {
                ServerPlayer owner = level.getServer().getPlayerList().getPlayer(plan.ownerId());
                if (owner != null) owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                        "bodyguard_companion.explore.completed",
                        plan.progressChunks(), plan.skippedChunks()));
            }
        }
    }

    /** Marks a destination route complete and releases every temporary chunk ticket. */
    public static void completeTarget(BodyguardEntity companion) {
        if (companion == null || !(companion.level() instanceof ServerLevel level)) return;
        CompanionExplorationSavedData data = CompanionExplorationSavedData.get(level);
        Plan before = data.getPlan(companion.getCompanionId());
        if (before == null || !before.targetMode() || !data.completeTarget(companion.getCompanionId())) return;
        companion.getNavigation().stop();
        syncEntity(companion);
        releaseAllTickets(companion);
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(before.ownerId());
        if (owner != null) owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.search.target.arrived",
                before.targetBlockX(), before.targetBlockY(), before.targetBlockZ()));
    }

    /** Stops a destination route cleanly when its path cannot be completed. */
    public static void failTarget(BodyguardEntity companion) {
        if (companion == null || !(companion.level() instanceof ServerLevel level)) return;
        Plan before = getPlan(companion);
        if (before == null || !before.targetMode()) return;
        CompanionExplorationSavedData.get(level).stopPlan(companion.getCompanionId());
        companion.getNavigation().stop();
        syncEntity(companion);
        releaseAllTickets(companion);
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(before.ownerId());
        if (owner != null) owner.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.search.target.failed",
                before.targetBlockX(), before.targetBlockY(), before.targetBlockZ()));
    }

    public static void onEntityLeaveLevel(BodyguardEntity companion) {
        releaseAllTickets(companion);
    }

    public static void onServerStopping(MinecraftServer server) {
        if (server == null) return;
        for (Map.Entry<UUID, TicketLease> entry : List.copyOf(ACTIVE_TICKETS.entrySet())) {
            if (entry.getValue().level().getServer() == server) {
                releaseLease(entry.getKey(), entry.getValue());
                ACTIVE_TICKETS.remove(entry.getKey());
            }
        }
    }
}
