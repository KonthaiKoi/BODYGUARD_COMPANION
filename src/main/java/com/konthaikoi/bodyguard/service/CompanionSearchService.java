package com.konthaikoi.bodyguard.service;

import com.mojang.datafixers.util.Pair;
import com.konthaikoi.bodyguard.network.CompanionNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Bounded, server-side worldgen lookup for owner-requested exploration targets.
 * It reports coordinates only; it never forces chunks to load or teleports entities.
 */
public final class CompanionSearchService {
    private static final int BIOME_SEARCH_RADIUS = 6400;
    private static final int BIOME_HORIZONTAL_STEP = 32;
    private static final int BIOME_VERTICAL_STEP = 16;
    private static final int STRUCTURE_SEARCH_RADIUS_CHUNKS = 100;

    private CompanionSearchService() {}

    public static boolean findBiome(ServerPlayer owner, String rawId) {
        ResourceLocation id = ResourceLocation.tryParse(rawId == null ? "" : rawId.strip());
        if (id == null) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.invalid_id", rawId == null ? "" : rawId));
            return false;
        }

        ServerLevel level = owner.serverLevel();
        ResourceKey<Biome> biomeKey = ResourceKey.create(Registries.BIOME, id);
        if (level.registryAccess().registryOrThrow(Registries.BIOME).getHolder(biomeKey).isEmpty()) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.biome.unknown", id));
            return false;
        }

        Pair<BlockPos, Holder<Biome>> result = level.findClosestBiome3d(
                holder -> holder.is(biomeKey), owner.blockPosition(),
                BIOME_SEARCH_RADIUS, BIOME_HORIZONTAL_STEP, BIOME_VERTICAL_STEP);
        if (result == null) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.biome.not_found", id));
            return false;
        }

        BlockPos pos = result.getFirst();
        CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.search.biome.found", id,
                pos.getX(), pos.getY(), pos.getZ()));
        return true;
    }

    public static boolean findStructure(ServerPlayer owner, String rawTag) {
        ResourceLocation id = ResourceLocation.tryParse(rawTag == null ? "" : rawTag.strip());
        if (id == null) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.invalid_id", rawTag == null ? "" : rawTag));
            return false;
        }

        ServerLevel level = owner.serverLevel();
        TagKey<Structure> tag = TagKey.create(Registries.STRUCTURE, id);
        BlockPos pos = level.findNearestMapStructure(
                tag, owner.blockPosition(), STRUCTURE_SEARCH_RADIUS_CHUNKS, false);
        if (pos == null) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.structure.not_found", id));
            return false;
        }

        CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.search.structure.found", id,
                pos.getX(), pos.getY(), pos.getZ()));
        return true;
    }
}
