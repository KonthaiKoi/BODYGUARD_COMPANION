package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source gates for permanent, journal-backed corpse records and recovery-only interaction. */
public final class CompanionDeathEscrowHarness {
    private CompanionDeathEscrowHarness() {}

    public static void main(String[] args) throws IOException {
        String service = read("src/main/java/com/konthaikoi/bodyguard/service/CompanionLifecycleService.java");
        String profile = read("src/main/java/com/konthaikoi/bodyguard/data/CompanionProfile.java");
        String codec = read("src/main/java/com/konthaikoi/bodyguard/persistence/LifecycleSnapshotCodec.java");
        String block = read("src/main/java/com/konthaikoi/bodyguard/block/CorpseBlock.java");
        String menu = read("src/main/java/com/konthaikoi/bodyguard/menu/CorpseMenu.java");
        String container = read("src/main/java/com/konthaikoi/bodyguard/menu/CorpseRecoveryContainer.java");
        String commands = read("src/main/java/com/konthaikoi/bodyguard/command/BodyguardCommands.java");

        int capture = service.indexOf("corpseRecord.put(\"Items\", entity.saveLoadout())");
        int prepare = service.indexOf("append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate)", capture);
        int commit = service.indexOf("append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate)", prepare);
        int clear = service.indexOf("entity.clearCompanionLoadout()", commit);
        if (capture < 0 || prepare < 0 || commit < 0 || clear < 0
                || !(capture < prepare && prepare < commit && commit < clear)) {
            throw new AssertionError("Death must snapshot items, journal PREPARE/COMMIT, then clear live inventory.");
        }

        require(service, "candidate.putCorpseRecord(corpseId, corpseRecord)", "independent corpse record");
        require(service, "candidate.setLoadout(new CompoundTag())", "replacement loadout separated from corpse loot");
        require(service, "placeCorpseHandle(level, candidate, corpseId, corpseRecord)", "physical corpse handle");
        require(service, "ensureCorpseHandlesForChunk", "lazy handle reconciliation without force-loading");
        require(service, "canOpenCorpseAt", "server-side corpse ownership validation");
        require(service, "canOpenCorpseFallback", "owner-only fallback access");
        require(service, "getRecoverableCorpseFallbacks", "owner corpse record listing");
        require(service, "openCorpseRecoveryFallback", "GUI recovery without physical handle");
        require(service, "findCorpseOwnerProfile", "corpse owner identity lookup");
        require(service, "withdrawCorpseStack", "transactional corpse withdrawal");
        require(service, "PendingClaims", "durable pending claim ledger");
        require(service, "reconcileCorpseClaims", "login-time crash recovery");
        require(service, "CORPSE_RECEIPTS_KEY", "player-save withdrawal receipt");
        require(service, "insertIntoPlayerInventory", "grant only after journal commit");
        require(service, "cleanupEmptyCorpseHandles", "remove handle only after claims settle");
        require(service, "level.destroyBlock(pos, false)", "empty corpse handle cleanup");
        forbid(service, "BODYGUARD_REMAINS", "new death must not create a marker item");
        forbid(service, "dropCompanionLoadout()", "failed journal must not destroy the live loadout");

        require(profile, "public UUID getCorpseId()", "stable corpse identity");
        require(profile, "private CompoundTag corpseRecords", "profile-owned permanent corpse records");
        require(profile, "tag.put(\"CorpseRecords\", corpseRecords.copy())", "SavedData corpse persistence");
        require(profile, "public void markDead()", "permanent death state");
        forbid(profile, "reviveAtGameTime", "revive timer field or accessor");
        forbid(profile, "ReviveAtGameTime", "persisted revive timer");

        require(codec, "private static final int VERSION = 11", "journal schema for corpse records");
        require(codec, "snapshot.corpseRecords()", "corpse records encoded in journal payload");
        require(codec, "corpseRecords = NbtIo.read", "corpse records decoded from journal payload");
        require(block, "new CorpseMenu", "right-click opens corpse recovery UI");
        require(menu, "mayPlace(ItemStack stack) { return false; }", "recovery UI cannot deposit or duplicate items");
        require(container, "requestWithdrawal", "withdrawals use explicit transactional requests");
        require(container, "reloadFromRecord", "visual inventory reloads from authoritative record");
        String menuSource = read("src/main/java/com/konthaikoi/bodyguard/menu/CorpseMenu.java");
        require(menuSource, "public void clicked", "all click types are intercepted");
        require(menuSource, "container.requestWithdrawal", "withdraw GUI calls transactional withdrawal");
        require(menuSource, "return ItemStack.EMPTY", "vanilla quick-move cannot bypass transactions");
        require(menuSource, "data.readBoolean()", "physical/fallback menu mode is explicit");
        require(menuSource, "canOpenCorpseFallback", "fallback GUI stays owner-authorized");
        require(container, "CompanionLifecycleService.withdrawCorpseStack", "both recovery paths use same transaction");
        require(commands, "Commands.literal(\"corpse\")", "owner recovery commands");
        require(commands, "Commands.literal(\"list\")", "corpse fallback listing");
        require(commands, "Commands.literal(\"recover\")", "corpse fallback opening");

        System.out.println("CompanionDeathEscrowHarness: permanent corpse and recovery source gates passed.");
    }

    private static String read(String path) throws IOException {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }

    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }
}
