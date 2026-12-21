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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.CRC32C;

/**
 * Server-process persistence journal. Call every mutating method only from the
 * logical server thread. A successful append means the complete record was
 * written and FileChannel.force(true) returned successfully; it is not a
 * universal guarantee against hardware or power-loss failure.
 *
 * This class deliberately knows nothing about Minecraft entities or gameplay.
 * The lifecycle coordinator must write PREPARE before performing side effects.
 */
public final class CompanionJournal implements AutoCloseable {
    private static final byte[] SEGMENT_MAGIC = {'B', 'G', 'C', 'S'};
    private static final byte[] RECORD_MAGIC = {'B', 'G', 'C', 'J'};
    private static final int FORMAT_VERSION = 1;
    private static final int SEGMENT_HEADER_BYTES = 16;
    private static final int RECORD_HEADER_BYTES = 60;
    private static final int RECORD_TRAILER_BYTES = 4;
    private static final int MAX_PAYLOAD_BYTES = 16 * 1024 * 1024;
    private static final long MAX_SEGMENT_BYTES = 64L * 1024L * 1024L;

    public enum RecordType {
        PREPARE(1), PHASE_UPDATE(2), COMMIT(3), ABORT(4), RECOVERY_RESOLUTION(5);
        private final int code;
        RecordType(int code) { this.code = code; }
        private static RecordType fromCode(int code) throws IOException {
            for (RecordType type : values()) if (type.code == code) return type;
            throw new IOException("Unknown mandatory journal record type: " + code);
        }
    }

    public record JournalRecord(long sequence, RecordType type, UUID operationId,
                                UUID companionId, long expectedRevision, byte[] payload) {
        public JournalRecord {
            if (sequence < 1) throw new IllegalArgumentException("sequence must be positive");
            if (type == null || operationId == null || companionId == null || payload == null)
                throw new IllegalArgumentException("record fields must not be null");
            if (payload.length > MAX_PAYLOAD_BYTES) throw new IllegalArgumentException("payload too large");
            payload = Arrays.copyOf(payload, payload.length);
        }
        @Override public byte[] payload() { return Arrays.copyOf(payload, payload.length); }
    }

    private final Path root;
    private final Thread ownerThread;
    private final Path journalDir;
    private final Path quarantineDir;
    private final List<JournalRecord> records = new ArrayList<>();
    private final Map<OperationPhase, JournalRecord> operations = new HashMap<>();
    private final Map<UUID, OperationState> transactionStates = new HashMap<>();
    private Path activeSegment;
    private long nextSequence;
    private boolean closed;
    private boolean failed;

    private CompanionJournal(Path root) throws IOException {
        this.ownerThread = Thread.currentThread();
        this.root = root.toRealPath();
        Path dataDir = this.root.resolve("data").resolve("bodyguard_companion").normalize();
        this.journalDir = dataDir.resolve("journal").normalize();
        this.quarantineDir = dataDir.resolve("quarantine").normalize();
        if (!journalDir.startsWith(this.root) || !quarantineDir.startsWith(this.root))
            throw new IOException("Journal path escapes world save root");
        Files.createDirectories(journalDir);
        Files.createDirectories(quarantineDir);
        Path dataRoot = this.root.resolve("data");
        if (Files.isSymbolicLink(dataRoot) || Files.isSymbolicLink(dataDir)
                || Files.isSymbolicLink(journalDir) || Files.isSymbolicLink(quarantineDir)
                || !dataDir.toRealPath().startsWith(this.root)
                || !journalDir.toRealPath().startsWith(this.root)
                || !quarantineDir.toRealPath().startsWith(this.root))
            throw new IOException("Journal paths must remain inside the world save root and cannot be symbolic links");
        this.nextSequence = 1L;
        loadAndRepair();
    }

    public static CompanionJournal open(Path worldSaveRoot) throws IOException {
        if (worldSaveRoot == null) throw new IllegalArgumentException("worldSaveRoot");
        Files.createDirectories(worldSaveRoot);
        return new CompanionJournal(worldSaveRoot);
    }

