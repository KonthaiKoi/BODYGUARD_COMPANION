package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Source regression checks for durable, server-authoritative profile mutations. */
public final class CompanionProfileMutationHarness {
    private CompanionProfileMutationHarness() {}

    public static void main(String[] args) throws IOException {
        String service = Files.readString(Path.of("src/main/java/com/konthaikoi/bodyguard/service/CompanionLifecycleService.java"),
                StandardCharsets.UTF_8);
        for (String method : new String[] {
                "setDisplayNameForOwner", "setSkinSourceForOwner", "setFollowTargetForOwner",
                "setFollowDistanceForOwner", "setWorkRadiusForOwner", "setPickupItemForOwner",
                "setModeForOwner", "setWorkOrderForOwner"
        }) {
            String body = methodBody(service, method);
            require(body, "commitProfileMutation(", method + " must commit through the journal");
            require(body, "CompanionJournal journal = JOURNALS.get(server)",
                    method + " must require a server journal");
            require(body, "journal == null || journal.isReadOnly()",
                    method + " must fail closed without writable persistence");
            forbid(body, "writeSnapshotIfSafe(", method + " must not rely on snapshots without a journal transaction");
        }

        String transaction = methodBody(service, "private static boolean commitProfileMutation");
        int prepare = transaction.indexOf("RecordType.PREPARE");
        int save = transaction.indexOf("data.putProfile(candidate)");
        int runtime = transaction.indexOf("bindRuntimeState(entity, candidate)");
        int commit = transaction.indexOf("RecordType.COMMIT");
        if (prepare < 0 || save < prepare || runtime < 0 || commit < runtime) {
            throw new AssertionError("Profile mutation must PREPARE before publishing and COMMIT after runtime binding.");
        }
        require(transaction, "candidate.markError()", "unresolved mutation must lock the profile for recovery");
        System.out.println("CompanionProfileMutationHarness: settings use durable PREPARE/COMMIT transactions.");
    }

    private static String methodBody(String source, String name) {
        int nameIndex = source.indexOf(name + "(");
        if (nameIndex < 0) throw new AssertionError("Missing method " + name);
        int start = source.lastIndexOf("    public static", nameIndex);
        if (start < 0) start = source.lastIndexOf("    private static", nameIndex);
        int brace = source.indexOf('{', nameIndex);
        if (start < 0 || brace < 0) throw new AssertionError("Could not locate method body " + name);
        int depth = 0;
        for (int i = brace; i < source.length(); i++) {
            if (source.charAt(i) == '{') depth++;
            else if (source.charAt(i) == '}' && --depth == 0) return source.substring(start, i + 1);
        }
        throw new AssertionError("Unterminated method " + name);
    }

    private static void require(String source, String fragment, String label) {
        if (!source.contains(fragment)) throw new AssertionError("Missing " + label + ": " + fragment);
    }

    private static void forbid(String source, String fragment, String label) {
        if (source.contains(fragment)) throw new AssertionError("Unexpected " + label + ": " + fragment);
    }
}
