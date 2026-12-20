package com.konthaikoi.bodyguard.persistence;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionLifecycleState;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

/** Versioned binary payload codec for the first lifecycle transaction records. */
public final class LifecycleSnapshotCodec {
    private static final int MAGIC = 0x4247434C; // BGCL
    private static final int VERSION = 1;
    private static final int MAX_DIMENSION_LENGTH = 256;

    public record Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                           CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                           String dimension, double x, double y, double z) {
        public Snapshot {
            if (companionId == null || ownerId == null || state == null || mode == null
                    || dimension == null || dimension.isBlank() || dimension.length() > MAX_DIMENSION_LENGTH)
                throw new IllegalArgumentException("Invalid lifecycle snapshot identity or state");
            if (generation < 0 || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("Invalid lifecycle generation or coordinates");
            if (Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000
                    || y < -2048 || y > 4096)
                throw new IllegalArgumentException("Lifecycle coordinates outside supported world bounds");
        }
    }

    private LifecycleSnapshotCodec() {}

    public static byte[] encode(Snapshot snapshot) throws IOException {
        if (snapshot == null) throw new IllegalArgumentException("snapshot");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(256);
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(MAGIC);
            output.writeInt(VERSION);
            writeUuid(output, snapshot.companionId());
            writeUuid(output, snapshot.ownerId());
            writeNullableUuid(output, snapshot.entityId());
            output.writeLong(snapshot.generation());
            output.writeUTF(snapshot.state().name());
            output.writeUTF(snapshot.mode().name());
            writeNullableUuid(output, snapshot.followTargetId());
            output.writeUTF(snapshot.dimension());
            output.writeDouble(snapshot.x());
            output.writeDouble(snapshot.y());
            output.writeDouble(snapshot.z());
        }
        return bytes.toByteArray();
    }

    public static Snapshot decode(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 64 || bytes.length > 2048)
            throw new IOException("Lifecycle payload size outside limits");
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (input.readInt() != MAGIC) throw new IOException("Lifecycle payload magic mismatch");
            if (input.readInt() != VERSION) throw new IOException("Unsupported lifecycle payload version");
            UUID companion = readUuid(input);
            UUID owner = readUuid(input);
            UUID entity = readNullableUuid(input);
            long generation = input.readLong();
            CompanionLifecycleState state;
            CompanionMode mode;
            try {
                state = CompanionLifecycleState.valueOf(input.readUTF());
                mode = CompanionMode.valueOf(input.readUTF());
            } catch (IllegalArgumentException invalidEnum) {
                throw new IOException("Unknown lifecycle state or mode", invalidEnum);
            }
            UUID follow = readNullableUuid(input);
            String dimension = input.readUTF();
            double x = input.readDouble();
            double y = input.readDouble();
            double z = input.readDouble();
            if (input.available() != 0) throw new IOException("Trailing lifecycle payload bytes");
            try {
                return new Snapshot(companion, owner, entity, generation, state, mode,
                        follow, dimension, x, y, z);
            } catch (IllegalArgumentException invalid) {
                throw new IOException("Invalid lifecycle payload values", invalid);
            }
        } catch (java.io.EOFException truncated) {
            throw new IOException("Truncated lifecycle payload", truncated);
        }
    }

    private static void writeUuid(DataOutputStream output, UUID value) throws IOException {
        output.writeLong(value.getMostSignificantBits());
        output.writeLong(value.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream input) throws IOException {
        return new UUID(input.readLong(), input.readLong());
    }

    private static void writeNullableUuid(DataOutputStream output, UUID value) throws IOException {
        output.writeBoolean(value != null);
        if (value != null) writeUuid(output, value);
    }

    private static UUID readNullableUuid(DataInputStream input) throws IOException {
        return input.readBoolean() ? readUuid(input) : null;
    }
}
