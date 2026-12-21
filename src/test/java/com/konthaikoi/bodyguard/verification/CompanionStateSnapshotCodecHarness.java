package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.data.CompanionLifecycleState;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.persistence.CompanionStateSnapshotCodec;
import com.konthaikoi.bodyguard.persistence.LifecycleSnapshotCodec;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** Pure-Java tests for full profile snapshot collection encoding. */
public final class CompanionStateSnapshotCodecHarness {
    private CompanionStateSnapshotCodecHarness() {}

    public static void main(String[] args) throws Exception {
        int count = 0;
        emptyRoundTrip(); count++;
        multipleRecordsRoundTrip(); count++;
        invalidMagicRejected(); count++;
        truncatedRecordRejected(); count++;
        trailingDataRejected(); count++;
        duplicateCompanionRejected(); count++;
        System.out.println("CompanionStateSnapshotCodecHarness: " + count + " scenarios passed.");
    }

    private static LifecycleSnapshotCodec.Snapshot sample(long generation) {
        return new LifecycleSnapshotCodec.Snapshot(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                generation, CompanionLifecycleState.ACTIVE, CompanionMode.FOLLOW_OWNER,
                null, "minecraft:overworld", 4, 70, 9);
    }

    private static byte[] encode(List<LifecycleSnapshotCodec.Snapshot> snapshots) throws Exception {
        // The codec consumes profiles; keep the binary-level test input independent of Minecraft NBT.
        var profiles = snapshots.stream().map(s -> {
            var p = new com.konthaikoi.bodyguard.data.CompanionProfile(s.companionId(), s.ownerId());
            p.applySnapshot(s, true);
            return p;
        }).toList();
        return CompanionStateSnapshotCodec.encode(profiles);
    }

    private static void emptyRoundTrip() throws Exception {
        check(CompanionStateSnapshotCodec.decode(CompanionStateSnapshotCodec.encode(List.of())).isEmpty(),
                "empty snapshot must round-trip");
    }
    private static void multipleRecordsRoundTrip() throws Exception {
        var expected = List.of(sample(1), sample(4), sample(2));
        var decoded = CompanionStateSnapshotCodec.decode(encode(expected));
        check(decoded.size() == 3, "record count retained");
        check(decoded.stream().map(LifecycleSnapshotCodec.Snapshot::companionId).distinct().count() == 3,
                "all identities retained");
    }
    private static void invalidMagicRejected() throws Exception {
        byte[] bytes = CompanionStateSnapshotCodec.encode(List.of());
        bytes[0] ^= 2;
        expectFailure(() -> CompanionStateSnapshotCodec.decode(bytes));
    }
    private static void truncatedRecordRejected() throws Exception {
        byte[] bytes = encode(List.of(sample(1)));
        expectFailure(() -> CompanionStateSnapshotCodec.decode(java.util.Arrays.copyOf(bytes, bytes.length - 1)));
    }
    private static void trailingDataRejected() throws Exception {
        byte[] bytes = CompanionStateSnapshotCodec.encode(List.of());
        byte[] extended = java.util.Arrays.copyOf(bytes, bytes.length + 1);
        expectFailure(() -> CompanionStateSnapshotCodec.decode(extended));
    }
    private static void duplicateCompanionRejected() throws Exception {
        var same = sample(1);
        var second = new LifecycleSnapshotCodec.Snapshot(same.companionId(), UUID.randomUUID(),
                UUID.randomUUID(), 2, CompanionLifecycleState.ACTIVE, CompanionMode.PASSIVE,
                null, "minecraft:overworld", 1, 70, 1);
        expectFailure(() -> encode(List.of(same, second)));
    }
    private static void expectFailure(Checked action) throws Exception {
        try { action.run(); throw new AssertionError("Expected IOException"); }
        catch (IOException expected) {}
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
}
