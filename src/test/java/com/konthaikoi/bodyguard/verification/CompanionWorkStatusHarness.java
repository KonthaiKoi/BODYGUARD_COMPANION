package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Source-level regression gate for synchronized task states and both GUI localizations. */
public final class CompanionWorkStatusHarness {
    private static final Path JAVA_ROOT = Path.of("src", "main", "java");
    private static final Path RESOURCE_ROOT = Path.of("src", "main", "resources", "assets",
            "bodyguard_companion", "lang");

    private CompanionWorkStatusHarness() {}

    public static void main(String[] args) throws IOException {
        String enumSource = read("com/konthaikoi/bodyguard/data/CompanionWorkStatus.java");
        String entity = read("com/konthaikoi/bodyguard/entity/BodyguardEntity.java");
        String workGoal = read("com/konthaikoi/bodyguard/entity/ai/CompanionWorkGoal.java");
        String pickupGoal = read("com/konthaikoi/bodyguard/entity/ai/CompanionPickupGoal.java");
        String buildGoal = read("com/konthaikoi/bodyguard/entity/ai/CompanionBuildPlatformGoal.java");
        String workOrder = read("com/konthaikoi/bodyguard/data/CompanionWorkOrder.java");
        String service = read("com/konthaikoi/bodyguard/service/CompanionLifecycleService.java");
        String screen = read("com/konthaikoi/bodyguard/client/CompanionScreen.java");
        String localSkin = read("com/konthaikoi/bodyguard/client/LocalSkinManager.java");
        String packet = read("com/konthaikoi/bodyguard/network/CompanionActionPacket.java");
        String profile = read("com/konthaikoi/bodyguard/data/CompanionProfile.java");
        List<String> statuses = List.of("idle", "searching", "moving", "working",
                "waiting_for_supplies", "no_target", "blocked_by_rules", "unreachable", "inventory_full");

        require(enumSource, "translationKey()", "status translation key");
        require(entity, "DATA_WORK_STATUS", "entity status synchronization");
        require(entity, "setWorkStatus(CompanionWorkStatus status)", "server status setter");
        require(workOrder, "BUILD_PLATFORM", "platform construction order");
        require(workOrder, "BUILD_WALL", "short wall construction order");
        require(profile, "MAX_QUEUED_WORK_ORDERS", "bounded persistent work queue");
        require(buildGoal, "BlockTags.PLANKS", "approved plank materials");
        require(buildGoal, "CompanionWorkOrder.BUILD_WALL", "wall order shape selection");
        require(buildGoal, "int height = wall ? 2 : 1", "bounded two-layer wall shape");
        require(buildGoal, "boolean queuedSupport = wall && y == 1 && targets.contains(support)",
                "upper wall row requires a queued lower-row support");
        require(buildGoal, "BlockTags.BASE_STONE_OVERWORLD", "approved stone materials");
        require(buildGoal, "BlockTags.WOOL", "approved wool materials");
        require(buildGoal, "BlockTags.LOGS", "approved log materials");
        require(buildGoal, "GameRules.RULE_MOBGRIEFING", "building respects mob-griefing rule");
        require(buildGoal, "new BlockEvent.EntityPlaceEvent", "Forge placement protection event");
        require(buildGoal, "MinecraftForge.EVENT_BUS.post(event)", "placement protection dispatch");
        require(buildGoal, "snapshot.restore(true, false)", "rollback a cancelled placement");
        require(buildGoal, "stack.shrink(1)", "consume only after successful placement");
        require(buildGoal, "failedPathAttempts >= 6", "stop endless retries when no build path exists");
        require(buildGoal, "retryCooldown = 40", "delay retries for temporarily unreachable construction sites");
        require(buildGoal, "CompanionWorkStatus.BLOCKED_BY_RULES", "stop after a placement site becomes unsafe");

        forbid(buildGoal, "destroyBlock(", "construction never destroys blocks");
        forbid(buildGoal, "removeBlock(", "construction never removes blocks");
        require(entity, "new CompanionBuildPlatformGoal(this)", "platform builder registration");
        require(workGoal, "order == CompanionWorkOrder.BUILD_PLATFORM", "work goal yields to platform construction");
        require(workGoal, "order == CompanionWorkOrder.BUILD_WALL", "work goal yields to wall construction");
        require(screen, "case WORK -> buildWork(left, contentTop)", "work and construction share one GUI tab");
        require(screen, "addWorkButton(left + 12, top + 154, \"build_platform\")",
                "platform task GUI action in the unified work tab");
        require(screen, "addWorkButton(left + 170, top + 154, \"build_wall\")",
                "wall task GUI action in the unified work tab");
        require(screen, "getPlayerInfo(playerId)", "online member names in management list");
        require(screen, "getProfile().getName()", "human-readable member names");
        require(screen, "Tooltip.create(Component.literal(memberName + \"\\n\" + playerId))",
                "full member identity available on hover");
        require(service, "completeWorkOrderForCompanion(BodyguardEntity entity)", "journaled construction completion");
        require(service, "candidate.clearQueuedWorkOrders();", "direct GUI work assignment clears stale queued plan");
        require(service, "candidate.setWorkOrder(order);", "direct GUI work assignment sets selected task");
        int directAssignmentStart = service.indexOf("setWorkOrderForCompanion(ServerPlayer player, BodyguardEntity entity,");
        int directAssignmentEnd = service.indexOf("public static boolean stopWorkOrderForCompanion(", directAssignmentStart);
        if (directAssignmentStart < 0 || directAssignmentEnd <= directAssignmentStart) {
            throw new AssertionError("Direct work assignment method boundaries are missing.");
        }
        String directAssignment = service.substring(directAssignmentStart, directAssignmentEnd);
        int clearQueuePosition = directAssignment.indexOf("candidate.clearQueuedWorkOrders();");
        int setWorkOrderPosition = directAssignment.indexOf("candidate.setWorkOrder(order);");
        if (clearQueuePosition < 0 || setWorkOrderPosition <= clearQueuePosition) {
            throw new AssertionError("Direct work assignment must clear the old queue before setting the new order.");
        }
        require(service, "queueWorkOrderForCompanion", "server-authoritative queue insertion");
        require(service, "advanceWorkOrderForCompanion", "server-authoritative queue advancement");
        require(workGoal, "CompanionLifecycleService.advanceWorkOrderForCompanion(companion)",
                "work tasks advance to the next queued order when no target remains");
        require(screen, "queueMode ? \"queue_work\" : \"work\"", "GUI queue mode switches task requests");
        require(packet, "case \"queue_work\"", "bounded queue packet action");
        require(workGoal, "CompanionWorkStatus.BLOCKED_BY_RULES", "mob-griefing blocker status");
        require(workGoal, "CompanionWorkStatus.WAITING_FOR_SUPPLIES", "missing supplies status");
        require(workGoal, "isMiningCandidate(order, state)", "nearby mining candidate validation");
        require(workGoal, "hasSuitableTool(state)", "tool availability across Companion inventory");
        require(workGoal, "equipBestToolFor(state)", "automatic matching utility tool selection");
        require(workGoal, "plantingStateForSeed(seed, pos)", "planting state resolution for vanilla and modded seeds");
        require(workGoal, "BlockTags.CROPS", "vanilla crop block tag for compatible modded crops");
        require(workGoal, "hasReachedMatureCropAge(state)", "generic modded crop maturity detection");
        require(workGoal, "state.is(Blocks.MELON)", "harvest melons from attached farm stems");
        require(workGoal, "state.is(Blocks.PUMPKIN)", "harvest pumpkins from attached farm stems");
        require(workGoal, "hasAttachedStemFacing(pos, Blocks.ATTACHED_MELON_STEM)", "verify melon fruit is connected to its attached stem");
        require(workGoal, "hasAttachedStemFacing(pos, Blocks.ATTACHED_PUMPKIN_STEM)", "verify pumpkin fruit is connected to its attached stem");
        require(workGoal, "stem.getValue(AttachedStemBlock.FACING) == direction.getOpposite()", "only harvest fruit in the direction indicated by its stem");
        require(workGoal, "private ItemStack seedForCrop(BlockState state, BlockPos pos)",
                "matching modded seed selection for replanting harvested crops");
        require(workGoal, "ItemStack.isSameItemSameTags(stack, template)",
                "preserve tagged seed variants during replanting");
        require(workGoal, "instanceof IPlantable plantable", "Forge-compatible modded plant support");
        require(workGoal, "soil.canSustainPlant(companion.level(), soilPos, Direction.UP, plantable)",
                "modded crop soil compatibility delegated to Forge");
        require(workGoal, "isSupportedSeed(companion.getInventory().getItem(slot))",
                "modded planting supply detection");
        require(workGoal, "candidate.getDestroySpeed(state)", "best matching tool selection");
        require(workGoal, "held.getDestroySpeed(state)", "compare inventory tools against the currently held tool");
        require(workGoal, "companion.getInventory().setItem(bestSlot, held)", "safe inventory/tool swap");

        require(workGoal, "candidate.isCorrectToolForDrops(state)", "item-specific mining tool validation for inventory candidates");
        require(workGoal, "case STONE_MINING, ORE_MINING -> isMiningCandidate(companion.getWorkOrder(), state)",
                "mining target validation for stone and ore orders");
        require(workGoal, "&& hasSuitableTool(state)",
                "mining target requires a suitable tool found in Companion inventory");
        require(workGoal, "heldToolUsable", "durability-aware held tool comparison");
        require(workGoal, "CompanionWorkStatus.UNREACHABLE", "unreachable target status");
        require(workGoal, "CompanionWorkStatus.INVENTORY_FULL", "work storage status");
        require(pickupGoal, "double radius = companion.getWorkRadius()", "pickup task respects configured work radius");
        require(pickupGoal, "Math.max(2.0D, radius / 3.0D)", "pickup vertical scan range scales with configured work radius");
        require(pickupGoal, "hasMatchingDropWithoutSpace()", "pickup storage diagnosis");
        require(workGoal, "companion.acceptsPickupItem(itemEntity.getItem())",
                "work-generated drops obey the same item filter as ordinary pickup");
        require(pickupGoal, "unreachableItems.put(target.getUUID(), companion.level().getGameTime())", "timestamp blocked item entities");
        require(pickupGoal, "UNREACHABLE_RETRY_TICKS = 600L", "retry blocked drops after a temporary cooldown");
        require(pickupGoal, "pruneExpiredUnreachableItems();", "prune pickup retry cache during scans");
        require(pickupGoal, "unreachableItems.entrySet().removeIf(entry ->",
                "remove expired cache entries even when their item entities have disappeared");
        require(pickupGoal, "now - entry.getValue() >= UNREACHABLE_RETRY_TICKS",
                "bound unreachable cache retention to the retry cooldown");
        require(pickupGoal, "isTemporarilyUnreachable(item.getUUID())", "expire blocked-item suppression during later scans");
        require(pickupGoal, "companion.level().getGameTime() - blockedAt >= UNREACHABLE_RETRY_TICKS",
                "automatically retry a previously blocked drop after ten minutes");
        require(pickupGoal, "private boolean isTemporarilyUnreachable(UUID itemId)", "time-limited unreachable cache");
        require(pickupGoal, "hasUnreachableItem()", "report unreachable drops instead of retrying forever");
        require(pickupGoal, "unreachableItems.clear()", "reset unreachable-item cache when collection task is disabled");
        require(pickupGoal, "CompanionWorkStatus.NO_TARGET", "pickup idle search status");
        require(localSkin, "Files.size(file)", "PNG size validation on every local skin load path");
        require(localSkin, "size > MAX_FILE_BYTES", "local skin size cap also applies to lazy reloads");
        require(localSkin, "public static ResourceLocation getTexture(UUID entityId)", "restart-safe local skin lookup");
        require(screen, "LocalSkinManager.apply(companionKey, localSkinDraft)", "GUI local PNG apply action");
        require(screen, "LocalSkinManager.openSkinFolder()", "GUI local PNG folder shortcut");
        require(screen, "companion.getWorkStatus().translationKey()", "GUI status display");
        String codec = read("com/konthaikoi/bodyguard/persistence/LifecycleSnapshotCodec.java");
        require(entity, "DATA_WORK_RADIUS", "synchronized work radius");
        require(entity, "DATA_QUEUED_WORK_COUNT", "synchronized queued work count");
        require(entity, "setQueuedWorkCount(int count)", "bounded synchronized queue count setter");
        require(service, "setQueuedWorkCount(profile.getQueuedWorkOrders().size())",
                "queue count synchronization after profile binding");
        require(screen, "bodyguard_companion.gui.queue_count", "queue count shown in central GUI header");
        require(entity, "foodUseCooldown", "self-care cooldown");
        require(entity, "candidate.getFoodProperties(this)", "item-sensitive food selection");
        require(entity, "food.getSaturationModifier()", "saturation-aware food tie-breaker");
        require(entity, "!food.getEffects().isEmpty()", "avoid consuming effect-bearing foods");
        require(entity, "this.getHealth() <= this.getMaxHealth() * 0.55F", "low-health self-care threshold");
        require(entity, "bestFood.shrink(1)", "consume one food item from Companion inventory");

        require(profile, "tag.putInt(\"WorkRadius\", workRadius)", "persistent work radius");
        require(profile, "QueuedWorkOrders", "persistent work-order queue");
        require(profile, "MAX_QUEUED_WORK_ORDERS", "bounded queue capacity");
        require(codec, "private static final int VERSION = 11", "versioned work radius, food policy, queue and corpse snapshot");
        require(service, "setWorkRadiusForOwner", "owner-authorized work radius update");
        require(packet, "case \"work_radius\"", "allow-listed work radius packet");
        require(packet, "case \"stop\" -> {",
                "dedicated emergency stop packet");
        require(packet, "boolean stoppedExplore = CompanionExplorationService.stop(player, companion)",
                "emergency stop also cancels chunk exploration");
        require(service, "stopWorkOrderForCompanion(ServerPlayer player, BodyguardEntity entity)",
                "server-side stop implementation");
        require(service, "case \"open_inventory\", \"sort_inventory\", \"mode\", \"stop\", \"work\", \"queue_work\"",
                "STOP and queue are allow-listed for management roles");
        require(service, "candidate.setWorkOrder(CompanionWorkOrder.NONE);", "stop clears the assigned task");
        require(service, "candidate.setMode(CompanionMode.STAY_GUARD);",
                "stop parks movement while retaining guard stance");
        require(screen, "send(\"stop\", \"\")", "global GUI stop action");
        require(screen, "bodyguard_companion.gui.stop", "persistent global GUI stop control");
        require(packet, "bodyguard_companion.dialogue.status.", "task-aware dialogue selection");
        require(workGoal, "MAX_PATH_CANDIDATES = 24", "bounded navigation path checks per work scan");
        require(workGoal, "FAILED_TARGET_RETRY_TICKS = 600L", "retry blocked work targets after a temporary cooldown");
        require(workGoal, "failedTargets.containsKey(immutablePos)", "look up failed targets in retry map");
        require(workGoal, "private void pruneExpiredFailedTargets()", "expire temporary work-target failures");
        require(workGoal, "failedTargets.entrySet().removeIf(entry -> now - entry.getValue() >= FAILED_TARGET_RETRY_TICKS)", "prune stale unreachable target entries");
        require(workGoal, "failedTargets.put(target.immutable(), companion.level().getGameTime())", "timestamp failed block targets");
        require(workGoal, "lastFailedTreeRootAt = companion.level().getGameTime()", "timestamp failed tree targets for retry");
        require(workGoal, "candidates.sort(Comparator.comparingDouble", "nearest work targets prioritized before pathfinding");
        require(workGoal, "if (!planting && pathChecks++ >= MAX_PATH_CANDIDATES) break;",
                "expensive pathfinding limited to a bounded candidate shortlist");
        require(workGoal, "Do not create a navigation path for every matching block",
                "block scan separated from navigation path checks");
        require(workGoal, "// findTarget() already selected and validated the approach position.",
                "reuse prevalidated work approach");
        forbid(workGoal, "approach = order == CompanionWorkOrder.PLANTING ? target : findApproach(target);",
                "avoid duplicate path creation after target selection");
        require(workGoal, "companion.getWorkRadius()", "dynamic task scan radius");
        require(screen, "send(\"work_radius\"", "GUI work radius action");

        String statusRender = "Component taskStatus = Component.translatable(companion.getWorkStatus().translationKey());";
        int statusRenderCount = 0;
        for (int position = screen.indexOf(statusRender); position >= 0;
                position = screen.indexOf(statusRender, position + statusRender.length())) {
            statusRenderCount++;
        }
        if (statusRenderCount < 2) {
            throw new AssertionError("Task status must be visible on both Overview and Work tabs.");
        }


        for (String language : List.of("en_us.json", "th_th.json")) {
            String json = Files.readString(RESOURCE_ROOT.resolve(language), StandardCharsets.UTF_8);
            for (String status : statuses) {
                require(json, "\"bodyguard_companion.work_status." + status + "\"", language + " " + status);
            }
            require(json, "\"bodyguard_companion.gui.work.status\"", language + " status label");
            require(json, "\"bodyguard_companion.gui.queue_count\"", language + " queue count label");
            require(json, "\"bodyguard_companion.gui.work_radius\"", language + " work radius label");
            require(json, "\"bodyguard_companion.gui.work_radius_smaller\"", language + " smaller radius");
            require(json, "\"bodyguard_companion.gui.work_radius_larger\"", language + " larger radius");
            require(json, "\"bodyguard_companion.work_order.build_wall\"", language + " wall task localization");
            for (String status : statuses) {
                if (!"idle".equals(status)) {
                    require(json, "\"bodyguard_companion.dialogue.status." + status + "\"",
                            language + " task dialogue " + status);
                }
            }
        }

        System.out.println("CompanionWorkStatusHarness: checked " + statuses.size()
                + " synchronized statuses and both language files.");
    }

    private static String read(String relative) throws IOException {
        return Files.readString(JAVA_ROOT.resolve(relative), StandardCharsets.UTF_8);
    }

    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }
}
