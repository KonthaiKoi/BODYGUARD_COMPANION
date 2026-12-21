package com.konthaikoi.bodyguard.verification;

import java.util.Collection;
import java.util.Comparator;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Compile-only API surface probe for the configured Minecraft 1.20.1 / Forge 47.4.5 target.
 *
 * This class is intentionally not wired into production code and must never be called.
 * Its purpose is to make CI compile the event constructors/accessors and persistence
 * signatures that the architecture depends on. This compile-only check does not prove
 * runtime semantics; dedicated GameTests and production integration/crash tests remain open.
 */
final class ForgeApiCompileProbe {
    private ForgeApiCompileProbe() {}

    @SuppressWarnings("unused")
    static void compileSurface(
            DimensionDataStorage dataStorage,
            Entity entity,
            Level level,
            Player player,
            LivingEntity livingEntity,
            DamageSource damageSource,
            Collection<ItemEntity> drops,
            ServerLevel serverLevel) {

        // Vanilla world-data API used by the proposed snapshot adapter.
        dataStorage.save();

        // Packet channel registration and network-thread handoff signatures.
        SimpleChannel channel = NetworkRegistry.newSimpleChannel(
                new ResourceLocation("bodyguard_companion", "verification"),
                () -> "1", "1"::equals, "1"::equals);
        NetworkEvent.Context networkContext = null;
        if (networkContext != null) networkContext.enqueueWork(() -> {});

        // Loaded-chunk query used by safe-spawn/reconciliation code.
        boolean alreadyLoaded = level.hasChunkAt(BlockPos.ZERO);
        serverLevel.getChunkSource().getChunk(0, 0, ChunkStatus.FULL, true);
        TicketType<UUID> explorationTicket = TicketType.create(
                "bodyguard_companion_explore_probe", Comparator.<UUID>naturalOrder());
        ChunkPos explorationChunk = new ChunkPos(0, 0);
        UUID explorationOwner = UUID.randomUUID();
        serverLevel.getChunkSource().addRegionTicket(
                explorationTicket, explorationChunk, 0, explorationOwner, true);
        serverLevel.getChunkSource().removeRegionTicket(
                explorationTicket, explorationChunk, 0, explorationOwner, true);
        ResourceKey<Level> overworldKey = ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION,
                new ResourceLocation("minecraft", "overworld"));
        boolean dimensionExists = serverLevel.getServer().getLevel(overworldKey) != null;

        // Entity join event identity and load provenance.
        EntityJoinLevelEvent join = new EntityJoinLevelEvent(entity, level, true);
        Level joinedLevel = join.getLevel();
        boolean loadedFromDisk = join.loadedFromDisk();

        // Player lifecycle event constructors and dimension keys.
        PlayerEvent.PlayerLoggedInEvent loggedIn =
                new PlayerEvent.PlayerLoggedInEvent(player);
        PlayerEvent.PlayerLoggedOutEvent loggedOut =
                new PlayerEvent.PlayerLoggedOutEvent(player);
        PlayerEvent.PlayerRespawnEvent respawn =
                new PlayerEvent.PlayerRespawnEvent(player, false);
        ResourceKey<Level> from = Level.OVERWORLD;
        ResourceKey<Level> to = Level.NETHER;
        PlayerEvent.PlayerChangedDimensionEvent changedDimension =
                new PlayerEvent.PlayerChangedDimensionEvent(player, from, to);
        ResourceKey<Level> actualFrom = changedDimension.getFrom();
        ResourceKey<Level> actualTo = changedDimension.getTo();

        // Death is a separate cancellable pre-drop hook.
        LivingDeathEvent death = new LivingDeathEvent(livingEntity, damageSource);
        boolean deathCancelable = death.isCancelable();

        // Item and XP drop events are distinct policy hooks.
        LivingDropsEvent itemDrops =
                new LivingDropsEvent(livingEntity, damageSource, drops, 0, false);
        boolean itemEventCancelable = itemDrops.isCancelable();
        LivingExperienceDropEvent xpDrops =
                new LivingExperienceDropEvent(livingEntity, player, 0);
        int originalXp = xpDrops.getOriginalExperience();
        xpDrops.setDroppedExperience(originalXp);

        // The method is intentionally never invoked; local references above exist only to compile-check the API surface.
    }
}
