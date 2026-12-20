package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.data.CompanionLifecycleState;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.persistence.LifecycleSnapshotCodec;
import java.io.IOException;
import java.util.Arrays;
import java.util.UUID;

/** Pure-Java tests for lifecycle journal payload encoding and customization persistence. */
public final class LifecycleSnapshotCodecHarness {
    private LifecycleSnapshotCodecHarness() {}

    public static void main(String[] args) throws Exception {
        int count = 0;
        roundTrip(); count++;
        nullableIdsRoundTrip(); count++;
        customizationFieldsRoundTrip(); count++;
        invalidDisplayNameRejected(); count++;
        badMagicRejected(); count++;
        truncatedPayloadRejected(); count++;
        trailingBytesRejected(); count++;
        invalidCoordinatesRejected(); count++;
        oversizedPayloadRejected(); count++;
        System.out.println("LifecycleSnapshotCodecHarness: " + count + " scenarios passed.");
    }

    private static LifecycleSnapshotCodec.Snapshot sample() {
        return new LifecycleSnapshotCodec.Snapshot(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), 7, CompanionLifecycleState.ACTIVE, CompanionMode.FOLLOW_OWNER,
                null, "minecraft:overworld", 12.5, 72, -3.25);
    }
    private static void roundTrip() throws Exception {
        var original = sample();
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(original));
        check(original.equals(decoded), "round-trip must preserve every field");
    }
    private static void nullableIdsRoundTrip() throws Exception {
        var original = new LifecycleSnapshotCodec.Snapshot(UUID.randomUUID(), UUID.randomUUID(),
                null, 0, CompanionLifecycleState.PARKED, CompanionMode.STAY_GUARD,
                null, "minecraft:the_nether", 0, 80, 0);
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(original));
        check(decoded.entityId() == null && decoded.followTargetId() == null,
                "nullable IDs must remain absent");
    }
    private static void customizationFieldsRoundTrip() throws Exception {
        UUID skinSource = UUID.randomUUID();
        var original = new LifecycleSnapshotCodec.Snapshot(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), 2, CompanionLifecycleState.ACTIVE, CompanionMode.FOLLOW_OWNER,
                null, "minecraft:overworld", 1, 70, 1, "New's Guard", skinSource);
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(original));
        check("New's Guard".equals(decoded.displayName()), "display name must survive journal encoding");
        check(skinSource.equals(decoded.skinSourceId()), "skin source UUID must survive journal encoding");
    }
    private static void invalidDisplayNameRejected() throws Exception {
        expectIllegalArgument(() -> new LifecycleSnapshotCodec.Snapshot(UUID.randomUUID(), UUID.randomUUID(),
                null, 0, CompanionLifecycleState.PARKED, CompanionMode.PASSIVE,
                null, "minecraft:overworld", 0, 70, 0, "bad\nname", null));
    }
    private static void badMagicRejected() throws Exception {
        byte[] bytes = LifecycleSnapshotCodec.encode(sample());
        bytes[0] ^= 1;
        expectFailure(() -> LifecycleSnapshotCodec.decode(bytes));
    }
    private static void truncatedPayloadRejected() throws Exception {
        byte[] bytes = LifecycleSnapshotCodec.encode(sample());
        expectFailure(() -> LifecycleSnapshotCodec.decode(Arrays.copyOf(bytes, bytes.length - 3)));
    }
    private static void trailingBytesRejected() throws Exception {
        byte[] bytes = LifecycleSnapshotCodec.encode(sample());
        byte[] extended = Arrays.copyOf(bytes, bytes.length + 1);
        expectFailure(() -> LifecycleSnapshotCodec.decode(extended));
    }
    private static void invalidCoordinatesRejected() throws Exception {
        expectIllegalArgument(() -> new LifecycleSnapshotCodec.Snapshot(UUID.randomUUID(), UUID.randomUUID(),
                null, 0, CompanionLifecycleState.PARKED, CompanionMode.STAY_GUARD,
                null, "minecraft:overworld", Double.NaN, 0, 0));
    }
    private static void oversizedPayloadRejected() throws Exception {
        expectFailure(() -> LifecycleSnapshotCodec.decode(new byte[2049]));
    }
    private static void expectFailure(Checked action) throws Exception {
        try { action.run(); throw new AssertionError("Expected IOException"); }
        catch (IOException expected) {}
    }
    private static void expectIllegalArgument(Checked action) throws Exception {
        try { action.run(); throw new AssertionError("Expected IllegalArgumentException"); }
        catch (IllegalArgumentException expected) {}
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
}