    /** Append and force one complete record before its caller performs a side effect. */
    public JournalRecord append(RecordType type, UUID operationId, UUID companionId,
                                long expectedRevision, byte[] payload) throws IOException {
        ensureWritable();
        JournalRecord candidate = new JournalRecord(nextSequence, type, operationId,
                companionId, expectedRevision, payload);
        OperationPhase phaseKey = new OperationPhase(operationId, type);
        JournalRecord previous = operations.get(phaseKey);
        if (previous != null) {
            if (previous.type() == type && previous.companionId().equals(companionId)
                    && previous.expectedRevision() == expectedRevision
                    && Arrays.equals(previous.payload(), candidate.payload())) return previous;
            failed = true;
            throw new IOException("Conflicting duplicate operation ID; journal is read-only");
        }

        try {
            validateTransition(type, operationId);
        } catch (IOException invalidTransition) {
            failed = true;
            throw invalidTransition;
        }

        byte[] encoded = encode(candidate);
        try {
            ensureActiveSegment(encoded.length);
            try (FileChannel channel = FileChannel.open(activeSegment,
                    StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
                ByteBuffer buffer = ByteBuffer.wrap(encoded);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
        } catch (IOException failure) {
            failed = true;
            throw new IOException("Journal append/force failed; further writes are disabled", failure);
        }

        records.add(candidate);
        operations.put(phaseKey, candidate);
        applyTransition(type, operationId);
        nextSequence++;
        return candidate;
    }

    public List<JournalRecord> records() {
        return List.copyOf(records);
    }

    public long nextSequence() { return nextSequence; }

    /** True while at least one operation still has a durable PREPARE without a terminal phase. */
    public boolean hasUnresolvedTransactions() {
        return transactionStates.containsValue(OperationState.PREPARED);
    }
    public boolean isReadOnly() { return failed || closed; }
    public Path directory() { return journalDir; }

    private void loadAndRepair() throws IOException {
        List<Path> segments = listSegments();
        long expectedSequence = 1L;
        if (segments.isEmpty()) {
            createSegment(1L);
            return;
        }
        for (int i = 0; i < segments.size(); i++) {
            Path segment = segments.get(i);
            boolean newest = i == segments.size() - 1;
            byte[] bytes = Files.readAllBytes(segment);
            if (bytes.length < SEGMENT_HEADER_BYTES) {
                if (newest && validPartialSegmentHeader(bytes, expectedSequence)) {
                    backupAndTruncate(segment, bytes, 0);
                    Files.deleteIfExists(segment);
                    if (i == 0) createSegment(expectedSequence);
                    else activeSegment = segments.get(i - 1);
                    nextSequence = expectedSequence;
                    return;
                }
                quarantineAndThrow(segments, "invalid-segment-header");
            }
            if (!validSegmentHeader(bytes, expectedSequence)) {
                quarantineAndThrow(segments, "segment-header-mismatch");
            }
            int offset = SEGMENT_HEADER_BYTES;
            while (offset < bytes.length) {
                int remaining = bytes.length - offset;
                if (remaining < RECORD_HEADER_BYTES) {
                    if (newest && validPartialRecordHeader(bytes, offset, remaining, expectedSequence)) {
                        backupAndTruncate(segment, bytes, offset);
                        break;
                    }
                    quarantineAndThrow(segments, "invalid-partial-record-header");
                }
                ByteBuffer header = ByteBuffer.wrap(bytes, offset, remaining).order(ByteOrder.BIG_ENDIAN);
                for (byte value : RECORD_MAGIC) {
                    if (header.get() != value) quarantineAndThrow(segments, "record-magic-mismatch");
                }
                int version = Short.toUnsignedInt(header.getShort());
                int typeCode = Short.toUnsignedInt(header.getShort());
                long sequence = header.getLong();
                UUID operationId = new UUID(header.getLong(), header.getLong());
                UUID companionId = new UUID(header.getLong(), header.getLong());
                long revision = header.getLong();
                long payloadLength = Integer.toUnsignedLong(header.getInt());
                if (version != FORMAT_VERSION || payloadLength > MAX_PAYLOAD_BYTES
                        || sequence != expectedSequence)
                    quarantineAndThrow(segments, "record-header-invalid");
                long total = RECORD_HEADER_BYTES + payloadLength + RECORD_TRAILER_BYTES;
                if (remaining < total) {
                    if (newest) {
                        backupAndTruncate(segment, bytes, offset);
                        break;
                    }
                    quarantineAndThrow(segments, "torn-nonfinal-segment");
                }
                int bodyLength = (int) (RECORD_HEADER_BYTES + payloadLength);
                CRC32C crc = new CRC32C();
                crc.update(bytes, offset, bodyLength);
                int stored = ByteBuffer.wrap(bytes, offset + bodyLength, 4)
                        .order(ByteOrder.BIG_ENDIAN).getInt();
                if ((int) crc.getValue() != stored)
                    quarantineAndThrow(segments, "record-checksum-mismatch");
                byte[] payload = Arrays.copyOfRange(bytes, offset + RECORD_HEADER_BYTES,
                        offset + RECORD_HEADER_BYTES + (int) payloadLength);
                RecordType type;
                try { type = RecordType.fromCode(typeCode); }
                catch (IOException unsupported) { quarantineAndThrow(segments, "unknown-record-type"); return; }
                JournalRecord record = new JournalRecord(sequence, type, operationId,
                        companionId, revision, payload);
                OperationPhase phaseKey = new OperationPhase(operationId, type);
                JournalRecord prior = operations.get(phaseKey);
                if (prior != null && (prior.type() != type || !prior.companionId().equals(companionId)
                        || prior.expectedRevision() != revision || !Arrays.equals(prior.payload(), payload)))
                    quarantineAndThrow(segments, "conflicting-operation-id");
                if (prior == null) {
                    try {
                        validateTransition(type, operationId);
                    } catch (IOException invalidTransition) {
                        quarantineAndThrow(segments, "invalid-operation-phase-order");
                    }
                    operations.put(phaseKey, record);
                    records.add(record);
                    applyTransition(type, operationId);
                }
                expectedSequence++;
                offset += (int) total;
            }
        }
        nextSequence = expectedSequence;
        activeSegment = segments.get(segments.size() - 1);
        if (Files.size(activeSegment) >= MAX_SEGMENT_BYTES) createSegment(nextSequence);
    }

    private List<Path> listSegments() throws IOException {
        List<Path> result = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(journalDir, "segment-*.log")) {
            for (Path path : stream) result.add(path);
        }
        result.sort(Comparator.comparing(Path::getFileName));
        return result;
    }

    private void ensureActiveSegment(int nextRecordBytes) throws IOException {
        if (activeSegment == null || Files.size(activeSegment) + nextRecordBytes > MAX_SEGMENT_BYTES)
            createSegment(nextSequence);
    }

    private void createSegment(long firstSequence) throws IOException {
        Path path = journalDir.resolve(String.format("segment-%012d.log", firstSequence));
        if (Files.exists(path)) throw new IOException("Refusing to overwrite existing journal segment");
        ByteBuffer header = ByteBuffer.allocate(SEGMENT_HEADER_BYTES).order(ByteOrder.BIG_ENDIAN);
        header.put(SEGMENT_MAGIC).putShort((short) FORMAT_VERSION).putShort((short) 0)
                .putLong(firstSequence).flip();
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE)) {
            while (header.hasRemaining()) channel.write(header);
            channel.force(true);
        }
        activeSegment = path;
    }

    private static byte[] encode(JournalRecord record) {
        byte[] payload = record.payload();
        ByteBuffer buffer = ByteBuffer.allocate(RECORD_HEADER_BYTES + payload.length + RECORD_TRAILER_BYTES)
                .order(ByteOrder.BIG_ENDIAN);
        buffer.put(RECORD_MAGIC).putShort((short) FORMAT_VERSION)
                .putShort((short) record.type().code).putLong(record.sequence());
        buffer.putLong(record.operationId().getMostSignificantBits())
                .putLong(record.operationId().getLeastSignificantBits());
        buffer.putLong(record.companionId().getMostSignificantBits())
                .putLong(record.companionId().getLeastSignificantBits());
        buffer.putLong(record.expectedRevision()).putInt(payload.length).put(payload);
        CRC32C crc = new CRC32C();
        crc.update(buffer.array(), 0, buffer.position());
        buffer.putInt((int) crc.getValue());
        return buffer.array();
    }

    private boolean validSegmentHeader(byte[] bytes, long expectedFirstSequence) {
        if (bytes.length < SEGMENT_HEADER_BYTES) return false;
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        byte[] magic = new byte[4];
        buffer.get(magic);
        return Arrays.equals(magic, SEGMENT_MAGIC)
                && Short.toUnsignedInt(buffer.getShort()) == FORMAT_VERSION
                && buffer.getShort() == 0 && buffer.getLong() == expectedFirstSequence;
    }

    private boolean validPartialSegmentHeader(byte[] bytes, long expectedFirstSequence) {
        ByteBuffer expected = ByteBuffer.allocate(SEGMENT_HEADER_BYTES).order(ByteOrder.BIG_ENDIAN);
        expected.put(SEGMENT_MAGIC).putShort((short) FORMAT_VERSION).putShort((short) 0)
                .putLong(expectedFirstSequence);
        return Arrays.equals(bytes, Arrays.copyOf(expected.array(), bytes.length));
    }

    private boolean validPartialRecordHeader(byte[] bytes, int offset, int remaining,
                                             long expectedSequence) {
        ByteBuffer expected = ByteBuffer.allocate(RECORD_HEADER_BYTES).order(ByteOrder.BIG_ENDIAN);
        expected.put(RECORD_MAGIC).putShort((short) FORMAT_VERSION);
        byte[] knownPrefix = expected.array();
        int known = Math.min(remaining, 6);
        for (int i = 0; i < known; i++) {
            if (bytes[offset + i] != knownPrefix[i]) return false;
        }
        if (remaining < 8) return true;
        // The type is a two-byte big-endian value. Validate a partial type
        // prefix too, rather than treating arbitrary suffix bytes as a torn header.
        if (remaining > 6 && bytes[offset + 6] != 0) return false;
        if (remaining >= 8) {
            int type = Byte.toUnsignedInt(bytes[offset + 7]);
            if (type < 1 || type > 5) return false;
        }

        // Sequence begins at byte 8. Validate any available prefix.
        ByteBuffer sequence = ByteBuffer.allocate(Long.BYTES).order(ByteOrder.BIG_ENDIAN);
        sequence.putLong(expectedSequence);
        int sequenceBytes = Math.min(Long.BYTES, Math.max(0, remaining - 8));
        for (int i = 0; i < sequenceBytes; i++) {
            if (bytes[offset + 8 + i] != sequence.array()[i]) return false;
        }
        return true;
    }

    private void backupAndTruncate(Path segment, byte[] bytes, int validOffset) throws IOException {
        Path backup = quarantineDir.resolve("torn-tail-" + Instant.now().toEpochMilli()
                + "-" + segment.getFileName() + ".bin");
        Files.write(backup, Arrays.copyOfRange(bytes, validOffset, bytes.length),
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try (FileChannel channel = FileChannel.open(segment, StandardOpenOption.WRITE)) {
            channel.truncate(validOffset);
            channel.force(true);
        }
    }

    private void quarantineAndThrow(List<Path> segments, String reason) throws IOException {
        failed = true;
        Path destination = quarantineDir.resolve(Instant.now().toEpochMilli() + "-" + reason);
        Files.createDirectories(destination);
        for (Path segment : segments) {
            Files.copy(segment, destination.resolve(segment.getFileName()),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        throw new IOException("Journal quarantined (" + reason + "); Companion mutations are disabled. Copy: "
                + destination);
    }

    private enum OperationState { PREPARED, TERMINAL }

    private void validateTransition(RecordType type, UUID operationId) throws IOException {
        OperationState state = transactionStates.get(operationId);
        switch (type) {
            case PREPARE -> {
                if (state != null) throw new IOException("PREPARE must be the first phase for an operation");
            }
            case PHASE_UPDATE -> {
                if (state != OperationState.PREPARED)
                    throw new IOException("PHASE_UPDATE requires an unresolved PREPARE");
            }
            case COMMIT, ABORT, RECOVERY_RESOLUTION -> {
                if (state != OperationState.PREPARED)
                    throw new IOException(type + " requires an unresolved PREPARE");
            }
        }
    }

    private void applyTransition(RecordType type, UUID operationId) {
        switch (type) {
            case PREPARE -> transactionStates.put(operationId, OperationState.PREPARED);
            case COMMIT, ABORT, RECOVERY_RESOLUTION -> transactionStates.put(operationId, OperationState.TERMINAL);
            case PHASE_UPDATE -> { }
        }
    }

    private record OperationPhase(UUID operationId, RecordType type) {}

    private void ensureWritable() throws IOException {
        if (Thread.currentThread() != ownerThread)
            throw new IOException("Journal mutation must run on its owning server thread");
        if (closed) throw new IOException("Journal is closed");
        if (failed) throw new IOException("Journal is read-only after a prior failure");
    }

    @Override public void close() {
        closed = true;
    }
}
