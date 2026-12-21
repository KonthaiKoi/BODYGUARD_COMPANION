package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source gate for follow-target disconnect/dimension fallback and shared safe recall. */
public final class FollowTargetFallbackHarness {
    private FollowTargetFallbackHarness() {}

    public static void main(String[] args) throws IOException {
        String root = "src/main/java/com/konthaikoi/bodyguard/";
        String service = read(root + "service/CompanionLifecycleService.java");
        String events = read(root + "service/CompanionLifecycleEvents.java");
        String follow = read(root + "entity/ai/OwnerFollowGoal.java");
        String screen = read(root + "client/CompanionScreen.java");
        String en = Files.readString(Path.of("src/main/resources/assets/bodyguard_companion/lang/en_us.json"),
                StandardCharsets.UTF_8);
        String th = Files.readString(Path.of("src/main/resources/assets/bodyguard_companion/lang/th_th.json"),
                StandardCharsets.UTF_8);
        String whistleRecipe = Files.readString(Path.of(
                "src/main/resources/data/bodyguard_companion/recipes/recall_whistle.json"),
                StandardCharsets.UTF_8);
        String whistleModel = Files.readString(Path.of(
                "src/main/resources/assets/bodyguard_companion/models/item/recall_whistle.json"),
                StandardCharsets.UTF_8);
        String whistleItem = read(root + "item/RecallWhistleItem.java");

        require(service, "owner == target", "reject following oneself");
        require(service, "owner.getServer() != target.getServer()", "reject follow targets from another server");
        require(service, "owner.serverLevel() != target.serverLevel()", "reject targets in another dimension");
        require(service, "target.isSpectator()", "reject spectator follow targets");
        require(service, "profile.getLifecycleState() != CompanionLifecycleState.ACTIVE",
                "require a live Companion generation before assigning a follow target");
        require(service, "journal == null || journal.isReadOnly()", "require writable lifecycle persistence");
        require(service, "public static void onFollowTargetUnavailable(ServerPlayer unavailable)",
                "server-side unavailable-target handler");
        require(service, "previous.getMode() != CompanionMode.FOLLOW_PLAYER",
                "only explicit player-follow profiles are changed");
        require(service, "unavailable.getUUID().equals(previous.getFollowTargetId())",
                "match the exact selected follow target");
        require(service, "candidate.setMode(CompanionMode.STAY_GUARD)",
                "fallback to stay/guard mode");
        require(service, "candidate.setFollowTargetId(null)", "clear stale follow target");
        require(service, "CompanionJournal.RecordType.PREPARE", "journal fallback intent");
        require(service, "CompanionJournal.RecordType.COMMIT", "journal fallback completion");
        require(service, "candidate.markError()", "fail closed if a prepared fallback cannot commit");
        require(service, "public static boolean trySafeRecall(ServerPlayer destination, BodyguardEntity companion)",
                "shared safe recall entry point");
        require(service, "public static void recordCompanionLocation(BodyguardEntity entity, ServerLevel level)",
                "persist last location before a Companion leaves its level");
        require(service, "findActiveEntityForRecall(owner.getServer(), profile)",
                "resolve unloaded Companion from its saved location");
        require(service, "active = findActiveEntityForRecall(server, profile)",
                "restore the existing entity UUID before creating a new generation");
        require(service, "if (active == null) {",
                "attempt recovery from the saved dimension even after owner dimension changes");
        require(service, "bodyguard_companion.error.entity_missing",
                "refuse to create a duplicate when an ACTIVE entity cannot be recovered");
        require(service, "no replacement was spawned.",
                "warn operators without silently creating another entity");
        require(en, "no replacement was spawned", "English no-duplicate recovery notification");
        require(th, "จะไม่สร้างตัวใหม่ทับ", "Thai no-duplicate recovery notification");
        require(service, "persistLoadedCompanionLocations(server)",
                "persist loaded Companion positions before server shutdown");
        require(service, "private static void persistLoadedCompanionLocations(MinecraftServer server)",
                "server-shutdown position persistence helper");
        require(service, "recordCompanionLocation(companion, level)",
                "reuse the journaled location persistence path at server shutdown");
        require(service, "ChunkStatus.FULL, true",
                "load only the recorded entity chunk");
        require(events, "EntityLeaveLevelEvent event",
                "capture location when a Companion leaves a level");
        require(events, "CompanionLifecycleService.recordCompanionLocation(companion, level)",
                "persist location from the leave-level event");
        require(service, "if (!currentDimension.equals(profile.getDimension())",
                "refresh persisted dimension when a loaded entity is found in a newer dimension");
        require(service, "recordCompanionLocation(entity, level)",
                "journal the entity's actual loaded position for the next whistle recall");
        require(service, "companion.level() != owner.serverLevel()",
                "refuse cross-dimension recall without silently replacing the active generation");
        require(service, "companion.moveTo(destination.getX(), destination.getY(), destination.getZ(),",
                "whistle and stuck-follow recall place the Companion directly at the owner");
        require(service, "companion.setDeltaMovement(0.0D, 0.0D, 0.0D)",
                "clear accumulated movement before instant recall");
        require(service, "profile.getLifecycleState() != CompanionLifecycleState.PARKED",
                "do not use the whistle to resurrect a DEAD/ERROR profile");
        require(events, "CompanionLifecycleService.onFollowTargetUnavailable(player)",
                "logout and dimension-change handlers invoke fallback");
        if (count(events, "CompanionLifecycleService.onFollowTargetUnavailable(player)") < 2) {
            throw new AssertionError("Both logout and dimension-change handlers must invoke fallback.");
        }
        require(follow, "CompanionLifecycleService.trySafeRecall(serverOwner, companion)",
                "follow recovery uses shared safe recall");
        require(follow, "STUCK_RECALL_DISTANCE_SQR = 24.0D * 24.0D",
                "recover a stranded Companion from a moderate distance");
        require(follow, "tryRecoverWhenStuck(distance)",
                "monitor actual following progress even when navigation reports an active path");
        require(follow, "noProgressTicks < 60",
                "allow a short navigation grace period before attempting recovery");
        require(follow, "movementTowardOwner > 0.02D",
                "measure progress toward the owner rather than movement jitter");
        require(follow, "isFollowingMode() ? stopDistanceSqr() : RECALL_DISTANCE_SQR",
                "stuck recovery uses the mode's correct distance threshold");
        require(follow, "stuckRecallCooldown = 40",
                "avoid retrying safe recall every tick when no landing spot is available");
        require(follow, "LONG_RECALL_RETRY_TICKS = 20",
                "rate-limit repeated long-distance safe-spawn searches");
        require(follow, "longRecallCooldown <= 0",
                "retry long-range recovery only after its cooldown");
        require(screen, "Tooltip.create(", "follow-spacing help tooltip");
        require(screen, ".tooltip(followDistanceTooltip)", "show spacing help on both adjustment controls");
        require(en, "This does not limit whistle recall.", "English spacing-vs-recall clarification");
        require(th, "ไม่จำกัดระยะเรียกด้วยนกหวีด", "Thai spacing-vs-recall clarification");
        forbid(follow, "private boolean isHazard(", "duplicate local hazard policy");
        forbid(follow, "level.noCollision(companion)", "duplicate partial recall collision check");
        require(en, "bodyguard_companion.follow.target_unavailable", "English fallback notification");
        require(th, "bodyguard_companion.follow.target_unavailable", "Thai fallback notification");
        require(whistleRecipe, "minecraft:iron_nugget", "survival whistle recipe iron ingredient");
        require(whistleRecipe, "minecraft:string", "survival whistle recipe string ingredient");
        require(whistleRecipe, "bodyguard_companion:recall_whistle", "survival whistle recipe output");
        require(whistleModel, "minecraft:item/goat_horn", "whistle item model texture");
        require(whistleItem, "SoundEvents.GOAT_HORN_PLAY", "audible whistle feedback");
        require(whistleItem, "owner.getCooldowns().addCooldown(this, 10)",
                "short whistle cooldown prevents repeated chunk-load requests");

        System.out.println("FollowTargetFallbackHarness: disconnect, dimension fallback and shared recall gates passed.");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    private static int count(String source, String fragment) {
        int count = 0;
        for (int from = 0, at; (at = source.indexOf(fragment, from)) >= 0; from = at + fragment.length()) count++;
        return count;
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }

    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }
}
