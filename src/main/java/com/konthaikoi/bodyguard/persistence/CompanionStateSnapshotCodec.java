package com.konthaikoi.bodyguard.persistence;

import com.konthaikoi.bodyguard.data.CompanionProfile;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Canonical collection encoding for Companion lifecycle snapshots. */
public final class CompanionStateSnapshotCodec {
    private static final int MAGIC = 0x42474352; // BGCR
    private static final int VERSION = 1;
    private static final int MAX_RECORDS = 4096;
    private static final int MAX_RECORD_BYTES = 16 * 1024 * 1024;
    private static final int MAX_SNAPSHOT_BYTES = 64 * 1024 * 1024;

    private CompanionStateSnapshotCodec() {}

    public static byte[] encode(Collection<CompanionProfile> profiles) throws IOException {
        if (profiles == null || profiles.size() > MAX_RECORDS)
            throw new IOException("Companion snapshot record count outside limits");
        List<CompanionProfile> ordered = new ArrayList<>(profiles);
        ordered.sort(Comparator.comparing(p -> p.getCompanionId().toString()));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Set<UUID> seen = new HashSet<>();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            output.writeInt(ordered.size());
            for (CompanionProfile profile : ordered) {
                if (profile.getOwnerId() == null)
                    throw new IOException("Ownerless Companion profiles cannot be placed in an active snapshot");
                if (!seen.add(profile.getCompanionId()))
                    throw new IOException("Duplicate Companion UUID in snapshot");
                byte[] encoded = LifecycleSnapshotCodec.encode(profile.toSnapshot());
                if (encoded.length > MAX_RECORD_BYTES)
                    throw new IOException("Companion snapshot record exceeds limit");
                output.writeInt(encoded.length);
                output.write(encoded);
            }
        }
        byte[] encoded = bytes.toByteArray();
        if (encoded.length > MAX_SNAPSHOT_BYTES)
            throw new IOException("Companion state snapshot exceeds size limit");
        return encoded;
    }

    public static List<LifecycleSnapshotCodec.Snapshot> decode(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 12 || bytes.length > MAX_SNAPSHOT_BYTES)
            throw new IOException("Companion state snapshot size outside limits");
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (input.readInt() != MAGIC) throw new IOException("Companion snapshot magic mismatch");
            if (input.readInt() != VERSION) throw new IOException("Unsupported Companion snapshot version");
            int count = input.readInt();
            if (count < 0 || count > MAX_RECORDS) throw new IOException("Companion snapshot count invalid");
            List<LifecycleSnapshotCodec.Snapshot> result = new ArrayList<>(count);
            Set<UUID> seen = new HashSet<>();
            for (int i = 0; i < count; i++) {
                int length = input.readInt();
                if (length < 64 || length > MAX_RECORD_BYTES || length > input.available())
                    throw new IOException("Companion snapshot record length invalid");
                byte[] encoded = input.readNBytes(length);
                LifecycleSnapshotCodec.Snapshot snapshot = LifecycleSnapshotCodec.decode(encoded);
                if (!seen.add(snapshot.companionId()))
                    throw new IOException("Duplicate Companion UUID in snapshot");
                result.add(snapshot);
            }
            if (input.available() != 0) throw new IOException("Trailing Companion snapshot bytes");
            return List.copyOf(result);
        } catch (java.io.EOFException truncated) {
            throw new IOException("Truncated Companion state snapshot", truncated);
        }
    }
}
