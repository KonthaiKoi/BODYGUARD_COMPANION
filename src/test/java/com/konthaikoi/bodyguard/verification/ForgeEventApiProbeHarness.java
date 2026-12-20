package com.konthaikoi.bodyguard.verification;

import java.lang.reflect.Method;
import java.util.Collection;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingExperienceDropEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.network.NetworkEvent;

/**
 * Compile/runtime API probe against the resolved Forge dependency.
 * It checks event, persistence and packet-context API signatures plus
 * cancelability metadata, not dispatch order or production behavior.
 */
public final class ForgeEventApiProbeHarness {
    private ForgeEventApiProbeHarness() {}

    public static void main(String[] args) throws Exception {
        int checks = 0;
        checks += requireMethod(EntityJoinLevelEvent.class, "getLevel");
        checks += requireMethod(EntityJoinLevelEvent.class, "loadedFromDisk");
        checks += requireMethod(ChunkEvent.class, "getChunk");
        checks += requireMethod(ChunkEvent.class, "getLevel");
        checks += requireMethod(PlayerEvent.class, "getEntity");
        checks += requireMethod(PlayerEvent.PlayerChangedDimensionEvent.class, "getFrom");
        checks += requireMethod(PlayerEvent.PlayerChangedDimensionEvent.class, "getTo");
        checks += requireMethod(LivingDeathEvent.class, "getSource");
        checks += requireMethod(LivingDropsEvent.class, "getDrops");
        checks += requireMethod(LivingExperienceDropEvent.class, "getOriginalExperience");
        checks += requireMethod(LivingExperienceDropEvent.class, "getDroppedExperience");
        checks += requireMethod(LivingExperienceDropEvent.class, "getAttackingPlayer");
        checks += requireMethod(DimensionDataStorage.class, "save");
        checks += requireMethod(SavedData.class, "setDirty");
        checks += requireMethod(NetworkEvent.Context.class, "enqueueWork", Runnable.class);
        checks += requireMethod(NetworkEvent.Context.class, "getSender");
        checks += requireCancelable(EntityJoinLevelEvent.class);
        checks += requireCancelable(LivingDeathEvent.class);
        checks += requireCancelable(LivingDropsEvent.class);
        checks += requireCancelable(LivingExperienceDropEvent.class);
        PlayerEvent.PlayerLoggedInEvent.class.getName();
        PlayerEvent.PlayerLoggedOutEvent.class.getName();
        PlayerEvent.PlayerRespawnEvent.class.getName();
        ChunkEvent.Load.class.getName();
        System.out.println("ForgeEventApiProbeHarness: " + checks
                + " exact-target API checks passed.");
    }

    private static int requireMethod(Class<?> type, String name, Class<?>... parameters)
            throws Exception {
        type.getMethod(name, parameters);
        return 1;
    }

    private static int requireCancelable(Class<?> type) {
        if (!type.isAnnotationPresent(Cancelable.class)) {
            throw new AssertionError(type.getName() + " must be marked @Cancelable");
        }
        return 1;
    }

    /**
     * Never called: javac type-checks these exact signatures against the
     * resolved 47.4.5 development classpath.
     */
    @SuppressWarnings("unused")
    private static void compileSignatures(
            EntityJoinLevelEvent join,
            ChunkEvent.Load chunkLoad,
            PlayerEvent.PlayerLoggedInEvent login,
            PlayerEvent.PlayerLoggedOutEvent logout,
            PlayerEvent.PlayerRespawnEvent respawn,
            PlayerEvent.PlayerChangedDimensionEvent dimension,
            LivingDeathEvent death,
            LivingDropsEvent drops,
            LivingExperienceDropEvent experience,
            DimensionDataStorage storage,
            SavedData savedData,
            NetworkEvent.Context packetContext) {
        Level level = join.getLevel();
        boolean loadedFromDisk = join.loadedFromDisk();
        Entity joinedEntity = join.getEntity();
        ChunkAccess chunk = chunkLoad.getChunk();
        LevelAccessor chunkLevel = chunkLoad.getLevel();
        Player loggedIn = login.getEntity();
        Player loggedOut = logout.getEntity();
        Player respawned = respawn.getEntity();
        ResourceKey<Level> from = dimension.getFrom();
        ResourceKey<Level> to = dimension.getTo();
        Entity dying = death.getEntity();
        DamageSource cause = death.getSource();
        Collection<ItemEntity> itemDrops = drops.getDrops();
        int originalExperience = experience.getOriginalExperience();
        int droppedExperience = experience.getDroppedExperience();
        Player attackingPlayer = experience.getAttackingPlayer();
        storage.save();
        savedData.setDirty();
        packetContext.enqueueWork(() -> {});
        ServerPlayer sender = packetContext.getSender();
        death.setCanceled(true);
        drops.setCanceled(true);
        experience.setCanceled(true);
    }
}
