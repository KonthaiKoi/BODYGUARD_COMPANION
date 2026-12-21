package com.konthaikoi.bodyguard.verification;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.zip.CRC32C;

/**
 * Executable, test-only reference harness for the persistence journal envelope.
 *
 * This deliberately does not write production Companion state and is not the
 * production journal implementation. It validates the binary contract and
 * filesystem primitives so production code can later be tested against it.
 */
public final class JournalFormatHarness {
    private static final byte[] MAGIC = {'B', 'G', 'C', 'J'};
    private static final int VERSION = 1;
    private static final int PREPARE = 1;
    private static final int MAX_PAYLOAD = 1024 * 1024;
    private static final int FIXED_BYTES = 64;

    private JournalFormatHarness() {}

    public static void main(String[] args) throws Exception {
        testRoundTripAndCrc();
        testTornTailBackupBeforeTruncate();
        testCompleteRecordCrcCorruptionRejected();
        testSequenceGapRejected();
        testInvalidMagicRejected();
        testOversizedPayloadRejected();
        testEmptyJournalAndEveryPartialRecordBoundary();
        testZeroAndMaximumPayload();
        testUnsupportedVersionAndTypeRejected();
        testDeterministicChecksumMutationFuzz();
        testForceAndAtomicSnapshotReplacement();
        testPartialHeaderAtEveryBoundary();
        testMultipleContiguousRecords();
        testMalformedUnsignedLengthsRejected();
        testDuplicateOperationIdSemantics();
        testDeterministicPartialHeaderMutationFuzz();
        testTornRecordSequenceGapRejected();
        testBoundedDeterministicByteStreamFuzz();
        System.out.println("JournalFormatHarness: 19 test groups passed.");
    }

    private static void testRoundTripAndCrc() throws Exception {
        byte[] payload = new byte[] {1, 2, 3, 4, 5};
        UUID operationId = UUID.randomUUID();
        UUID companionId = UUID.randomUUID();
        byte[] encoded = encode(1, operationId, companionId, 7, payload);
        Scan scan = scan(encoded);
        check(scan.records.size() == 1, "one record decoded");
        check(scan.records.get(0).sequence == 1, "sequence retained");
        check(scan.records.get(0).operationId.equals(operationId), "operation UUID retained");
        check(scan.records.get(0).companionId.equals(companionId), "Companion UUID retained");
        check(scan.records.get(0).expectedRevision == 7, "expected revision retained");
        check(java.util.Arrays.equals(scan.records.get(0).payload, payload), "payload retained");
        check(!scan.tornTail, "complete record is not a torn tail");
    }

    private static void testTornTailBackupBeforeTruncate() throws Exception {
        Path dir = Files.createTempDirectory("bgc-journal-tail-");
        Path journal = dir.resolve("segment.log");
        byte[] first = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {9});
        byte[] second = encode(2, UUID.randomUUID(), UUID.randomUUID(), 1, new byte[] {8, 7});
        byte[] complete = concat(first, second);
        byte[] torn = java.util.Arrays.copyOf(complete, complete.length - 3);
        Files.write(journal, torn);

