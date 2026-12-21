package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source gate for loaded-chunk-only, full-volume Companion spawn validation. */
public final class SafeSpawnSourceHarness {
    private SafeSpawnSourceHarness() {}

    public static void main(String[] args) throws IOException {
        String source = Files.readString(Path.of("src", "main", "java", "com", "konthaikoi",
                "bodyguard", "service", "CompanionLifecycleService.java"), StandardCharsets.UTF_8);

        require(source, "private static BlockPos findSafeSpawn(ServerLevel level, ServerPlayer owner, BodyguardEntity candidate)",
                "safe spawn resolver");
        require(source, "!level.getFluidState(floor).isEmpty()", "reject fluid support blocks");
        require(source, "level.getWorldBorder().isWithinBounds(candidate.getBoundingBox())",
                "keep full Companion bounds inside the world border");
        require(source, "isSpawnVolumeSafe(level, candidate)", "validate the complete entity volume");
        require(source, "level.noCollision(candidate)", "reject intersecting collision geometry");
        require(source, "private static boolean isSpawnVolumeSafe(ServerLevel level, BodyguardEntity candidate)",
                "full-volume safety helper");
        require(source, "BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)",
                "enumerate every occupied block");
        require(source, "if (!level.hasChunkAt(occupied)) return false",
                "refuse spawn volumes that cross unloaded chunks");
        require(source, "isHazard(state) || !level.getFluidState(occupied).isEmpty()",
                "reject hazards and fluids anywhere inside the entity bounds");
        require(source, "Mth.floor(bounds.maxX - 1.0E-7D)",
                "avoid scanning a block that only touches the bounding-box maximum");
        int resolverStart = source.indexOf(
                "private static BlockPos findSafeSpawn(ServerLevel level, ServerPlayer owner, BodyguardEntity candidate)");
        int resolverEnd = source.indexOf(
                "private static boolean isSpawnVolumeSafe(ServerLevel level, BodyguardEntity candidate)",
                resolverStart);
        if (resolverStart < 0 || resolverEnd <= resolverStart) {
            throw new AssertionError("Safe-spawn resolver boundaries are missing.");
        }
        String spawnResolver = source.substring(resolverStart, resolverEnd);
        forbid(spawnResolver, "level.getChunk(", "never force-load a chunk during spawn search");
        forbid(spawnResolver, "getChunkSource().getChunk", "never request a chunk during spawn search");

        System.out.println("SafeSpawnSourceHarness: full-volume, world-border, hazard, fluid and loaded-chunk gates passed.");
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }

    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }
}
