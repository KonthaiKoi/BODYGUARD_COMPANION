package com.konthaikoi.bodyguard.persistence;

import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionLifecycleState;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionFoodPolicy;
import com.konthaikoi.bodyguard.data.CompanionRole;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounter;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.UUID;

/** Versioned binary payload codec for lifecycle transactions and persistent customization. */
public final class LifecycleSnapshotCodec {
    private static final int MAGIC = 0x4247434C; // BGCL
    private static final int VERSION = 11;
    private static final int MAX_DIMENSION_LENGTH = 256;
    private static final int MAX_LOADOUT_BYTES = 900 * 1024;
    private static final int MAX_CORPSE_RECORDS_BYTES = 14 * 1024 * 1024;
    private static final int MAX_TOTAL_PAYLOAD_BYTES = MAX_LOADOUT_BYTES + MAX_CORPSE_RECORDS_BYTES + 16 * 1024;

    public record Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                           CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                           String dimension, double x, double y, double z,
                           String displayName, UUID skinSourceId, int followDistance, int workRadius, CompanionWorkOrder workOrder, String pickupItemId, CompanionFoodPolicy foodPolicy, Map<UUID, CompanionRole> authorizedMembers, CompoundTag loadout, List<CompanionWorkOrder> queuedWorkOrders, CompoundTag corpseRecords) {
        public Snapshot {
            if (companionId == null || ownerId == null || state == null || mode == null
                    || dimension == null || dimension.isBlank() || dimension.length() > MAX_DIMENSION_LENGTH
                    || !CompanionProfile.isValidDisplayName(displayName)
                    || followDistance < 3 || followDistance > 128 || workRadius < 4 || workRadius > 16 || workOrder == null
                    || pickupItemId == null || pickupItemId.length() > 256
                    || pickupItemId.chars().anyMatch(Character::isISOControl) || foodPolicy == null
                    || authorizedMembers == null || authorizedMembers.size() > CompanionProfile.MAX_AUTHORIZED_MEMBERS
                    || loadout == null || queuedWorkOrders == null || corpseRecords == null
                    || queuedWorkOrders.size() > CompanionProfile.MAX_QUEUED_WORK_ORDERS)
                throw new IllegalArgumentException("Invalid lifecycle snapshot identity or state");
            Map<UUID, CompanionRole> validatedMembers = new LinkedHashMap<>();
            for (Map.Entry<UUID, CompanionRole> entry : authorizedMembers.entrySet()) {
                UUID playerId = entry.getKey();
                CompanionRole role = entry.getValue();
                if (playerId == null || role == null || role == CompanionRole.OWNER || playerId.equals(ownerId))
                    throw new IllegalArgumentException("Invalid authorized-member entry");
                validatedMembers.put(playerId, role);
            }
            authorizedMembers = Map.copyOf(validatedMembers);
            loadout = loadout.copy();
            corpseRecords = corpseRecords.copy();
            List<CompanionWorkOrder> validatedQueue = new ArrayList<>();
            for (CompanionWorkOrder queuedOrder : queuedWorkOrders) {
                if (queuedOrder == null || queuedOrder == CompanionWorkOrder.NONE)
                    throw new IllegalArgumentException("Invalid queued work order");
                validatedQueue.add(queuedOrder);
            }
            queuedWorkOrders = List.copyOf(validatedQueue);
            if (generation < 0 || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("Invalid lifecycle generation or coordinates");
            if (Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000
                    || y < -2048 || y > 4096)
                throw new IllegalArgumentException("Lifecycle coordinates outside supported world bounds");
        }

        @Override public CompoundTag loadout() { return loadout.copy(); }
        @Override public CompoundTag corpseRecords() { return corpseRecords.copy(); }

        @Override public List<CompanionWorkOrder> queuedWorkOrders() { return List.copyOf(queuedWorkOrders); }

        /** Backward-compatible constructor for version-10 queue snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId, int followDistance, int workRadius,
                        CompanionWorkOrder workOrder, String pickupItemId, CompanionFoodPolicy foodPolicy,
                        Map<UUID, CompanionRole> authorizedMembers, CompoundTag loadout,
                        List<CompanionWorkOrder> queuedWorkOrders) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId, dimension,
                    x, y, z, displayName, skinSourceId, followDistance, workRadius, workOrder,
                    pickupItemId, foodPolicy, authorizedMembers, loadout, queuedWorkOrders, new CompoundTag());
        }

        /** Backward-compatible constructor for version-9 loadout snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId, int followDistance, int workRadius,
                        CompanionWorkOrder workOrder, String pickupItemId, CompanionFoodPolicy foodPolicy,
                        Map<UUID, CompanionRole> authorizedMembers, CompoundTag loadout) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId, dimension,
                    x, y, z, displayName, skinSourceId, followDistance, workRadius, workOrder,
                    pickupItemId, foodPolicy, authorizedMembers, loadout, List.of());
        }

        /** Backward-compatible constructor for version-8 role snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId, int followDistance, int workRadius,
                        CompanionWorkOrder workOrder, String pickupItemId, CompanionFoodPolicy foodPolicy,
                        Map<UUID, CompanionRole> authorizedMembers) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId, dimension,
                    x, y, z, displayName, skinSourceId, followDistance, workRadius, workOrder,
                    pickupItemId, foodPolicy, authorizedMembers, new CompoundTag());
        }

        /** Backward-compatible constructor for version-7 food-policy snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId, int followDistance, int workRadius,
                        CompanionWorkOrder workOrder, String pickupItemId, CompanionFoodPolicy foodPolicy) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId, dimension,
                    x, y, z, displayName, skinSourceId, followDistance, workRadius, workOrder,
                    pickupItemId, foodPolicy, Map.of());
        }

        /** Backward-compatible constructor for version-6 snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId, int followDistance,
                        int workRadius, CompanionWorkOrder workOrder, String pickupItemId) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId,
                    dimension, x, y, z, displayName, skinSourceId, followDistance, workRadius,
                    workOrder, pickupItemId, CompanionFoodPolicy.AUTOMATIC);
        }

        /** Backward-compatible constructor for pre-work-radius snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId, int followDistance,
                        CompanionWorkOrder workOrder, String pickupItemId) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId,
                    dimension, x, y, z, displayName, skinSourceId, followDistance, 12,
                    workOrder, pickupItemId, CompanionFoodPolicy.AUTOMATIC);
        }

        /** Backward-compatible constructor for version-4 work-order snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId, int followDistance, CompanionWorkOrder workOrder) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId,
                    dimension, x, y, z, displayName, skinSourceId, followDistance, 12, workOrder, "");
        }

        /** Backward-compatible constructor for callers that create version-1 style test snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId,
                    dimension, x, y, z, CompanionProfile.DEFAULT_DISPLAY_NAME, null, 5, 12, CompanionWorkOrder.NONE, "");
        }

        /** Backward-compatible constructor for version-2 customization snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId,
                    dimension, x, y, z, displayName, skinSourceId, 5, 12, CompanionWorkOrder.NONE, "", CompanionFoodPolicy.AUTOMATIC);
        }

        /** Backward-compatible constructor for version-3 follow-distance snapshots. */
        public Snapshot(UUID companionId, UUID ownerId, UUID entityId, long generation,
                        CompanionLifecycleState state, CompanionMode mode, UUID followTargetId,
                        String dimension, double x, double y, double z,
                        String displayName, UUID skinSourceId, int followDistance) {
            this(companionId, ownerId, entityId, generation, state, mode, followTargetId,
                    dimension, x, y, z, displayName, skinSourceId, followDistance, 12, CompanionWorkOrder.NONE, "");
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
            output.writeUTF(snapshot.displayName());
            writeNullableUuid(output, snapshot.skinSourceId());
            output.writeInt(snapshot.followDistance());
            output.writeInt(snapshot.workRadius());
            output.writeUTF(snapshot.workOrder().name());
            output.writeUTF(snapshot.pickupItemId());
            output.writeUTF(snapshot.foodPolicy().name());
            output.writeInt(snapshot.authorizedMembers().size());
            List<UUID> memberIds = new ArrayList<>(snapshot.authorizedMembers().keySet());
            memberIds.sort(Comparator.comparing(UUID::toString));
            for (UUID memberId : memberIds) {
                writeUuid(output, memberId);
                output.writeUTF(snapshot.authorizedMembers().get(memberId).name());
            }
            ByteArrayOutputStream loadoutBytes = new ByteArrayOutputStream();
            try (DataOutputStream loadoutOutput = new DataOutputStream(loadoutBytes)) {
                NbtIo.write(snapshot.loadout(), loadoutOutput);
            }
            byte[] loadoutPayload = loadoutBytes.toByteArray();
            if (loadoutPayload.length > MAX_LOADOUT_BYTES)
                throw new IOException("Companion loadout exceeds the lifecycle payload limit");
            output.writeInt(loadoutPayload.length);
            output.write(loadoutPayload);
            output.writeInt(snapshot.queuedWorkOrders().size());
            for (CompanionWorkOrder queuedOrder : snapshot.queuedWorkOrders()) {
                output.writeUTF(queuedOrder.name());
            }
            ByteArrayOutputStream corpseBytes = new ByteArrayOutputStream();
            try (DataOutputStream corpseOutput = new DataOutputStream(corpseBytes)) {
                NbtIo.write(snapshot.corpseRecords(), corpseOutput);
            }
            byte[] corpsePayload = corpseBytes.toByteArray();
            if (corpsePayload.length > MAX_CORPSE_RECORDS_BYTES)
                throw new IOException("Permanent corpse records exceed the bounded corpse-storage limit");
            output.writeInt(corpsePayload.length);
            output.write(corpsePayload);
        }
        return bytes.toByteArray();
    }

    public static Snapshot decode(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length < 64 || bytes.length > MAX_TOTAL_PAYLOAD_BYTES)
            throw new IOException("Lifecycle payload size outside limits");
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (input.readInt() != MAGIC) throw new IOException("Lifecycle payload magic mismatch");
            int version = input.readInt();
            if (version < 1 || version > VERSION)
                throw new IOException("Unsupported lifecycle payload version");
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
            String displayName = CompanionProfile.DEFAULT_DISPLAY_NAME;
            UUID skinSource = null;
            int followDistance = 5;
            int workRadius = 12;
            CompanionWorkOrder workOrder = CompanionWorkOrder.NONE;
            String pickupItemId = "";
            CompanionFoodPolicy foodPolicy = CompanionFoodPolicy.AUTOMATIC;
            Map<UUID, CompanionRole> authorizedMembers = Map.of();
            CompoundTag loadout = new CompoundTag();
            List<CompanionWorkOrder> queuedWorkOrders = List.of();
            CompoundTag corpseRecords = new CompoundTag();
            int loadoutLengthUsed = 0;
            if (version >= 2) {
                displayName = input.readUTF();
                skinSource = readNullableUuid(input);
            }
            if (version >= 3) followDistance = input.readInt();
            if (version >= 6) workRadius = input.readInt();
            if (version >= 4) {
                try { workOrder = CompanionWorkOrder.valueOf(input.readUTF()); }
                catch (IllegalArgumentException invalid) { throw new IOException("Unknown Companion work order", invalid); }
            }
            if (version >= 5) pickupItemId = input.readUTF();
            if (version >= 7) {
                try { foodPolicy = CompanionFoodPolicy.valueOf(input.readUTF()); }
                catch (IllegalArgumentException invalid) { throw new IOException("Unknown Companion food policy", invalid); }
            }
            if (version >= 8) {
                int memberCount = input.readInt();
                if (memberCount < 0 || memberCount > CompanionProfile.MAX_AUTHORIZED_MEMBERS)
                    throw new IOException("Authorized-member count outside limits");
                Map<UUID, CompanionRole> members = new LinkedHashMap<>();
                try {
                    for (int i = 0; i < memberCount; i++) {
                        UUID playerId = readUuid(input);
                        CompanionRole role = CompanionRole.valueOf(input.readUTF());
                        if (role == CompanionRole.OWNER || members.putIfAbsent(playerId, role) != null)
                            throw new IOException("Invalid/duplicate authorized-member role");
                    }
                } catch (IllegalArgumentException invalidRole) {
                    throw new IOException("Unknown authorized-member role", invalidRole);
                }
                authorizedMembers = members;
            }
            if (version >= 9) {
                int loadoutLength = input.readInt();
                if (loadoutLength < 0 || loadoutLength > MAX_LOADOUT_BYTES || loadoutLength > input.available())
                    throw new IOException("Lifecycle loadout length outside limits");
                loadoutLengthUsed = loadoutLength;
                byte[] loadoutPayload = new byte[loadoutLength];
                input.readFully(loadoutPayload);
                try (DataInputStream loadoutInput = new DataInputStream(new ByteArrayInputStream(loadoutPayload))) {
                    loadout = NbtIo.read(loadoutInput, new NbtAccounter(MAX_LOADOUT_BYTES));
                    if (loadoutInput.available() != 0)
                        throw new IOException("Trailing bytes in lifecycle loadout payload");
                }
            }
            if (version >= 10) {
                int queuedCount = input.readInt();
                if (queuedCount < 0 || queuedCount > CompanionProfile.MAX_QUEUED_WORK_ORDERS)
                    throw new IOException("Queued work-order count outside limits");
                List<CompanionWorkOrder> restoredQueue = new ArrayList<>();
                try {
                    for (int i = 0; i < queuedCount; i++) {
                        CompanionWorkOrder queuedOrder = CompanionWorkOrder.valueOf(input.readUTF());
                        if (queuedOrder == CompanionWorkOrder.NONE)
                            throw new IOException("NONE is not a valid queued work order");
                        restoredQueue.add(queuedOrder);
                    }
                } catch (IllegalArgumentException invalidOrder) {
                    throw new IOException("Unknown queued work order", invalidOrder);
                }
                queuedWorkOrders = List.copyOf(restoredQueue);
            }
            if (version >= 11) {
                int corpseLength = input.readInt();
                if (corpseLength < 0 || corpseLength > MAX_CORPSE_RECORDS_BYTES
                        || corpseLength > input.available())
                    throw new IOException("Lifecycle corpse-record payload length outside limits");
                byte[] corpsePayload = new byte[corpseLength];
                input.readFully(corpsePayload);
                try (DataInputStream corpseInput = new DataInputStream(new ByteArrayInputStream(corpsePayload))) {
                    corpseRecords = NbtIo.read(corpseInput, new NbtAccounter(MAX_CORPSE_RECORDS_BYTES));
                    if (corpseInput.available() != 0)
                        throw new IOException("Trailing bytes in corpse-record payload");
                }
            }
            if (input.available() != 0) throw new IOException("Trailing lifecycle payload bytes");
            try {
                return new Snapshot(companion, owner, entity, generation, state, mode,
                        follow, dimension, x, y, z, displayName, skinSource, followDistance, workRadius, workOrder, pickupItemId, foodPolicy, authorizedMembers, loadout, queuedWorkOrders, corpseRecords);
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
