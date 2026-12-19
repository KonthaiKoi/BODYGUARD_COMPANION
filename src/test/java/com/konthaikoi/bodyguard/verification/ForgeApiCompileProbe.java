package com.konthaikoi.bodyguard.verification;

import java.util.Collection;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;

/**
 * Compile-only API surface probe for the configured Minecraft 1.20.1 / Forge 47.4.5 target.
 *
 * This class is intentionally not wired into production code and must never be called.
 * Its purpose is to make CI compile the event constructors/accessors and persistence
 * signatures that the architecture depends on. Runtime semantics remain covered by
 * GameTests and the external crash harness.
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
            Collection<ItemEntity> drops) {

        // Vanilla world-data API used by the proposed snapshot adapter.
        dataStorage.save();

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
        ResourceKey<Level> from = ResourceKey.create(Registries.DIMENSION, Level.OVERWORLD.location());
        ResourceKey<Level> to = ResourceKey.create(Registries.DIMENSION, Level.NETHER.location());
        PlayerEvent.PlayerChangedDimensionEvent changedDimension =
                new PlayerEvent.PlayerChangedDimensionEvent(player, from, to);
        ResourceKey<Level> actualFrom = changedDimension.getFrom();
        ResourceKey<Level> actualTo = changedDimension.getTo();

        // Item and XP drop events are distinct policy hooks.
        LivingDropsEvent itemDrops =
                new LivingDropsEvent(livingEntity, damageSource, drops, 0, false);
        boolean itemEventCancelable = itemDrops.isCancelable();
        LivingExperienceDropEvent xpDrops =
                new LivingExperienceDropEvent(livingEntity, player, 0);
        int originalXp = xpDrops.getOriginalExperience();
        xpDrops.setDroppedExperience(originalXp);

        // Keep references observable to the compiler without executing the probe.
        if (loadedFromDisk && joinedLevel == null && itemEventCancelable
                && actualFrom == actualTo && loggedIn == loggedOut && respawn == null) {
            throw new AssertionError("Compile-only probe must not be executed");
        }
    }
}
