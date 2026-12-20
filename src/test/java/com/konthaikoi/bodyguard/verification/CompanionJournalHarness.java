package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.persistence.CompanionJournal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;

/** Test-only checks for the production journal storage component. */
public final class CompanionJournalHarness {
    private CompanionJournalHarness() {}

    public static void main(String[] args) throws Exception {
        int scenarios = 0;
        appendAndReopen(); scenarios++;
        duplicateOperationIsIdempotent(); scenarios++;
        conflictingOperationFailsClosed(); scenarios++;
        tornTailIsBackedUpAndTruncated(); scenarios++;
        checksumCorruptionQuarantines(); scenarios++;
        segmentRotationKeepsSequence(); scenarios++;
        terminalPhaseRequiresPrepare(); scenarios++;
        secondTerminalPhaseRejected(); scenarios++;
        offThreadAppendRejected(); scenarios++;
        System.out.println("CompanionJournalHarness: " + scenarios + " scenarios passed.");
    }

    private static void appendAndReopen() throws Exception {
        Path root = Files.createTempDirectory("bgc-production-journal-");
        try {
            UUID op = UUID.randomUUID(), companion = UUID.randomUUID();
            try (CompanionJournal journal = CompanionJournal.open(root)) {
                journal.append(CompanionJournal.RecordType.PREPARE, op, companion, 0, new byte[] {1, 2});
                journal.append(CompanionJournal.RecordType.COMMIT, op, companion, 1, new byte[] {3});
            }
            try (CompanionJournal reopened = CompanionJournal.open(root)) {
                check(reopened.records().size() == 2, "PREPARE and COMMIT with the same operation ID replay");
                check(reopened.nextSequence() == 3, "sequence resumes");
                check(Arrays.equals(reopened.records().get(0).payload(), new byte[] {1, 2}), "payload retained");
            }
        } finally { deleteTree(root); }
    }

    private static void duplicateOperationIsIdempotent() throws Exception {
        Path root = Files.createTempDirectory("bgc-journal-idempotent-");
        try (CompanionJournal journal = CompanionJournal.open(root)) {
            UUID op = UUID.randomUUID(), companion = UUID.randomUUID();
            var first = journal.append(CompanionJournal.RecordType.PREPARE, op, companion, 0, new byte[] {9});
            var second = journal.append(CompanionJournal.RecordType.PREPARE, op, companion, 0, new byte[] {9});
            check(first.sequence() == second.sequence(), "duplicate returns original record");
            check(journal.records().size() == 1, "duplicate is not appended twice");
        } finally { deleteTree(root); }
    }

    private static void conflictingOperationFailsClosed() throws Exception {
        Path root = Files.createTempDirectory("bgc-journal-conflict-");
        try (CompanionJournal journal = CompanionJournal.open(root)) {
            UUID op = UUID.randomUUID(), companion = UUID.randomUUID();
            journal.append(CompanionJournal.RecordType.PREPARE, op, companion, 0, new byte[] {1});
            expectFailure(() -> journal.append(CompanionJournal.RecordType.PREPARE, op,
                    companion, 0, new byte[] {2}));
            check(journal.isReadOnly(), "conflict makes journal read-only");
        } finally { deleteTree(root); }
    }

    private static void tornTailIsBackedUpAndTruncated() throws Exception {
        Path root = Files.createTempDirectory("bgc-journal-torn-");
        try (CompanionJournal journal = CompanionJournal.open(root)) {
            journal.append(CompanionJournal.RecordType.PREPARE, UUID.randomUUID(),
                    UUID.randomUUID(), 0, new byte[] {1, 2, 3});
        }
        Path segment = root.resolve("data/bodyguard_companion/journal/segment-000000000001.log");
        Files.write(segment, new byte[] {'B', 'G', 'C', 'J', 0}, java.nio.file.StandardOpenOption.APPEND);
        try (CompanionJournal reopened = CompanionJournal.open(root)) {
            check(reopened.records().size() == 1, "valid prefix retained");
        }
        Path quarantine = root.resolve("data/bodyguard_companion/quarantine");
        try (var files = Files.list(quarantine)) {
            check(files.anyMatch(p -> p.getFileName().toString().startsWith("torn-tail-")),
                    "torn suffix backup exists");
        }
        check(Files.size(segment) > 16, "segment retains header and committed record");
        deleteTree(root);
    }

