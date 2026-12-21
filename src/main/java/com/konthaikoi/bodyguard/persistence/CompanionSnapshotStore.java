package com.konthaikoi.bodyguard.persistence;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.zip.CRC32C;

/**
 * Validated, versioned snapshot storage for the Companion journal.
 *
 * Snapshot payloads are opaque to this class; the domain layer owns their
 * schema and migration. Journal segments are never deleted here. Every write
 * is restricted to the thread that opened the store.
 */
public final class CompanionSnapshotStore {
    private static final byte[] MAGIC = {'B', 'G', 'S', 'N'};
    private static final int VERSION = 1;
    private static final int HEADER_BYTES = 20;
    private static final int TRAILER_BYTES = 4;
    private static final int MAX_PAYLOAD_BYTES = 64 * 1024 * 1024;

    public record Snapshot(long coveredSequence, byte[] payload) {
        public Snapshot {
            if (coveredSequence < 0) throw new IllegalArgumentException("coveredSequence must be non-negative");
            if (payload == null || payload.length > MAX_PAYLOAD_BYTES)
                throw new IllegalArgumentException("snapshot payload is null or too large");
            payload = Arrays.copyOf(payload, payload.length);
        }
        @Override public byte[] payload() { return Arrays.copyOf(payload, payload.length); }
    }

    private final Path root;
    private final Path directory;
    private final Path quarantine;
    private final Path current;
    private final Path previous;
    private final Path temporary;
    private final Thread ownerThread;

    private CompanionSnapshotStore(Path worldRoot) throws IOException {
        this.ownerThread = Thread.currentThread();
        this.root = worldRoot.toRealPath();
        Path data = root.resolve("data").resolve("bodyguard_companion").normalize();
        this.directory = data.resolve("snapshots").normalize();
        this.quarantine = data.resolve("quarantine").normalize();
        if (!directory.startsWith(root) || !quarantine.startsWith(root))
            throw new IOException("Snapshot path escapes world save root");
        Files.createDirectories(directory);
        Files.createDirectories(quarantine);
        Path dataRoot = root.resolve("data");
        if (Files.isSymbolicLink(dataRoot) || Files.isSymbolicLink(data)
                || Files.isSymbolicLink(directory) || Files.isSymbolicLink(quarantine)
                || !data.toRealPath().startsWith(root)
                || !directory.toRealPath().startsWith(root)
                || !quarantine.toRealPath().startsWith(root))
            throw new IOException("Snapshot paths must remain inside world save root and cannot be symbolic links");
        this.current = directory.resolve("snapshot-current.dat");
        this.previous = directory.resolve("snapshot-previous.dat");
        this.temporary = directory.resolve("snapshot-next.tmp");
    }

    public static CompanionSnapshotStore open(Path worldSaveRoot) throws IOException {
        if (worldSaveRoot == null) throw new IllegalArgumentException("worldSaveRoot");
        Files.createDirectories(worldSaveRoot);
        return new CompanionSnapshotStore(worldSaveRoot);
    }

    /**
     * Returns the newest valid snapshot. If current is corrupt, its bytes are
     * preserved in quarantine and the previous validated snapshot is used.
     */
    public Optional<Snapshot> loadLatest() throws IOException {
        if (Files.exists(current)) {
            try {
                return Optional.of(readValidated(current));
            } catch (IOException invalidCurrent) {
                quarantineFile(current, "invalid-current-snapshot");
            }
        }
        if (Files.exists(previous)) {
            try {
                return Optional.of(readValidated(previous));
            } catch (IOException invalidPrevious) {
                quarantineFile(previous, "invalid-previous-snapshot");
                throw new IOException("No valid Companion snapshot remains; journal replay is required", invalidPrevious);
            }
        }
        return Optional.empty();
    }

