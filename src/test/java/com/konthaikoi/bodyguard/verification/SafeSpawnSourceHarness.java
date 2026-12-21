package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source gate for immediate owner-position spawn, login activation and missing-entity recovery. */
public final class SafeSpawnSourceHarness {
    private SafeSpawnSourceHarness() {}

    public static void main(String[] args) throws IOException {
        String root = "src/main/java/com/konthaikoi/bodyguard/";
        String service = Files.readString(Path.of(root, "service", "CompanionLifecycleService.java"),
                StandardCharsets.UTF_8);
        String events = Files.readString(Path.of(root, "service", "CompanionLifecycleEvents.java"),
                StandardCharsets.UTF_8);

        require(service, "double spawnX = owner.getX();", "spawn at the owner's exact X position");
        require(service, "double spawnY = owner.getY();", "spawn at the owner's exact Y position");
        require(service, "double spawnZ = owner.getZ();", "spawn at the owner's exact Z position");
        require(service, "companion.moveTo(spawnX, spawnY, spawnZ, owner.getYRot(), 0.0F)",
                "insert the first Companion at the owner position without a terrain scan");
        require(service, "companion.moveTo(destination.getX(), destination.getY(), destination.getZ(),",
                "recall directly to the owner's position");
        require(service, "companion.setDeltaMovement(0.0D, 0.0D, 0.0D)",
                "clear stale velocity when recalling");
        require(events, "CompanionLifecycleService.ensureActiveForOwner(player)",
                "automatically activate the Companion when its owner joins the world");
        require(service, "private static boolean isRecordedActiveEntityMissing(",
                "verify missing active-entity recovery helper");
        require(service, "isRecordedActiveEntityMissing(server, profile)",
                "only recover an ACTIVE profile after checking its recorded chunk");
        require(service, "ChunkStatus.FULL, true",
                "resolve only the one recorded entity chunk, not an area around the player");
        require(service, "recordedChunk != null && entityLevel.getEntity(profile.getActiveEntityId()) == null",
                "confirm the recorded chunk is loaded and contains no entity with the active UUID");
        require(service, "return createOrRestore(owner, savedData, profile, null)",
                "restore the same saved Companion profile when its entity is genuinely absent");
        require(service, "profile.getLifecycleState() != CompanionLifecycleState.ACTIVE",
                "do not silently revive DEAD or ERROR profiles through the whistle");
        forbid(service, "findSafeSpawn(", "remove the repeated nearby spawn search");
        forbid(service, "isSpawnVolumeSafe(", "remove full-volume block scanning");
        forbid(service, "level.noCollision(candidate)", "do not reject direct owner-position spawn");
        forbid(service, "level.getBlockState(feet)", "do not scan nearby floor blocks");

        System.out.println("SafeSpawnSourceHarness: direct spawn, login activation, recall and bounded recovery gates passed.");
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }

    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }
}