    private static void checksumCorruptionQuarantines() throws Exception {
        Path root = Files.createTempDirectory("bgc-journal-corrupt-");
        try (CompanionJournal journal = CompanionJournal.open(root)) {
            journal.append(CompanionJournal.RecordType.PREPARE, UUID.randomUUID(),
                    UUID.randomUUID(), 0, new byte[] {4, 5});
        }
        Path segment = root.resolve("data/bodyguard_companion/journal/segment-000000000001.log");
        byte[] bytes = Files.readAllBytes(segment);
        bytes[bytes.length - 1] ^= 0x33;
        Files.write(segment, bytes);
        expectFailure(() -> CompanionJournal.open(root));
        Path quarantine = root.resolve("data/bodyguard_companion/quarantine");
        try (var paths = Files.walk(quarantine)) {
            check(paths.anyMatch(p -> p.getFileName().toString().contains("record-checksum-mismatch")),
                    "corrupt journal copy quarantined");
        }
        deleteTree(root);
    }

    private static void segmentRotationKeepsSequence() throws Exception {
        Path root = Files.createTempDirectory("bgc-journal-rotation-");
        try (CompanionJournal journal = CompanionJournal.open(root)) {
            byte[] payload = new byte[900_000];
            for (int i = 0; i < 10; i++) {
                journal.append(CompanionJournal.RecordType.PREPARE, UUID.randomUUID(),
                        UUID.randomUUID(), i, payload);
            }
            check(journal.nextSequence() == 11, "sequence after rotation");
        }
        try (CompanionJournal reopened = CompanionJournal.open(root)) {
            check(reopened.records().size() == 10, "all rotated records replay");
        } finally { deleteTree(root); }
    }


    private static void terminalPhaseRequiresPrepare() throws Exception {
        Path root = Files.createTempDirectory("bgc-journal-order-");
        try (CompanionJournal journal = CompanionJournal.open(root)) {
            expectFailure(() -> journal.append(CompanionJournal.RecordType.COMMIT,
                    UUID.randomUUID(), UUID.randomUUID(), 0, new byte[0]));
            check(journal.isReadOnly(), "invalid phase order must make journal read-only");
        } finally { deleteTree(root); }
    }

    private static void secondTerminalPhaseRejected() throws Exception {
        Path root = Files.createTempDirectory("bgc-journal-terminal-");
        try (CompanionJournal journal = CompanionJournal.open(root)) {
            UUID op = UUID.randomUUID(), companion = UUID.randomUUID();
            journal.append(CompanionJournal.RecordType.PREPARE, op, companion, 0, new byte[] {1});
            journal.append(CompanionJournal.RecordType.COMMIT, op, companion, 0, new byte[] {2});
            expectFailure(() -> journal.append(CompanionJournal.RecordType.ABORT,
                    op, companion, 0, new byte[] {3}));
            check(journal.isReadOnly(), "terminal operation cannot transition a second time");
        } finally { deleteTree(root); }
    }

    private static void offThreadAppendRejected() throws Exception {
        Path root = Files.createTempDirectory("bgc-journal-thread-");
        try (CompanionJournal journal = CompanionJournal.open(root)) {
            final Throwable[] failure = new Throwable[1];
            Thread worker = new Thread(() -> {
                try {
                    journal.append(CompanionJournal.RecordType.PREPARE, UUID.randomUUID(),
                            UUID.randomUUID(), 0, new byte[0]);
                } catch (Throwable error) { failure[0] = error; }
            });
            worker.start();
            worker.join();
            check(failure[0] instanceof IOException, "append must reject a non-owner thread");
            check(journal.records().isEmpty(), "off-thread append must not write a record");
        } finally { deleteTree(root); }
    }

    private static void expectFailure(Checked action) throws Exception {
        try { action.run(); throw new AssertionError("expected IOException"); }
        catch (IOException expected) { }
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            paths.sorted((a, b) -> b.compareTo(a)).forEach(path -> {
                try { Files.deleteIfExists(path); }
                catch (IOException e) { throw new java.io.UncheckedIOException(e); }
            });
        }
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
}
