package com.konthaikoi.bodyguard.verification;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.zip.CRC32C;

/**
 * Test-only Stage C snapshot/compaction interruption harness.
 * Uses disposable temporary files and does not touch production world data.
 */
public final class JournalSnapshotCompactionHarness {
    private static final byte[] MAGIC = {'B', 'G', 'S', 'N'};
    private static final int VERSION = 1;
    private static final int MAX_PAYLOAD = 1024 * 1024;

    private JournalSnapshotCompactionHarness() {}

    public static void main(String[] args) throws Exception {
        int scenarios = 0;
        verifyFailurePreservesOldSnapshot(Fault.BEFORE_TEMP_WRITE); scenarios++;
        verifyFailurePreservesOldSnapshot(Fault.PARTIAL_TEMP_WRITE); scenarios++;
        verifyFailurePreservesOldSnapshot(Fault.TRUNCATED_TEMP); scenarios++;
        verifyFailurePreservesOldSnapshot(Fault.INVALID_CHECKSUM); scenarios++;
        verifyFailurePreservesOldSnapshot(Fault.ATOMIC_MOVE_UNSUPPORTED); scenarios++;
        verifyFailurePreservesOldSnapshot(Fault.REPLACEMENT_FAILURE); scenarios++;
        verifyFailurePreservesOldSnapshot(Fault.CRASH_BEFORE_REPLACE); scenarios++;
        verifyReplacementRetainsJournalUntilValidated(); scenarios++;
        verifySuccessfulCompactionCleansJournalOnlyAfterValidation(); scenarios++;
        verifyInvalidSnapshotRejected(); scenarios++;
        System.out.println("JournalSnapshotCompactionHarness: " + scenarios + " scenarios passed.");
    }

    private static void verifyFailurePreservesOldSnapshot(Fault fault) throws Exception {
        Path dir = Files.createTempDirectory("bgc-snapshot-fault-");
        try {
            Path snapshot = dir.resolve("snapshot.bin");
            Path journal = dir.resolve("segment-1.log");
            byte[] oldBytes = encode(4, new byte[] {1, 2, 3});
            Files.write(snapshot, oldBytes);
            Files.write(journal, new byte[] {9, 8, 7});
            expectFailure(() -> compact(dir, new Snapshot(9, new byte[] {4, 5, 6}), fault),
                    "fault must interrupt compaction: " + fault);
            check(Arrays.equals(Files.readAllBytes(snapshot), oldBytes),
                    "previous snapshot must remain byte-identical after " + fault);
            check(decode(Files.readAllBytes(snapshot)).sequence == 4,
                    "previous snapshot must remain valid after " + fault);
            check(Files.exists(journal), "journal must remain after " + fault);
        } finally {
            deleteTree(dir);
        }
    }

    private static void verifyReplacementRetainsJournalUntilValidated() throws Exception {
        Path dir = Files.createTempDirectory("bgc-snapshot-after-replace-");
        try {
            Path snapshot = dir.resolve("snapshot.bin");
            Path journal = dir.resolve("segment-1.log");
            Files.write(snapshot, encode(4, new byte[] {1}));
            Files.write(journal, new byte[] {7, 7, 7});
            expectFailure(() -> compact(dir, new Snapshot(9, new byte[] {2, 3}), Fault.AFTER_REPLACE_BEFORE_CLEANUP),
                    "simulated interruption after replacement");
            check(decode(Files.readAllBytes(snapshot)).sequence == 9,
                    "new snapshot must be valid after replacement");
            check(Files.exists(journal), "journal must remain until replacement snapshot is reopened and validated");
            Snapshot reopened = decode(Files.readAllBytes(snapshot));
            check(reopened.sequence == 9, "reopened snapshot sequence must match");
            Files.delete(journal);
            check(!Files.exists(journal), "journal cleanup may follow successful validation");
        } finally {
            deleteTree(dir);
        }
    }

    private static void verifySuccessfulCompactionCleansJournalOnlyAfterValidation() throws Exception {
        Path dir = Files.createTempDirectory("bgc-snapshot-success-");
        try {
            Path snapshot = dir.resolve("snapshot.bin");
            Path journal = dir.resolve("segment-1.log");
            Files.write(snapshot, encode(2, new byte[] {1}));
            Files.write(journal, new byte[] {5, 4, 3});
            compact(dir, new Snapshot(6, new byte[] {8, 9}), null);
            check(decode(Files.readAllBytes(snapshot)).sequence == 6, "replacement snapshot is valid");
            check(!Files.exists(journal), "journal cleaned only after reopening and validating snapshot");
        } finally {
            deleteTree(dir);
        }
    }

    private static void verifyInvalidSnapshotRejected() throws Exception {
        byte[] valid = encode(1, new byte[] {1, 2});
        byte[] corrupt = Arrays.copyOf(valid, valid.length);
        corrupt[corrupt.length - 1] ^= 0x55;
        expectFailure(() -> decode(corrupt), "invalid snapshot checksum must fail closed");
        expectFailure(() -> decode(Arrays.copyOf(valid, valid.length - 2)),
                "truncated snapshot must fail closed");
    }

