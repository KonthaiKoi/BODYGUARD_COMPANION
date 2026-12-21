package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source gate for durable death escrow before the runtime inventory is cleared. */
public final class CompanionDeathEscrowHarness {
    private CompanionDeathEscrowHarness() {}

    public static void main(String[] args) throws IOException {
        String service = read("src/main/java/com/konthaikoi/bodyguard/service/CompanionLifecycleService.java");
        String entity = read("src/main/java/com/konthaikoi/bodyguard/entity/BodyguardEntity.java");
        String profile = read("src/main/java/com/konthaikoi/bodyguard/data/CompanionProfile.java");
        String codec = read("src/main/java/com/konthaikoi/bodyguard/persistence/LifecycleSnapshotCodec.java");

        int capture = service.indexOf("candidate.setLoadout(entity.saveLoadout())");
        int prepare = service.indexOf("append(journal, CompanionJournal.RecordType.PREPARE, operationId, candidate)", capture);
        int commit = service.indexOf("append(journal, CompanionJournal.RecordType.COMMIT, operationId, candidate)", prepare);
        int clear = service.indexOf("entity.clearCompanionLoadout()", commit);
        if (capture < 0 || prepare < 0 || commit < 0 || clear < 0
                || !(capture < prepare && prepare < commit && commit < clear)) {
            throw new AssertionError("Death escrow must be captured, PREPAREd and COMMITted before runtime inventory is cleared.");
        }
        require(service, "remains.getOrCreateTag().putUUID(\"CompanionId\", candidate.getCompanionId())",
                "remains marker ties to stable Companion identity");
        require(service, "DeathGeneration", "remains marker binds the dead generation");
        require(entity, "public CompoundTag saveLoadout()", "serialize all Companion storage");
        require(entity, "public void clearCompanionLoadout()", "clear runtime loadout after escrow commit");
        require(profile, "loadout = snapshot.loadout()", "restore escrow from journal replay");
        require(profile, "public void markDead()", "death is permanent and has no timer");
        forbid(profile, "reviveAtGameTime", "revive timer field or accessor");
        forbid(profile, "ReviveAtGameTime", "persisted revive timer");
        require(profile, 'tag.putInt("SchemaVersion", 12)', "profile schema records timer removal");
        require(codec, "MAX_LOADOUT_BYTES = 900 * 1024", "bound the maximum serialized loadout size");
        require(codec, "NbtIo.read(loadoutInput, new NbtAccounter(MAX_LOADOUT_BYTES))",
                "decode NBT using a bounded NBT accounter");
        if (service.substring(prepare, clear).contains("entity.dropCompanionLoadout()")) {
            throw new AssertionError("The durable success path must not drop an additional copy of escrowed items.");
        }
        require(service, "if (journal == null || journal.isReadOnly())", "fallback drops when no durable journal is available");
        require(service, "if (!prepared)", "fallback drops when the PREPARE record was not durable");
        require(service, "entity.dropCompanionLoadout()", "retain an item-drop fallback only when escrow cannot be prepared");
        System.out.println("CompanionDeathEscrowHarness: journal ordering and loadout persistence gates passed.");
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
