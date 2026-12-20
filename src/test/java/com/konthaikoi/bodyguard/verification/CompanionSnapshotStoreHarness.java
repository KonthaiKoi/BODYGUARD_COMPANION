package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.persistence.CompanionSnapshotStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

/** Tests the production snapshot store with disposable directories. */
public final class CompanionSnapshotStoreHarness {
    private CompanionSnapshotStoreHarness() {}

    public static void main(String[] args) throws Exception {
        int count = 0;
        emptyStoreLoadsEmpty(); count++;
        writeAndReopen(); count++;
        previousSnapshotRecoversCorruptCurrent(); count++;
        staleSequenceIsRejected(); count++;
        corruptCurrentIsPreservedInQuarantine(); count++;
        writeRequiresOpeningThread(); count++;
        staleTemporaryFileIsQuarantined(); count++;
        System.out.println("CompanionSnapshotStoreHarness: " + count + " scenarios passed.");
    }

    private static void emptyStoreLoadsEmpty() throws Exception {
        Path root = Files.createTempDirectory("bgc-snapshot-empty-");
        try (var ignored = new Scope(root)) {
            var store = CompanionSnapshotStore.open(root);
            check(store.loadLatest().isEmpty(), "new store must be empty");
        } finally { deleteTree(root); }
    }

    private static void writeAndReopen() throws Exception {
        Path root = Files.createTempDirectory("bgc-snapshot-reopen-");
        try {
            var store = CompanionSnapshotStore.open(root);
            byte[] payload = {1, 4, 9, 16};
            store.write(new CompanionSnapshotStore.Snapshot(5, payload));
            try (var reopened = CompanionSnapshotStore.open(root)) {
                var loaded = reopened.loadLatest().orElseThrow();
                check(loaded.coveredSequence() == 5, "covered sequence retained");
                check(Arrays.equals(loaded.payload(), payload), "snapshot payload retained");
            }
        } finally { deleteTree(root); }
    }

    private static void previousSnapshotRecoversCorruptCurrent() throws Exception {
        Path root = Files.createTempDirectory("bgc-snapshot-fallback-");
        try {
            var store = CompanionSnapshotStore.open(root);
            store.write(new CompanionSnapshotStore.Snapshot(3, new byte[] {3}));
            store.write(new CompanionSnapshotStore.Snapshot(8, new byte[] {8}));
            Path current = store.directory().resolve("snapshot-current.dat");
            byte[] bytes = Files.readAllBytes(current);
            bytes[bytes.length - 1] ^= 0x44;
            Files.write(current, bytes);
            var loaded = store.loadLatest().orElseThrow();
            check(loaded.coveredSequence() == 3, "falls back to previous validated snapshot");
            check(Arrays.equals(loaded.payload(), new byte[] {3}), "previous payload retained");
        } finally { deleteTree(root); }
    }

    private static void staleSequenceIsRejected() throws Exception {
        Path root = Files.createTempDirectory("bgc-snapshot-stale-");
        try {
            var store = CompanionSnapshotStore.open(root);
            store.write(new CompanionSnapshotStore.Snapshot(7, new byte[] {7}));
            expectFailure(() -> store.write(new CompanionSnapshotStore.Snapshot(6, new byte[] {6})));
            check(store.loadLatest().orElseThrow().coveredSequence() == 7, "newer current preserved");
        } finally { deleteTree(root); }
    }

    private static void corruptCurrentIsPreservedInQuarantine() throws Exception {
        Path root = Files.createTempDirectory("bgc-snapshot-quarantine-");
        try {
            var store = CompanionSnapshotStore.open(root);
            store.write(new CompanionSnapshotStore.Snapshot(2, new byte[] {2}));
            Path current = store.directory().resolve("snapshot-current.dat");
            Files.write(current, new byte[] {0, 1, 2});
            expectFailure(() -> store.write(new CompanionSnapshotStore.Snapshot(9, new byte[] {9})));
            check(Files.exists(current), "writer must not replace corrupt authoritative path");
            Path quarantine = root.resolve("data/bodyguard_companion/quarantine");
            try (var files = Files.list(quarantine)) {
                check(files.findAny().isEmpty(), "writer does not silently quarantine corruption");
            }
        } finally { deleteTree(root); }
    }

    private static void writeRequiresOpeningThread() throws Exception {
        Path root = Files.createTempDirectory("bgc-snapshot-thread-");
        try {
            var store = CompanionSnapshotStore.open(root);
            final Throwable[] failure = new Throwable[1];
            Thread worker = new Thread(() -> {
                try { store.write(new CompanionSnapshotStore.Snapshot(1, new byte[] {1})); }
                catch (Throwable e) { failure[0] = e; }
            });
            worker.start();
            worker.join();
            check(failure[0] instanceof IOException, "off-thread writes must be rejected");
            check(store.loadLatest().isEmpty(), "off-thread write must not create a snapshot");
        } finally { deleteTree(root); }
    }

    private static void staleTemporaryFileIsQuarantined() throws Exception {
        Path root = Files.createTempDirectory("bgc-snapshot-temp-");
        try {
            var store = CompanionSnapshotStore.open(root);
            Files.write(store.directory().resolve("snapshot-next.tmp"), new byte[] {0, 9});
            store.write(new CompanionSnapshotStore.Snapshot(1, new byte[] {1}));
            try (var files = Files.list(root.resolve("data/bodyguard_companion/quarantine"))) {
                check(files.anyMatch(p -> p.getFileName().toString().startsWith("stale-snapshot-")),
                        "stale temporary file preserved in quarantine");
            }
        } finally { deleteTree(root); }
    }

    private static void expectFailure(Checked action) throws Exception {
        try { action.run(); throw new AssertionError("Expected IOException"); }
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
    private static final class Scope implements AutoCloseable {
        private final Path root;
        private Scope(Path root) { this.root = root; }
        @Override public void close() {}
    }
}