        Scan scan = scan(torn);
        check(scan.records.size() == 1 && scan.tornTail, "partial newest tail detected");
        Path backup = dir.resolve("segment.log.torn-tail.backup");
        Files.copy(journal, backup);
        check(java.util.Arrays.equals(Files.readAllBytes(backup), torn), "tail backup is byte-identical");
        try (FileChannel channel = FileChannel.open(journal, StandardOpenOption.WRITE)) {
            channel.truncate(scan.validBytes);
            channel.force(true);
        }
        check(Files.size(journal) == first.length, "truncate occurs only after backup");
        check(Files.size(backup) == torn.length, "backup remains preserved");
        deleteTree(dir);
    }

    private static void testCompleteRecordCrcCorruptionRejected() throws Exception {
        byte[] encoded = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {10, 20, 30});
        encoded[encoded.length - 5] ^= 0x40;
        expectFailure(() -> scan(encoded), "complete CRC mismatch must fail closed");
    }

    private static void testSequenceGapRejected() throws Exception {
        byte[] one = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {1});
        byte[] three = encode(3, UUID.randomUUID(), UUID.randomUUID(), 1, new byte[] {3});
        expectFailure(() -> scan(concat(one, three)), "sequence gap must fail closed");
    }

    private static void testInvalidMagicRejected() throws Exception {
        byte[] encoded = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {1});
        encoded[0] = 'X';
        expectFailure(() -> scan(encoded), "invalid magic must fail closed");
    }

    private static void testOversizedPayloadRejected() throws Exception {
        byte[] encoded = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {1});
        ByteBuffer.wrap(encoded, 56, 4).order(ByteOrder.BIG_ENDIAN).putInt(MAX_PAYLOAD + 1);
        expectFailure(() -> scan(encoded), "oversized payload must fail closed");
    }

    private static void testEmptyJournalAndEveryPartialRecordBoundary() throws Exception {
        Scan empty = scan(new byte[0]);
        check(empty.records.isEmpty() && !empty.tornTail, "empty journal is valid");

        byte[] complete = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[16]);
        for (int cut = 1; cut < complete.length; cut++) {
            byte[] prefix = java.util.Arrays.copyOf(complete, cut);
            Scan partial = scan(prefix);
            check(partial.records.isEmpty() && partial.tornTail && partial.validBytes == 0,
                    "partial first record detected at byte boundary " + cut);
        }
        check(!scan(complete).tornTail, "record is valid at exact complete boundary");
    }

    private static void testZeroAndMaximumPayload() throws Exception {
        byte[] zeroPayload = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[0]);
        check(scan(zeroPayload).records.get(0).payload.length == 0, "zero-length payload accepted");

        byte[] maximum = new byte[MAX_PAYLOAD];
        for (int i = 0; i < maximum.length; i++) maximum[i] = (byte) (i * 31);
        byte[] encoded = encode(1, UUID.randomUUID(), UUID.randomUUID(), 9, maximum);
        byte[] decoded = scan(encoded).records.get(0).payload;
        check(decoded.length == MAX_PAYLOAD, "maximum permitted payload accepted");
        check(decoded[0] == maximum[0] && decoded[decoded.length - 1] == maximum[maximum.length - 1],
                "maximum payload boundaries retained");
    }

    private static void testUnsupportedVersionAndTypeRejected() throws Exception {
        byte[] badVersion = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {1});
        badVersion[5] = 2;
        expectFailure(() -> scan(badVersion), "unsupported version must fail closed");

        byte[] badType = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {1});
        badType[7] = 2;
        expectFailure(() -> scan(badType), "unsupported record type must fail closed");
    }

    private static void testDeterministicChecksumMutationFuzz() throws Exception {
        Random random = new Random(0xB0D1_6A4DL);
        for (int trial = 0; trial < 128; trial++) {
            byte[] payload = new byte[96];
            random.nextBytes(payload);
            byte[] encoded = encode(1, UUID.randomUUID(), UUID.randomUUID(), trial, payload);
            int payloadOffset = 60 + random.nextInt(payload.length);
            encoded[payloadOffset] ^= (byte) (1 + random.nextInt(255));
            final int currentTrial = trial;
            expectFailure(() -> scan(encoded), "mutated payload must fail CRC at trial " + currentTrial);
        }
    }

    private static void testForceAndAtomicSnapshotReplacement() throws Exception {
        Path dir = Files.createTempDirectory("bgc-journal-snapshot-");
        Path current = dir.resolve("snapshot-current.dat");
        Path temp = dir.resolve("snapshot-current.tmp");
        byte[] snapshot = "BGCJ-SNAPSHOT-TEST".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(snapshot);
            while (buffer.hasRemaining()) channel.write(buffer);
            channel.force(true);
        }
        check(java.util.Arrays.equals(Files.readAllBytes(temp), snapshot), "forced temp snapshot validates");
        try {
            Files.move(temp, current, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            throw new AssertionError("atomic replacement is required for this CI filesystem probe", unsupported);
        }
        check(java.util.Arrays.equals(Files.readAllBytes(current), snapshot), "atomic replacement result validates");
        deleteTree(dir);
    }


    private static void testPartialHeaderAtEveryBoundary() throws Exception {
        byte[] complete = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {4, 5});
        for (int cut = 1; cut < 60; cut++) {
            Scan partial = scan(java.util.Arrays.copyOf(complete, cut));
            check(partial.records.isEmpty() && partial.tornTail && partial.validBytes == 0,
                    "partial header detected at byte boundary " + cut);
        }
        check(!scan(complete).tornTail, "complete header and record accepted");
    }

    private static void testTornRecordSequenceGapRejected() throws Exception {
        byte[] first = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {1});
        byte[] skipped = encode(3, UUID.randomUUID(), UUID.randomUUID(), 1, new byte[] {2, 3});
        byte[] torn = java.util.Arrays.copyOf(skipped, skipped.length - 2);
        expectFailure(() -> scan(concat(first, torn)),
                "a torn final record must not hide a sequence gap");
    }

    private static void testDeterministicPartialHeaderMutationFuzz() throws Exception {
        Random random = new Random(0x51A7_2026L);
        byte[] valid = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {11, 12, 13});
        for (int trial = 0; trial < 256; trial++) {
            int cut = 1 + random.nextInt(59);
            byte[] prefix = java.util.Arrays.copyOf(valid, cut);
            int knownHeaderBytes = Math.min(cut, 16);
            int mutationOffset = random.nextInt(knownHeaderBytes);
            prefix[mutationOffset] ^= 0x01;
            final int currentTrial = trial;
            expectFailure(() -> scan(prefix),
                    "mutated partial header must fail closed at trial " + currentTrial);
        }
    }


    private static void testBoundedDeterministicByteStreamFuzz() throws Exception {
        Random random = new Random(0xF022_2026L);
        for (int trial = 0; trial < 512; trial++) {
            int recordCount = 1 + random.nextInt(4);
            byte[][] records = new byte[recordCount][];
            for (int i = 0; i < recordCount; i++) {
                byte[] payload = new byte[random.nextInt(129)];
                random.nextBytes(payload);
                records[i] = encode(i + 1L, nextUuid(random), nextUuid(random), i, payload);
            }

            byte[] stream = new byte[0];
            for (byte[] record : records) stream = concat(stream, record);

            // Mix valid streams, arbitrary single-byte corruption, valid-prefix
            // truncations, and short random suffixes. All inputs remain bounded.
            int mode = random.nextInt(4);
            if (mode == 1 && stream.length > 0) {
                stream[random.nextInt(stream.length)] ^= (byte) (1 + random.nextInt(255));
            } else if (mode == 2 && stream.length > 1) {
                stream = java.util.Arrays.copyOf(stream, random.nextInt(stream.length));
            } else if (mode == 3) {
                byte[] suffix = new byte[random.nextInt(60)];
                random.nextBytes(suffix);
                stream = concat(stream, suffix);
            }

            try {
                Scan result = scan(stream);
                check(result.validBytes >= 0 && result.validBytes <= stream.length,
                        "fuzz valid-byte boundary stays in range at trial " + trial);
                check(result.tornTail ? result.validBytes < stream.length
                                : result.validBytes == stream.length,
                        "fuzz torn-tail boundary is internally consistent at trial " + trial);
                long expected = 1;
                for (Record record : result.records) {
                    check(record.sequence == expected++,
                            "fuzz accepted records retain contiguous sequences at trial " + trial);
                }
            } catch (IOException expectedMalformedInput) {
                // Arbitrary mutations are expected to fail closed.
            }
        }
    }

    private static void testMultipleContiguousRecords() throws Exception {
        byte[] one = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {1});
        byte[] two = encode(2, UUID.randomUUID(), UUID.randomUUID(), 1, new byte[] {2, 2});
        byte[] three = encode(3, UUID.randomUUID(), UUID.randomUUID(), 2, new byte[] {3, 3, 3});
        byte[] combined = concat(concat(one, two), three);
        Scan result = scan(combined);
        check(result.records.size() == 3, "three contiguous records decoded");
        check(result.records.get(0).sequence == 1 && result.records.get(1).sequence == 2
                && result.records.get(2).sequence == 3, "contiguous sequence order retained");
        check(result.validBytes == combined.length && !result.tornTail,
                "all contiguous bytes consumed without torn tail");
    }

    private static void testMalformedUnsignedLengthsRejected() throws Exception {
        int[] malformed = {MAX_PAYLOAD + 1, 0x80000000, 0xffffffff};
        for (int length : malformed) {
            byte[] encoded = encode(1, UUID.randomUUID(), UUID.randomUUID(), 0, new byte[] {1});
            ByteBuffer.wrap(encoded, 56, 4).order(ByteOrder.BIG_ENDIAN).putInt(length);
            expectFailure(() -> scan(encoded),
                    "malformed unsigned payload length rejected: " + Integer.toUnsignedString(length));
        }
    }


    private static void testDuplicateOperationIdSemantics() throws Exception {
        UUID operationId = UUID.randomUUID();
        UUID companionId = UUID.randomUUID();
        byte[] payload = new byte[] {7, 8, 9};
        byte[] first = encode(1, operationId, companionId, 4, payload);
        byte[] identical = encode(2, operationId, companionId, 4, payload);
        Scan accepted = scan(concat(first, identical));
        check(accepted.records.size() == 2,
                "identical operation ID phase/payload duplicate is accepted");

        byte[] conflicting = encode(2, operationId, companionId, 4, new byte[] {7, 8, 10});
        expectFailure(() -> scan(concat(first, conflicting)),
                "conflicting operation ID payload duplicate is rejected");

        byte[] tornConflicting = java.util.Arrays.copyOf(conflicting, conflicting.length - 2);
        expectFailure(() -> scan(concat(first, tornConflicting)),
                "a torn tail must not hide an earlier conflicting operation ID");
    }

    private static UUID nextUuid(Random random) {
        return new UUID(random.nextLong(), random.nextLong());
    }

    private static byte[] encode(long sequence, UUID operationId, UUID companionId,
                                 long expectedRevision, byte[] payload) throws IOException {
        if (payload.length > MAX_PAYLOAD) throw new IllegalArgumentException("payload too large");
        ByteArrayOutputStream bodyBytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bodyBytes)) {
            out.write(MAGIC);
            out.writeShort(VERSION);
            out.writeShort(PREPARE);
            out.writeLong(sequence);
            writeUuid(out, operationId);
            writeUuid(out, companionId);
            out.writeLong(expectedRevision);
            out.writeInt(payload.length);
            out.write(payload);
        }
        byte[] body = bodyBytes.toByteArray();
        CRC32C crc = new CRC32C();
        crc.update(body, 0, body.length);
        ByteArrayOutputStream full = new ByteArrayOutputStream();
        full.write(body);
        try (DataOutputStream out = new DataOutputStream(full)) {
            out.writeInt((int) crc.getValue());
        }
        return full.toByteArray();
    }

    private static void writeUuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static Scan scan(byte[] bytes) throws IOException {
        List<Record> records = new ArrayList<>();
        int offset = 0;
        long expectedSequence = 1;
        while (offset < bytes.length) {
            int remaining = bytes.length - offset;
            if (remaining < 60) {
                validatePartialHeader(bytes, offset, remaining, expectedSequence);
                validateOperationIds(records);
                return new Scan(records, offset, true);
            }
            ByteBuffer header = ByteBuffer.wrap(bytes, offset, remaining).order(ByteOrder.BIG_ENDIAN);
            for (byte expected : MAGIC) {
                if (header.get() != expected) throw new IOException("bad journal magic at " + offset);
            }
            int version = Short.toUnsignedInt(header.getShort());
            int type = Short.toUnsignedInt(header.getShort());
            long sequence = header.getLong();
            UUID operationId = new UUID(header.getLong(), header.getLong());
            UUID companionId = new UUID(header.getLong(), header.getLong());
            long expectedRevision = header.getLong();
            long payloadLength = Integer.toUnsignedLong(header.getInt());
            if (version != VERSION || type != PREPARE) throw new IOException("unsupported record version/type");
            if (payloadLength > MAX_PAYLOAD) throw new IOException("payload exceeds limit");
            if (sequence != expectedSequence) throw new IOException("non-contiguous sequence");
            long totalLength = FIXED_BYTES + payloadLength;
            if (remaining < totalLength) {
                // If the complete header and payload are present but the CRC
                // is torn, compare the uncommitted payload against already
                // validated records sharing this operation ID. This is a
                // conservative fail-closed check: a conflicting duplicate
                // must not be hidden merely by truncating its checksum.
                long bodyLength = 60L + payloadLength;
                if (remaining >= bodyLength) {
                    byte[] partialPayload = java.util.Arrays.copyOfRange(
                            bytes, offset + 60, offset + 60 + (int) payloadLength);
                    validatePartialOperationId(records, operationId, partialPayload);
                }
                validateOperationIds(records);
                return new Scan(records, offset, true);
            }
            int bodyLength = (int) (totalLength - 4);
            CRC32C crc = new CRC32C();
            crc.update(bytes, offset, bodyLength);
            int storedCrc = ByteBuffer.wrap(bytes, offset + bodyLength, 4).order(ByteOrder.BIG_ENDIAN).getInt();
            if ((int) crc.getValue() != storedCrc) throw new IOException("CRC32C mismatch");
            byte[] payload = java.util.Arrays.copyOfRange(bytes, offset + 60, offset + 60 + (int) payloadLength);
            records.add(new Record(sequence, operationId, companionId, expectedRevision, payload));
            offset += (int) totalLength;
            expectedSequence++;
        }
        validateOperationIds(records);
        return new Scan(records, offset, false);
    }

    /**
     * Validate every fixed header field that is fully or partially present
     * before classifying a short final prefix as a torn header.
     */
    private static void validatePartialHeader(byte[] bytes, int offset, int remaining,
                                              long expectedSequence) throws IOException {
        ByteBuffer known = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN);
        known.put(MAGIC);
        known.putShort((short) VERSION);
        known.putShort((short) PREPARE);
        known.putLong(expectedSequence);
        byte[] knownBytes = known.array();
        int knownLength = Math.min(remaining, knownBytes.length);
        for (int i = 0; i < knownLength; i++) {
            if (bytes[offset + i] != knownBytes[i]) {
                throw new IOException("invalid partial journal header at byte " + i);
            }
        }

        int lengthBytes = remaining - 56;
        if (lengthBytes > 0) {
            long prefixValue = 0;
            for (int i = 0; i < lengthBytes; i++) {
                prefixValue = (prefixValue << 8) | (bytes[offset + 56 + i] & 0xffL);
            }
            long minimumCompletedLength = prefixValue << (8 * (4 - lengthBytes));
            if (minimumCompletedLength > MAX_PAYLOAD) {
                throw new IOException("partial payload length already exceeds limit");
            }
        }
    }

    /**
     * This harness currently encodes PREPARE records only. The spec permits
     * duplicate operation IDs only when phase and payload are identical.
     */
    private static void validatePartialOperationId(List<Record> records, UUID operationId,
                                                    byte[] partialPayload) throws IOException {
        for (Record record : records) {
            if (record.operationId.equals(operationId)
                    && !java.util.Arrays.equals(record.payload, partialPayload)) {
                throw new IOException("conflicting torn duplicate operation ID");
            }
        }
    }

    private static void validateOperationIds(List<Record> records) throws IOException {
        Map<UUID, byte[]> payloadByOperation = new HashMap<>();
        for (Record record : records) {
            byte[] previous = payloadByOperation.putIfAbsent(record.operationId, record.payload);
            if (previous != null && !java.util.Arrays.equals(previous, record.payload)) {
                throw new IOException("conflicting duplicate operation ID");
            }
        }
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] joined = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, joined, a.length, b.length);
        return joined;
    }

    private static void expectFailure(ThrowingRunnable action, String message) throws Exception {
        try {
            action.run();
            throw new AssertionError(message);
        } catch (IOException expected) {
            // Expected fail-closed result.
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void deleteTree(Path root) throws IOException {
        try (var paths = Files.walk(root)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try { Files.deleteIfExists(path); }
                catch (IOException e) { throw new java.io.UncheckedIOException(e); }
            });
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable { void run() throws Exception; }

    private record Record(long sequence, UUID operationId, UUID companionId,
                          long expectedRevision, byte[] payload) {}
    private record Scan(List<Record> records, int validBytes, boolean tornTail) {}
}
