package com.konthaikoi.bodyguard.service;

import com.mojang.datafixers.util.Pair;
import com.konthaikoi.bodyguard.network.CompanionNetwork;
import com.konthaikoi.bodyguard.entity.BodyguardEntity;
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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Bounded, server-side worldgen lookup for owner-requested exploration targets.
 * GUI requests start a persistent walking route; searches never teleport entities.
 */
public final class CompanionSearchService {
    private static final int BIOME_SEARCH_RADIUS = 6400;
    private static final int BIOME_HORIZONTAL_STEP = 32;
    private static final int BIOME_VERTICAL_STEP = 16;
    // Structure location is a synchronous worldgen query on the server thread.
    // Keep the radius conservative and throttle repeated GUI requests to avoid watchdog stalls.
    private static final int STRUCTURE_SEARCH_RADIUS_CHUNKS = 16;
    private static final long STRUCTURE_SEARCH_COOLDOWN_NANOS = 2_000_000_000L;
    private static final Map<UUID, Long> LAST_STRUCTURE_SEARCH = new HashMap<>();

    private CompanionSearchService() {}

    private static boolean allowStructureSearch(ServerPlayer owner) {
        long now = System.nanoTime();
        Long previous = LAST_STRUCTURE_SEARCH.get(owner.getUUID());
        if (previous != null && now - previous < STRUCTURE_SEARCH_COOLDOWN_NANOS) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.structure.cooldown"));
            return false;
        }
        LAST_STRUCTURE_SEARCH.put(owner.getUUID(), now);
        if (LAST_STRUCTURE_SEARCH.size() > 2048) {
            LAST_STRUCTURE_SEARCH.entrySet().removeIf(entry ->
                    now - entry.getValue() > STRUCTURE_SEARCH_COOLDOWN_NANOS * 10);
        }
        return true;
    }

    private static ResourceLocation resolveBiomeId(java.util.Set<ResourceLocation> ids, String rawInput) {
        String query = normalizeSearchName(rawInput);
        if (query.isBlank()) return null;
        String namespace = "minecraft";
        String raw = rawInput == null ? "" : rawInput.strip().toLowerCase(java.util.Locale.ROOT);
        int colon = raw.indexOf(':');
        if (colon >= 0) {
            namespace = raw.substring(0, colon);
            raw = raw.substring(colon + 1);
            query = normalizeSearchName(raw);
        }
        ResourceLocation best = null;
        int bestDistance = Integer.MAX_VALUE;
        int secondDistance = Integer.MAX_VALUE;
        for (ResourceLocation id : ids) {
            if (!id.getNamespace().equals(namespace) && colon >= 0) continue;
            String path = normalizeSearchName(id.getPath());
            if (path.equals(query)) return id;
            int distance = path.contains(query) || query.contains(path)
                    ? Math.abs(path.length() - query.length()) : editDistance(query, path);
            if (distance < bestDistance) {
                secondDistance = bestDistance;
                bestDistance = distance;
                best = id;
            } else if (distance < secondDistance) secondDistance = distance;
        }
        int allowed = Math.max(2, Math.min(4, query.length() / 3));
        if (best == null || bestDistance > allowed || (bestDistance == secondDistance && bestDistance > 0)) return null;
        return best;
    }

    private static String normalizeSearchName(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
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

    public static boolean findBiome(ServerPlayer owner, String rawId) {
        return owner != null && findBiomeAt(owner, owner.blockPosition(), rawId, null);
    }

    public static boolean findBiome(ServerPlayer owner, BodyguardEntity companion, String rawId) {
        if (owner == null || companion == null || !(companion.level() instanceof ServerLevel)
                || owner.serverLevel() != companion.level()) return false;
        return findBiomeAt(owner, companion.blockPosition(), rawId, companion);
    }

    private static boolean findBiomeAt(ServerPlayer owner, BlockPos origin, String rawId,
                                       BodyguardEntity companion) {
        if (owner == null || origin == null) return false;
        ServerLevel level = owner.serverLevel();
        var biomeRegistry = level.registryAccess().registryOrThrow(Registries.BIOME);
        ResourceLocation id = resolveBiomeId(biomeRegistry.keySet(), rawId);
        if (id == null) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.biome.unknown", rawId == null ? "" : rawId.strip()));
            return false;
        }
        String normalizedInput = normalizeSearchName(rawId);
        if (!normalizeSearchName(id.getPath()).equals(normalizedInput)
                && !id.toString().equalsIgnoreCase(rawId.strip())) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.biome.matched", rawId.strip(), id));
        }
        ResourceKey<Biome> biomeKey = ResourceKey.create(Registries.BIOME, id);

        Pair<BlockPos, Holder<Biome>> result = level.findClosestBiome3d(
                holder -> holder.is(biomeKey), origin,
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
        return startTravelIfRequested(owner, companion, pos);
    }

    private static boolean startTravelIfRequested(ServerPlayer owner,
                                                   BodyguardEntity companion, BlockPos target) {
        if (companion == null) return true; // Preserve the legacy command's lookup-only behavior.
        if (CompanionExplorationService.startTarget(owner, companion, target)) return true;
        CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.search.target.travel_rejected"));
        return false;
    }

    private static ResourceLocation resolveStructureId(ServerLevel level, String input) {
        if (level == null || input == null || input.isBlank()) return null;
        String value = input.toLowerCase(java.util.Locale.ROOT);
        java.util.Set<ResourceLocation> knownTags = new java.util.LinkedHashSet<>();
        level.registryAccess().registryOrThrow(Registries.STRUCTURE).getTagNames()
                .map(TagKey::location).forEach(knownTags::add);
        String[] common = {"village", "mineshaft", "stronghold", "monument", "mansion",
                "desert_pyramid", "jungle_temple", "igloo", "shipwreck", "buried_treasure",
                "ruined_portal", "ancient_city", "trail_ruins", "trial_chambers"};
        for (String commonTag : common) {
            ResourceLocation fallback = ResourceLocation.tryBuild("minecraft", commonTag);
            if (fallback != null) knownTags.add(fallback);
        }
        if (value.contains(":")) {
            ResourceLocation exact = ResourceLocation.tryParse(value);
            return exact != null && knownTags.contains(exact) ? exact : null;
        }
        String query = normalizeSearchName(value);
        ResourceLocation best = null;
        int bestDistance = Integer.MAX_VALUE;
        int secondDistance = Integer.MAX_VALUE;
        for (ResourceLocation candidate : knownTags) {
            String normalized = normalizeSearchName(candidate.getPath());
            int distance = normalized.equals(query) ? 0
                    : normalized.contains(query) || query.contains(normalized)
                    ? Math.abs(normalized.length() - query.length()) : editDistance(query, normalized);
            if (distance < bestDistance) {
                secondDistance = bestDistance;
                bestDistance = distance;
                best = candidate;
            } else if (distance < secondDistance) secondDistance = distance;
        }
        int allowed = Math.max(2, Math.min(4, query.length() / 3));
        if (best == null || bestDistance > allowed
                || (bestDistance == secondDistance && bestDistance > 0)) return null;
        return best;
    }

    public static boolean findStructure(ServerPlayer owner, String rawTag) {
        return owner != null && findStructureAt(owner, owner.blockPosition(), rawTag, null);
    }

    public static boolean findStructure(ServerPlayer owner, BodyguardEntity companion, String rawTag) {
        if (owner == null || companion == null || !(companion.level() instanceof ServerLevel)
                || owner.serverLevel() != companion.level()) return false;
        return findStructureAt(owner, companion.blockPosition(), rawTag, companion);
    }

    private static boolean findStructureAt(ServerPlayer owner, BlockPos origin, String rawTag,
                                           BodyguardEntity companion) {
        if (owner == null || origin == null) return false;
        if (!allowStructureSearch(owner)) return false;
        String input = rawTag == null ? "" : rawTag.strip().replaceFirst("^#", "");
        ServerLevel level = owner.serverLevel();
        ResourceLocation id = resolveStructureId(level, input);
        if (id == null) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.structure.unknown", input));
            return false;
        }

        if (!normalizeSearchName(id.getPath()).equals(normalizeSearchName(input))) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.structure.matched", input, id.getPath()));
        }

        TagKey<Structure> tag = TagKey.create(Registries.STRUCTURE, id);
        BlockPos pos = level.findNearestMapStructure(
                tag, origin, STRUCTURE_SEARCH_RADIUS_CHUNKS, false);
        if (pos == null) {
            CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                    "bodyguard_companion.search.structure.not_found", id));
            return false;
        }

        CompanionNetwork.sendSearchResult(owner, net.minecraft.network.chat.Component.translatable(
                "bodyguard_companion.search.structure.found", id,
                pos.getX(), pos.getY(), pos.getZ()));
        return startTravelIfRequested(owner, companion, pos);
    }
}