    private static void compact(Path dir, Snapshot next, Fault fault) throws Exception {
        Path target = dir.resolve("snapshot.bin");
        Path temp = dir.resolve("snapshot.bin.tmp");
        Path journal = dir.resolve("segment-1.log");
        byte[] bytes = encode(next.sequence, next.payload);

        if (fault == Fault.BEFORE_TEMP_WRITE) throw new IOException("injected before temp write");
        if (fault == Fault.PARTIAL_TEMP_WRITE) {
            try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                channel.write(ByteBuffer.wrap(bytes, 0, Math.max(1, bytes.length / 2)));
                channel.force(true);
            }
            throw new IOException("injected partial temp write");
        }
        if (fault == Fault.TRUNCATED_TEMP) {
            Files.write(temp, Arrays.copyOf(bytes, bytes.length - 2));
        } else if (fault == Fault.INVALID_CHECKSUM) {
            byte[] corrupt = Arrays.copyOf(bytes, bytes.length);
            corrupt[corrupt.length - 1] ^= 0x01;
            writeAndForce(temp, corrupt);
        } else {
            writeAndForce(temp, bytes);
        }

        if (fault == Fault.TRUNCATED_TEMP || fault == Fault.INVALID_CHECKSUM) {
            decode(Files.readAllBytes(temp));
        }
        decode(Files.readAllBytes(temp));
        if (fault == Fault.ATOMIC_MOVE_UNSUPPORTED) {
            throw new AtomicMoveNotSupportedException(temp.toString(), target.toString(), "injected");
        }
        if (fault == Fault.REPLACEMENT_FAILURE) throw new IOException("injected replacement failure");
        if (fault == Fault.CRASH_BEFORE_REPLACE) throw new IOException("simulated interruption before replacement");

        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        if (fault == Fault.AFTER_REPLACE_BEFORE_CLEANUP) {
            throw new IOException("simulated interruption after replacement before cleanup");
        }

        Snapshot reopened = decode(Files.readAllBytes(target));
        if (reopened.sequence != next.sequence) throw new IOException("reopened snapshot sequence mismatch");
        if (Files.exists(journal)) Files.delete(journal);
    }

    private static void writeAndForce(Path path, byte[] bytes) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
    }

    private static byte[] encode(long sequence, byte[] payload) {
        if (payload.length > MAX_PAYLOAD) throw new IllegalArgumentException("payload too large");
        ByteBuffer buffer = ByteBuffer.allocate(4 + 4 + 8 + 4 + payload.length + 4)
                .order(ByteOrder.BIG_ENDIAN);
        buffer.put(MAGIC).putInt(VERSION).putLong(sequence).putInt(payload.length).put(payload);
        CRC32C crc = new CRC32C();
        crc.update(buffer.array(), 0, buffer.position());
        buffer.putInt((int) crc.getValue());
        return buffer.array();
    }

    private static Snapshot decode(byte[] bytes) throws IOException {
        if (bytes.length < 24) throw new IOException("snapshot truncated");
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        byte[] magic = new byte[4];
        buffer.get(magic);
        if (!Arrays.equals(magic, MAGIC)) throw new IOException("snapshot magic mismatch");
        if (buffer.getInt() != VERSION) throw new IOException("snapshot version unsupported");
        long sequence = buffer.getLong();
        int length = buffer.getInt();
        if (length < 0 || length > MAX_PAYLOAD) throw new IOException("snapshot payload length invalid");
        if (bytes.length != 24 + length) throw new IOException("snapshot length mismatch");
        byte[] payload = new byte[length];
        buffer.get(payload);
        int storedCrc = buffer.getInt();
        CRC32C crc = new CRC32C();
        crc.update(bytes, 0, bytes.length - 4);
        if ((int) crc.getValue() != storedCrc) throw new IOException("snapshot checksum mismatch");
        return new Snapshot(sequence, payload);
    }

    private static void expectFailure(Checked action, String message) throws Exception {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (IOException expected) {
            // Expected fail-closed behavior.
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            paths.sorted((a, b) -> b.compareTo(a)).forEach(path -> {
                try { Files.deleteIfExists(path); }
                catch (IOException e) { throw new RuntimeException(e); }
            });
        }
    }

    private enum Fault {
        BEFORE_TEMP_WRITE, PARTIAL_TEMP_WRITE, TRUNCATED_TEMP, INVALID_CHECKSUM,
        ATOMIC_MOVE_UNSUPPORTED, REPLACEMENT_FAILURE, CRASH_BEFORE_REPLACE,
        AFTER_REPLACE_BEFORE_CLEANUP
    }

    @FunctionalInterface
    private interface Checked { void run() throws Exception; }

    private static final class Snapshot {
        private final long sequence;
        private final byte[] payload;
        private Snapshot(long sequence, byte[] payload) {
            this.sequence = sequence;
            this.payload = Arrays.copyOf(payload, payload.length);
        }
    }
}