    /**
     * Writes and validates the next snapshot, preserves the current snapshot
     * as previous, then atomically replaces current. Does not compact/delete
     * any journal segment.
     */
    public void write(Snapshot snapshot) throws IOException {
        requireOwnerThread();
        if (snapshot == null) throw new IllegalArgumentException("snapshot");
        Path baseline = Files.exists(current) ? current : (Files.exists(previous) ? previous : null);
        if (baseline != null) {
            Snapshot old = readValidated(baseline);
            if (snapshot.coveredSequence() < old.coveredSequence())
                throw new IOException("Refusing stale/non-increasing snapshot sequence");
        }

        if (Files.exists(temporary)) {
            Path stale = quarantine.resolve("stale-snapshot-" + Instant.now().toEpochMilli() + ".tmp");
            Files.move(temporary, stale);
        }

        byte[] encoded = encode(snapshot);
        writeAndForce(temporary, encoded);
        Snapshot staged = readValidated(temporary);
        if (staged.coveredSequence() != snapshot.coveredSequence()
                || !Arrays.equals(staged.payload(), snapshot.payload()))
            throw new IOException("Staged snapshot validation mismatch");

        if (Files.exists(current)) {
            Path previousTemp = directory.resolve("snapshot-previous.tmp");
            Files.deleteIfExists(previousTemp);
            Files.copy(current, previousTemp);
            forceExistingFile(previousTemp);
            Snapshot previousCheck = readValidated(previousTemp);
            if (previousCheck.coveredSequence() > snapshot.coveredSequence())
                throw new IOException("Previous snapshot sequence is not older than the next snapshot");
            Files.move(previousTemp, previous, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        }

        Files.move(temporary, current, StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        Snapshot committed = readValidated(current);
        if (committed.coveredSequence() != snapshot.coveredSequence()
                || !Arrays.equals(committed.payload(), snapshot.payload()))
            throw new IOException("Replaced snapshot failed post-move validation");
    }

    public Path directory() { return directory; }

    private Snapshot readValidated(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) throw new IOException("Snapshot symlink rejected");
        long size = Files.size(path);
        if (size < HEADER_BYTES + TRAILER_BYTES
                || size > HEADER_BYTES + (long) MAX_PAYLOAD_BYTES + TRAILER_BYTES)
            throw new IOException("Snapshot size outside configured limits");
        return decode(Files.readAllBytes(path));
    }

    private static byte[] encode(Snapshot snapshot) {
        byte[] payload = snapshot.payload();
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_BYTES + payload.length + TRAILER_BYTES)
                .order(ByteOrder.BIG_ENDIAN);
        buffer.put(MAGIC).putInt(VERSION).putLong(snapshot.coveredSequence())
                .putInt(payload.length).put(payload);
        CRC32C crc = new CRC32C();
        crc.update(buffer.array(), 0, buffer.position());
        buffer.putInt((int) crc.getValue());
        return buffer.array();
    }

    private static Snapshot decode(byte[] bytes) throws IOException {
        if (bytes.length < HEADER_BYTES + TRAILER_BYTES)
            throw new IOException("Snapshot is truncated");
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        byte[] magic = new byte[4];
        buffer.get(magic);
        if (!Arrays.equals(magic, MAGIC)) throw new IOException("Snapshot magic mismatch");
        if (buffer.getInt() != VERSION) throw new IOException("Unsupported snapshot version");
        long sequence = buffer.getLong();
        int length = buffer.getInt();
        if (sequence < 0 || length < 0 || length > MAX_PAYLOAD_BYTES
                || bytes.length != HEADER_BYTES + length + TRAILER_BYTES)
            throw new IOException("Snapshot header/length invalid");
        byte[] payload = new byte[length];
        buffer.get(payload);
        int storedCrc = buffer.getInt();
        CRC32C crc = new CRC32C();
        crc.update(bytes, 0, bytes.length - TRAILER_BYTES);
        if ((int) crc.getValue() != storedCrc) throw new IOException("Snapshot CRC32C mismatch");
        return new Snapshot(sequence, payload);
    }

    private static void writeAndForce(Path path, byte[] bytes) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
    }

    private static void forceExistingFile(Path path) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private void quarantineFile(Path path, String reason) throws IOException {
        Path target = quarantine.resolve(reason + "-" + Instant.now().toEpochMilli() + ".bin");
        Files.move(path, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private void requireOwnerThread() throws IOException {
        if (Thread.currentThread() != ownerThread)
            throw new IOException("Snapshot writes must run on the owning server thread");
    }
}
