package com.konthaikoi.bodyguard.verification;

import com.konthaikoi.bodyguard.data.CompanionLifecycleState;
import com.konthaikoi.bodyguard.data.CompanionMode;
import com.konthaikoi.bodyguard.data.CompanionProfile;
import com.konthaikoi.bodyguard.data.CompanionWorkOrder;
import com.konthaikoi.bodyguard.data.CompanionFoodPolicy;
import com.konthaikoi.bodyguard.data.CompanionRole;
import net.minecraft.nbt.CompoundTag;
import com.konthaikoi.bodyguard.persistence.LifecycleSnapshotCodec;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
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
        profileNbtRoundTrip(); count++;
        deadProfileStaysDeadAfterSaveLoad(); count++;
        invalidDisplayNameRejected(); count++;
        invalidFollowDistanceRejected(); count++;
        workRadiusPersistsAcrossNbtAndJournal(); count++;
        invalidWorkRadiusRejected(); count++;
        legacyVersionFiveSnapshotDefaultsWorkRadius(); count++;
        workOrderPersistsAcrossNbtAndJournal(); count++;
        foodPolicyPersistsAcrossNbtAndJournal(); count++;
        legacyVersionSixSnapshotDefaultsFoodPolicy(); count++;
        authorizedMembersPersistAcrossNbtAndJournal(); count++;
        loadoutSurvivesProfileAndJournalSnapshot(); count++;
        legacyVersionEightSnapshotDefaultsLoadout(); count++;
        legacyVersionSevenSnapshotDefaultsMembers(); count++;
        pickupItemFilterPersistsAcrossNbtAndJournal(); count++;
        queuedWorkOrdersPersistAcrossNbtAndJournal(); count++;
        legacyVersionNineSnapshotDefaultsQueue(); count++;
        queuedWorkOrdersPersistAcrossNbtAndJournal(); count++;
        legacyVersionNineSnapshotDefaultsQueue(); count++;
        ownershipTransferPreservesProfileIdentity(); count++;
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
                null, "minecraft:overworld", 1, 70, 1, "New's Guard", skinSource, 9);
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(original));
        check("New's Guard".equals(decoded.displayName()), "display name must survive journal encoding");
        check(skinSource.equals(decoded.skinSourceId()), "skin source UUID must survive journal encoding");
        check(decoded.followDistance() == 9, "follow distance must survive journal encoding");
    }
    private static void profileNbtRoundTrip() {
        UUID owner = UUID.randomUUID();
        UUID skinSource = UUID.randomUUID();
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), owner);
        profile.setDisplayName("\u0E19\u0E34\u0E27's Bodyguard");
        profile.setSkinSourceId(skinSource);
        profile.setFollowDistance(11);
        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check("\u0E19\u0E34\u0E27's Bodyguard".equals(loaded.getDisplayName()), "NBT save/load must retain Unicode names");
        check(skinSource.equals(loaded.getSkinSourceId()), "NBT save/load must retain selected skin source");
        check(loaded.getFollowDistance() == 11, "NBT save/load must retain follow distance");
        check(loaded.getWorkRadius() == 12, "legacy profiles must default to the standard work radius");

        var legacy = new net.minecraft.nbt.CompoundTag();
        legacy.putUUID("CompanionId", UUID.randomUUID());
        legacy.putUUID("OwnerId", owner);
        legacy.putInt("SchemaVersion", 2);
        CompanionProfile migrated = CompanionProfile.load(legacy);
        check(CompanionProfile.DEFAULT_DISPLAY_NAME.equals(migrated.getDisplayName()),
                "legacy profiles must receive the default name");
        check(migrated.getSkinSourceId() == null, "legacy profiles must receive the default skin");
        check(migrated.getFollowDistance() == 5, "legacy profiles must receive the default follow distance");
    }
    private static void deadProfileStaysDeadAfterSaveLoad() throws Exception {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        profile.beginNewEntityGeneration(UUID.randomUUID(), "minecraft:overworld", 4, 70, 4);
        profile.markActive();
        profile.markDead(-1L);
        check(profile.getLifecycleState() == CompanionLifecycleState.DEAD,
                "death must be terminal, not treated as a parked companion");
        check(profile.getActiveEntityId() == null,
                "dead companion must not retain an active entity UUID");
        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check(loaded.getLifecycleState() == CompanionLifecycleState.DEAD,
                "terminal death state must survive NBT save/load");
        var snapshot = LifecycleSnapshotCodec.decode(
                LifecycleSnapshotCodec.encode(loaded.toSnapshot()));
        check(snapshot.state() == CompanionLifecycleState.DEAD,
                "terminal death state must survive journal snapshot encoding");
    }

    private static void queuedWorkOrdersPersistAcrossNbtAndJournal() throws Exception {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        profile.beginNewEntityGeneration(UUID.randomUUID(), "minecraft:overworld", 8, 70, 8);
        profile.markActive();
        profile.setWorkOrder(CompanionWorkOrder.WOODCUTTING);
        check(profile.enqueueWorkOrder(CompanionWorkOrder.ORE_MINING), "first queued task should be accepted");
        check(profile.enqueueWorkOrder(CompanionWorkOrder.BUILD_WALL), "second queued task should be accepted");
        check(!profile.enqueueWorkOrder(CompanionWorkOrder.NONE), "NONE must not enter the work queue");
        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check(loaded.getQueuedWorkOrders().equals(java.util.List.of(
                CompanionWorkOrder.ORE_MINING, CompanionWorkOrder.BUILD_WALL)),
                "queue order must survive profile NBT");
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(loaded.toSnapshot()));
        check(decoded.queuedWorkOrders().equals(loaded.getQueuedWorkOrders()),
                "queue order must survive the lifecycle journal snapshot");
        check(loaded.pollQueuedWorkOrder() == CompanionWorkOrder.ORE_MINING,
                "queue must preserve FIFO order when advancing");
        check(loaded.getQueuedWorkOrders().equals(java.util.List.of(CompanionWorkOrder.BUILD_WALL)),
                "advancing removes exactly one queued order");
        for (int i = loaded.getQueuedWorkOrders().size(); i < CompanionProfile.MAX_QUEUED_WORK_ORDERS; i++)
            check(loaded.enqueueWorkOrder(CompanionWorkOrder.FARMING), "queue accepts entries up to its bound");
        check(!loaded.enqueueWorkOrder(CompanionWorkOrder.PLANTING), "queue rejects entries beyond its bound");
    }

    private static void legacyVersionNineSnapshotDefaultsQueue() throws Exception {
        ByteArrayOutputStream nbtBytes = new ByteArrayOutputStream();
        try (DataOutputStream nbtOutput = new DataOutputStream(nbtBytes)) {
            net.minecraft.nbt.NbtIo.write(new CompoundTag(), nbtOutput);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(0x4247434C);
            output.writeInt(9);
            writeUuid(output, UUID.randomUUID());
            writeUuid(output, UUID.randomUUID());
            output.writeBoolean(false);
            output.writeLong(2L);
            output.writeUTF(CompanionLifecycleState.ACTIVE.name());
            output.writeUTF(CompanionMode.STAY_GUARD.name());
            output.writeBoolean(false);
            output.writeUTF("minecraft:overworld");
            output.writeDouble(10.0D);
            output.writeDouble(70.0D);
            output.writeDouble(-4.0D);
            output.writeUTF(CompanionProfile.DEFAULT_DISPLAY_NAME);
            output.writeBoolean(false);
            output.writeInt(7);
            output.writeInt(12);
            output.writeUTF(CompanionWorkOrder.NONE.name());
            output.writeUTF("");
            output.writeUTF(CompanionFoodPolicy.AUTOMATIC.name());
            output.writeInt(0);
            output.writeInt(nbtBytes.size());
            output.write(nbtBytes.toByteArray());
        }
        var decoded = LifecycleSnapshotCodec.decode(bytes.toByteArray());
        check(decoded.queuedWorkOrders().isEmpty(), "version-9 snapshots must default to an empty work queue");
    }

    private static void queuedWorkOrdersPersistAcrossNbtAndJournal() throws Exception {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        profile.beginNewEntityGeneration(UUID.randomUUID(), "minecraft:overworld", 8, 70, 8);
        profile.markActive();
        profile.setWorkOrder(CompanionWorkOrder.WOODCUTTING);
        check(profile.enqueueWorkOrder(CompanionWorkOrder.ORE_MINING), "first queued task should be accepted");
        check(profile.enqueueWorkOrder(CompanionWorkOrder.BUILD_WALL), "second queued task should be accepted");
        check(!profile.enqueueWorkOrder(CompanionWorkOrder.NONE), "NONE must not enter the work queue");
        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check(loaded.getQueuedWorkOrders().equals(java.util.List.of(
                CompanionWorkOrder.ORE_MINING, CompanionWorkOrder.BUILD_WALL)),
                "queue order must survive profile NBT");
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(loaded.toSnapshot()));
        check(decoded.queuedWorkOrders().equals(loaded.getQueuedWorkOrders()),
                "queue order must survive lifecycle journal encoding");
        check(loaded.pollQueuedWorkOrder() == CompanionWorkOrder.ORE_MINING,
                "queue must preserve FIFO order when advancing");
        check(loaded.getQueuedWorkOrders().equals(java.util.List.of(CompanionWorkOrder.BUILD_WALL)),
                "advancing removes exactly one queued order");
        for (int i = loaded.getQueuedWorkOrders().size(); i < CompanionProfile.MAX_QUEUED_WORK_ORDERS; i++)
            check(loaded.enqueueWorkOrder(CompanionWorkOrder.FARMING), "queue accepts entries up to its bound");
        check(!loaded.enqueueWorkOrder(CompanionWorkOrder.PLANTING), "queue rejects entries beyond its bound");
    }

    private static void legacyVersionNineSnapshotDefaultsQueue() throws Exception {
        ByteArrayOutputStream nbtBytes = new ByteArrayOutputStream();
        try (DataOutputStream nbtOutput = new DataOutputStream(nbtBytes)) {
            net.minecraft.nbt.NbtIo.write(new CompoundTag(), nbtOutput);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(0x4247434C);
            output.writeInt(9);
            writeUuid(output, UUID.randomUUID());
            writeUuid(output, UUID.randomUUID());
            output.writeBoolean(false);
            output.writeLong(2L);
            output.writeUTF(CompanionLifecycleState.ACTIVE.name());
            output.writeUTF(CompanionMode.STAY_GUARD.name());
            output.writeBoolean(false);
            output.writeUTF("minecraft:overworld");
            output.writeDouble(10.0D);
            output.writeDouble(70.0D);
            output.writeDouble(-4.0D);
            output.writeUTF(CompanionProfile.DEFAULT_DISPLAY_NAME);
            output.writeBoolean(false);
            output.writeInt(7);
            output.writeInt(12);
            output.writeUTF(CompanionWorkOrder.NONE.name());
            output.writeUTF("");
            output.writeUTF(CompanionFoodPolicy.AUTOMATIC.name());
            output.writeInt(0);
            output.writeInt(nbtBytes.size());
            output.write(nbtBytes.toByteArray());
        }
        var decoded = LifecycleSnapshotCodec.decode(bytes.toByteArray());
        check(decoded.queuedWorkOrders().isEmpty(), "version-9 snapshots must default to an empty work queue");
    }

    private static void ownershipTransferPreservesProfileIdentity() throws Exception {
        UUID originalOwner = UUID.randomUUID();
        UUID newOwner = UUID.randomUUID();
        UUID companionId = UUID.randomUUID();
        CompanionProfile profile = new CompanionProfile(companionId, originalOwner);
        profile.beginNewEntityGeneration(UUID.randomUUID(), "minecraft:overworld", 3, 70, 3);
        profile.markActive();
        profile.setOwnerId(newOwner);
        var restored = LifecycleSnapshotCodec.decode(
                LifecycleSnapshotCodec.encode(profile.toSnapshot()));
        check(companionId.equals(restored.companionId()),
                "ownership transfer must preserve Companion identity");
        check(newOwner.equals(restored.ownerId()),
                "ownership transfer must persist the new owner UUID");
        check(restored.state() == CompanionLifecycleState.ACTIVE,
                "ownership transfer must preserve the active lifecycle state");
        check(restored.generation() == 1L,
                "ownership transfer must not create a new Companion generation");
    }

    private static void workRadiusPersistsAcrossNbtAndJournal() throws Exception {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        profile.setWorkRadius(16);
        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check(loaded.getWorkRadius() == 16, "work radius must survive profile NBT save/load");
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(loaded.toSnapshot()));
        check(decoded.workRadius() == 16, "work radius must survive lifecycle journal encoding");
    }

    private static void invalidWorkRadiusRejected() {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        try {
            profile.setWorkRadius(99);
            throw new AssertionError("Out-of-range work radius must be rejected");
        } catch (IllegalArgumentException expected) {
            check(profile.getWorkRadius() == 12, "invalid radius must not mutate the profile");
        }
    }

    private static void legacyVersionFiveSnapshotDefaultsWorkRadius() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(0x4247434C);
            output.writeInt(5);
            writeUuid(output, UUID.randomUUID());
            writeUuid(output, UUID.randomUUID());
            output.writeBoolean(false); // entity UUID
            output.writeLong(2L);
            output.writeUTF(CompanionLifecycleState.ACTIVE.name());
            output.writeUTF(CompanionMode.FOLLOW_OWNER.name());
            output.writeBoolean(false); // follow target UUID
            output.writeUTF("minecraft:overworld");
            output.writeDouble(10.0D);
            output.writeDouble(70.0D);
            output.writeDouble(-4.0D);
            output.writeUTF(CompanionProfile.DEFAULT_DISPLAY_NAME);
            output.writeBoolean(false); // skin source UUID
            output.writeInt(7); // follow distance
            output.writeUTF(CompanionWorkOrder.NONE.name());
            output.writeUTF(""); // pickup item filter
        }
        var decoded = LifecycleSnapshotCodec.decode(bytes.toByteArray());
        check(decoded.followDistance() == 7, "version-5 follow distance must remain readable");
        check(decoded.workRadius() == 12, "version-5 snapshots must receive the default work radius");
    }

    private static void writeUuid(DataOutputStream output, UUID value) throws IOException {
        output.writeLong(value.getMostSignificantBits());
        output.writeLong(value.getLeastSignificantBits());
    }

    private static void invalidDisplayNameRejected() throws Exception {
        expectIllegalArgument(() -> new LifecycleSnapshotCodec.Snapshot(UUID.randomUUID(), UUID.randomUUID(),
                null, 0, CompanionLifecycleState.PARKED, CompanionMode.PASSIVE,
                null, "minecraft:overworld", 0, 70, 0, "bad\nname", null));
    }
    private static void invalidFollowDistanceRejected() {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        try {
            profile.setFollowDistance(99);
            throw new AssertionError("Out-of-range follow distance must be rejected");
        } catch (IllegalArgumentException expected) {
            check(profile.getFollowDistance() == 5, "invalid setting must not mutate the profile");
        }
    }
    private static void workOrderPersistsAcrossNbtAndJournal() throws Exception {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        profile.beginNewEntityGeneration(UUID.randomUUID(), "minecraft:overworld", 8, 70, 8);
        profile.markActive();
        profile.setWorkOrder(CompanionWorkOrder.ORE_MINING);
        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check(loaded.getWorkOrder() == CompanionWorkOrder.ORE_MINING,
                "work order must survive profile NBT save/load");
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(loaded.toSnapshot()));
        check(decoded.workOrder() == CompanionWorkOrder.ORE_MINING,
                "work order must survive lifecycle journal encoding");
    }

    private static void pickupItemFilterPersistsAcrossNbtAndJournal() throws Exception {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        profile.beginNewEntityGeneration(UUID.randomUUID(), "minecraft:overworld", 8, 70, 8);
        profile.markActive();
        profile.setWorkOrder(CompanionWorkOrder.COLLECT_ITEMS);
        profile.setPickupItemId("minecraft:diamond");

        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check(loaded.getPickupItemId().equals("minecraft:diamond"),
                "requested pickup item must survive profile NBT save/load");
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(loaded.toSnapshot()));
        check(decoded.pickupItemId().equals("minecraft:diamond"),
                "requested pickup item must survive lifecycle journal encoding");

        loaded.setWorkOrder(CompanionWorkOrder.FARMING);
        check(loaded.getPickupItemId().isEmpty(),
                "changing away from item collection must clear the previous item filter");

        CompanionProfile legacy = CompanionProfile.load(new net.minecraft.nbt.CompoundTag() {{
            putUUID("CompanionId", UUID.randomUUID());
            putUUID("OwnerId", UUID.randomUUID());
            putString("WorkOrder", "COLLECT_ITEMS");
        }});
        check(legacy.getPickupItemId().isEmpty(),
                "legacy profiles without an item filter must default to collect-all");
    }

    private static void foodPolicyPersistsAcrossNbtAndJournal() throws Exception {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        profile.beginNewEntityGeneration(UUID.randomUUID(), "minecraft:overworld", 8, 70, 8);
        profile.markActive();
        profile.setFoodPolicy(CompanionFoodPolicy.OWNER_ONLY);
        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check(loaded.getFoodPolicy() == CompanionFoodPolicy.OWNER_ONLY,
                "food policy must survive profile NBT save/load");
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(loaded.toSnapshot()));
        check(decoded.foodPolicy() == CompanionFoodPolicy.OWNER_ONLY,
                "food policy must survive lifecycle journal encoding");
        loaded.setFoodPolicy(null);
        check(loaded.getFoodPolicy() == CompanionFoodPolicy.AUTOMATIC,
                "null policy must reset to the safe default");
    }

    private static void legacyVersionSixSnapshotDefaultsFoodPolicy() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(0x4247434C);
            output.writeInt(6);
            writeUuid(output, UUID.randomUUID());
            writeUuid(output, UUID.randomUUID());
            output.writeBoolean(false);
            output.writeLong(2L);
            output.writeUTF(CompanionLifecycleState.ACTIVE.name());
            output.writeUTF(CompanionMode.FOLLOW_OWNER.name());
            output.writeBoolean(false);
            output.writeUTF("minecraft:overworld");
            output.writeDouble(10.0D);
            output.writeDouble(70.0D);
            output.writeDouble(-4.0D);
            output.writeUTF(CompanionProfile.DEFAULT_DISPLAY_NAME);
            output.writeBoolean(false);
            output.writeInt(7);
            output.writeInt(16);
            output.writeUTF(CompanionWorkOrder.NONE.name());
            output.writeUTF("");
        }
        var decoded = LifecycleSnapshotCodec.decode(bytes.toByteArray());
        check(decoded.foodPolicy() == CompanionFoodPolicy.AUTOMATIC,
                "version-6 snapshots must default to automatic food use");
    }

    private static void authorizedMembersPersistAcrossNbtAndJournal() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID manager = UUID.randomUUID();
        UUID viewer = UUID.randomUUID();
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), owner);
        profile.setAuthorizedMember(manager, CompanionRole.MANAGER);
        profile.setAuthorizedMember(viewer, CompanionRole.VIEWER);
        CompanionProfile loaded = CompanionProfile.load(profile.save());
        check(loaded.getRole(owner) == CompanionRole.OWNER, "primary owner role is implicit");
        check(loaded.getRole(manager) == CompanionRole.MANAGER, "manager role survives profile NBT");
        check(loaded.getRole(viewer) == CompanionRole.VIEWER, "viewer role survives profile NBT");
        var decoded = LifecycleSnapshotCodec.decode(LifecycleSnapshotCodec.encode(loaded.toSnapshot()));
        check(decoded.authorizedMembers().get(manager) == CompanionRole.MANAGER,
                "manager role survives lifecycle journal encoding");
        check(decoded.authorizedMembers().get(viewer) == CompanionRole.VIEWER,
                "viewer role survives lifecycle journal encoding");
        check(!loaded.setAuthorizedMember(owner, CompanionRole.MEMBER),
                "owner cannot be demoted through member access list");
        check(loaded.removeAuthorizedMember(manager), "authorized members can be revoked");
        check(loaded.getRole(manager) == null, "revoked member no longer has access");
    }

    private static void legacyVersionSevenSnapshotDefaultsMembers() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(0x4247434C);
            output.writeInt(7);
            writeUuid(output, UUID.randomUUID());
            writeUuid(output, UUID.randomUUID());
            output.writeBoolean(false);
            output.writeLong(2L);
            output.writeUTF(CompanionLifecycleState.ACTIVE.name());
            output.writeUTF(CompanionMode.FOLLOW_OWNER.name());
            output.writeBoolean(false);
            output.writeUTF("minecraft:overworld");
            output.writeDouble(10.0D);
            output.writeDouble(70.0D);
            output.writeDouble(-4.0D);
            output.writeUTF(CompanionProfile.DEFAULT_DISPLAY_NAME);
            output.writeBoolean(false);
            output.writeInt(7);
            output.writeInt(16);
            output.writeUTF(CompanionWorkOrder.NONE.name());
            output.writeUTF("");
            output.writeUTF(CompanionFoodPolicy.AUTOMATIC.name());
        }
        var decoded = LifecycleSnapshotCodec.decode(bytes.toByteArray());
        check(decoded.authorizedMembers().isEmpty(), "version-7 snapshots must default to no authorized members");
    }

    private static void legacyVersionEightSnapshotDefaultsLoadout() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(0x4247434C);
            output.writeInt(8);
            writeUuid(output, UUID.randomUUID());
            writeUuid(output, UUID.randomUUID());
            output.writeBoolean(false);
            output.writeLong(2L);
            output.writeUTF(CompanionLifecycleState.ACTIVE.name());
            output.writeUTF(CompanionMode.FOLLOW_OWNER.name());
            output.writeBoolean(false);
            output.writeUTF("minecraft:overworld");
            output.writeDouble(10.0D);
            output.writeDouble(70.0D);
            output.writeDouble(-4.0D);
            output.writeUTF(CompanionProfile.DEFAULT_DISPLAY_NAME);
            output.writeBoolean(false);
            output.writeInt(7);
            output.writeInt(16);
            output.writeUTF(CompanionWorkOrder.NONE.name());
            output.writeUTF("");
            output.writeUTF(CompanionFoodPolicy.AUTOMATIC.name());
            output.writeInt(0); // no authorized members
        }
        var decoded = LifecycleSnapshotCodec.decode(bytes.toByteArray());
        check(decoded.loadout().isEmpty(), "version-8 snapshots must default to an empty loadout");
    }

    private static void loadoutSurvivesProfileAndJournalSnapshot() throws Exception {
        CompanionProfile profile = new CompanionProfile(UUID.randomUUID(), UUID.randomUUID());
        profile.beginNewEntityGeneration(UUID.randomUUID(), "minecraft:overworld", 8, 70, 8);
        profile.markActive();
        CompoundTag loadout = new CompoundTag();
        loadout.putString("TestItem", "minecraft:diamond_pickaxe");
        loadout.putInt("Count", 1);
        profile.setLoadout(loadout);

        CompanionProfile nbtLoaded = CompanionProfile.load(profile.save());
        check("minecraft:diamond_pickaxe".equals(nbtLoaded.getLoadout().getString("TestItem")),
                "profile NBT must preserve the death escrow loadout");

        LifecycleSnapshotCodec.Snapshot snapshot = nbtLoaded.toSnapshot();
        byte[] encoded = LifecycleSnapshotCodec.encode(snapshot);
        LifecycleSnapshotCodec.Snapshot decoded = LifecycleSnapshotCodec.decode(encoded);
        check("minecraft:diamond_pickaxe".equals(decoded.loadout().getString("TestItem")),
                "journal lifecycle snapshot must preserve loadout escrow");
        CompoundTag exposed = decoded.loadout();
        exposed.putString("TestItem", "minecraft:air");
        check("minecraft:diamond_pickaxe".equals(decoded.loadout().getString("TestItem")),
                "snapshot loadout accessor must return a defensive copy");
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
        expectFailure(() -> LifecycleSnapshotCodec.decode(new byte[900 * 1024 + 4097]));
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
